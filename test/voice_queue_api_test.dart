import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mapzone_flutter_navigation/embedded/controller.dart';
import 'package:mapzone_flutter_navigation/models/route_progress_event.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const channel = MethodChannel('navigation_plugin/7');
  final calls = <MethodCall>[];
  Object? reply;

  setUp(() {
    calls.clear();
    reply = true;
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      calls.add(call);
      return reply;
    });
  });

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null);
  });

  test('enqueueVoice sends the clip and a clamped priority', () async {
    final controller = MapNavigationViewController(7, null);
    final wav = Uint8List.fromList([1, 2, 3]);

    expect(await controller.enqueueVoice(wav, priority: 5), isTrue);
    expect(calls.single.method, 'enqueueVoice');
    expect(calls.single.arguments['wav'], wav);
    expect(calls.single.arguments['priority'], 2);
  });

  test('enqueueVoice reports false when the view did not accept it', () async {
    reply = null;
    final controller = MapNavigationViewController(7, null);
    expect(await controller.enqueueVoice(Uint8List(4)), isFalse);
  });

  test('setVoiceSpeed clamps to 0.5..2.0 and maps NaN to 1.0', () async {
    final controller = MapNavigationViewController(7, null);
    await controller.setVoiceSpeed(3);
    await controller.setVoiceSpeed(0.1);
    await controller.setVoiceSpeed(double.nan);
    expect(calls.map((c) => c.arguments['speed']), [2.0, 0.5, 1.0]);
  });

  test('clearExternalVoices invokes the native method', () async {
    final controller = MapNavigationViewController(7, null);
    await controller.clearExternalVoices();
    expect(calls.single.method, 'clearExternalVoices');
  });

  test('RouteProgressEvent reads the upcoming maneuver fields', () {
    final event = RouteProgressEvent.fromJson({
      'upcomingBannerText': 'Lê Lợi',
      'upcomingManeuverType': 'turn',
      'upcomingManeuverModifier': 'left',
    });
    expect(event.upcomingBannerText, 'Lê Lợi');
    expect(event.upcomingManeuverType, 'turn');
    expect(event.upcomingManeuverModifier, 'left');
  });
}
