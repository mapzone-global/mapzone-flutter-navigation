import 'dart:developer';
import 'dart:io';
import 'dart:math' hide log;

import 'package:demo_plugin_example/components/custom_floating_action_button.dart';
import 'package:demo_plugin_example/components/recenter_button.dart';
import 'package:demo_plugin_example/components/route_control_buttons.dart';
import 'package:flutter_svg/flutter_svg.dart';
import 'package:geolocator/geolocator.dart';
import 'package:flutter/material.dart';
import 'dart:async';

import 'package:flutter_easyloading/flutter_easyloading.dart';
import 'package:mapzone_flutter_navigation/mapzone_flutter_navigation.dart';
import 'package:mapzone_flutter_navigation/navigation_plugin.dart';

import 'capture/capture_map_view_page.dart';
import 'capture/navigation_capture_preview.dart';
import 'components/bottom_sheet_address_info.dart';
import 'components/floating_search_bar.dart';
import 'components/voice_queue_demo.dart';
import 'data/models/vietmap_place_model.dart';
import 'data/models/vietmap_reverse_model.dart';
import 'domain/repository/vietmap_api_repositories.dart';
import 'domain/usecase/get_location_from_latlng_usecase.dart';
import 'domain/usecase/get_place_detail_usecase.dart';
import 'trace/navigation_trace_panel.dart';

/// `--dart-define=EXAMPLE_PAGE=capture` opens the HMI capture page directly.
const _startPage = String.fromEnvironment('EXAMPLE_PAGE');

void main() {
  runApp(MaterialApp(
    builder: EasyLoading.init(),
    title: 'VietMap Navigation example app',
    home: _startPage == 'capture'
        ? const _CapturePage()
        : const VietMapNavigationScreen(),
    debugShowCheckedModeBanner: false,
  ));
}

/// The capture page replaces the navigation screen instead of being pushed on
/// top of it, so only one navigation map runs while measuring.
class _CapturePage extends StatelessWidget {
  const _CapturePage({this.apiKey});

  final String? apiKey;

  @override
  Widget build(BuildContext context) {
    return CaptureMapViewPage(
      apiKey: apiKey,
      onExit: () => Navigator.of(context).pushReplacement(
          MaterialPageRoute(builder: (_) => const VietMapNavigationScreen())),
    );
  }
}

class VietMapNavigationScreen extends StatefulWidget {
  const VietMapNavigationScreen({super.key});

  @override
  State<VietMapNavigationScreen> createState() =>
      _VietMapNavigationScreenState();
}

class _VietMapNavigationScreenState extends State<VietMapNavigationScreen> {
  MapNavigationViewController? _controller;
  late MapOptions _navigationOption;
  final _vietmapNavigationPlugin = MapZoneNavigationPlugin();

  List<LatLng> waypoints = [];
  Widget instructionImage = const SizedBox.shrink();
  String guideDirection = "";
  Widget recenterButton = const SizedBox.shrink();
  RouteProgressEvent? routeProgressEvent;
  bool _isRouteBuilt = false;
  bool _isRunning = false;
  FocusNode focusNode = FocusNode();
  LatLng? userLocation = const LatLng(10.759084389388574, 106.67596449603656);
  final TextEditingController _searchController = TextEditingController();

  @override
  void initState() {
    super.initState();

    initialize();
    WidgetsBinding.instance.addPostFrameCallback((timeStamp) async {
      var permissionLocation = await Geolocator.requestPermission();
      if (permissionLocation != LocationPermission.denied &&
          permissionLocation != LocationPermission.deniedForever) {
        var positionLocation = await Geolocator.getCurrentPosition();
        userLocation =
            LatLng(positionLocation.latitude, positionLocation.longitude);
      }
    });
  }

  Future<void> initialize() async {
    if (!mounted) return;

    _navigationOption = _vietmapNavigationPlugin.getDefaultOptions();
    _navigationOption.simulateRoute = false;
    _navigationOption.traffic = const TrafficOptions(
      tolls: true,
      refreshInterval: Duration(minutes: 5),
      incidentAlertDistance: 1000,
    );
    _navigationOption.apiKey = 'YOUR_API_KEY_HERE';
    _navigationOption.mapStyle =
        "https://maps.vietmap.vn/api/maps/light/styles.json?apikey=YOUR_API_KEY_HERE";

    _vietmapNavigationPlugin.setDefaultOptions(_navigationOption);
    // Record every trip, to tune the SDK on real drives.
    await NavigationTrace.setEnabled(true);
  }

  Future<void> _resetAll() async {
    setState(() {
      _isRouteBuilt = false;
      _isRunning = false;
      routeProgressEvent = null;
    });
    waypoints.clear();
    _searchController.clear();
    await _controller?.clearRoute();
    await _controller?.removeAllMarkers();
  }

  MapOptions? options;

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      floatingActionButton: (_isRouteBuilt || _isRunning)
          ? null
          : FloatingActionButtonGroup(
              buttons: [
                if (Platform.isAndroid)
                  CustomFloatingActionButton(
                    onPressed: () => shareNavigationTraces(context),
                    icon: Icons.ios_share,
                    heroTag: "share_trace",
                    backgroundColor: const Color(0xFF607D8B),
                    tooltip: 'Chia sẻ log chuyến đi',
                  ),
                CustomFloatingActionButton(
                  onPressed: () {
                    if (waypoints.isEmpty) {
                      ScaffoldMessenger.of(context).showSnackBar(const SnackBar(
                          content: Text(
                              'Vui lòng thêm điểm dừng để xây dựng tuyến đường')));
                      return;
                    }
                    _controller
                        ?.buildRoute(waypoints: [userLocation!, ...waypoints]);
                  },
                  icon: Icons.route_outlined,
                  heroTag: "build_route",
                  backgroundColor: const Color(0xFF2196F3),
                  tooltip: 'Xây dựng tuyến đường',
                ),
                CustomFloatingActionButton(
                  onPressed: () => Navigator.of(context).pushReplacement(
                      MaterialPageRoute(
                          builder: (_) =>
                              _CapturePage(apiKey: _navigationOption.apiKey))),
                  icon: Icons.cast,
                  heroTag: "hmi_capture",
                  backgroundColor: const Color(0xFF6A1B9A),
                  tooltip: 'HMI capture',
                ),
                CustomFloatingActionButton(
                  onPressed: () async {
                    await _resetAll();
                  },
                  icon: Icons.clear_all_outlined,
                  heroTag: "clear_all",
                  backgroundColor: const Color(0xFFF44336),
                  tooltip: 'Xóa tất cả',
                ),
                CustomFloatingActionButton(
                  onPressed: () async {
                    await Geolocator.getCurrentPosition().then((position) {
                      _controller?.moveCamera(
                        latLng: LatLng(position.latitude, position.longitude),
                        zoom: 15,
                        tilt: 0,
                        bearing: 0,
                      );
                    });
                  },
                  icon: Icons.my_location,
                  heroTag: "my_location",
                  backgroundColor: Colors.green,
                  tooltip: 'Vị trí',
                ),
              ],
            ),
      body: SafeArea(
        top: false,
        child: Stack(
          children: [
            NavigationView(
              userOffRoute: (p0) {},
              onNavigationFinished: () {
                _resetAll();
              },
              onWrongWayDetected: () {
                ScaffoldMessenger.of(context).showSnackBar(
                    const SnackBar(content: Text("Bạn đã đi sai đường")));
              },
              onRouteBuildFailed: (p0) {
                EasyLoading.dismiss();
                ScaffoldMessenger.of(context)
                    .showSnackBar(SnackBar(content: Text(p0 ?? "")));
              },
              onMarkerClicked: (p0) {
                _controller?.removeMarkers([p0 ?? 0]);
              },
              mapOptions: _navigationOption,
              onNewRouteSelected: (p0) {
                log('route selected, routeIndex=${p0.routeIndex}');
                debugPrint(p0.routeIndex);
              },
              // Toll stations of the route being driven, once the traffic API sends them.
              onCurrentRouteTollsChanged: (RouteTolls? route) {
                log(route == null
                    ? 'tolls: unknown'
                    : 'tolls: ${route.tollCost} đ (${route.tolls.length} trạm)');
              },
              // Incidents 1 km ahead, the most important first.
              onRouteIncidentsAhead: (List<RouteIncident> incidents) {
                final next = incidents.first;
                const labels = {
                  'road_closed': 'Đường cấm',
                  'construction': 'Công trường',
                  'accident': 'Tai nạn',
                };
                final label = labels[next.type] ?? 'Sự cố';
                ScaffoldMessenger.of(context).showSnackBar(SnackBar(
                    content: Text('$label phía trước '
                        '${(next.distanceAhead / 1000).toStringAsFixed(1)} km'
                        '${next.length > 0 ? ', dài ${(next.length / 1000).toStringAsFixed(1)} km' : ''}'
                        '${incidents.length > 1 ? ' (+${incidents.length - 1} sự cố khác)' : ''}')));
              },
              onMapCreated: (p0) {
                _controller = p0;
              },
              onMapMove: () => _showRecenterButton(),
              onRouteBuilt: (p0) {
                _controller?.removeAllMarkers();
                setState(() {
                  EasyLoading.dismiss();
                  _isRouteBuilt = true;
                });
                debugPrint(p0.geometry);
              },
              onMapRendered: () async {},
              onMapLongClick: (LatLng? latLng, Point? point) async {
                if (_isRunning) return;
                EasyLoading.show();
                var data =
                    await GetLocationFromLatLngUseCase(VietmapApiRepositories())
                        .call(LocationPoint(
                            lat: latLng?.latitude ?? 0,
                            long: latLng?.longitude ?? 0));
                EasyLoading.dismiss();
                data.fold((l) {
                  ScaffoldMessenger.of(context).showSnackBar(
                      const SnackBar(content: Text('Có lỗi xảy ra')));
                }, (r) => _showBottomSheetInfo(r));
              },
              onMapClick: (LatLng? latLng, Point? point) async {
                if (_isRunning) return;
                if (focusNode.hasFocus) {
                  FocusScope.of(context).requestFocus(FocusNode());
                  return;
                }

                var dataQuery = await _controller?.queryRenderedFeatures(
                    point: Point(
                        point?.x.toDouble() ?? 0, point?.y.toDouble() ?? 0));
                if (dataQuery?.isNotEmpty == true) {}

                EasyLoading.show();
                var data =
                    await GetLocationFromLatLngUseCase(VietmapApiRepositories())
                        .call(LocationPoint(
                            lat: latLng?.latitude ?? 0,
                            long: latLng?.longitude ?? 0));
                EasyLoading.dismiss();
                data.fold((l) {
                  ScaffoldMessenger.of(context).showSnackBar(const SnackBar(
                      content:
                          Text('Không tìm thấy địa điểm gần vị trí bạn chọn')));
                }, (r) {
                  _showBottomSheetInfo(r);
                });
              },
              onRouteProgressChange: (RouteProgressEvent routeProgressEvent) {
                if (!_isRunning) return;
                // print('-----------ProgressChange----------');
                // print(routeProgressEvent.currentLocation?.bearing);
                // print(routeProgressEvent.currentLocation?.altitude);
                // print(routeProgressEvent.currentLocation?.accuracy);
                // print(routeProgressEvent.currentLocation?.bearing);
                // print(routeProgressEvent.currentLocation?.latitude);
                // print(routeProgressEvent.currentLocation?.longitude);
                setState(() {
                  this.routeProgressEvent = routeProgressEvent;
                });
              },
              // Fired only when the upcoming maneuver changes; the distance to it
              // comes from routeProgressEvent.distanceToNextTurn.
              onManeuverChanged: (ManeuverInfo maneuver) {
                if (!_isRunning) return;
                setState(() {
                  instructionImage = SvgPicture.asset(
                      'assets/navigation_symbol/${maneuver.iconName}.svg',
                      color: Colors.white);
                });
              },
              onArrival: () {
                ScaffoldMessenger.of(context).showSnackBar(SnackBar(
                    content: Container(
                        height: 100,
                        color: Colors.red,
                        child: const Text('Bạn đã tới đích'))));
                _controller?.finishNavigation();
                _resetAll();
              },
            ),
            Positioned(
                top: MediaQuery.of(context).viewPadding.top,
                left: 0,
                child: BannerInstructionView(
                  routeProgressEvent: routeProgressEvent,
                  instructionIcon: instructionImage,
                )),
            if (_isRunning && routeProgressEvent?.upcomingBannerText != null)
              Positioned(
                left: 8,
                top: MediaQuery.of(context).viewPadding.top + 160,
                child: Chip(
                  label:
                      Text('Sau đó: ${routeProgressEvent!.upcomingBannerText}'),
                ),
              ),
            if (_isRunning)
              Positioned(
                right: 8,
                top: MediaQuery.of(context).viewPadding.top + 160,
                child: VoiceQueueDemo(controller: _controller),
              ),
            if (_isRunning && Platform.isAndroid)
              Positioned(
                key: const ValueKey('navigation-trace-panel'),
                left: 8,
                top: MediaQuery.of(context).viewPadding.top + 216,
                child: const NavigationTracePanel(),
              ),
            // Mounted only while navigating: capture starts when navigation
            // starts and stops when it is stopped, finished or arrived. The key
            // keeps it mounted when the conditional children above it come and
            // go, which would otherwise restart the capture.
            // if (_isRunning && _controller != null)
            //   Positioned(
            //     key: const ValueKey('navigation-capture-preview'),
            //     right: 8,
            //     bottom: 112,
            //     child: NavigationCapturePreview(controller: _controller!),
            //   ),
            Positioned(
                bottom: 0,
                child: BottomActionView(
                  recenterButton: recenterButton,
                  controller: _controller,
                  onOverviewCallback: _showRecenterButton,
                  onStopNavigationCallback: _onStopNavigation,
                  routeProgressEvent: routeProgressEvent,
                )),
            _isRunning
                ? const SizedBox.shrink()
                : Positioned(
                    top: MediaQuery.of(context).viewPadding.top + 20,
                    child: FloatingSearchBar(
                      focusNode: focusNode,
                      controller: _searchController,
                      onSearchItemClick: (p0) async {
                        EasyLoading.show();
                        VietmapPlaceModel? data;
                        var res = await GetPlaceDetailUseCase(
                                VietmapApiRepositories())
                            .call(p0.refId ?? '');
                        res.fold((l) {
                          EasyLoading.dismiss();
                          return;
                        }, (r) {
                          data = r;
                        });
                        waypoints.clear();
                        var location = await Geolocator.getCurrentPosition();
                        waypoints
                            .add(LatLng(location.latitude, location.longitude));
                        if (data?.lat != null) {
                          waypoints.add(LatLng(data?.lat ?? 0, data?.lng ?? 0));
                        }
                        _controller?.buildRoute(waypoints: waypoints);
                        _searchController.clear();
                        FocusScope.of(context).unfocus();
                      },
                    )),
            _isRouteBuilt && !_isRunning
                ? Positioned(
                    bottom: 0,
                    left: 0,
                    right: 0,
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        RouteControlButtons(
                          onStartNavigation: () {
                            setState(() {
                              _isRunning = true;
                            });
                            _controller?.startNavigation();
                          },
                          onClearRoute: () async {
                            await _resetAll();
                          },
                        ),
                      ],
                    ),
                  )
                : const SizedBox.shrink(),
          ],
        ),
      ),
    );
  }

  _showRecenterButton() {
    setState(() {
      recenterButton = RecenterButton(
        onPressed: () {
          _controller?.recenter();
          setState(() {
            recenterButton = const SizedBox.shrink();
          });
        },
      );
    });
  }

  _onStopNavigation() {
    _controller?.finishNavigation();
    _resetAll();
  }

  _showBottomSheetInfo(VietmapReverseModel data) {
    showModalBottomSheet(
        isScrollControlled: true,
        context: context,
        builder: (_) => AddressInfo(
              data: data,
              addWaypoint: () async {
                waypoints.add(LatLng(
                    data.lat?.toDouble() ?? 0, data.lng?.toDouble() ?? 0));
                await _controller!.addImageMarkers([
                  NavigationMarker(
                      width: 40,
                      height: 40,
                      imagePath: 'assets/location.png',
                      latLng: LatLng(
                          data.lat?.toDouble() ?? 0, data.lng?.toDouble() ?? 0))
                ]);
                if (!mounted) return;
                Navigator.pop(context);
              },
              removeAllMarkers: () async {
                await _resetAll();
                if (!mounted) return;
                Navigator.pop(context);
              },
              buildRoute: () async {
                EasyLoading.show();
                var location = await Geolocator.getCurrentPosition();
                userLocation = LatLng(location.latitude, location.longitude);
                LatLng destination = LatLng(
                    data.lat?.toDouble() ?? 0, data.lng?.toDouble() ?? 0);
                _controller
                    ?.buildRoute(waypoints: [userLocation!, destination]);
                if (!mounted) return;
                Navigator.pop(context);
              },
              buildAndStartRoute: () async {
                EasyLoading.show();
                var location = await Geolocator.getCurrentPosition();
                userLocation = LatLng(location.latitude, location.longitude);
                LatLng destination = LatLng(
                    data.lat?.toDouble() ?? 0, data.lng?.toDouble() ?? 0);
                _controller?.buildAndStartNavigation(
                    waypoints: [userLocation!, destination],
                    profile: DrivingProfile.drivingTraffic);
                setState(() {
                  _isRunning = true;
                });
                if (!mounted) return;
                Navigator.pop(context);
              },
            ));
  }

  @override
  void dispose() {
    _searchController.dispose();
    _controller?.onDispose();
    super.dispose();
  }
}
