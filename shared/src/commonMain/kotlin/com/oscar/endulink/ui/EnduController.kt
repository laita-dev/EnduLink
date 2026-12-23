package com.oscar.endulink.ui

import com.oscar.endulink.bike.*
import com.oscar.endulink.group.*
import com.oscar.endulink.platform.*
import com.oscar.endulink.ride.*
import com.oscar.endulink.tiles.*
import com.oscar.endulink.trail.*
import com.oscar.endulink.trail.offline.OfflineRoutingStore
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.datetime.Clock
import kotlin.math.roundToInt

enum class MapFollowMode {
    FREE,
    FOLLOW,
    FOLLOW_HEADING
}

enum class ApproachTarget {
    START,
    NEAREST,
    FINISH
}

enum class MapPickTarget {
    DESTINATION,
    STOP,
    WAYPOINT,
    GENERATOR_ORIGIN,
    GENERATOR_DESTINATION,
    BUG_REPORT_LOCATION
}

class EnduController {

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    // Telemetría GPS
    private val locationProvider = LocationProvider()
    val riderTelemetry: StateFlow<RiderTelemetry> = locationProvider.telemetryFlow

    // Estado del Mapa
    private val _followMode = MutableStateFlow(MapFollowMode.FOLLOW)
    val followMode: StateFlow<MapFollowMode> = _followMode.asStateFlow()

    // Almacenamiento y Renderizado de Teselas
    val tileStore = TileStore()
    private val _tileRevision = MutableStateFlow(0)
    val tileRevision: StateFlow<Int> = _tileRevision.asStateFlow()

    private val _selectedLayer = MutableStateFlow(MapLayer.CARRETERAS)
    val selectedLayer: StateFlow<MapLayer> = _selectedLayer.asStateFlow()

    private val _mapZoom = MutableStateFlow(15.0)
    val mapZoom: StateFlow<Double> = _mapZoom.asStateFlow()

    private val _mapCenter = MutableStateFlow(GeoCoord(40.4168, -3.7038)) // Madrid por defecto
    val mapCenter: StateFlow<GeoCoord> = _mapCenter.asStateFlow()

    private val _mapHeading = MutableStateFlow(0.0)
    val mapHeading: StateFlow<Double> = _mapHeading.asStateFlow()

    val liveHeading: StateFlow<Double> = locationProvider.liveHeadingFlow
    val hasLiveHeading: Boolean
        get() = locationProvider.hasLiveHeading

    // Estado de Navegación Activa
    private val _isNavigating = MutableStateFlow(false)
    val isNavigating: StateFlow<Boolean> = _isNavigating.asStateFlow()

    // Destino Buscado y Opciones de Ruta por Carretera (OSRM)
    // NO se guardan en el gestor de tracks GPX
    private val _searchPin = MutableStateFlow<SearchResultItem?>(null)
    val searchPin: StateFlow<SearchResultItem?> = _searchPin.asStateFlow()

    // Chincheta / punto seleccionado en el mapa mediante pulsación larga
    private val _droppedPin = MutableStateFlow<SearchResultItem?>(null)
    val droppedPin: StateFlow<SearchResultItem?> = _droppedPin.asStateFlow()

    // Paradas intermedias en la ruta por carretera (estilo Google Maps multi-waypoint)
    private val _intermediateWaypoints = MutableStateFlow<List<SearchResultItem>>(emptyList())
    val intermediateWaypoints: StateFlow<List<SearchResultItem>> = _intermediateWaypoints.asStateFlow()

    private val _destinationRouteOptions = MutableStateFlow<List<CalculatedRoadRoute>>(emptyList())
    val destinationRouteOptions: StateFlow<List<CalculatedRoadRoute>> = _destinationRouteOptions.asStateFlow()

    private val _selectedDestinationOptionIndex = MutableStateFlow(0)
    val selectedDestinationOptionIndex: StateFlow<Int> = _selectedDestinationOptionIndex.asStateFlow()

    private val _isCalculatingDestinationRoute = MutableStateFlow(false)
    val isCalculatingDestinationRoute: StateFlow<Boolean> = _isCalculatingDestinationRoute.asStateFlow()

    // Perfil de terreno/dificultad estilo DMD2 y Generador de Rutas (A→B y Loop)
    private val _selectedRouteProfile = MutableStateFlow(RouteTerrainProfile.ROAD_FAST)
    val selectedRouteProfile: StateFlow<RouteTerrainProfile> = _selectedRouteProfile.asStateFlow()

    private val _showRouteGenerator = MutableStateFlow(false)
    val showRouteGenerator: StateFlow<Boolean> = _showRouteGenerator.asStateFlow()

    private val _generatorOriginPin = MutableStateFlow<SearchResultItem?>(null)
    val generatorOriginPin: StateFlow<SearchResultItem?> = _generatorOriginPin.asStateFlow()

    private val _generatorDestPin = MutableStateFlow<SearchResultItem?>(null)
    val generatorDestPin: StateFlow<SearchResultItem?> = _generatorDestPin.asStateFlow()

    private val _generatorIsLoop = MutableStateFlow(false)
    val generatorIsLoop: StateFlow<Boolean> = _generatorIsLoop.asStateFlow()

    private val _generatorLoopKm = MutableStateFlow(60)
    val generatorLoopKm: StateFlow<Int> = _generatorLoopKm.asStateFlow()

    private val _generatorLoopDirection = MutableStateFlow(LoopDirection.AUTO)
    val generatorLoopDirection: StateFlow<LoopDirection> = _generatorLoopDirection.asStateFlow()

    private val _customRouteOrigin = MutableStateFlow<SearchResultItem?>(null)
    private val _activeLoopSpec = MutableStateFlow<Triple<SearchResultItem, Int, LoopDirection>?>(null)

    // Sistema de Reporte de Bugs / Mejoras (Cola offline + Diagnóstico + Crash log)
    private val _showBugReportSheet = MutableStateFlow(false)
    val showBugReportSheet: StateFlow<Boolean> = _showBugReportSheet.asStateFlow()

    private val _bugReportPin = MutableStateFlow<SearchResultItem?>(null)
    val bugReportPin: StateFlow<SearchResultItem?> = _bugReportPin.asStateFlow()

    private val _pendingBugReportsCount = MutableStateFlow(0)
    val pendingBugReportsCount: StateFlow<Int> = _pendingBugReportsCount.asStateFlow()

    private val _lastCrashLog = MutableStateFlow<String?>(null)
    val lastCrashLog: StateFlow<String?> = _lastCrashLog.asStateFlow()

    private val _isSubmittingBugReport = MutableStateFlow(false)
    val isSubmittingBugReport: StateFlow<Boolean> = _isSubmittingBugReport.asStateFlow()

    private val _lastSeenWhatsNewVersion = MutableStateFlow("")
    val lastSeenWhatsNewVersion: StateFlow<String> = _lastSeenWhatsNewVersion.asStateFlow()

    val destinationRoadRoute: CalculatedRoadRoute?
        get() {
            val list = _destinationRouteOptions.value
            val idx = _selectedDestinationOptionIndex.value
            return if (idx in list.indices) list[idx] else list.firstOrNull()
        }

    // Enlace por carretera al track GPX
    private val _approachRoadRoute = MutableStateFlow<CalculatedRoadRoute?>(null)
    val approachRoadRoute: StateFlow<CalculatedRoadRoute?> = _approachRoadRoute.asStateFlow()

    private val _isCalculatingApproach = MutableStateFlow(false)
    val isCalculatingApproach: StateFlow<Boolean> = _isCalculatingApproach.asStateFlow()

    // Mensaje de estado flotante
    private val _statusBannerMessage = MutableStateFlow<String?>(null)
    val statusBannerMessage: StateFlow<String?> = _statusBannerMessage.asStateFlow()

    // Modo Rumbo Directo («As the Crow Flies»)
    private val _crowFliesModeActive = MutableStateFlow(false)
    val crowFliesModeActive: StateFlow<Boolean> = _crowFliesModeActive.asStateFlow()

    // Rutas GPX en biblioteca
    private val _routes = MutableStateFlow<List<GPXRoute>>(emptyList())
    val routes: StateFlow<List<GPXRoute>> = _routes.asStateFlow()

    private val _selectedRouteId = MutableStateFlow<String?>(null)
    val selectedRouteId: StateFlow<String?> = _selectedRouteId.asStateFlow()

    val selectedRoute: GPXRoute?
        get() {
            val id = _selectedRouteId.value ?: return null
            return _routes.value.firstOrNull { it.id == id }
        }

    val activeRoute: StateFlow<GPXRoute?>
        get() = _activeRouteFlow

    private val _activeRouteFlow = MutableStateFlow<GPXRoute?>(null)

    // Cursor del perfil de altitud
    private val _scrubbedPoint = MutableStateFlow<GPXPoint?>(null)
    val scrubbedPoint: StateFlow<GPXPoint?> = _scrubbedPoint.asStateFlow()

    // Progreso de navegación (DMD2)
    private val _trackProgress = MutableStateFlow<TrackProgress?>(null)
    val trackProgress: StateFlow<TrackProgress?> = _trackProgress.asStateFlow()

    // Marcadores rápidos
    private val _quickMarkers = MutableStateFlow<List<GPXWaypoint>>(emptyList())
    val quickMarkers: StateFlow<List<GPXWaypoint>> = _quickMarkers.asStateFlow()

    // Grabación REC
    private val trackRecorder = TrackRecorder()
    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _recordedCoords = MutableStateFlow<List<GeoCoord>>(emptyList())
    val recordedCoords: StateFlow<List<GeoCoord>> = _recordedCoords.asStateFlow()

    private val _recordingStats = MutableStateFlow(Triple(0.0, 0.0, 0L))
    val recordingStats: StateFlow<Triple<Double, Double, Long>> = _recordingStats.asStateFlow()

    // Conexión Pantalla Moto (EasyConn / Carbit)
    private val bikeCrypto = BikeCrypto()
    private val _bikeState = MutableStateFlow(BikeState.CLOSED)
    val bikeState: StateFlow<BikeState> = _bikeState.asStateFlow()

    private val _bikeQr = MutableStateFlow<BikeQr?>(null)
    val bikeQr: StateFlow<BikeQr?> = _bikeQr.asStateFlow()

    private val _bikeLogs = MutableStateFlow<List<String>>(emptyList())
    val bikeLogs: StateFlow<List<String>> = _bikeLogs.asStateFlow()

    private val _encoderStats = MutableStateFlow(EncoderStats())
    val encoderStats: StateFlow<EncoderStats> = _encoderStats.asStateFlow()

    private var bikeLink: BikeLink? = null
    private var encoder: PlatformH264Encoder? = null
    private val bikeMapRenderer = BikeMapRenderer(tileStore)
    private var lastTftSceneActivityMs: Long = 0L
    private var lastIdleCheckCoord: GeoCoord? = null
    private var lastIdleCheckHeading: Double = Double.NaN
    private var lastIdleCheckSpeedKmh: Double = 0.0

    // Grupos en Tiempo Real (Móvil + Pantalla TFT)
    val groupManager = GroupManager(
        onConfigChanged = { persistSettings() },
        onAutoStoppedAlone = {
            updateBackgroundKeepAlive()
            refreshStaticPreview()
            val msg = "Grupo cerrado automáticamente tras 3 min sin compañeros"
            _statusBannerMessage.value = msg
            showPlatformToast(msg)
        }
    )
    val groupRoomCode: StateFlow<String?> = groupManager.activeRoomCode
    val groupAloneRemainingSeconds: StateFlow<Int?> = groupManager.aloneRemainingSeconds
    val groupConnectionState: StateFlow<GroupConnectionState> = groupManager.connectionState
    val groupOnlineConnected: StateFlow<Boolean> = groupManager.onlineConnected
    val groupLanActive: StateFlow<Boolean> = groupManager.lanActive
    val groupMembers: StateFlow<List<GroupMember>> = groupManager.members
    val groupMyStatus: StateFlow<RiderStatus> = groupManager.myStatus
    val groupMyStatusMessage: StateFlow<String> = groupManager.myStatusMessage
    val groupConfig: StateFlow<GroupConfig> = groupManager.config
    val groupSharedTrack: StateFlow<SharedGroupTrack?> = groupManager.sharedTrack
    val groupSharedTrackBannerVisible: StateFlow<Boolean> = groupManager.sharedTrackBannerVisible
    private val _pendingGroupJoinCode = MutableStateFlow<String?>(null)
    val pendingGroupJoinCode: StateFlow<String?> = _pendingGroupJoinCode.asStateFlow()
    private var lastGroupBattSampleMs: Long = 0L
    private var cachedGroupBattPct: Int = -1
    private var lastNotifiedSharedTrackId: String? = null
    private val lastNotifiedMemberAlerts = mutableMapOf<String, Pair<RiderStatus, String>>()

    // Descargas Offline
    val offlineRoutingStore: OfflineRoutingStore = OfflineRoutingStore.shared
    private val _offlineProgress = MutableStateFlow(OfflineDownloadProgress())
    val offlineProgress: StateFlow<OfflineDownloadProgress> = _offlineProgress.asStateFlow()

    // Pantalla Moto y Ajustes Independientes (1:1 con MotIOS)
    private val _bikeMapConfig = MutableStateFlow(BikeMapConfig())
    val bikeMapConfig: StateFlow<BikeMapConfig> = _bikeMapConfig.asStateFlow()

    // Ajustes generales de visualización y conducción (Móvil + sincronización TFT)
    private val _appDisplaySettings = MutableStateFlow(AppDisplaySettings())
    val appDisplaySettings: StateFlow<AppDisplaySettings> = _appDisplaySettings.asStateFlow()

    // Funciones de asistencia en ruta (progreso GPX, pendientes, ocaso y modo noche gradual)
    private val _rideSettings = MutableStateFlow(RideSettings())
    val rideSettings: StateFlow<RideSettings> = _rideSettings.asStateFlow()
    val rideInfo: StateFlow<RideInfo> = RideInfoHub.state
    private var lastSunCalcEpochMs: Long = 0L
    private var lastSunCalcCoord: GeoCoord? = null
    private var lastSunWarnMinutes: Int = -1
    private var cachedDaylight: DaylightInfo? = null
    private var lastPersistedCoord: GeoCoord? = null
    private var lastCoordPersistMs: Long = 0L

    private val _livePreviewBitmap = MutableStateFlow<androidx.compose.ui.graphics.ImageBitmap?>(null)
    val livePreviewBitmap: StateFlow<androidx.compose.ui.graphics.ImageBitmap?> = _livePreviewBitmap.asStateFlow()

    private val _allowLocalLanTesting = MutableStateFlow(true)
    val allowLocalLanTesting: StateFlow<Boolean> = _allowLocalLanTesting.asStateFlow()

    private val _wifiSnapshot = MutableStateFlow<WifiSnapshot?>(null)
    val wifiSnapshot: StateFlow<WifiSnapshot?> = _wifiSnapshot.asStateFlow()

    private val _bikeSearchRemainingSeconds = MutableStateFlow<Int?>(null)
    val bikeSearchRemainingSeconds: StateFlow<Int?> = _bikeSearchRemainingSeconds.asStateFlow()

    private val _isBikeSheetOpen = MutableStateFlow(false)

    private val rejectedIpsLock = SynchronizedLock()
    private val rejectedIps = mutableSetOf<String>()

    private var previewDecimator = 0
    private val previewSeqLock = SynchronizedLock()
    private var previewRequestSeq = 0L
    private val tileNotifyLock = SynchronizedLock()
    private var tileNotifyScheduled = false
    private var routeCalcJob: Job? = null
    private var approachCalcJob: Job? = null
    private var bikeSupervisorJob: Job? = null
    private val bikeSupervisorWake = Channel<Unit>(Channel.CONFLATED)
    @kotlin.concurrent.Volatile
    private var bikeSearchResetAtMs: Long = 0L
    @kotlin.concurrent.Volatile
    private var forceImmediateKnock: Boolean = false
    @kotlin.concurrent.Volatile
    private var manuallyStoppedOnCurrentBikeWifi: Boolean = false
    @kotlin.concurrent.Volatile
    private var lastConnectedBikeIp: String? = null
    @kotlin.concurrent.Volatile
    private var lastConnectedBikeGateway: String? = null
    private val _isOffGpxTrack = MutableStateFlow(false)
    val isOffGpxTrack: StateFlow<Boolean> = _isOffGpxTrack.asStateFlow()

    private var consecutiveOffRoadSamples = 0
    private var lastAutoRecalcMs = 0L
    private var consecutiveOffGpxSamples = 0
    private var lastApproachTarget = ApproachTarget.NEAREST

    private val routeSaveLock = SynchronizedLock()
    private var routeSaveJob: Job? = null

    private fun saveRoutesAsync(snapshot: List<GPXRoute>) {
        routeSaveLock.withLock {
            routeSaveJob?.cancel()
            routeSaveJob = scope.launch(Dispatchers.Default) {
                RouteStore.saveRoutes(snapshot)
            }
        }
    }

    // Compatibilidad para búsqueda
    val destination: StateFlow<SearchResultItem?> get() = _searchPin

    init {
        // Cargar ajustes, waypoints y tracks GPX persistidos en almacenamiento local
        val savedSettings = SettingsStore.loadSettings()
        val normalizedDisplay = savedSettings.appDisplaySettings.normalized()
        val normalizedRide = savedSettings.rideSettings.normalized()
        _appDisplaySettings.value = normalizedDisplay
        _rideSettings.value = normalizedRide
        _lastSeenWhatsNewVersion.value = savedSettings.lastSeenWhatsNewVersion
        lastPersistedCoord = savedSettings.lastKnownCoordinate
        val initialCoord = locationProvider.currentTelemetry.coordinate ?: savedSettings.lastKnownCoordinate
        if (initialCoord != null) {
            _mapCenter.value = initialCoord
        }
        EnduPalette.applyAccentArgb(normalizedDisplay.accentColorArgb)
        _selectedLayer.value = MapLayer.fromRaw(savedSettings.selectedLayerRaw)
        val mergedBikeConfig = savedSettings.bikeMapConfig.copy(
            tftHudFontScale = normalizedDisplay.tftHudFontScale,
            showWaypointLabelsOnTft = normalizedDisplay.showWaypointLabelsOnMap,
            gpxOffTrackThresholdMeters = normalizedDisplay.gpxOffTrackThresholdMeters,
            trackStrokeScale = normalizedDisplay.trackStrokeScale,
            showTrackDirectionArrows = normalizedDisplay.showTrackDirectionArrows
        )
        _bikeMapConfig.value = mergedBikeConfig
        syncNotificationCenterConfig(mergedBikeConfig)
        _bikeQr.value = savedSettings.bikeQr
        _allowLocalLanTesting.value = true
        _quickMarkers.value = WaypointStore.loadWaypoints()
        scope.launch(Dispatchers.Default) {
            val loadedRoutes = RouteStore.loadRoutes()
            if (loadedRoutes.isNotEmpty()) {
                val existingIds = _routes.value.map { it.id }.toHashSet()
                val merged = loadedRoutes.filter { it.id !in existingIds } + _routes.value
                _routes.value = merged
            }
        }
        groupManager.loadConfig(savedSettings.groupConfig)
        groupManager.updateFallbackCoordinate(_mapCenter.value)
        if (!savedSettings.lanTestingDefaultApplied || !savedSettings.allowLocalLanTesting) {
            persistSettings()
        }

        tileStore.onTileLoaded = {
            val shouldSchedule = tileNotifyLock.withLock {
                if (tileNotifyScheduled) {
                    false
                } else {
                    tileNotifyScheduled = true
                    true
                }
            }
            if (shouldSchedule) {
                scope.launch {
                    delay(32L)
                    tileNotifyLock.withLock { tileNotifyScheduled = false }
                    _tileRevision.value = _tileRevision.value + 1
                }
            }
        }

        // Auto-ocultar cualquier aviso flotante superior a los 3 segundos
        scope.launch {
            _statusBannerMessage.collectLatest { msg ->
                if (msg != null) {
                    delay(3000L)
                    if (_statusBannerMessage.value == msg) {
                        _statusBannerMessage.value = null
                    }
                }
            }
        }

        // Cargar último crash y reintentar envíos de reportes guardados en cola offline
        scope.launch(Dispatchers.Default) {
            _lastCrashLog.value = BugReportManager.loadLastCrashLog()
            _pendingBugReportsCount.value = BugReportManager.loadPendingReports().size
            while (isActive) {
                if (_pendingBugReportsCount.value > 0) {
                    val sent = BugReportManager.flushPendingReports(_appDisplaySettings.value.bugRelayWebhookUrl)
                    val remaining = BugReportManager.loadPendingReports().size
                    _pendingBugReportsCount.value = remaining
                    if (sent > 0) {
                        _statusBannerMessage.value = "Enviado${if (sent > 1) "s" else ""} $sent reporte${if (sent > 1) "s" else ""} pendiente${if (sent > 1) "s" else ""}"
                    }
                }
                delay(60_000L)
            }
        }

        // Escuchar cambios del sistema en la interfaz Wi-Fi (Android NetworkCallback / iOS NWPathMonitor)
        setPlatformWifiChangeListener { onPlatformWifiChanged() }

        // Monitor pasivo de Wi-Fi de la moto (actualiza el estado de red; NO conecta automáticamente al abrir la app) y cronómetro REC
        scope.launch {
            var tick = 0
            var wasOnBikeWifi = false
            var consecutiveOffBikeWifiTicks = 0
            while (isActive) {
                val pollIntervalTicks = if (_bikeState.value == BikeState.SHOWING) 2 else 1
                if (tick % pollIntervalTicks == 0) {
                    val snap = getWifiSnapshot()
                    _wifiSnapshot.value = snap
                    val onBikeWifi = isStillOnActiveBikeNetwork(snap)
                    if (!onBikeWifi) {
                        consecutiveOffBikeWifiTicks++
                        if (wasOnBikeWifi && consecutiveOffBikeWifiTicks >= 2) {
                            wasOnBikeWifi = false
                            val curBikeState = _bikeState.value
                            if (bikeLink?.isOpen == true && (curBikeState == BikeState.SHOWING || curBikeState == BikeState.GREETED)) {
                                logBike("Wi-Fi de la moto perdido · Cerrando sesión TCP activa...")
                                bikeLink?.dropActiveSession("Wi-Fi de la moto desconectado")
                            }
                        }
                    } else {
                        consecutiveOffBikeWifiTicks = 0
                        if (!wasOnBikeWifi) {
                            if (bikeLink?.isOpen == true && _bikeState.value == BikeState.LISTENING) {
                                bikeSearchResetAtMs = Clock.System.now().toEpochMilliseconds()
                                forceImmediateKnock = true
                                updateBackgroundKeepAlive()
                                bikeSupervisorWake.trySend(Unit)
                            }
                        }
                        wasOnBikeWifi = true
                    }
                }
                if (_isRecording.value) {
                    _recordingStats.value = getRecordingStats()
                }
                if (tick % 30 == 0) {
                    recomputeRideInfo(forceSunRefresh = true)
                }
                tick++
                delay(1000)
            }
        }

        // Sincronización reactiva de progreso GPX, próximo giro, pendientes próximas y luz solar hacia móvil y TFT
        scope.launch {
            combine(
                _activeRouteFlow,
                _trackProgress,
                _approachRoadRoute,
                _destinationRouteOptions,
                _rideSettings
            ) { _, _, _, _, _ -> Unit }
                .combine(_isNavigating) { _, _ -> Unit }
                .collect {
                    recomputeRideInfo(forceSunRefresh = false)
                }
        }

        // Canal ligero de alta frecuencia para rotación fluida del mapa en modo giroscopio (sin disparar cálculos GPS)
        scope.launch {
            locationProvider.liveHeadingFlow.collect { liveHeadingDeg ->
                if (_followMode.value == MapFollowMode.FOLLOW_HEADING && locationProvider.hasLiveHeading) {
                    _mapHeading.value = liveHeadingDeg
                }
            }
        }

        // Observador continuo de ubicación GPS
        scope.launch {
            var lastProcessedCoord: GeoCoord? = null
            var lastProgressRouteId: String? = null
            locationProvider.telemetryFlow.collect { telemetry ->
                if (groupManager.activeRoomCode.value != null) {
                    val nowBattMs = Clock.System.now().toEpochMilliseconds()
                    if (nowBattMs - lastGroupBattSampleMs >= 15_000L || cachedGroupBattPct < 0) {
                        lastGroupBattSampleMs = nowBattMs
                        cachedGroupBattPct = getPlatformBatteryStatus().percentage
                    }
                    groupManager.onLocationUpdate(telemetry, cachedGroupBattPct)
                }
                telemetry.coordinate?.let { pos ->
                    val coordChanged = (pos != lastProcessedCoord)
                    lastProcessedCoord = pos
                    groupManager.updateFallbackCoordinate(pos)
                    if (coordChanged && _followMode.value != MapFollowMode.FREE && _mapCenter.value.distanceTo(pos) >= 0.6) {
                        _mapCenter.value = pos
                    }
                    if (coordChanged) {
                        val nowPersistMs = Clock.System.now().toEpochMilliseconds()
                        val prevSaved = lastPersistedCoord
                        if (prevSaved == null || (prevSaved.distanceTo(pos) >= 150.0 && nowPersistMs - lastCoordPersistMs >= 25_000L)) {
                            lastPersistedCoord = pos
                            lastCoordPersistMs = nowPersistMs
                            persistSettings()
                        }
                    }

                    // Grabación REC
                    if (coordChanged && trackRecorder.isRecording) {
                        if (trackRecorder.addPoint(pos.latitude, pos.longitude, telemetry.altitudeM, telemetry.speedKmh)) {
                            _recordedCoords.value = trackRecorder.recordedPoints.map { it.coordinate }
                            _recordingStats.value = getRecordingStats()
                        }
                    }

                    // Marcar paradas intermedias completadas al pasar por ellas durante navegación activa
                    val currentStops = _intermediateWaypoints.value
                    if (coordChanged && _isNavigating.value && currentStops.isNotEmpty() && pos.distanceTo(currentStops.first().coordinate) <= 65.0) {
                        val visited = currentStops.first()
                        _intermediateWaypoints.value = currentStops.drop(1)
                        _statusBannerMessage.value = "Parada completada: ${visited.title}"
                    }

                    // Transición automática del enlace por carretera al track GPX al llegar al punto de enlace
                    val currentApproach = _approachRoadRoute.value
                    val gpxRoute = selectedRoute
                    if (coordChanged && _isNavigating.value && currentApproach != null && gpxRoute != null) {
                        val distToApproachEnd = pos.distanceTo(currentApproach.destinationCoordinate)
                        val mLat = RouteNavigator.METERS_PER_DEG_LAT
                        val mLon = RouteNavigator.metersPerDegLon(pos.latitude)
                        var minDistSq = Double.MAX_VALUE
                        for (pt in gpxRoute.points) {
                            val dy = (pt.latitude - pos.latitude) * mLat
                            val dx = (pt.longitude - pos.longitude) * mLon
                            val dSq = dx * dx + dy * dy
                            if (dSq < minDistSq) minDistSq = dSq
                        }
                        if (distToApproachEnd <= 60.0 || minDistSq <= 45.0 * 45.0) {
                            _approachRoadRoute.value = null
                            _trackProgress.value = null
                            consecutiveOffRoadSamples = 0
                            _statusBannerMessage.value = "Enlace completado · Siguiendo track ${gpxRoute.name}"
                        }
                    }

                    // Progreso de navegación sobre la ruta activa (Destino buscado, Enlace o GPX)
                    val navRoute = activeNavigationRoute
                    if (navRoute != null && (coordChanged || _trackProgress.value == null || lastProgressRouteId != navRoute.id)) {
                        val sameRoute = (lastProgressRouteId == navRoute.id)
                        lastProgressRouteId = navRoute.id
                        val progress = RouteNavigator.calculateProgress(
                            route = navRoute,
                            coord = pos,
                            lastSegmentIndex = if (sameRoute) _trackProgress.value?.nearestIndex else null
                        )
                        _trackProgress.value = progress

                        val activeRoad = destinationRoadRoute
                        val activeApproach = _approachRoadRoute.value
                        val isRoadActive = (activeRoad != null || activeApproach != null)

                        if (isRoadActive) {
                            consecutiveOffGpxSamples = 0
                            if (_isOffGpxTrack.value) _isOffGpxTrack.value = false

                            // Recalcular automáticamente SOLO cuando vas en ruta activa
                            if (_isNavigating.value) {
                                val activeCalculated = activeRoad ?: activeApproach
                                val baseThreshold = if (activeCalculated?.isOfflineFallback == true) 160.0 else 50.0
                                val accAllowance = if (telemetry.horizontalAccuracyM in 1.0..120.0) {
                                    telemetry.horizontalAccuracyM * 1.4
                                } else {
                                    0.0
                                }
                                val thresholdM = maxOf(baseThreshold, accAllowance)
                                val nowMs = Clock.System.now().toEpochMilliseconds()
                                val isCalcBusy = _isCalculatingDestinationRoute.value || _isCalculatingApproach.value
                                if (!isCalcBusy && progress.offTrackMeters > thresholdM) {
                                    consecutiveOffRoadSamples++
                                    if (consecutiveOffRoadSamples >= 2 && nowMs - lastAutoRecalcMs >= 8_000L) {
                                        consecutiveOffRoadSamples = 0
                                        lastAutoRecalcMs = nowMs
                                        if (activeRoad != null && _activeLoopSpec.value == null) {
                                            _searchPin.value?.let { dest ->
                                                calculateRouteToSearchPin(
                                                    dest = dest,
                                                    autoShareWithGroup = false,
                                                    isAutoRecalculate = true
                                                )
                                            }
                                        } else if (activeApproach != null) {
                                            calculateApproachToGPX(
                                                toNearestPoint = (lastApproachTarget == ApproachTarget.NEAREST),
                                                autoStart = false,
                                                target = lastApproachTarget,
                                                isAutoRecalculate = true
                                            )
                                        }
                                    }
                                } else if (progress.offTrackMeters <= 32.0) {
                                    consecutiveOffRoadSamples = 0
                                }
                            } else {
                                consecutiveOffRoadSamples = 0
                            }
                        } else {
                            // Track GPX activo (sin ruta de carretera ni enlace activo)
                            consecutiveOffRoadSamples = 0
                            val accGpxAllowance = if (telemetry.horizontalAccuracyM in 1.0..45.0) {
                                telemetry.horizontalAccuracyM * 1.15
                            } else {
                                0.0
                            }
                            val userGpxThreshold = _appDisplaySettings.value.gpxOffTrackThresholdMeters.toDouble().coerceIn(20.0, 200.0)
                            val enterThreshold = maxOf(userGpxThreshold, accGpxAllowance)
                            val exitThreshold = (userGpxThreshold * 0.62).coerceAtLeast(15.0)
                            if (!_isOffGpxTrack.value) {
                                if (progress.offTrackMeters >= enterThreshold) {
                                    consecutiveOffGpxSamples++
                                    if (consecutiveOffGpxSamples >= 2) {
                                        _isOffGpxTrack.value = true
                                    }
                                } else {
                                    consecutiveOffGpxSamples = 0
                                }
                            } else if (progress.offTrackMeters <= exitThreshold) {
                                consecutiveOffGpxSamples = 0
                                _isOffGpxTrack.value = false
                            }
                        }
                    } else {
                        _trackProgress.value = null
                        consecutiveOffRoadSamples = 0
                        consecutiveOffGpxSamples = 0
                        if (_isOffGpxTrack.value) _isOffGpxTrack.value = false
                    }
                }
            }
        }

        // Refresco reactivo de notificaciones del móvil para vista previa y expiración automática
        scope.launch {
            PhoneNotificationCenter.activeNotification.collectLatest { notif ->
                if (notif != null) {
                    if (_isBikeSheetOpen.value) {
                        refreshStaticPreview()
                    }
                    while (isActive) {
                        val current = PhoneNotificationCenter.getActiveNotification()
                        if (current == null) {
                            if (_isBikeSheetOpen.value) refreshStaticPreview()
                            break
                        }
                        delay(250L)
                        if (_isBikeSheetOpen.value) {
                            refreshStaticPreview()
                        }
                    }
                } else if (_isBikeSheetOpen.value) {
                    refreshStaticPreview()
                }
            }
        }

        // Reenviar avisos críticos del grupo y tracks recibidos al banner temporal del TFT
        scope.launch {
            groupManager.sharedTrack.collect { track ->
                if (track != null && !track.isFromSelf && track.id != lastNotifiedSharedTrackId) {
                    lastNotifiedSharedTrackId = track.id
                    PhoneNotificationCenter.postNotification(
                        appName = "Grupo EnduLink",
                        title = if (track.isDestination) {
                            "${track.senderName} puso un destino"
                        } else {
                            "${track.senderName} compartió un track"
                        },
                        text = "${track.name} (${(track.distanceKm * 10.0).roundToInt() / 10.0} km)",
                        category = TftNotificationCategory.NAVIGATION,
                        key = "grp_track_${track.id}"
                    )
                }
            }
        }

        scope.launch {
            groupManager.members.collect { membersList ->
                val activeIds = HashSet<String>(membersList.size)
                for (member in membersList) {
                    activeIds.add(member.id)
                    val prev = lastNotifiedMemberAlerts[member.id]
                    if (member.hasActiveTftAlert) {
                        val curPair = member.status to member.statusMessage
                        if (prev != curPair) {
                            lastNotifiedMemberAlerts[member.id] = curPair
                            if (!_bikeMapConfig.value.showGroupAlertsOnTft) {
                                val category = when (member.status) {
                                    RiderStatus.SOS, RiderStatus.MECHANICAL -> TftNotificationCategory.ALERT
                                    else -> TftNotificationCategory.APP
                                }
                                val accent = when (member.status) {
                                    RiderStatus.SOS -> 0xFFFF3B30L
                                    RiderStatus.MECHANICAL -> 0xFFFF6B00L
                                    RiderStatus.STOPPED_WAIT -> 0xFFFFCC00L
                                    else -> 0xFF00D4FFL
                                }
                                val distText = riderTelemetry.value.coordinate?.let {
                                    " · a ${GroupTftLayout.formatCompactDistance(it.distanceTo(member.coordinate))}"
                                }.orEmpty()
                                val body = member.statusMessage.ifBlank { "${member.status.shortLabel}$distText" }
                                PhoneNotificationCenter.postNotification(
                                    appName = "Grupo · ${member.status.shortLabel}",
                                    title = member.name,
                                    text = body,
                                    category = category,
                                    accentArgb = accent,
                                    key = "grp_alert_${member.id}_${member.status.raw}"
                                )
                            }
                        }
                    } else {
                        lastNotifiedMemberAlerts.remove(member.id)
                    }
                }
                val it = lastNotifiedMemberAlerts.keys.iterator()
                while (it.hasNext()) {
                    if (!activeIds.contains(it.next())) it.remove()
                }
            }
        }
    }

    /** Ruta activa en navegación: Destino buscado > Enlace > GPX seleccionado */
    val activeNavigationRoute: GPXRoute?
        get() {
            destinationRoadRoute?.let { return it.asGPXRoute }
            _approachRoadRoute.value?.let { return it.asGPXRoute }
            return selectedRoute?.takeIf { it.isVisible }
        }

    val hasSelectableRouteToStart: Boolean
        get() = destinationRoadRoute != null || (selectedRoute?.isVisible == true)

    fun start() {
        locationProvider.startTracking()
        syncHeadingSensorRate()
        updateBackgroundKeepAlive()
    }

    private fun syncHeadingSensorRate() {
        locationProvider.setHeadingFastMode(_followMode.value == MapFollowMode.FOLLOW_HEADING)
    }

    private fun ipv4SubnetPrefix(ip: String?): String? {
        val clean = ip?.trim()?.removePrefix("::ffff:") ?: return null
        val parts = clean.split(".")
        return if (parts.size == 4) "${parts[0]}.${parts[1]}.${parts[2]}." else null
    }

    private fun isStillOnActiveBikeNetwork(snap: WifiSnapshot?): Boolean {
        if (snap == null) return false
        if (snap.isLikelyBikeWifi(_bikeQr.value, lastConnectedBikeGateway)) return true
        val activeRemote = bikeLink?.lastBikeIp ?: lastConnectedBikeIp
        val phonePrefix = ipv4SubnetPrefix(snap.phoneIP)
        val bikePrefix = ipv4SubnetPrefix(activeRemote)
        return phonePrefix != null && phonePrefix == bikePrefix
    }

    private fun onPlatformWifiChanged() {
        scope.launch(Dispatchers.IO) {
            val snap = getWifiSnapshot()
            _wifiSnapshot.value = snap
            val link = bikeLink ?: return@launch
            if (!link.isOpen) return@launch

            val onBikeWifi = isStillOnActiveBikeNetwork(snap)
            val curState = _bikeState.value
            if (!onBikeWifi && (curState == BikeState.SHOWING || curState == BikeState.GREETED)) {
                // Debounce breve para ignorar micro-cortes de renovación DHCP o bloqueo de pantalla
                delay(850L)
                val rechecked = getWifiSnapshot()
                _wifiSnapshot.value = rechecked
                val stillActive = (_bikeState.value == BikeState.SHOWING || _bikeState.value == BikeState.GREETED)
                if (link.isOpen && stillActive && !isStillOnActiveBikeNetwork(rechecked)) {
                    logBike("Cambio de Wi-Fi confirmado sin red de la moto · Reiniciando sesión TCP...")
                    link.dropActiveSession("Wi-Fi de la moto desconectado")
                }
            } else if (curState == BikeState.LISTENING && snap != null) {
                bikeSearchResetAtMs = Clock.System.now().toEpochMilliseconds()
                forceImmediateKnock = true
                updateBackgroundKeepAlive()
                bikeSupervisorWake.trySend(Unit)
            }
        }
    }

    private fun updateBackgroundKeepAlive() {
        val isBikeOpen = bikeLink?.isOpen == true && _bikeState.value != BikeState.CLOSED
        val isBikeActiveOrSearching = _bikeState.value == BikeState.SHOWING ||
            _bikeState.value == BikeState.GREETED ||
            (_bikeState.value == BikeState.LISTENING && _bikeSearchRemainingSeconds.value != null)
        val inGroup = groupManager.activeRoomCode.value != null
        val isDownloadingOffline = _offlineProgress.value.isDownloading ||
            offlineRoutingStore.downloadProgress.value.isDownloading
        val shouldKeepAlive = _isNavigating.value || _isRecording.value || isBikeOpen || inGroup || isDownloadingOffline
        val shouldHighPowerGps = _isNavigating.value || _isRecording.value ||
            _bikeState.value == BikeState.SHOWING || _bikeState.value == BikeState.GREETED ||
            (inGroup && !groupManager.config.value.batterySaverMode)
        val highPowerKeepAlive = shouldHighPowerGps || isBikeActiveOrSearching || inGroup || isDownloadingOffline
        locationProvider.setHighPowerMode(shouldHighPowerGps)
        if (shouldKeepAlive) {
            BackgroundServiceController.startKeepAlive(
                highPower = highPowerKeepAlive,
                forOfflineDownload = isDownloadingOffline
            )
        } else {
            BackgroundServiceController.stopKeepAlive()
        }
    }

    fun restartLocation() {
        locationProvider.stopTracking()
        locationProvider.startTracking()
    }

    fun stop() {
        groupManager.shutdown()
        locationProvider.stopTracking()
        stopBikeStream()
        BackgroundServiceController.stopKeepAlive()
    }

    fun zoomIn() {
        setZoom(_mapZoom.value + 1.0)
    }

    fun zoomOut() {
        setZoom(_mapZoom.value - 1.0)
    }

    fun setZoom(zoom: Double) {
        _mapZoom.value = minOf(maxOf(zoom, 3.0), 20.0)
    }

    fun setCenter(coord: GeoCoord) {
        _mapCenter.value = coord
    }

    fun setHeading(heading: Double) {
        _mapHeading.value = (heading + 360.0) % 360.0
    }

    fun resetNorth() {
        _mapHeading.value = 0.0
        if (_followMode.value == MapFollowMode.FOLLOW_HEADING) {
            _followMode.value = MapFollowMode.FOLLOW
        }
        syncHeadingSensorRate()
    }

    fun setFollowMode(mode: MapFollowMode) {
        _followMode.value = mode
        syncHeadingSensorRate()
        if (mode != MapFollowMode.FREE) {
            riderTelemetry.value.coordinate?.let { _mapCenter.value = it }
        }
        if (mode == MapFollowMode.FOLLOW_HEADING) {
            if (locationProvider.hasLiveHeading) {
                _mapHeading.value = locationProvider.liveHeadingFlow.value
            } else if (riderTelemetry.value.hasValidHeading) {
                _mapHeading.value = riderTelemetry.value.headingDegrees
            }
        }
    }

    fun toggleOrientation() {
        when (_followMode.value) {
            MapFollowMode.FREE, MapFollowMode.FOLLOW -> setFollowMode(MapFollowMode.FOLLOW_HEADING)
            MapFollowMode.FOLLOW_HEADING -> {
                resetNorth()
                setFollowMode(MapFollowMode.FOLLOW)
            }
        }
    }

    fun centerOnUserLocation() {
        val nextMode = when (_followMode.value) {
            MapFollowMode.FREE -> MapFollowMode.FOLLOW
            MapFollowMode.FOLLOW -> MapFollowMode.FOLLOW_HEADING
            MapFollowMode.FOLLOW_HEADING -> MapFollowMode.FOLLOW
        }
        _followMode.value = nextMode
        syncHeadingSensorRate()
        riderTelemetry.value.coordinate?.let {
            _mapCenter.value = it
        }
        if (nextMode == MapFollowMode.FOLLOW_HEADING) {
            if (locationProvider.hasLiveHeading) {
                _mapHeading.value = locationProvider.liveHeadingFlow.value
            } else if (riderTelemetry.value.hasValidHeading) {
                _mapHeading.value = riderTelemetry.value.headingDegrees
            }
        } else if (nextMode == MapFollowMode.FOLLOW) {
            _mapHeading.value = 0.0
        }
        // Auto-zoom suave al piloto si la vista estaba alejada (1:1 con MotIOS spanMeters: 420)
        if (_mapZoom.value < 15.0) {
            setZoom(15.5)
        }
    }

    private fun persistSettings() {
        SettingsStore.saveSettings(
            layer = _selectedLayer.value,
            bikeConfig = _bikeMapConfig.value,
            bikeQr = _bikeQr.value,
            allowLocalLanTesting = _allowLocalLanTesting.value,
            groupConfig = groupManager.config.value,
            appDisplaySettings = _appDisplaySettings.value,
            rideSettings = _rideSettings.value,
            lastKnownCoordinate = lastPersistedCoord ?: riderTelemetry.value.coordinate,
            lastSeenWhatsNewVersion = _lastSeenWhatsNewVersion.value
        )
    }

    private fun recomputeRideInfo(forceSunRefresh: Boolean) {
        val settings = _rideSettings.value
        val activeGpx = selectedRoute?.takeIf {
            it.isVisible && destinationRoadRoute == null && _approachRoadRoute.value == null
        }
        val riderCoord = riderTelemetry.value.coordinate
        val rawTp = _trackProgress.value
        val effectiveTp = when {
            activeGpx == null -> null
            rawTp != null && (rawTp.routeId.isEmpty() || rawTp.routeId == activeGpx.id) -> rawTp
            riderCoord != null -> RouteNavigator.calculateProgress(activeGpx, riderCoord)
            else -> null
        }

        val progress = when {
            activeGpx == null || activeGpx.points.size < 2 || activeGpx.totalDistanceKm <= 0.01 -> null
            effectiveTp != null -> RouteProgressCalculator.computeProgress(activeGpx, effectiveTp)
            else -> RouteProgressInfo(
                traveledKm = 0.0,
                remainingKm = activeGpx.totalDistanceKm,
                totalKm = activeGpx.totalDistanceKm,
                percent = 0,
                fraction = 0f
            )
        }

        val slope = if (settings.showSlopeWarnings && activeGpx != null && effectiveTp != null) {
            RouteProgressCalculator.computeSlopeWarning(
                route = activeGpx,
                trackProgress = effectiveTp,
                thresholdPct = settings.slopeWarningThresholdPct
            )
        } else {
            null
        }

        val nowMs = Clock.System.now().toEpochMilliseconds()
        val refCoord = riderCoord ?: _mapCenter.value
        val movedFar = lastSunCalcCoord?.let { it.distanceTo(refCoord) > 1500.0 } ?: true
        val warnChanged = lastSunWarnMinutes != settings.sunsetWarningMinutes
        if (forceSunRefresh || cachedDaylight == null || movedFar || warnChanged || nowMs - lastSunCalcEpochMs >= 30_000L) {
            cachedDaylight = SunCalculator.compute(
                latitude = refCoord.latitude,
                longitude = refCoord.longitude,
                nowEpochMs = nowMs,
                warningMinutes = settings.sunsetWarningMinutes
            )
            lastSunCalcEpochMs = nowMs
            lastSunCalcCoord = refCoord
            lastSunWarnMinutes = settings.sunsetWarningMinutes
        }

        val activeRoad = destinationRoadRoute ?: _approachRoadRoute.value
        val nextTurn = if (settings.showNextTurnCue && _isNavigating.value) {
            activeRoad?.currentTurnCue(riderCoord)
                ?: TrackTurnAnalyzer.computeNextTurn(
                    route = activeGpx,
                    trackProgress = effectiveTp
                )
        } else {
            null
        }

        RideInfoHub.update {
            RideInfo(
                settings = settings,
                progress = progress,
                slope = slope,
                daylight = cachedDaylight,
                nextTurn = nextTurn
            )
        }
    }

    fun updateRideSettings(transform: (RideSettings) -> RideSettings) {
        val updated = transform(_rideSettings.value).normalized()
        _rideSettings.value = updated
        recomputeRideInfo(forceSunRefresh = true)
        persistSettings()
        refreshStaticPreview()
    }

    private fun syncBikeConfigWithDisplaySettings(display: AppDisplaySettings) {
        _bikeMapConfig.value = _bikeMapConfig.value.copy(
            tftHudFontScale = display.tftHudFontScale,
            showWaypointLabelsOnTft = display.showWaypointLabelsOnMap,
            gpxOffTrackThresholdMeters = display.gpxOffTrackThresholdMeters,
            trackStrokeScale = display.trackStrokeScale,
            showTrackDirectionArrows = display.showTrackDirectionArrows
        )
    }

    fun updateAppDisplaySettings(transform: (AppDisplaySettings) -> AppDisplaySettings) {
        val updated = transform(_appDisplaySettings.value).normalized()
        _appDisplaySettings.value = updated
        EnduPalette.applyAccentArgb(updated.accentColorArgb)
        syncBikeConfigWithDisplaySettings(updated)
        markTftSceneActive()
        persistSettings()
        refreshStaticPreview()
    }

    fun resetAppDisplaySettings() {
        val defaults = AppDisplaySettings()
        val rideDefaults = RideSettings()
        _appDisplaySettings.value = defaults
        _rideSettings.value = rideDefaults
        EnduPalette.applyAccentArgb(defaults.accentColorArgb)
        _bikeMapConfig.value = _bikeMapConfig.value.copy(
            showGpxOffTrackWarning = true,
            tftHudFontScale = defaults.tftHudFontScale,
            showWaypointLabelsOnTft = defaults.showWaypointLabelsOnMap,
            gpxOffTrackThresholdMeters = defaults.gpxOffTrackThresholdMeters,
            trackStrokeScale = defaults.trackStrokeScale,
            showTrackDirectionArrows = defaults.showTrackDirectionArrows,
            tftHudLayout = TftHudLayoutConfig()
        )
        markTftSceneActive()
        recomputeRideInfo(forceSunRefresh = true)
        persistSettings()
        refreshStaticPreview()
    }

    fun markWhatsNewSeen(version: String) {
        if (_lastSeenWhatsNewVersion.value == version) return
        _lastSeenWhatsNewVersion.value = version
        persistSettings()
    }

    fun setLayer(layer: MapLayer) {
        _selectedLayer.value = layer
        persistSettings()
    }

    fun toggleCrowFlies() {
        _crowFliesModeActive.value = !_crowFliesModeActive.value
    }

    fun dismissBanner() {
        _statusBannerMessage.value = null
    }

    // --- Búsqueda de Destinos y Rutas por Carretera (OSRM) ---

    fun selectSearchResult(
        item: SearchResultItem,
        keepWaypoints: Boolean = false,
        autoShareWithGroup: Boolean = true
    ) {
        // En MotIOS: seleccionar un destino desactiva el track GPX previo y calcula ruta
        _selectedRouteId.value = null
        _activeRouteFlow.value = null
        _approachRoadRoute.value = null
        _trackProgress.value = null
        _customRouteOrigin.value = null
        _activeLoopSpec.value = null
        _destinationRouteOptions.value = emptyList()
        _selectedDestinationOptionIndex.value = 0
        if (!keepWaypoints) {
            _intermediateWaypoints.value = emptyList()
        }
        _searchPin.value = item
        _followMode.value = MapFollowMode.FREE

        // Centrar temporalmente en el destino
        _mapCenter.value = item.coordinate

        calculateRouteToSearchPin(item, autoShareWithGroup = autoShareWithGroup)
    }

    fun setRouteTerrainProfile(profile: RouteTerrainProfile) {
        if (_selectedRouteProfile.value == profile) return
        _selectedRouteProfile.value = profile
        val activeLoop = _activeLoopSpec.value
        val activeDest = _searchPin.value
        when {
            activeLoop != null -> {
                calculateLoopRouteInternal(
                    originPin = activeLoop.first,
                    targetKm = activeLoop.second,
                    direction = activeLoop.third,
                    profile = profile
                )
            }
            activeDest != null -> {
                calculateRouteToSearchPin(
                    dest = activeDest,
                    autoShareWithGroup = false,
                    isAutoRecalculate = false
                )
            }
        }
    }

    fun openRouteGenerator(initialIsLoop: Boolean = false) {
        _generatorIsLoop.value = initialIsLoop
        _showRouteGenerator.value = true
    }

    fun closeRouteGenerator() {
        _showRouteGenerator.value = false
    }

    fun setGeneratorIsLoop(isLoop: Boolean) {
        _generatorIsLoop.value = isLoop
    }

    fun setGeneratorOriginPin(item: SearchResultItem?) {
        _generatorOriginPin.value = item
    }

    fun setGeneratorDestPin(item: SearchResultItem?) {
        _generatorDestPin.value = item
    }

    fun setGeneratorLoopKm(km: Int) {
        _generatorLoopKm.value = km.coerceIn(15, 250)
    }

    fun setGeneratorLoopDirection(direction: LoopDirection) {
        _generatorLoopDirection.value = direction
    }

    fun generateCustomRoute() {
        val profile = _selectedRouteProfile.value
        val gps = riderTelemetry.value.coordinate ?: _mapCenter.value
        val originPin = _generatorOriginPin.value ?: SearchResultItem(
            title = "Mi ubicación",
            subtitle = PlaceSearchEngine.formatCoord(gps),
            coordinate = gps,
            distanceKm = 0.0
        )

        if (_generatorIsLoop.value) {
            val km = _generatorLoopKm.value
            val dir = _generatorLoopDirection.value
            _selectedRouteId.value = null
            _activeRouteFlow.value = null
            _approachRoadRoute.value = null
            _trackProgress.value = null
            _intermediateWaypoints.value = emptyList()
            _customRouteOrigin.value = originPin
            _showRouteGenerator.value = false
            calculateLoopRouteInternal(originPin, km, dir, profile)
        } else {
            val destPin = _generatorDestPin.value
            if (destPin == null) {
                showPlatformToast("Selecciona un destino (Punto B) para generar la ruta")
                return
            }
            _selectedRouteId.value = null
            _activeRouteFlow.value = null
            _approachRoadRoute.value = null
            _trackProgress.value = null
            _activeLoopSpec.value = null
            _customRouteOrigin.value = _generatorOriginPin.value
            _destinationRouteOptions.value = emptyList()
            _selectedDestinationOptionIndex.value = 0
            _searchPin.value = destPin
            _followMode.value = MapFollowMode.FREE
            _mapCenter.value = destPin.coordinate
            _showRouteGenerator.value = false
            calculateRouteToSearchPin(destPin, autoShareWithGroup = true, isAutoRecalculate = false)
        }
    }

    private fun calculateLoopRouteInternal(
        originPin: SearchResultItem,
        targetKm: Int,
        direction: LoopDirection,
        profile: RouteTerrainProfile
    ) {
        routeCalcJob?.cancel()
        val loopTitle = "Loop ${profile.shortLabel} (${targetKm} km)"
        _activeLoopSpec.value = Triple(originPin, targetKm, direction)
        _searchPin.value = SearchResultItem(
            title = loopTitle,
            subtitle = "${originPin.title} · ${profile.difficultyBadge}",
            coordinate = originPin.coordinate,
            distanceKm = targetKm.toDouble()
        )
        _destinationRouteOptions.value = emptyList()
        _selectedDestinationOptionIndex.value = 0
        _isCalculatingDestinationRoute.value = true
        _followMode.value = MapFollowMode.FREE

        routeCalcJob = scope.launch {
            try {
                val routes = RoadRouter.generateLoopRoutes(
                    origin = originPin.coordinate,
                    originName = originPin.title,
                    targetDistanceKm = targetKm.toDouble(),
                    profile = profile,
                    direction = direction
                )
                _destinationRouteOptions.value = routes
                _selectedDestinationOptionIndex.value = 0
                _trackProgress.value = null
                consecutiveOffRoadSamples = 0
                _isCalculatingDestinationRoute.value = false

                val first = routes.firstOrNull()
                if (first != null) {
                    fitCoordinates(first.coordinates)
                    if (first.isOfflineFallback) {
                        _statusBannerMessage.value = "Sin cobertura · Loop aproximado en modo offline"
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _isCalculatingDestinationRoute.value = false
                val detail = e.message?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""
                _statusBannerMessage.value = "No se pudo generar el loop$detail"
            }
        }
    }

    fun saveActiveCalculatedRouteAsTrack(customName: String? = null): GPXRoute? {
        val roadRoute = destinationRoadRoute ?: return null
        val source = roadRoute.asGPXRoute
        val now = Clock.System.now().toEpochMilliseconds()
        val finalName = customName?.trim()?.takeIf { it.isNotBlank() } ?: source.name
        val savedRoute = source.copy(
            id = "gen_${now}_${kotlin.math.abs(finalName.hashCode())}",
            name = finalName,
            fileName = "${finalName.replace(" ", "_").take(32)}.gpx",
            importedAtEpochMs = now,
            color = roadRoute.profile.trackColor,
            isVisible = true,
            notes = "${roadRoute.profile.title} (${roadRoute.profile.difficultyBadge}) · ${(roadRoute.distanceKm * 10.0).roundToInt() / 10.0} km"
        )
        addRoute(savedRoute)
        selectRoute(savedRoute, fitToBounds = true, autoShareWithGroup = false)
        _statusBannerMessage.value = "Ruta guardada en Tracks: $finalName"
        return savedRoute
    }

    /**
     * Marcado de un punto en el mapa tras una pulsación larga del usuario.
     */
    fun onMapLongPress(coord: GeoCoord) {
        val riderPos = riderTelemetry.value.coordinate
        val initialDist = riderPos?.let { it.distanceTo(coord) / 1000.0 }
        val initialItem = SearchResultItem(
            title = "Punto seleccionado",
            subtitle = PlaceSearchEngine.formatCoord(coord),
            coordinate = coord,
            distanceKm = initialDist
        )
        _droppedPin.value = initialItem

        // Geocodificación inversa en segundo plano
        scope.launch {
            val resolved = PlaceSearchEngine.reverseGeocode(coord, riderPos)
            if (_droppedPin.value?.coordinate == coord) {
                _droppedPin.value = resolved
            }
        }
    }

    fun clearDroppedPin() {
        _droppedPin.value = null
    }

    fun setDroppedPinAsDestination() {
        val pin = _droppedPin.value ?: return
        _droppedPin.value = null
        selectSearchResult(pin)
    }

    fun addDroppedPinAsStop() {
        val pin = _droppedPin.value ?: return
        _droppedPin.value = null
        addIntermediateWaypoint(pin)
    }

    /**
     * Añade una parada intermedia a la ruta activa (estilo Google Maps).
     */
    fun addIntermediateWaypoint(item: SearchResultItem) {
        val current = _intermediateWaypoints.value.toMutableList()
        current.add(item)
        _intermediateWaypoints.value = current

        val dest = _searchPin.value
        val route = selectedRoute
        if (dest != null) {
            calculateRouteToSearchPin(dest)
        } else if (route != null) {
            calculateApproachToGPX(target = lastApproachTarget, autoStart = false)
        } else {
            // Si aún no había destino ni track, este primer punto pasa a ser el destino
            selectSearchResult(item)
        }
    }

    fun removeIntermediateWaypoint(index: Int) {
        val current = _intermediateWaypoints.value.toMutableList()
        if (index in current.indices) {
            current.removeAt(index)
            _intermediateWaypoints.value = current
            val dest = _searchPin.value
            val route = selectedRoute
            if (dest != null) {
                calculateRouteToSearchPin(dest)
            } else if (route != null) {
                if (_intermediateWaypoints.value.isEmpty()) {
                    _approachRoadRoute.value = null
                } else {
                    calculateApproachToGPX(target = lastApproachTarget, autoStart = false)
                }
            }
        }
    }

    fun calculateRouteToSearchPin(
        dest: SearchResultItem,
        autoShareWithGroup: Boolean = true,
        isAutoRecalculate: Boolean = false
    ) {
        routeCalcJob?.cancel()
        val origin = if (isAutoRecalculate) {
            riderTelemetry.value.coordinate ?: _mapCenter.value
        } else {
            _customRouteOrigin.value?.coordinate ?: riderTelemetry.value.coordinate ?: _mapCenter.value
        }
        val profile = _selectedRouteProfile.value
        val waypoints = _intermediateWaypoints.value.map { it.coordinate }
        _isCalculatingDestinationRoute.value = true
        if (isAutoRecalculate) {
            _statusBannerMessage.value = "Recalculando ruta..."
        }

        routeCalcJob = scope.launch {
            try {
                val routes = RoadRouter.calculateRoutesWithProfile(
                    origin = origin,
                    destination = dest.coordinate,
                    destinationName = dest.title,
                    waypoints = waypoints,
                    profile = profile,
                    requestAlternatives = !isAutoRecalculate && !_isNavigating.value && waypoints.isEmpty()
                )
                _destinationRouteOptions.value = routes
                _selectedDestinationOptionIndex.value = 0
                _trackProgress.value = null
                consecutiveOffRoadSamples = 0
                _isCalculatingDestinationRoute.value = false

                val first = routes.firstOrNull()
                if (first != null) {
                    if (!isAutoRecalculate) {
                        fitCoordinates(first.coordinates)
                    }
                    if (!isAutoRecalculate && first.isOfflineFallback) {
                        _statusBannerMessage.value = "Sin red ni datos de rutas offline aquí · Enlace directo (${(first.distanceKm * 10.0).roundToInt() / 10.0} km)"
                    }
                    if (!isAutoRecalculate && autoShareWithGroup && groupManager.activeRoomCode.value != null) {
                        groupManager.shareRoute(
                            route = first.asGPXRoute,
                            isDestination = true,
                            destinationCoord = dest.coordinate
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _isCalculatingDestinationRoute.value = false
                if (!isAutoRecalculate) {
                    val detail = e.message?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""
                    _statusBannerMessage.value = "No se pudo calcular la ruta$detail"
                }
            }
        }
    }

    fun selectDestinationAlternative(index: Int) {
        if (index in _destinationRouteOptions.value.indices) {
            _selectedDestinationOptionIndex.value = index
            _trackProgress.value = null
            val chosen = _destinationRouteOptions.value.getOrNull(index)
            val destCoord = _searchPin.value?.coordinate ?: chosen?.coordinates?.lastOrNull()
            if (chosen != null && groupManager.activeRoomCode.value != null) {
                groupManager.shareRoute(
                    route = chosen.asGPXRoute,
                    isDestination = true,
                    destinationCoord = destCoord
                )
            }
        }
    }

    fun clearSearchAndDestinationRoute() {
        routeCalcJob?.cancel()
        _isCalculatingDestinationRoute.value = false
        _searchPin.value = null
        _droppedPin.value = null
        _customRouteOrigin.value = null
        _activeLoopSpec.value = null
        _intermediateWaypoints.value = emptyList()
        _destinationRouteOptions.value = emptyList()
        _selectedDestinationOptionIndex.value = 0
        _trackProgress.value = null
        consecutiveOffRoadSamples = 0
        consecutiveOffGpxSamples = 0
        _isOffGpxTrack.value = false
        if (_isNavigating.value && selectedRoute == null) {
            stopNavigation()
        }
    }

    fun clearDestination() {
        clearSearchAndDestinationRoute()
    }

    // --- Navegación Activa (Iniciar / Parar) ---

    fun requestStartNavigation() {
        if (destinationRoadRoute != null || _approachRoadRoute.value != null) {
            startNavigation()
            return
        }
        val route = selectedRoute
        val gps = riderTelemetry.value.coordinate
        if (route != null && route.isVisible && gps != null) {
            val offMeters = route.points.minOfOrNull { it.coordinate.distanceTo(gps) } ?: 0.0
            if (offMeters > 250.0) {
                // Ofrecer enlace si está lejos
                calculateApproachToGPX(toNearestPoint = true, autoStart = true)
                return
            }
        }
        startNavigation()
    }

    fun startNavigation() {
        val committed = commitRouteSelection(
            options = _destinationRouteOptions.value,
            selectedIndex = _selectedDestinationOptionIndex.value
        )
        if (committed.size != _destinationRouteOptions.value.size) {
            _destinationRouteOptions.value = committed
            _selectedDestinationOptionIndex.value = 0
        }
        _isNavigating.value = true
        consecutiveOffRoadSamples = 0
        updateBackgroundKeepAlive()
        setFollowMode(MapFollowMode.FOLLOW)
        riderTelemetry.value.coordinate?.let {
            _mapCenter.value = it
            setZoom(16.0)
        }
    }

    fun stopNavigation() {
        _isNavigating.value = false
        consecutiveOffRoadSamples = 0
        updateBackgroundKeepAlive()
        setFollowMode(MapFollowMode.FREE)
    }

    // --- Enlace a Track GPX ---

    fun calculateApproachToGPX(
        toNearestPoint: Boolean = true,
        autoStart: Boolean = false,
        target: ApproachTarget = if (toNearestPoint) ApproachTarget.NEAREST else ApproachTarget.START,
        isAutoRecalculate: Boolean = false
    ) {
        val route = selectedRoute ?: return
        if (route.points.isEmpty()) return
        lastApproachTarget = target
        val gps = riderTelemetry.value.coordinate ?: _mapCenter.value
        val targetCoord = when (target) {
            ApproachTarget.START -> route.points.first().coordinate
            ApproachTarget.FINISH -> route.points.last().coordinate
            ApproachTarget.NEAREST -> route.points.minByOrNull { it.coordinate.distanceTo(gps) }?.coordinate ?: route.points.first().coordinate
        }
        val destLabel = when (target) {
            ApproachTarget.START -> "Inicio de ${route.name}"
            ApproachTarget.FINISH -> "Final de ${route.name}"
            ApproachTarget.NEAREST -> "Enlace a ${route.name}"
        }

        approachCalcJob?.cancel()
        _isCalculatingApproach.value = true
        if (isAutoRecalculate) {
            _statusBannerMessage.value = "Recalculando enlace..."
        }
        approachCalcJob = scope.launch {
            try {
                val waypoints = _intermediateWaypoints.value.map { it.coordinate }
                val routes = RoadRouter.calculateMultiWaypointRoute(
                    origin = gps,
                    waypoints = waypoints,
                    destination = targetCoord,
                    destinationName = destLabel,
                    requestAlternatives = false,
                    color = TrackColor.CYAN,
                    customSingleLabel = "Enlace"
                )
                val firstApproach = routes.firstOrNull()
                _approachRoadRoute.value = firstApproach
                _trackProgress.value = null
                consecutiveOffRoadSamples = 0
                consecutiveOffGpxSamples = 0
                _isOffGpxTrack.value = false
                _isCalculatingApproach.value = false

                if (!isAutoRecalculate && firstApproach?.isOfflineFallback == true) {
                    _statusBannerMessage.value = "Sin red ni datos de rutas offline aquí · Enlace directo (${(firstApproach.distanceKm * 10.0).roundToInt() / 10.0} km)"
                } else if (isAutoRecalculate && firstApproach != null && !firstApproach.isOfflineFallback) {
                    _statusBannerMessage.value = "Enlace recalculado: ${(firstApproach.distanceKm * 10.0).roundToInt() / 10.0} km (~${firstApproach.expectedMinutes} min)"
                }

                if (!isAutoRecalculate) {
                    if (autoStart) {
                        startNavigation()
                    } else {
                        val allCoords = (firstApproach?.coordinates ?: emptyList()) + route.points.map { it.coordinate }
                        fitCoordinates(allCoords)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _isCalculatingApproach.value = false
                if (!isAutoRecalculate) {
                    val detail = e.message?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""
                    _statusBannerMessage.value = "No se pudo calcular el enlace$detail"
                    if (autoStart) startNavigation()
                }
            }
        }
    }

    fun clearApproachRoute() {
        approachCalcJob?.cancel()
        _isCalculatingApproach.value = false
        _approachRoadRoute.value = null
        _trackProgress.value = null
        consecutiveOffRoadSamples = 0
    }

    // --- Rutas GPX ---

    fun addRoute(route: GPXRoute) {
        val current = _routes.value.toMutableList()
        current.add(route)
        _routes.value = current
        saveRoutesAsync(current)
    }

    fun shareRoute(route: GPXRoute) {
        shareGPXFile(route.name, route.toGPXXml())
    }

    fun addAndActivateRoute(route: GPXRoute) {
        addRoute(route)
        selectRoute(route)
    }

    fun importGPXContent(name: String, content: String, autoShareWithGroup: Boolean = true) {
        if (content.length > 250_000) {
            _statusBannerMessage.value = "Importando GPX ($name)..."
        }
        scope.launch(Dispatchers.Default) {
            try {
                val route = GPXParser.parse(content, fallbackName = name)
                // Precalcular caché de proyección en hilo de fondo antes de pintar en el mapa
                val cachedCoords = route.cachedCoordinates
                addRoute(route)
                selectRoute(route, fitToBounds = false, autoShareWithGroup = autoShareWithGroup)
                fitCoordinates(cachedCoords)
                val wptSuffix = if (route.waypoints.isNotEmpty()) " · ${route.waypoints.size} pts" else ""
                val msg = "Track importado: ${route.name} (${(route.totalDistanceKm * 10.0).roundToInt() / 10.0} km$wptSuffix)"
                _statusBannerMessage.value = msg
            } catch (e: Throwable) {
                val err = "Error importando GPX: ${e.message ?: "archivo demasiado grande o inválido"}"
                _statusBannerMessage.value = err
            }
        }
    }

    fun loadSampleRoute(name: String, gpxXml: String) {
        try {
            val route = GPXParser.parse(gpxXml, fallbackName = "$name.gpx")
            addRoute(route)
            if (_selectedRouteId.value == null) {
                selectRoute(route, autoShareWithGroup = false)
            }
        } catch (_: Exception) {}
    }

    fun selectRoute(route: GPXRoute, fitToBounds: Boolean = true, autoShareWithGroup: Boolean = true) {
        // Al seleccionar un GPX, limpiamos el destino de búsqueda
        clearSearchAndDestinationRoute()
        approachCalcJob?.cancel()
        _isCalculatingApproach.value = false
        _approachRoadRoute.value = null
        _trackProgress.value = null
        val latest = _routes.value.firstOrNull { it.id == route.id } ?: route
        _selectedRouteId.value = latest.id
        _activeRouteFlow.value = latest
        if (fitToBounds) {
            fitCoordinates(latest.cachedCoordinates)
        }
        if (autoShareWithGroup && groupManager.activeRoomCode.value != null) {
            groupManager.shareRoute(latest, isDestination = false)
        }
    }

    fun focusRouteOnMap(route: GPXRoute) {
        fitCoordinates(route.cachedCoordinates)
    }

    fun deselectRoute() {
        approachCalcJob?.cancel()
        _isCalculatingApproach.value = false
        _selectedRouteId.value = null
        _activeRouteFlow.value = null
        _approachRoadRoute.value = null
        _trackProgress.value = null
        consecutiveOffRoadSamples = 0
        consecutiveOffGpxSamples = 0
        _isOffGpxTrack.value = false
        if (_isNavigating.value && destinationRoadRoute == null) {
            stopNavigation()
        }
    }

    private fun updateStoredRoute(routeId: String, transform: (GPXRoute) -> GPXRoute): GPXRoute? {
        var modified: GPXRoute? = null
        val updatedList = _routes.value.map { existing ->
            if (existing.id == routeId) {
                transform(existing).also { modified = it }
            } else {
                existing
            }
        }
        _routes.value = updatedList
        if (modified != null) {
            saveRoutesAsync(updatedList)
            if (_selectedRouteId.value == routeId) {
                _activeRouteFlow.value = modified
            }
        }
        return modified
    }

    fun toggleRouteVisibility(route: GPXRoute) {
        val updated = updateStoredRoute(route.id) { it.copy(isVisible = !it.isVisible) } ?: return
        if (_selectedRouteId.value == route.id &&
            !updated.isVisible &&
            _isNavigating.value &&
            destinationRoadRoute == null &&
            _approachRoadRoute.value == null
        ) {
            stopNavigation()
        }
    }

    fun invertRoute(route: GPXRoute) {
        updateStoredRoute(route.id) { it.reversedRoute() } ?: return
        if (_selectedRouteId.value == route.id) {
            _trackProgress.value = null
        }
    }

    fun cycleRouteColor(route: GPXRoute) {
        updateStoredRoute(route.id) { it.copy(color = it.color.nextColor) }
    }

    fun setRouteColor(route: GPXRoute, color: TrackColor) {
        updateStoredRoute(route.id) { it.copy(color = color) }
    }

    fun updateRouteDetails(
        routeId: String,
        newName: String,
        newColor: TrackColor,
        newNotes: String,
        newIsVisible: Boolean? = null,
        newStrokeScale: Float? = null,
        newOpacity: Float? = null
    ) {
        updateStoredRoute(routeId) { existing ->
            val cleanedName = GPXParser.stripInvSuffix(newName.trim()).ifBlank { existing.name }
            existing.copy(
                name = cleanedName,
                color = newColor,
                notes = newNotes.trim(),
                isVisible = newIsVisible ?: existing.isVisible,
                strokeScale = (newStrokeScale ?: existing.strokeScale).coerceIn(0.65f, 1.80f),
                opacity = (newOpacity ?: existing.opacity).coerceIn(0.35f, 1.0f)
            )
        }?.let { updated ->
            if (_selectedRouteId.value == routeId &&
                !updated.isVisible &&
                _isNavigating.value &&
                destinationRoadRoute == null &&
                _approachRoadRoute.value == null
            ) {
                stopNavigation()
            }
            refreshStaticPreview()
        }
    }

    fun deleteRoute(route: GPXRoute) {
        if (_selectedRouteId.value == route.id) {
            deselectRoute()
        }
        val remaining = _routes.value.filter { it.id != route.id }
        _routes.value = remaining
        saveRoutesAsync(remaining)
    }

    fun fitActiveContentOnMap() {
        val coords = mutableListOf<GeoCoord>()
        destinationRoadRoute?.let { coords.addAll(it.coordinates) }
        _approachRoadRoute.value?.let { coords.addAll(it.coordinates) }
        selectedRoute?.takeIf { it.isVisible }?.let { coords.addAll(it.cachedCoordinates) }
        if (coords.isEmpty()) {
            _routes.value.filter { it.isVisible }.forEach { r -> coords.addAll(r.cachedCoordinates) }
        }
        if (coords.isNotEmpty()) {
            fitCoordinates(coords)
        }
    }

    fun fitCoordinates(coords: List<GeoCoord>) {
        if (coords.isEmpty()) return
        val minLat = coords.minOf { it.latitude }
        val maxLat = coords.maxOf { it.latitude }
        val minLon = coords.minOf { it.longitude }
        val maxLon = coords.maxOf { it.longitude }

        _mapCenter.value = GeoCoord((minLat + maxLat) / 2.0, (minLon + maxLon) / 2.0)
        _followMode.value = MapFollowMode.FREE

        val dLat = maxOf(0.005, maxLat - minLat)
        val dLon = maxOf(0.005, maxLon - minLon)
        val maxSpan = maxOf(dLat, dLon)

        val targetZoom = when {
            maxSpan > 2.0 -> 8.0
            maxSpan > 1.0 -> 9.0
            maxSpan > 0.5 -> 10.5
            maxSpan > 0.2 -> 12.0
            maxSpan > 0.08 -> 13.5
            maxSpan > 0.03 -> 14.5
            else -> 15.5
        }
        setZoom(targetZoom)
    }

    fun setScrubbedPoint(point: GPXPoint?) {
        _scrubbedPoint.value = point
        if (point != null) {
            _mapCenter.value = point.coordinate
        }
    }

    // --- Grabación REC ---

    fun startRecording() {
        trackRecorder.start()
        _isRecording.value = true
        _recordedCoords.value = emptyList()
        _recordingStats.value = Triple(0.0, 0.0, 0L)
        updateBackgroundKeepAlive()
    }

    fun getRecordingStats(): Triple<Double, Double, Long> {
        return Triple(trackRecorder.totalDistanceKm, trackRecorder.elevationGainM, trackRecorder.durationSeconds)
    }

    fun saveRecordedTrack(customName: String) {
        val pts = trackRecorder.stop()
        _isRecording.value = false
        _recordingStats.value = Triple(0.0, 0.0, 0L)
        updateBackgroundKeepAlive()
        if (pts.size >= 2) {
            val gpxText = trackRecorder.toGPXString(customName)
            try {
                val route = GPXParser.parse(gpxText, fallbackName = "$customName.gpx")
                addRoute(route)
                selectRoute(route)
                _statusBannerMessage.value = "Track guardado: ${route.name} (${(route.totalDistanceKm * 10.0).roundToInt() / 10.0} km)"
            } catch (_: Exception) {}
        } else {
            _statusBannerMessage.value = "Grabación descartada: menos de 2 puntos GPS registrados"
        }
        _recordedCoords.value = emptyList()
    }

    fun discardRecordedTrack() {
        trackRecorder.reset()
        _isRecording.value = false
        _recordingStats.value = Triple(0.0, 0.0, 0L)
        updateBackgroundKeepAlive()
        _recordedCoords.value = emptyList()
    }

    // --- Gestión Integral de Waypoints ---

    fun addWaypoint(
        name: String,
        symbol: String,
        coord: GeoCoord? = null,
        elevation: Double? = null
    ): GPXWaypoint {
        val pos = coord ?: riderTelemetry.value.coordinate ?: _mapCenter.value
        val now = Clock.System.now().toEpochMilliseconds()
        val marker = GPXWaypoint(
            id = "wpt_${now}_${(100..999).random()}",
            name = name.ifBlank { "Punto ${_quickMarkers.value.size + 1}" },
            latitude = pos.latitude,
            longitude = pos.longitude,
            elevation = elevation ?: riderTelemetry.value.altitudeM,
            symbol = symbol,
            createdAtEpochMs = now
        )
        val current = _quickMarkers.value.toMutableList()
        current.add(marker)
        _quickMarkers.value = current
        WaypointStore.saveWaypoints(current)
        refreshStaticPreview()
        return marker
    }

    fun addQuickMarker(name: String, symbol: String) {
        addWaypoint(name, symbol)
    }

    fun updateWaypoint(id: String, newName: String, newSymbol: String, newCoord: GeoCoord? = null) {
        val updated = _quickMarkers.value.map { wpt ->
            if (wpt.id == id) {
                wpt.copy(
                    name = newName,
                    symbol = newSymbol,
                    latitude = newCoord?.latitude ?: wpt.latitude,
                    longitude = newCoord?.longitude ?: wpt.longitude
                )
            } else {
                wpt
            }
        }
        _quickMarkers.value = updated
        WaypointStore.saveWaypoints(updated)
        refreshStaticPreview()
    }

    fun deleteWaypoint(id: String) {
        val updated = _quickMarkers.value.filter { it.id != id }
        _quickMarkers.value = updated
        WaypointStore.saveWaypoints(updated)
        refreshStaticPreview()
    }

    fun navigateToWaypoint(wpt: GPXWaypoint) {
        val riderPos = riderTelemetry.value.coordinate
        val dist = riderPos?.let { it.distanceTo(wpt.coordinate) / 1000.0 }
        val latStr = (wpt.latitude * 10000.0).roundToInt() / 10000.0
        val lonStr = (wpt.longitude * 10000.0).roundToInt() / 10000.0
        val item = SearchResultItem(
            title = wpt.name,
            subtitle = "$latStr, $lonStr",
            coordinate = wpt.coordinate,
            distanceKm = dist
        )
        selectSearchResult(item)
    }

    fun addWaypointAsStop(wpt: GPXWaypoint) {
        val riderPos = riderTelemetry.value.coordinate
        val dist = riderPos?.let { it.distanceTo(wpt.coordinate) / 1000.0 }
        val latStr = (wpt.latitude * 10000.0).roundToInt() / 10000.0
        val lonStr = (wpt.longitude * 10000.0).roundToInt() / 10000.0
        val item = SearchResultItem(
            title = wpt.name,
            subtitle = "$latStr, $lonStr",
            coordinate = wpt.coordinate,
            distanceKm = dist
        )
        addIntermediateWaypoint(item)
    }

    fun centerOnWaypoint(wpt: GPXWaypoint) {
        _mapCenter.value = wpt.coordinate
        _followMode.value = MapFollowMode.FREE
        setZoom(16.0)
    }

    // --- Pantalla Moto (Streaming H.264 / EasyConn) ---

    fun setBikeSheetOpen(open: Boolean) {
        _isBikeSheetOpen.value = open
        if (open) {
            _wifiSnapshot.value = getWifiSnapshot()
            refreshStaticPreview()
        }
    }

    fun connectToSavedBikeWifi() {
        val qr = _bikeQr.value ?: return
        manuallyStoppedOnCurrentBikeWifi = false
        startBikeStream()
        logBike("Guardando / conectando al Wi-Fi de la moto: ${qr.ssid}...")
        connectToBikeWifi(qr.ssid, qr.password) { ok, message ->
            logBike(message)
            if (ok) {
                _wifiSnapshot.value = getWifiSnapshot()
                startBikeStream()
            } else {
                _statusBannerMessage.value = message
            }
            showPlatformToast(message)
        }
    }

    fun startBikeStream() {
        manuallyStoppedOnCurrentBikeWifi = false
        val nowInitMs = Clock.System.now().toEpochMilliseconds()
        bikeSearchResetAtMs = nowInitMs
        forceImmediateKnock = true

        if (bikeLink?.isOpen == true) {
            _bikeSearchRemainingSeconds.value = 180
            updateBackgroundKeepAlive()
            bikeSupervisorWake.trySend(Unit)
            return
        }

        val card = PhoneCard(
            uuid = bikeCrypto.uuid,
            brand = "Google",
            model = "Pixel",
            osVersion = "14",
            bluetoothName = "EnduLink",
            screenWidth = 1080,
            screenHeight = 2400,
            publicKey = bikeCrypto.publicKeyBase64,
            sign = { bikeCrypto.sign(it) }
        )

        markTftSceneActive()
        val enc = PlatformH264Encoder(
            customBitrateKbps = { _bikeMapConfig.value.bitrateKbps },
            renderFrameRgba = { w, h -> renderTftFrame(w, h) },
            renderFrameBgraInts = { w, h -> renderTftFrameBgraInts(w, h) },
            renderFrameToNativeCanvas = { nativeCanvas, w, h -> renderTftFrameToNativeCanvas(nativeCanvas, w, h) },
            preferredEncoderMode = { _bikeMapConfig.value.androidVideoEncoderMode },
            preferSurfaceInAuto = { _bikeMapConfig.value.preferSurfaceInAuto },
            adaptiveIdleFpsEnabled = { _bikeMapConfig.value.adaptiveIdleFps },
            isMotionOrSceneActive = { isTftMotionOrSceneActive() },
            useExperimentalMainProfile = { _bikeMapConfig.value.experimentalMainProfile },
            onStats = { stats -> _encoderStats.value = stats },
            log = { logBike(it) }
        )
        encoder = enc

        val events = object : BikeEvents {
            override fun log(line: String) = logBike(line)
            override fun state(state: BikeState) {
                _bikeState.value = state
                if (state == BikeState.GREETED || state == BikeState.SHOWING) {
                    bikeLink?.lastBikeIp?.let { lastConnectedBikeIp = it }
                    (_wifiSnapshot.value ?: getWifiSnapshot())?.gatewayCandidateIP
                        ?.takeIf { it.isNotBlank() }
                        ?.let { lastConnectedBikeGateway = it }
                }
                if (state == BikeState.SHOWING || state == BikeState.GREETED || state == BikeState.CLOSED) {
                    _bikeSearchRemainingSeconds.value = null
                }
                updateBackgroundKeepAlive()
            }
            override fun gone(why: String) {
                bikeSearchResetAtMs = Clock.System.now().toEpochMilliseconds()
                forceImmediateKnock = true
                logBike("Sesión interrumpida ($why) · Esperando reconexión automática...")
                updateBackgroundKeepAlive()
                bikeSupervisorWake.trySend(Unit)
            }
        }

        rejectedIpsLock.withLock { rejectedIps.clear() }
        val link = BikeLink(
            card = card,
            picture = enc,
            events = events,
            allow = { fromIp, _ -> isAllowedBikeConnection(fromIp) }
        )
        bikeLink = link
        link.open()
        refreshStaticPreview()

        bikeSupervisorJob?.cancel()
        bikeSupervisorJob = scope.launch {
            val idleTimeoutMs = 180_000L // 3 minutos de búsqueda activa -> pasa a espera pasiva ligera sin WakeLock
            var lastKnockMs = 0L
            var lastWifiNudgeMs = 0L
            var knockRound = 0
            var pausedLogged = false
            var greetedSinceMs = 0L

            while (isActive && link.isOpen) {
                val curState = _bikeState.value
                val nowMs = Clock.System.now().toEpochMilliseconds()

                if (curState == BikeState.GREETED) {
                    if (greetedSinceMs == 0L) greetedSinceMs = nowMs
                    if (nowMs - greetedSinceMs >= 15_000L) {
                        logBike("Handshake TFT detenido en GREETED · Reintentando conexión...")
                        greetedSinceMs = 0L
                        forceImmediateKnock = true
                        link.dropActiveSession("Timeout esperando vídeo TFT")
                    }
                } else {
                    greetedSinceMs = 0L
                }

                if (curState == BikeState.SHOWING || curState == BikeState.GREETED) {
                    bikeSearchResetAtMs = nowMs
                    _bikeSearchRemainingSeconds.value = null
                    lastKnockMs = 0L
                    knockRound = 0
                    pausedLogged = false
                    withTimeoutOrNull(1000L) { bikeSupervisorWake.receive() }
                } else {
                    val snap = getWifiSnapshot()
                    if (snap != null) {
                        _wifiSnapshot.value = snap
                    }
                    val onBikeWifi = snap?.isLikelyBikeWifi(_bikeQr.value, lastConnectedBikeGateway) == true
                    if (onBikeWifi) {
                        // Mientras estemos conectados al Wi-Fi de la moto, mantener activo el intento de llamada
                        bikeSearchResetAtMs = nowMs
                        pausedLogged = false
                    }

                    val elapsedMs = (nowMs - bikeSearchResetAtMs).coerceAtLeast(0L)
                    if (!onBikeWifi && elapsedMs >= idleTimeoutMs) {
                        if (_bikeSearchRemainingSeconds.value != null) {
                            _bikeSearchRemainingSeconds.value = null
                            updateBackgroundKeepAlive()
                        }
                        if (!pausedLogged) {
                            pausedLogged = true
                            logBike("Búsqueda en espera ligera por ahorro de batería (puertos 10920-10922 y detector Wi-Fi siguen activos)")
                        }
                        // En modo espera seguimos refrescando la sugerencia Wi-Fi cada 30 s por si vuelve la moto
                        if (nowMs - lastWifiNudgeMs >= 30_000L) {
                            val savedQr = _bikeQr.value
                            if (savedQr != null) {
                                lastWifiNudgeMs = nowMs
                                nudgeBikeWifiReconnect(savedQr.ssid, savedQr.password)
                            }
                        }
                        withTimeoutOrNull(3000L) { bikeSupervisorWake.receive() }
                    } else {
                        if (pausedLogged || _bikeSearchRemainingSeconds.value == null) {
                            pausedLogged = false
                            _bikeSearchRemainingSeconds.value = ((idleTimeoutMs - elapsedMs) / 1000L).toInt().coerceAtLeast(1)
                            updateBackgroundKeepAlive()
                        } else {
                            _bikeSearchRemainingSeconds.value = ((idleTimeoutMs - elapsedMs) / 1000L).toInt().coerceAtLeast(1)
                        }

                        if (!onBikeWifi && nowMs - lastWifiNudgeMs >= 8_000L) {
                            val savedQr = _bikeQr.value
                            if (savedQr != null) {
                                lastWifiNudgeMs = nowMs
                                nudgeBikeWifiReconnect(savedQr.ssid, savedQr.password)
                            }
                        }

                        val knockIntervalMs = if (onBikeWifi) 1500L else 3500L
                        if (forceImmediateKnock || nowMs - lastKnockMs >= knockIntervalMs) {
                            val isFirstAttempt = (lastKnockMs == 0L || forceImmediateKnock)
                            forceImmediateKnock = false
                            lastKnockMs = nowMs
                            knockRound++

                            val detectedGateway = snap?.gatewayCandidateIP?.takeIf { it.isNotBlank() }
                            val rememberedIp = lastConnectedBikeIp?.takeIf { it.isNotBlank() }
                            val rememberedGateway = lastConnectedBikeGateway?.takeIf { it.isNotBlank() }
                            val useGatewayOnly = onBikeWifi && (detectedGateway != null || rememberedIp != null) && (knockRound % 3 != 0)
                            val knockCandidates = if (useGatewayOnly) {
                                listOfNotNull(detectedGateway, rememberedIp, rememberedGateway).distinct()
                            } else {
                                listOfNotNull(
                                    detectedGateway,
                                    rememberedIp,
                                    rememberedGateway,
                                    "192.168.43.1",
                                    "192.168.49.1",
                                    "192.168.169.1"
                                ).distinct()
                            }
                            val timeoutMs = if (useGatewayOnly) 800 else 650

                            for (candidateIp in knockCandidates) {
                                if (!link.isOpen || _bikeState.value != BikeState.LISTENING) break
                                if (isFirstAttempt) {
                                    logBike("Llamando a pantalla TFT (knock) en $candidateIp:10930...")
                                }
                                if (link.knock(
                                        bikeIP = candidateIp,
                                        interfaceName = snap?.interfaceName,
                                        timeoutMs = timeoutMs,
                                        quiet = !isFirstAttempt
                                    )
                                ) {
                                    break
                                }
                            }
                        }
                        withTimeoutOrNull(1000L) { bikeSupervisorWake.receive() }
                    }
                }
            }
        }
    }

    private fun isAllowedBikeConnection(fromIp: String): Boolean {
        if (_allowLocalLanTesting.value) return true
        val cleanIp = fromIp.removePrefix("::ffff:")
        val expectedGateway = _wifiSnapshot.value?.gatewayCandidateIP
        val allowed = cleanIp.isEmpty() ||
            (!expectedGateway.isNullOrEmpty() && cleanIp == expectedGateway) ||
            cleanIp == "127.0.0.1" ||
            cleanIp == "::1" ||
            cleanIp.endsWith(".1") ||
            cleanIp.startsWith("192.168.") ||
            cleanIp.startsWith("10.") ||
            cleanIp.startsWith("172.") ||
            cleanIp.startsWith("169.254.") ||
            cleanIp.startsWith("fe80:")
        if (!allowed) {
            val isNew = rejectedIpsLock.withLock { rejectedIps.add(cleanIp) }
            if (isNew) {
                val msg = "Conexión bloqueada ($cleanIp): activa «Aceptar conexión de simulador en red local»"
                _statusBannerMessage.value = msg
                showPlatformToast(msg)
            }
        }
        return allowed
    }

    fun stopBikeStream(reason: String? = null) {
        if (reason == null) {
            manuallyStoppedOnCurrentBikeWifi = true
        }
        bikeSupervisorJob?.cancel()
        bikeSupervisorJob = null
        _bikeSearchRemainingSeconds.value = null
        rejectedIpsLock.withLock { rejectedIps.clear() }
        bikeLink?.close()
        bikeLink = null
        encoder?.stop()
        encoder = null
        _bikeState.value = BikeState.CLOSED
        updateBackgroundKeepAlive()
        if (!reason.isNullOrBlank()) {
            _statusBannerMessage.value = reason
            showPlatformToast(reason)
        }
    }

    fun saveScannedQr(text: String): Boolean {
        val parsed = BikeQr.parse(text)
        if (parsed != null) {
            if (!parsed.hasValidWpaPassword) {
                logBike("Clave Wi-Fi inválida en QR (${parsed.password.length} caracteres)")
                return false
            }
            _bikeQr.value = parsed
            persistSettings()
            logBike("QR reconocido: ${parsed.name} (SSID: ${parsed.ssid})")
            _statusBannerMessage.value = "QR reconocido · Conectando a «${parsed.ssid}»..."
            startBikeStream()
            connectToBikeWifi(parsed.ssid, parsed.password) { ok, message ->
                logBike(message)
                if (ok) {
                    _wifiSnapshot.value = getWifiSnapshot()
                    bikeSearchResetAtMs = Clock.System.now().toEpochMilliseconds()
                    forceImmediateKnock = true
                    bikeSupervisorWake.trySend(Unit)
                } else {
                    _statusBannerMessage.value = message
                }
                showPlatformToast(message)
            }
            return true
        }
        return false
    }

    fun clearScannedQr() {
        _bikeQr.value = null
        persistSettings()
        logBike("QR Wi-Fi de la moto eliminado")
    }

    fun remainingRoadCoordinates(
        road: CalculatedRoadRoute,
        progress: TrackProgress? = _trackProgress.value
    ): List<GeoCoord> {
        val prog = progress ?: return road.coordinates
        val matchesRoute = prog.routeId.isEmpty() || prog.routeId == road.asGPXRoute.id
        if (!matchesRoute) return road.coordinates
        val shouldTrim = _isNavigating.value ||
            (_customRouteOrigin.value == null && prog.offTrackMeters <= 80.0)
        return if (shouldTrim) {
            RouteNavigator.trimRemainingCoordinates(
                coordinates = road.coordinates,
                progress = prog,
                expectedRouteId = road.asGPXRoute.id
            )
        } else {
            road.coordinates
        }
    }

    private data class TftRouteHudSnapshot(
        val roadRouteCoordinates: List<GeoCoord>?,
        val remainingKm: Double?,
        val remainingMinutes: Int?,
        val routeTypeLabel: String?,
        val nextInstruction: String?,
        val waypoints: List<GPXWaypoint>,
        val intermediateStops: List<GeoCoord>,
        val gpxOffTrackTarget: GeoCoord?,
        val gpxOffTrackMeters: Double?,
        val destinationPin: GeoCoord?
    )

    private fun buildTftRouteHudSnapshot(): TftRouteHudSnapshot {
        val activeRoad = destinationRoadRoute ?: _approachRoadRoute.value
        val progress = _trackProgress.value
        val remKm = progress?.remainingKm ?: activeRoad?.distanceKm ?: selectedRoute?.totalDistanceKm
        val remMinutes = activeRoad?.let { road ->
            val km = remKm ?: road.distanceKm
            val ratio = (km / road.distanceKm.coerceAtLeast(0.1)).coerceIn(0.0, 1.0)
            if (km <= 0.05) 0 else maxOf(1, (road.expectedMinutes * ratio).roundToInt())
        }
        val routeTypeLabel = when {
            destinationRoadRoute != null -> "RUTA"
            _approachRoadRoute.value != null -> "ENLACE"
            selectedRoute != null -> "TRACK"
            else -> null
        }
        val showOffGpx = _isOffGpxTrack.value &&
            activeRoad == null &&
            selectedRoute?.isVisible == true &&
            progress != null
        val visibleExtraWaypoints = if (selectedRoute == null) {
            _routes.value
                .filter { it.isVisible && it.waypoints.isNotEmpty() }
                .flatMap { it.waypoints }
        } else {
            emptyList()
        }
        val tftWaypoints = if (visibleExtraWaypoints.isEmpty()) {
            _quickMarkers.value
        } else {
            _quickMarkers.value + visibleExtraWaypoints
        }
        return TftRouteHudSnapshot(
            roadRouteCoordinates = activeRoad?.let { remainingRoadCoordinates(it, progress) },
            remainingKm = remKm,
            remainingMinutes = remMinutes,
            routeTypeLabel = routeTypeLabel,
            nextInstruction = activeRoad?.currentInstruction(riderTelemetry.value.coordinate),
            waypoints = tftWaypoints,
            intermediateStops = _intermediateWaypoints.value.map { it.coordinate },
            gpxOffTrackTarget = if (showOffGpx) progress?.projectedCoordinate else null,
            gpxOffTrackMeters = if (showOffGpx) progress?.offTrackMeters else null,
            destinationPin = _searchPin.value?.coordinate
        )
    }

    private val effectiveBikeLayer: MapLayer
        get() = _bikeMapConfig.value.mapLayerRaw?.let { MapLayer.fromRaw(it) } ?: _selectedLayer.value

    private fun renderTftFrameBgraInts(width: Int, height: Int): IntArray? {
        val snap = buildTftRouteHudSnapshot()
        val bikeLayer = effectiveBikeLayer
        val currentGroupMembers = groupManager.members.value
        val activeGroupCount = if (groupManager.activeRoomCode.value != null) currentGroupMembers.size + 1 else 0
        val activeNotif = if (_bikeMapConfig.value.showPhoneNotificationsOnTft) {
            PhoneNotificationCenter.getActiveNotification()
        } else {
            null
        }

        val bgraInts = bikeMapRenderer.renderBgraInts(
            width = width,
            height = height,
            config = _bikeMapConfig.value,
            rider = riderTelemetry.value,
            layer = bikeLayer,
            activeRoute = selectedRoute,
            roadRouteCoordinates = snap.roadRouteCoordinates,
            isNavigating = _isNavigating.value,
            remainingKm = snap.remainingKm,
            nextInstruction = snap.nextInstruction,
            waypoints = snap.waypoints,
            intermediateStops = snap.intermediateStops,
            remainingMinutes = snap.remainingMinutes,
            routeTypeLabel = snap.routeTypeLabel,
            groupMembers = currentGroupMembers,
            groupActiveCount = activeGroupCount,
            activeNotification = activeNotif,
            gpxOffTrackTarget = snap.gpxOffTrackTarget,
            gpxOffTrackMeters = snap.gpxOffTrackMeters,
            destinationPin = snap.destinationPin
        ) ?: return null

        if (_isBikeSheetOpen.value && ++previewDecimator % 15 == 0) {
            val preview = bikeMapRenderer.renderPreview(
                width = 296,
                height = 408,
                config = _bikeMapConfig.value,
                rider = riderTelemetry.value,
                layer = bikeLayer,
                activeRoute = selectedRoute,
                roadRouteCoordinates = snap.roadRouteCoordinates,
                isNavigating = _isNavigating.value,
                remainingKm = snap.remainingKm,
                nextInstruction = snap.nextInstruction,
                waypoints = snap.waypoints,
                intermediateStops = snap.intermediateStops,
                remainingMinutes = snap.remainingMinutes,
                routeTypeLabel = snap.routeTypeLabel,
                groupMembers = currentGroupMembers,
                groupActiveCount = activeGroupCount,
                activeNotification = activeNotif,
                gpxOffTrackTarget = snap.gpxOffTrackTarget,
                gpxOffTrackMeters = snap.gpxOffTrackMeters,
                destinationPin = snap.destinationPin
            )
            if (preview != null) {
                previewSeqLock.withLock { ++previewRequestSeq }
                _livePreviewBitmap.value = preview
            }
        }

        return bgraInts
    }

    private fun renderTftFrame(width: Int, height: Int): ByteArray? {
        val snap = buildTftRouteHudSnapshot()
        val bikeLayer = effectiveBikeLayer
        val currentGroupMembers = groupManager.members.value
        val activeGroupCount = if (groupManager.activeRoomCode.value != null) currentGroupMembers.size + 1 else 0
        val activeNotif = if (_bikeMapConfig.value.showPhoneNotificationsOnTft) {
            PhoneNotificationCenter.getActiveNotification()
        } else {
            null
        }

        val rgba = bikeMapRenderer.renderRgba(
            width = width,
            height = height,
            config = _bikeMapConfig.value,
            rider = riderTelemetry.value,
            layer = bikeLayer,
            activeRoute = selectedRoute,
            roadRouteCoordinates = snap.roadRouteCoordinates,
            isNavigating = _isNavigating.value,
            remainingKm = snap.remainingKm,
            nextInstruction = snap.nextInstruction,
            waypoints = snap.waypoints,
            intermediateStops = snap.intermediateStops,
            remainingMinutes = snap.remainingMinutes,
            routeTypeLabel = snap.routeTypeLabel,
            groupMembers = currentGroupMembers,
            groupActiveCount = activeGroupCount,
            activeNotification = activeNotif,
            gpxOffTrackTarget = snap.gpxOffTrackTarget,
            gpxOffTrackMeters = snap.gpxOffTrackMeters,
            destinationPin = snap.destinationPin
        )

        // Actualizar preview periódicamente en el mismo hilo tras renderRgba para evitar contención de lock
        if (_isBikeSheetOpen.value && ++previewDecimator % 15 == 0) {
            val preview = bikeMapRenderer.renderPreview(
                width = 296,
                height = 408,
                config = _bikeMapConfig.value,
                rider = riderTelemetry.value,
                layer = bikeLayer,
                activeRoute = selectedRoute,
                roadRouteCoordinates = snap.roadRouteCoordinates,
                isNavigating = _isNavigating.value,
                remainingKm = snap.remainingKm,
                nextInstruction = snap.nextInstruction,
                waypoints = snap.waypoints,
                intermediateStops = snap.intermediateStops,
                remainingMinutes = snap.remainingMinutes,
                routeTypeLabel = snap.routeTypeLabel,
                groupMembers = currentGroupMembers,
                groupActiveCount = activeGroupCount,
                activeNotification = activeNotif,
                gpxOffTrackTarget = snap.gpxOffTrackTarget,
                gpxOffTrackMeters = snap.gpxOffTrackMeters,
                destinationPin = snap.destinationPin
            )
            if (preview != null) {
                previewSeqLock.withLock { ++previewRequestSeq }
                _livePreviewBitmap.value = preview
            }
        }

        return rgba
    }

    private fun renderTftFrameToNativeCanvas(nativeCanvas: Any, width: Int, height: Int): Boolean {
        val snap = buildTftRouteHudSnapshot()
        val bikeLayer = effectiveBikeLayer
        val currentGroupMembers = groupManager.members.value
        val activeGroupCount = if (groupManager.activeRoomCode.value != null) currentGroupMembers.size + 1 else 0
        val activeNotif = if (_bikeMapConfig.value.showPhoneNotificationsOnTft) {
            PhoneNotificationCenter.getActiveNotification()
        } else {
            null
        }

        val drew = bikeMapRenderer.renderToNativeCanvas(
            nativeCanvas = nativeCanvas,
            width = width,
            height = height,
            config = _bikeMapConfig.value,
            rider = riderTelemetry.value,
            layer = bikeLayer,
            activeRoute = selectedRoute,
            roadRouteCoordinates = snap.roadRouteCoordinates,
            isNavigating = _isNavigating.value,
            remainingKm = snap.remainingKm,
            nextInstruction = snap.nextInstruction,
            waypoints = snap.waypoints,
            intermediateStops = snap.intermediateStops,
            remainingMinutes = snap.remainingMinutes,
            routeTypeLabel = snap.routeTypeLabel,
            groupMembers = currentGroupMembers,
            groupActiveCount = activeGroupCount,
            activeNotification = activeNotif,
            gpxOffTrackTarget = snap.gpxOffTrackTarget,
            gpxOffTrackMeters = snap.gpxOffTrackMeters,
            destinationPin = snap.destinationPin
        )

        if (drew && _isBikeSheetOpen.value && ++previewDecimator % 15 == 0) {
            val preview = bikeMapRenderer.renderPreview(
                width = 296,
                height = 408,
                config = _bikeMapConfig.value,
                rider = riderTelemetry.value,
                layer = bikeLayer,
                activeRoute = selectedRoute,
                roadRouteCoordinates = snap.roadRouteCoordinates,
                isNavigating = _isNavigating.value,
                remainingKm = snap.remainingKm,
                nextInstruction = snap.nextInstruction,
                waypoints = snap.waypoints,
                intermediateStops = snap.intermediateStops,
                remainingMinutes = snap.remainingMinutes,
                routeTypeLabel = snap.routeTypeLabel,
                groupMembers = currentGroupMembers,
                groupActiveCount = activeGroupCount,
                activeNotification = activeNotif,
                gpxOffTrackTarget = snap.gpxOffTrackTarget,
                gpxOffTrackMeters = snap.gpxOffTrackMeters,
                destinationPin = snap.destinationPin
            )
            if (preview != null) {
                previewSeqLock.withLock { ++previewRequestSeq }
                _livePreviewBitmap.value = preview
            }
        }
        return drew
    }

    private fun markTftSceneActive() {
        lastTftSceneActivityMs = Clock.System.now().toEpochMilliseconds()
    }

    private fun isTftMotionOrSceneActive(): Boolean {
        val nowMs = Clock.System.now().toEpochMilliseconds()
        val telemetry = riderTelemetry.value
        if (telemetry.speedKmh >= 2.0) {
            lastTftSceneActivityMs = nowMs
            lastIdleCheckSpeedKmh = telemetry.speedKmh
            return true
        }
        if (kotlin.math.abs(telemetry.speedKmh - lastIdleCheckSpeedKmh) >= 1.0) {
            lastIdleCheckSpeedKmh = telemetry.speedKmh
            lastTftSceneActivityMs = nowMs
            return true
        }
        val coord = telemetry.coordinate
        val prevCoord = lastIdleCheckCoord
        if (coord != null && (prevCoord == null ||
                kotlin.math.abs(coord.latitude - prevCoord.latitude) > 0.00002 ||
                kotlin.math.abs(coord.longitude - prevCoord.longitude) > 0.00002)
        ) {
            lastIdleCheckCoord = coord
            lastTftSceneActivityMs = nowMs
            return true
        }
        if (telemetry.hasValidHeading) {
            val prevHead = lastIdleCheckHeading
            if (prevHead.isNaN()) {
                lastIdleCheckHeading = telemetry.headingDegrees
            } else {
                val rawDiff = kotlin.math.abs(telemetry.headingDegrees - prevHead) % 360.0
                val angDiff = if (rawDiff > 180.0) 360.0 - rawDiff else rawDiff
                if (angDiff >= 3.0) {
                    lastIdleCheckHeading = telemetry.headingDegrees
                    lastTftSceneActivityMs = nowMs
                    return true
                }
            }
        }
        if (_bikeMapConfig.value.showPhoneNotificationsOnTft && PhoneNotificationCenter.getActiveNotification() != null) {
            return true
        }
        if (groupManager.activeRoomCode.value != null && groupManager.members.value.any { it.status.isAlert }) {
            return true
        }
        return (nowMs - lastTftSceneActivityMs) < 3_000L
    }

    fun setBikeZoom(zoom: Int) {
        _bikeMapConfig.value = _bikeMapConfig.value.copy(
            zoom = zoom.coerceIn(8, 18),
            autoZoomBySpeed = false
        )
        markTftSceneActive()
        persistSettings()
        refreshStaticPreview()
    }

    fun setBikeHudFontScale(scale: Float) {
        val clamped = scale.coerceIn(0.85f, 1.4f)
        markTftSceneActive()
        updateAppDisplaySettings { it.copy(tftHudFontScale = clamped) }
    }

    fun updateBikeTftHudLayout(transform: (TftHudLayoutConfig) -> TftHudLayoutConfig) {
        val updated = transform(_bikeMapConfig.value.tftHudLayout.normalized()).normalized()
        _bikeMapConfig.value = _bikeMapConfig.value.copy(tftHudLayout = updated)
        markTftSceneActive()
        persistSettings()
        refreshStaticPreview()
    }

    fun setAndroidVideoEncoderMode(mode: AndroidVideoEncoderMode) {
        if (_bikeMapConfig.value.androidVideoEncoderMode == mode) return
        _bikeMapConfig.value = _bikeMapConfig.value.copy(androidVideoEncoderMode = mode)
        markTftSceneActive()
        persistSettings()
    }

    fun setPreferSurfaceInAuto(enabled: Boolean) {
        if (_bikeMapConfig.value.preferSurfaceInAuto == enabled) return
        _bikeMapConfig.value = _bikeMapConfig.value.copy(preferSurfaceInAuto = enabled)
        markTftSceneActive()
        persistSettings()
    }

    fun setAdaptiveIdleFps(enabled: Boolean) {
        if (_bikeMapConfig.value.adaptiveIdleFps == enabled) return
        _bikeMapConfig.value = _bikeMapConfig.value.copy(adaptiveIdleFps = enabled)
        markTftSceneActive()
        persistSettings()
    }

    fun setExperimentalMainProfile(enabled: Boolean) {
        if (_bikeMapConfig.value.experimentalMainProfile == enabled) return
        _bikeMapConfig.value = _bikeMapConfig.value.copy(experimentalMainProfile = enabled)
        markTftSceneActive()
        persistSettings()
    }

    fun setBikeOrientation(orientation: String) {
        _bikeMapConfig.value = _bikeMapConfig.value.copy(orientation = orientation)
        markTftSceneActive()
        persistSettings()
        refreshStaticPreview()
    }

    fun setBikeTileMagnification(magnification: Double) {
        _bikeMapConfig.value = _bikeMapConfig.value.copy(tileMagnification = magnification)
        markTftSceneActive()
        persistSettings()
        refreshStaticPreview()
    }

    fun setBikeAutoZoomBySpeed(enabled: Boolean) {
        _bikeMapConfig.value = _bikeMapConfig.value.copy(autoZoomBySpeed = enabled)
        persistSettings()
        refreshStaticPreview()
    }

    fun setBikeAutoZoomConfig(
        lowSpeedKmh: Int,
        midSpeedKmh: Int,
        lowZoom: Int,
        midZoom: Int,
        highZoom: Int
    ) {
        val clampedLowSpd = lowSpeedKmh.coerceIn(5, 120)
        val clampedMidSpd = midSpeedKmh.coerceIn(clampedLowSpd + 10, 180)
        _bikeMapConfig.value = _bikeMapConfig.value.copy(
            autoZoomLowSpeedKmh = clampedLowSpd,
            autoZoomMidSpeedKmh = clampedMidSpd,
            autoZoomLowLevel = lowZoom.coerceIn(10, 18),
            autoZoomMidLevel = midZoom.coerceIn(10, 18),
            autoZoomHighLevel = highZoom.coerceIn(10, 18)
        )
        persistSettings()
        refreshStaticPreview()
    }

    fun setBikeBitrate(bitrateKbps: Int) {
        if (_bikeMapConfig.value.bitrateKbps == bitrateKbps) return
        _bikeMapConfig.value = _bikeMapConfig.value.copy(bitrateKbps = bitrateKbps)
        encoder?.refreshTargetBitrate()
        persistSettings()
    }

    fun setBikeMapLayer(layer: MapLayer?) {
        _bikeMapConfig.value = _bikeMapConfig.value.copy(mapLayerRaw = layer?.raw)
        persistSettings()
        refreshStaticPreview()
    }

    fun setAllowLocalLanTesting(allow: Boolean) {
        _allowLocalLanTesting.value = allow
        persistSettings()
    }

    fun refreshStaticPreview() {
        val seq = previewSeqLock.withLock { ++previewRequestSeq }
        scope.launch(Dispatchers.Default) {
            val snap = buildTftRouteHudSnapshot()
            val currentGroupMembers = groupManager.members.value
            val activeGroupCount = if (groupManager.activeRoomCode.value != null) currentGroupMembers.size + 1 else 0
            val activeNotif = if (_bikeMapConfig.value.showPhoneNotificationsOnTft) {
                PhoneNotificationCenter.getActiveNotification()
            } else {
                null
            }

            val preview = bikeMapRenderer.renderPreview(
                width = 296,
                height = 408,
                config = _bikeMapConfig.value,
                rider = riderTelemetry.value,
                layer = effectiveBikeLayer,
                activeRoute = selectedRoute,
                roadRouteCoordinates = snap.roadRouteCoordinates,
                isNavigating = _isNavigating.value,
                remainingKm = snap.remainingKm,
                nextInstruction = snap.nextInstruction,
                waypoints = snap.waypoints,
                intermediateStops = snap.intermediateStops,
                remainingMinutes = snap.remainingMinutes,
                routeTypeLabel = snap.routeTypeLabel,
                groupMembers = currentGroupMembers,
                groupActiveCount = activeGroupCount,
                activeNotification = activeNotif,
                gpxOffTrackTarget = snap.gpxOffTrackTarget,
                gpxOffTrackMeters = snap.gpxOffTrackMeters,
                destinationPin = snap.destinationPin
            )
            if (preview != null) {
                val shouldPublish = previewSeqLock.withLock { seq == previewRequestSeq }
                if (shouldPublish) {
                    _livePreviewBitmap.value = preview
                }
            }
        }
    }

    // --- Grupos en Tiempo Real (Móvil + Pantalla TFT) ---

    fun createGroup(): String {
        val code = groupManager.createGroup()
        _pendingGroupJoinCode.value = null
        cachedGroupBattPct = getPlatformBatteryStatus().percentage
        groupManager.onLocationUpdate(riderTelemetry.value, cachedGroupBattPct)
        updateBackgroundKeepAlive()
        refreshStaticPreview()
        showPlatformToast("Grupo creado: ${GroupInvite.formatForDisplay(code)}")
        return code
    }

    fun joinGroup(rawInput: String): Boolean {
        val ok = groupManager.joinGroup(rawInput)
        if (ok) {
            _pendingGroupJoinCode.value = null
            cachedGroupBattPct = getPlatformBatteryStatus().percentage
            groupManager.onLocationUpdate(riderTelemetry.value, cachedGroupBattPct)
            updateBackgroundKeepAlive()
            refreshStaticPreview()
            val code = groupManager.activeRoomCode.value.orEmpty()
            showPlatformToast("Unido al grupo ${GroupInvite.formatForDisplay(code)}")
        } else {
            showPlatformToast("Código de grupo no válido")
        }
        return ok
    }

    fun leaveGroup() {
        groupManager.leaveGroup()
        updateBackgroundKeepAlive()
        refreshStaticPreview()
        showPlatformToast("Has salido del grupo")
    }

    fun updateGroupProfile(nickname: String, color: RiderColor) {
        groupManager.updateProfile(nickname, color)
    }

    fun updateGroupNetworkSettings(
        batterySaver: Boolean,
        enableOnline: Boolean,
        enableLan: Boolean,
        customBrokerUrl: String
    ) {
        groupManager.updateNetworkSettings(
            batterySaverMode = batterySaver,
            enableOnlineSync = enableOnline,
            enableOfflineLanSync = enableLan,
            customBrokerUrl = customBrokerUrl
        )
        updateBackgroundKeepAlive()
    }

    fun setGroupRiderStatus(status: RiderStatus, message: String = "") {
        groupManager.setMyStatus(status, message)
        if (status.isAlert) {
            showPlatformToast("Aviso enviado al grupo: ${status.shortLabel}")
        }
    }

    fun shareActiveRouteWithGroup() {
        val activeGpx = selectedRoute
        val activeDest = destinationRoadRoute
        val route = activeGpx ?: activeDest?.asGPXRoute
        if (route == null) {
            showPlatformToast("Selecciona o calcula primero una ruta para compartirla")
            return
        }
        val isDest = activeGpx == null && activeDest != null
        val destCoord = if (isDest) {
            _searchPin.value?.coordinate ?: activeDest?.coordinates?.lastOrNull()
        } else {
            null
        }
        if (groupManager.shareRoute(route, isDestination = isDest, destinationCoord = destCoord)) {
            val label = if (isDest) "Dirección" else "Track"
            val msg = "$label «${route.name}» compartida con el grupo"
            _statusBannerMessage.value = msg
            showPlatformToast(msg)
        } else {
            showPlatformToast("Únete primero a un grupo para compartir la ruta")
        }
    }

    fun importSharedGroupTrack() {
        val shared = groupManager.sharedTrack.value ?: return
        groupManager.dismissSharedTrackBanner()
        if (shared.isDestination && shared.destinationLat != null && shared.destinationLon != null) {
            val destCoord = GeoCoord(shared.destinationLat, shared.destinationLon)
            val riderPos = riderTelemetry.value.coordinate
            val item = SearchResultItem(
                title = shared.name,
                subtitle = "Dirección del grupo (${shared.senderName})",
                coordinate = destCoord,
                distanceKm = riderPos?.let { it.distanceTo(destCoord) / 1000.0 }
            )
            selectSearchResult(item, autoShareWithGroup = false)
            showPlatformToast("Calculando ruta hacia «${shared.name}»")
        } else {
            importGPXContent("${shared.name}.gpx", shared.gpxXml, autoShareWithGroup = false)
        }
    }

    fun dismissSharedGroupTrackBanner() {
        groupManager.dismissSharedTrackBanner()
    }

    fun dismissSharedGroupTrack() {
        groupManager.dismissSharedTrack()
    }

    fun navigateToGroupMember(member: GroupMember) {
        val riderPos = riderTelemetry.value.coordinate
        val dist = riderPos?.let { it.distanceTo(member.coordinate) / 1000.0 }
        val item = SearchResultItem(
            title = member.name,
            subtitle = "Compañero · ${member.status.shortLabel}",
            coordinate = member.coordinate,
            distanceKm = dist
        )
        selectSearchResult(item, autoShareWithGroup = false)
    }

    fun addGroupMemberAsStop(member: GroupMember) {
        val riderPos = riderTelemetry.value.coordinate
        val dist = riderPos?.let { it.distanceTo(member.coordinate) / 1000.0 }
        val item = SearchResultItem(
            title = member.name,
            subtitle = "Parada en posición de ${member.name}",
            coordinate = member.coordinate,
            distanceKm = dist
        )
        addIntermediateWaypoint(item)
    }

    fun centerOnGroupMember(member: GroupMember) {
        _mapCenter.value = member.coordinate
        _followMode.value = MapFollowMode.FREE
        if (_mapZoom.value < 15.5) {
            setZoom(15.5)
        }
    }

    fun fitGroupOnMap() {
        val coords = mutableListOf<GeoCoord>()
        riderTelemetry.value.coordinate?.let { coords.add(it) }
        groupManager.members.value.forEach { coords.add(it.coordinate) }
        if (coords.isNotEmpty()) {
            fitCoordinates(coords)
        }
    }

    fun setGpxOffTrackWarningEnabled(enabled: Boolean) {
        _bikeMapConfig.value = _bikeMapConfig.value.copy(showGpxOffTrackWarning = enabled)
        persistSettings()
        refreshStaticPreview()
    }

    fun setBikeWaypointsDisplayConfig(showWaypoints: Boolean, showLabels: Boolean) {
        _bikeMapConfig.value = _bikeMapConfig.value.copy(
            showWaypointsOnTft = showWaypoints,
            showWaypointLabelsOnTft = showLabels
        )
        if (_appDisplaySettings.value.showWaypointLabelsOnMap != showLabels) {
            _appDisplaySettings.value = _appDisplaySettings.value.copy(showWaypointLabelsOnMap = showLabels)
        }
        persistSettings()
        refreshStaticPreview()
    }

    fun setBikeGroupDisplayConfig(
        showMembers: Boolean,
        showNames: Boolean,
        showEdgeRadar: Boolean,
        showHudBadge: Boolean,
        showAlerts: Boolean
    ) {
        _bikeMapConfig.value = _bikeMapConfig.value.copy(
            showGroupMembersOnTft = showMembers,
            showGroupNamesOnTft = showNames,
            showGroupEdgeRadarOnTft = showEdgeRadar,
            showGroupHudBadgeOnTft = showHudBadge,
            showGroupAlertsOnTft = showAlerts
        )
        persistSettings()
        refreshStaticPreview()
    }

    private fun syncNotificationCenterConfig(cfg: BikeMapConfig) {
        PhoneNotificationCenter.enabledOnTft = cfg.showPhoneNotificationsOnTft
        PhoneNotificationCenter.defaultDurationSeconds = cfg.tftNotificationDurationSeconds.coerceIn(3, 15)
    }

    fun setBikePhoneNotificationsConfig(enabled: Boolean, durationSeconds: Int) {
        val clampedDuration = durationSeconds.coerceIn(3, 15)
        val updated = _bikeMapConfig.value.copy(
            showPhoneNotificationsOnTft = enabled,
            tftNotificationDurationSeconds = clampedDuration
        )
        _bikeMapConfig.value = updated
        syncNotificationCenterConfig(updated)
        if (!enabled) {
            PhoneNotificationCenter.dismissActive()
        }
        persistSettings()
        refreshStaticPreview()
    }

    fun triggerTestTftNotification() {
        if (!_bikeMapConfig.value.showPhoneNotificationsOnTft) {
            setBikePhoneNotificationsConfig(
                enabled = true,
                durationSeconds = _bikeMapConfig.value.tftNotificationDurationSeconds
            )
        }
        PhoneNotificationCenter.postSampleNotification(_bikeMapConfig.value.tftNotificationDurationSeconds)
        refreshStaticPreview()
    }

    fun handleIncomingGroupLink(url: String) {
        val parsed = GroupInvite.parseRoomCode(url) ?: return
        _pendingGroupJoinCode.value = parsed
    }

    fun consumePendingGroupJoinCode() {
        _pendingGroupJoinCode.value = null
    }

    // --- Descarga Offline ---

    private fun handleOfflineProgressUpdate(prog: OfflineDownloadProgress) {
        val wasDownloading = _offlineProgress.value.isDownloading
        _offlineProgress.value = prog
        if (prog.isDownloading != wasDownloading) {
            updateBackgroundKeepAlive()
        }
        val finishedOk = !prog.isDownloading && prog.total > 0 && prog.completed > 0
        BackgroundServiceController.updateOfflineDownloadNotification(
            label = prog.label,
            completed = prog.completed,
            total = prog.total,
            isDownloading = prog.isDownloading,
            finishedSuccessfully = finishedOk
        )
    }

    fun downloadRegion(preset: OfflineRegionPreset, layer: MapLayer, customMaxZoom: Int? = null) {
        val bbox = MapBoundingBox(preset.minLat, preset.maxLat, preset.minLon, preset.maxLon)
        val effectiveMaxZ = minOf(maxOf(customMaxZoom ?: preset.maxZoom, preset.minZoom), layer.maxNativeZoom)
        val packageKey = "${preset.id}_${layer.raw}@$effectiveMaxZ"
        tileStore.downloadBoundingBox(
            bbox = bbox,
            layer = layer,
            minZ = preset.minZoom,
            maxZ = effectiveMaxZ,
            label = "${preset.name} Z${preset.minZoom}-Z$effectiveMaxZ (${layer.shortBadge})",
            packageKey = packageKey,
            onProgress = { prog -> handleOfflineProgressUpdate(prog) }
        )
        // Descargar también los segmentos .rd5 de BRouter si aún no están en disco para enrutado offline real
        if (!offlineRoutingStore.hasCoverageForPreset(preset) && !offlineRoutingStore.downloadProgress.value.isDownloading) {
            downloadRoutingForPreset(preset)
        }
    }

    fun downloadRoutingForPreset(preset: OfflineRegionPreset) {
        offlineRoutingStore.downloadForPreset(preset) { ok, msg ->
            updateBackgroundKeepAlive()
            if (ok || _statusBannerMessage.value == null) {
                _statusBannerMessage.value = msg
            }
        }
        updateBackgroundKeepAlive()
    }

    fun cancelRoutingDownload() {
        offlineRoutingStore.cancelDownload()
        updateBackgroundKeepAlive()
    }

    fun deleteRoutingSegment(segmentName: String) {
        offlineRoutingStore.deleteSegment(segmentName)
    }

    fun clearRoutingSegments() {
        offlineRoutingStore.clearAllSegments()
    }

    fun cancelOfflineDownload() {
        val currentLabel = _offlineProgress.value.label
        tileStore.cancelDownload()
        _offlineProgress.value = OfflineDownloadProgress(isDownloading = false)
        BackgroundServiceController.updateOfflineDownloadNotification(
            label = currentLabel,
            completed = 0,
            total = 0,
            isDownloading = false,
            finishedSuccessfully = false
        )
        updateBackgroundKeepAlive()
    }

    fun downloadRouteCorridor(route: GPXRoute) {
        val targetLayer = if (_selectedLayer.value.supportsOfflineDownload) {
            _selectedLayer.value
        } else {
            MapLayer.OSMAND
        }
        _statusBannerMessage.value = "Descargando mapa offline del track «${route.name}» (${targetLayer.shortBadge})..."
        tileStore.downloadCorridor(
            route = route,
            layer = targetLayer,
            onProgress = { prog ->
                handleOfflineProgressUpdate(prog)
                if (!prog.isDownloading && prog.total > 0 && prog.completed > 0) {
                    _statusBannerMessage.value = "Mapa offline del track listo: ${route.name} (${prog.completed} teselas)"
                }
            }
        )
        val coords = route.points.map { GeoCoord(it.latitude, it.longitude) }
        if (coords.isNotEmpty() && !offlineRoutingStore.hasCoverageFor(coords) && !offlineRoutingStore.downloadProgress.value.isDownloading) {
            offlineRoutingStore.downloadForCoords(coords, route.name) { _, _ ->
                updateBackgroundKeepAlive()
            }
            updateBackgroundKeepAlive()
        }
    }

    fun clearLastCrashLog() {
        BugReportManager.clearLastCrashLog()
        _lastCrashLog.value = null
    }

    fun openBugReportSheet() {
        _lastCrashLog.value = BugReportManager.loadLastCrashLog()
        _pendingBugReportsCount.value = BugReportManager.loadPendingReports().size
        _showBugReportSheet.value = true
    }

    fun closeBugReportSheet() {
        _showBugReportSheet.value = false
    }

    fun setBugReportPin(item: SearchResultItem?) {
        _bugReportPin.value = item
    }

    fun buildDiagnosticsSummary(): String {
        val tel = riderTelemetry.value
        val activeGpx = selectedRoute
        val activeRoad = destinationRoadRoute
        val batt = getPlatformBatteryStatus()
        val wifi = _wifiSnapshot.value
        val center = _mapCenter.value
        return buildString {
            appendLine("App: EnduLink v${PlatformAppUpdater.getAppVersionName()} (${if (PlatformAppUpdater.isTestChannel()) "test" else "release"})")
            appendLine("Plataforma: ${getPlatformName()} · Batería: ${batt.percentage}%")
            appendLine("Mapa: capa=${_selectedLayer.value.title} zoom=${(_mapZoom.value * 10.0).roundToInt() / 10.0} centro=${PlaceSearchEngine.formatCoord(center)}")
            appendLine("GPS: vel=${tel.speedKmh.roundToInt()} km/h alt=${tel.altitudeM.roundToInt()} m prec=${tel.horizontalAccuracyM.roundToInt()} m fix=${tel.coordinate != null}")
            appendLine("Navegación: activa=${_isNavigating.value} REC=${_isRecording.value} perfil=${_selectedRouteProfile.value.name}")
            if (activeGpx != null) {
                appendLine("Track GPX: '${activeGpx.name}' (${activeGpx.points.size} pts, ${(activeGpx.totalDistanceKm * 10.0).roundToInt() / 10.0} km, ${activeGpx.waypoints.size} wpts)")
            }
            if (activeRoad != null) {
                appendLine("Ruta calculada: '${activeRoad.destinationName}' (${activeRoad.profile.shortLabel}, ${(activeRoad.distanceKm * 10.0).roundToInt() / 10.0} km, offline=${activeRoad.isOfflineFallback})")
            }
            appendLine("Moto TFT: estado=${_bikeState.value} wifi=${wifi?.ssid ?: "ninguno"} ip=${wifi?.phoneIP ?: "ninguna"} gateway=${wifi?.gatewayCandidateIP ?: "ninguno"}")
            append("Grupo en vivo: ${groupManager.activeRoomCode.value ?: "inactivo"} (miembros=${groupManager.members.value.size})")
        }
    }

    fun retryPendingBugReports() {
        scope.launch(Dispatchers.Default) {
            val sent = BugReportManager.flushPendingReports(_appDisplaySettings.value.bugRelayWebhookUrl)
            val remaining = BugReportManager.loadPendingReports().size
            _pendingBugReportsCount.value = remaining
            _statusBannerMessage.value = when {
                sent > 0 && remaining == 0 -> "Reportes pendientes enviados correctamente ($sent)"
                sent > 0 -> "Enviados $sent · Quedan $remaining pendientes"
                remaining > 0 -> "Sin conexión al servidor de reportes ($remaining en cola)"
                else -> "No hay reportes pendientes"
            }
        }
    }

    fun submitUserBugReport(
        category: BugReportCategory,
        userTitle: String,
        userMessage: String,
        userContact: String,
        includeDiagnostics: Boolean,
        includeCrashLog: Boolean,
        includeCurrentMapContext: Boolean,
        onCompleted: (BugSubmitOutcome) -> Unit
    ) {
        val cleanMsg = userMessage.trim()
        if (cleanMsg.isBlank() || _isSubmittingBugReport.value) return
        _isSubmittingBugReport.value = true

        val pin = _bugReportPin.value ?: if (includeCurrentMapContext) {
            val coord = riderTelemetry.value.coordinate ?: _mapCenter.value
            SearchResultItem(
                title = "Posición actual",
                subtitle = PlaceSearchEngine.formatCoord(coord),
                coordinate = coord
            )
        } else {
            null
        }

        val nowMs = Clock.System.now().toEpochMilliseconds()
        val payload = BugReportPayload(
            reportId = "rep_${nowMs}_${kotlin.math.abs(cleanMsg.hashCode())}",
            createdAtEpochMs = nowMs,
            category = category,
            userTitle = userTitle.trim(),
            userMessage = cleanMsg,
            userContact = userContact.trim(),
            appVersion = PlatformAppUpdater.getAppVersionName(),
            platformName = getPlatformName(),
            isTestChannel = PlatformAppUpdater.isTestChannel(),
            pinCoordinate = pin?.coordinate,
            pinAddress = pin?.subtitle ?: pin?.title,
            includeDiagnostics = includeDiagnostics,
            diagnosticsSummary = if (includeDiagnostics) buildDiagnosticsSummary() else "",
            recentBikeLogs = if (includeDiagnostics) _bikeLogs.value.takeLast(35) else emptyList(),
            crashLog = if (includeCrashLog) _lastCrashLog.value else null,
            hasMapSnapshot = includeCurrentMapContext || _bugReportPin.value != null
        )

        scope.launch(Dispatchers.Default) {
            val outcome = BugReportManager.submitReport(
                report = payload,
                customWebhookUrl = _appDisplaySettings.value.bugRelayWebhookUrl
            )
            if (includeCrashLog && outcome != BugSubmitOutcome.ERROR) {
                BugReportManager.clearLastCrashLog()
                _lastCrashLog.value = null
            }
            _pendingBugReportsCount.value = BugReportManager.loadPendingReports().size
            _bugReportPin.value = null
            _isSubmittingBugReport.value = false
            _showBugReportSheet.value = false
            _statusBannerMessage.value = when (outcome) {
                BugSubmitOutcome.SENT_ONLINE -> "Reporte enviado"
                BugSubmitOutcome.QUEUED_OFFLINE -> "Guardado en cola offline · Se enviará al tener red"
                BugSubmitOutcome.ERROR -> "No se pudo guardar el reporte"
            }
            onCompleted(outcome)
        }
    }

    fun clearBikeLogs() {
        _bikeLogs.value = emptyList()
    }

    private val bikeLogLock = SynchronizedLock()

    private fun logBike(line: String) {
        bikeLogLock.withLock {
            val current = _bikeLogs.value.toMutableList()
            current.add(line)
            if (current.size > 200) current.removeAt(0)
            _bikeLogs.value = current
        }
    }

    companion object {
        val shared by lazy { EnduController() }

        internal fun commitRouteSelection(
            options: List<CalculatedRoadRoute>,
            selectedIndex: Int
        ): List<CalculatedRoadRoute> {
            if (options.size <= 1) return options
            val chosen = options.getOrNull(selectedIndex) ?: options.first()
            return listOf(chosen)
        }
    }
}
