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
    private const val MIN_LISTENED_MS = 30_000L

    fun epochDay(millis: Long, zone: ZoneId): Long = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()

    /** What was really listened to on a day before the per-day log existed, shared out between that day's plays. */
    private class Legacy(val day: Long, val id: String, val ms: Long, val plays: Int)

    /**
     * Before the per-day log, only the total time and plays per track were kept. That total, minus what the log
     * already holds, belongs to the days of the recorded plays the log does not cover; a track that was only
     * tapped (nothing listened) has none, so it adds nothing.
     */
    private fun legacy(
        entries: List<HistoryEntry>,
        daily: Map<Long, Map<String, DayStat>>,
        totals: Map<String, Long>,
        completed: Map<String, Int>,
        zone: ZoneId,
    ): List<Legacy> {
        val loggedMs = HashMap<String, Long>()
        val loggedPlays = HashMap<String, Int>()
        for (tracks in daily.values) for ((id, stat) in tracks) {
            loggedMs.merge(id, stat.ms, Long::plus)
            loggedPlays.merge(id, stat.plays, Int::plus)
        }
        val result = ArrayList<Legacy>()
        val byTrack = entries.filter { epochDay(it.playedAt, zone) !in daily }.groupBy { it.track.id }
        for ((id, list) in byTrack) {
            val ms = ((totals[id] ?: 0L) - (loggedMs[id] ?: 0L)).coerceAtLeast(0)
            val plays = ((completed[id] ?: 0) - (loggedPlays[id] ?: 0)).coerceAtLeast(0)
            if (ms < MIN_LISTENED_MS && plays == 0) continue
            list.forEachIndexed { i, entry ->
                val n = list.size
                result += Legacy(
                    epochDay(entry.playedAt, zone), id,
                    ms / n + if (i == 0) ms % n else 0,
                    plays / n + if (i == 0) plays % n else 0,
                )
            }
        }
        return result
    }

    /**
     * Statistics for the days from [fromDay] (null: everything) to [toDay], both epoch days.
     * [daily] is the log of what was really listened to; [entries] are the plays, newest first, used for the track
     * details and for the days the log does not cover (see [legacy]).
     */
    fun compute(
        entries: List<HistoryEntry>,
        daily: Map<Long, Map<String, DayStat>>,
        fromDay: Long?,
        toDay: Long,
        zone: ZoneId,
        totals: Map<String, Long> = emptyMap(),
        completed: Map<String, Int> = emptyMap(),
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
        for (share in legacy(entries, daily, totals, completed, zone)) {
            if (!inRange(share.day) || meta[share.id] == null) continue
            plays.merge(share.id, share.plays, Int::plus)
            time.merge(share.id, share.ms, Long::plus)
            days += share.day
        }

        val tracks = plays.keys.union(time.keys).mapNotNull { id ->
            val music = meta[id] ?: return@mapNotNull null
            val heard = plays[id] ?: 0
            val ms = time[id] ?: 0L
            if (heard == 0 && ms < MIN_LISTENED_MS) return@mapNotNull null   // only tapped
            Ranked(id, music.title, music.subtitle, music.imageUrl, heard.coerceAtLeast(1), ms, listOf(music))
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
            totalMs = tracks.sumOf { it.ms },
            totalPlays = tracks.sumOf { it.plays },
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

    /** The days with a real listening: from the per-day log and from the days before it (see [legacy]). */
    fun activeDays(
        entries: List<HistoryEntry>,
        daily: Map<Long, Map<String, DayStat>>,
        zone: ZoneId,
        totals: Map<String, Long> = emptyMap(),
        completed: Map<String, Int> = emptyMap(),
    ): Set<Long> {
        val days = HashSet<Long>()
        for ((day, tracks) in daily) if (tracks.values.any { it.plays > 0 || it.ms >= MIN_LISTENED_MS }) days += day
        for (share in legacy(entries, daily, totals, completed, zone)) days += share.day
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
