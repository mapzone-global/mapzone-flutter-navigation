package vn.vietmap.navigation.trace

import android.content.Context
import com.google.gson.JsonObject
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel

/** Channel behind `NavigationTrace` in Dart. */
internal class NavTraceChannel(
    private val context: Context,
    messenger: BinaryMessenger,
) : MethodChannel.MethodCallHandler {

    private val channel = MethodChannel(messenger, NAME).also { it.setMethodCallHandler(this) }

    fun dispose() = channel.setMethodCallHandler(null)

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "setEnabled" -> {
                NavTrace.isEnabled = call.arguments as? Boolean ?: false
                // Turned off mid-trip: stop now, not at the end of it.
                if (!NavTrace.isEnabled) NavTrace.end()
                result.success(null)
            }

            "log" -> {
                // The app's own lines never pass for the SDK's: the report trusts those.
                val name = "app." + call.argument<String>("name").orEmpty()
                NavTrace.log(name) { addAll(call.argument<Map<*, *>>("data").orEmpty()) }
                result.success(NavTrace.isRecording)
            }

            "files" -> result.success(NavTrace.files(context).map { it.path })
            else -> result.notImplemented()
        }
    }

    private fun JsonObject.addAll(data: Map<*, *>) {
        for ((key, value) in data) {
            // The line's own fields: a caller must not be able to overwrite them.
            val name = (key as? String)?.takeUnless { it == "e" || it == "t" || it == "up" } ?: continue
            when (value) {
                is Number -> addProperty(name, value)
                is Boolean -> addProperty(name, value)
                is String -> addProperty(name, value)
            }
        }
    }

    private companion object {
        const val NAME = "vietmap_navigation_trace"
    }
}
