package fr.noctune.design

import androidx.compose.material3.ColorScheme

/**
 * Translucency of the Material 3 surface-container roles.
 *
 * Cards, navigation bars, sheets, menus and dialogs all read these roles, so making them
 * partly transparent gives the whole app a glass look without touching a single screen.
 * Higher containers stay more opaque because menus and dialogs sit over text.
 * Tune the values here; 1f means fully opaque.
 */
object NoctuneGlassAlpha {
    const val Lowest = 0.60f
    const val Low = 0.72f
    const val Container = 0.82f
    const val High = 0.90f
    const val Highest = 0.94f
}

/**
 * Returns this scheme with translucent surface containers.
 *
 * Only the container roles change. `background`, `surface` and every accent role stay as they
 * are, so the album-art accent, the system dynamic colour and text contrast are all preserved.
 */
fun ColorScheme.liquidGlass(): ColorScheme = copy(
    surfaceContainerLowest = surfaceContainerLowest.copy(alpha = NoctuneGlassAlpha.Lowest),
    surfaceContainerLow = surfaceContainerLow.copy(alpha = NoctuneGlassAlpha.Low),
    surfaceContainer = surfaceContainer.copy(alpha = NoctuneGlassAlpha.Container),
    surfaceContainerHigh = surfaceContainerHigh.copy(alpha = NoctuneGlassAlpha.High),
    surfaceContainerHighest = surfaceContainerHighest.copy(alpha = NoctuneGlassAlpha.Highest),
)
