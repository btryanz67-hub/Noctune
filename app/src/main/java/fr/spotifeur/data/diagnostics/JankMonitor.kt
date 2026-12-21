package fr.spotifeur.data.diagnostics

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window

/**
 * Writes the slow frames to the diagnostics with the screen they happened on and where the time went,
 * so a report says which screen hitches and in which phase (input, animation, layout, draw, GPU work).
 */
object JankMonitor {
    /** The route being shown, set by the navigation. */
    @Volatile var route: String = ""
    private const val SLOW_MS = 100L
    private var lastLogged = 0L
    private var attached = false

    fun attach(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || attached) return
        attached = true
        val handler = Handler(HandlerThread("noctune-jank").apply { start() }.looper)
        runCatching {
            activity.window.addOnFrameMetricsAvailableListener(Window.OnFrameMetricsAvailableListener { _, metrics, dropped ->
                val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000
                val now = SystemClock.elapsedRealtime()
                if (total < SLOW_MS || now - lastLogged < 400L) return@OnFrameMetricsAvailableListener
                lastLogged = now
                fun ms(id: Int) = metrics.getMetric(id) / 1_000_000
                DiagnosticLog.record(
                    "jank",
                    "slow frame ${total}ms on ${route.ifEmpty { "?" }}: input ${ms(FrameMetrics.INPUT_HANDLING_DURATION)} " +
                        "anim ${ms(FrameMetrics.ANIMATION_DURATION)} layout ${ms(FrameMetrics.LAYOUT_MEASURE_DURATION)} " +
                        "draw ${ms(FrameMetrics.DRAW_DURATION)} sync ${ms(FrameMetrics.SYNC_DURATION)} " +
                        "gpu ${ms(FrameMetrics.COMMAND_ISSUE_DURATION) + ms(FrameMetrics.SWAP_BUFFERS_DURATION)} dropped $dropped",
                )
            }, handler)
        }
    }
}
