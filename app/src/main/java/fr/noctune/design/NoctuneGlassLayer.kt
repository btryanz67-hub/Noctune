package fr.noctune.design

import androidx.compose.runtime.staticCompositionLocalOf
import liquidglass.BackdropState

/**
 * The recording of the main screen content that glass surfaces blur and refract.
 *
 * Provided once at the app root. `null` outside it, and glass surfaces then fall back to their
 * solid look.
 */
val LocalNoctuneBackdrop = staticCompositionLocalOf<BackdropState?> { null }
