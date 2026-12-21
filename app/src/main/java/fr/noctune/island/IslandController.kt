package fr.noctune.island

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.palette.graphics.Palette
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import coil.imageLoader
import coil.request.ImageRequest
import fr.spotifeur.MainActivity
import fr.spotifeur.data.model.Lyrics
import fr.spotifeur.data.model.toSong
import fr.spotifeur.data.preferences.AppSettings
import fr.spotifeur.data.preferences.SettingsStore
import fr.spotifeur.data.repository.LyricsRepository
import fr.spotifeur.playback.musicOf
import fr.spotifeur.playback.togglePlayback
import fr.spotifeur.presentation.components.resolveCurrentLineIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The Dynamic Island: a capsule over every app that shows the playing song and its lyric line.
 *
 * It lives in the playback service, next to the player it reads, so it needs no notification access and
 * stays while the app is closed. It only draws when the "display over other apps" permission is granted.
 * A one pixel probe window, placed like any window that respects the status bar, tells whether the bar is
 * on screen: when an app hides it (a game, a full-screen video) the island goes too, and returns with it.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class IslandController(private val context: Context, private val player: Player) : IslandActions {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = SettingsStore.get(context)
    private val windows = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density
    private val lyricsRepository by lazy { LyricsRepository(context) }
    val state = IslandState()

    private var owner: IslandViewOwner? = null
    private var host: OutsideFrame? = null
    private var probe: View? = null
    private var windowIsExpanded = false
    private var statusBarVisible = true
    private var pausedSince = 0L
    private var started = false
    private var closed = false

    private var trackId: String? = null
    private var lyrics: Lyrics? = null
    private var lyricsJob: Job? = null
    private var accentJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            // Overlay failures must not escape into ExoPlayer's listener dispatch.
            runCatching {
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) || events.contains(Player.EVENT_MEDIA_METADATA_CHANGED) ||
                    events.contains(Player.EVENT_TIMELINE_CHANGED)) syncTrack()
                if (events.contains(Player.EVENT_IS_PLAYING_CHANGED) || events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED) || events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)) syncPlaying()
            }.onFailure { android.util.Log.e("NoctuneIsland", "Player event handling failed", it) }
        }
    }

    fun start() {
        if (started || closed) return
        started = true
        runCatching { player.addListener(listener) }
            .onFailure { android.util.Log.e("NoctuneIsland", "Could not observe playback", it) }
        // Initial state is best-effort: a transient overlay/player error must not stop the service.
        runCatching { syncTrack() }.onFailure { android.util.Log.e("NoctuneIsland", "Initial track sync failed", it) }
        runCatching { syncPlaying() }.onFailure { android.util.Log.e("NoctuneIsland", "Initial playback sync failed", it) }
        scope.launch {
            store.settings.collect { settings ->
                runCatching { applySettings(settings); reconcile() }
                    .onFailure { android.util.Log.e("NoctuneIsland", "Settings update failed", it) }
            }
        }
        // Re-check permission and system bars because Android offers no callback for either change.
        scope.launch {
            while (true) {
                delay(TICK_MS)
                runCatching { tick() }
                    .onFailure { android.util.Log.e("NoctuneIsland", "Overlay update failed; playback remains active", it) }
            }
        }
    }

    fun close() {
        if (closed) return
        closed = true
        runCatching { player.removeListener(listener) }
            .onFailure { android.util.Log.w("NoctuneIsland", "Could not detach player listener", it) }
        runCatching { detach() }
            .onFailure { android.util.Log.w("NoctuneIsland", "Could not remove overlay windows", it) }
        scope.cancel()
    }

    // ---- the song --------------------------------------------------------------------------------------------

    private fun syncTrack() {
        val item = player.currentMediaItem
        if (item?.mediaId != trackId) {
            trackId = item?.mediaId
            lyrics = null
            state.lyricLine = ""
            item?.let(::loadExtras)
        }
        if (item != null) {
            val music = musicOf(item)
            state.title = music.title
            state.artist = music.subtitle
            state.artwork = music.imageUrl
        }
        updateDuration()
        reconcile()
    }

    private fun syncPlaying() {
        val playing = player.isPlaying
        if (!playing && state.playing) pausedSince = android.os.SystemClock.elapsedRealtime()
        state.playing = playing
        updateDuration()
        reconcile()
    }

    private fun updateDuration() {
        val duration = player.duration
        state.durationMs = if (duration != C.TIME_UNSET && duration > 0) duration
        else player.currentMediaItem?.mediaMetadata?.extras?.getInt("duration")?.toLong() ?: 0L
    }

    /** Cover colour and lyrics of the song that just started. */
    private fun loadExtras(item: MediaItem) {
        val id = item.mediaId
        accentJob?.cancel()
        accentJob = scope.launch {
            state.accent = Color.White
            val url = item.mediaMetadata.artworkUri?.toString() ?: return@launch
            val result = runCatching {
                context.imageLoader.execute(ImageRequest.Builder(context).data(url).size(96).allowHardware(false).build())
            }.getOrNull()
            val bitmap = (result?.drawable as? BitmapDrawable)?.bitmap ?: return@launch
            val swatch = Palette.from(bitmap).generate().let { it.vibrantSwatch ?: it.dominantSwatch } ?: return@launch
            // The capsule is black: a dark cover colour would vanish on it.
            var rgb = swatch.rgb
            val hsl = FloatArray(3).also { ColorUtils.colorToHSL(rgb, it) }
            if (hsl[2] < 0.6f) { hsl[2] = 0.6f; rgb = ColorUtils.HSLToColor(hsl) }
            if (trackId == id) state.accent = Color(rgb)
        }
        lyricsJob?.cancel()
        lyricsJob = scope.launch {
            if (!store.settings.value.islandLyrics) return@launch
            val song = musicOf(item).toSong()
            val found = lyricsRepository.cached(id) ?: if (store.settings.value.lyricsFallback) {
                runCatching { lyricsRepository.auto(song).best }.getOrNull()?.also { lyricsRepository.store(id, it.raw, it.provider.key, false) }?.lyrics
            } else null
            if (trackId == id) lyrics = found
        }
    }

    // ---- ticking ---------------------------------------------------------------------------------------------

    /** Reads the probe: below the top edge the system left room for the status bar, at the very top nothing is there. */
    private fun checkStatusBar() {
        val view = probe ?: return
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        val visible = location[1] > 0
        if (visible != statusBarVisible) { statusBarVisible = visible; updateShown() }
    }

    private fun tick() {
        reconcile()
        checkStatusBar()
        if (host == null) return
        updateShown()
        if (state.shown && state.playing || state.expanded) {
            state.positionMs = player.currentPosition
            updateDuration()
            val lines = lyrics?.synced
            state.lyricLine = if (lines.isNullOrEmpty()) "" else {
                val index = resolveCurrentLineIndex(lines, state.positionMs)
                lines.getOrNull(index)?.line.orEmpty().trim()
            }
        }
    }

    private fun updateShown() {
        val recentlyPaused = state.playing || android.os.SystemClock.elapsedRealtime() - pausedSince < PAUSED_VISIBLE_MS
        val shown = trackId != null && (recentlyPaused || state.expanded) &&
            (statusBarVisible || !store.settings.value.islandHideWithStatusBar)
        if (shown != state.shown) { state.shown = shown; applyWindow() }
    }

    // ---- settings --------------------------------------------------------------------------------------------

    private fun applySettings(settings: AppSettings) {
        state.pillWidth = settings.islandWidth
        state.pillHeight = settings.islandHeight
        state.showLyrics = settings.islandLyrics
        val screenWidthDp = (context.resources.displayMetrics.widthPixels / density).toInt()
        state.expandedWidth = EXPANDED_WIDTH.coerceAtMost(screenWidthDp - 16).coerceAtLeast(settings.islandWidth)
        state.expandedHeight = if (settings.islandLyrics) EXPANDED_HEIGHT_LYRICS else EXPANDED_HEIGHT
        // Lyrics may have just been turned on for the song that is playing.
        if (settings.islandLyrics && lyrics == null) player.currentMediaItem?.let(::loadExtras)
        applyWindow()
    }

    // ---- windows ---------------------------------------------------------------------------------------------

    fun canDraw(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    /** Adds or removes the windows according to the setting, the permission and whether a song is there. */
    private fun reconcile() {
        val want = store.settings.value.islandEnabled && canDraw() && trackId != null
        if (want && host == null) attach() else if (!want && host != null) detach()
    }

    private fun px(dp: Int) = (dp * density).roundToInt()

    private fun attach() {
        val viewOwner = IslandViewOwner().also { owner = it }
        val compose = ComposeView(context).apply {
            setContent { IslandContent(state, this@IslandController) }
        }
        val frame = OutsideFrame(context) { state.expanded = false }.apply {
            setViewTreeLifecycleOwner(viewOwner)
            setViewTreeSavedStateRegistryOwner(viewOwner)
            setViewTreeViewModelStoreOwner(viewOwner)
            addView(compose)
        }
        host = frame
        windowIsExpanded = false
        try {
            windows.addView(frame, islandParams())
            viewOwner.resume()
            addProbe()
        } catch (_: Exception) {
            // The permission was withdrawn between the check and the call.
            host = null; owner?.destroy(); owner = null
        }
        applySettings(store.settings.value)
    }

    private fun detach() {
        probe?.let { runCatching { windows.removeView(it) } }; probe = null
        host?.let { runCatching { windows.removeView(it) } }; host = null
        owner?.destroy(); owner = null
        state.shown = false; state.expanded = false
        statusBarVisible = true
    }

    private fun islandParams(): WindowManager.LayoutParams {
        val settings = store.settings.value
        val width = if (windowIsExpanded) state.expandedWidth else settings.islandWidth
        val height = if (windowIsExpanded) state.expandedHeight else settings.islandHeight
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        if (!state.shown) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(px(width), px(height), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = px(settings.islandX)
            y = px(settings.islandY)
            // Over the camera cut-out too, not pushed below it.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            title = "NoctuneIsland"
        }
    }

    private fun applyWindow() {
        val view = host ?: return
        runCatching { windows.updateViewLayout(view, islandParams()) }
            .onFailure { error ->
                android.util.Log.w("NoctuneIsland", "Overlay window became unavailable; rebuilding it", error)
                runCatching { detach() }
            }
    }

    /**
     * One pixel, not touchable, laid out like an ordinary window: the system places it under the status bar
     * when there is one, so its position on screen says whether the bar is showing.
     */
    private fun addProbe() {
        val view = View(context)
        val params = WindowManager.LayoutParams(
            1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSPARENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                fitInsetsTypes = android.view.WindowInsets.Type.statusBars()
                fitInsetsSides = android.view.WindowInsets.Side.TOP
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            title = "NoctuneIslandProbe"
        }
        view.viewTreeObserver.addOnGlobalLayoutListener { checkStatusBar() }
        probe = view
        runCatching { windows.addView(view, params) }.onFailure { probe = null }
    }

    // ---- IslandActions ---------------------------------------------------------------------------------------

    override fun playPause() = togglePlayback(player)
    override fun next() { if (player.hasNextMediaItem()) player.seekToNextMediaItem() }
    override fun previous() = player.seekToPrevious()

    override fun openApp() {
        state.expanded = false
        runCatching {
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
    }

    override fun windowExpanded(expanded: Boolean) {
        if (windowIsExpanded == expanded) return
        windowIsExpanded = expanded
        applyWindow()
    }

    /** Touches outside the card (the apps below) fold it back. */
    private class OutsideFrame(context: Context, private val outside: () -> Unit) : FrameLayout(context) {
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.action == MotionEvent.ACTION_OUTSIDE) { outside(); return true }
            return super.dispatchTouchEvent(event)
        }
    }

    companion object {
        private const val TICK_MS = 300L
        private const val PAUSED_VISIBLE_MS = 20_000L
        const val EXPANDED_WIDTH = 330
        const val EXPANDED_HEIGHT = 132
        const val EXPANDED_HEIGHT_LYRICS = 176
    }
}
