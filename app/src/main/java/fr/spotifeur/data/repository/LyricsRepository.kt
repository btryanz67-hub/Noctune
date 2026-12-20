package fr.spotifeur.data.repository

import android.content.Context
import fr.spotifeur.data.SpotifyFailure
import fr.spotifeur.data.SpotifyLyricsSource
import fr.spotifeur.data.model.Lyrics
import fr.spotifeur.data.model.Song
import fr.spotifeur.utils.LyricsUtils
import kotlinx.coroutines.Dispatchers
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

data class LyricsSearchResult(val record: LrcLibRecord, val lyrics: Lyrics, val rawLyrics: String)

/**
 * Spotify's own lyrics first when the track comes from Spotify, then LRCLIB.
 * LRCLIB only ever receives a title, an artist, an album and a duration.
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

    suspend fun store(songId: String, raw: String) = withContext(Dispatchers.IO) { cacheFile(songId).writeText(raw) }

    /** Persist the selected parsed result after parallel providers have been ranked. */
    suspend fun store(songId: String, lyrics: Lyrics) = store(songId, lyrics.toStoredText())
    suspend fun forget(songId: String) = withContext(Dispatchers.IO) { cacheFile(songId).delete(); Unit }
    suspend fun clear() = withContext(Dispatchers.IO) { directory.listFiles()?.forEach(File::delete); Unit }

    suspend fun fromSpotify(song: Song, source: SpotifyLyricsSource?): Lyrics? {
        if (song.isLocal || source == null) return null
        return try { source.fetch(song.id)?.also { store(song.id, it.toStoredText()) } } catch (_: SpotifyFailure) { null }
    }

    /**
     * Better Lyrics API exposes independent TTML and KuGou endpoints.
     * TTML is converted to enhanced LRC so the existing karaoke renderer can consume it.
     */
    suspend fun fromBetterLyrics(song: Song): Lyrics? = fetchBetterLyrics(song, "ttml")

    suspend fun fromKugou(song: Song): Lyrics? = fetchBetterLyrics(song, "kugou")

    /** QQ supplies word-timed QRC; convert its XML envelope into the app's word-synced model. */
    suspend fun fromQQ(song: Song): Lyrics? = fetchBetterLyrics(song, "qq")

    /** Unison is a community-curated source and can return TTML, LRC or plain text. */
    suspend fun fromUnison(song: Song): Lyrics? = runCatching {
        val url = "https://unison.betterlyrics.org/lyrics".toHttpUrl().newBuilder()
            .addQueryParameter("song", song.title)
            .addQueryParameter("artist", song.artist)
            .addQueryParameter("album", song.album)
            .addQueryParameter("duration", ((song.duration / 1000).coerceAtLeast(0)).toString())
            .build().toString()
        val data = JSONObject(get(url)).takeIf { it.optBoolean("success") }?.optJSONObject("data")
            ?: return@runCatching null
        val raw = data.optString("lyrics").takeIf(String::isNotBlank) ?: return@runCatching null
        val format = data.optString("format")
        val parsed = when (format) {
            "ttml" -> fr.spotifeur.utils.TtmlLyricsParser.parseToEnhancedLrc(raw)?.let(LyricsUtils::parseLyrics)
            "lrc" -> LyricsUtils.parseLyrics(raw)
            "plain" -> Lyrics(plain = raw.lines().filter(String::isNotBlank), areFromRemote = true)
            else -> null
        }?.takeIf(::hasContent) ?: return@runCatching null
        val submitter = data.optJSONObject("submitter")
        val videoId = data.optString("videoId").takeIf(String::isNotBlank)
        val keyId = submitter?.optString("keyId")?.takeIf(String::isNotBlank)
        parsed.copy(
            areFromRemote = true,
            sourceLabel = "Lyrics from Unison",
            sourceUrl = videoId?.let { "https://unison.betterlyrics.org/song/$it" },
            attributionName = submitter?.optString("displayName")?.takeIf(String::isNotBlank),
            attributionUrl = keyId?.let { "https://unison.betterlyrics.org/curator/$it" },
        )
    }.getOrNull()

    private suspend fun fetchBetterLyrics(song: Song, provider: String): Lyrics? = runCatching {
        val url = "https://api.betterlyrics.org/$provider/getLyrics".toHttpUrl().newBuilder()
            .addQueryParameter("song", song.title)
            .addQueryParameter("artist", song.artist)
            .addQueryParameter("album", song.album)
            .addQueryParameter("duration", ((song.duration / 1000).coerceAtLeast(0)).toString())
            .build().toString()
        val json = JSONObject(get(url))
        val raw = json.optString("lyrics").takeIf(String::isNotBlank)
            ?: json.optString("ttml").takeIf(String::isNotBlank)
            ?: return@runCatching null
        if (provider == "qq") return@runCatching parseQrc(raw)?.also { store(song.id, raw) }
        val lrc = if (provider == "ttml") fr.spotifeur.utils.TtmlLyricsParser.parseToEnhancedLrc(raw) else raw
        lrc?.let(LyricsUtils::parseLyrics)?.takeIf(::hasContent)?.also { store(song.id, lrc) }
    }.getOrNull()

    private fun parseQrc(xml: String): Lyrics? {
        val content = Regex("LyricContent=\"([\\s\\S]*?)\"").find(xml)?.groupValues?.get(1)
            ?: return null
        val qrc = content.replace("&quot;", "\"").replace("&amp;", "&")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&apos;", "'")
        val linePattern = Regex("\\[(\\d+),(\\d+)](.*)")
        val wordPattern = Regex("\\((\\d+),(\\d+)\\)([^()]*)")
        val lines = qrc.lineSequence().mapNotNull { line ->
            val match = linePattern.matchEntire(line.trim()) ?: return@mapNotNull null
            val start = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val body = match.groupValues[3]
            val words = wordPattern.findAll(body).mapNotNull { word ->
                val time = word.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                val text = word.groupValues[3]
                if (text.isBlank()) null else fr.spotifeur.data.model.SyncedWord(time, text)
            }.toList()
            val text = if (words.isNotEmpty()) words.joinToString("") { it.word } else body.trim()
            if (text.isBlank()) null else fr.spotifeur.data.model.SyncedLine(start, text, words.takeIf { it.isNotEmpty() })
        }.toList()
        return lines.takeIf { it.isNotEmpty() }?.let { Lyrics(synced = it, areFromRemote = true) }
    }

    /** The exact LRCLIB lookup first, then its text search, keeping results close in duration. */
    suspend fun fromLrcLib(song: Song): Lyrics? {
        val seconds = (song.duration / 1000).toInt()
        val exact = runCatching {
            get("https://lrclib.net/api/get".toHttpUrl().newBuilder()
                .addQueryParameter("track_name", song.title).addQueryParameter("artist_name", song.artist)
                .addQueryParameter("album_name", song.album).addQueryParameter("duration", seconds.toString()).build().toString())
        }.getOrNull()?.let { decodeRecord(JSONObject(it)) }
        val record = exact?.takeIf { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
            ?: search(song.title, song.artist).firstOrNull { kotlin.math.abs(it.record.duration - seconds) <= 5 }?.record
            ?: return null
        return (record.syncedLyrics?.takeIf(String::isNotBlank) ?: record.plainLyrics)?.let(LyricsUtils::parseLyrics)?.takeIf(::hasContent)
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
        client.newCall(Request.Builder().url(url).header("User-Agent", "Noctune/0.1 (https://github.com/btryanz67-hub/Noctune)").build()).execute().use { response ->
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
