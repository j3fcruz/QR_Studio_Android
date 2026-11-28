package com.patronhubdevs.qrstudio.feature.common

import androidx.compose.runtime.staticCompositionLocalOf

/** Null in previews and tests: sheets then behave exactly as before and show no shield information. */
val LocalShieldBridge = staticCompositionLocalOf<ShieldBridge?> { null }
