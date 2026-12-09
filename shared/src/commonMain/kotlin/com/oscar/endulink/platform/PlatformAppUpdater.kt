package com.oscar.endulink.platform

data class StoreUpdateCheckResult(
    val isUpdateAvailable: Boolean,
    val availableVersionName: String? = null,
    val releaseNotes: String? = null,
    val storeUrl: String? = null,
    val canStartInAppUpdate: Boolean = false,
    val isPublishedInStore: Boolean = true,
    val statusDetail: String? = null
)

expect object PlatformAppUpdater {
    fun getAppVersionName(): String
    fun getAppPackageId(): String
    fun isTestChannel(): Boolean
    fun isStoreManagedDistribution(): Boolean
    fun openExternalUrl(url: String)
    fun openStoreListing(storeUrl: String? = null)
    suspend fun checkStoreUpdate(): Result<StoreUpdateCheckResult>
    suspend fun startStoreUpdate(storeUrl: String? = null): Boolean
    suspend fun downloadAndInstallApk(url: String, onProgress: (Float) -> Unit): Boolean
}

const val ENDULINK_PRIVACY_POLICY_URL = "https://laita-dev.github.io/EnduLink/privacy/"
const val ENDULINK_TESTFLIGHT_URL = "https://testflight.apple.com/join/h2wHdAjP"
const val ENDULINK_APPSTORE_SEARCH_URL = "https://apps.apple.com/search?term=EnduLink"

