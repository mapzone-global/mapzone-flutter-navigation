import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:mapzone_flutter_navigation/models/maneuver_icons.dart';

/// Maneuver types the native SDKs can send (iOS `ManeuverType.description`,
/// Android banner `type()`), plus unknown values.
const _types = <String?>[
  'depart', 'turn', 'continue', 'new name', 'merge', 'on ramp', 'off ramp',
  'fork', 'end of road', 'use lane', 'rotary', 'roundabout',
  'roundabout turn', 'exit roundabout', 'exit rotary', 'notification',
  'arrive', 'waypoint', 'none', '', null, 'something new',
];

/// Maneuver directions the native SDKs can send, plus unknown values.
const _modifiers = <String?>[
  'uturn', 'sharp right', 'right', 'slight right', 'straight', 'slight left',
  'left', 'sharp left', 'none', '', null, 'something new',
];

void main() {
  const iconDir = 'example/assets/navigation_symbol';

  test('every icon name has an SVG file in the shipped icon set', () {
    for (final name in ManeuverIcons.all) {
      expect(File('$iconDir/$name.svg').existsSync(), isTrue,
          reason: '$name.svg is missing');
    }
  });

  test('every type and direction resolves to a shipped icon', () {
    for (final type in _types) {
      for (final modifier in _modifiers) {
        expect(ManeuverIcons.all, contains(ManeuverIcons.resolve(type, modifier)),
            reason: 'type=$type modifier=$modifier');
      }
    }
  });

  test('exact matches keep their own icon on both spellings', () {
    expect(ManeuverIcons.resolve('turn', 'slight left'), 'turn_slight_left');
    expect(ManeuverIcons.resolve('new name', 'sharp right'),
        'new_name_sharp_right');
    expect(ManeuverIcons.resolve('notification', 'sharp right'),
        'notification_sharp_right');
    expect(ManeuverIcons.resolve('Off_Ramp', 'Left'), 'off_ramp_left');
  });

  test('types without icons fall back to the closest one', () {
    expect(ManeuverIcons.resolve('exit roundabout', 'right'), 'roundabout_right');
    expect(ManeuverIcons.resolve('roundabout turn', 'left'), 'roundabout_left');
    expect(ManeuverIcons.resolve('exit rotary', 'slight left'),
        'rotary_slight_left');
    expect(ManeuverIcons.resolve('use lane', 'left'), 'continue_left');
    expect(ManeuverIcons.resolve('waypoint', null), 'arrive');
  });

  test('missing combinations fall back in order', () {
    expect(ManeuverIcons.resolve('turn', 'uturn'), 'uturn');
    expect(ManeuverIcons.resolve('arrive', 'slight left'), 'arrive');
    expect(ManeuverIcons.resolve('fork', 'sharp left'), 'turn_sharp_left');
    expect(ManeuverIcons.resolve('depart', ''), 'depart');
    expect(ManeuverIcons.resolve('merge', 'none'), 'continue');
    expect(ManeuverIcons.resolve(null, null), 'continue');
  });
}
