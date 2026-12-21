package com.oscar.endulink.bike

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.oscar.endulink.platform.AndroidAppContext
import com.oscar.endulink.ui.EnduPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@Composable
actual fun rememberBikeQrScanner(
    onQrScanned: (String) -> Unit,
    onManualInputRequested: () -> Unit,
    onScannerError: (String) -> Unit,
    title: String,
    hint: String,
    manualButtonLabel: String,
    requireBikeWifiQr: Boolean
): () -> Unit {
    val context = LocalContext.current
    val currentOnQrScanned by rememberUpdatedState(onQrScanned)
    val currentOnManual by rememberUpdatedState(onManualInputRequested)
    val currentOnError by rememberUpdatedState(onScannerError)

    var showScannerDialog by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showScannerDialog = true
        } else {
            currentOnError("Permiso de cámara necesario para escanear el código QR.")
            currentOnManual()
        }
    }

    if (showScannerDialog) {
        AndroidQrScannerDialog(
            title = title,
            hint = hint,
            manualButtonLabel = manualButtonLabel,
            requireBikeWifiQr = requireBikeWifiQr,
            onQrDetected = { raw ->
                showScannerDialog = false
                currentOnQrScanned(raw)
            },
            onManualFallback = {
                showScannerDialog = false
                currentOnManual()
            },
            onError = { msg ->
                showScannerDialog = false
                currentOnError(msg)
                currentOnManual()
            },
            onDismiss = {
                showScannerDialog = false
            }
        )
    }

    return {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            showScannerDialog = true
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }
}

actual fun openPlatformWifiSettings() {
    val activity = AndroidAppContext.currentActivity()
    if (activity != null) {
        try {
            activity.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            return
        } catch (_: Exception) {}
    }
    val ctx = AndroidAppContext.appContext ?: AndroidBikeKeysStorage.appContext ?: return
    try {
        val intent = Intent(Settings.ACTION_WIFI_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
    } catch (_: Exception) {}
}

private fun openInlineWifiPanelOrSettings() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val activity = AndroidAppContext.currentActivity()
        if (activity != null) {
            try {
                activity.startActivity(Intent(Settings.Panel.ACTION_WIFI))
                return
            } catch (_: Exception) {}
        }
    }
    openPlatformWifiSettings()
}

private fun isValidWpaPassphrase(password: String): Boolean {
    if (password.isEmpty()) return true
    if (password.length in 8..63) return true
    return password.length == 64 && password.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
}

@Suppress("DEPRECATION")
internal fun resolveConnectedWifiSsid(cm: ConnectivityManager?, wifiManager: WifiManager?): String? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && cm != null) {
        try {
            for (net in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(net) ?: continue
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
                val info = caps.transportInfo as? WifiInfo
                val ssid = info?.ssid?.trim()?.trim('"')
                if (!ssid.isNullOrEmpty() && !ssid.equals("<unknown ssid>", ignoreCase = true)) {
                    return ssid
                }
            }
        } catch (_: Exception) {}
    }
    val legacy = try {
        wifiManager?.connectionInfo?.ssid?.trim()?.trim('"')
    } catch (_: Exception) {
        null
    }
    return legacy?.takeIf { it.isNotEmpty() && !it.equals("<unknown ssid>", ignoreCase = true) }
}

internal object AndroidBikeWifiConnector {
    @Volatile
    var passiveMonitorRegistered = false
    @Volatile
    var lastSuggestedSsid: String? = null
    @Volatile
    var lastSuggestedPass: String? = null
    @Volatile
    var lastScanRequestMs: Long = 0L
    @Volatile
    var onWifiChanged: (() -> Unit)? = null

    private const val MIN_SCAN_INTERVAL_MS = 35_000L

    @Suppress("DEPRECATION")
    fun requestThrottledScan(wifiManager: WifiManager) {
        val now = System.currentTimeMillis()
        if (now - lastScanRequestMs < MIN_SCAN_INTERVAL_MS) return
        lastScanRequestMs = now
        try {
            wifiManager.startScan()
        } catch (_: Exception) {}
    }

    fun ensurePassiveWifiMonitor(cm: ConnectivityManager) {
        if (passiveMonitorRegistered) return
        try {
            // IMPORTANTE: eliminar NET_CAPABILITY_INTERNET para recibir eventos de Wi-Fi
            // de pantallas de moto (Carbit / EasyConn) que no tienen salida a Internet.
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    AndroidSocketBinder.wifiNetwork = network
                    try {
                        cm.getLinkProperties(network)?.let { AndroidSocketBinder.wifiNetworks[network] = it }
                    } catch (_: Exception) {}
                    onWifiChanged?.invoke()
                }

                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                    AndroidSocketBinder.wifiNetwork = network
                    AndroidSocketBinder.wifiNetworks[network] = linkProperties
                    onWifiChanged?.invoke()
                }

                override fun onLost(network: Network) {
                    AndroidSocketBinder.wifiNetworks.remove(network)
                    if (AndroidSocketBinder.wifiNetwork == network) {
                        AndroidSocketBinder.wifiNetwork = AndroidSocketBinder.wifiNetworks.keys.firstOrNull()
                    }
                    onWifiChanged?.invoke()
                }
            })
            passiveMonitorRegistered = true
        } catch (_: Exception) {}
    }

    @Suppress("DEPRECATION")
    fun syncActiveWifiNetwork(cm: ConnectivityManager) {
        try {
            val activeWifi = cm.allNetworks.firstOrNull { net ->
                cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
            AndroidSocketBinder.wifiNetwork = activeWifi
            if (activeWifi != null) {
                cm.getLinkProperties(activeWifi)?.let { AndroidSocketBinder.wifiNetworks[activeWifi] = it }
            }
        } catch (_: Exception) {}
    }
}

actual fun setPlatformWifiChangeListener(onChanged: () -> Unit) {
    AndroidBikeWifiConnector.onWifiChanged = onChanged
    val ctx = AndroidAppContext.appContext ?: AndroidBikeKeysStorage.appContext ?: return
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
    AndroidBikeWifiConnector.ensurePassiveWifiMonitor(cm)
}

@Suppress("DEPRECATION")
actual fun connectToBikeWifi(
    ssid: String,
    password: String,
    onResult: (success: Boolean, message: String) -> Unit
) {
    val cleanSsid = ssid.trim().trim('"')
    if (cleanSsid.isEmpty()) {
        onResult(false, "SSID de la moto vacío")
        return
    }
    if (!isValidWpaPassphrase(password)) {
        onResult(false, "La clave Wi-Fi de «$cleanSsid» no es válida (debe tener entre 8 y 63 caracteres)")
        return
    }
    val ctx = AndroidAppContext.appContext ?: AndroidBikeKeysStorage.appContext
    if (ctx == null) {
        onResult(false, "Contexto Android no disponible")
        return
    }

    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    val wifiManager = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    if (cm == null || wifiManager == null) {
        onResult(false, "Servicio Wi-Fi de Android no disponible")
        return
    }

    AndroidBikeWifiConnector.ensurePassiveWifiMonitor(cm)
    AndroidBikeWifiConnector.syncActiveWifiNetwork(cm)

    if (password.isNotEmpty()) {
        try {
            val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Clave Wi-Fi Moto", password))
        } catch (_: Exception) {}
    }

    // Si ya estamos conectados a ese SSID exacto, enlazamos sockets sin abrir paneles del sistema.
    try {
        val currentSsid = resolveConnectedWifiSsid(cm, wifiManager).orEmpty()
        if (currentSsid.equals(cleanSsid, ignoreCase = true)) {
            AndroidBikeWifiConnector.onWifiChanged?.invoke()
            onResult(true, "Ya conectado al Wi-Fi de la moto ($cleanSsid)")
            return
        }
    } catch (_: Exception) {}

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        var suggestion: WifiNetworkSuggestion? = null
        try {
            val suggestionBuilder = WifiNetworkSuggestion.Builder()
                .setSsid(cleanSsid)
                .setIsAppInteractionRequired(false)
                .setPriority(100)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                suggestionBuilder.setIsInitialAutojoinEnabled(true)
            }
            if (password.isNotEmpty()) {
                suggestionBuilder.setWpa2Passphrase(password)
            }
            val built = suggestionBuilder.build()
            suggestion = built
            val alreadySuggested = AndroidBikeWifiConnector.lastSuggestedSsid == cleanSsid &&
                AndroidBikeWifiConnector.lastSuggestedPass == password
            if (!alreadySuggested) {
                try {
                    wifiManager.removeNetworkSuggestions(listOf(built))
                } catch (_: Exception) {}
                wifiManager.addNetworkSuggestions(listOf(built))
                AndroidBikeWifiConnector.lastSuggestedSsid = cleanSsid
                AndroidBikeWifiConnector.lastSuggestedPass = password
            }
            AndroidBikeWifiConnector.requestThrottledScan(wifiManager)
        } catch (_: Exception) {}

        // En Android 11+ (API 30+), ACTION_WIFI_ADD_NETWORKS DEBE lanzarse con startActivityForResult
        // desde la Activity (sin FLAG_ACTIVITY_NEW_TASK), ya que Android valida getCallingPackage().
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && suggestion != null) {
            val addIntent = Intent(Settings.ACTION_WIFI_ADD_NETWORKS).apply {
                putParcelableArrayListExtra(
                    Settings.EXTRA_WIFI_NETWORK_LIST,
                    arrayListOf(suggestion)
                )
            }
            val launched = AndroidAppContext.launchWifiAddNetworks(addIntent) { resultCode, data ->
                val resultCodes = data?.getIntegerArrayListExtra(Settings.EXTRA_WIFI_NETWORK_RESULT_LIST)
                val firstCode = resultCodes?.firstOrNull() ?: -1
                val savedOrExists = resultCode == Activity.RESULT_OK && (
                    firstCode == Settings.ADD_WIFI_RESULT_SUCCESS ||
                        firstCode == Settings.ADD_WIFI_RESULT_ALREADY_EXISTS ||
                        resultCodes == null
                    )

                if (savedOrExists) {
                    CoroutineScope(Dispatchers.Main).launch {
                        AndroidBikeWifiConnector.requestThrottledScan(wifiManager)

                        var joinedBikeWifi = false
                        val targetQr = BikeQr(cleanSsid, cleanSsid, password, "", "")
                        for (attempt in 0 until 4) {
                            delay(450L)
                            AndroidBikeWifiConnector.syncActiveWifiNetwork(cm)
                            val activeSsid = resolveConnectedWifiSsid(cm, wifiManager).orEmpty()
                            val snap = getWifiSnapshot()
                            if (activeSsid.equals(cleanSsid, ignoreCase = true) ||
                                (activeSsid.isEmpty() && snap?.isLikelyBikeWifi(targetQr) == true)
                            ) {
                                joinedBikeWifi = true
                                break
                            }
                        }

                        if (joinedBikeWifi) {
                            AndroidBikeWifiConnector.onWifiChanged?.invoke()
                            onResult(true, "Conectado al Wi-Fi de la moto ($cleanSsid)")
                        } else {
                            openInlineWifiPanelOrSettings()
                            val msg = if (firstCode == Settings.ADD_WIFI_RESULT_ALREADY_EXISTS) {
                                "«$cleanSsid» ya está guardada. Selecciónala en el panel Wi-Fi para conectar con la moto."
                            } else {
                                "Red «$cleanSsid» guardada. Selecciónala en el panel Wi-Fi si tu móvil sigue en otra red."
                            }
                            onResult(true, msg)
                        }
                    }
                } else {
                    openInlineWifiPanelOrSettings()
                    val passHint = if (password.isNotEmpty()) " (clave $password copiada)" else ""
                    onResult(true, "Selecciona «$cleanSsid» en el panel Wi-Fi$passHint")
                }
            }
            if (launched) {
                return
            }
        }

        openInlineWifiPanelOrSettings()
        val passHint = if (password.isNotEmpty()) " y clave $password copiada" else ""
        onResult(
            true,
            "Red «$cleanSsid» registrada$passHint. Selecciónala en el panel Wi-Fi."
        )
    } else {
        // Android 8/9: WifiConfiguration clásico
        try {
            if (!wifiManager.isWifiEnabled) {
                wifiManager.isWifiEnabled = true
            }
            val conf = android.net.wifi.WifiConfiguration().apply {
                SSID = "\"$cleanSsid\""
                if (password.isEmpty()) {
                    allowedKeyManagement.set(android.net.wifi.WifiConfiguration.KeyMgmt.NONE)
                } else {
                    preSharedKey = "\"$password\""
                }
            }
            val existing = wifiManager.configuredNetworks?.firstOrNull {
                it.SSID?.trim('"').equals(cleanSsid, ignoreCase = true)
            }
            val netId = existing?.networkId ?: wifiManager.addNetwork(conf)
            if (netId == -1) {
                openPlatformWifiSettings()
                onResult(true, "Clave copiada ($password). Selecciona $cleanSsid en Ajustes Wi-Fi.")
                return
            }
            wifiManager.enableNetwork(netId, true)
            wifiManager.reconnect()
            onResult(true, "Conectando a $cleanSsid…")
        } catch (e: Exception) {
            openPlatformWifiSettings()
            onResult(true, "Clave copiada ($password). Selecciona $cleanSsid en Ajustes Wi-Fi.")
        }
    }
}

@Suppress("DEPRECATION")
actual fun nudgeBikeWifiReconnect(ssid: String, password: String) {
    val cleanSsid = ssid.trim().trim('"')
    if (cleanSsid.isEmpty() || !isValidWpaPassphrase(password)) return
    val ctx = AndroidAppContext.appContext ?: AndroidBikeKeysStorage.appContext ?: return
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    val wifiManager = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    if (cm != null) {
        AndroidBikeWifiConnector.ensurePassiveWifiMonitor(cm)
        AndroidBikeWifiConnector.syncActiveWifiNetwork(cm)
    }

    if (wifiManager != null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                // Registrar la sugerencia solo una vez por (SSID, password): borrarla y re-añadirla en bucle
                // reinicia el estado en Android 11+/HyperOS y puede bloquear la auto-conexión a redes sin Internet.
                val needsSuggestion = AndroidBikeWifiConnector.lastSuggestedSsid != cleanSsid ||
                    AndroidBikeWifiConnector.lastSuggestedPass != password
                if (needsSuggestion) {
                    val suggestionBuilder = WifiNetworkSuggestion.Builder()
                        .setSsid(cleanSsid)
                        .setIsAppInteractionRequired(false)
                        .setPriority(100)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        suggestionBuilder.setIsInitialAutojoinEnabled(true)
                    }
                    if (password.isNotEmpty()) {
                        suggestionBuilder.setWpa2Passphrase(password)
                    }
                    val built = suggestionBuilder.build()
                    wifiManager.addNetworkSuggestions(listOf(built))
                    AndroidBikeWifiConnector.lastSuggestedSsid = cleanSsid
                    AndroidBikeWifiConnector.lastSuggestedPass = password
                }
            } catch (_: Exception) {}
            // Respetar el límite de Android 10+ (4 escaneos / 2 min) para evitar throttling del sistema
            AndroidBikeWifiConnector.requestThrottledScan(wifiManager)
        } else {
            AndroidBikeWifiConnector.requestThrottledScan(wifiManager)
            try {
                wifiManager.reconnect()
            } catch (_: Exception) {}
        }
    }
}

@Composable
private fun AndroidQrScannerDialog(
    title: String,
    hint: String,
    manualButtonLabel: String,
    requireBikeWifiQr: Boolean,
    onQrDetected: (String) -> Unit,
    onManualFallback: () -> Unit,
    onError: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentDetected by rememberUpdatedState(onQrDetected)
    val currentError by rememberUpdatedState(onError)

    val handled = remember { AtomicBoolean(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var wrongQrNotice by remember { mutableStateOf<String?>(null) }
    var wrongQrSeq by remember { mutableIntStateOf(0) }

    LaunchedEffect(wrongQrSeq) {
        if (wrongQrNotice != null) {
            delay(2800L)
            wrongQrNotice = null
        }
    }

    val previewView = remember {
        PreviewView(context).apply {
            // COMPATIBLE (TextureView) evita fallos de z-ordering dentro de Dialog Compose
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val qrDecoder = remember { ZxingQrDecoder() }

    DisposableEffect(lifecycleOwner, previewView) {
        var isDisposed = false
        var cameraProvider: ProcessCameraProvider? = null
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)

        cameraProviderFuture.addListener(
            {
                if (isDisposed) return@addListener
                try {
                    val provider = cameraProviderFuture.get()
                    cameraProvider = provider

                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }

                    val resolutionSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(1280, 720),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                            )
                        )
                        .build()

                    val imageAnalysis = ImageAnalysis.Builder()
                        .setResolutionSelector(resolutionSelector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                        analyzeQrFrame(
                            imageProxy = imageProxy,
                            decoder = qrDecoder,
                            handled = handled,
                            requireBikeWifiQr = requireBikeWifiQr,
                            onDetected = { raw ->
                                mainExecutor.execute {
                                    currentDetected(raw)
                                }
                            },
                            onNonBikeQrSeen = { raw ->
                                mainExecutor.execute {
                                    val msg = if (BikeQr.isAppDownloadOnlyQr(raw)) {
                                        "Ese QR es solo de descarga de la app · Apunta al QR de conexión Wi-Fi"
                                    } else {
                                        "Ese QR no contiene el Wi-Fi de la moto · Apunta al QR de conexión"
                                    }
                                    if (wrongQrNotice != msg) {
                                        wrongQrNotice = msg
                                    }
                                    wrongQrSeq++
                                }
                            }
                        )
                    }

                    val selector = when {
                        provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                        provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                        else -> {
                            currentError("No se encontró cámara disponible en el dispositivo.")
                            return@addListener
                        }
                    }

                    provider.unbindAll()
                    val camera = provider.bindToLifecycle(
                        lifecycleOwner,
                        selector,
                        preview,
                        imageAnalysis
                    )
                    boundCamera = camera
                    hasFlash = camera.cameraInfo.hasFlashUnit()

                    // Enfoque y fotometría (AF + AE) en el recuadro central para evitar que el brillo del TFT queme el QR
                    previewView.post {
                        if (isDisposed) return@post
                        runCatching {
                            val w = previewView.width.toFloat()
                            val h = previewView.height.toFloat()
                            if (w > 0f && h > 0f) {
                                val point = previewView.meteringPointFactory.createPoint(w * 0.5f, h * 0.48f)
                                val action = FocusMeteringAction.Builder(
                                    point,
                                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                                )
                                    .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                    .build()
                                camera.cameraControl.startFocusAndMetering(action)
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (!isDisposed) {
                        currentError("No se pudo abrir la cámara: ${e.message ?: "Error desconocido"}")
                    }
                }
            },
            mainExecutor
        )

        onDispose {
            isDisposed = true
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
            runCatching { cameraProvider?.unbindAll() }
            runCatching { analysisExecutor.shutdown() }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            AndroidView(
                factory = { previewView },
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures { tapOffset ->
                            val cam = boundCamera ?: return@detectTapGestures
                            runCatching {
                                val pt = previewView.meteringPointFactory.createPoint(tapOffset.x, tapOffset.y)
                                val action = FocusMeteringAction.Builder(
                                    pt,
                                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                                )
                                    .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                    .build()
                                cam.cameraControl.startFocusAndMetering(action)
                            }
                        }
                    }
            )

            // Máscara oscura con recorte central + esquinas de enfoque azules
            Canvas(modifier = Modifier.fillMaxSize()) {
                val boxSize = (size.minDimension * 0.64f).coerceIn(210.dp.toPx(), 290.dp.toPx())
                val left = (size.width - boxSize) / 2f
                val top = (size.height - boxSize) / 2f - 18.dp.toPx()
                val rect = Rect(left, top, left + boxSize, top + boxSize)
                val corner = CornerRadius(18.dp.toPx(), 18.dp.toPx())

                val cutout = Path().apply {
                    addRoundRect(RoundRect(rect, corner))
                }
                clipPath(cutout, clipOp = ClipOp.Difference) {
                    drawRect(Color.Black.copy(alpha = 0.58f))
                }

                // Marco sutil
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.25f),
                    topLeft = rect.topLeft,
                    size = rect.size,
                    cornerRadius = corner,
                    style = Stroke(width = 1.5.dp.toPx())
                )

                // Esquinas de enfoque en azul EnduLink
                val accent = EnduPalette.Accent
                val len = 28.dp.toPx()
                val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val r = 16.dp.toPx()

                val tl = Path().apply {
                    moveTo(rect.left, rect.top + len)
                    lineTo(rect.left, rect.top + r)
                    quadraticTo(rect.left, rect.top, rect.left + r, rect.top)
                    lineTo(rect.left + len, rect.top)
                }
                val tr = Path().apply {
                    moveTo(rect.right - len, rect.top)
                    lineTo(rect.right - r, rect.top)
                    quadraticTo(rect.right, rect.top, rect.right, rect.top + r)
                    lineTo(rect.right, rect.top + len)
                }
                val bl = Path().apply {
                    moveTo(rect.left, rect.bottom - len)
                    lineTo(rect.left, rect.bottom - r)
                    quadraticTo(rect.left, rect.bottom, rect.left + r, rect.bottom)
                    lineTo(rect.left + len, rect.bottom)
                }
                val br = Path().apply {
                    moveTo(rect.right - len, rect.bottom)
                    lineTo(rect.right - r, rect.bottom)
                    quadraticTo(rect.right, rect.bottom, rect.right, rect.bottom - r)
                    lineTo(rect.right, rect.bottom - len)
                }
                drawPath(tl, accent, style = stroke)
                drawPath(tr, accent, style = stroke)
                drawPath(bl, accent, style = stroke)
                drawPath(br, accent, style = stroke)
            }

            // Barra superior
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.6f))
                        .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                        .clickable { onDismiss() }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "Cerrar",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )

                if (hasFlash) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (torchEnabled) EnduPalette.Accent else Color.Black.copy(alpha = 0.6f)
                            )
                            .border(
                                1.dp,
                                if (torchEnabled) EnduPalette.Accent else Color.White.copy(alpha = 0.18f),
                                CircleShape
                            )
                            .clickable {
                                val next = !torchEnabled
                                torchEnabled = next
                                boundCamera?.cameraControl?.enableTorch(next)
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = if (torchEnabled) "Linterna activa" else "Linterna",
                            color = if (torchEnabled) EnduPalette.OnAccent else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(64.dp))
                }
            }

            // Controles inferiores
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 24.dp)
                    .align(Alignment.BottomCenter),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val activeNotice = wrongQrNotice
                if (activeNotice != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(EnduPalette.Warning.copy(alpha = 0.92f))
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = activeNotice,
                            color = Color(0xFF0E1117),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                Text(
                    text = hint,
                    color = Color.White,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center
                )

                Button(
                    onClick = onManualFallback,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Black.copy(alpha = 0.72f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.border(
                        1.dp,
                        Color.White.copy(alpha = 0.25f),
                        RoundedCornerShape(12.dp)
                    )
                ) {
                    Text(
                        text = manualButtonLabel,
                        color = EnduPalette.Accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

private class ZxingQrDecoder {
    private val reader = QRCodeReader()
    private val hints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.CHARACTER_SET to "UTF-8",
        DecodeHintType.TRY_HARDER to true
    )
    private var yBuffer = ByteArray(0)

    fun decode(imageProxy: ImageProxy): String? {
        val plane = imageProxy.planes.firstOrNull() ?: return null
        val width = imageProxy.width
        val height = imageProxy.height
        if (width <= 0 || height <= 0) return null

        val needed = width * height
        if (yBuffer.size < needed) {
            yBuffer = ByteArray(needed)
        }

        val buf = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride.coerceAtLeast(1)
        buf.rewind()
        val remaining = buf.remaining()

        if (pixelStride == 1 && rowStride == width && remaining >= needed) {
            buf.get(yBuffer, 0, needed)
        } else if (pixelStride == 1) {
            var dstOffset = 0
            for (row in 0 until height) {
                val srcPos = row * rowStride
                if (srcPos + width > remaining) return null
                buf.position(srcPos)
                buf.get(yBuffer, dstOffset, width)
                dstOffset += width
            }
        } else {
            var dstOffset = 0
            for (row in 0 until height) {
                val rowBase = row * rowStride
                if (rowBase + (width - 1) * pixelStride >= remaining) return null
                for (col in 0 until width) {
                    yBuffer[dstOffset++] = buf.get(rowBase + col * pixelStride)
                }
            }
        }

        val baseSource = PlanarYUVLuminanceSource(
            yBuffer,
            width,
            height,
            0,
            0,
            width,
            height,
            false
        )
        // 1. Escaneo completo estándar e invertido (para TFTs con tema oscuro y QR blanco)
        tryDecodeSource(baseSource, useGlobal = false)?.let { return it }
        tryDecodeSource(baseSource, useGlobal = true)?.let { return it }
        tryDecodeSource(baseSource.invert(), useGlobal = false)?.let { return it }

        // 2. Recorte central con quiet-zone artificial de 24 px y umbralizado adaptativo de contraste
        // para pantallas TFT con borde blanco estrecho, deslumbramiento nocturno o sol directo.
        val boxSide = (minOf(width, height) * 0.68f).toInt().coerceIn(120, minOf(width, height))
        val pad = 24
        val paddedSide = boxSide + pad * 2
        val startX = (width - boxSide) / 2
        val startY = (height - boxSide) / 2
        val totalPadded = paddedSide * paddedSide
        val rawCroppedWhitePad = ByteArray(totalPadded) { 0xFF.toByte() }
        val rawCroppedBlackPad = ByteArray(totalPadded) { 0x00.toByte() }

        var minLum = 255
        var maxLum = 0
        var sumLum = 0L

        for (r in 0 until boxSide) {
            val srcRow = (startY + r) * width + startX
            val dstRow = (r + pad) * paddedSide + pad
            for (c in 0 until boxSide) {
                val lum = yBuffer[srcRow + c].toInt() and 0xFF
                val b = lum.toByte()
                rawCroppedWhitePad[dstRow + c] = b
                rawCroppedBlackPad[dstRow + c] = b
                if (lum < minLum) minLum = lum
                if (lum > maxLum) maxLum = lum
                sumLum += lum
            }
        }

        val paddedSource = PlanarYUVLuminanceSource(
            rawCroppedWhitePad,
            paddedSide,
            paddedSide,
            0,
            0,
            paddedSide,
            paddedSide,
            false
        )
        tryDecodeSource(paddedSource, useGlobal = false)?.let { return it }
        tryDecodeSource(paddedSource, useGlobal = true)?.let { return it }

        // Umbral adaptativo (punto medio real min/max + media local) contra pantallas TFT quemadas u oscuras
        val midThresh = ((minLum + maxLum) / 2).coerceIn(45, 225)
        val meanThresh = ((sumLum / (boxSide.toLong() * boxSide.toLong())).toInt() + 10).coerceIn(45, 225)
        val threshBuf = ByteArray(totalPadded) { 0xFF.toByte() }

        for (r in 0 until boxSide) {
            val dstRow = (r + pad) * paddedSide + pad
            for (c in 0 until boxSide) {
                val lum = rawCroppedWhitePad[dstRow + c].toInt() and 0xFF
                threshBuf[dstRow + c] = if (lum >= midThresh) 0xFF.toByte() else 0x00.toByte()
            }
        }
        val midThreshSource = PlanarYUVLuminanceSource(
            threshBuf,
            paddedSide,
            paddedSide,
            0,
            0,
            paddedSide,
            paddedSide,
            false
        )
        tryDecodeSource(midThreshSource, useGlobal = false)?.let { return it }

        if (kotlin.math.abs(meanThresh - midThresh) >= 10) {
            for (r in 0 until boxSide) {
                val dstRow = (r + pad) * paddedSide + pad
                for (c in 0 until boxSide) {
                    val lum = rawCroppedWhitePad[dstRow + c].toInt() and 0xFF
                    threshBuf[dstRow + c] = if (lum >= meanThresh) 0xFF.toByte() else 0x00.toByte()
                }
            }
            val meanThreshSource = PlanarYUVLuminanceSource(
                threshBuf,
                paddedSide,
                paddedSide,
                0,
                0,
                paddedSide,
                paddedSide,
                false
            )
            tryDecodeSource(meanThreshSource, useGlobal = false)?.let { return it }
        }

        // TFT en modo noche (QR blanco sobre fondo oscuro sin margen oscuro suficiente)
        val darkPaddedSource = PlanarYUVLuminanceSource(
            rawCroppedBlackPad,
            paddedSide,
            paddedSide,
            0,
            0,
            paddedSide,
            paddedSide,
            false
        )
        return tryDecodeSource(darkPaddedSource.invert(), useGlobal = false)
    }

    private fun tryDecodeSource(source: LuminanceSource, useGlobal: Boolean): String? {
        val binarizer = if (useGlobal) GlobalHistogramBinarizer(source) else HybridBinarizer(source)
        val bitmap = BinaryBitmap(binarizer)
        return try {
            reader.decode(bitmap, hints).text?.trim()?.takeIf { it.isNotEmpty() }
        } catch (_: ReaderException) {
            null
        } finally {
            reader.reset()
        }
    }
}

private fun analyzeQrFrame(
    imageProxy: ImageProxy,
    decoder: ZxingQrDecoder,
    handled: AtomicBoolean,
    requireBikeWifiQr: Boolean,
    onDetected: (String) -> Unit,
    onNonBikeQrSeen: (String) -> Unit
) {
    try {
        if (handled.get()) return
        val raw = decoder.decode(imageProxy) ?: return
        if (requireBikeWifiQr && BikeQr.parse(raw) == null) {
            onNonBikeQrSeen(raw)
            return
        }
        if (handled.compareAndSet(false, true)) {
            onDetected(raw)
        }
    } finally {
        imageProxy.close()
    }
}

