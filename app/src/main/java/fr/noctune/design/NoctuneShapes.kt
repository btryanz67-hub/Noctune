package fr.noctune.design

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/** Larger, softer corners than the upstream theme, matching the glass panels. */
val NoctuneShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(22.dp),
    large = NoctuneDesignTokens.GlassCornerShape,
    extraLarge = RoundedCornerShape(36.dp),
)
