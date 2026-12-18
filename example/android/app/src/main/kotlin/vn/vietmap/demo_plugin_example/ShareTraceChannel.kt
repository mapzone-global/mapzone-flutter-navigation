package vn.vietmap.demo_plugin_example

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.io.File

/** Shares trip recordings (`NavigationTrace.files`) through the system share sheet. */
class ShareTraceChannel(private val activity: Activity) : MethodChannel.MethodCallHandler {

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        val paths = (call.arguments as? List<*>)?.filterIsInstance<String>().orEmpty()
        if (call.method != "share" || paths.isEmpty()) {
            result.notImplemented()
            return
        }
        try {
            share(paths.map(::File))
            result.success(null)
        } catch (e: Exception) {
            result.error("SHARE_FAILED", e.javaClass.simpleName, null)
        }
    }

    private fun share(files: List<File>) {
        val uris = ArrayList<Uri>(
            files.map { FileProvider.getUriForFile(activity, "${activity.packageName}.trace", it) },
        )
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "application/octet-stream"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            clipData = ClipData.newRawUri(null, uris.first()).apply {
                uris.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        activity.startActivity(Intent.createChooser(intent, null))
    }

    companion object {
        const val NAME = "demo_plugin_example/share_trace"
    }
}
