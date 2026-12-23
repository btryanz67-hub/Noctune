package fr.spotifeur.data

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File

/**
 * What was really listened to, per track, stored on the device only: the time in ms the player was playing it, and
 * the number of plays heard through. A play counts when about all of the track was listened to, not when it was opened.
 */
class ListeningTimeStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "listening-time.json")
    private val mutableTime = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val mutablePlays = MutableStateFlow<Map<String, Int>>(emptyMap())
    /** The time listened, in ms, by track id. */
    val totals: StateFlow<Map<String, Long>> = mutableTime.asStateFlow()
    /** The plays heard through, by track id. */
    val completed: StateFlow<Map<String, Int>> = mutablePlays.asStateFlow()
    private var loaded = false
    private var dirty = false

    /** Reads the file once. Call it off the main thread. */
    @Synchronized fun load() {
        if (loaded) return
        loaded = true
        val (time, plays) = runCatching {
            val json = JSONObject(file.readText())
            if (json.has("v")) {
                val ms = json.optJSONObject("ms")
                val count = json.optJSONObject("plays")
                (ms?.keys()?.asSequence()?.associateWith { ms.getLong(it) } ?: emptyMap()) to
                    (count?.keys()?.asSequence()?.associateWith { count.getInt(it) } ?: emptyMap())
            } else json.keys().asSequence().associateWith { json.getLong(it) } to emptyMap()  // the first version: time only
        }.getOrDefault(emptyMap<String, Long>() to emptyMap())
        // What was counted before the file was read is kept.
        mutableTime.value = (time.keys + mutableTime.value.keys).associateWith { (time[it] ?: 0L) + (mutableTime.value[it] ?: 0L) }
        mutablePlays.value = (plays.keys + mutablePlays.value.keys).associateWith { (plays[it] ?: 0) + (mutablePlays.value[it] ?: 0) }
    }

    @Synchronized fun addTime(trackId: String, ms: Long) {
        if (ms <= 0) return
        mutableTime.value = mutableTime.value + (trackId to ((mutableTime.value[trackId] ?: 0L) + ms))
        dirty = true
    }

    @Synchronized fun addPlay(trackId: String) {
        mutablePlays.value = mutablePlays.value + (trackId to ((mutablePlays.value[trackId] ?: 0) + 1))
        dirty = true
    }

    /** Writes what was added since the last call. */
    @Synchronized fun flush() {
        if (!dirty || !loaded) return
        dirty = false
        runCatching {
            val json = JSONObject().put("v", 2)
                .put("ms", JSONObject(mutableTime.value as Map<*, *>))
                .put("plays", JSONObject(mutablePlays.value as Map<*, *>))
            file.writeText(json.toString())
        }
    }

    @Synchronized fun clear() {
        loaded = true; dirty = false
        mutableTime.value = emptyMap(); mutablePlays.value = emptyMap()
        file.delete()
    }
}

/** Measures the time a track plays, hands it to the [store], and counts a play once a track was listened through. */
class ListeningTimer(private val store: ListeningTimeStore) {
    private var key: String? = null
    private var trackId: String? = null
    private var durationMs = 0
    private var since = 0L
    private var sessionKey: String? = null
    private var sessionMs = 0L

    /**
     * What plays now. [key] says which queue position it is (null when nothing plays), so the same track coming
     * again later in the queue is a new listening and one paused and resumed is the same one.
     */
    @Synchronized fun update(key: String?, trackId: String? = null, durationMs: Int = 0) {
        if (key == this.key) return
        settle()
        this.key = key; this.trackId = trackId; this.durationMs = durationMs
        if (key == null) store.flush()
    }

    /** Counts the time so far without waiting for the track to change, and saves it. */
    @Synchronized fun tick() {
        if (key != null) settle()
        store.flush()
    }

    private fun settle() {
        val now = SystemClock.elapsedRealtime()
        val id = trackId
        if (id != null && since > 0) {
            val segment = (now - since).coerceAtMost(MAX_SEGMENT_MS)
            store.addTime(id, segment)
            if (sessionKey != key) { sessionKey = key; sessionMs = 0 }
            sessionMs += segment
            val length = if (durationMs > 0) durationMs.toLong() else UNKNOWN_LENGTH_MS
            // Heard through: nine tenths of the track, as the very end is often silence or a crossfade.
            // The length is taken off so a track on repeat needs its full length again for the next play.
            if (sessionMs >= length * 9 / 10) { store.addPlay(id); sessionMs -= length }
        }
        since = now
    }

    private companion object {
        const val MAX_SEGMENT_MS = 10 * 60_000L
        const val UNKNOWN_LENGTH_MS = 150_000L
    }
}
