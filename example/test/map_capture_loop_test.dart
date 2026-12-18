import 'package:demo_plugin_example/capture/map_capture_loop.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mapzone_flutter_navigation/mapzone_flutter_navigation.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const channel = MethodChannel('navigation_plugin/7');
  final jpeg = Uint8List.fromList([0xFF, 0xD8, 0xFF]);
  var calls = 0;

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null);
  });

  Future<void> run({
    required bool Function() isActive,
    required void Function(int, Uint8List?) onFrame,
    void Function(PlatformException)? onError,
  }) =>
      runCaptureLoop(
        controller: MapNavigationViewController(7, null),
        width: 1024,
        height: 600,
        quality: 80,
        fit: MapCaptureFit.contain,
        fps: 1000,
        isActive: isActive,
        onFrame: onFrame,
        onError: onError,
      );

  test('captures until isActive turns false, one call at a time', () async {
    calls = 0;
    var inFlight = 0;
    var maxInFlight = 0;
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      calls++;
      maxInFlight = ++inFlight > maxInFlight ? inFlight : maxInFlight;
      await Future<void>.delayed(const Duration(milliseconds: 1));
      inFlight--;
      return jpeg;
    });
    final frames = <Uint8List?>[];

    await run(
        isActive: () => frames.length < 3, onFrame: (_, b) => frames.add(b));

    expect(frames, [jpeg, jpeg, jpeg]);
    expect(calls, 3);
    expect(maxInFlight, 1);
  });

  test('keeps capturing after a platform error', () async {
    calls = 0;
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      if (++calls == 1) {
        throw PlatformException(code: 'MAP_NOT_READY');
      }
      return jpeg;
    });
    final errors = <String>[];
    final frames = <Uint8List?>[];

    await run(
      isActive: () => frames.isEmpty,
      onFrame: (_, b) => frames.add(b),
      onError: (e) => errors.add(e.code),
    );

    expect(errors, ['MAP_NOT_READY']);
    expect(frames, [jpeg]);
  });

  test('does not capture when inactive from the start', () async {
    calls = 0;
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      calls++;
      return jpeg;
    });

    await run(isActive: () => false, onFrame: (_, __) {});

    expect(calls, 0);
  });
}
