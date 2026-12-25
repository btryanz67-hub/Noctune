package fr.noctune.stats

import fr.spotifeur.data.DayStat
import fr.spotifeur.data.HistoryEntry
import fr.spotifeur.data.Music
import fr.spotifeur.data.MusicKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class StatsCalculatorTest {
    private val zone = ZoneOffset.UTC
    private fun track(id: String, artist: String, album: String) =
        Music(id = id, title = id, subtitle = artist, kind = MusicKind.Track, album = album, durationMs = 200_000)
    private fun entry(track: Music, day: Long) = HistoryEntry(track, day * 86_400_000L + 1_000)

    @Test fun streakCountsConsecutiveDaysAndKeepsYesterdayAlive() {
        val days = setOf(10L, 11, 12, 20, 21)
        assertEquals(2, StatsCalculator.streak(days, 21).current)
        assertEquals(2, StatsCalculator.streak(days, 22).current)
        assertEquals(0, StatsCalculator.streak(days, 23).current)
        assertEquals(3, StatsCalculator.streak(days, 23).longest)
        assertEquals(5, StatsCalculator.streak(days, 23).totalDays)
    }

    @Test fun rangesUseTheDailyLogAndFallBackToPlays() {
        val a = track("a", "Maroon 5, Katy Perry", "Overexposed")
        val b = track("b", "Katy Perry", "Teenage Dream")
        val entries = listOf(entry(a, 100), entry(b, 100), entry(a, 90))
        val daily = mapOf(100L to mapOf("a" to DayStat(120_000, 2), "b" to DayStat(10_000, 0)))
        val stats = StatsCalculator.compute(entries, daily, fromDay = 95, toDay = 100, zone = zone)
        assertEquals(listOf("a"), stats.songs.map { it.key })          // b was barely listened to
        assertEquals(2, stats.totalPlays)
        assertEquals(listOf("Maroon 5", "Katy Perry").toSet(), stats.artists.map { it.name }.toSet())
        // Day 90 has no log: its play counts once.
        val all = StatsCalculator.compute(entries, daily, null, 100, zone)
        assertEquals(3, all.totalPlays)
        assertEquals(2, all.activeDays)
        assertTrue(all.albums.any { it.name == "Overexposed" && it.plays == 3 })
    }
}
