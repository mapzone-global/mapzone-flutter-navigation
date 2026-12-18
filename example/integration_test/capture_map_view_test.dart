import 'dart:async';
import 'dart:convert';
import 'dart:math';
import 'dart:ui' as ui;

import 'package:demo_plugin_example/capture/capture_map_view_page.dart';
import 'package:demo_plugin_example/capture/device_stats.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:integration_test/integration_test.dart';
import 'package:mapzone_flutter_navigation/mapzone_flutter_navigation.dart';

/// Runs the HMI capture page on a device and checks the captured images.
///
///   flutter drive --profile -d <device>
///     --driver=test_driver/integration_test.dart
///     --target=integration_test/capture_map_view_test.dart
///     --dart-define=VIETMAP_API_KEY=<key>
///
/// With an API key the route is built and a simulated drive runs while
/// capturing. Without one, pass a public style instead
/// (`--dart-define=VIETMAP_STYLE_URL=...`): the map is captured without a
/// route.
/// `--dart-define=CAPTURE_DUMP=true` prints each checked JPEG as base64
/// `CAPTURE_IMG` log lines, to look at the images afterwards.
const _dump = bool.fromEnvironment('CAPTURE_DUMP');

void dumpJpeg(String name, Uint8List jpeg) {
  final data = base64Encode(jpeg);
  const chunk = 800;
  for (var i = 0; i < data.length; i += chunk) {
    // print, not debugPrint: debugPrint is throttled and its queue is lost
    // when the test ends.
    // ignore: avoid_print
    print('CAPTURE_IMG $name ${i ~/ chunk} '
        '${data.substring(i, min(i + chunk, data.length))}');
  }
}

const _captureSeconds =
    int.fromEnvironment('CAPTURE_SECONDS', defaultValue: 30);

/// Size, mean luminance and luminance spread of a JPEG.
class JpegInfo {
  JpegInfo(this.width, this.height, this.mean, this.spread);

  final int width;
  final int height;
  final double mean;
  final double spread;
}

Future<JpegInfo> inspectJpeg(Uint8List jpeg) async {
  final image = await decodeImageFromList(jpeg);
  final data = await image.toByteData(format: ui.ImageByteFormat.rawRgba);
  final px = data!.buffer.asUint8List();
  var sum = 0.0;
  var sumSq = 0.0;
  final count = px.length ~/ 4;
  for (var i = 0; i < px.length; i += 4) {
    final y = 0.299 * px[i] + 0.587 * px[i + 1] + 0.114 * px[i + 2];
    sum += y;
    sumSq += y * y;
  }
  final mean = sum / count;
  final result = JpegInfo(image.width, image.height, mean,
      sqrt(max(0, sumSq / count - mean * mean)));
  image.dispose();
  return result;
}

void main() {
  final binding = IntegrationTestWidgetsFlutterBinding.ensureInitialized();
  binding.framePolicy = LiveTestWidgetsFlutterBindingFramePolicy.fullyLive;

  testWidgets(
    'captureMapView on the navigation map',
    timeout: const Timeout(Duration(minutes: 10)),
    (tester) async {
      final key = GlobalKey<CaptureMapViewPageState>();
      await tester.pumpWidget(MaterialApp(home: CaptureMapViewPage(key: key)));
      final state = key.currentState!;

      Future<void> pumpUntil(
          bool Function() done, Duration timeout, String reason) async {
        final deadline = DateTime.now().add(timeout);
        while (!done()) {
          if (DateTime.now().isAfter(deadline)) fail(reason);
          await tester.pump(const Duration(milliseconds: 100));
        }
      }

      var ready = false;
      state.mapReady.then((_) => ready = true);
      await pumpUntil(() => ready && state.controller != null,
          const Duration(seconds: 60), 'map did not render');
      // Let tiles finish loading.
      await Future<void>.delayed(const Duration(seconds: 5));
      final controller = state.controller!;

      debugPrint('CAPTURE_DEVICE ${await DeviceStats.info()}');

      Timer? mover;
      if (state.apiKey.isNotEmpty) {
        expect(await state.startRoute(), isTrue, reason: 'route not started');
        var driving = false;
        state.driving.then((_) => driving = true);
        await pumpUntil(() => driving, const Duration(seconds: 60),
            'no route progress: route not built (network or API key?)');
        // Let the navigation camera settle on the route.
        await Future<void>.delayed(const Duration(seconds: 8));
      } else {
        // No route without a key: show a part of the public style with
        // detail (coastlines, borders), and rotate the camera meanwhile so
        // every capture sees a new frame.
        // Not awaited: Android does not reply to moveCamera.
        unawaited(controller.moveCamera(
            latLng: const LatLng(16, 106), zoom: 4, bearing: 0, tilt: 0));
        await Future<void>.delayed(const Duration(seconds: 4));
      }

      // 1. Requested size, and real map content (not a black or uniform image).
      final checks = <JpegInfo>[];
      for (final size in const [
        [800, 480],
        [1024, 600]
      ]) {
        for (final fit in MapCaptureFit.values) {
          Uint8List? bytes;
          try {
            bytes = await controller.captureMapView(
                width: size[0],
                height: size[1],
                fit: fit,
                skipIfUnchanged: false);
          } catch (e) {
            // ignore: avoid_print
            print('CAPTURE_FAIL ${size[0]}x${size[1]} ${fit.name}: $e');
            rethrow;
          }
          if (_dump) dumpJpeg('${size[0]}x${size[1]}-${fit.name}', bytes!);
          final info = await inspectJpeg(bytes!);
          debugPrint('CAPTURE_CHECK ${size[0]}x${size[1]} ${fit.name}: '
              '${bytes.lengthInBytes ~/ 1024}KB ${info.width}x${info.height} '
              'mean=${info.mean.toStringAsFixed(1)} '
              'spread=${info.spread.toStringAsFixed(1)}');
          checks.add(info);
          expect(info.width, size[0]);
          expect(info.height, size[1]);
        }
      }
      // Checked after all captures so every image is logged first.
      for (final info in checks) {
        expect(info.mean, greaterThan(20), reason: 'image is (nearly) black');
        expect(info.spread, greaterThan(5), reason: 'image is uniform');
      }

      // 2. Overlapping call -> CAPTURE_BUSY.
      final results = await Future.wait([
        for (var i = 0; i < 2; i++)
          controller
              .captureMapView(width: 800, height: 480, skipIfUnchanged: false)
              .then<String>((_) => 'ok')
              .catchError((Object e) => e is PlatformException ? e.code : '$e'),
      ]);
      debugPrint('CAPTURE_CHECK overlap -> $results');
      expect(results, containsAll(<String>['ok', 'CAPTURE_BUSY']));

      // 3. Continuous capture with the page's defaults (1024x600, 30 fps)
      // while the route is driven (or the camera rotates); the page logs
      // HMI_STATS meanwhile.
      if (!state.navigating) {
        var bearing = 0.0;
        mover = Timer.periodic(const Duration(milliseconds: 33), (_) {
          bearing = (bearing + 1) % 360;
          controller.moveCamera(
              latLng: const LatLng(16, 106), zoom: 4, bearing: bearing);
        });
      }
      final stats = await state.runCapture(
          duration: const Duration(seconds: _captureSeconds));
      mover?.cancel();
      debugPrint('CAPTURE_RUN navigating=${state.navigating} $stats');
      expect(stats.errors, 0, reason: stats.lastError);
      expect(stats.busy, 0);
      expect(stats.frames, greaterThan(0));

      if (state.navigating) await state.stopRoute();
    },
  );
}
