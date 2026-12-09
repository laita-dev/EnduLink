package com.oscar.endulink.platform

import kotlin.concurrent.Volatile
import platform.Foundation.NSBundle
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

actual object PlatformAppUpdater {

    @Volatile
    private var cachedAppStoreUrl: String? = null

    actual fun getAppVersionName(): String {
        val info = NSBundle.mainBundle.infoDictionary
        return info?.get("CFBundleShortVersionString") as? String ?: "0.1.0"
    }

    actual fun getAppPackageId(): String {
        return NSBundle.mainBundle.bundleIdentifier ?: "com.laitadev.endulink"
    }

    actual fun isTestChannel(): Boolean {
        val bundleIsTest = NSBundle.mainBundle.bundleIdentifier?.endsWith(".test") == true
        return bundleIsTest || getAppVersionName().contains("-")
    }

    actual fun isStoreManagedDistribution(): Boolean {
        // Las versiones de producción siempre se actualizan por App Store / TestFlight;
        // únicamente el canal -test usa GitHub Releases.
        return !isTestChannel()
    }

    private fun isTestFlightReceipt(): Boolean {
        return try {
            NSBundle.mainBundle.appStoreReceiptURL?.lastPathComponent == "sandboxReceipt"
        } catch (_: Exception) {
            false
        }
    }

    actual fun openExternalUrl(url: String) {
        val clean = url.trim()
        if (clean.isEmpty()) return
        val nsUrl = NSURL.URLWithString(clean) ?: return
        // En iOS 18+ / SDK 26 el método openURL(nsUrl) de 1 parámetro fue eliminado/inoperativo:
        // es obligatorio usar openURL(_:options:completionHandler:) en el hilo principal.
        dispatch_async(dispatch_get_main_queue()) {
            UIApplication.sharedApplication.openURL(
                nsUrl,
                options = emptyMap<Any?, Any>(),
                completionHandler = null
            )
        }
    }

    actual fun openStoreListing(storeUrl: String?) {
        val target = storeUrl?.takeIf { it.isNotBlank() }
            ?: cachedAppStoreUrl?.takeIf { it.isNotBlank() }
            ?: if (isTestFlightReceipt()) ENDULINK_TESTFLIGHT_URL else ENDULINK_APPSTORE_SEARCH_URL
        openExternalUrl(target)
    }

    actual suspend fun checkStoreUpdate(): Result<StoreUpdateCheckResult> {
        val currentVersion = getAppVersionName()
        val lookupResult = AppUpdateManager.checkAppStoreUpdate(
            bundleId = getAppPackageId(),
            currentVersion = currentVersion
        )
        return lookupResult.map { info ->
            if (info.isPublishedInStore && !info.storeUrl.isNullOrBlank()) {
                cachedAppStoreUrl = info.storeUrl
                info
            } else if (!info.isPublishedInStore) {
                val isTestFlight = isTestFlightReceipt()
                val fallbackStoreUrl = if (isTestFlight) {
                    ENDULINK_TESTFLIGHT_URL
                } else {
                    cachedAppStoreUrl ?: ENDULINK_APPSTORE_SEARCH_URL
                }
                if (isTestFlight) {
                    val latestStable = AppUpdateManager.checkForUpdate().getOrNull()
                    val hasNewer = latestStable?.isNewer == true
                    info.copy(
                        isUpdateAvailable = hasNewer,
                        availableVersionName = if (hasNewer) latestStable?.versionName else null,
                        releaseNotes = if (hasNewer) latestStable?.releaseNotes else null,
                        storeUrl = fallbackStoreUrl,
                        statusDetail = "Las actualizaciones de esta beta se instalan desde TestFlight."
                    )
                } else {
                    info.copy(
                        storeUrl = fallbackStoreUrl,
                        statusDetail = "Las actualizaciones de esta edición se gestionan a través de App Store."
                    )
                }
            } else {
                info
            }
        }
    }

    actual suspend fun startStoreUpdate(storeUrl: String?): Boolean {
        openStoreListing(storeUrl)
        return true
    }

    actual suspend fun downloadAndInstallApk(url: String, onProgress: (Float) -> Unit): Boolean {
        openExternalUrl(url)
        return true
    }
}

