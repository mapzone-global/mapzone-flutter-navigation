import 'package:flutter_test/flutter_test.dart';
import 'package:mapzone_flutter_navigation/models/maneuver_info.dart';

Map<String, dynamic> _progress({
  required String type,
  required String modifier,
  String? road,
  String? nextType,
  String? nextModifier,
  String? nextRoad,
}) =>
    {
      'currentModifierType': type,
      'currentModifier': modifier,
      if (road != null) 'upcomingStepName': road,
      if (nextType != null) 'upcomingManeuverType': nextType,
      if (nextModifier != null) 'upcomingManeuverModifier': nextModifier,
      if (nextRoad != null) 'followOnStepName': nextRoad,
    };

void main() {
  group('ManeuverInfo.fromProgressJson', () {
    test('maps the next two maneuvers', () {
      final info = ManeuverInfo.fromProgressJson(_progress(
          type: 'turn',
          modifier: 'left',
          road: 'Lê Lợi',
          nextType: 'turn',
          nextModifier: 'slight right',
          nextRoad: 'Hai Bà Trưng'));
      expect(
          info,
          const ManeuverInfo(
              iconName: 'turn_left',
              roadName: 'Lê Lợi',
              nextIconName: 'turn_slight_right',
              nextRoadName: 'Hai Bà Trưng'));
    });

    test('iOS empty strings and missing next maneuver become null', () {
      final info = ManeuverInfo.fromProgressJson({
        'currentModifierType': 'arrive',
        'currentModifier': '',
        'upcomingStepName': '  ',
      });
      expect(info, const ManeuverInfo(iconName: 'arrive'));
    });
  });

  group('ManeuverTracker', () {
    final turnLeft = ManeuverInfo.fromProgressJson(
        _progress(type: 'turn', modifier: 'left', road: 'A'));
    final turnRight = ManeuverInfo.fromProgressJson(
        _progress(type: 'turn', modifier: 'right', road: 'B'));

    test('reports only when the upcoming maneuver changes', () {
      final tracker = ManeuverTracker();
      final emitted = [
        tracker.update(0, turnLeft),
        tracker.update(0, turnLeft),
        tracker.update(0, turnLeft),
        tracker.update(1, turnRight),
        tracker.update(1, turnRight),
      ].whereType<ManeuverInfo>().toList();
      expect(emitted, [turnLeft, turnRight]);
    });

    test('a new step with the same content is still a new maneuver', () {
      final tracker = ManeuverTracker();
      expect(tracker.update(2, turnLeft), turnLeft);
      expect(tracker.update(3, turnLeft), turnLeft);
    });

    test('a reroute that changes the maneuver on the same step is reported', () {
      final tracker = ManeuverTracker();
      expect(tracker.update(0, turnLeft), turnLeft);
      expect(tracker.update(0, turnRight), turnRight);
    });

    test('reset reports the current maneuver again', () {
      final tracker = ManeuverTracker();
      tracker.update(0, turnLeft);
      tracker.reset();
      expect(tracker.update(0, turnLeft), turnLeft);
    });
  });
}
