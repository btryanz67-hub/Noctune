package fr.noctune.ai

import fr.spotifeur.data.ListeningHistoryStore
import fr.spotifeur.data.ListeningTimeStore
import fr.spotifeur.data.Music
import fr.spotifeur.data.MusicKind
import fr.spotifeur.data.youtube.YouTubeMusic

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
 * Picks a session of songs for an [Intent] from YouTube Music searches, with no AI service: one search per language
 * (or per artist, genre, mood), the songs the listener skips or already heard pushed back, the artists they play
 * most pushed forward, and the languages taken in turn.
 */
class RulePicker(private val history: ListeningHistoryStore, private val time: ListeningTimeStore) {
    fun pick(intent: Intent, already: Set<String>, size: Int): List<Music> {
        val heard = time.completed.value
        val entries = history.entries.value
        val favourite = entries.groupBy { it.track.subtitle }.mapValues { (_, plays) -> plays.sumOf { (heard[it.track.id] ?: 0) * 2 + 1 } }
            .entries.sortedByDescending { it.value }.take(20).map { it.key.lowercase() }.toSet()
        val skippedArtists = entries.groupBy { it.track.id }.filter { (id, plays) -> plays.size >= 2 && (heard[id] ?: 0) == 0 }
            .values.map { it.first().track.subtitle.lowercase() }.toSet()
        val modifiers = listOf("", "terbaru", "terpopuler", "hits", "2025", "best", "viral").shuffled()
        val flavour = (intent.genres + intent.moods).joinToString(" ")
        val queries: List<String> = when {
            intent.artist != null && intent.languages.isEmpty() -> listOf("${intent.artist} $flavour".trim(), "${intent.artist} ${modifiers[0]}".trim())
            intent.languages.isNotEmpty() -> intent.languages.map { "$it $flavour ${modifiers[0]}".replace(Regex("\\s+"), " ").trim() }
            flavour.isNotBlank() -> listOf("$flavour songs ${modifiers[0]}".trim(), "$flavour hits ${modifiers[1]}".trim())
            else -> listOf("top hits ${modifiers[0]}".trim())
        }
        val pools = queries.map { query ->
            val extra = if (intent.languages.isNotEmpty()) "${query} ${modifiers[1]}".trim() else null
            (listOfNotNull(query, extra)).flatMap { runCatching { YouTubeMusic.searchSongs(it) }.getOrDefault(emptyList()) }
                .filter { it.kind == MusicKind.Track && it.id !in already && isSong(it) }
                .distinctBy { it.id }
                .sortedByDescending { score(it, favourite, skippedArtists) }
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
        return picked.values.toList()
    }

    // Long mixes and compilations are not songs: titles that say so, or lengths of nine minutes and more.
    private fun isSong(music: Music): Boolean =
        (music.durationMs == 0 || music.durationMs in 60_000..540_000) &&
            !Regex("(?i)\\b(playlist|mix|hours?|jam|full album|compilation|top \\d+|non ?stop)\\b").containsMatchIn(music.title)

    private fun score(music: Music, favourite: Set<String>, skipped: Set<String>): Double {
        val artist = music.subtitle.lowercase()
        var value = Math.random() * 2
        if (favourite.any { artist.contains(it) || it.contains(artist) }) value += 2
        if (skipped.any { artist.contains(it) }) value -= 5
        return value
    }
}
