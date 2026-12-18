import 'dart:convert';
import 'dart:math';
import 'package:mapzone_flutter_navigation/helpers.dart';
import 'package:flutter/material.dart';
import 'package:vietmap_gl_platform_interface/vietmap_gl_platform_interface.dart';

import '../embedded/controller.dart';
import '../embedded/view.dart';
import '../models/direction_route.dart';
import '../models/events.dart';
import '../models/maneuver_info.dart';
import '../models/options.dart';
import '../models/route_event.dart';
import '../models/route_incident.dart';
import '../models/route_progress_event.dart';
import '../models/route_tolls.dart';

class NavigationView extends StatefulWidget {
  /// NavigationView is a widget that show a map with navigation
  /// it will response all events from the map and navigation
  /// and return all information about the route
  const NavigationView(
      {super.key,
    required this.mapOptions,
    required this.onMapCreated,
    this.onRouteProgressChange,
    this.onManeuverChanged,
    this.onRouteBuilding,
    this.onRouteBuilt,
    this.onRouteBuildFailed,
    this.onNavigationRunning,
    this.onArrival,
    this.onMarkerClicked,
    this.onNavigationFinished,
    this.onNavigationCancelled,
    this.onMapMove,
    this.userOffRoute,
    this.onMapMoveEnd,
    this.onMapReady,
    this.onMapRendered,
    this.onMapLongClick,
    this.onMapClick,
    this.onNewRouteSelected,
    this.onWrongWayDetected,
    this.onReceiveLogMessage,
    this.onWaypointArrival,
    this.onCurrentRouteTollsChanged,
    this.onRouteIncidentsAhead,
  });

  /// Setting navigation options for the map
  final MapOptions mapOptions;

  /// This callback will called whenever user change GPS location
  /// it will response a [RouteProgressEvent] object, which contains all information about current route
  final Function(RouteProgressEvent)? onRouteProgressChange;

  /// Called when the upcoming maneuver changes: on the first progress update of
  /// a navigation, when a turn is passed, and when a reroute or another route
  /// changes what comes next. Not called on every location update — the
  /// distance to the maneuver is [RouteProgressEvent.distanceToNextTurn].
  final Function(ManeuverInfo)? onManeuverChanged;

  /// This callback will called when map is created
  final Function(MapNavigationViewController) onMapCreated;

  /// This callback will called when the route is building
  final VoidCallback? onRouteBuilding;

  /// This callback will called when the route is built successfully and response a [DirectionRoute] object
  /// which contains all information about the route
  final Function(DirectionRoute)? onRouteBuilt;

  /// This callback will called when the route is built failed and response a message
  final Function(String?)? onRouteBuildFailed;

  /// This callback will called when the navigation is running
  final VoidCallback? onNavigationRunning;

  /// This callback will called when the user is arrival to the destination
  final VoidCallback? onArrival;

  /// This callback will called when the navigation is finished (user arrived destination)
  final VoidCallback? onNavigationFinished;

  /// This callback will called when the navigation is cancelled
  /// (user click on the cancel button on the navigation view)
  final VoidCallback? onNavigationCancelled;

  /// This callback will called when the map is start move
  final VoidCallback? onMapMove;

  /// This callback will called when the map is rendered successfully and complete show all elements of the map
  final VoidCallback? onMapRendered;

  /// This callback will called when the map is moved end
  final VoidCallback? onMapMoveEnd;

  /// This callback will called when the map is ready
  final VoidCallback? onMapReady;

  /// This callback will called when the user click on the marker and response a [int], which is the marker id
  final Function(int?)? onMarkerClicked;

  /// This callback will called when the user long click on the map and response a [LatLng] object
  /// which contains all information about the location where user long click
  final Function(LatLng?, Point?)? onMapLongClick;

  /// This callback will called when the user click on the map and response a [LatLng] object
  /// which contains all information about the location where user click
  final Function(LatLng?, Point?)? onMapClick;

  /// This callback will called when the user is off route and response a [LatLng] object
  /// which contains all information about the location where user off route
  /// (user is off route when user is not follow the route)
  final Function(LatLng?)? userOffRoute;

  /// This callback will called when the user select a new route and response a [DirectionRoute] object
  /// which contains all information about the new route. Its `routeIndex` is the
  /// position of the route in the route response, the same as
  /// `RouteTolls.routeIndex` of [onCurrentRouteTollsChanged].
  final Function(DirectionRoute)? onNewRouteSelected;

  /// This callback will called when the user is dragging the marker and response a [int], which is the marker id
  /// and a [LatLng] object, which is the location where user is dragging the marker
  // final Function(int, LatLng)? onMarkerDragging;

  /// This callback will called when the user is drag end the marker and response a [int], which is the marker id
  /// and a [LatLng] object, which is the location where user is drag end the marker
  // final Function(int, LatLng)? onMarkerDragEnd;

  /// This callback will be triggered when the user moves in the opposite direction or does not follow the direction of the route.
  final VoidCallback? onWrongWayDetected;

  /// This callback will be triggered when the user receives a log message from the native side.
  final Function(String)? onReceiveLogMessage;

  /// This callback will be triggered when the user arrives at an intermediate waypoint.
  final Function(LatLng?)? onWaypointArrival;

  /// When `TrafficOptions.tolls` is on, called with all the toll stations of
  /// the route selected on the route preview or being driven, taken from the
  /// route response: when the route is built or another route is selected,
  /// when navigation starts and after a reroute. `null` when they are no
  /// longer known: the route was cleared, navigation stopped, or the new route
  /// came without toll stations. A toll-free route is reported with an empty
  /// list. Not called while the route response has no `tolls` field.
  final Function(RouteTolls?)? onCurrentRouteTollsChanged;

  /// When `TrafficOptions.congestion` is on and
  /// `TrafficOptions.incidentAlertDistance` is set, called while navigating
  /// once the user is within that distance of an incident of the route not
  /// alerted yet. The list holds the incidents at that place (within 100 m
  /// along the route), the most important first: road closure, accident,
  /// construction, then the others. Each incident is alerted once per trip
  /// (one that shows up later at a place already alerted comes alone);
  /// what to show for each `RouteIncident.type` is up to the app. The SDK
  /// draws the incidents on the map as well.
  final Function(List<RouteIncident>)? onRouteIncidentsAhead;

  @override
  State<NavigationView> createState() => _NavigationViewState();
}

class _NavigationViewState extends State<NavigationView> {
  final ManeuverTracker _maneuverTracker = ManeuverTracker();

  @override
  void initState() {
    // assert(widget.mapOptions.apiKey != '', 'apikey is required');
    assert(widget.mapOptions.mapStyle != '', 'mapStyle is required');
    super.initState();
  }

  @override
  Widget build(BuildContext context) {
    return MapNavigationView(
        options: widget.mapOptions,
        onRouteEvent: _onEmbeddedRouteEvent,
        onCreated: (MapNavigationViewController controller) async {
          widget.onMapCreated(controller);
          controller.initialize();
        });
  }

  /// handle all events from the native side and response to the user callback function
  Future<void> _onEmbeddedRouteEvent(RouteEvent e) async {
    switch (e.eventType) {
      case MapEvent.progressChange:
        if (widget.onRouteProgressChange != null) {
          if (e.data != null) {
            var progressEvent = e.data as RouteProgressEvent;
            widget.onRouteProgressChange!(progressEvent);
          }
        }
        if (widget.onManeuverChanged != null && e.maneuver != null) {
          final stepIndex = e.data is RouteProgressEvent
              ? (e.data as RouteProgressEvent).stepIndex
              : null;
          final changed = _maneuverTracker.update(stepIndex, e.maneuver!);
          if (changed != null) widget.onManeuverChanged!(changed);
        }
        break;
      case MapEvent.routeBuilding:
        if (widget.onRouteBuilding != null) widget.onRouteBuilding!();
        break;
      case MapEvent.routeBuilt:
        if (widget.onRouteBuilt != null) {
          if (e.data != null) {
            Map<String, dynamic> map = decodeJson(data: e.data);
            var data = DirectionRoute.fromJson(map);
            widget.onRouteBuilt!(data);
          }
        }
        break;
      case MapEvent.routeBuildFailed:
        if (widget.onRouteBuildFailed != null) {
          if (e.data != null) {
            var message = jsonDecode(e.data);
            widget.onRouteBuildFailed!(message);
          }
        }
        break;
      case MapEvent.navigationRunning:
        if (widget.onNavigationRunning != null) widget.onNavigationRunning!();
        break;
      case MapEvent.onArrival:
        if (widget.onArrival != null) widget.onArrival!();
        break;
      case MapEvent.navigationFinished:
        _maneuverTracker.reset();
        if (widget.onNavigationFinished != null) widget.onNavigationFinished!();
        break;
      case MapEvent.navigationCancelled:
        _maneuverTracker.reset();
        if (widget.onNavigationCancelled != null) {
          widget.onNavigationCancelled!();
        }
        break;
      case MapEvent.milestoneEvent:
        break;
      case MapEvent.onMapClick:
        if (widget.onMapClick != null) {
          if (e.data != null) {
            var data = decodeJson(data: e.data);
            LatLng latLng = LatLng(data['latitude'], data['longitude']);
            Point point = Point(data['x']?.toDouble(), data['y']?.toDouble());
            widget.onMapClick!(latLng, point);
          }
        }
        break;
      case MapEvent.onMapLongClick:
        if (widget.onMapLongClick != null) {
          if (e.data != null) {
            var data = decodeJson(data: e.data);
            LatLng latLng = LatLng(data['latitude'], data['longitude']);
            Point point = Point(data['x']?.toDouble(), data['y']?.toDouble());
            widget.onMapLongClick!(latLng, point);
          }
        }
        break;
      case MapEvent.onMapMoveEnd:
        if (widget.onMapMoveEnd != null) widget.onMapMoveEnd!();
        break;
      case MapEvent.onMapMove:
        if (widget.onMapMove != null) widget.onMapMove!();
        break;
      case MapEvent.mapReady:
        if (widget.onMapReady != null) widget.onMapReady!();
        break;
      case MapEvent.userOffRoute:
        if (widget.userOffRoute != null) {
          if (e.data != null) {
            var data = decodeJson(data: e.data);
            var latitude = (data["latitude"] as num).toDouble();
            var longitude = (data["longitude"] as num).toDouble();
            LatLng latLng = LatLng(latitude,longitude);
            widget.userOffRoute!(latLng);
          }
        }
        break;
      case MapEvent.onMapRendered:
        if (widget.onMapRendered != null) widget.onMapRendered!();
        break;
      case MapEvent.onNewRouteSelected:
        if (widget.onNewRouteSelected != null) {
          if (e.data != null) {
            Map<String, dynamic> map = decodeJson(data: e.data);
            var data = DirectionRoute.fromJson(map);
            widget.onNewRouteSelected!(data);
          }
        }
        break;
      case MapEvent.markerClicked:
        if (widget.onMarkerClicked != null) {
          if (e.data != null) {
            var temp =
                e.data.toString().replaceAll('"', '').replaceAll("'", '"');
            var data = (jsonDecode(temp));
            widget.onMarkerClicked!(data['markerId']);
          }
        }
        break;
      case MapEvent.wrongWayDetected:
        if (widget.onWrongWayDetected != null) {
          widget.onWrongWayDetected!();
        }
        break;
      case MapEvent.logEvent:
        if (widget.onReceiveLogMessage != null) {
          if (e.data != null) {
            widget.onReceiveLogMessage!(e.data!);
          }
        }
        break;
      case MapEvent.routeIncidentsAhead:
        if (widget.onRouteIncidentsAhead != null && e.data != null) {
          final List<RouteIncident> incidents;
          try {
            incidents = RouteIncident.listFromEventData(e.data);
          } catch (error) {
            debugPrint('routeIncidentsAhead: invalid payload ($error)');
            break;
          }
          if (incidents.isNotEmpty) widget.onRouteIncidentsAhead!(incidents);
        }
        break;
      case MapEvent.currentRouteTollsChanged:
        if (widget.onCurrentRouteTollsChanged != null && e.data != null) {
          final RouteTolls? route;
          try {
            route = RouteTolls.currentFromEventData(e.data);
          } catch (error) {
            debugPrint('currentRouteTollsChanged: invalid payload ($error)');
            break;
          }
          widget.onCurrentRouteTollsChanged!(route);
        }
        break;
      case MapEvent.onWaypointArrival:
        if (widget.onWaypointArrival != null) {
          if (e.data != null) {
            var data = decodeJson(data: e.data);
            var latitude = (data["latitude"] as num).toDouble();
            var longitude = (data["longitude"] as num).toDouble();
            LatLng latLng = LatLng(latitude,longitude);
            widget.onWaypointArrival!(latLng);
          }
        }
        break;
      default:
        break;
    }
  }
}
