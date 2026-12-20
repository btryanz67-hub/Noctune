package liquidglass

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Layar uji: latar warna bergerak + daftar lagu, dengan mini player dan tab bar kaca. */
@Composable
fun LiquidGlassDemo() {
    val backdrop = rememberBackdropState()
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = remember {
        listOf(
            GlassTab("Beranda", Icons.Rounded.Home),
            GlassTab("Cari", Icons.Rounded.Search),
            GlassTab("Favorit", Icons.Rounded.Favorite),
            GlassTab("Setelan", Icons.Rounded.Settings),
        )
    }

    Box(Modifier.fillMaxSize()) {
        // LATAR: harus terpisah dari elemen kaca.
        Box(
            Modifier
                .fillMaxSize()
                .backdropSource(backdrop)
                .background(Color(0xFF0B0F1A))
        ) {
            val transition = rememberInfiniteTransition(label = "blobs")
            val a by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    tween(9000, easing = LinearEasing),
                    RepeatMode.Reverse,
                ),
                label = "blobPhase",
            )
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(
                    Color(0xFFFF4D8D),
                    radius = size.minDimension * 0.35f,
                    center = Offset(size.width * (0.2f + 0.5f * a), size.height * 0.25f),
                )
                drawCircle(
                    Color(0xFF3DDCFF),
                    radius = size.minDimension * 0.40f,
                    center = Offset(size.width * (0.8f - 0.5f * a), size.height * 0.55f),
                )
                drawCircle(
                    Color(0xFF8A5CFF),
                    radius = size.minDimension * 0.30f,
                    center = Offset(size.width * 0.5f, size.height * (0.8f - 0.3f * a)),
                )
            }
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = 64.dp, bottom = 240.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(30) { i ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.hsv((i * 37f) % 360f, 0.6f, 0.9f))
                        )
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(
                                "Lagu contoh ${i + 1}",
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "Artis contoh",
                                color = Color.White.copy(alpha = 0.7f),
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
            }
        }

        // KACA: di atas latar, bukan anaknya.
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassSurface(
                state = backdrop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp),
                cornerRadius = 34.dp,
            ) {
                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFFF4D8D))
                    )
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(start = 12.dp)
                    ) {
                        Text("Sedang diputar", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Artis contoh",
                            color = Color.White.copy(alpha = 0.75f),
                            fontSize = 12.sp,
                        )
                    }
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = "Putar",
                        tint = Color.White,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            GlassTabBar(
                state = backdrop,
                tabs = tabs,
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
            )
        }
    }
}

/** Activity uji terpisah, supaya tidak mengubah layar utama Spotifeur. */
class GlassDemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { LiquidGlassDemo() }
    }
}