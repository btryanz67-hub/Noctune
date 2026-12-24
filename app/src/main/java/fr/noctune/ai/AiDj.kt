package fr.noctune.ai

import android.content.Context
import fr.spotifeur.R
import fr.spotifeur.data.ListeningHistoryStore
import fr.spotifeur.data.ListeningTimeStore
import fr.spotifeur.data.Music
import fr.spotifeur.data.MusicKind
import fr.spotifeur.data.youtube.YouTubeMusic
import fr.spotifeur.playback.SpotifyPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Where the AI DJ asks its questions: any OpenAI-compatible chat endpoint, Groq's free open-model API by default. */
class AiDjConfig(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("ai_dj", Context.MODE_PRIVATE)
    var baseUrl: String
        get() = prefs.getString("baseUrl", DEFAULT_URL).orEmpty().trim().trimEnd('/').ifBlank { DEFAULT_URL }
        set(value) { prefs.edit().putString("baseUrl", value.trim()).apply() }
    var apiKey: String
        get() = prefs.getString("apiKey", "").orEmpty().trim()
        set(value) { prefs.edit().putString("apiKey", value.trim()).apply() }
    var model: String
        get() = prefs.getString("model", DEFAULT_MODEL).orEmpty().trim().ifBlank { DEFAULT_MODEL }
        set(value) { prefs.edit().putString("model", value.trim()).apply() }
    var lastRequest: String
        get() = prefs.getString("lastRequest", "").orEmpty()
        set(value) { prefs.edit().putString("lastRequest", value).apply() }
    val ready get() = apiKey.isNotBlank()

    companion object {
        const val DEFAULT_URL = "https://api.groq.com/openai/v1"
        const val DEFAULT_MODEL = "openai/gpt-oss-120b"
    }
}

/** One line of the conversation with the DJ: what the listener typed, or what the DJ answers (with its songs). */
data class ChatMessage(
    val id: Long,
    val fromUser: Boolean,
    val text: String,
    val songs: List<String> = emptyList(),
    val isError: Boolean = false,
)

/** What the AI DJ screen shows. */
data class AiDjState(
    val active: Boolean = false,
    val working: Boolean = false,
    val request: String = "",
    val session: Int = 0,
    /** What the DJ is doing right now, shown while it works. */
    val note: String = "",
    val messages: List<ChatMessage> = emptyList(),
)

/**
 * An AI DJ: the listener says what they want once, the model picks a session of songs that fits it and what the
 * listener likes, and when a session reaches its last song the next one is picked, taking into account what was
 * listened through and what was skipped meanwhile.
 */
class AiDj(
    private val context: Context,
    private val scope: CoroutineScope,
    private val config: AiDjConfig,
    private val player: SpotifyPlayer,
    private val history: ListeningHistoryStore,
    private val time: ListeningTimeStore,
    val llm: LocalLlm,
    private val playQueue: (List<Music>) -> Unit,
) {
    private val picker = RulePicker(history, time)
    private val mutable = MutableStateFlow(AiDjState())
    val state: StateFlow<AiDjState> = mutable.asStateFlow()
    private var job: Job? = null
    private val managed = linkedSetOf<String>()
    private val playedThisRun = mutableListOf<String>()
    /** The player takes a moment to show a queue just sent to it; until then what it shows is not the DJ's to judge. */
    private var graceUntil = 0L
    private var retryAt = 0L
    /** What the listener asked for, read once at the start and kept for every following session. */
    private var intent = Intent()
    private var nextId = 0L

    private fun hear(text: String) = mutable.update { it.copy(messages = it.messages + ChatMessage(nextId++, true, text)) }
    private fun say(text: String, songs: List<String> = emptyList(), error: Boolean = false) =
        mutable.update { it.copy(messages = it.messages + ChatMessage(nextId++, false, text, songs, error)) }

    init {
        scope.launch {
            player.state.collect { playback ->
                val current = playback.track ?: return@collect
                val s = mutable.value
                if (!s.active || s.working) return@collect
                // The listener started something of their own: the DJ steps aside.
                val now = System.currentTimeMillis()
                if (now < graceUntil) return@collect
                if (current.id !in managed) { halt(R.string.ai_dj_stepped_aside); return@collect }
                if (playback.playing && playback.index >= playback.queue.size - 1 && now >= retryAt) next(first = false)
            }
        }
    }

    fun start(request: String) {
        val text = request.trim()
        if (text.isBlank()) return
        config.lastRequest = text
        hear(text)
        val quick = RequestParser.parse(text)
        if (quick.isOnlyCommand) { run(quick.command!!); return }
        job?.cancel()
        val smart = llm.enabled
        mutable.update { it.copy(working = true, request = text, note = if (smart) context.getString(R.string.ai_dj_reading) else "") }
        job = scope.launch {
            var understood = quick
            if (smart) llm.understand(text, quick).fold(
                { understood = it },
                { say(context.getString(R.string.ai_dj_local_unread, it.message ?: it.javaClass.simpleName), error = true) },
            )
            if (understood.isOnlyCommand) {
                run(understood.command!!)
                mutable.update { it.copy(working = false, note = "") }
                return@launch
            }
            intent = understood
            managed.clear(); playedThisRun.clear()
            mutable.update { it.copy(active = true, working = true, session = 0, note = "") }
            session(first = true, number = 1)
        }
    }

    /** The control words the DJ understands: it presses the player's buttons for the listener. */
    private fun run(command: Command) {
        val answer = when (command) {
            Command.SKIP -> { player.next(); R.string.ai_dj_cmd_skip }
            Command.PAUSE -> { player.pause(); R.string.ai_dj_cmd_pause }
            Command.RESUME -> { if (!player.state.value.playing) player.toggle(); R.string.ai_dj_cmd_resume }
            Command.VOLUME_UP, Command.VOLUME_DOWN -> {
                val up = command == Command.VOLUME_UP
                (context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).adjustStreamVolume(
                    android.media.AudioManager.STREAM_MUSIC,
                    if (up) android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER,
                    android.media.AudioManager.FLAG_SHOW_UI,
                )
                if (up) R.string.ai_dj_cmd_volume_up else R.string.ai_dj_cmd_volume_down
            }
            Command.STOP -> { stop(); return }
        }
        say(context.getString(answer))
    }

    /** Stops managing the music; what plays goes on. */
    fun stop() = halt(R.string.ai_dj_stopped)

    private fun halt(message: Int) {
        val was = mutable.value.active || mutable.value.working
        job?.cancel()
        mutable.update { it.copy(active = false, working = false, note = "") }
        if (was) say(context.getString(message))
    }

    /** A new conversation: the old lines go, the DJ stops managing the queue, the music itself is left alone. */
    fun clearChat() {
        job?.cancel()
        mutable.value = AiDjState()
    }

    private fun next(first: Boolean) {
        if (job?.isActive == true) return
        val number = mutable.value.session + 1
        mutable.update { it.copy(working = true) }
        job = scope.launch { session(first, number) }
    }

    private suspend fun session(first: Boolean, number: Int) {
        val request = mutable.value.request
        try {
            val tracks = withContext(Dispatchers.IO) { pickSession(request, number) }
            if (tracks.isEmpty()) throw IllegalStateException("No song of the session could be found.")
            tracks.forEach { managed += it.id; playedThisRun += "${it.title} - ${it.subtitle}" }
            graceUntil = System.currentTimeMillis() + 5_000
            if (first) playQueue(tracks) else player.addToQueue(tracks)
            val note = mutable.value.note
            mutable.update { it.copy(working = false, session = number, note = "") }
            say(context.getString(R.string.ai_dj_session, number) + if (note.isNotBlank()) " · $note" else "", tracks.map { t -> "${t.title} · ${t.subtitle}" })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // The music goes on as it is; the DJ tries again when asked or at the next session.
            retryAt = System.currentTimeMillis() + 30_000
            mutable.update { it.copy(working = false, note = "", active = it.active && !first) }
            say(failure.message ?: failure.javaClass.simpleName, error = true)
        }
    }

    private suspend fun pickSession(request: String, number: Int): List<Music> {
        val rules: suspend () -> List<Music> = { picker.pick(intent, managed.toSet(), SESSION_SIZE).also { mutable.update { s -> s.copy(note = intent.summary()) } } }
        // With a key the cloud model reads the request freely; without one, or when it fails, the filters do.
        if (!config.ready) return rules()
        return runCatching { pickWithModel(request, number) }.getOrNull()?.takeIf { it.size >= 2 } ?: rules()
    }

    private fun pickWithModel(request: String, number: Int): List<Music> {
        val reply = JSONObject(extractJson(chat(SYSTEM_PROMPT, userPrompt(request, number))))
        mutable.update { it.copy(note = reply.optString("note")) }
        val songs = reply.optJSONArray("songs") ?: JSONArray()
        val found = LinkedHashMap<String, Music>()
        for (index in 0 until songs.length()) {
            val entry = songs.optJSONObject(index) ?: continue
            val title = entry.optString("title").trim()
            val artist = entry.optString("artist").trim()
            if (title.isBlank()) continue
            val match = runCatching { YouTubeMusic.searchSongs("$title $artist") }.getOrDefault(emptyList())
                .firstOrNull { it.kind == MusicKind.Track && sameSong(it.title, title) } ?: continue
            if (match.id !in managed) found.putIfAbsent(match.id, match)
        }
        return found.values.toList()
    }

    private fun sameSong(found: String, wanted: String): Boolean {
        fun clean(text: String) = text.lowercase().replace(Regex("\\(.*?\\)|\\[.*?]"), " ").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        val a = clean(found); val b = clean(wanted)
        return a.isNotEmpty() && b.isNotEmpty() && (a.contains(b) || b.contains(a))
    }

    private fun userPrompt(request: String, number: Int): String {
        val entries = history.entries.value
        val heard = time.completed.value
        val minutes = time.totals.value
        val artists = entries.groupBy { it.track.subtitle }.mapValues { (_, plays) -> plays.sumOf { (heard[it.track.id] ?: 0) * 2 + 1 } }
            .entries.sortedByDescending { it.value }.take(15).joinToString("; ") { it.key }
        val recent = entries.map { it.track }.distinctBy { it.id }.take(20).joinToString("; ") { "${it.title} - ${it.subtitle}" }
        // Opened more than once and never heard through: probably not liked.
        val skipped = entries.groupBy { it.track.id }.filter { (id, plays) -> plays.size >= 2 && (heard[id] ?: 0) == 0 && (minutes[id] ?: 0) < 60_000 }
            .values.take(10).joinToString("; ") { "${it.first().track.title} - ${it.first().track.subtitle}" }
        return buildString {
            appendLine("Listener's request: $request")
            appendLine("This is session number $number. Pick $SESSION_SIZE songs for it.")
            if (artists.isNotBlank()) appendLine("Artists the listener plays most: $artists")
            if (recent.isNotBlank()) appendLine("Recently played: $recent")
            if (skipped.isNotBlank()) appendLine("Often skipped, avoid similar: $skipped")
            if (playedThisRun.isNotEmpty()) appendLine("Already played in this DJ run, do not repeat: ${playedThisRun.takeLast(40).joinToString("; ")}")
        }
    }

    private fun chat(system: String, user: String): String {
        val body = JSONObject()
            .put("model", config.model)
            .put("temperature", 0.8)
            .put("response_format", JSONObject().put("type", "json_object"))
            .put("messages", JSONArray().put(JSONObject().put("role", "system").put("content", system)).put(JSONObject().put("role", "user").put("content", user)))
        val request = Request.Builder().url(config.baseUrl + "/chat/completions")
            .header("Authorization", "Bearer " + config.apiKey)
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        CLIENT.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException("AI service answered ${response.code}: ${text.take(160)}")
            return JSONObject(text).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
        }
    }

    /** The JSON object in a reply that may wrap it in a code fence or a sentence. */
    private fun extractJson(text: String): String {
        val start = text.indexOf('{'); val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) throw IllegalStateException("The AI did not answer with a song list.")
        return text.substring(start, end + 1)
    }

    private companion object {
        const val SESSION_SIZE = 6
        val CLIENT: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
        const val SYSTEM_PROMPT = """You are the DJ of a music player. You pick the songs the listener hears.
Answer with one JSON object only: {"note": "one short sentence about this session, in the language of the request", "songs": [{"title": "...", "artist": "..."}]}.
Rules:
- Songs must be real, released songs that exist on YouTube Music, with their exact original title and main artist. Never invent a song.
- Follow the listener's request over all the sessions, for example a language alternation or a mood. Keep to its structure: if it says to alternate, alternate inside the session and from one session to the next.
- Fit the listener's taste (artists they play most, what they listened through) but include a few songs they do not know yet.
- Do not repeat songs already played in this run, and avoid what the listener skips.
- Vary artists inside a session."""
    }
}
