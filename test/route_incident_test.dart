import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:mapzone_flutter_navigation/models/events.dart';
import 'package:mapzone_flutter_navigation/models/route_event.dart';
import 'package:mapzone_flutter_navigation/models/route_incident.dart';

const _payload = {
  'incidents': [
    {
      'type': 'road_closed',
      'title': 'Road closed',
      'text': 'Road closure on Cách Mạng Tháng Tám',
      'until': 'Closed until 2028',
      'updated': '2026-12-11T21:14:56.243Z',
      'lat': 10.786375,
      'lng': 106.665516,
      'distanceFromStart': 15300.5,
      'distanceAhead': 980.0,
      'length': 243.0,
    },
    {
      'type': 'construction',
      'title': 'Construction zone',
      'text': null,
      'until': null,
      'updated': null,
      'lat': 10.786375,
      'lng': 106.665516,
      'distanceFromStart': 15430,
      'distanceAhead': 1109.5,
      'length': 0,
    },
  ],
};

void main() {
  test('parses the Android payload (JSON object in the event)', () {
    final event = RouteEvent.fromJson(
        {'eventType': 'routeIncidentsAhead', 'data': _payload});
    expect(event.eventType, MapEvent.routeIncidentsAhead);
    final incidents = RouteIncident.listFromEventData(event.data);
    expect(incidents, hasLength(2));
    final closed = incidents[0];
    expect(closed.type, 'road_closed');
    expect(closed.distanceAhead, 980);
    expect(closed.length, 243);
    expect(closed.location.latitude, closeTo(10.786375, 1e-9));
    expect(closed.location.longitude, closeTo(106.665516, 1e-9));
    expect(closed.text, 'Road closure on Cách Mạng Tháng Tám');
    expect(closed.until, 'Closed until 2028');
    expect(closed.updated, DateTime.utc(2026, 12, 11, 21, 14, 56, 243));
    final work = incidents[1];
    expect(work.type, 'construction');
    expect(work.length, 0);
    expect(work.text, isNull);
    expect(work.updated, isNull);
  });

  test('parses the iOS payload (JSON string in the event)', () {
    final event = RouteEvent.fromJson(
        {'eventType': 'routeIncidentsAhead', 'data': jsonEncode(_payload)});
    expect(RouteIncident.listFromEventData(event.data), hasLength(2));
  });

  test('a missing type is unknown', () {
    final incidents = RouteIncident.listFromEventData(
        '{"incidents":[{"lat":10,"lng":106,"distanceFromStart":1,"distanceAhead":0}]}');
    expect(incidents.single.type, 'unknown');
    expect(incidents.single.length, 0);
  });
}
