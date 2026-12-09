package com.oscar.endulink

import androidx.compose.ui.window.ComposeUIViewController
import com.oscar.endulink.platform.BugReportManager
import com.oscar.endulink.platform.PhoneNotificationCenter
import com.oscar.endulink.platform.showPlatformToast
import com.oscar.endulink.ui.App
import com.oscar.endulink.ui.EnduController
import com.oscar.endulink.ui.EnduPalette
import platform.UIKit.UIViewController

fun MainViewController(): UIViewController = ComposeUIViewController(
    configure = {
        enforceStrictPlistSanityCheck = false
    }
) {
    App()
}

fun importExternalGpx(fileName: String, content: String) {
    EnduController.shared.importGPXContent(name = fileName, content = content)
}

fun notifyExternalGpxError(message: String) {
    showPlatformToast(message)
}

fun handleIncomingGroupLink(url: String) {
    EnduController.shared.handleIncomingGroupLink(url)
}

fun postIosIncomingNotification(appName: String, title: String, body: String) {
    PhoneNotificationCenter.postNotification(
        appName = appName,
        title = title,
        text = body
    )
}

fun onIosAppWillTerminate() {
    EnduController.shared.stop()
}

fun recordIosCrashLog(threadName: String, details: String) {
    BugReportManager.recordCrashLog(threadName, details)
}

fun onIosWifiPathChanged() {
    com.oscar.endulink.bike.notifyIosWifiChanged()
}

fun currentAppAccentArgb(): Long = EnduPalette.accentArgb

fun isValidBikeWifiQr(rawText: String): Boolean =
    com.oscar.endulink.bike.BikeQr.parse(rawText) != null

fun isAppDownloadOnlyBikeQr(rawText: String): Boolean =
    com.oscar.endulink.bike.BikeQr.isAppDownloadOnlyQr(rawText)


