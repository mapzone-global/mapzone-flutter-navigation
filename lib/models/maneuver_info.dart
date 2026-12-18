import 'maneuver_icons.dart';

/// The next two maneuvers of the route, as delivered by
/// `NavigationView.onManeuverChanged`.
///
/// It changes only when the upcoming maneuver changes (a turn is passed, or a
/// reroute changes what comes next). The distance to the maneuver changes on
/// every location update, so it stays in
/// `RouteProgressEvent.distanceToNextTurn`.
class ManeuverInfo {
  /// Arrow icon of the upcoming maneuver: a name from [ManeuverIcons.all],
  /// matching an icon file of the instruction icon set (`<iconName>.svg`).
  final String iconName;

  /// Name of the road entered by the upcoming maneuver; `null` when unnamed.
  final String? roadName;

  /// Arrow icon of the maneuver after the upcoming one; `null` when the
  /// upcoming maneuver is the last one of the leg.
  final String? nextIconName;

  /// Name of the road entered by the maneuver after the upcoming one; `null`
  /// when unnamed or when there is no such maneuver.
  final String? nextRoadName;

  const ManeuverInfo({
    required this.iconName,
    this.roadName,
    this.nextIconName,
    this.nextRoadName,
  });

  /// Builds the maneuver info from a route progress payload sent by the
  /// native side.
  factory ManeuverInfo.fromProgressJson(Map<String, dynamic> json) {
    final String? nextType = _text(json['upcomingManeuverType']);
    final String? nextModifier = _text(json['upcomingManeuverModifier']);
    final bool hasNext = nextType != null || nextModifier != null;
    return ManeuverInfo(
      iconName: ManeuverIcons.resolve(
          _text(json['currentModifierType']), _text(json['currentModifier'])),
      roadName: _text(json['upcomingStepName']),
      nextIconName:
          hasNext ? ManeuverIcons.resolve(nextType, nextModifier) : null,
      nextRoadName: _text(json['followOnStepName']),
    );
  }

  static String? _text(dynamic value) {
    if (value is! String) return null;
    final v = value.trim();
    return v.isEmpty || v == 'none' ? null : v;
  }

  @override
  bool operator ==(Object other) =>
      other is ManeuverInfo &&
      other.iconName == iconName &&
      other.roadName == roadName &&
      other.nextIconName == nextIconName &&
      other.nextRoadName == nextRoadName;

  @override
  int get hashCode => Object.hash(iconName, roadName, nextIconName, nextRoadName);

  @override
  String toString() => 'ManeuverInfo(iconName: $iconName, roadName: $roadName, '
      'nextIconName: $nextIconName, nextRoadName: $nextRoadName)';
}

/// Lets through a [ManeuverInfo] only when the upcoming maneuver changed since
/// the last one let through.
///
/// The maneuver counts as changed when the step index or any field differs,
/// so two identical maneuvers in a row still count as two, and a reroute that
/// keeps the step index but changes the next turn is still reported.
class ManeuverTracker {
  int? _stepIndex;
  ManeuverInfo? _last;

  /// Returns [info] when it describes a new maneuver, otherwise `null`.
  ManeuverInfo? update(int? stepIndex, ManeuverInfo info) {
    if (_last != null && stepIndex == _stepIndex && info == _last) return null;
    _stepIndex = stepIndex;
    _last = info;
    return info;
  }

  /// Forgets the last maneuver, so the next one is always reported.
  void reset() {
    _stepIndex = null;
    _last = null;
  }
}
