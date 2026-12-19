package fr.noctune.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * Lightweight glass-like container.
 *
 * This first pass uses translucent gradients and a fine border rather than a
 * full-screen blur, reducing GPU cost and overdraw. Album-art tint can be
 * passed in as [tint] once palette extraction is integrated.
 */
@Composable
fun NoctuneGlassSurface(
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(NoctuneDesignTokens.GlassCorner)
    val fill = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.14f),
            tint.copy(alpha = 0.10f),
            Color.White.copy(alpha = 0.045f)
        )
    )

    Box(
        modifier = modifier
            .clip(shape)
            .background(fill)
            .border(
                width = NoctuneDesignTokens.GlassBorderWidth,
                brush = Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.34f),
                        Color.White.copy(alpha = 0.08f)
                    )
                ),
                shape = shape
            )
            .padding(NoctuneDesignTokens.GlassContentPadding),
        content = content
    )
}
