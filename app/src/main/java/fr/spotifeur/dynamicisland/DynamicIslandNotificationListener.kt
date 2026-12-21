package fr.spotifeur.dynamicisland

import android.content.ComponentName
import android.content.Intent
import android.graphics.PixelFormat
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.maxLines
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Opt-in system media island. Android requires both notification-listener access
 * (to discover sessions from other players) and display-over-other-apps access.
 */
class DynamicIslandNotificationListener : NotificationListenerService() {
    private var sessionManager: MediaSessionManager? = null
    private var windowManager: WindowManager? = null
    private var islandView: ComposeView? = null
    private var activeController: MediaController? = null
    private var activeCallback: MediaController.Callback? = null
    private var expanded by mutableStateOf(false)
    private var islandState by mutableStateOf(IslandMediaState())

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { sessions ->
        selectSession(sessions.orEmpty())
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        sessionManager = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        sessionManager?.addOnActiveSessionsChangedListener(
            sessionsChanged,
            ComponentName(this, DynamicIslandNotificationListener::class.java)
        )
        refreshSessions()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        refreshSessions()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refreshSessions()
    }

    override fun onListenerDisconnected() {
        sessionManager?.removeOnActiveSessionsChangedListener(sessionsChanged)
        clearSession()
        removeIsland()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        clearSession()
        removeIsland()
        super.onDestroy()
    }

    private fun refreshSessions() {
        val sessions = try {
            sessionManager?.getActiveSessions(
                ComponentName(this, DynamicIslandNotificationListener::class.java)
            ).orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        }
        selectSession(sessions)
    }

    private fun selectSession(sessions: List<MediaController>) {
        val selected = sessions.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: sessions.firstOrNull {
            it.metadata != null && it.playbackState?.state != PlaybackState.STATE_STOPPED
        }
        if (selected?.sessionToken == activeController?.sessionToken) {
            updateFromController(selected)
            return
        }
        clearSession()
        activeController = selected
        if (selected == null) {
            islandState = IslandMediaState()
            removeIsland()
            return
        }
        val callback = object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) {
                updateFromController(selected)
            }
            override fun onPlaybackStateChanged(state: PlaybackState?) {
                updateFromController(selected)
            }
            override fun onSessionDestroyed() {
                refreshSessions()
            }
        }
        activeCallback = callback
        try {
            selected.registerCallback(callback)
        } catch (_: Exception) {
            activeController = null
            activeCallback = null
            return
        }
        updateFromController(selected)
        showIslandIfAllowed()
    }

    private fun updateFromController(controller: MediaController) {
        val metadata = controller.metadata
        val playback = controller.playbackState
        val artwork = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
        islandState = IslandMediaState(
            title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty().ifBlank { "Now playing" },
            artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty(),
            artwork = artwork,
            playing = playback?.state == PlaybackState.STATE_PLAYING,
            hasSession = true
        )
        if (islandView == null) showIslandIfAllowed()
    }

    private fun clearSession() {
        val controller = activeController
        val callback = activeCallback
        if (controller != null && callback != null) {
            try { controller.unregisterCallback(callback) } catch (_: Exception) { }
        }
        activeController = null
        activeCallback = null
    }

    private fun showIslandIfAllowed() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            removeIsland()
            return
        }
        if (islandView != null) return
        val view = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                DynamicIslandCard(
                    state = islandState,
                    expanded = expanded,
                    onToggle = { expanded = !expanded },
                    onPlayPause = {
                        val controls = activeController?.transportControls
                        if (islandState.playing) controls?.pause() else controls?.play()
                    },
                    onPrevious = { activeController?.transportControls?.skipToPrevious() },
                    onNext = { activeController?.transportControls?.skipToNext() },
                    onOpen = {
                        try {
                            val launch = packageManager.getLaunchIntentForPackage(activeController?.packageName ?: packageName)
                            launch?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            if (launch != null) startActivity(launch)
                        } catch (_: Exception) { }
                    }
                )
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (resources.displayMetrics.density * 28).toInt()
        }
        try {
            windowManager?.addView(view, params)
            islandView = view
        } catch (_: Exception) {
            view.disposeComposition()
        }
    }

    private fun removeIsland() {
        val view = islandView ?: return
        try { windowManager?.removeView(view) } catch (_: Exception) { }
        view.disposeComposition()
        islandView = null
        expanded = false
    }
}

private data class IslandMediaState(
    val title: String = "",
    val artist: String = "",
    val artwork: android.graphics.Bitmap? = null,
    val playing: Boolean = false,
    val hasSession: Boolean = false
)

@Composable
private fun DynamicIslandCard(
    state: IslandMediaState,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpen: () -> Unit
) {
    if (!state.hasSession) return
    Surface(
        modifier = Modifier
            .padding(top = 2.dp)
            .width(if (expanded) 324.dp else 190.dp)
            .clip(RoundedCornerShape(28.dp))
            .clickable(onClick = onToggle)
            .animateContentSize(),
        color = Color(0xF20B0B0D),
        contentColor = Color.White,
        shape = RoundedCornerShape(28.dp),
        shadowElevation = 12.dp
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                val artwork = state.artwork
                if (artwork != null) {
                    Image(
                        bitmap = artwork.asImageBitmap(),
                        contentDescription = "Album art",
                        modifier = Modifier.size(if (expanded) 46.dp else 28.dp).clip(RoundedCornerShape(8.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier.size(if (expanded) 46.dp else 28.dp)
                            .clip(RoundedCornerShape(8.dp)).background(Color(0xFF29292E)),
                        contentAlignment = Alignment.Center
                    ) { Text("♪", fontSize = 17.sp, color = Color.White) }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(state.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (expanded || state.artist.isNotBlank()) {
                        Text(state.artist, fontSize = 10.sp, color = Color(0xFFB8B8C0), maxLines = 1)
                    }
                }
                Text(if (state.playing) "Ⅱ" else "▶", fontSize = 15.sp, color = Color.White,
                    modifier = Modifier.clickable(onClick = onPlayPause).padding(horizontal = 5.dp, vertical = 3.dp))
            }
            if (expanded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("‹", fontSize = 28.sp, modifier = Modifier.clickable(onClick = onPrevious).padding(horizontal = 22.dp))
                    Text(if (state.playing) "Ⅱ" else "▶", fontSize = 22.sp,
                        modifier = Modifier.clickable(onClick = onPlayPause).padding(horizontal = 22.dp))
                    Text("›", fontSize = 28.sp, modifier = Modifier.clickable(onClick = onNext).padding(horizontal = 22.dp))
                }
                Text("Ketuk untuk menutup", color = Color(0xFF92929A), fontSize = 9.sp,
                    modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}
