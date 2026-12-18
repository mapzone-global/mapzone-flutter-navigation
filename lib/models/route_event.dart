import 'dart:convert';
import 'dart:io';

import 'events.dart';
import 'maneuver_info.dart';
import 'route_progress_event.dart';

/// Represents an event sent by the navigation service
class RouteEvent {
  MapEvent? eventType;
  dynamic data;

  /// Upcoming maneuvers carried by a [MapEvent.progressChange] event.
  ManeuverInfo? maneuver;

  RouteEvent({this.eventType, this.data, this.maneuver});

  RouteEvent.fromJson(Map<String, dynamic> json) {
    if (json['eventType'] is int) {
      eventType = MapEvent.values[json['eventType']];
    } else {
      try {
        eventType = MapEvent.values.firstWhere(
            (e) => e.toString().split(".").last == json['eventType']);
      } on StateError {
        //When the list is empty or eventType not found (Bad State: No Element)
      } catch (e) {
        // TODO handle the error
      }
    }
    try {
      var dataJson = json['data'];
      if (eventType == MapEvent.progressChange) {
        Map<String, dynamic>? progressJson;
        if (Platform.isAndroid) progressJson = dataJson;
        if (Platform.isIOS) progressJson = jsonDecode(dataJson);
        if (progressJson != null) {
          data = RouteProgressEvent.fromJson(progressJson);
          // Parsed on its own so a bad maneuver payload never drops the progress.
          try {
            maneuver = ManeuverInfo.fromProgressJson(progressJson);
          } catch (e) {
            //
          }
        }
      } else {
        data = jsonEncode(dataJson);
      }
    } catch (e) {
      //
    }
  }
}
