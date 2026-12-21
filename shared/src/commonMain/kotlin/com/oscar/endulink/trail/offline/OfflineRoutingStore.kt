package com.oscar.endulink.trail.offline

import com.oscar.endulink.group.createInternetHttpClient
import com.oscar.endulink.tiles.MapBoundingBox
import com.oscar.endulink.tiles.OfflineRegionPreset
import com.oscar.endulink.tiles.PlatformPaths
import com.oscar.endulink.tiles.TileDiskStorage
import com.oscar.endulink.trail.GeoCoord
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.floor

data class OfflineRoutingDownloadProgress(
    val isDownloading: Boolean = false,
    val label: String = "",
    val currentSegment: String = "",
    val segmentIndex: Int = 0,
    val totalSegments: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val errorMessage: String? = null
)

/**
 * Gestor multiplataforma de segmentos .rd5 de BRouter (celdas de 5°×5°) para enrutado offline real
 * en carreteras, pistas y senderos sin cobertura (Android e iOS).
 */
class OfflineRoutingStore(
    private val baseDirProvider: () -> String = { "${PlatformPaths.getAppDataDir()}/brouter_segments" },
    private val httpClientFactory: () -> HttpClient = {
        createInternetHttpClient(connectTimeoutSec = 15, readTimeoutSec = 60)
    }
) {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val httpClient: HttpClient by lazy { httpClientFactory() }
    private var downloadJob: Job? = null

    private val _downloadedSegments = MutableStateFlow<Set<String>>(emptySet())
    val downloadedSegments: StateFlow<Set<String>> = _downloadedSegments.asStateFlow()

    private val _downloadProgress = MutableStateFlow(OfflineRoutingDownloadProgress())
    val downloadProgress: StateFlow<OfflineRoutingDownloadProgress> = _downloadProgress.asStateFlow()

    init {
        refreshDownloadedSegments()
    }

    fun segmentsDir(): String = baseDirProvider()

    fun segmentPath(segmentName: String): String = "${segmentsDir()}/$segmentName"

    fun refreshDownloadedSegments() {
        val files = TileDiskStorage.listFileNames(segmentsDir())
            .filter { it.endsWith(".rd5") && TileDiskStorage.fileSize(segmentPath(it)) > 200L }
            .toSet()
        _downloadedSegments.value = files
    }

    fun hasSegment(segmentName: String): Boolean {
        val path = segmentPath(segmentName)
        return TileDiskStorage.fileExists(path) && TileDiskStorage.fileSize(path) > 200L
    }

    fun hasCoverageFor(coords: List<GeoCoord>): Boolean {
        if (coords.isEmpty()) return false
        return segmentsForCoords(coords).all { hasSegment(it) }
    }

    fun hasCoverageForPreset(preset: OfflineRegionPreset): Boolean {
        val segs = segmentsForPreset(preset)
        return segs.isNotEmpty() && segs.all { hasSegment(it) }
    }

    fun totalSizeBytes(): Long = TileDiskStorage.directorySizeBytes(segmentsDir())

    fun segmentSizeBytes(segmentName: String): Long = TileDiskStorage.fileSize(segmentPath(segmentName))

    internal fun openPhysicalFile(segmentName: String): Rd5PhysicalFile? {
        val path = segmentPath(segmentName)
        val handle = TileDiskStorage.openRandomAccess(path) ?: return null
        return try {
            Rd5PhysicalFile(segmentName, handle)
        } catch (_: Exception) {
            handle.close()
            null
        }
    }

    fun deleteSegment(segmentName: String) {
        OfflineBRouterEngine.invalidateCache()
        TileDiskStorage.deleteDirectory(segmentPath(segmentName))
        refreshDownloadedSegments()
    }

    fun clearAllSegments() {
        cancelDownload()
        OfflineBRouterEngine.invalidateCache()
        TileDiskStorage.deleteDirectory(segmentsDir())
        refreshDownloadedSegments()
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _downloadProgress.value = OfflineRoutingDownloadProgress(isDownloading = false)
    }

    /**
     * Descarga en streaming los segmentos .rd5 que aún no estén en disco para cubrir [preset].
     */
    fun downloadForPreset(
        preset: OfflineRegionPreset,
        onFinished: ((Boolean, String) -> Unit)? = null
    ) {
        downloadSegments(
            segmentNames = segmentsForPreset(preset),
            label = preset.name,
            onFinished = onFinished
        )
    }

    /**
     * Descarga en streaming los segmentos .rd5 que cubren una lista de coordenadas (por ej. un track GPX).
     */
    fun downloadForCoords(
        coords: List<GeoCoord>,
        label: String,
        onFinished: ((Boolean, String) -> Unit)? = null
    ) {
        downloadSegments(
            segmentNames = segmentsForCoords(coords),
            label = label,
            onFinished = onFinished
        )
    }

    fun downloadSegments(
        segmentNames: List<String>,
        label: String,
        onFinished: ((Boolean, String) -> Unit)? = null
    ) {
        val pending = segmentNames.distinct().filterNot { hasSegment(it) }
        if (pending.isEmpty()) {
            refreshDownloadedSegments()
            onFinished?.invoke(true, "Datos de rutas offline ya descargados para $label")
            return
        }

        downloadJob?.cancel()
        downloadJob = scope.launch {
            var allOk = true
            var lastError: String? = null
            try {
                pending.forEachIndexed { idx, segName ->
                    ensureActive()
                    _downloadProgress.value = OfflineRoutingDownloadProgress(
                        isDownloading = true,
                        label = label,
                        currentSegment = segName,
                        segmentIndex = idx + 1,
                        totalSegments = pending.size,
                        downloadedBytes = 0L,
                        totalBytes = 0L
                    )

                    val ok = downloadSingleSegment(segName) { downloaded, total ->
                        _downloadProgress.value = OfflineRoutingDownloadProgress(
                            isDownloading = true,
                            label = label,
                            currentSegment = segName,
                            segmentIndex = idx + 1,
                            totalSegments = pending.size,
                            downloadedBytes = downloaded,
                            totalBytes = total
                        )
                    }
                    if (!ok) {
                        allOk = false
                        lastError = "No se pudo descargar $segName"
                    } else {
                        OfflineBRouterEngine.invalidateCache()
                        refreshDownloadedSegments()
                    }
                }
            } catch (e: CancellationException) {
                _downloadProgress.value = OfflineRoutingDownloadProgress(isDownloading = false)
                throw e
            } catch (e: Exception) {
                allOk = false
                lastError = e.message ?: "Error descargando datos de rutas"
            } finally {
                refreshDownloadedSegments()
                _downloadProgress.value = OfflineRoutingDownloadProgress(
                    isDownloading = false,
                    label = label,
                    errorMessage = if (allOk) null else lastError
                )
            }
            val msg = if (allOk) {
                "Rutas offline listas para $label (${pending.size} seg.)"
            } else {
                lastError ?: "Error descargando rutas offline"
            }
            onFinished?.invoke(allOk, msg)
        }
    }

    private suspend fun downloadSingleSegment(
        segmentName: String,
        onBytes: (downloaded: Long, total: Long) -> Unit
    ): Boolean {
        val url = "https://brouter.de/brouter/segments4/$segmentName"
        val finalPath = segmentPath(segmentName)
        val tmpPath = "$finalPath.tmp"
        TileDiskStorage.deleteDirectory(tmpPath)

        val success = try {
            httpClient.prepareGet(url) {
                headers {
                    append(HttpHeaders.UserAgent, "EnduLink/0.6 (Offline Trail Navigation)")
                }
            }.execute { response ->
                if (response.status != HttpStatusCode.OK) {
                    return@execute false
                }
                val contentLength = response.contentLength() ?: 0L
                val writer = TileDiskStorage.openStreamingWriter(tmpPath) ?: return@execute false
                val channel = response.bodyAsChannel()
                val buffer = ByteArray(64 * 1024)
                var downloaded = 0L
                var lastReported = 0L
                try {
                    while (!channel.isClosedForRead) {
                        currentCoroutineContext().ensureActive()
                        val read = channel.readAvailable(buffer, 0, buffer.size)
                        if (read <= 0) break
                        writer.write(buffer, read)
                        downloaded += read.toLong()
                        if (downloaded - lastReported >= 256 * 1024L || (contentLength > 0L && downloaded >= contentLength)) {
                            lastReported = downloaded
                            onBytes(downloaded, contentLength)
                        }
                    }
                } finally {
                    writer.close()
                }
                if (contentLength > 0L && downloaded < contentLength) {
                    return@execute false
                }
                downloaded > 200L
            }
        } catch (e: CancellationException) {
            TileDiskStorage.deleteDirectory(tmpPath)
            throw e
        } catch (_: Exception) {
            TileDiskStorage.deleteDirectory(tmpPath)
            false
        }

        if (!success) {
            TileDiskStorage.deleteDirectory(tmpPath)
            return false
        }

        // Verificar integridad básica de la cabecera .rd5 antes de promover el archivo
        val valid = try {
            val handle = TileDiskStorage.openRandomAccess(tmpPath)
            if (handle == null) {
                false
            } else {
                try {
                    Rd5PhysicalFile(segmentName, handle)
                    true
                } finally {
                    handle.close()
                }
            }
        } catch (_: Exception) {
            false
        }

        if (!valid) {
            TileDiskStorage.deleteDirectory(tmpPath)
            return false
        }

        val moved = TileDiskStorage.moveFile(tmpPath, finalPath)
        if (!moved) {
            TileDiskStorage.deleteDirectory(tmpPath)
        }
        return moved
    }

    companion object {
        val shared: OfflineRoutingStore by lazy { OfflineRoutingStore() }

        fun segmentsForPreset(preset: OfflineRegionPreset): List<String> =
            segmentsForBoundingBox(
                MapBoundingBox(preset.minLat, preset.maxLat, preset.minLon, preset.maxLon)
            )

        fun segmentsForBoundingBox(bbox: MapBoundingBox): List<String> {
            val minLon5 = floor(bbox.minLon / 5.0).toInt() * 5
            val maxLon5 = floor(bbox.maxLon / 5.0).toInt() * 5
            val minLat5 = floor(bbox.minLat / 5.0).toInt() * 5
            val maxLat5 = floor(bbox.maxLat / 5.0).toInt() * 5
            val out = mutableListOf<String>()
            var lon5 = minLon5
            while (lon5 <= maxLon5) {
                var lat5 = minLat5
                while (lat5 <= maxLat5) {
                    val lonPart = if (lon5 < 0) "W${-lon5}" else "E$lon5"
                    val latPart = if (lat5 < 0) "S${-lat5}" else "N$lat5"
                    out.add("${lonPart}_${latPart}.rd5")
                    lat5 += 5
                }
                lon5 += 5
            }
            return out
        }

        fun segmentsForCoords(coords: List<GeoCoord>): List<String> {
            if (coords.isEmpty()) return emptyList()
            val minLat = coords.minOf { it.latitude }
            val maxLat = coords.maxOf { it.latitude }
            val minLon = coords.minOf { it.longitude }
            val maxLon = coords.maxOf { it.longitude }
            return segmentsForBoundingBox(MapBoundingBox(minLat, maxLat, minLon, maxLon))
        }
    }
}
