package fr.noctune.ai

import fr.spotifeur.data.ListeningHistoryStore
import fr.spotifeur.data.ListeningTimeStore
import fr.spotifeur.data.Music
import fr.spotifeur.data.MusicKind
import fr.spotifeur.data.youtube.YouTubeMusic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** What a request asks for, read with plain rules: no AI service and no download. */
data class Intent(
    val languages: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val moods: List<String> = emptyList(),
    val artist: String? = null,
    /** A control word (skip, pause...) when the request is one. */
    val command: Command? = null,
) {
    /** Only a control word, nothing to search for. */
    val isOnlyCommand get() = command != null && languages.isEmpty() && genres.isEmpty() && moods.isEmpty() && artist == null
}

/** What was understood, for the screen. */
fun Intent.summary(): String = (languages + genres + moods + listOfNotNull(artist)).joinToString(" · ")

enum class Command { SKIP, PAUSE, RESUME, VOLUME_UP, VOLUME_DOWN, STOP }

object RequestParser {
    // Search words per language: what is typed after a keyword is matched, what goes to the search is on the right.
    private val languages = listOf(
        Triple(listOf("indonesia", "indo", "lokal", "indonesian"), "id", "lagu indonesia"),
        Triple(listOf("inggris", "english", "barat", "western", "inggeris"), "en", "english songs"),
        Triple(listOf("korea", "korean", "kpop", "k-pop"), "ko", "korean k-pop songs"),
        Triple(listOf("jepang", "japan", "japanese", "jpop", "j-pop", "anime"), "ja", "japanese j-pop songs"),
        Triple(listOf("india", "hindi", "bollywood"), "hi", "bollywood hindi songs"),
        Triple(listOf("spanyol", "spanish", "latin"), "es", "latin spanish songs"),
        Triple(listOf("arab", "arabic"), "ar", "arabic songs"),
        Triple(listOf("mandarin", "china", "cina", "chinese", "cpop"), "zh", "mandarin chinese songs"),
        Triple(listOf("malaysia", "melayu"), "ms", "lagu malaysia"),
        Triple(listOf("jawa", "campursari"), "jv", "lagu jawa"),
    )
    private val genres = listOf(
        listOf("pop") to "pop", listOf("rock") to "rock", listOf("hiphop", "hip-hop", "rap") to "hip hop rap",
        listOf("jazz") to "jazz", listOf("edm", "elektronik", "electronic", "dance") to "edm electronic",
        listOf("dangdut") to "dangdut", listOf("rnb", "r&b") to "r&b", listOf("metal") to "metal",
        listOf("lofi", "lo-fi") to "lofi", listOf("akustik", "acoustic") to "acoustic", listOf("reggae") to "reggae",
        listOf("country") to "country", listOf("klasik", "classical") to "classical", listOf("indie") to "indie",
    )
    private val moods = listOf(
        listOf("santai", "chill", "relax", "tenang") to "chill relaxing",
        listOf("semangat", "energik", "olahraga", "workout", "gym", "energy") to "energetic workout",
        listOf("sedih", "galau", "patah hati", "sad") to "sad",
        listOf("fokus", "belajar", "kerja", "focus", "study") to "focus study",
        listOf("romantis", "cinta", "romantic") to "romantic love",
        listOf("pesta", "party", "joget") to "party",
        listOf("tidur", "sleep") to "sleep calm",
        listOf("galau") to "sad",
    )
    private val commands = listOf(
        Command.SKIP to listOf("skip", "lewati", "lanjut lagu", "next", "ganti lagu", "lagu berikutnya"),
        Command.PAUSE to listOf("pause", "jeda", "berhenti sebentar"),
        Command.RESUME to listOf("lanjutkan", "resume", "teruskan"),
        Command.VOLUME_UP to listOf("volume naik", "keraskan", "lebih keras", "volume up", "naikkan volume"),
        Command.VOLUME_DOWN to listOf("volume turun", "kecilkan", "lebih pelan", "volume down", "turunkan volume"),
        Command.STOP to listOf("stop dj", "matikan dj", "hentikan dj", "stop"),
    )

    private fun words(text: String) = text.lowercase().replace(Regex("[^\\p{L}\\p{N}&\\- ]"), " ").split(' ').filter { it.isNotEmpty() }

    fun parse(request: String): Intent {
        val text = request.lowercase()
        val tokens = words(request).toSet()
        fun has(keys: List<String>) = keys.any { if (it.contains(' ')) text.contains(it) else it in tokens }
        val foundLanguages = languages.filter { has(it.first) }.map { it.third }
        val foundGenres = genres.filter { has(it.first) }.map { it.second }
        val foundMoods = moods.filter { has(it.first) }.map { it.second }.distinct()
        val command = commands.firstOrNull { has(it.second) }?.first
        // "lagu <artist>" / "dari <artist>" / "by <artist>": what follows, up to a connecting word or a keyword.
        val known = languages.flatMap { it.first } + genres.flatMap { it.first } + moods.flatMap { it.first } + listOf("dan", "and", "atau", "bergantian", "selang-seling", "lagu", "songs", "song", "yang", "untuk", "saat", "sambil")
        val artist = Regex("(?:dari|by|lagunya|lagu dari|musik dari|play)\\s+([\\p{L}\\p{N}.&' -]+)").find(text)?.groupValues?.get(1)
            ?.split(' ')?.takeWhile { it !in known }?.joinToString(" ")?.trim()?.takeIf { it.length >= 2 }
        return Intent(foundLanguages, foundGenres, foundMoods, artist, command)
    }
}

/**
 * Picks a session of songs for an [Intent] from YouTube Music searches, with no AI service: the searches for every
 * language, artist, genre or mood run together; real releases (those with an album) come before loose uploads, the
 * order of the search is kept, the songs the listener skips or already heard are pushed back, the artists they play
 * most are pushed forward, and the languages are taken in turn.
 */
class RulePicker(private val history: ListeningHistoryStore, private val time: ListeningTimeStore) {
    suspend fun pick(intent: Intent, already: Set<String>, size: Int): List<Music> = coroutineScope {
        val heard = time.completed.value
        val entries = history.entries.value
        val favourite = entries.groupBy { it.track.subtitle }.mapValues { (_, plays) -> plays.sumOf { (heard[it.track.id] ?: 0) * 2 + 1 } }
            .entries.sortedByDescending { it.value }.take(20).map { it.key.lowercase() }.toSet()
        val skippedArtists = entries.groupBy { it.track.id }.filter { (id, plays) -> plays.size >= 2 && (heard[id] ?: 0) == 0 }
            .values.map { it.first().track.subtitle.lowercase() }.toSet()
        val flavour = (intent.genres + intent.moods).joinToString(" ")
        val queries: List<String> = when {
            intent.artist != null && intent.languages.isEmpty() -> listOf("${intent.artist} $flavour".trim())
            intent.languages.isNotEmpty() -> intent.languages.map { "$it $flavour".replace(Regex("\\s+"), " ").trim() }
            flavour.isNotBlank() -> listOf("$flavour songs".trim())
            else -> listOf("top hits")
        }
        // Each query is searched plainly and with one extra word, for more songs and some variety between sessions.
        val searches = queries.flatMapIndexed { pool, query ->
            val extra = (if (query.startsWith("lagu")) listOf("terbaru", "populer") else listOf("new", "popular")).random()
            listOf(pool to query, pool to "$query $extra")
        }
        val results = searches.map { (pool, text) ->
            async(Dispatchers.IO) { pool to runCatching { YouTubeMusic.searchSongs(text) }.getOrDefault(emptyList()) }
        }.awaitAll()
        val pools = queries.indices.map { pool ->
            results.filter { it.first == pool }.flatMap { (_, songs) ->
                songs.filter { it.kind == MusicKind.Track && it.id !in already && isSong(it) }
                    .mapIndexed { index, song -> song to score(song, index, favourite, skippedArtists) }
            }.sortedByDescending { it.second }.map { it.first }.distinctBy { it.id }
        }
        // Round-robin over the pools: language one, language two, language one...
        val picked = LinkedHashMap<String, Music>()
        val cursors = IntArray(pools.size)
        var progressed = true
        while (picked.size < size && progressed) {
            progressed = false
            for ((index, pool) in pools.withIndex()) {
                if (picked.size >= size) break
                while (cursors[index] < pool.size && pool[cursors[index]].id in picked) cursors[index]++
                pool.getOrNull(cursors[index])?.let { picked[it.id] = it; cursors[index]++; progressed = true }
            }
        }
        picked.values.toList()
    }

    // Titles that name a list or a long mix, never one song.
    private val listWords = Regex("(?i)\\b(playlist|mix|full album|compilation|non ?stop|hours?)\\b")
    // Words of loose uploads: sound clips, "top 10" lists, karaoke and the like.
    private val looseWords = Regex("(?i)\\b(top|list|best|hits?|collection|sounds?|noise|sfx|asmr|ringtone|loop|karaoke|reaction|tutorial)\\b")

    /** A song, not a list, a clip or a long video. A loose upload (no album) must also look like a song in length and title. */
    private fun isSong(music: Music): Boolean {
        if (music.subtitle.isBlank()) return false
        if (music.durationMs != 0 && music.durationMs !in 60_000..540_000) return false
        if (listWords.containsMatchIn(music.title)) return false
        if (music.album.isBlank() && (music.durationMs !in 120_000..420_000 || looseWords.containsMatchIn(music.title))) return false
        return true
    }

    private fun score(music: Music, index: Int, favourite: Set<String>, skipped: Set<String>): Double {
        val artist = music.subtitle.lowercase()
        // The search's own order is the base, so the best matches stay in front; a little chance varies the sessions.
        var value = -index * 0.15 + Math.random() * 0.8
        value += if (music.album.isNotBlank()) 1.5 else -3.0
        if (favourite.any { artist.contains(it) || it.contains(artist) }) value += 2
        if (skipped.any { artist.contains(it) }) value -= 5
        return value
    }
}
