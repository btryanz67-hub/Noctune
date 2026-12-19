package fr.noctune.design

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val NoctuneDarkFallback = darkColorScheme()
private val NoctuneLightFallback = lightColorScheme()

/**
 * Noctune theme foundation.
 *
 * Android system Dynamic Color is used as a fallback in v0.1. Album-art-derived
 * accent colors will be supplied by the player state in a later milestone.
 */
@Composable
fun NoctuneTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && darkTheme ->
            dynamicDarkColorScheme(context)
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            dynamicLightColorScheme(context)
        darkTheme -> NoctuneDarkFallback
        else -> NoctuneLightFallback
    }

    MaterialTheme(
        colorScheme = colors,
        content = content
    )
}
