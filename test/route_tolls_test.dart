import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:mapzone_flutter_navigation/models/events.dart';
import 'package:mapzone_flutter_navigation/models/route_event.dart';
import 'package:mapzone_flutter_navigation/models/route_tolls.dart';

const _route = {
  'routeIndex': 1,
  'tollCost': 124000,
  'tolls': [
    {
      'id': 523,
      'name': 'Trạm Thu Phí Cao Bồ',
      'address': 'Cao Tốc Cầu Giẽ Ninh Bình',
      'type': 'exit',
      'price': 124000,
      'lat': 20.38,
      'lng': 105.93,
      'distanceFromStart': 1234.5,
    },
    {'id': 2, 'price': 0, 'lat': 1, 'lng': 2},
  ],
};

void main() {
  test('parses the current route tolls on both platforms', () {
    final android = RouteEvent.fromJson({
      'eventType': 'currentRouteTollsChanged',
      'data': {'route': _route},
    });
    expect(android.eventType, MapEvent.currentRouteTollsChanged);
    final route = RouteTolls.currentFromEventData(android.data)!;
    expect(route.routeIndex, 1);
    expect(route.tollCost, 124000);
    expect(route.tolls.first.name, 'Trạm Thu Phí Cao Bồ');
    expect(route.tolls.first.type, 'exit');
    expect(route.tolls.first.latitude, 20.38);
    expect(route.tolls.first.distanceFromStart, 1234.5);
    expect(route.tolls.last.distanceFromStart, 0);

    final ios = RouteEvent.fromJson({
      'eventType': 'currentRouteTollsChanged',
      'data': jsonEncode({'route': _route}),
    });
    expect(RouteTolls.currentFromEventData(ios.data)!.tolls, hasLength(2));
  });

  test('unknown toll stations are null', () {
    final android = RouteEvent.fromJson({
      'eventType': 'currentRouteTollsChanged',
      'data': {'route': null},
    });
    expect(RouteTolls.currentFromEventData(android.data), isNull);
    final ios = RouteEvent.fromJson(
        {'eventType': 'currentRouteTollsChanged', 'data': '{"route":null}'});
    expect(RouteTolls.currentFromEventData(ios.data), isNull);
  });
}
