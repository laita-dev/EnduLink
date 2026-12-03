package com.oscar.endulink.platform

expect object BackgroundServiceController {
    fun startKeepAlive(highPower: Boolean = true, forOfflineDownload: Boolean = false)
    fun stopKeepAlive()
    fun updateOfflineDownloadNotification(
        label: String,
        completed: Int,
        total: Int,
        isDownloading: Boolean,
        finishedSuccessfully: Boolean = false
    )
}

