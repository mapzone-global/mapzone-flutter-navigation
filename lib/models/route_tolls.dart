import 'event_payload.dart';

/// A toll station on a route, priced for the vehicle of the route request.
class TollStation {
  const TollStation({
    required this.id,
    required this.name,
    required this.address,
    required this.type,
    required this.price,
    required this.latitude,
    required this.longitude,
    this.distanceFromStart = 0,
  });

  final int id;
  final String name;

  /// Address or road of the station.
  final String address;

  /// `entry`, `exit` (where a closed-system toll is charged), or empty for an
  /// open station.
  final String type;

  /// Fee charged at this station, in VND.
  final int price;
  final double latitude;
  final double longitude;

  /// Distance in meters along the route from its start to this station, in
  /// the same unit as `RouteProgressEvent.distanceTraveled`: stations with
  /// `distanceFromStart` greater than `distanceTraveled` are still ahead.
  /// Approximate: it is measured on the route line.
  final double distanceFromStart;

  factory TollStation.fromJson(Map<String, dynamic> json) => TollStation(
        id: (json['id'] as num?)?.toInt() ?? 0,
        name: json['name'] as String? ?? '',
        address: json['address'] as String? ?? '',
        type: json['type'] as String? ?? '',
        price: (json['price'] as num?)?.toInt() ?? 0,
        latitude: (json['lat'] as num).toDouble(),
        longitude: (json['lng'] as num).toDouble(),
        distanceFromStart: (json['distanceFromStart'] as num?)?.toDouble() ?? 0,
      );
}

/// Toll stations and total toll cost of the route selected or being driven,
/// reported by `NavigationView.onCurrentRouteTollsChanged` when
/// `TrafficOptions.tolls` is on. All the stations of the route are listed,
/// from its start, including the ones already driven past: compare
/// [TollStation.distanceFromStart] with `RouteProgressEvent.distanceTraveled`
/// to keep the ones ahead.
class RouteTolls {
  const RouteTolls({
    required this.routeIndex,
    required this.tollCost,
    required this.tolls,
  });

  /// Index of the route in the route response (0 = the first route). Matches
  /// `DirectionRoute.routeIndex` of `NavigationView.onNewRouteSelected`.
  final int routeIndex;

  /// Total toll of [tolls], in VND.
  final int tollCost;

  /// Stations in the order they are met along the route.
  final List<TollStation> tolls;

  factory RouteTolls.fromJson(Map<String, dynamic> json) => RouteTolls(
        routeIndex: (json['routeIndex'] as num?)?.toInt() ?? 0,
        tollCost: (json['tollCost'] as num?)?.toInt() ?? 0,
        tolls: ((json['tolls'] as List?) ?? const [])
            .map((e) => TollStation.fromJson(Map<String, dynamic>.from(e)))
            .toList(),
      );

  /// Parses the `currentRouteTollsChanged` event payload (`{"route": ...}`);
  /// null when the toll stations are not known. Android sends the payload as
  /// a JSON object, iOS as a JSON string inside the event, so [data] may be
  /// encoded once or twice.
  static RouteTolls? currentFromEventData(String data) {
    final route = decodeEventData(data)['route'];
    return route == null
        ? null
        : RouteTolls.fromJson(Map<String, dynamic>.from(route as Map));
  }
}
