package vn.vietmap.navigation.trace

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.view.Choreographer
import vn.vietmap.vietmapsdk.maps.MapView

/**
 * Samples how smoothly the app runs while a trip is recorded: main-thread and map frames
 * once a second, battery / heat / memory every ten. Main thread only.
 */
internal class NavTraceSampler(private val context: Context, private val mapView: MapView) {

    /** Frames of one second: how many, how many late, the longest gap between two. */
    private class FrameCount {
        private var previousNanos = 0L
        var frames = 0
        var late = 0
        var longestMillis = 0.0

        fun onFrame(nanos: Long) {
            if (previousNanos != 0L) {
                val millis = (nanos - previousNanos) / 1e6
                if (millis > LATE_FRAME_MILLIS) late++
                if (millis > longestMillis) longestMillis = millis
            }
            previousNanos = nanos
            frames++
        }

        fun restart() {
            frames = 0
            late = 0
            longestMillis = 0.0
        }
    }

    private val main = FrameCount()
    private val map = FrameCount()
    private var isRunning = false
    private var secondStartedAt = 0L
    private var seconds = 0

    private val mapListener = MapView.OnDidFinishRenderingFrameListener {
        map.onFrame(System.nanoTime())
    }
    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!isRunning) return
            if (!NavTrace.isRecording) {
                // Recording was turned off mid-trip.
                stop()
                return
            }
            main.onFrame(frameTimeNanos)
            val now = SystemClock.elapsedRealtime()
            if (now - secondStartedAt >= 1_000) {
                logFrames(now - secondStartedAt)
                secondStartedAt = now
                if (seconds++ % DEVICE_EVERY_SECONDS == 0) logDevice()
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun start() {
        if (isRunning) return
        isRunning = true
        secondStartedAt = SystemClock.elapsedRealtime()
        mapView.addOnDidFinishRenderingFrameListener(mapListener)
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    fun stop() {
        if (!isRunning) return
        isRunning = false
        mapView.removeOnDidFinishRenderingFrameListener(mapListener)
        Choreographer.getInstance().removeFrameCallback(frameCallback)
    }

    private fun logFrames(periodMillis: Long) {
        NavTrace.log("frames") {
            addProperty("ms", periodMillis)
            addProperty("main", main.frames)
            addProperty("mainLate", main.late)
            addProperty("mainMax", main.longestMillis.toInt())
            addProperty("map", map.frames)
            addProperty("mapLate", map.late)
            addProperty("mapMax", map.longestMillis.toInt())
        }
        main.restart()
        map.restart()
    }

    private fun logDevice() {
        NavTrace.log("device") {
            val runtime = Runtime.getRuntime()
            addProperty("heapMb", (runtime.totalMemory() - runtime.freeMemory()) / MEGABYTE)
            addProperty("nativeMb", Debug.getNativeHeapAllocatedSize() / MEGABYTE)
            addProperty("cpuMs", Process.getElapsedCpuTime())
            battery()?.let { battery ->
                addProperty("battery", battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1))
                addProperty("tempC", battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0)
                addProperty("charging", battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                addProperty("thermal", power?.currentThermalStatus)
            }
        }
    }

    private fun battery(): Intent? =
        runCatching { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }
            .getOrNull()

    private companion object {
        /** Two 60 Hz frames: the eye sees the hitch. */
        const val LATE_FRAME_MILLIS = 33.4
        const val DEVICE_EVERY_SECONDS = 10
        const val MEGABYTE = 1024 * 1024
    }
}
