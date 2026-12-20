package fr.spotifeur.data.repository

import android.util.Base64
import fr.spotifeur.data.model.Song
import fr.spotifeur.data.youtube.YTM_TRACK_PREFIX
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** The online lyrics providers, in the order they win ties. */
enum class LyricsProvider(val key: String, val label: String) {
    LYRICSPLUS("lyricsplus", "LyricsPlus"),
    BETTERLYRICS("betterlyrics", "BetterLyrics"),
    LRCLIB("lrclib", "LrcLib"),
    SIMPMUSIC("simpmusic", "SimpMusic"),
    KUGOU("kugou", "KuGou");

    companion object {
        /** Source key of the lyrics Spotify itself serves. */
        const val SPOTIFY_KEY = "spotify"
        fun fromKey(key: String?): LyricsProvider? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Fetches lyrics from the providers other than LRCLIB (which has its own code in [LyricsRepository]).
 * Each fetch returns text that `LyricsUtils.parseLyrics` reads: LRC, enhanced (word by word) LRC or TTML.
 */
internal class LyricsProviders(private val client: OkHttpClient) {
    suspend fun fetch(provider: LyricsProvider, song: Song): String? = withContext(Dispatchers.IO) {
        when (provider) {
            LyricsProvider.LYRICSPLUS -> lyricsPlus(song)
            LyricsProvider.BETTERLYRICS -> betterLyrics(song)
            LyricsProvider.SIMPMUSIC -> simpMusic(song)
            LyricsProvider.KUGOU -> kugou(song)
            LyricsProvider.LRCLIB -> null
        }
    }

    private fun http(url: String): String? = try {
        client.newCall(Request.Builder().url(url).header("User-Agent", "Noctune").build()).execute().use { response ->
            if (response.isSuccessful) response.body?.string() else null
        }
    } catch (_: java.io.IOException) { null }

    private fun seconds(song: Song) = (song.duration / 1000).toInt()

    // LyricsPlus: JSON, times in milliseconds, optional syllables per line. Mirrors are tried in turn.
    private fun lyricsPlus(song: Song): String? {
        for (host in LYRICSPLUS_HOSTS) {
            val url = "https://$host/v2/lyrics/get".toHttpUrl().newBuilder()
                .addQueryParameter("title", song.title).addQueryParameter("artist", song.artist)
                .addQueryParameter("album", song.album).addQueryParameter("duration", seconds(song).toString())
                .addQueryParameter("source", "apple,lyricsplus,musixmatch,spotify,musixmatch-word").build().toString()
            val body = http(url) ?: continue
            val lines = runCatching { JSONObject(body).optJSONArray("lyrics") }.getOrNull() ?: continue
            val text = StringBuilder()
            for (index in 0 until lines.length()) {
                val line = lines.optJSONObject(index) ?: continue
                val start = line.optLong("time", -1)
                val plain = line.optString("text").trim()
                if (start < 0 || plain.isEmpty()) continue
                val syllables = line.optJSONArray("syllabus")
                text.append('[').append(stamp(start)).append(']')
                if (syllables != null && syllables.length() > 0) {
                    for (i in 0 until syllables.length()) {
                        val syllable = syllables.optJSONObject(i) ?: continue
                        val part = syllable.optString("text")
                        if (part.isEmpty()) continue
                        text.append('<').append(stamp(syllable.optLong("time", start))).append('>').append(part)
                    }
                } else text.append(plain)
                text.append('\n')
            }
            if (text.isNotBlank()) return text.toString()
        }
        return null
    }

    // BetterLyrics: a TTML document, bare or in a "ttml" field.
    private fun betterLyrics(song: Song): String? {
        val url = "https://lyrics-api.boidu.dev/getLyrics".toHttpUrl().newBuilder()
            .addQueryParameter("s", song.title).addQueryParameter("a", song.artist)
            .addQueryParameter("al", song.album).addQueryParameter("d", seconds(song).toString()).build().toString()
        val body = http(url)?.trim() ?: return null
        if (body.startsWith("<")) return body
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        return json.optString("ttml").takeIf { it.isNotBlank() && it != "null" }
            ?: json.optJSONObject("data")?.optString("ttml")?.takeIf { it.isNotBlank() && it != "null" }
    }

    // SimpMusic: a community database keyed by YouTube Music video id; searched by text for other tracks.
    private fun simpMusic(song: Song): String? {
        val videoId = song.id.takeIf { it.startsWith(YTM_TRACK_PREFIX) }?.removePrefix(YTM_TRACK_PREFIX)
        val body = if (videoId != null) http("https://api-lyrics.simpmusic.org/v1/" + java.net.URLEncoder.encode(videoId, "UTF-8"))
        else http("https://api-lyrics.simpmusic.org/v1/search".toHttpUrl().newBuilder().addQueryParameter("q", song.title + " " + song.artist).build().toString())
        val root = body?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val data = root.opt("data")
        val entries = when (data) {
            is JSONArray -> (0 until data.length()).mapNotNull(data::optJSONObject)
            is JSONObject -> listOf(data)
            else -> emptyList()
        }
        val target = seconds(song)
        return entries
            .filter { videoId != null || kotlin.math.abs(it.optInt("durationSeconds", target) - target) <= 5 }
            .mapNotNull { entry ->
                val synced = entry.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                val plain = (entry.optString("plainLyric").ifBlank { entry.optString("plainLyrics") }).takeIf { it.isNotBlank() && it != "null" }
                (synced ?: plain)?.let { text -> text to (if (synced != null) 1 else 0) }
            }
            .maxByOrNull { it.second }?.first
    }

    // KuGou: search a lyric candidate by "artist - title" and duration, then download it (base64 LRC).
    private fun kugou(song: Song): String? {
        val search = http("https://lyrics.kugou.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("ver", "1").addQueryParameter("man", "yes").addQueryParameter("client", "pc")
            .addQueryParameter("keyword", song.artist + " - " + song.title)
            .addQueryParameter("duration", song.duration.toString()).addQueryParameter("hash", "").build().toString()) ?: return null
        val candidates = runCatching { JSONObject(search).optJSONArray("candidates") }.getOrNull() ?: return null
        val candidate = (0 until candidates.length()).mapNotNull(candidates::optJSONObject).firstOrNull {
            val length = it.optLong("duration", 0)
            length == 0L || kotlin.math.abs(length - song.duration) <= 10_000
        } ?: return null
        val download = http("https://lyrics.kugou.com/download".toHttpUrl().newBuilder()
            .addQueryParameter("ver", "1").addQueryParameter("client", "pc")
            .addQueryParameter("id", candidate.optString("id")).addQueryParameter("accesskey", candidate.optString("accesskey"))
            .addQueryParameter("fmt", "lrc").addQueryParameter("charset", "utf8").build().toString()) ?: return null
        val content = runCatching { JSONObject(download).optString("content") }.getOrNull()?.takeIf(String::isNotBlank) ?: return null
        return runCatching { String(Base64.decode(content, Base64.DEFAULT), Charsets.UTF_8).removePrefix("\uFEFF") }.getOrNull()
    }

    private fun stamp(millis: Long): String =
        String.format(Locale.ROOT, "%02d:%02d.%02d", millis / 60_000, millis / 1000 % 60, millis % 1000 / 10)

    private companion object {
        val LYRICSPLUS_HOSTS = listOf("lyricsplus.binimum.org", "lyricsplus.prjktla.workers.dev", "lyricsplus.atomix.one")
    }
}
