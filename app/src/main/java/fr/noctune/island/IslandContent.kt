package fr.noctune.island

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.border
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.State
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

private val Ink = Color(0xFF000000)
private val Soft = Color(0xB3FFFFFF)
private const val AUTO_COLLAPSE_MS = 8000L
private const val WINDOW_SHRINK_DELAY_MS = 520L

/**
 * The island's skin. 0: black. 1: the song's colour as a soft gradient. 2: liquid glass, a translucent tinted body with a
 * bright rim, a sheen on the top half and, while the card is open, a highlight drifting across it.
 * An overlay window cannot blur or refract what is behind it, so the glass is drawn, not computed.
 */
@Composable
private fun Modifier.islandSurface(style: Int, tint: Color, glassOpacity: Float, shape: Shape, expanded: Boolean): Modifier = when (style) {
    0 -> clip(shape).background(Ink)
    1 -> clip(shape)
        .background(Brush.linearGradient(listOf(lerp(tint, Color.White, 0.08f), lerp(tint, Color.Black, 0.6f), Ink)))
        .border(1.dp, tint.copy(alpha = 0.55f).let { lerp(it, Color.White, 0.25f) }.copy(alpha = 0.45f), shape)
    else -> {
        val drift = if (expanded) {
            val t = rememberInfiniteTransition(label = "sheen")
            val v by t.animateFloat(0f, 1f, infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart), label = "sheenX")
            v
        } else 0.5f
        clip(shape)
            .background(Ink.copy(alpha = glassOpacity * 0.55f))
            .background(Brush.linearGradient(listOf(tint.copy(alpha = glassOpacity), lerp(tint, Color.Black, 0.5f).copy(alpha = glassOpacity))))
            .drawWithContent {
                drawContent()
                // Sheen: light on the upper half, fading downward.
                drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.20f), 0.5f to Color.White.copy(alpha = 0.04f), 1f to Color.Transparent))
                // Highlight band that slides across the glass.
                val bandX = size.width * (-0.4f + 1.8f * drift)
                drawRect(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = if (expanded) 0.10f else 0f), Color.Transparent),
                        startX = bandX - size.width * 0.25f, endX = bandX + size.width * 0.25f,
                    ),
                )
            }
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.75f), Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.30f))), shape)
    }
}

/** The Dynamic Island: a capsule that grows into a player card, springing between the two. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun IslandContent(state: IslandState, actions: IslandActions) {
    // Any tap bumps this so the card stays open while it is being used.
    var interaction by remember { mutableIntStateOf(0) }
    val expanded = state.expanded

    LaunchedEffect(expanded) {
        if (expanded) actions.windowExpanded(true)
        else { delay(WINDOW_SHRINK_DELAY_MS); actions.windowExpanded(false) }
    }
    LaunchedEffect(expanded, interaction, state.title) {
        if (expanded) { delay(AUTO_COLLAPSE_MS); state.expanded = false }
    }
    LaunchedEffect(state.shown) { if (!state.shown) state.expanded = false }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visible = state.shown,
            enter = scaleIn(spring(0.7f, 420f), initialScale = 0.4f, transformOrigin = TransformOrigin(0.5f, 0f)) + fadeIn(tween(160)),
            exit = scaleOut(tween(220), targetScale = 0.4f, transformOrigin = TransformOrigin(0.5f, 0f)) + fadeOut(tween(180)),
        ) {
            val spec = spring<androidx.compose.ui.unit.Dp>(dampingRatio = 0.72f, stiffness = 360f)
            val width by animateDpAsState(if (expanded) state.expandedWidth.dp else state.pillWidth.dp, spec, label = "w")
            val height by animateDpAsState(if (expanded) state.expandedHeight.dp else state.pillHeight.dp, spec, label = "h")
            val radius by animateDpAsState(if (expanded) 32.dp else (state.pillHeight / 2f).dp, spec, label = "r")
            val shape = RoundedCornerShape(radius)
            val tint by animateColorAsState(state.tint, tween(600), label = "tint")
            Box(
                Modifier.size(width, height).islandSurface(state.style, tint, state.glassOpacity, shape, expanded),
                contentAlignment = Alignment.TopCenter,
            ) {
                Crossfade(targetState = expanded, animationSpec = tween(180), label = "island") { open ->
                    if (open) {
                        Expanded(state, actions, Modifier.requiredSize(state.expandedWidth.dp, state.expandedHeight.dp)) { interaction++ }
                    } else {
                        Pill(
                            state,
                            Modifier.requiredSize(state.pillWidth.dp, state.pillHeight.dp)
                                .combinedClickable(
                                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                                    onClick = { state.expanded = true },
                                    onLongClick = actions::openApp,
                                ),
                        )
                    }
                }
            }
        }
    }
}


/** Scrolls only overflowing lyrics, with the offset driven by playback time on every Compose frame. */
@Composable
private fun IslandScrollingLyric(
    state: IslandState,
    text: String,
    modifier: Modifier,
    fontSize: Int,
    maxLines: Int,
    bold: Boolean = false,
) {
    var textWidthPx by remember(text) { mutableFloatStateOf(0f) }
    var viewportWidthPx by remember { mutableFloatStateOf(0f) }
    val positionState = rememberUpdatedState(state.positionMs)
    val startState = rememberUpdatedState(state.lyricLineStartMs)
    val endState = rememberUpdatedState(state.lyricLineEndMs)
    val playingState = rememberUpdatedState(state.playing)
    val progress = remember(text) { mutableFloatStateOf(0f) }

    LaunchedEffect(text, state.playing, state.lyricLineStartMs, state.lyricLineEndMs) {
        var seenPosition = Long.MIN_VALUE
        var seenAtNanos = 0L
        while (true) {
            withFrameNanos { now ->
                val sample = positionState.value
                if (sample != seenPosition) { seenPosition = sample; seenAtNanos = now }
                val estimate = if (playingState.value) sample + minOf((now - seenAtNanos) / 1_000_000L, 300L) else sample
                val start = startState.value
                val end = endState.value.coerceAtLeast(start + 1L)
                progress.floatValue = ((estimate - start).toFloat() / (end - start)).coerceIn(0f, 1f)
            }
        }
    }

    // One line when it must scroll, up to [maxLines] while it fits. The scrolling text gets the width it needs: inside the
    // capsule's width it would be clipped to it and the part beyond could never slide into view.
    var scrolling by remember(text) { mutableStateOf(maxLines == 1) }
    Box(
        modifier = modifier
            .onSizeChanged { viewportWidthPx = it.width.toFloat() }
            .clip(androidx.compose.ui.graphics.RectangleShape),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = fontSize.sp,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = if (scrolling) 1 else maxLines,
            softWrap = !scrolling,
            overflow = if (scrolling) TextOverflow.Visible else TextOverflow.Clip,
            lineHeight = (fontSize + 3).sp,
            onTextLayout = { layout ->
                if (!scrolling && layout.hasVisualOverflow) scrolling = true
                var widest = 0f
                for (line in 0 until layout.lineCount) widest = maxOf(widest, layout.getLineRight(line) - layout.getLineLeft(line))
                textWidthPx = widest
            },
            modifier = if (scrolling) {
                Modifier.wrapContentWidth(Alignment.Start, unbounded = true).graphicsLayer {
                    // Rest a moment at the start and at the end of the line, move in between.
                    val moved = ((progress.floatValue - 0.15f) / 0.7f).coerceIn(0f, 1f)
                    translationX = -(textWidthPx - viewportWidthPx).coerceAtLeast(0f) * moved
                }
            } else Modifier,
        )
    }
}

/** What the capsule says: the song, and under it the lyric being sung (or the artist when there is none). */
@Composable
private fun Pill(state: IslandState, modifier: Modifier) {
    val h = state.pillHeight
    val twoLines = h >= 34
    Row(modifier.padding(horizontal = (h * 0.18f).dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(state.artwork, Modifier.size((h - 12).coerceAtLeast(16).dp), CircleShape)
        Column(Modifier.weight(1f).padding(horizontal = 8.dp), verticalArrangement = Arrangement.Center) {
            Text(
                state.title, color = Color.White, fontSize = if (twoLines) 11.sp else 12.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 13.sp,
                modifier = Modifier.fillMaxWidth().basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1500),
            )
            if (twoLines) {
                val second = if (state.showLyrics && state.lyricLine.isNotBlank()) state.lyricLine else state.artist
                Crossfade(second, animationSpec = tween(220), label = "second") { text ->
                    if (text == state.artist) {
                        Text(text, color = Soft, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 12.sp, modifier = Modifier.fillMaxWidth())
                    } else {
                        IslandScrollingLyric(state, text, Modifier.fillMaxWidth(), fontSize = 10, maxLines = 1)
                    }
                }
            }
        }
        Equalizer(state.playing, state.accent, Modifier.size(width = 16.dp, height = (h * 0.42f).dp))
    }
}

/** The card: cover, song, lyric line, progress and the three transport buttons. */
@Composable
private fun Expanded(state: IslandState, actions: IslandActions, modifier: Modifier, touched: () -> Unit) {
    Column(modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cover(
                state.artwork,
                Modifier.size(52.dp).clickable(remember { MutableInteractionSource() }, null) { actions.openApp() },
                RoundedCornerShape(14.dp),
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    state.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    modifier = Modifier.fillMaxWidth().basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1500),
                )
                Text(state.artist, color = Soft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Equalizer(state.playing, state.accent, Modifier.size(width = 22.dp, height = 20.dp))
        }
        if (state.showLyrics) {
            Box(Modifier.fillMaxWidth().height(40.dp).padding(top = 8.dp), contentAlignment = Alignment.CenterStart) {
                Crossfade(state.lyricLine, animationSpec = tween(240), label = "lyric") { line ->
                    IslandScrollingLyric(state, line, Modifier.fillMaxWidth(), fontSize = 15, maxLines = 2, bold = true)
                }
            }
        }
        Progress(state, Modifier.fillMaxWidth().padding(top = 8.dp))
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Control(Icons.Rounded.SkipPrevious, 30) { touched(); actions.previous() }
            Control(if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, 38) { touched(); actions.playPause() }
            Control(Icons.Rounded.SkipNext, 30) { touched(); actions.next() }
        }
    }
}

@Composable
private fun Control(icon: androidx.compose.ui.graphics.vector.ImageVector, size: Int, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(remember { MutableInteractionSource() }, null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(size.dp)) }
}

@Composable
private fun Progress(state: IslandState, modifier: Modifier) {
    val fraction = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
    Box(modifier.height(4.dp).clip(CircleShape).background(Color(0x33FFFFFF))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).clip(CircleShape).background(state.accent))
    }
}

@Composable
private fun Cover(url: String?, modifier: Modifier, shape: androidx.compose.ui.graphics.Shape) {
    Box(modifier.clip(shape).background(Color(0xFF2A2A2E)), contentAlignment = Alignment.Center) {
        if (url != null) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Rounded.MusicNote, null, tint = Soft, modifier = Modifier.fillMaxSize(0.55f))
    }
}

/** Three bars bouncing while the music plays, flat while it is paused. */
@Composable
private fun Equalizer(playing: Boolean, color: Color, modifier: Modifier) {
    val transition = rememberInfiniteTransition(label = "eq")
    val bars = listOf(520, 380, 450).mapIndexed { index, period ->
        transition.animateFloat(
            0.25f, 1f,
            infiniteRepeatable(tween(period, easing = LinearEasing), RepeatMode.Reverse, initialStartOffset = androidx.compose.animation.core.StartOffset(index * 130)),
            label = "bar$index",
        )
    }
    Row(modifier, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        bars.forEach { level ->
            val fraction = if (playing) level.value else 0.25f
            Box(Modifier.width(3.dp).fillMaxHeight(fraction).clip(CircleShape).background(color))
        }
    }
}
