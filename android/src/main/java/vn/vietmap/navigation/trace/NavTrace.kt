package vn.vietmap.navigation.trace

import android.content.Context
import android.location.Location
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.google.gson.JsonObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Records what happens between a GPS fix and the puck while navigating, one file per trip,
 * for tuning the SDK on real drives. Off unless the app turns it on (`NavigationTrace` in
 * Dart); every call is then a null check.
 *
 * ```
 *   fix      raw fix                                               onProgressChange
 *   draw     what was drawn for that fix, distance to the route    onProgressChange
 *   reroute  decision, request, answer, applied
 *   route    geometry of the route being driven
 *   frames   main-thread and map frames, once a second             NavTraceSampler
 *   mark     the driver pressed a button
 * ```
 *
 * `fix` and `draw` of one fix share `ft`, the fix time. `t` is wall-clock ms, `up` ms since
 * boot (use it for durations).
 *
 * The files hold real positions: they stay in the app's own external folder and are never
 * sent anywhere by the SDK. API keys, identities and request URLs must not be recorded.
 */
internal object NavTrace {

    private const val TAG = "NavTrace"
    private const val FOLDER = "nav-trace"

    /** Set by the app; takes effect at the next trip. */
    @Volatile
    var isEnabled = false

    @Volatile
    private var writer: NavTraceWriter? = null

    val isRecording: Boolean get() = writer != null

    /** Opens the file of a new trip; does nothing when off or already recording. */
    fun begin(context: Context, describe: JsonObject.() -> Unit) {
        if (!isEnabled || writer != null) return
        val folder = folder(context) ?: return
        val name = "nav-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".jsonl"
        writer = runCatching { NavTraceWriter(File(folder, name)) }
            .onFailure { Log.w(TAG, "cannot record: ${it.javaClass.simpleName}") }
            .getOrNull()
        log("session") {
            addProperty("device", "${Build.MANUFACTURER} ${Build.MODEL}")
            addProperty("sdk", Build.VERSION.SDK_INT)
            describe()
        }
    }

    /** Closes the trip's file. */
    fun end() {
        log("end") {}
        writer?.close()
        writer = null
    }

    /** Adds one line of kind [event]; [fill] runs only while recording. */
    inline fun log(event: String, fill: JsonObject.() -> Unit) {
        if (!isRecording) return
        write(line(event).apply(fill))
    }

    /** Adds the `fix` line of [raw]; [fill] adds more fields to it. */
    inline fun logFix(raw: Location, fill: JsonObject.() -> Unit) = log("fix") {
        addProperty("ft", raw.time)
        addProperty("lat", raw.latitude)
        addProperty("lng", raw.longitude)
        if (raw.hasBearing()) addProperty("brg", raw.bearing)
        if (raw.hasSpeed()) addProperty("spd", raw.speed)
        if (raw.hasAccuracy()) addProperty("acc", raw.accuracy)
        fill()
    }

    /** An open line, for values gathered over a whole tick and then passed to [write]. */
    fun line(event: String) = JsonObject().apply {
        addProperty("e", event)
        addProperty("t", System.currentTimeMillis())
        addProperty("up", SystemClock.elapsedRealtime())
    }

    fun write(line: JsonObject) {
        writer?.write(line)
    }

    /** Recorded files, newest first. The one being written is included. */
    fun files(context: Context): List<File> =
        folder(context)?.listFiles { file -> file.name.endsWith(".jsonl") }
            ?.sortedByDescending { it.name }
            .orEmpty()

    private fun folder(context: Context): File? =
        context.getExternalFilesDir(null)?.let { File(it, FOLDER) }
            ?.takeIf { it.isDirectory || it.mkdirs() }
}
