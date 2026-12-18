import 'package:vietmap_gl_platform_interface/vietmap_gl_platform_interface.dart';

import 'event_payload.dart';

/// An incident on the route being driven (road closure, construction,
/// accident…), reported by `NavigationView.onRouteIncidentsAhead` when
/// `TrafficOptions.incidentAlertDistance` is set.
///
/// Distances are measured along the route line and scaled to the unit of
/// `RouteProgressEvent.distanceTraveled`; they are approximate.
class RouteIncident {
  const RouteIncident({
    required this.type,
    required this.location,
    required this.distanceFromStart,
    required this.distanceAhead,
    this.length = 0,
    this.title,
    this.text,
    this.until,
    this.updated,
  });

  /// The incident type exactly as sent by the traffic API, for example
  /// `road_closed` or `construction`; `unknown` when the API sends none.
  /// The SDK also reports `road_closed` for a closed stretch of the route
  /// that comes without an incident (then [title] and [text] are null).
  final String type;

  /// Where the traffic API places the incident (the start of the closed
  /// stretch for a `road_closed` incident the SDK made).
  final LatLng location;

  /// Distance in meters from the start of the route to where the incident
  /// starts on it: the start of the closed stretch for a road closure.
  /// The incident is behind the user once
  /// `RouteProgressEvent.distanceTraveled` exceeds `distanceFromStart + length`.
  final double distanceFromStart;

  /// Distance in meters from the user to the incident at the time of the
  /// alert; 0 when the user is already inside a closed stretch.
  final double distanceAhead;

  /// Length in meters of the closed stretch holding a road closure; 0 when
  /// the incident is a point.
  final double length;

  /// Title, description and end date of the incident as sent by the traffic
  /// API (currently in English), when there are some.
  final String? title;
  final String? text;
  final String? until;

  /// When the traffic data of the incident was last updated, when known.
  final DateTime? updated;

  factory RouteIncident.fromJson(Map<String, dynamic> json) => RouteIncident(
        type: json['type'] as String? ?? 'unknown',
        location: LatLng(
            (json['lat'] as num).toDouble(), (json['lng'] as num).toDouble()),
        distanceFromStart: (json['distanceFromStart'] as num?)?.toDouble() ?? 0,
        distanceAhead: (json['distanceAhead'] as num?)?.toDouble() ?? 0,
        length: (json['length'] as num?)?.toDouble() ?? 0,
        title: json['title'] as String?,
        text: json['text'] as String?,
        until: json['until'] as String?,
        updated: DateTime.tryParse(json['updated'] as String? ?? ''),
      );

  /// Parses the `routeIncidentsAhead` event payload (`{"incidents": [...]}`).
  static List<RouteIncident> listFromEventData(String data) {
    final incidents = decodeEventData(data)['incidents'] as List? ?? const [];
    return incidents
        .map((e) => RouteIncident.fromJson(Map<String, dynamic>.from(e)))
        .toList();
  }
}
