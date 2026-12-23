package com.oscar.endulink.platform

import android.os.Build

actual fun getPlatformName(): String {
    val release = Build.VERSION.RELEASE?.trim().orEmpty()
    val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
    val model = Build.MODEL?.trim().orEmpty()
    val deviceLabel = when {
        manufacturer.isNotEmpty() && model.isNotEmpty() -> {
            if (model.startsWith(manufacturer, ignoreCase = true)) model else "$manufacturer $model"
        }
        model.isNotEmpty() -> model
        manufacturer.isNotEmpty() -> manufacturer
        else -> ""
    }
    val osPart = if (release.isNotEmpty()) "Android $release" else "Android"
    return if (deviceLabel.isNotEmpty()) "$osPart ($deviceLabel)" else osPart
}
