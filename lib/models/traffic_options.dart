import 'dart:math' as math;

/// Shortest accepted [TrafficOptions.refreshInterval], in seconds.
const int minTrafficRefreshSeconds = 60;

/// Traffic, incidents and toll stations of the route. Set it as
/// `MapOptions.traffic`; leaving `MapOptions.traffic` null turns all of it off
/// and no traffic request is made.
///
/// Congestion and incidents come from the traffic API the SDK calls while
/// navigating and on the route preview; toll stations come with the route
/// itself (the route response) and need no traffic call.
///
/// One API call serves [congestion] and incident alerts. While
/// navigating it is made when navigation starts, when the route changes
/// (reroute, another route selected, faster route) and then every
/// [refreshInterval]; each call sends the route from the current position up
/// to 290 km ahead (the API takes at most 300 km), so a long route is fetched
/// piece by piece as the trip goes on. If a call fails, the previous data is
/// kept. On the route preview it is made once for the selected route (its
/// first 290 km) when the route is built and each time another route is
/// selected, 400 ms after the last selection: a call still waiting or running
/// for the previous route is cancelled. The preview is not refreshed
/// periodically, the other routes are not fetched, and the previous route's
/// data is cleared when another route is selected, so a failed call leaves
/// none. Walking and cycling routes are not sent.
class TrafficOptions {
  /// Creates the traffic configuration. With the defaults, the route line is
  /// coloured by congestion and its incidents are drawn, refreshed every
  /// 5 minutes; toll stations and incident alerts are off.
  const TrafficOptions({
    this.congestion = true,
    this.tolls = false,
    this.refreshInterval = const Duration(minutes: 5),
    this.incidentAlertDistance,
  });

  /// Colours the route line by traffic congestion and draws the incidents of
  /// the route: closed stretches (red and white dashed line with a no-entry
  /// icon), construction, accidents and other incidents (one icon each; where
  /// they overlap, the most important one shows). Defaults to `true`.
  final bool congestion;

  /// Draws the toll stations of the route and reports them through
  /// `NavigationView.onCurrentRouteTollsChanged`, for the route selected on the
  /// route preview and the route being driven. They come with the route (the
  /// route response), so they are known as soon as the route is: no traffic
  /// API call is made for them and they are not refreshed. A toll-free route
  /// is reported with an empty list. Nothing is drawn or reported when the
  /// route response has no `tolls` field (a `baseUrl` server without them, or
  /// an `annotations` query parameter without `toll`). Works without
  /// [congestion]. Defaults to `false`.
  final bool tolls;

  /// Time between two traffic API calls while navigating. Values below
  /// 60 seconds are raised to 60 seconds. Defaults to 5 minutes, the rate at
  /// which the traffic data is updated.
  final Duration refreshInterval;

  /// How far ahead, in meters along the route, an incident of the route (road
  /// closure, construction, accident…) is alerted through
  /// `NavigationView.onRouteIncidentsAhead`. Needs [congestion]. Each incident
  /// is alerted once per trip; incidents close to each other (within 100 m
  /// along the route) come in one call, the most important first: road
  /// closure, accident, construction, then the others.
  ///
  /// Null (the default), 0 or less: no incident alerts.
  final double? incidentAlertDistance;

  /// Whether incidents are alerted ([incidentAlertDistance] above 0).
  bool get incidentAlerts => (incidentAlertDistance ?? 0) > 0;

  /// Channel representation, read by the native side as flat keys.
  Map<String, dynamic> toMap() => <String, dynamic>{
        'traffic': congestion,
        'tolls': tolls,
        'trafficRefreshIntervalSeconds':
            math.max(minTrafficRefreshSeconds, refreshInterval.inSeconds),
        'incidentAlerts': incidentAlerts,
        if (incidentAlerts) 'incidentAlertDistance': incidentAlertDistance,
      };

  /// Channel representation of a null `MapOptions.traffic`: everything off.
  static const Map<String, dynamic> offMap = <String, dynamic>{
    'traffic': false,
    'tolls': false,
    'incidentAlerts': false,
  };
}
