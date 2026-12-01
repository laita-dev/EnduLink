package com.oscar.endulink.platform

import platform.Foundation.NSBundle
import platform.Foundation.NSURL
import platform.UIKit.UIApplication

actual object PlatformAppUpdater {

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
        // Las versiones de producción siempre se actualizan por App Store;
        // únicamente el canal -test usa GitHub Releases.
        return !isTestChannel()
    }

    actual fun openExternalUrl(url: String) {
        val nsUrl = NSURL.URLWithString(url) ?: return
        UIApplication.sharedApplication.openURL(nsUrl)
    }

    actual suspend fun checkStoreUpdate(): Result<StoreUpdateCheckResult> {
        return AppUpdateManager.checkAppStoreUpdate(
            bundleId = getAppPackageId(),
            currentVersion = getAppVersionName()
        )
    }

    actual suspend fun startStoreUpdate(storeUrl: String?): Boolean {
        val target = storeUrl?.takeIf { it.isNotBlank() } ?: "https://apps.apple.com/"
        openExternalUrl(target)
        return true
    }

    actual suspend fun downloadAndInstallApk(url: String, onProgress: (Float) -> Unit): Boolean {
        openExternalUrl(url)
        return true
    }
}

