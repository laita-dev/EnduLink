package com.oscar.endulink.bike

import androidx.compose.runtime.Composable

/**
 * Lanza el escáner nativo de códigos QR usando la cámara del dispositivo (Android CameraX+ZXing / iOS AVFoundation).
 */
@Composable
expect fun rememberBikeQrScanner(
    onQrScanned: (String) -> Unit,
    onManualInputRequested: () -> Unit,
    onScannerError: (String) -> Unit,
    title: String = "Escanear QR moto",
    hint: String = "Apunta la cámara al código QR de la pantalla TFT de tu moto",
    manualButtonLabel: String = "Introducir QR manualmente",
    requireBikeWifiQr: Boolean = false
): () -> Unit

/**
 * Abre los ajustes Wi-Fi (o de la app en iOS) para conectarse rápidamente tras escanear el QR.
 */
expect fun openPlatformWifiSettings()

/**
 * Conecta automáticamente al punto de acceso Wi-Fi de la moto usando el SSID y contraseña del QR.
 */
expect fun connectToBikeWifi(
    ssid: String,
    password: String,
    onResult: (success: Boolean, message: String) -> Unit
)

/**
 * Empuja en segundo plano (sin abrir pantallas ni diálogos del sistema) el reescaneo y
 * reasociación al Wi-Fi guardado de la moto cuando ésta vuelve a encenderse.
 */
expect fun nudgeBikeWifiReconnect(ssid: String, password: String)

/**
 * Registra un listener de cambios en la interfaz Wi-Fi del dispositivo (conexión, IP nueva o pérdida)
 * para despertar la reconexión automática en cuanto reaparece la pantalla de la moto.
 */
expect fun setPlatformWifiChangeListener(onChanged: () -> Unit)

