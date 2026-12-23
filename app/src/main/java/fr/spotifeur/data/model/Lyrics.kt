package fr.spotifeur.data.model


/**
 * Modelo de datos para las letras de las canciones.
 *
 * @param plain Lista de líneas de texto plano (no sincronizadas).
 * @param synced Lista de pares (milisegundos, línea) para letras sincronizadas.
 * @param areFromRemote Indica si las letras se obtuvieron de una fuente remota.
 */
data class Lyrics(
    val plain: List<String>? = null,
    val synced: List<SyncedLine>? = null,
    val areFromRemote: Boolean = false
)

data class SyncedLine(
    val time: Int,
    val line: String,
    val words: List<SyncedWord>? = null, // Null if not a word-by-word synced lyric
    val translation: String? = null, // Translation text paired by identical timestamp
    val romanization: String? = null // Romanization text paired by identical timestamp
)

data class SyncedWord(
    val time: Int,
    val word: String,
    val startsNewWord: Boolean = true
)


/**
 * Lines that only have a start time get word times spread over the line, in proportion to word length. It is a guess,
 * not the singer's real timing, so lyrics that already have word times are left alone.
 */
fun Lyrics.withEstimatedWords(): Lyrics {
    val lines = synced ?: return this
    if (lines.isEmpty() || lines.any { !it.words.isNullOrEmpty() }) return this
    val estimated = lines.mapIndexed { index, line ->
        val parts = line.line.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.size < 2) return@mapIndexed line
        val next = lines.getOrNull(index + 1)?.time
        // Singing rarely fills the whole gap to the next line: stop at a pace of about 80 ms a letter.
        val natural = line.line.length * 80
        val span = (if (next != null) minOf(next - line.time, maxOf(natural, 1500)) else maxOf(natural, 2500)).coerceAtLeast(parts.size * 120)
        val weights = parts.map { it.length + 1 }
        val total = weights.sum().toFloat()
        var accumulated = 0f
        val words = parts.mapIndexed { i, part ->
            val word = SyncedWord(time = line.time + (span * accumulated / total).toInt(), word = part, startsNewWord = true)
            accumulated += weights[i]
            word
        }
        line.copy(words = words)
    }
    return copy(synced = estimated)
}
