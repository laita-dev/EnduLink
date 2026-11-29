package com.oscar.endulink.platform

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable

@Composable
actual fun rememberPlatformSafeAreaPadding(): PaddingValues {
    return WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
}

