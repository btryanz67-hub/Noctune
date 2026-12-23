package fr.spotifeur.data.repository

import android.content.Context
import fr.spotifeur.data.SpotifyFailure
import fr.spotifeur.data.SpotifyLyricsSource
import fr.spotifeur.data.model.Lyrics
import fr.spotifeur.data.model.Song
import fr.spotifeur.utils.LyricsUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** A candidate from LRCLIB, in the shape the lyrics picker displays. */
data class LrcLibRecord(
    val id: Int,
    val name: String,
    val artistName: String,
    val albumName: String,
    val duration: Double,
    val plainLyrics: String?,
    val syncedLyrics: String?,
)

/** What a provider returned: [raw] is stored as is, [lyrics] is its parsed form. */
data class ProviderLyrics(val provider: LyricsProvider, val raw: String, val lyrics: Lyrics)

/** The best answer of all providers and the quality each one had (see [quality]). */
data class AutoLyrics(val best: ProviderLyrics?, val qualities: Map<LyricsProvider, Int>)

/** Where saved lyrics came from: a provider key (or "spotify"), and whether the user picked it. */
data class LyricsSourceInfo(val key: String, val manual: Boolean)

/** 3 word by word, 2 line by line, 1 plain text, 0 none. */
fun Lyrics.quality(): Int = when {
    synced?.any { !it.words.isNullOrEmpty() } == true -> 3
    !synced.isNullOrEmpty() -> 2
    !plain.isNullOrEmpty() -> 1
    else -> 0
}

data class LyricsSearchResult(val record: LrcLibRecord, val lyrics: Lyrics, val rawLyrics: String)

/**
 * Spotify's own lyrics first when the track comes from Spotify, then the online providers (see [LyricsProvider]).
 * They only ever receive a title, an artist, an album and a duration (SimpMusic: the YouTube Music video id).
 */
class LyricsRepository(context: Context) {
    private val directory = File(context.applicationContext.filesDir, "lyrics").apply { mkdirs() }
    private val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            if (!fr.spotifeur.data.NetworkMonitor.online.value) throw java.io.IOException("No connection")
            chain.proceed(chain.request())
        }.build()

    private fun cacheFile(songId: String): File {
        val name = MessageDigest.getInstance("SHA-256").digest(songId.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(directory, "$name.lrc")
    }

    suspend fun cached(songId: String): Lyrics? = withContext(Dispatchers.IO) {
        cacheFile(songId).takeIf(File::exists)?.readText()?.let(LyricsUtils::parseLyrics)?.takeIf(::hasContent)
    }

    private fun sourceFile(songId: String) = File(cacheFile(songId).path.removeSuffix(".lrc") + ".src")

    /** Keeps [raw] for the song. [source] is the provider it came from, [manual] is true when the user picked it. */
    suspend fun store(songId: String, raw: String, source: String? = null, manual: Boolean = false) = withContext(Dispatchers.IO) {
        cacheFile(songId).writeText(raw)
        if (source != null) sourceFile(songId).writeText(source + "\n" + if (manual) "manual" else "auto") else sourceFile(songId).delete()
        Unit
    }
    suspend fun forget(songId: String) = withContext(Dispatchers.IO) { cacheFile(songId).delete(); sourceFile(songId).delete(); Unit }
    suspend fun clear() = withContext(Dispatchers.IO) { directory.listFiles()?.forEach(File::delete); Unit }

    /** Where the saved lyrics of the song came from, when known. */
    suspend fun source(songId: String): LyricsSourceInfo? = withContext(Dispatchers.IO) {
        val lines = sourceFile(songId).takeIf(File::exists)?.readLines() ?: return@withContext null
        lines.firstOrNull()?.takeIf(String::isNotBlank)?.let { LyricsSourceInfo(it, lines.getOrNull(1) == "manual") }
    }

    suspend fun fromSpotify(song: Song, source: SpotifyLyricsSource?): Lyrics? {
        if (song.isLocal || source == null) return null
        return try { source.fetch(song.id)?.also { store(song.id, it.toStoredText(), LyricsProvider.SPOTIFY_KEY, false) } } catch (_: SpotifyFailure) { null }
    }

    /** The exact LRCLIB lookup first, then its text search, keeping results close in duration. */
    suspend fun fromLrcLib(song: Song): Lyrics? = lrcLibRaw(song)?.let(LyricsUtils::parseLyrics)?.takeIf(::hasContent)

    private suspend fun lrcLibRaw(song: Song): String? {
        val seconds = (song.duration / 1000).toInt()
        val exact = runCatching {
            get("https://lrclib.net/api/get".toHttpUrl().newBuilder()
                .addQueryParameter("track_name", song.title).addQueryParameter("artist_name", song.artist)
                .addQueryParameter("album_name", song.album).addQueryParameter("duration", seconds.toString()).build().toString())
        }.getOrNull()?.let { decodeRecord(JSONObject(it)) }
        val record = exact?.takeIf { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
            ?: search(song.title, song.artist).firstOrNull { kotlin.math.abs(it.record.duration - seconds) <= 5 }?.record
            ?: return null
        return record.syncedLyrics?.takeIf(String::isNotBlank) ?: record.plainLyrics
    }

    private val providers by lazy { LyricsProviders(client.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()) }

    /** The lyrics of one provider for the song, or null when it has none (or cannot be reached). */
    suspend fun fromProvider(provider: LyricsProvider, song: Song): ProviderLyrics? {
        val raw = try {
            if (provider == LyricsProvider.LRCLIB) lrcLibRaw(song) else providers.fetch(provider, song)
        } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
        val lyrics = raw?.let(LyricsUtils::parseLyrics)?.takeIf(::hasContent) ?: return null
        return ProviderLyrics(provider, raw, lyrics)
    }

    /**
     * Asks every provider at once and keeps the best answer: word by word first, then line by line, then
     * plain text, the provider order breaking ties. Also reports what each provider had.
     */
    suspend fun auto(song: Song, stopAtWordByWord: Boolean = true): AutoLyrics = coroutineScope {
        // Every provider runs at once. With [stopAtWordByWord] the first word-by-word answer ends the wait and the
        // providers still running are cancelled: nothing beats it, so there is no reason to keep the song waiting.
        val results = kotlinx.coroutines.channels.Channel<Pair<LyricsProvider, ProviderLyrics?>>(LyricsProvider.entries.size)
        val jobs = LyricsProvider.entries.map { provider -> launch { results.send(provider to fromProvider(provider, song)) } }
        val answers = mutableListOf<Pair<LyricsProvider, ProviderLyrics?>>()
        while (answers.size < jobs.size) {
            val answer = results.receive()
            answers += answer
            if (stopAtWordByWord && answer.second?.lyrics?.quality() == 3) { jobs.forEach { it.cancel() }; break }
        }
        val best = answers.mapNotNull { it.second }.maxWithOrNull(compareBy<ProviderLyrics> { it.lyrics.quality() * 10 - it.provider.ordinal })
        AutoLyrics(best, answers.associate { (provider, found) -> provider to (found?.lyrics?.quality() ?: 0) })
    }

    suspend fun search(title: String, artist: String?): List<LyricsSearchResult> {
        val builder = "https://lrclib.net/api/search".toHttpUrl().newBuilder().addQueryParameter("track_name", title)
        if (!artist.isNullOrBlank()) builder.addQueryParameter("artist_name", artist)
        val body = try { get(builder.build().toString()) } catch (_: IOException) { return emptyList() }
        val array = JSONArray(body)
        return (0 until array.length()).mapNotNull { index ->
            val record = decodeRecord(array.getJSONObject(index))
            val raw = record.syncedLyrics?.takeIf(String::isNotBlank) ?: record.plainLyrics?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            LyricsSearchResult(record, LyricsUtils.parseLyrics(raw), raw)
        }
    }

    private suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).header("User-Agent", "Spotifeur").build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            response.body?.string() ?: throw IOException("empty")
        }
    }

    private fun decodeRecord(json: JSONObject) = LrcLibRecord(
        id = json.optInt("id"), name = json.optString("trackName", json.optString("name")),
        artistName = json.optString("artistName"), albumName = json.optString("albumName"),
        duration = json.optDouble("duration", 0.0),
        plainLyrics = json.optString("plainLyrics").takeUnless { it.isBlank() || it == "null" },
        syncedLyrics = json.optString("syncedLyrics").takeUnless { it.isBlank() || it == "null" },
    )

    private fun hasContent(lyrics: Lyrics) = !lyrics.synced.isNullOrEmpty() || !lyrics.plain.isNullOrEmpty()
}

private fun Lyrics.toStoredText(): String = synced?.joinToString("\n") { line ->
    val minutes = line.time / 60_000
    val seconds = line.time / 1000 % 60
    val hundredths = line.time % 1000 / 10
    String.format(java.util.Locale.ROOT, "[%02d:%02d.%02d]%s", minutes, seconds, hundredths, line.line)
} ?: plain.orEmpty().joinToString("\n")
