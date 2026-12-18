import 'dart:async';

import 'package:flutter/services.dart';
import 'package:mapzone_flutter_navigation/mapzone_flutter_navigation.dart';

/// Captures [controller]'s map in a loop while [isActive] returns true.
///
/// Each capture is awaited before the next one starts, as
/// [MapNavigationViewController.captureMapView] requires, and the loop then
/// waits out the rest of the frame interval for [fps]. The rate therefore drops
/// by itself when a capture takes longer than the interval.
///
/// [onFrame] gets the time the call took and its bytes (`null` when the map
/// has not changed since the previous capture). [onError] gets the failed
/// calls, for example `MAP_NOT_READY` while the map is still loading; the loop
/// keeps going after an error.
Future<void> runCaptureLoop({
  required MapNavigationViewController controller,
  required int width,
  required int height,
  required int quality,
  required MapCaptureFit fit,
  required int fps,
  required bool Function() isActive,
  required void Function(int elapsedMs, Uint8List? bytes) onFrame,
  void Function(PlatformException error)? onError,
}) async {
  final interval = Duration(microseconds: 1000000 ~/ fps);
  while (isActive()) {
    final call = Stopwatch()..start();
    try {
      final bytes = await controller.captureMapView(
        width: width,
        height: height,
        quality: quality,
        fit: fit,
      );
      onFrame(call.elapsedMilliseconds, bytes);
    } on PlatformException catch (e) {
      onError?.call(e);
    }
    final wait = interval - call.elapsed;
    if (wait > Duration.zero && isActive()) {
      await Future<void>.delayed(wait);
    }
  }
}
