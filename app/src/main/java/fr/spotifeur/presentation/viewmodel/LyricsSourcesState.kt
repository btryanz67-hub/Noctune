package fr.spotifeur.presentation.viewmodel

/** What is known of one lyrics source for the current song. */
enum class LyricsSourceStatus { IDLE, LOADING, WORD_SYNCED, SYNCED, UNSYNCED, NOT_FOUND }

/** One row of the "Lyrics source" sheet. [key] is a provider key or "spotify". */
data class LyricsSourceRow(val key: String, val label: String, val status: LyricsSourceStatus)

/**
 * The lyrics sources of the current song. [automatic] is true when the lyrics were chosen by the app;
 * [activeKey] is the source the lyrics on screen came from, when known.
 */
data class LyricsSourcesState(
    val songId: String? = null,
    val automatic: Boolean = true,
    val activeKey: String? = null,
    val loading: Boolean = false,
    val rows: List<LyricsSourceRow> = emptyList(),
)
