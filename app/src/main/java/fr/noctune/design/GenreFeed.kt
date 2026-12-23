package fr.noctune.design

import fr.spotifeur.data.Music
import fr.spotifeur.data.MusicKind
import fr.spotifeur.data.youtube.YouTubeMusic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A genre of a Home shelf or pack. [query] is the YouTube Music search; [charts] is a chart country code when the genre is the charts themselves. */
class GenreSpec(val key: String, val labelRes: Int, val query: String, val charts: String? = null)

val indonesiaGenreSpecs: List<GenreSpec> = IndonesiaGenre.entries.map {
    GenreSpec("id_" + it.name, it.labelRes, it.query, if (it == IndonesiaGenre.POPULAR) "ID" else null)
}

val worldGenreSpecs: List<GenreSpec> = WorldGenre.entries.map {
    GenreSpec("world_" + it.name, it.labelRes, it.query, if (it == WorldGenre.TOP) "ZZ" else null)
}

/** The genres of the Home packs: worldwide and Indonesian ones side by side. */
val mixedGenreSpecs: List<GenreSpec> = buildList {
    val world = worldGenreSpecs.filter { it.charts == null }
    val local = indonesiaGenreSpecs.filter { it.charts == null }
    add(worldGenreSpecs.first())
    for (index in 0 until maxOf(world.size, local.size)) {
        world.getOrNull(index)?.let(::add)
        local.getOrNull(index)?.let(::add)
    }
}

/**
 * The songs of one genre shelf: the chosen genre's list, each genre fetched once, and a refresh that brings songs the
 * list did not show before (another search of the genre, merged into what was already found, then shuffled).
 */
class GenreFeed(
    private val scope: CoroutineScope,
    private val online: StateFlow<Boolean>,
    val genres: List<GenreSpec>,
) {
    private val mutableSelected = MutableStateFlow(genres.first())
    val selected: StateFlow<GenreSpec> = mutableSelected.asStateFlow()
    private val mutablePools = MutableStateFlow<Map<String, List<Music>>>(emptyMap())
    private val mutableSongs = MutableStateFlow<List<Music>>(emptyList())
    /** The songs of the chosen genre. */
    val songs: StateFlow<List<Music>> = mutableSongs.asStateFlow()
    private val mutableLoading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = mutableLoading.asStateFlow()
    private var job: Job? = null

    fun select(genre: GenreSpec) {
        mutableSelected.value = genre
        publish()
        load(refresh = false)
    }

    /** Loads the chosen genre when nothing was read for it yet. */
    fun ensureLoaded() = load(refresh = false)

    /** Different songs for the chosen genre. */
    fun refresh() = load(refresh = true)

    private fun publish() { mutableSongs.value = mutablePools.value[mutableSelected.value.key].orEmpty() }

    private fun load(refresh: Boolean) {
        val genre = mutableSelected.value
        val known = mutablePools.value[genre.key].orEmpty()
        if (!online.value) return
        if (!refresh && known.isNotEmpty()) { publish(); return }
        job?.cancel()
        job = scope.launch {
            mutableLoading.value = true
            val found = withContext(Dispatchers.IO) {
                runCatching {
                    if (!refresh && genre.charts != null) YouTubeMusic.charts(genre.charts, genre.query)
                    else YouTubeMusic.searchSongs(if (refresh) genre.query + " " + MODIFIERS.random() else genre.query)
                }.getOrDefault(emptyList())
            }.filter { it.kind == MusicKind.Track }
            if (found.isNotEmpty()) {
                val merged = (if (refresh) (found + known).distinctBy { it.id }.shuffled() else found).take(POOL_LIMIT)
                mutablePools.update { it + (genre.key to merged) }
            }
            publish()
            mutableLoading.value = false
        }
    }

    private companion object {
        const val POOL_LIMIT = 150
        val MODIFIERS = listOf("", "terbaru", "terpopuler", "hits", "2026", "viral", "best", "new", "top")
    }
}
