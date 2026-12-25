package fr.noctune.stats

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import fr.spotifeur.R
import fr.spotifeur.SpotifeurModel
import fr.spotifeur.data.DayStat
import fr.spotifeur.data.HistoryEntry
import fr.spotifeur.data.Music
import fr.spotifeur.data.MusicKind
import fr.spotifeur.presentation.navigation.openMusic
import androidx.compose.ui.unit.sp
import fr.spotifeur.data.model.toSong
import fr.spotifeur.presentation.components.SmartImage
import fr.spotifeur.presentation.navigation.Screen
import fr.spotifeur.ui.theme.GoogleSansRounded
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/** What the statistics are made from: every recorded play and the per-day log of what was really listened to. */
internal class StatsSource(
    val entries: List<HistoryEntry>,
    val daily: Map<Long, Map<String, DayStat>>,
    val totals: Map<String, Long>,
    val completed: Map<String, Int>,
)

internal suspend fun loadStatsSource(model: SpotifeurModel): StatsSource {
    val daily = withContext(Dispatchers.IO) { model.listeningTime.dailySnapshot() }
    val entries = runCatching { model.fullListeningHistory() }.getOrElse { model.listeningHistory.entries.value }
    return StatsSource(entries, daily, model.listeningTime.totals.value, model.listeningTime.completed.value)
}

/**
 * Opens the real album or artist page behind a ranked entry, found through its top track. When there is none (a
 * single, an upload, a local file) the tracks are played instead and a toast says so.
 */
internal fun openRanked(
    model: SpotifeurModel,
    navController: NavHostController,
    item: Ranked,
    kind: MusicKind,
    scope: kotlinx.coroutines.CoroutineScope,
) {
    val ui = model.ui
    scope.launch {
        val related = withContext(Dispatchers.IO) { runCatching { model.trackRelations(item.tracks.first()) }.getOrDefault(emptyList()) }
        val target = if (kind == MusicKind.Album) {
            related.firstOrNull { it.kind == MusicKind.Album }
        } else {
            val artists = related.filter { it.kind == MusicKind.Artist }
            artists.firstOrNull { it.title.equals(item.name, ignoreCase = true) } ?: artists.singleOrNull()
        }
        if (target != null) {
            navController.openMusic(ui, target)
        } else {
            val context = navController.context
            ui.sendToast(context.getString(if (kind == MusicKind.Album) R.string.album_not_found else R.string.artist_not_found))
            val songs = item.tracks.map { it.toSong() }
            songs.firstOrNull()?.let { ui.playSongs(songs, it, item.name) }
        }
    }
}

private enum class Range(val days: Long?, val label: Int) {
    WEEK(7, R.string.stats_range_week),
    MONTH(30, R.string.stats_range_month),
    QUARTER(90, R.string.stats_range_quarter),
    YEAR(365, R.string.stats_range_year),
    ALL(null, R.string.stats_range_all),
}

/** The statistics screen of the You tab: the streak, then what was listened to most in a range. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun StatsScreen(model: SpotifeurModel, navController: NavHostController) {
    var source by remember { mutableStateOf<StatsSource?>(null) }
    var range by rememberSaveable { mutableStateOf(Range.WEEK) }
    LaunchedEffect(Unit) { source = loadStatsSource(model) }
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone).toEpochDay() }
    val ui = model.ui
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val title = stringResource(R.string.stats_title)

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
        val streak = remember(loaded) { StatsCalculator.streak(StatsCalculator.activeDays(loaded.entries, loaded.daily, zone, loaded.totals, loaded.completed), today) }
        val stats = remember(loaded, range) {
            StatsCalculator.compute(loaded.entries, loaded.daily, range.days?.let { today - it + 1 }, today, zone, loaded.totals, loaded.completed)
        }
        val week = remember(loaded) { StatsCalculator.compute(loaded.entries, loaded.daily, today - 6, today, zone, loaded.totals, loaded.completed) }
        val month = remember(loaded) { StatsCalculator.compute(loaded.entries, loaded.daily, today - 29, today, zone, loaded.totals, loaded.completed) }
        fun playAll(tracks: List<Music>, name: String) {
            val songs = tracks.map { it.toSong() }
            songs.firstOrNull()?.let { ui.playSongs(songs, it, name) }
        }

        LazyColumn(
            Modifier.fillMaxSize().padding(inner),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 130.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item(key = "recap") { RecapCard(LocalDate.ofEpochDay(today).year) { navController.navigate(Screen.Recap.route) } }
            item(key = "streak") { StreakCard(streak) }
            item(key = "ranges") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Range.entries.forEach { entry ->
                        FilterChip(selected = range == entry, onClick = { range = entry }, label = { Text(stringResource(entry.label)) })
                    }
                }
            }
            item(key = "summary") {
                Text(
                    stringResource(R.string.stats_summary, stats.totalPlays, formatListened(stats.totalMs), stats.activeDays),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (stats.isEmpty && week.isEmpty && month.isEmpty) {
                item(key = "empty") {
                    Text(stringResource(R.string.stats_empty), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (!week.isEmpty || !month.isEmpty) item(key = "playlists") {
                Section(title = stringResource(R.string.stats_playlists)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = 4.dp)) {
                        val cards = listOf(R.string.stats_top_week to week, R.string.stats_top_month to month).filter { !it.second.isEmpty }
                        items(cards) { (label, data) ->
                            val name = stringResource(label)
                            StatCard(
                                image = data.songs.first().imageUrl, caption = "", title = name,
                                subtitle = pluralStringResource(R.plurals.stats_songs_count, minOf(data.songs.size, 50), minOf(data.songs.size, 50)),
                                round = false,
                            ) { playAll(data.songs.take(50).map { it.tracks.first() }, name) }
                        }
                    }
                }
            }
            if (!stats.isEmpty) {
                item(key = "songs") {
                    Section(
                        title = pluralStringResource(R.plurals.stats_songs_header, stats.songs.size, stats.songs.size),
                        action = stringResource(R.string.stats_play_all),
                        onAction = { playAll(stats.songs.take(50).map { it.tracks.first() }, title) },
                    ) {
                        RankedRow(stats.songs.take(20), round = false) { playAll(it.tracks, it.name) }
                    }
                }
                item(key = "artists") {
                    Section(title = pluralStringResource(R.plurals.stats_artists_header, stats.artists.size, stats.artists.size)) {
                        RankedRow(stats.artists.take(20), round = true) { openRanked(model, navController, it, MusicKind.Artist, scope) }
                    }
                }
                if (stats.albums.isNotEmpty()) item(key = "albums") {
                    Section(title = pluralStringResource(R.plurals.stats_albums_header, stats.albums.size, stats.albums.size)) {
                        RankedRow(stats.albums.take(20), round = false) { openRanked(model, navController, it, MusicKind.Album, scope) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun BackButton(onClick: () -> Unit) {
    FilledTonalIconButton(
        modifier = Modifier.padding(start = 10.dp),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        onClick = onClick,
    ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back)) }
}

@Composable
private fun RecapCard(year: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.AutoMirrored.Rounded.TrendingUp, null, Modifier.size(28.dp))
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.recap_title, year), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.recap_subtitle), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null)
    }
}

@Composable
private fun StreakCard(streak: Streak) {
    val context = LocalContext.current
    val levelNames = listOf(
        R.string.stats_level_none, R.string.stats_level_spark, R.string.stats_level_flame,
        R.string.stats_level_blaze, R.string.stats_level_inferno, R.string.stats_level_supernova,
    )
    val levels = StatsCalculator.LEVELS
    val reached = levels.count { streak.current >= it }          // 0 = no streak
    val next = levels.getOrNull(reached)
    val previous = if (reached == 0) 0 else levels[reached - 1]
    val flame = if (streak.current > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    val shareText = stringResource(R.string.stats_share_text, streak.current)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.LocalFireDepartment, null, Modifier.size(88.dp), tint = flame)
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(levelNames[reached]), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(streak.current.toString(), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.stats_streak_days), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            if (streak.current > 0) IconButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText)
                context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Icon(Icons.Rounded.Share, stringResource(R.string.stats_share)) }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(if (streak.current == 0) R.string.stats_streak_start else if (!streak.playedToday) R.string.stats_streak_keep else R.string.stats_streak_ok),
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (next != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.stats_streak_to_next, stringResource(levelNames[reached + 1]), next - streak.current),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { ((streak.current - previous).toFloat() / (next - previous)).coerceIn(0.03f, 1f) },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            StreakFigure(streak.longest.toString(), stringResource(R.string.stats_longest))
            StreakFigure(streak.totalDays.toString(), stringResource(R.string.stats_total_days))
        }
    }
}

@Composable
private fun StreakFigure(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Section(title: String, action: String? = null, onAction: () -> Unit = {}, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (action != null) TextButton(onClick = onAction) { Text(action) }
        }
        content()
    }
}

@Composable
private fun RankedRow(items: List<Ranked>, round: Boolean, onClick: (Ranked) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = 4.dp)) {
        items(items.size, key = { items[it].key }) { index ->
            val item = items[index]
            StatCard(
                image = item.imageUrl, caption = "${index + 1}. ", title = item.name,
                subtitle = stringResource(R.string.stats_item_info, item.plays, formatListened(item.ms)), round = round,
            ) { onClick(item) }
        }
    }
}

@Composable
private fun StatCard(image: String?, caption: String, title: String, subtitle: String, round: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(132.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SmartImage(
            model = image, contentDescription = title, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            shape = if (round) RoundedCornerShape(66.dp) else RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceContainerHighest, if (round) CircleShape else RoundedCornerShape(16.dp)),
        )
        Text(caption + title, style = MaterialTheme.typography.titleSmall, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "48 min", or "3 h 05 min" from an hour on. */
@Composable
internal fun formatListened(ms: Long): String {
    val minutes = ms / 60_000
    if (ms < 60_000) return stringResource(R.string.history_stat_under_minute)
    return if (minutes < 60) stringResource(R.string.history_stat_minutes, minutes.toInt())
    else stringResource(R.string.history_stat_hours, (minutes / 60).toInt(), (minutes % 60).toInt())
}
