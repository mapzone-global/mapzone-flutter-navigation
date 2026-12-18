/// Names of the maneuver arrow icons shipped to integrators, and the rule that
/// turns a maneuver `type` / `modifier` pair into one of them.
///
/// Each name is the file name (without `.svg`) of an icon in the instruction
/// icon set (`example/assets/navigation_symbol/`). [resolve] only ever returns
/// a name from [all], so an app holding that icon set always finds a file.
class ManeuverIcons {
  ManeuverIcons._();

  /// Every name [resolve] can return.
  static const Set<String> all = {
    'arrive',
    'arrive_left',
    'arrive_right',
    'arrive_straight',
    'continue',
    'continue_left',
    'continue_right',
    'continue_slight_left',
    'continue_slight_right',
    'continue_straight',
    'continue_uturn',
    'depart',
    'depart_left',
    'depart_right',
    'depart_straight',
    'end_of_road_left',
    'end_of_road_right',
    'fork_left',
    'fork_right',
    'fork_slight_left',
    'fork_slight_right',
    'fork_straight',
    'invalid',
    'invalid_left',
    'invalid_right',
    'invalid_slight_left',
    'invalid_slight_right',
    'invalid_straight',
    'invalid_uturn',
    'merge_left',
    'merge_right',
    'merge_slight_left',
    'merge_slight_right',
    'new_name_left',
    'new_name_right',
    'new_name_sharp_left',
    'new_name_sharp_right',
    'new_name_slight_left',
    'new_name_slight_right',
    'new_name_straight',
    'notification_left',
    'notification_right',
    'notification_sharp_left',
    'notification_sharp_right',
    'notification_slight_left',
    'notification_slight_right',
    'notification_straight',
    'off_ramp_left',
    'off_ramp_right',
    'off_ramp_slight_left',
    'off_ramp_slight_right',
    'on_ramp_left',
    'on_ramp_right',
    'on_ramp_sharp_left',
    'on_ramp_sharp_right',
    'on_ramp_slight_left',
    'on_ramp_slight_right',
    'on_ramp_straight',
    'rotary_left',
    'rotary_right',
    'rotary_sharp_left',
    'rotary_sharp_right',
    'rotary_slight_left',
    'rotary_slight_right',
    'rotary_straight',
    'roundabout_left',
    'roundabout_right',
    'roundabout_sharp_left',
    'roundabout_sharp_right',
    'roundabout_slight_left',
    'roundabout_slight_right',
    'roundabout_straight',
    'turn_left',
    'turn_right',
    'turn_sharp_left',
    'turn_sharp_right',
    'turn_slight_left',
    'turn_slight_right',
    'turn_straight',
    'uturn',
  };

  /// Maneuver types that have no icon of their own, drawn as the closest type.
  static const Map<String, String> _typeAliases = {
    'exit_roundabout': 'roundabout',
    'roundabout_turn': 'roundabout',
    'exit_rotary': 'rotary',
    'use_lane': 'continue',
    'waypoint': 'arrive',
  };

  /// Types whose bare icon (no direction) reads better than a plain turn arrow.
  static const Set<String> _bareFirst = {'arrive', 'depart'};

  /// Icon name for a maneuver, e.g. (`turn`, `slight left`) → `turn_slight_left`.
  ///
  /// Accepts the strings both platforms send (spaces or underscores, any case;
  /// `null`, empty and `none` mean unknown). Falls back, in order, to the
  /// U-turn icon, the bare icon of `arrive` / `depart`, the plain turn icon for
  /// the direction, the bare icon of the type, and finally `continue`.
  static String resolve(String? type, String? modifier) {
    final rawType = _normalize(type);
    final t = _typeAliases[rawType] ?? rawType;
    final m = _normalize(modifier);
    final candidates = <String>[
      if (t != null && m != null) '${t}_$m',
      if (m == 'uturn') 'uturn',
      if (t != null && _bareFirst.contains(t)) t,
      if (m != null) 'turn_$m',
      if (t != null) t,
      'continue',
    ];
    return candidates.firstWhere(all.contains);
  }

  static String? _normalize(String? value) {
    final v = value?.trim().toLowerCase().replaceAll(' ', '_');
    if (v == null || v.isEmpty || v == 'none') return null;
    return v;
  }
}
