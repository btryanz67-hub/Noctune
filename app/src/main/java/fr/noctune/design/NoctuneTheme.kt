package fr.noctune.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import fr.spotifeur.presentation.viewmodel.ColorSchemePair
import fr.spotifeur.ui.theme.SpotifeurTheme

/**
 * Noctune's Liquid Glass theme.
 *
 * It wraps the upstream [SpotifeurTheme] instead of replacing it, so the font, the status-bar
 * handling, the system dynamic colours and the album-art colour override all keep working.
 * On top of that it adds three things, with no change to any screen:
 *
 * - translucent surface containers (see [liquidGlass]),
 * - larger rounded corners ([NoctuneShapes]),
 * - the standard Material motion scheme, which is critically damped (no bounce, no lag), so
 *   components that read the theme's motion specs animate smoothly and settle quickly.
 *
 * Screens tinted by album art open their own nested `MaterialTheme(colorScheme = ...)`, so they
 * keep the album accent. They inherit the shapes and the motion scheme from here.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NoctuneTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    colorSchemePairOverride: ColorSchemePair? = null,
    glass: Boolean = true,
    content: @Composable () -> Unit
) {
    SpotifeurTheme(darkTheme = darkTheme, colorSchemePairOverride = colorSchemePairOverride) {
        val base = MaterialTheme.colorScheme
        val colorScheme = remember(base, glass) { if (glass) base.liquidGlass() else base }
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.standard(),
            shapes = NoctuneShapes,
            typography = MaterialTheme.typography,
            content = content
        )
    }
}
