package fr.noctune.island

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/** What the island shows. The controller writes it, the composable reads it. */
@Stable
class IslandState {
    /** The capsule is on screen: a song is there and the status bar is (or the setting does not care). */
    var shown by mutableStateOf(false)
    var expanded by mutableStateOf(false)
    var title by mutableStateOf("")
    var artist by mutableStateOf("")
    var artwork by mutableStateOf<String?>(null)
    var playing by mutableStateOf(false)
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    /** The lyric line being sung, empty when there is none. */
    var lyricLine by mutableStateOf("")
    var lyricLineStartMs by mutableLongStateOf(0L)
    var lyricLineEndMs by mutableLongStateOf(0L)
    var accent by mutableStateOf(Color.White)
    /** The cover colour as a dark tone, for backgrounds. */
    var tint by mutableStateOf(Color.Black)
    /** 0 black, 1 song colour, 2 glass. */
    var style by mutableIntStateOf(1)
    var glassOpacity by mutableFloatStateOf(0.7f)
    var showLyrics by mutableStateOf(true)
    /** Sizes in dp. */
    var pillWidth by mutableIntStateOf(190)
    var pillHeight by mutableIntStateOf(36)
    var expandedWidth by mutableIntStateOf(330)
    var expandedHeight by mutableIntStateOf(172)
}

/** What the island can ask for. */
interface IslandActions {
    fun playPause()
    fun next()
    fun previous()
    fun openApp()
    /** The window must be as large as the expanded card (true) or only as the capsule (false). */
    fun windowExpanded(expanded: Boolean)
}
