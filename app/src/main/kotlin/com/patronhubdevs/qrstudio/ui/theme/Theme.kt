package com.patronhubdevs.qrstudio.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.patronhubdevs.qrstudio.domain.settings.AppSettings
import com.patronhubdevs.qrstudio.domain.settings.ThemeMode

private val LightColors = lightColorScheme(
    primary = Color(0xFF2F3FA8), onPrimary = Color.White, primaryContainer = Color(0xFFDEE0FF), onPrimaryContainer = Color(0xFF00105C),
    secondary = Color(0xFF006A6A), onSecondary = Color.White, secondaryContainer = Color(0xFF9CF1F0), onSecondaryContainer = Color(0xFF002020),
    tertiary = Color(0xFF8B4A00), onTertiary = Color.White, tertiaryContainer = Color(0xFFFFDCC2), onTertiaryContainer = Color(0xFF2E1500),
    error = Color(0xFFBA1A1A), errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFFFBFF), surface = Color(0xFFFFFBFF), surfaceVariant = Color(0xFFE3E1EC), onSurfaceVariant = Color(0xFF46464F),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFBBC3FF), onPrimary = Color(0xFF00167F), primaryContainer = Color(0xFF14258A), onPrimaryContainer = Color(0xFFDEE0FF),
    secondary = Color(0xFF80D5D4), onSecondary = Color(0xFF003737), secondaryContainer = Color(0xFF004F4F), onSecondaryContainer = Color(0xFF9CF1F0),
    tertiary = Color(0xFFFFB77C), onTertiary = Color(0xFF4D2600), tertiaryContainer = Color(0xFF6C3A00), onTertiaryContainer = Color(0xFFFFDCC2),
    error = Color(0xFFFFB4AB), errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF121316), surface = Color(0xFF121316), surfaceVariant = Color(0xFF46464F), onSurfaceVariant = Color(0xFFC7C5D0),
)

@Composable
fun QrStudioTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val scheme = when {
        settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
