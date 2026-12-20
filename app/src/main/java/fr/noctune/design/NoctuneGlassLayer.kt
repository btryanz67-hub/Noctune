package fr.noctune.design

import androidx.compose.runtime.staticCompositionLocalOf
import com.styropyr0.prismal.sources.PrismalGlassLayer

/**
 * The recording of the main screen content that glass surfaces blur and refract.
 *
 * Provided once at the app root. `null` outside it, and glass surfaces then fall back to their
 * solid look.
 */
val LocalNoctuneGlassLayer = staticCompositionLocalOf<PrismalGlassLayer?> { null }
