package liquidglass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * LIQUID GLASS untuk Jetpack Compose (Android 13+ untuk efek penuh).
 *
 * Cara kerja:
 *  1. Bungkus latar (konten yang mau "ditembus" kaca) dengan Modifier.backdropSource(state).
 *  2. Elemen kaca HARUS berada DI LUAR/DI ATAS latar itu (bukan anaknya).
 *  3. Pasang Modifier.liquidGlass(state, ...) pada elemen kaca.
 *
 * Latar sebaiknya opak (punya warna/gambar penuh), karena shader mengasumsikan alpha 1.
 * Di bawah Android 13, kaca jatuh ke panel putih transparan biasa.
 */

/** Menyimpan rekaman latar yang dibaca oleh semua elemen kaca. */
class BackdropState internal constructor(internal val layer: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberBackdropState(): BackdropState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { BackdropState(layer) }
}

/** Tandai konten ini sebagai latar yang akan dibiaskan oleh kaca. */
fun Modifier.backdropSource(state: BackdropState): Modifier = this
    .onGloballyPositioned { state.origin = it.positionInWindow() }
    .drawWithContent {
        state.layer.record(
            this,
            layoutDirection,
            IntSize(size.width.toInt(), size.height.toInt())
        ) {
            this@drawWithContent.drawContent()
        }
        drawLayer(state.layer)
    }

/**
 * Jadikan elemen ini kaca yang membiaskan latar.
 *
 * @param refraction seberapa kuat tepi membelokkan latar
 * @param dispersion pemisahan warna (pelangi tipis) di tepi
 * @param rimWidth lebar zona tepi yang membias
 * @param blur blur halus di dalam kaca (0 = tajam)
 * @param live paksa gambar ulang tiap frame, aktifkan hanya kalau kaca tidak ikut
 *             bergerak saat latar bergulir/animasi (lebih boros baterai)
 */
fun Modifier.liquidGlass(
    state: BackdropState,
    cornerRadius: Dp = 28.dp,
    refraction: Dp = 14.dp,
    dispersion: Float = 0.12f,
    rimWidth: Dp = 18.dp,
    blur: Dp = 6.dp,
    tint: Color = Color.White.copy(alpha = 0.10f),
    live: Boolean = false,
): Modifier = composed {
    var position by remember { mutableStateOf(Offset.Zero) }
    var tick by remember { mutableLongStateOf(0L) }
    if (live) {
        LaunchedEffect(Unit) {
            while (true) withFrameNanos { tick = it }
        }
    }
    this
        .onGloballyPositioned { position = it.positionInWindow() }
        .drawWithCache {
            val w = size.width
            val h = size.height
            val glassLayer = obtainGraphicsLayer()
            val radius = minOf(cornerRadius.toPx(), minOf(w, h) / 2f)
            val clip = Path().apply {
                addRoundRect(RoundRect(0f, 0f, w, h, CornerRadius(radius, radius)))
            }
            val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && w > 0f && h > 0f) {
                glassLayer.renderEffect = glassEffect(
                    w, h, radius,
                    refraction.toPx(), dispersion, rimWidth.toPx(), blur.toPx(), tint
                ).asComposeRenderEffect()
            }
            onDrawWithContent {
                @Suppress("UNUSED_VARIABLE")
                val frame = tick
                if (supported && w > 0f && h > 0f) {
                    val shift = position - state.origin
                    glassLayer.record(
                        this,
                        layoutDirection,
                        IntSize(w.toInt(), h.toInt())
                    ) {
                        translate(-shift.x, -shift.y) { drawLayer(state.layer) }
                    }
                    clipPath(clip) { drawLayer(glassLayer) }
                } else {
                    clipPath(clip) { drawRect(Color.White.copy(alpha = 0.22f)) }
                }
                drawContent()
            }
        }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun glassEffect(
    w: Float,
    h: Float,
    radius: Float,
    refraction: Float,
    dispersion: Float,
    rim: Float,
    blur: Float,
    tint: Color,
): RenderEffect {
    val shader = RuntimeShader(GLASS_AGSL)
    shader.setFloatUniform("size", w, h)
    shader.setFloatUniform("radius", radius)
    shader.setFloatUniform("refraction", refraction)
    shader.setFloatUniform("dispersion", dispersion)
    shader.setFloatUniform("rim", maxOf(rim, 1f))
    shader.setFloatUniform("tint", tint.red, tint.green, tint.blue, tint.alpha)
    val refract = RenderEffect.createRuntimeShaderEffect(shader, "content")
    return if (blur > 0.5f) {
        val blurEffect = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
        RenderEffect.createChainEffect(refract, blurEffect)
    } else {
        refract
    }
}

private const val GLASS_AGSL = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float refraction;
uniform float dispersion;
uniform float rim;
uniform float4 tint;

float sdRoundRect(float2 p, float2 halfSize, float r) {
    float2 q = abs(p) - halfSize + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 p = coord - halfSize;
    float depth = -sdRoundRect(p, halfSize, radius);

    float e = 1.0;
    float2 g = float2(
        sdRoundRect(p + float2(e, 0.0), halfSize, radius) - sdRoundRect(p - float2(e, 0.0), halfSize, radius),
        sdRoundRect(p + float2(0.0, e), halfSize, radius) - sdRoundRect(p - float2(0.0, e), halfSize, radius)
    );
    float2 n = g / max(length(g), 0.0001);

    float t = clamp(1.0 - depth / rim, 0.0, 1.0);
    float bend = t * t;
    float2 shift = n * bend * refraction;

    float2 lo = float2(0.0);
    float2 hi = size - float2(1.0);
    half4 cr = content.eval(clamp(coord - shift * (1.0 + dispersion), lo, hi));
    half4 cg = content.eval(clamp(coord - shift, lo, hi));
    half4 cb = content.eval(clamp(coord - shift * (1.0 - dispersion), lo, hi));

    float3 col = float3(cr.r, cg.g, cb.b);
    col = mix(col, tint.rgb, tint.a);

    float light = 0.5 + 0.5 * dot(n, normalize(float2(-0.6, -0.8)));
    float spec = pow(t, 3.0) * light;
    col += float3(spec * 0.45);

    return half4(half3(clamp(col, 0.0, 1.0)), 1.0);
}
"""

/** Panel kaca serbaguna (kartu, mini player, tombol lebar). */
@Composable
fun GlassSurface(
    state: BackdropState,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 28.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .liquidGlass(state, cornerRadius)
            .border(0.8.dp, Color.White.copy(alpha = 0.30f), RoundedCornerShape(cornerRadius)),
        content = content,
    )
}

data class GlassTab(val label: String, val icon: ImageVector)

/** Tab bar melayang gaya iOS 26: gelembung kaca bergeser ke tab terpilih. */
@Composable
fun GlassTabBar(
    state: BackdropState,
    tabs: List<GlassTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val barHeight = 68.dp
    val pad = 6.dp
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(barHeight)
            .liquidGlass(
                state,
                cornerRadius = barHeight / 2,
                refraction = 16.dp,
                rimWidth = 22.dp,
            )
            .border(0.8.dp, Color.White.copy(alpha = 0.30f), RoundedCornerShape(barHeight / 2))
    ) {
        val itemWidth = (maxWidth - pad * 2) / tabs.size
        val bubbleX by animateDpAsState(
            targetValue = pad + itemWidth * selectedIndex,
            animationSpec = spring(dampingRatio = 0.62f, stiffness = 380f),
            label = "glassTabBubbleX",
        )
        Box(
            Modifier
                .offset(x = bubbleX, y = pad)
                .size(itemWidth, barHeight - pad * 2)
                .liquidGlass(
                    state,
                    cornerRadius = (barHeight - pad * 2) / 2,
                    refraction = 20.dp,
                    rimWidth = 26.dp,
                    blur = 0.dp,
                    tint = Color.White.copy(alpha = 0.18f),
                )
        )
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = pad)
        ) {
            tabs.forEachIndexed { index, tab ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(index) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                    Text(tab.label, color = Color.White, fontSize = 11.sp)
                }
            }
        }
    }
}