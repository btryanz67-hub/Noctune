package fr.noctune.design

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.spotifeur.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Moods offered as chips on the home screen; [query] is searched on YouTube Music when one is chosen. */
enum class NoctuneMood(val labelRes: Int, val query: String) {
    ENERGY(R.string.mood_energy, "energetic songs"),
    CHILL(R.string.mood_chill, "chill songs"),
    FOCUS(R.string.mood_focus, "focus music"),
    SAD(R.string.mood_sad, "sad songs"),
    WORKOUT(R.string.mood_workout, "workout music"),
}

/** Greeting that follows the time of day, in the same four slots as the web prototype. */
@Composable
fun NoctuneGreeting(modifier: Modifier = Modifier) {
    val hour = remember { LocalDateTime.now().hour }
    val text = stringResource(
        when (hour) {
            in 5..10 -> R.string.home_greeting_morning
            in 11..14 -> R.string.home_greeting_midday
            in 15..17 -> R.string.home_greeting_afternoon
            else -> R.string.home_greeting_night
        }
    )
    Text(
        text = text,
        modifier = modifier.padding(horizontal = 20.dp),
        style = MaterialTheme.typography.headlineLarge,
        fontWeight = FontWeight.ExtraBold,
    )
}

/** Genres of the Indonesian songs shelf. [query] is the YouTube Music search (the charts for [POPULAR]). */
enum class IndonesiaGenre(val labelRes: Int, val query: String) {
    POPULAR(R.string.genre_popular, "lagu indonesia populer terbaru"),
    POP(R.string.genre_pop, "lagu pop indonesia terbaik"),
    INDIE(R.string.genre_indie, "lagu indie indonesia"),
    ROCK(R.string.genre_rock, "lagu rock indonesia"),
    HIPHOP(R.string.genre_hiphop, "hip hop rap indonesia"),
    RNB(R.string.genre_rnb, "r&b indonesia"),
    DANGDUT(R.string.genre_dangdut, "lagu dangdut populer"),
    JAZZ(R.string.genre_jazz, "jazz indonesia"),
    RELIGIOUS(R.string.genre_religious, "lagu religi islami populer"),
}

/** Worldwide genres of the Home genre shelf. [query] is the YouTube Music search (the worldwide charts for [TOP]). */
enum class WorldGenre(val labelRes: Int, val query: String) {
    TOP(R.string.genre_popular, "top hits this week"),
    POP(R.string.genre_pop, "pop hits"),
    ROCK(R.string.genre_rock, "rock hits"),
    HIPHOP(R.string.genre_hiphop, "hip hop rap hits"),
    RNB(R.string.genre_rnb, "r&b soul hits"),
    ELECTRONIC(R.string.genre_electronic, "electronic dance edm hits"),
    KPOP(R.string.genre_kpop, "k-pop hits"),
    JPOP(R.string.genre_jpop, "j-pop anime songs"),
    LATIN(R.string.genre_latin, "latin reggaeton hits"),
    COUNTRY(R.string.genre_country, "country hits"),
    METAL(R.string.genre_metal, "metal songs"),
    LOFI(R.string.genre_lofi, "lofi chill beats"),
    CLASSICAL(R.string.genre_classical, "classical music"),
    REGGAE(R.string.genre_reggae, "reggae songs"),
}

/** A row of genre pills: the chosen one is filled, tapping another switches the list below it. */
@Composable
fun NoctuneGenreChips(genres: List<GenreSpec>, selectedKey: String, onPick: (GenreSpec) -> Unit, modifier: Modifier = Modifier) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(genres, key = { it.key }) { genre ->
            val chosen = genre.key == selectedKey
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable { onPick(genre) }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(genre.labelRes),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (chosen) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** A row of mood pills. */
@Composable
fun NoctuneMoodChips(onPick: (NoctuneMood) -> Unit, modifier: Modifier = Modifier) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(NoctuneMood.entries, key = { it.name }) { mood ->
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable { onPick(mood) }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(mood.labelRes),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/** Days with at least one play, newest streak first. */
data class NoctuneStreak(val days: Int, val last7: List<Boolean>)

/**
 * Counts consecutive days with a play. A streak that ended yesterday still counts, because
 * today is not over yet. [last7] is oldest first, today last.
 */
fun noctuneStreak(playedAt: List<Long>, zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): NoctuneStreak {
    val played = playedAt.mapTo(HashSet()) { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
    var cursor = if (today in played) today else today.minusDays(1)
    var count = 0
    while (cursor in played) {
        count++
        cursor = cursor.minusDays(1)
    }
    return NoctuneStreak(count, (6 downTo 0).map { today.minusDays(it.toLong()) in played })
}

/** Glass card with the listening streak. */
@Composable
fun NoctuneStreakCard(streak: NoctuneStreak, modifier: Modifier = Modifier) {
    NoctuneGlassSurface(modifier = modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🔥", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (streak.days > 0) pluralStringResource(R.plurals.home_streak_days, streak.days, streak.days)
                    else stringResource(R.string.home_streak_start),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                )
                if (streak.days > 0) Text(
                    stringResource(R.string.home_streak_keep),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                streak.last7.forEach { on ->
                    Box(
                        Modifier
                            .width(8.dp)
                            .height(26.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                if (on) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
                            )
                    )
                }
            }
        }
    }
}
