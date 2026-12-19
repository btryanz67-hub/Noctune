package fr.noctune.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.isSystemInDarkTheme

/**
 * Lightweight glass-like container. Uses gradients and a subtle stroke rather
 * than a full-screen blur to reduce GPU cost on mid-range devices.
 */
@Composable
fun NoctuneGlassSurface(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(NoctuneDesignTokens.GlassCornerDp.dp)
    val tint = if (dark) NoctuneDesignTokens.GlassTintDark else NoctuneDesignTokens.GlassTintLight
    val stroke = if (dark) NoctuneDesignTokens.GlassStrokeDark else NoctuneDesignTokens.GlassStrokeLight

    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(tint, tint.copy(alpha = if (dark) 0.72f else 0.88f), tint)
                )
            )
            .border(1.dp, stroke, shape),
        content = content
    )
}
