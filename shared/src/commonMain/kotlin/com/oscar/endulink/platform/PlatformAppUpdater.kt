package com.oscar.endulink.platform

expect object PlatformAppUpdater {
    fun getAppVersionName(): String
    fun isTestChannel(): Boolean
    fun isStoreManagedDistribution(): Boolean
    fun openExternalUrl(url: String)
    suspend fun downloadAndInstallApk(url: String, onProgress: (Float) -> Unit): Boolean
}

const val ENDULINK_PRIVACY_POLICY_URL = "https://laita-dev.github.io/EnduLink/privacy/"

