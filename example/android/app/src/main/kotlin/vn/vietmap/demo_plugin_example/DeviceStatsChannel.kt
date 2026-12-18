package vn.vietmap.demo_plugin_example

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.opengl.EGL14
import android.opengl.GLES20
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.io.File

/**
 * Device configuration and live load readings for the HMI capture page of the
 * example app. Not part of the plugin.
 *
 * Temperatures come from the battery and from the kernel thermal zones; the
 * zones are not readable on every device (SELinux), in which case they are
 * reported as null.
 */
class DeviceStatsChannel(private val context: Context) : MethodChannel.MethodCallHandler {
    companion object {
        const val NAME = "vietmap_example/device_stats"
        private const val MB = 1024 * 1024
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    /** Readable thermal zone temperature files, found on the first [info] call. */
    @Volatile
    private var cpuZones: List<File> = emptyList()

    @Volatile
    private var gpuZones: List<File> = emptyList()

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            // Creates a GL context and reads sysfs: off the main thread.
            "info" -> Thread {
                val info = try {
                    info()
                } catch (e: Throwable) {
                    mapOf("error" to e.toString())
                }
                mainHandler.post { result.success(info) }
            }.start()

            "sample" -> result.success(sample())
            else -> result.notImplemented()
        }
    }

    private fun info(): Map<String, Any?> {
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        val cores = Runtime.getRuntime().availableProcessors()
        val maxKHz = (0 until cores).mapNotNull {
            readNumber(File("/sys/devices/system/cpu/cpu$it/cpufreq/cpuinfo_max_freq"))
        }.maxOrNull()
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}"
        } else {
            Build.HARDWARE
        }
        findThermalZones()
        return mapOf(
            "model" to "${Build.MANUFACTURER} ${Build.MODEL}",
            "os" to "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "cpu" to soc,
            "cpuCores" to cores,
            "cpuMaxGHz" to maxKHz?.let { it / 1_000_000.0 },
            "gpu" to gpuName(),
            "ramTotalMb" to memory.totalMem / MB,
        )
    }

    private fun sample(): Map<String, Any?> {
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val batteryTenths = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val power = context.getSystemService(PowerManager::class.java)
        return mapOf(
            "thermal" to if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                thermalName(power.currentThermalStatus)
            } else null,
            "thermalHeadroom" to if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                power.getThermalHeadroom(0).takeIf { !it.isNaN() }?.toDouble()
            } else null,
            "batteryTempC" to batteryTenths?.takeIf { it != Int.MIN_VALUE }?.let { it / 10.0 },
            "cpuTempC" to maxTemperature(cpuZones),
            "gpuTempC" to maxTemperature(gpuZones),
            "ramAvailableMb" to memory.availMem / MB,
            "processCpuMs" to Process.getElapsedCpuTime(),
        )
    }

    private fun thermalName(status: Int) = when (status) {
        PowerManager.THERMAL_STATUS_NONE -> "none"
        PowerManager.THERMAL_STATUS_LIGHT -> "light"
        PowerManager.THERMAL_STATUS_MODERATE -> "moderate"
        PowerManager.THERMAL_STATUS_SEVERE -> "severe"
        PowerManager.THERMAL_STATUS_CRITICAL -> "critical"
        PowerManager.THERMAL_STATUS_EMERGENCY -> "emergency"
        PowerManager.THERMAL_STATUS_SHUTDOWN -> "shutdown"
        else -> "unknown($status)"
    }

    /** Thermal zones whose type names a CPU or GPU sensor and whose temperature is readable. */
    private fun findThermalZones() {
        val zones = File("/sys/class/thermal").listFiles { f -> f.name.startsWith("thermal_zone") }
            ?: return
        val cpu = mutableListOf<File>()
        val gpu = mutableListOf<File>()
        for (zone in zones) {
            val type = try {
                File(zone, "type").readText().trim().lowercase()
            } catch (e: Exception) {
                continue
            }
            val temp = File(zone, "temp")
            if (readNumber(temp) == null) continue
            when {
                type.contains("gpu") -> gpu.add(temp)
                type.contains("cpu") -> cpu.add(temp)
            }
        }
        cpuZones = cpu
        gpuZones = gpu
    }

    private fun maxTemperature(files: List<File>): Double? =
        files.mapNotNull { readNumber(it) }
            // Most zones report millidegrees, some degrees.
            .map { if (it > 1000) it / 1000.0 else it.toDouble() }
            // Unused sensors report 0 or negative values.
            .filter { it in 1.0..150.0 }
            .maxOrNull()

    private fun readNumber(file: File): Long? = try {
        file.readText().trim().toLong()
    } catch (e: Exception) {
        null
    }

    /** GL_RENDERER from a throwaway 1x1 pbuffer context on this thread. */
    private fun gpuName(): String? {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return null
        val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
        val count = IntArray(1)
        val attributes = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE
        )
        if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) || count[0] == 0) {
            return null
        }
        val config = configs[0]
        val context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
        )
        val surface = EGL14.eglCreatePbufferSurface(
            display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0
        )
        return try {
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return null
            listOfNotNull(GLES20.glGetString(GLES20.GL_VENDOR), GLES20.glGetString(GLES20.GL_RENDERER))
                .joinToString(" ")
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
            // The default display is shared with the rest of the app (the map): not terminated.
        }
    }
}
