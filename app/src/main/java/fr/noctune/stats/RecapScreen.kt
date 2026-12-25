package fr.noctune.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import fr.spotifeur.R
import fr.spotifeur.SpotifeurModel
import fr.spotifeur.data.model.toSong
import fr.spotifeur.presentation.components.SmartImage
import fr.spotifeur.ui.theme.GoogleSansRounded
import java.time.LocalDate
import java.time.ZoneId

/** The year so far in one page: time listened, plays, days, then the top songs, artists and album. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RecapScreen(model: SpotifeurModel, navController: NavHostController) {
    var source by remember { mutableStateOf<StatsSource?>(null) }
    LaunchedEffect(Unit) { source = loadStatsSource(model) }
    val zone = remember { ZoneId.systemDefault() }
    val todayDate = remember { LocalDate.now(zone) }
    val year = todayDate.year
    val ui = model.ui
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val title = stringResource(R.string.recap_title, year)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, fontFamily = GoogleSansRounded, modifier = Modifier.padding(start = 8.dp)) },
                navigationIcon = { BackButton { navController.popBackStack() } },
            )
        },
    ) { inner ->
        val loaded = source
        if (loaded == null) {
            Box(Modifier.fillMaxSize().padding(inner), contentAlignment = Alignment.Center) { ContainedLoadingIndicator() }
            return@Scaffold
        }
        val stats = remember(loaded) {
            StatsCalculator.compute(loaded.entries, loaded.daily, LocalDate.of(year, 1, 1).toEpochDay(), todayDate.toEpochDay(), zone, loaded.totals, loaded.completed)
        }
        val streak = remember(loaded) { StatsCalculator.streak(StatsCalculator.activeDays(loaded.entries, loaded.daily, zone, loaded.totals, loaded.completed), todayDate.toEpochDay()) }
        if (stats.isEmpty) {
            Box(Modifier.fillMaxSize().padding(inner).padding(32.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.recap_empty), style = MaterialTheme.typography.bodyLarge)
            }
            return@Scaffold
        }
        fun play(item: Ranked) {
            val songs = item.tracks.map { it.toSong() }
            songs.firstOrNull()?.let { ui.playSongs(songs, it, item.name) }
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(inner),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 130.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "hero") {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(24.dp),
                ) {
                    Text(stringResource(R.string.recap_listened), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(formatListened(stats.totalMs), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Spacer(Modifier.size(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                        Figure(stats.totalPlays.toString(), stringResource(R.string.recap_plays))
                        Figure(stats.activeDays.toString(), stringResource(R.string.recap_days))
                        Figure(streak.longest.toString(), stringResource(R.string.stats_longest))
                    }
                }
            }
            item(key = "songs_title") { Heading(stringResource(R.string.recap_top_songs)) }
            items(stats.songs.take(5).size, key = { "song:${stats.songs[it].key}" }) { index ->
                RecapRow(index + 1, stats.songs[index], round = false) { play(stats.songs[index]) }
            }
            item(key = "artists_title") { Heading(stringResource(R.string.recap_top_artists)) }
            items(stats.artists.take(5).size, key = { "artist:${stats.artists[it].key}" }) { index ->
                RecapRow(index + 1, stats.artists[index], round = true) { openRanked(model, navController, stats.artists[index], fr.spotifeur.data.MusicKind.Artist, scope) }
            }
            stats.albums.firstOrNull()?.let { album ->
                item(key = "album_title") { Heading(stringResource(R.string.recap_top_album)) }
                item(key = "album") { RecapRow(1, album, round = false) { openRanked(model, navController, album, fr.spotifeur.data.MusicKind.Album, scope) } }
            }
        }
    }
}

@Composable
private fun Figure(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
}

@Composable
private fun RecapRow(rank: Int, item: Ranked, round: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$rank", Modifier.width(32.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        SmartImage(
            model = item.imageUrl, contentDescription = item.name, contentScale = ContentScale.Crop,
            shape = if (round) CircleShape else RoundedCornerShape(12.dp),
            modifier = Modifier.size(56.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, if (round) CircleShape else RoundedCornerShape(12.dp)),
        )
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.stats_item_info, item.plays, formatListened(item.ms)),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
