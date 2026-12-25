package fr.noctune.stats

import fr.spotifeur.data.DayStat
import fr.spotifeur.data.HistoryEntry
import fr.spotifeur.data.Music
import java.time.Instant
import java.time.ZoneId

/** A track, an artist or an album with what was listened to in a range: plays heard through and time in ms. */
class Ranked(
    val key: String,
    val name: String,
    val subtitle: String,
    val imageUrl: String?,
    val plays: Int,
    val ms: Long,
    /** The tracks behind this entry, most played first, so a tap can play them. */
    val tracks: List<Music>,
)

class Stats(
    val totalMs: Long,
    val totalPlays: Int,
    val activeDays: Int,
    val songs: List<Ranked>,
    val artists: List<Ranked>,
    val albums: List<Ranked>,
) {
    val isEmpty get() = songs.isEmpty()
}

class Streak(val current: Int, val longest: Int, val totalDays: Int, val playedToday: Boolean)

object StatsCalculator {
    /** Days before the per-day log existed have no time, so each recorded play counts once, as long as the track. */
    private const val FALLBACK_MS = 180_000L
    private const val MIN_LISTENED_MS = 30_000L

    fun epochDay(millis: Long, zone: ZoneId): Long = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()

    /**
     * Statistics for the days from [fromDay] (null: everything) to [toDay], both epoch days.
     * [daily] is the log of what was really listened to; [entries] are the plays, newest first, used for the track
     * details and for the days the log does not cover.
     */
    fun compute(
        entries: List<HistoryEntry>,
        daily: Map<Long, Map<String, DayStat>>,
        fromDay: Long?,
        toDay: Long,
        zone: ZoneId,
    ): Stats {
        val meta = HashMap<String, Music>()
        for (entry in entries) meta.putIfAbsent(entry.track.id, entry.track)
        val plays = HashMap<String, Int>()
        val time = HashMap<String, Long>()
        val days = HashSet<Long>()
        fun inRange(day: Long) = day <= toDay && (fromDay == null || day >= fromDay)

        for ((day, tracks) in daily) {
            if (!inRange(day)) continue
            for ((id, stat) in tracks) {
                if (meta[id] == null || (stat.plays == 0 && stat.ms < MIN_LISTENED_MS)) continue
                plays.merge(id, stat.plays, Int::plus)
                time.merge(id, stat.ms, Long::plus)
                days += day
            }
        }
        for (entry in entries) {
            val day = epochDay(entry.playedAt, zone)
            if (!inRange(day) || day in daily) continue
            val id = entry.track.id
            plays.merge(id, 1, Int::plus)
            time.merge(id, entry.track.durationMs.toLong().takeIf { it > 0 } ?: FALLBACK_MS, Long::plus)
            days += day
        }

        val tracks = plays.keys.union(time.keys).mapNotNull { id ->
            meta[id]?.let { Ranked(id, it.title, it.subtitle, it.imageUrl, plays[id] ?: 0, time[id] ?: 0L, listOf(it)) }
        }.sortedWith(rankOrder)

        fun group(keyOf: (Music) -> List<String>, subtitleOf: (Music) -> String): List<Ranked> {
            val buckets = LinkedHashMap<String, MutableList<Ranked>>()
            for (ranked in tracks) for (key in keyOf(ranked.tracks.first())) buckets.getOrPut(key) { mutableListOf() } += ranked
            return buckets.map { (key, items) ->
                val top = items.first()
                Ranked(key, key, subtitleOf(top.tracks.first()), top.imageUrl, items.sumOf { it.plays }, items.sumOf { it.ms }, items.map { it.tracks.first() })
            }.sortedWith(rankOrder)
        }

        return Stats(
            totalMs = time.values.sum(),
            totalPlays = plays.values.sum(),
            activeDays = days.size,
            songs = tracks,
            artists = group({ artistsOf(it.subtitle) }, { "" }),
            albums = group({ music -> listOf(music.album.trim()).filter { it.isNotEmpty() } }, { it.subtitle }),
        )
    }

    private val rankOrder = compareByDescending<Ranked> { it.plays }.thenByDescending { it.ms }

    /** "Katy Perry, Kanye West" is two artists. */
    fun artistsOf(subtitle: String): List<String> =
        subtitle.split(", ").map(String::trim).filter(String::isNotEmpty).distinct()

    /** The days with a listening, from the per-day log and from the recorded plays. */
    fun activeDays(entries: List<HistoryEntry>, daily: Map<Long, Map<String, DayStat>>, zone: ZoneId): Set<Long> {
        val days = HashSet<Long>()
        for ((day, tracks) in daily) if (tracks.values.any { it.plays > 0 || it.ms >= MIN_LISTENED_MS }) days += day
        for (entry in entries) days += epochDay(entry.playedAt, zone)
        return days
    }

    /** A streak is kept alive until the end of the next day: listening yesterday and not yet today still counts. */
    fun streak(days: Set<Long>, today: Long): Streak {
        val playedToday = today in days
        var current = 0
        var day = if (playedToday) today else today - 1
        while (day in days) { current++; day-- }
        var longest = 0
        var run = 0
        var previous = Long.MIN_VALUE
        for (d in days.sorted()) {
            run = if (d == previous + 1) run + 1 else 1
            if (run > longest) longest = run
            previous = d
        }
        return Streak(current, longest, days.size, playedToday)
    }

    /** The streak levels: the first day needed for each. */
    val LEVELS = listOf(1, 3, 7, 30, 100)
}
