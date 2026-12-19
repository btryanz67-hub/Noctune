package fr.noctune.design

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * Noctune visual constants.
 * Keep glass effects restrained to avoid excessive overdraw on mid-range devices.
 */
object NoctuneDesignTokens {
    val GlassCorner = 28.dp
    val GlassCornerShape = RoundedCornerShape(GlassCorner)
    val GlassBorderWidth = 1.dp
    val GlassContentPadding = 16.dp
    val CompactGlassCorner = 20.dp
}
