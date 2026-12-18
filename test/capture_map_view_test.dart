import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mapzone_flutter_navigation/mapzone_flutter_navigation.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const channel = MethodChannel('navigation_plugin/9');
  final calls = <MethodCall>[];
  Object? Function(MethodCall call) reply = (_) => null;

  setUp(() {
    calls.clear();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      calls.add(call);
      return reply(call);
    });
  });

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null);
  });

  test('sends size, quality, fit and skipIfUnchanged and returns the JPEG',
      () async {
    final jpeg = Uint8List.fromList([0xFF, 0xD8, 0xFF]);
    reply = (_) => jpeg;
    final controller = MapNavigationViewController(9, null);

    final bytes = await controller.captureMapView(
        width: 1024,
        height: 600,
        quality: 70,
        fit: MapCaptureFit.cover,
        skipIfUnchanged: false);

    expect(bytes, jpeg);
    expect(calls.single.method, 'map#captureView');
    expect(calls.single.arguments, {
      'width': 1024,
      'height': 600,
      'quality': 70,
      'fit': 'cover',
      'skipIfUnchanged': false,
    });
  });

  test('defaults to quality 80, contain, skipIfUnchanged', () async {
    final controller = MapNavigationViewController(9, null);
    await controller.captureMapView(width: 800, height: 480);
    expect(calls.single.arguments['quality'], 80);
    expect(calls.single.arguments['fit'], 'contain');
    expect(calls.single.arguments['skipIfUnchanged'], true);
  });

  test('returns null for an unchanged frame', () async {
    reply = (_) => null;
    final controller = MapNavigationViewController(9, null);
    expect(await controller.captureMapView(width: 800, height: 480), isNull);
  });

  test('rejects out-of-range arguments without calling the platform', () {
    final controller = MapNavigationViewController(9, null);
    expect(() => controller.captureMapView(width: 0, height: 480),
        throwsRangeError);
    expect(() => controller.captureMapView(width: 800, height: 4097),
        throwsRangeError);
    expect(() => controller.captureMapView(width: 800, height: 480, quality: 0),
        throwsRangeError);
    expect(calls, isEmpty);
  });

  test('propagates CAPTURE_BUSY', () async {
    reply = (_) => throw PlatformException(code: 'CAPTURE_BUSY');
    final controller = MapNavigationViewController(9, null);
    await expectLater(
      controller.captureMapView(width: 800, height: 480),
      throwsA(isA<PlatformException>()
          .having((e) => e.code, 'code', 'CAPTURE_BUSY')),
    );
  });
}
