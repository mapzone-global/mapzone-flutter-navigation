package vn.vietmap.demo_plugin_example

import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

class MainActivity: FlutterActivity() {
    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, DeviceStatsChannel.NAME)
            .setMethodCallHandler(DeviceStatsChannel(applicationContext))
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, ShareTraceChannel.NAME)
            .setMethodCallHandler(ShareTraceChannel(this))
    }
}
