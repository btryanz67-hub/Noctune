package fr.spotifeur.data

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File

/**
 * How long each track was really listened to, in ms, summed over all its plays: only the time the player was
 * playing counts, so a track skipped after ten seconds adds ten seconds. Stored on the device only.
 */
class ListeningTimeStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "listening-time.json")
    private val mutable = MutableStateFlow<Map<String, Long>>(emptyMap())
    val totals: StateFlow<Map<String, Long>> = mutable.asStateFlow()
    private var loaded = false
    private var dirty = false

    /** Reads the file once. Call it off the main thread. */
    @Synchronized fun load() {
        if (loaded) return
        loaded = true
        val stored = runCatching {
            val json = JSONObject(file.readText())
            json.keys().asSequence().associateWith { json.getLong(it) }
        }.getOrDefault(emptyMap())
        // Time counted before the file was read is kept.
        mutable.value = (stored.keys + mutable.value.keys).associateWith { (stored[it] ?: 0L) + (mutable.value[it] ?: 0L) }
    }

    @Synchronized fun add(trackId: String, ms: Long) {
        if (ms <= 0) return
        mutable.value = mutable.value + (trackId to ((mutable.value[trackId] ?: 0L) + ms))
        dirty = true
    }

    /** Writes what was added since the last call. */
    @Synchronized fun flush() {
        if (!dirty || !loaded) return
        dirty = false
        runCatching { file.writeText(JSONObject(mutable.value as Map<*, *>).toString()) }
    }

    @Synchronized fun clear() {
        loaded = true; dirty = false
        mutable.value = emptyMap()
        file.delete()
    }
}

/** Measures the time a track plays and hands it to the [store]. */
class ListeningTimer(private val store: ListeningTimeStore) {
    private var trackId: String? = null
    private var since = 0L

    /** What is playing now: the track's id while it plays, null when nothing does. */
    @Synchronized fun update(playingId: String?) {
        if (playingId == trackId) return
        settle()
        trackId = playingId
        if (playingId == null) store.flush()
    }

    /** Counts the time so far without waiting for the track to change, and saves it. */
    @Synchronized fun tick() {
        if (trackId != null) settle()
        store.flush()
    }

    private fun settle() {
        val now = SystemClock.elapsedRealtime()
        trackId?.let { if (since > 0) store.add(it, (now - since).coerceAtMost(MAX_SEGMENT_MS)) }
        since = now
    }

    private companion object { const val MAX_SEGMENT_MS = 10 * 60_000L }
}
