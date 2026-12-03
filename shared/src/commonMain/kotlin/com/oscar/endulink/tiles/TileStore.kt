package com.oscar.endulink.tiles

import com.oscar.endulink.platform.SynchronizedLock
import com.oscar.endulink.platform.withLock
import kotlin.concurrent.Volatile
import com.oscar.endulink.trail.GPXRoute
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class OfflineDownloadProgress(
    val isDownloading: Boolean = false,
    val label: String = "",
    val completed: Int = 0,
    val total: Int = 0,
    val failed: Int = 0,
    val packageKey: String? = null
)

data class OverzoomBitmapResult(
    val bitmap: androidx.compose.ui.graphics.ImageBitmap,
    val subX: Int,
    val subY: Int,
    val scale: Int
)

data class OverzoomResult(
    val parentTileBytes: ByteArray,
    val parentZ: Int,
    val parentX: Int,
    val parentY: Int,
    val delta: Int,
    val subX: Int,
    val subY: Int,
    val scale: Int
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is OverzoomResult) return false
        return delta == other.delta && subX == other.subX && subY == other.subY &&
                scale == other.scale && parentTileBytes.contentEquals(other.parentTileBytes)
    }

    override fun hashCode(): Int {
        var result = parentTileBytes.contentHashCode()
        result = 31 * result + delta
        result = 31 * result + subX
        result = 31 * result + subY
        result = 31 * result + scale
        return result
    }
}

private class TileLruCache<K, V>(private val maxSize: Int) {
    private val map = LinkedHashMap<K, V>()

    operator fun get(key: K): V? {
        val value = map.remove(key) ?: return null
        map[key] = value
        return value
    }

    operator fun set(key: K, value: V) {
        map.remove(key)
        map[key] = value
        if (map.size > maxSize) {
            val eldest = map.keys.firstOrNull()
            if (eldest != null) {
                map.remove(eldest)
            }
        }
    }

    fun remove(key: K) {
        map.remove(key)
    }

    fun clear() {
        map.clear()
    }
}

class TileStore(
    private val httpClient: HttpClient = HttpClient()
) {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val inFlight = mutableSetOf<TileCoord>()
    private val inFlightLock = SynchronizedLock()

    @Volatile
    private var isCancelled = false
    private var downloadJob: Job? = null

    var onTileLoaded: (() -> Unit)? = null

    // Caché LRU de Bitmaps ya decodificados para render instantáneo en 60 FPS (1024 teselas = cubre varios niveles de zoom sin parpadeos)
    private val bitmapCacheLock = SynchronizedLock()
    private val maxBitmapCache = 1024
    private val bitmapCache = TileLruCache<TileCoord, androidx.compose.ui.graphics.ImageBitmap>(maxBitmapCache)

    // Caché LRU en memoria de bytes (512 teselas) y caché negativa de disco (4096 teselas)
    private val memoryCacheLock = SynchronizedLock()
    private val maxMemoryTiles = 512
    private val memoryCache = TileLruCache<TileCoord, ByteArray>(maxMemoryTiles)
    private val missingOnDisk = TileLruCache<TileCoord, Boolean>(4096)

    private val progressLock = SynchronizedLock()
    private var downloadSessionId: Long = 0L

    // Registro persistente de paquetes y zonas descargadas
    private val _downloadedPackages = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())
    val downloadedPackages: kotlinx.coroutines.flow.StateFlow<Set<String>> = _downloadedPackages

    private val packagesFilePath: String
        get() = "${PlatformPaths.getTileCacheDir()}/downloaded_packages.txt"

    init {
        loadDownloadedPackages()
    }

    private fun loadDownloadedPackages() {
        try {
            val bytes = TileDiskStorage.readBytes(packagesFilePath)
            if (bytes != null && bytes.isNotEmpty()) {
                val text = bytes.decodeToString()
                val set = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                _downloadedPackages.value = set
            }
        } catch (_: Exception) {}
    }

    fun markPackageDownloaded(packageKey: String) {
        val newSpec = MapLayer.parseOfflinePackageSpec(packageKey)
        val updated = if (newSpec != null) {
            _downloadedPackages.value.filterNot { existing ->
                val spec = MapLayer.parseOfflinePackageSpec(existing)
                spec != null && spec.preset.id == newSpec.preset.id && spec.layer == newSpec.layer
            }.toSet() + packageKey
        } else {
            _downloadedPackages.value + packageKey
        }
        _downloadedPackages.value = updated
        memoryCacheLock.withLock { missingOnDisk.clear() }
        saveDownloadedPackages(updated)
    }

    fun removePackage(packageKey: String) {
        val updated = _downloadedPackages.value - packageKey
        _downloadedPackages.value = updated
        saveDownloadedPackages(updated)

        val spec = MapLayer.parseOfflinePackageSpec(packageKey) ?: return
        scope.launch(Dispatchers.Default) {
            val remainingSameLayer = updated
                .mapNotNull { MapLayer.parseOfflinePackageSpec(it) }
                .filter { it.layer == spec.layer }
                .map { other ->
                    Triple(
                        MapBoundingBox(other.preset.minLat, other.preset.maxLat, other.preset.minLon, other.preset.maxLon),
                        other.preset.minZoom,
                        other.maxZoom
                    )
                }

            val bbox = MapBoundingBox(spec.preset.minLat, spec.preset.maxLat, spec.preset.minLon, spec.preset.maxLon)
            TileMath.forEachBoundingBoxTile(bbox, spec.layer, spec.preset.minZoom, spec.maxZoom) { coord ->
                val isCovered = remainingSameLayer.any { (otherBbox, otherMinZ, otherMaxZ) ->
                    TileMath.isTileInBoundingBox(coord, otherBbox, otherMinZ, otherMaxZ)
                }
                if (!isCovered) {
                    memoryCacheLock.withLock { memoryCache.remove(coord) }
                    bitmapCacheLock.withLock { bitmapCache.remove(coord) }
                    TileDiskStorage.deleteDirectory(diskPath(coord))
                }
                true
            }
        }
    }

    fun getCacheSizeBytes(layer: MapLayer? = null): Long {
        val path = if (layer != null) {
            "${PlatformPaths.getTileCacheDir()}/${layer.raw}"
        } else {
            PlatformPaths.getTileCacheDir()
        }
        return TileDiskStorage.directorySizeBytes(path)
    }

    fun clearLayerCache(layer: MapLayer) {
        val updated = _downloadedPackages.value.filterNot { key ->
            MapLayer.parseOfflinePackageSpec(key)?.layer == layer
        }.toSet()
        _downloadedPackages.value = updated
        saveDownloadedPackages(updated)
        memoryCacheLock.withLock {
            memoryCache.clear()
            missingOnDisk.clear()
        }
        bitmapCacheLock.withLock { bitmapCache.clear() }
        TileDiskStorage.deleteDirectory("${PlatformPaths.getTileCacheDir()}/${layer.raw}")
    }

    private fun saveDownloadedPackages(set: Set<String>) {
        try {
            val text = set.joinToString("\n")
            TileDiskStorage.writeBytes(packagesFilePath, text.encodeToByteArray())
        } catch (_: Exception) {}
    }

    // Carga asíncrona de bitmaps para el mapa interactivo (nunca bloquea el hilo de UI)
    private val bitmapLoading = mutableSetOf<TileCoord>()
    private val failedAt = mutableMapOf<TileCoord, Long>()
    private val networkSemaphore = Semaphore(10)

    /** Devuelve el bitmap solo si ya está decodificado en RAM (cero E/S). */
    fun peekBitmap(coord: TileCoord): androidx.compose.ui.graphics.ImageBitmap? =
        bitmapCacheLock.withLock { bitmapCache[coord] }

    /**
     * Versión no bloqueante para el render a 60 FPS: si el bitmap no está en RAM,
     * lanza la lectura de disco / descarga + decodificación en segundo plano y devuelve null.
     * Al terminar invoca [onTileLoaded] para repintar.
     */
    fun requestBitmap(coord: TileCoord, allowNetwork: Boolean = true): androidx.compose.ui.graphics.ImageBitmap? {
        peekBitmap(coord)?.let { return it }
        if (!allowNetwork) {
            val skipDisk = memoryCacheLock.withLock {
                memoryCache[coord] == null && missingOnDisk[coord] == true
            }
            if (skipDisk) return null
        }
        val now = kotlinx.datetime.Clock.System.now().toEpochMilliseconds()
        val canStart = inFlightLock.withLock {
            val lastFail = failedAt[coord]
            if (allowNetwork && lastFail != null && now - lastFail < 3_000L) false else bitmapLoading.add(coord)
        }
        if (!canStart) return null

        scope.launch(Dispatchers.Default) {
            var ok = false
            try {
                var bytes: ByteArray? = memoryCacheLock.withLock { memoryCache[coord] }
                if (bytes == null) {
                    val isMissing = memoryCacheLock.withLock { missingOnDisk[coord] == true }
                    if (!isMissing) {
                        val read = TileDiskStorage.readBytes(diskPath(coord))?.takeIf { it.size > 100 }
                        if (read != null) {
                            memoryCacheLock.withLock {
                                missingOnDisk.remove(coord)
                                memoryCache[coord] = read
                            }
                            bytes = read
                        } else {
                            memoryCacheLock.withLock { missingOnDisk[coord] = true }
                        }
                    }
                }
                if (bytes == null && allowNetwork) {
                    bytes = networkSemaphore.withPermit { downloadTileBytes(coord) }
                }
                if (bytes != null) {
                    memoryCacheLock.withLock {
                        missingOnDisk.remove(coord)
                        memoryCache[coord] = bytes
                    }
                    val bmp = decodeByteArrayToBitmap(bytes)
                    if (bmp != null) {
                        bitmapCacheLock.withLock { bitmapCache[coord] = bmp }
                        ok = true
                        onTileLoaded?.invoke()
                    }
                }
            } catch (_: Exception) {
            } finally {
                inFlightLock.withLock {
                    bitmapLoading.remove(coord)
                    if (ok) failedAt.remove(coord) else if (allowNetwork) failedAt[coord] = now
                }
            }
        }
        return null
    }

    private suspend fun downloadTileBytes(coord: TileCoord): ByteArray? {
        val url = coord.layer.tileURL(coord.z, coord.x, coord.y) ?: return null
        val response = httpClient.get(url) {
            headers {
                append(HttpHeaders.UserAgent, "EnduLink/0.1.0 (Mobile Trail Navigation; https://github.com)")
                append(HttpHeaders.Accept, "image/png,image/jpeg,image/*;q=0.9,*/*;q=0.8")
            }
        }
        if (response.status != HttpStatusCode.OK) return null
        val bytes = response.readBytes()
        if (bytes.size <= 100) return null
        TileDiskStorage.writeBytes(diskPath(coord), bytes)
        memoryCacheLock.withLock {
            missingOnDisk.remove(coord)
            memoryCache[coord] = bytes
        }
        return bytes
    }

    fun diskPath(coord: TileCoord): String {
        return "${PlatformPaths.getTileCacheDir()}/${coord.layer.raw}/${coord.z}/${coord.x}/${coord.y}.tile"
    }

    /**
     * Obtiene el ImageBitmap decodificado para Compose DrawScope.
     */
    fun getTileBitmap(coord: TileCoord, allowAsyncFetch: Boolean = true): androidx.compose.ui.graphics.ImageBitmap? {
        bitmapCacheLock.withLock {
            val inCache = bitmapCache[coord]
            if (inCache != null) return inCache
        }

        val bytes = getTileBytes(coord, allowAsyncFetch) ?: return null
        val decoded = decodeByteArrayToBitmap(bytes) ?: return null

        bitmapCacheLock.withLock {
            bitmapCache[coord] = decoded
        }
        return decoded
    }

    /**
     * Obtiene los bytes de una tesela.
     * Busca primero en RAM, luego en Disco, y si no existe dispara la descarga asíncrona.
     */
    fun getTileBytes(coord: TileCoord, allowAsyncFetch: Boolean = true): ByteArray? {
        // 1. RAM
        memoryCacheLock.withLock {
            val inRam = memoryCache[coord]
            if (inRam != null) return inRam
        }

        // 2. Disco (evita I/O si ya consta en caché negativa de disco)
        val knownMissing = memoryCacheLock.withLock { missingOnDisk[coord] == true }
        if (!knownMissing) {
            val path = diskPath(coord)
            val fromDisk = TileDiskStorage.readBytes(path)
            if (fromDisk != null && fromDisk.size > 100) {
                memoryCacheLock.withLock {
                    missingOnDisk.remove(coord)
                    memoryCache[coord] = fromDisk
                }
                return fromDisk
            } else {
                memoryCacheLock.withLock {
                    missingOnDisk[coord] = true
                }
            }
        }

        // 3. Descarga asíncrona
        if (allowAsyncFetch) {
            fetchTileAsync(coord)
        }
        return null
    }

    /**
     * Algoritmo de Sobre-Escalado (*Parent Overzoom*):
     * Si la tesela (z, x, y) no está disponible en disco ni memoria, busca teselas padre
     * en z-1, z-2, z-3, z-4 para recortar y escalar el cuadrante correspondiente.
     * Evita huecos negros en la pantalla de la moto y en el móvil cuando no hay cobertura.
     */
    fun getOverzoomTile(layer: MapLayer, z: Int, x: Int, y: Int): OverzoomResult? {
        return getOverzoomedParent(TileCoord(layer, z, x, y))
    }

    /**
     * Obtiene directamente el ImageBitmap del padre sobre-escalado de forma 100 % no bloqueante:
     * solo consulta bitmaps ya presentes en RAM (`peekBitmap`) y dispara la lectura/decodificación
     * en segundo plano con `requestBitmap(..., allowNetwork = false)` si el padre aún no está cargado.
     */
    fun getOverzoomBitmap(coord: TileCoord): OverzoomBitmapResult? {
        for (delta in 1..4) {
            val pZ = coord.z - delta
            if (pZ < 1) break
            val pX = coord.x shr delta
            val pY = coord.y shr delta
            val parentCoord = TileCoord(coord.layer, pZ, pX, pY)
            val parentBmp = peekBitmap(parentCoord)
            if (parentBmp != null) {
                val scale = 1 shl delta
                return OverzoomBitmapResult(
                    bitmap = parentBmp,
                    subX = coord.x and (scale - 1),
                    subY = coord.y and (scale - 1),
                    scale = scale
                )
            }
            requestBitmap(parentCoord, allowNetwork = false)
        }
        return null
    }

    fun getOverzoomedParent(coord: TileCoord): OverzoomResult? {
        for (delta in 1..4) {
            val pZ = coord.z - delta
            if (pZ < 1) break
            val pX = coord.x shr delta
            val pY = coord.y shr delta
            val parentCoord = TileCoord(coord.layer, pZ, pX, pY)

            // Buscar padre en RAM o Disco (sin disparar descarga del padre)
            var parentBytes = memoryCacheLock.withLock { memoryCache[parentCoord] }
            if (parentBytes == null) {
                val knownMissing = memoryCacheLock.withLock { missingOnDisk[parentCoord] == true }
                if (!knownMissing) {
                    val read = TileDiskStorage.readBytes(diskPath(parentCoord))?.takeIf { it.size > 100 }
                    if (read != null) {
                        memoryCacheLock.withLock {
                            missingOnDisk.remove(parentCoord)
                            memoryCache[parentCoord] = read
                        }
                        parentBytes = read
                    } else {
                        memoryCacheLock.withLock { missingOnDisk[parentCoord] = true }
                    }
                }
            }

            if (parentBytes != null && parentBytes.size > 100) {
                val scale = 1 shl delta
                val subX = coord.x and (scale - 1)
                val subY = coord.y and (scale - 1)
                return OverzoomResult(
                    parentTileBytes = parentBytes,
                    parentZ = pZ,
                    parentX = pX,
                    parentY = pY,
                    delta = delta,
                    subX = subX,
                    subY = subY,
                    scale = scale
                )
            }
        }
        return null
    }

    private fun fetchTileAsync(coord: TileCoord) {
        val inserted = inFlightLock.withLock { inFlight.add(coord) }
        if (!inserted) return
        val url = coord.layer.tileURL(coord.z, coord.x, coord.y) ?: run {
            inFlightLock.withLock { inFlight.remove(coord) }
            return
        }

        scope.launch(Dispatchers.Default) {
            try {
                val response = httpClient.get(url) {
                    headers {
                        append(HttpHeaders.UserAgent, "EnduLink/0.1.0 (Mobile Trail Navigation; https://github.com)")
                        append(HttpHeaders.Accept, "image/png,image/jpeg,image/*;q=0.9,*/*;q=0.8")
                    }
                }
                if (response.status == HttpStatusCode.OK) {
                    val bytes = response.readBytes()
                    if (bytes.size > 100) {
                        memoryCacheLock.withLock {
                            missingOnDisk.remove(coord)
                            memoryCache[coord] = bytes
                        }
                        TileDiskStorage.writeBytes(diskPath(coord), bytes)
                        onTileLoaded?.invoke()
                    }
                }
            } catch (_: Exception) {
            } finally {
                inFlightLock.withLock { inFlight.remove(coord) }
            }
        }
    }

    fun downloadCorridor(
        route: GPXRoute,
        layer: MapLayer,
        onProgress: (OfflineDownloadProgress) -> Unit
    ) {
        val tiles = TileMath.estimateCorridorTiles(route.points, layer)
        downloadTiles(tiles = tiles, label = route.name, packageKey = null, onProgress = onProgress)
    }

    fun downloadBoundingBox(
        bbox: MapBoundingBox,
        layer: MapLayer,
        minZ: Int,
        maxZ: Int,
        label: String,
        packageKey: String? = null,
        onProgress: (OfflineDownloadProgress) -> Unit
    ) {
        downloadJob?.cancel()
        isCancelled = false
        val sessionId = progressLock.withLock { ++downloadSessionId }
        onProgress(OfflineDownloadProgress(isDownloading = true, label = label, completed = 0, total = 0, failed = 0, packageKey = packageKey))
        downloadJob = scope.launch(Dispatchers.Default) {
            var completedNormally = false
            try {
                val sequence = BoundingBoxTileSequence(bbox, layer, minZ, maxZ)
                runBoundingBoxDownloadWorkers(sequence, label, packageKey, onProgress)
                completedNormally = true
            } finally {
                if (!completedNormally) {
                    val isCurrent = progressLock.withLock { downloadSessionId == sessionId }
                    if (isCurrent) {
                        onProgress(OfflineDownloadProgress(isDownloading = false, label = label, completed = 0, total = 0, failed = 0, packageKey = packageKey))
                    }
                }
            }
        }
    }

    fun cancelDownload() {
        isCancelled = true
        progressLock.withLock { ++downloadSessionId }
        downloadJob?.cancel()
        downloadJob = null
    }

    private fun downloadTiles(
        tiles: List<TileCoord>,
        label: String,
        packageKey: String? = null,
        onProgress: (OfflineDownloadProgress) -> Unit
    ) {
        downloadJob?.cancel()
        isCancelled = false
        val sessionId = progressLock.withLock { ++downloadSessionId }
        onProgress(OfflineDownloadProgress(isDownloading = true, label = label, completed = 0, total = tiles.size, failed = 0, packageKey = packageKey))
        downloadJob = scope.launch(Dispatchers.Default) {
            var completedNormally = false
            try {
                var nextIndex = 0
                runDownloadWorkers(
                    total = tiles.size,
                    layer = tiles.firstOrNull()?.layer,
                    nextTile = { if (nextIndex < tiles.size) tiles[nextIndex++] else null },
                    label = label,
                    packageKey = packageKey,
                    onProgress = onProgress
                )
                completedNormally = true
            } finally {
                if (!completedNormally) {
                    val isCurrent = progressLock.withLock { downloadSessionId == sessionId }
                    if (isCurrent) {
                        onProgress(OfflineDownloadProgress(isDownloading = false, label = label, completed = 0, total = 0, failed = 0, packageKey = packageKey))
                    }
                }
            }
        }
    }

    private suspend fun runBoundingBoxDownloadWorkers(
        sequence: BoundingBoxTileSequence,
        label: String,
        packageKey: String?,
        onProgress: (OfflineDownloadProgress) -> Unit
    ) {
        runDownloadWorkers(
            total = sequence.totalTiles,
            layer = sequence.layer,
            nextTile = { sequence.nextTile() },
            label = label,
            packageKey = packageKey,
            onProgress = onProgress
        )
    }

    private suspend fun runDownloadWorkers(
        total: Int,
        layer: MapLayer?,
        nextTile: () -> TileCoord?,
        label: String,
        packageKey: String?,
        onProgress: (OfflineDownloadProgress) -> Unit
    ) {
        if (total <= 0) {
            onProgress(OfflineDownloadProgress(isDownloading = false, label = label, completed = 0, total = 0, failed = 0, packageKey = packageKey))
            return
        }

        val workerCount = (layer?.recommendedConcurrency ?: 4).coerceIn(1, 6)
        var completed = 0
        var failed = 0
        var lastEmitMs = 0L

        onProgress(OfflineDownloadProgress(isDownloading = true, label = label, completed = 0, total = total, failed = 0, packageKey = packageKey))

        coroutineScope {
            val workers = (0 until workerCount).map {
                launch {
                    while (!isCancelled) {
                        val coord = progressLock.withLock { nextTile() } ?: break
                        val path = diskPath(coord)
                        var success = false

                        if (TileDiskStorage.fileExists(path) && TileDiskStorage.fileSize(path) > 120) {
                            success = true
                        } else {
                            val url = coord.layer.tileURL(coord.z, coord.x, coord.y)
                            if (url != null) {
                                for (attempt in 0..1) {
                                    if (isCancelled) break
                                    try {
                                        val resp = httpClient.get(url) {
                                            headers {
                                                append(HttpHeaders.UserAgent, "EnduLink/0.1.0 (Mobile Trail Navigation; https://github.com)")
                                                append(HttpHeaders.Accept, "image/png,image/jpeg,image/*;q=0.9,*/*;q=0.8")
                                            }
                                        }
                                        if (resp.status == HttpStatusCode.OK) {
                                            val bytes = resp.readBytes()
                                            if (bytes.size > 100) {
                                                TileDiskStorage.writeBytes(path, bytes)
                                                memoryCacheLock.withLock {
                                                    missingOnDisk.remove(coord)
                                                }
                                                success = true
                                                break
                                            }
                                        }
                                    } catch (_: Exception) {
                                        if (attempt == 0) delay(250)
                                    }
                                }
                            }
                        }

                        var snapshot: OfflineDownloadProgress? = null
                        val nowMs = kotlinx.datetime.Clock.System.now().toEpochMilliseconds()
                        progressLock.withLock {
                            if (success) completed++ else failed++
                            val done = completed + failed
                            if (done == total || nowMs - lastEmitMs >= 150L) {
                                lastEmitMs = nowMs
                                snapshot = OfflineDownloadProgress(
                                    isDownloading = true,
                                    label = label,
                                    completed = completed,
                                    total = total,
                                    failed = failed,
                                    packageKey = packageKey
                                )
                            }
                        }
                        snapshot?.let(onProgress)
                    }
                }
            }
            workers.joinAll()
        }

        if (!isCancelled && completed > 0 && failed <= total / 5 && packageKey != null) {
            markPackageDownloaded(packageKey)
        }
        onProgress(OfflineDownloadProgress(isDownloading = false, label = label, completed = completed, total = total, failed = failed, packageKey = packageKey))
    }

    fun clearDiskCache() {
        memoryCacheLock.withLock {
            memoryCache.clear()
            missingOnDisk.clear()
        }
        bitmapCacheLock.withLock { bitmapCache.clear() }
        _downloadedPackages.value = emptySet()
        TileDiskStorage.deleteDirectory(PlatformPaths.getTileCacheDir())
    }

    companion object {
        val shared by lazy { TileStore() }
    }
}

