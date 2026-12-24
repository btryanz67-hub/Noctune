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
import fr.spotifeur.data.diagnostics.DiagnosticLog
import fr.spotifeur.data.model.Lyrics
import fr.spotifeur.data.model.toSong
import fr.spotifeur.data.preferences.AppSettings
import fr.spotifeur.data.preferences.SettingsStore
import fr.spotifeur.data.repository.LyricsRepository
import fr.spotifeur.playback.musicOf
import fr.spotifeur.playback.togglePlayback
import fr.spotifeur.presentation.components.resolveCurrentLineIndex
import kotlinx.coroutines.CoroutineExceptionHandler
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
    /** A failure in the island must never take the player down: it is written to the diagnostics and the island stays off. */
    private var failed = false
    private val uiPrefs by lazy { context.getSharedPreferences("ui_settings", android.content.Context.MODE_PRIVATE) }
    private var started = false
    private fun fail(area: String, error: Throwable) {
        failed = true
        val frames = error.stackTrace.take(6).joinToString(" ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
        DiagnosticLog.recordNow("island", "$area ${error.javaClass.name} ${error.message.orEmpty().take(120)} at $frames", limit = 1200)
        runCatching { detach() }
    }
    private inline fun guarded(area: String, block: () -> Unit) {
        if (failed) return
        try { block() } catch (error: Throwable) { fail(area, error) }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, error -> fail("coroutine", error) })
    private val store = SettingsStore.get(context)
    private val appWindows = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    /** The window manager the island was added to, to remove it from the same one. */
    private var hostWindows: WindowManager = appWindows
    private var probeWindows: WindowManager = appWindows
    private var hostAboveNotifications = false
    private val density = context.resources.displayMetrics.density
    private val lyricsRepository by lazy { LyricsRepository(context) }
    val state = IslandState()

    private var owner: IslandViewOwner? = null
    private var host: OutsideFrame? = null
    private var probe: View? = null
    private var windowIsExpanded = false
    private var statusBarVisible = true
    private var pausedSince = 0L
    private var peekUntil = 0L
    private var handle: View? = null
    private var handleWindows: WindowManager = appWindows

    private var trackId: String? = null
    private var lyrics: Lyrics? = null
    private var lyricsJob: Job? = null
    private var accentJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = guarded("player") {
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) || events.contains(Player.EVENT_MEDIA_METADATA_CHANGED) ||
                events.contains(Player.EVENT_TIMELINE_CHANGED)) syncTrack()
            if (events.contains(Player.EVENT_IS_PLAYING_CHANGED) || events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED) || events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)) syncPlaying()
        }
    }

    fun start() {
        if (started || failed) return
        started = true
        player.addListener(listener)
        guarded("start") { syncTrack(); syncPlaying() }
        scope.launch { store.settings.collect { guarded("settings") { applySettings(it); reconcile() } } }
        // The permission can be granted while the app is away, and the status bar changes without any callback.
        scope.launch {
            while (true) {
                delay(TICK_MS)
                guarded("tick") { tick() }
            }
        }
    }

    fun close() {
        player.removeListener(listener)
        detach()
        scope.cancel()
    }

    // ---- the song --------------------------------------------------------------------------------------------

    private fun syncTrack() {
        val item = player.currentMediaItem
        if (item?.mediaId != trackId) {
            trackId = item?.mediaId
            lyrics = null
            state.lyricLine = ""
            state.lyricLineStartMs = 0L
            state.lyricLineEndMs = 0L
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
            state.tint = Color.Black
            val url = item.mediaMetadata.artworkUri?.toString() ?: return@launch
            val result = runCatching {
                context.imageLoader.execute(ImageRequest.Builder(context).data(url).size(96).allowHardware(false).build())
            }.getOrNull()
            val bitmap = (result?.drawable as? BitmapDrawable)?.bitmap ?: return@launch
            val swatch = Palette.from(bitmap).generate().let { it.vibrantSwatch ?: it.dominantSwatch } ?: return@launch
            // The accent sits on the dark capsule: a dark cover colour would vanish on it.
            var rgb = swatch.rgb
            val hsl = FloatArray(3).also { ColorUtils.colorToHSL(rgb, it) }
            // The tint is the background: dark enough for white text, saturated enough to read as the song's colour.
            val tintHsl = hsl.copyOf().also { it[1] = it[1].coerceIn(0.35f, 0.9f); it[2] = it[2].coerceIn(0.2f, 0.34f) }
            if (hsl[2] < 0.6f) { hsl[2] = 0.6f; rgb = ColorUtils.HSLToColor(hsl) }
            if (trackId == id) { state.accent = Color(rgb); state.tint = Color(ColorUtils.HSLToColor(tintHsl)) }
        }
        lyricsJob?.cancel()
        lyricsJob = scope.launch {
            if (!store.settings.value.islandLyrics) return@launch
            val song = musicOf(item).toSong()
            val found = lyricsRepository.cachedFor(song) ?: if (store.settings.value.lyricsFallback) {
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
                // The sync offset set for this song in the lyrics sheet, so both show the same line at the same moment.
                val offset = trackId?.let { uiPrefs.getInt("lyrics_offset_$it", 0) } ?: 0
                val index = resolveCurrentLineIndex(lines, (state.positionMs + offset).coerceAtLeast(0L))
                val current = lines.getOrNull(index)
                val start = current?.time?.toLong() ?: 0L
                // The line's times are kept in player time, which is what the sweep over the letters is measured against.
                state.lyricLineStartMs = start - offset
                state.lyricLineEndMs = (lines.getOrNull(index + 1)?.time?.toLong() ?: (start + 4000L)) - offset
                current?.line.orEmpty().trim()
            }
        }
    }

    private fun updateShown() {
        val settings = store.settings.value
        val now = android.os.SystemClock.elapsedRealtime()
        val active = trackId != null && (state.playing || now - pausedSince < PAUSED_VISIBLE_MS || state.expanded)
        val barAllows = statusBarVisible || state.expanded || !settings.islandHideWithStatusBar
        val shown = active && (barAllows || now < peekUntil)
        if (shown != state.shown) { state.shown = shown; applyWindow() }
        // Hidden because an app took the status bar: leave a thin handle to bring the island back for a moment.
        if (active && !shown && settings.islandEdgeHandle && host != null) addHandle() else removeHandle()
    }

    /** The user pulled down from the handle: show the capsule for a few seconds. */
    private fun peek() {
        peekUntil = android.os.SystemClock.elapsedRealtime() + PEEK_MS
        updateShown()
    }

    private fun addHandle() {
        if (handle != null) return
        val wm = hostWindows
        val view = EdgeHandle(context, density, ::peek)
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        val type = if (hostAboveNotifications) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val params = WindowManager.LayoutParams(px(HANDLE_WIDTH), px(HANDLE_HEIGHT), type, flags, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = px(store.settings.value.islandX)
            y = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            title = "NoctuneIslandHandle"
        }
        runCatching { wm.addView(view, params); handle = view; handleWindows = wm }
    }

    private fun removeHandle() {
        handle?.let { runCatching { handleWindows.removeViewImmediate(it) } }
        handle = null
    }

    // ---- settings --------------------------------------------------------------------------------------------

    private fun applySettings(settings: AppSettings) {
        state.pillWidth = settings.islandWidth
        state.pillHeight = settings.islandHeight
        state.showLyrics = settings.islandLyrics
        state.style = settings.islandStyle
        state.glassOpacity = settings.islandGlassOpacity / 100f
        removeHandle() // re-added at the right place by the next update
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
        if (failed) return
        val above = aboveNotifications()
        val want = store.settings.value.islandEnabled && (canDraw() || above) && trackId != null
        if (host != null && (!want || above != hostAboveNotifications)) detach()
        if (want && host == null) attach()
    }

    /** True when the setting asks for it and the accessibility service is running. */
    private fun aboveNotifications() = store.settings.value.islandAboveNotifications && IslandAccessibilityService.instance != null

    private fun px(dp: Int) = (dp * density).roundToInt()

    private fun attach() {
        val viewOwner = IslandViewOwner().also { owner = it }
        val compose = ComposeView(context).apply { setContent { IslandContent(state, this@IslandController) } }
        val frame = OutsideFrame(context) { state.expanded = false }.apply {
            // Compose looks for these from the root view of the window, which is this frame, not the ComposeView inside it.
            setViewTreeLifecycleOwner(viewOwner)
            setViewTreeSavedStateRegistryOwner(viewOwner)
            setViewTreeViewModelStoreOwner(viewOwner)
            // The overlay is not for accessibility services to walk: Compose would build semantics for a window nobody reads.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(compose)
        }
        host = frame
        windowIsExpanded = false
        hostAboveNotifications = aboveNotifications()
        hostWindows = if (hostAboveNotifications) IslandAccessibilityService.instance!!.getSystemService(Context.WINDOW_SERVICE) as WindowManager else appWindows
        try {
            hostWindows.addView(frame, islandParams())
            viewOwner.resume()
            addProbe()
        } catch (error: Throwable) {
            // Most often the permission was withdrawn between the check and the call; anything else is reported.
            runCatching { hostWindows.removeViewImmediate(frame) }
            host = null; owner?.destroy(); owner = null
            if (error !is WindowManager.BadTokenException && error !is SecurityException) fail("attach", error)
        }
        applySettings(store.settings.value)
    }

    private fun detach() {
        removeHandle()
        probe?.let { runCatching { probeWindows.removeViewImmediate(it) } }; probe = null
        host?.let { runCatching { hostWindows.removeViewImmediate(it) } }; host = null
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
        val type = if (hostAboveNotifications) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        return WindowManager.LayoutParams(px(width), px(height), type, flags, PixelFormat.TRANSLUCENT).apply {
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
        runCatching { hostWindows.updateViewLayout(view, islandParams()) }
    }

    /**
     * One pixel, not touchable, laid out like an ordinary window: the system places it under the status bar
     * when there is one, so its position on screen says whether the bar is showing.
     */
    private fun addProbe() {
        val view = View(context)
        // The probe keeps the ordinary overlay type when it may (that is the layout the status bar test was written for).
        val viaApp = canDraw()
        probeWindows = if (viaApp) appWindows else IslandAccessibilityService.instance?.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val params = WindowManager.LayoutParams(
            1, 1, if (viaApp) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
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
        view.viewTreeObserver.addOnGlobalLayoutListener { guarded("probe") { checkStatusBar() } }
        probe = view
        runCatching { probeWindows.addView(view, params) }.onFailure { probe = null }
    }

    // ---- IslandActions ---------------------------------------------------------------------------------------

    override fun playPause() = guarded("playPause") { togglePlayback(player) }
    override fun next() = guarded("next") { if (player.hasNextMediaItem()) player.seekToNextMediaItem() }
    override fun previous() = guarded("previous") { player.seekToPrevious() }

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

    /** A thin bar at the top edge: a tap or a pull down from it asks for the island. */
    private class EdgeHandle(context: Context, private val density: Float, private val onPeek: () -> Unit) : FrameLayout(context) {
        private var downY = 0f
        private var fired = false

        init {
            val bar = View(context).apply {
                background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 100f; setColor(0x66FFFFFF) }
            }
            addView(bar, LayoutParams((56 * density).toInt(), (3 * density).toInt(), Gravity.CENTER_HORIZONTAL or Gravity.TOP))
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = event.rawY; fired = false }
                MotionEvent.ACTION_MOVE -> if (!fired && event.rawY - downY > 6 * density) { fired = true; onPeek() }
                // The system may cancel the touch when it reveals the status bar itself.
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (!fired) { fired = true; onPeek() }
            }
            return true
        }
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
        private const val PEEK_MS = 5000L
        private const val HANDLE_WIDTH = 120
        private const val HANDLE_HEIGHT = 8
        const val EXPANDED_WIDTH = 330
        const val EXPANDED_HEIGHT = 132
        const val EXPANDED_HEIGHT_LYRICS = 176
    }
}
