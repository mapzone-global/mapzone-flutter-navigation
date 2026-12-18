import 'package:flutter/services.dart';

/// Records navigation trips to files on the device, for tuning the SDK on real drives:
/// GPS fixes, map-matching results and timings, reroutes, frame rates, device load.
///
/// Off by default. Turn it on before navigating:
///
/// ```dart
/// await NavigationTrace.setEnabled(true);
/// ```
///
/// Each trip makes one file (see [files]). The files hold real positions: they stay in the
/// app's own folder and the SDK never sends them anywhere.
///
/// Android only; on iOS every call does nothing.
class NavigationTrace {
  NavigationTrace._();

  static const _channel = MethodChannel('vietmap_navigation_trace');

  /// Turns recording on or off. On takes effect at the next trip; off ends the recording
  /// under way.
  static Future<void> setEnabled(bool enabled) =>
      _call<void>('setEnabled', enabled);

  /// Notes that something was seen now — "the puck jumped". Returns false when no trip is
  /// being recorded.
  static Future<bool> mark(String label) => log('mark', {'label': label});

  /// Adds the app's own line to the recording, as `app.<name>`; [data] values are
  /// numbers, strings or booleans. Returns false when no trip is being recorded.
  static Future<bool> log(String name, Map<String, Object> data) async =>
      await _call<bool>('log', {'name': name, 'data': data}) ?? false;

  /// Paths of the recorded files, newest first.
  static Future<List<String>> files() async {
    final paths = await _call<List<Object?>>('files');
    return paths?.cast<String>() ?? const [];
  }

  static Future<T?> _call<T>(String method, [Object? arguments]) async {
    try {
      return await _channel.invokeMethod<T>(method, arguments);
    } on MissingPluginException {
      return null;
    }
  }
}
