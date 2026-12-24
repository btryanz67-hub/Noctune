package fr.noctune.ai

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import fr.spotifeur.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File

/** A model the listener can download: a file on a public host, not part of the app. */
data class LocalModel(
    val id: String,
    val name: String,
    val sizeMb: Int,
    val url: String,
    val fileName: String,
    @StringRes val description: Int,
)

/** Why the system's download manager paused a download, as far as it tells. */
enum class PauseReason { None, Queued, Retry, Network, Wifi, Unknown }

sealed interface ModelStatus {
    data object Missing : ModelStatus
    /** [waiting]: the system paused it, for [why]. [stalled]: no byte arrived for half a minute. */
    data class Downloading(
        val percent: Int,
        val waiting: Boolean,
        val why: PauseReason = PauseReason.None,
        val bytesPerSecond: Long = 0,
        val stalled: Boolean = false,
    ) : ModelStatus
    data object Ready : ModelStatus
    data class Failed(val reason: String) : ModelStatus
}

/**
 * The models that can be downloaded and the download itself. The system's download manager does the transfer, so it
 * goes on, and resumes after a lost connection, when the app is left or closed; the file lands in the app's own
 * folder and is deleted with it.
 */
class LocalModels(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("ai_models", Context.MODE_PRIVATE)
    private val manager get() = app.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    val catalog = listOf(
        LocalModel(
            id = "qwen3-0.6b-int4", name = "Qwen3 0.6B · int4", sizeMb = 332,
            url = "https://huggingface.co/litert-community/Qwen3-0.6B-int4/resolve/main/qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm",
            fileName = "qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm", description = R.string.ai_model_light,
        ),
        LocalModel(
            id = "qwen3-0.6b-int8", name = "Qwen3 0.6B · int8", sizeMb = 586,
            url = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",
            fileName = "Qwen3-0.6B.litertlm", description = R.string.ai_model_precise,
        ),
    )

    /** The model the DJ reads requests with; empty = none, the DJ uses its rules alone. */
    var selected: String
        get() = prefs.getString("selected", "").orEmpty()
        set(value) { prefs.edit().putString("selected", value).apply() }

    fun file(model: LocalModel): File? = app.getExternalFilesDir("models")?.let { File(it, model.fileName) }

    /** The selected model's file when it is downloaded completely. */
    fun readyFile(): File? {
        val model = catalog.firstOrNull { it.id == selected } ?: return null
        return if (status(model) == ModelStatus.Ready) file(model) else null
    }

    // Per model: when and at how many bytes the speed was last measured, the speed, and when bytes last arrived.
    private val samples = HashMap<String, Pair<Long, Long>>()
    private val speeds = HashMap<String, Long>()
    private val progressAt = HashMap<String, Pair<Long, Long>>()

    fun status(model: LocalModel): ModelStatus {
        val file = file(model) ?: return ModelStatus.Failed("No storage available")
        val key = "dl_${model.id}"
        val id = prefs.getLong(key, -1L)
        if (id >= 0) {
            // A failed query is not a vanished download: keep what is known and ask again next time.
            val cursor = runCatching { manager.query(DownloadManager.Query().setFilterById(id)) }.getOrNull()
                ?: return ModelStatus.Downloading(0, waiting = true, why = PauseReason.Unknown)
            var known = false
            cursor.use { c ->
                if (!c.moveToFirst()) return@use
                known = true
                val state = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                val reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                when (state) {
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        prefs.edit().remove(key).putBoolean("ok_${model.id}", true).apply()
                        samples.remove(model.id); speeds.remove(model.id); progressAt.remove(model.id)
                    }
                    DownloadManager.STATUS_FAILED -> {
                        val text = "code $reason"
                        prefs.edit().remove(key).putString("fail_${model.id}", text).apply()
                        file.delete()
                        return ModelStatus.Failed(text)
                    }
                    else -> {
                        val now = android.os.SystemClock.elapsedRealtime()
                        val sample = samples[model.id]
                        if (sample == null) samples[model.id] = now to done
                        else if (now - sample.first >= 900) {
                            speeds[model.id] = ((done - sample.second).coerceAtLeast(0) * 1000 / (now - sample.first))
                            samples[model.id] = now to done
                        }
                        val last = progressAt[model.id]
                        if (last == null || done != last.second) progressAt[model.id] = now to done
                        val stalled = now - (progressAt[model.id]?.first ?: now) > 30_000
                        val paused = state == DownloadManager.STATUS_PAUSED
                        return ModelStatus.Downloading(
                            if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0,
                            waiting = paused || state == DownloadManager.STATUS_PENDING,
                            why = when {
                                state == DownloadManager.STATUS_PENDING -> PauseReason.Queued
                                !paused -> PauseReason.None
                                reason == DownloadManager.PAUSED_WAITING_TO_RETRY -> PauseReason.Retry
                                reason == DownloadManager.PAUSED_WAITING_FOR_NETWORK -> PauseReason.Network
                                reason == DownloadManager.PAUSED_QUEUED_FOR_WIFI -> PauseReason.Wifi
                                else -> PauseReason.Unknown
                            },
                            bytesPerSecond = speeds[model.id] ?: 0,
                            stalled = stalled,
                        )
                    }
                }
            }
            // The system dropped the record: cancelled from its notification, or its data cleared.
            if (!known) prefs.edit().remove(key).apply()
        }
        prefs.getString("fail_${model.id}", null)?.let { return ModelStatus.Failed(it) }
        val complete = prefs.getBoolean("ok_${model.id}", false) && file.exists() && file.length() > model.sizeMb * 900_000L
        return if (complete) ModelStatus.Ready else ModelStatus.Missing
    }

    fun download(model: LocalModel) {
        val file = file(model) ?: return
        remove(model)
        samples.remove(model.id); speeds.remove(model.id); progressAt.remove(model.id)
        prefs.edit().remove("fail_${model.id}").putBoolean("ok_${model.id}", false).apply()
        val request = DownloadManager.Request(Uri.parse(model.url))
            .setTitle("Noctune · ${model.name}")
            .setDescription(model.fileName)
            .setAllowedOverRoaming(false)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(app, "models", file.name)
        runCatching { manager.enqueue(request) }
            .onSuccess { prefs.edit().putLong("dl_${model.id}", it).apply() }
            .onFailure { prefs.edit().putString("fail_${model.id}", it.message ?: it.javaClass.simpleName).apply() }
    }

    /** Stops a running download and deletes what was downloaded. */
    fun remove(model: LocalModel) {
        val id = prefs.getLong("dl_${model.id}", -1L)
        if (id >= 0) runCatching { manager.remove(id) }
        prefs.edit().remove("dl_${model.id}").remove("fail_${model.id}").putBoolean("ok_${model.id}", false).apply()
        file(model)?.delete()
        if (selected == model.id) selected = ""
    }

    /** The state of every model, refreshed every second while a download runs, else every few seconds. */
    fun statuses(): Flow<Map<String, ModelStatus>> = flow {
        while (true) {
            val all = catalog.associate { it.id to status(it) }
            emit(all)
            delay(if (all.values.any { it is ModelStatus.Downloading }) 1_000 else 3_000)
        }
    }.flowOn(Dispatchers.IO)
}
