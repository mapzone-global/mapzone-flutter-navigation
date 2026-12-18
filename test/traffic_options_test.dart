import 'package:flutter_test/flutter_test.dart';
import 'package:mapzone_flutter_navigation/models/options.dart';
import 'package:mapzone_flutter_navigation/models/traffic_options.dart';

Map<String, dynamic> _map([TrafficOptions? traffic]) =>
    MapOptions(apiKey: 'k', mapStyle: 's', traffic: traffic).toMap();

void main() {
  test('no TrafficOptions turns traffic, tolls and alerts off', () {
    final map = _map();
    expect(map['traffic'], isFalse);
    expect(map['tolls'], isFalse);
    expect(map['incidentAlerts'], isFalse);
    expect(map.containsKey('incidentAlertDistance'), isFalse);
    expect(map.containsKey('trafficApiUrl'), isFalse);
  });

  test('defaults: congestion on, tolls and alerts off, every 5 minutes', () {
    final map = _map(const TrafficOptions());
    expect(map['traffic'], isTrue);
    expect(map['tolls'], isFalse);
    expect(map['trafficRefreshIntervalSeconds'], 300);
    expect(map['incidentAlerts'], isFalse);
    expect(map.containsKey('incidentAlertDistance'), isFalse);
  });

  test('tolls and incident alerts reach the platform', () {
    final map = _map(const TrafficOptions(
        congestion: false, tolls: true, incidentAlertDistance: 500));
    expect(map['traffic'], isFalse);
    expect(map['tolls'], isTrue);
    expect(map['incidentAlerts'], isTrue);
    expect(map['incidentAlertDistance'], 500);
  });

  test('a distance of 0 or less means no incident alerts', () {
    for (final distance in [0.0, -10.0]) {
      final map = _map(TrafficOptions(incidentAlertDistance: distance));
      expect(map['incidentAlerts'], isFalse);
      expect(map.containsKey('incidentAlertDistance'), isFalse);
    }
  });

  test('refresh interval in seconds, at least 60', () {
    expect(
        _map(const TrafficOptions(refreshInterval: Duration(minutes: 2)))[
            'trafficRefreshIntervalSeconds'],
        120);
    expect(
        _map(const TrafficOptions(refreshInterval: Duration(seconds: 10)))[
            'trafficRefreshIntervalSeconds'],
        minTrafficRefreshSeconds);
  });

  test('updatesMap turns traffic off when TrafficOptions is removed', () {
    final on = MapOptions(
        apiKey: 'k',
        mapStyle: 's',
        traffic: const TrafficOptions(tolls: true, incidentAlertDistance: 800));
    final off = MapOptions(apiKey: 'k', mapStyle: 's');
    final updates = on.updatesMap(off);
    expect(updates['traffic'], isFalse);
    expect(updates['tolls'], isFalse);
    expect(updates['incidentAlerts'], isFalse);
  });

  test('route options no longer sent', () {
    final map = _map(const TrafficOptions());
    expect(map.containsKey('routingSource'), isFalse);
    expect(map.containsKey('routeAnnotations'), isFalse);
  });
}
