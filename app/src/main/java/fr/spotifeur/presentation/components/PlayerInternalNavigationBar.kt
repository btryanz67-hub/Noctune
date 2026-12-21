package fr.spotifeur.presentation.components

import fr.spotifeur.presentation.navigation.navigateToTopLevelSafely

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import com.styropyr0.prismal.PrismalGlassSurface
import com.styropyr0.prismal.shapes.PrismalRoundedRectangle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import fr.spotifeur.BottomNavItem
import fr.spotifeur.data.preferences.NavBarStyle
import fr.spotifeur.presentation.components.scoped.CustomNavigationBarItem
import fr.spotifeur.presentation.navigation.Screen
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val NavBarContentHeight = 90.dp // Altura del contenido de la barra de navegación
internal val NavBarCompactContentHeight = 64.dp
internal val NavBarContentHeightFullWidth = NavBarContentHeight // Altura del contenido de la barra de navegación en modo completo
private val MainScreenBottomGradientExtraHeight = MiniPlayerHeight + MiniPlayerBottomSpacer + 8.dp
// Some OEM freeform/floating-window modes can report a bottom inset close to the whole window height.
internal val MaxNavigationBarBottomInset = 96.dp

internal fun sanitizeNavigationBarBottomInset(systemNavBarInset: Dp): Dp {
    if (!systemNavBarInset.value.isFinite()) return 0.dp
    return systemNavBarInset.coerceIn(0.dp, MaxNavigationBarBottomInset)
}

internal fun calculatePlayerSheetCollapsedTargetY(
    containerHeightPx: Float,
    collapsedContentHeightPx: Float,
    bottomMarginPx: Float,
    bottomSpacerPx: Float
): Float {
    val safeContainerHeightPx = containerHeightPx.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val safeCollapsedContentHeightPx = collapsedContentHeightPx.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val safeBottomMarginPx = bottomMarginPx.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val safeBottomSpacerPx = bottomSpacerPx.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val maxTargetY = (safeContainerHeightPx - safeCollapsedContentHeightPx).coerceAtLeast(0f)

    return (safeContainerHeightPx - safeCollapsedContentHeightPx - safeBottomMarginPx - safeBottomSpacerPx)
        .coerceIn(0f, maxTargetY)
}

internal fun resolveNavBarContentHeight(compactMode: Boolean): Dp =
    if (compactMode) NavBarCompactContentHeight else NavBarContentHeight

internal fun resolveMainScreenBottomGradientHeight(compactMode: Boolean): Dp =
    resolveNavBarContentHeight(compactMode) + MainScreenBottomGradientExtraHeight

internal fun resolveNavBarSurfaceHeight(
    navBarStyle: String,
    systemNavBarInset: Dp,
    compactMode: Boolean
): Dp {
    val contentHeight = resolveNavBarContentHeight(compactMode)
    return if (navBarStyle == NavBarStyle.FULL_WIDTH) {
        contentHeight + systemNavBarInset
    } else {
        contentHeight
    }
}

internal fun resolveNavBarOccupiedHeight(
    systemNavBarInset: Dp,
    compactMode: Boolean
): Dp = resolveNavBarContentHeight(compactMode) + systemNavBarInset

@Composable
private fun PlayerInternalNavigationItemsRow(
    navController: NavHostController,
    navItems: ImmutableList<BottomNavItem>,
    currentRoute: String?,
    modifier: Modifier = Modifier,
    navBarStyle: String,
    compactMode: Boolean,
    bottomBarPadding: Dp,
    onSearchIconDoubleTap: () -> Unit
) {
    val navBarInsetPadding = sanitizeNavigationBarBottomInset(
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    )
    // Maintain invariant: bottomBarPadding + innerRowPadding = the sanitized system nav bar inset.
    // This prevents nav items from appearing behind the gesture bar during style transitions,
    // e.g. FULL_WIDTH→DEFAULT where bottomBarPadding starts at 0 and animates to systemNavBarInset.
    val innerRowPadding = (navBarInsetPadding - bottomBarPadding).coerceAtLeast(0.dp)
    val latestCurrentRoute by rememberUpdatedState(currentRoute)
    val latestOnSearchIconDoubleTap by rememberUpdatedState(onSearchIconDoubleTap)
    val latestNavigationEnabled by rememberUpdatedState(currentRoute != null)

    val rowModifier = if (navBarStyle == NavBarStyle.FULL_WIDTH) {
        modifier
            .fillMaxWidth()
            .padding(top = 0.dp, bottom = innerRowPadding, start = 12.dp, end = 12.dp)
    } else {
        modifier
            .padding(start = 10.dp, end = 10.dp, bottom = innerRowPadding)
            .fillMaxWidth()
    }
    val barScope = rememberCoroutineScope()
    val density = LocalDensity.current
    BoxWithConstraints(modifier = rowModifier) {
    // A glass lens follows the selected tab, springs there when the tab changes and can be dragged
    // from tab to tab. It magnifies the icons under it, swells while it moves and shrinks when it settles.
    val glassLayer = fr.noctune.design.LocalNoctuneGlassLayer.current
    val count = navItems.size.coerceAtLeast(1)
    val selectedIndex = navItems.indexOfFirst { it.screen.route == currentRoute }
    val itemWidthPx = constraints.maxWidth.toFloat() / count
    val rowWidthPx = constraints.maxWidth
    val rowHeightPx = constraints.maxHeight
    val bubbleX = remember { Animatable(0f) }
    var dragging by remember { mutableStateOf(false) }
    var placed by remember { mutableStateOf(false) }
    val lensSpring = remember { spring<Float>(dampingRatio = 0.62f, stiffness = 380f) }
    LaunchedEffect(selectedIndex, itemWidthPx) {
        if (!dragging && selectedIndex >= 0 && itemWidthPx > 0f) {
            val target = itemWidthPx * selectedIndex
            // The first placement is not animated.
            if (!placed) { placed = true; bubbleX.snapTo(target) } else bubbleX.animateTo(target, lensSpring)
        }
    }
    val nearestIndex by remember(itemWidthPx, count) {
        derivedStateOf { if (itemWidthPx > 0f) (bubbleX.value / itemWidthPx).roundToInt().coerceIn(0, count - 1) else 0 }
    }
    val activeIndex = if (dragging) nearestIndex else selectedIndex
    val swell by animateFloatAsState(if (dragging || bubbleX.isRunning) 1f else 0f, spring(0.75f, 320f), label = "navBubbleSwell")
    val bubbleAlpha by animateFloatAsState(if (selectedIndex >= 0) 1f else 0f, tween(200), label = "navBubbleAlpha")
    val bubbleInsetPx = with(density) { 6.dp.toPx() }
    val bubbleHeightPx = (rowHeightPx - 2 * bubbleInsetPx).coerceAtLeast(1f)
    val dragModifier = Modifier.pointerInput(itemWidthPx, count, navItems) {
        detectHorizontalDragGestures(
            onDragStart = { dragging = true },
            onDragEnd = {
                val index = nearestIndex
                dragging = false
                barScope.launch { bubbleX.animateTo(itemWidthPx * index, lensSpring) }
                val route = navItems[index].screen.route
                // The lens is already moving: the heavy part, composing the next screen, waits for the next frame.
                if (route != latestCurrentRoute && latestNavigationEnabled) barScope.launch { withFrameNanos { }; navController.navigateToTopLevelSafely(route) }
            },
            onDragCancel = {
                dragging = false
                barScope.launch { bubbleX.animateTo(itemWidthPx * selectedIndex.coerceAtLeast(0), lensSpring) }
            },
        ) { change, delta ->
            change.consume()
            barScope.launch { bubbleX.snapTo((bubbleX.value + delta).coerceIn(0f, itemWidthPx * (count - 1))) }
        }
    }
    val scope = rememberCoroutineScope()
    var lastSearchTapTimestamp by remember { mutableStateOf(0L) }
    val clickFor: (BottomNavItem) -> () -> Unit = { item ->
        click@{
            if (!latestNavigationEnabled) {
                lastSearchTapTimestamp = 0L
                return@click
            }
            val itemRoute = item.screen.route
            val isSearchTab = itemRoute == Screen.Search.route
            val isAlreadySelected = latestCurrentRoute == itemRoute
            // The lens leaves at once; the next screen is composed one frame later so that frame is not the one the lens starts in.
            val goTo: () -> Unit = {
                val index = navItems.indexOf(item)
                if (index >= 0 && itemWidthPx > 0f) barScope.launch { bubbleX.animateTo(itemWidthPx * index, lensSpring) }
                scope.launch { withFrameNanos { }; navController.navigateToTopLevelSafely(itemRoute) }
            }
            if (isSearchTab) {
                val now = SystemClock.elapsedRealtime()
                val isDoubleTap = now - lastSearchTapTimestamp <= 350L
                lastSearchTapTimestamp = now
                if (!isAlreadySelected) goTo()
                if (isDoubleTap) {
                    lastSearchTapTimestamp = 0L
                    if (isAlreadySelected) {
                        latestOnSearchIconDoubleTap()
                    } else {
                        scope.launch {
                            delay(200L)
                            latestOnSearchIconDoubleTap()
                        }
                    }
                }
            } else if (!isAlreadySelected) {
                lastSearchTapTimestamp = 0L
                goTo()
            } else {
                lastSearchTapTimestamp = 0L
            }
        }
    }

    // The real items. Under the lens they are cut out: the lens shows its own magnified copy instead.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (bubbleAlpha > 0.01f) {
                    val w = itemWidthPx * (1f + 0.26f * swell) * 0.985f
                    val h = bubbleHeightPx * (1f + 0.26f * swell) * 0.985f
                    val cx = bubbleX.value + itemWidthPx / 2f
                    val cy = bubbleInsetPx + bubbleHeightPx / 2f
                    drawRoundRect(
                        color = Color.Black,
                        topLeft = Offset(cx - w / 2f, cy - h / 2f),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(h / 2f),
                        blendMode = BlendMode.Clear,
                    )
                }
            }
            .then(dragModifier)
    ) {
        NavItemsRow(
            navItems = navItems,
            activeIndex = activeIndex,
            compactMode = compactMode,
            clickFor = clickFor,
            enabled = currentRoute != null,
        )
    }
    if (bubbleAlpha > 0.01f) {
        val lensModifier = Modifier
            .offset { IntOffset(bubbleX.value.roundToInt(), bubbleInsetPx.roundToInt()) }
            .width(with(density) { itemWidthPx.toDp() })
            .height(with(density) { bubbleHeightPx.toDp() })
            .graphicsLayer {
                alpha = bubbleAlpha
                scaleX = 1f + 0.26f * swell
                scaleY = 1f + 0.26f * swell
            }
        val lensContent: @Composable () -> Unit = {
            // The magnified copy of the items, centred on the lens and clipped to it by the glass.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layout { measurable, c ->
                        val placeable = measurable.measure(Constraints.fixed(rowWidthPx, rowHeightPx))
                        layout(c.maxWidth, c.maxHeight) {
                            val x = bubbleX.value
                            val zoom = 1.3f - 0.1f * swell
                            val pivot = TransformOrigin(
                                (x + itemWidthPx / 2f) / rowWidthPx,
                                (bubbleInsetPx + bubbleHeightPx / 2f) / rowHeightPx,
                            )
                            placeable.placeWithLayer(-x.roundToInt(), -bubbleInsetPx.roundToInt()) {
                                scaleX = zoom
                                scaleY = zoom
                                transformOrigin = pivot
                            }
                        }
                    }
                    .clearAndSetSemantics { }
            ) {
                NavItemsRow(
                    navItems = navItems,
                    activeIndex = activeIndex,
                    compactMode = compactMode,
                    clickFor = null,
                    enabled = true,
                    lens = true,
                )
            }
        }
        if (glassLayer != null) {
            PrismalGlassSurface(
                backdrop = glassLayer,
                modifier = lensModifier,
                shape = { PrismalRoundedRectangle(with(density) { (bubbleHeightPx / 2f).toDp() }) },
                blurRadius = 0.5.dp,
                surfaceColor = Color.White.copy(alpha = 0.10f + 0.06f * swell),
                refractionHeightPx = with(density) { (14.dp + 10.dp * swell).toPx() },
                refractionAmountPx = with(density) { (26.dp + 26.dp * swell).toPx() },
                chromaticAberration = 0.5f + 0.5f * swell,
            ) { lensContent() }
        } else {
            // Light lens: no shader, just a clipped capsule with a glassy gradient and a rim.
            val lensShape = RoundedCornerShape(percent = 50)
            Box(
                modifier = lensModifier
                    .clip(lensShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.16f))
                        )
                    )
                    .border(
                        1.dp,
                        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.75f), Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.45f))),
                        lensShape
                    )
            ) { lensContent() }
        }
    }
    }
}

/** The tab items. With a null [clickFor] they are a plain, untouchable picture (the lens copy). */
@Composable
private fun NavItemsRow(
    navItems: ImmutableList<BottomNavItem>,
    activeIndex: Int,
    compactMode: Boolean,
    clickFor: ((BottomNavItem) -> () -> Unit)?,
    enabled: Boolean,
    lens: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        navItems.forEachIndexed { index, item ->
            val isSelected = activeIndex == index
            val selectedColor = if (lens) Color.White else MaterialTheme.colorScheme.primary
            val unselectedColor = if (lens) Color.White.copy(alpha = 0.92f) else MaterialTheme.colorScheme.onSurfaceVariant
            val iconPainterResId = if (isSelected && item.selectedIconResId != null && item.selectedIconResId != 0) {
                item.selectedIconResId
            } else {
                item.iconResId
            }
            val localizedLabel = stringResource(id = item.labelResId)
            val iconLambda: @Composable () -> Unit = remember(iconPainterResId, localizedLabel) {
                { Icon(painter = painterResource(id = iconPainterResId), contentDescription = localizedLabel) }
            }
            val labelLambda: (@Composable () -> Unit)? = if (compactMode) {
                null
            } else {
                remember(localizedLabel) { { Text(localizedLabel) } }
            }
            val onClick = remember(item, clickFor) { clickFor?.invoke(item) ?: {} }
            CustomNavigationBarItem(
                modifier = Modifier.weight(1f),
                selected = isSelected,
                onClick = onClick,
                enabled = enabled,
                interactive = clickFor != null,
                compactMode = compactMode,
                icon = iconLambda,
                selectedIcon = iconLambda,
                label = labelLambda,
                contentDescription = localizedLabel,
                alwaysShowLabel = true,
                selectedIconColor = selectedColor,
                unselectedIconColor = unselectedColor,
                selectedTextColor = selectedColor,
                unselectedTextColor = unselectedColor,
                indicatorColor = Color.Transparent
            )
        }
    }
}

@Composable
fun PlayerInternalNavigationBar(
    navController: NavHostController,
    navItems: ImmutableList<BottomNavItem>,
    currentRoute: String?,
    modifier: Modifier = Modifier,
    navBarStyle: String,
    compactMode: Boolean,
    bottomBarPadding: Dp = 0.dp,
    onSearchIconDoubleTap: () -> Unit = {}
) {
    PlayerInternalNavigationItemsRow(
        navController = navController,
        navItems = navItems,
        currentRoute = currentRoute,
        navBarStyle = navBarStyle,
        compactMode = compactMode,
        bottomBarPadding = bottomBarPadding,
        onSearchIconDoubleTap = onSearchIconDoubleTap,
        modifier = modifier
    )
}
