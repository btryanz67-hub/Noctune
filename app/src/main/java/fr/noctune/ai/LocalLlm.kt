package fr.noctune.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * The downloaded model, run on the phone with LiteRT-LM. It does one job: turn a free sentence ("songs for a drive
 * at night in the rain") into the filters the rule-based DJ already understands. It never names songs; the app finds
 * and picks them, so a small model's wrong guesses cannot put wrong songs in the queue.
 */
class LocalLlm(context: Context) {
    private val app = context.applicationContext
    val models = LocalModels(app)
    private val mutex = Mutex()

    /** True when a model is selected and downloaded completely. */
    val enabled: Boolean get() = models.readyFile() != null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var engine: Engine? = null
    private var engineFile: String? = null
    private var idle: Job? = null

    /** Loads the model ahead of the first request, so that request does not wait for it. */
    suspend fun warmUp() {
        val file = models.readyFile() ?: return
        mutex.withLock { withContext(Dispatchers.Default) { runCatching { engineFor(file) } } }
        scheduleClose()
    }

    /** Reads [request] with the model; what the plain rules found in it ([rules]) wins where they found something. */
    suspend fun understand(request: String, rules: Intent): Result<Intent> {
        val result = mutex.withLock {
            withContext(Dispatchers.Default) {
                runCatching {
                    val file = models.readyFile() ?: throw IllegalStateException("No model is ready.")
                    try {
                        merge(parse(infer(file, request)), rules, request)
                    } catch (failure: Throwable) {
                        // A broken engine is dropped; the next request loads a fresh one.
                        closeEngine()
                        throw failure
                    }
                }
            }
        }
        scheduleClose()
        return result
    }

    // The engine stays loaded for a few minutes after use: loading takes seconds, a model in memory costs hundreds of MB.
    private fun engineFor(model: File): Engine {
        engine?.let { if (engineFile == model.path) return it }
        closeEngine()
        val created = Engine(EngineConfig(modelPath = model.path, backend = Backend.CPU(), cacheDir = app.cacheDir.path))
        created.initialize()
        engine = created
        engineFile = model.path
        return created
    }

    private fun closeEngine() {
        engine?.let { runCatching { it.close() } }
        engine = null
        engineFile = null
    }

    private fun scheduleClose() {
        idle?.cancel()
        idle = scope.launch {
            delay(IDLE_MS)
            mutex.withLock { closeEngine() }
        }
    }

    private fun infer(model: File, request: String): String {
        val config = ConversationConfig(
            systemInstruction = Contents.of(PROMPT),
            samplerConfig = SamplerConfig(topK = 5, topP = 0.9, temperature = 0.2),
        )
        engineFor(model).createConversation(config).use { conversation ->
            return conversation.sendMessage("$request /no_think").toString()
        }
    }

    private data class Reading(val intent: Intent, val command: Command?)

    private fun parse(reply: String): Reading {
        // Qwen3 may think aloud first; only what follows counts.
        val text = reply.replace(Regex("(?s)<think>.*?</think>"), "")
        val start = text.indexOf('{'); val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) throw IllegalStateException("The model did not answer with filters.")
        val json = JSONObject(text.substring(start, end + 1))
        fun words(key: String): String = json.optJSONArray(key)?.let { array -> (0 until array.length()).joinToString(" ") { array.optString(it) } }.orEmpty()
        // The words go through the same parser as typed ones, so anything outside its vocabulary is ignored.
        val parsed = RequestParser.parse(listOf(words("languages"), words("genres"), words("moods")).joinToString(" "))
        val artist = json.optString("artist").trim().takeIf { it.length >= 2 && !it.equals("null", ignoreCase = true) }
        val command = when (json.optString("command").trim().lowercase()) {
            "skip" -> Command.SKIP
            "pause" -> Command.PAUSE
            "resume" -> Command.RESUME
            "volume_up" -> Command.VOLUME_UP
            "volume_down" -> Command.VOLUME_DOWN
            "stop" -> Command.STOP
            else -> null
        }
        return Reading(parsed.copy(artist = artist), command)
    }

    private fun merge(reading: Reading, rules: Intent, request: String): Intent {
        val model = reading.intent
        // An artist the model names must be in the request, or it is a guess.
        val artist = model.artist?.takeIf { request.contains(it, ignoreCase = true) } ?: rules.artist
        val merged = Intent(
            languages = rules.languages.ifEmpty { model.languages },
            genres = rules.genres.ifEmpty { model.genres },
            moods = rules.moods.ifEmpty { model.moods },
            artist = artist,
        )
        val hasContent = merged.languages.isNotEmpty() || merged.genres.isNotEmpty() || merged.moods.isNotEmpty() || merged.artist != null
        return if (hasContent) merged else Intent(command = reading.command ?: rules.command)
    }

    private companion object {
        const val IDLE_MS = 3 * 60_000L
        const val PROMPT = """You turn a music listener's request into search filters. The request may be in any language.
Answer with one JSON object only, no other text:
{"languages": [], "genres": [], "moods": [], "artist": "", "command": ""}
languages: any of indonesia, inggris, korea, jepang, india, spanyol, arab, mandarin, malaysia, jawa. If the songs should alternate between languages, list them in that order.
genres: any of pop, rock, hiphop, jazz, edm, dangdut, rnb, metal, lofi, akustik, reggae, country, klasik, indie.
moods: any of santai, semangat, sedih, fokus, romantis, pesta, tidur. Infer it from the situation: a drive at night in the rain is santai, the gym is semangat.
artist: the artist's name if the listener asks for one, else empty.
command: one of skip, pause, resume, volume_up, volume_down, stop when the listener asks the player to do that instead of asking for songs, else empty."""
    }
}
