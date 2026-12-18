import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mapzone_flutter_navigation/embedded/controller.dart';
import 'package:mapzone_flutter_navigation/extension.dart';
import 'package:mapzone_flutter_navigation/models/marker.dart' show LatLng;
import 'package:mapzone_flutter_navigation/models/vehicle_options.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const channel = MethodChannel('navigation_plugin/11');
  final calls = <MethodCall>[];

  final waypoints = [
    const LatLng(10.77, 106.70),
    const LatLng(10.80, 106.75),
  ];

  setUp(() {
    calls.clear();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      calls.add(call);
      return true;
    });
  });

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null);
  });

  group('DrivingProfile', () {
    test('getValue maps truck and container to their API names', () {
      expect(DrivingProfile.truck.getValue(), 'truck');
      expect(DrivingProfile.container.getValue(), 'container');
    });

    test('getValue keeps existing profile names', () {
      expect(DrivingProfile.drivingTraffic.getValue(), 'driving-traffic');
      expect(DrivingProfile.cycling.getValue(), 'cycling');
      expect(DrivingProfile.walking.getValue(), 'walking');
      expect(DrivingProfile.motorcycle.getValue(), 'motorcycle');
    });

    test('usesVehicleParams is true only for truck and container', () {
      expect(DrivingProfile.truck.usesVehicleParams, isTrue);
      expect(DrivingProfile.container.usesVehicleParams, isTrue);
      expect(DrivingProfile.drivingTraffic.usesVehicleParams, isFalse);
      expect(DrivingProfile.cycling.usesVehicleParams, isFalse);
      expect(DrivingProfile.walking.usesVehicleParams, isFalse);
      expect(DrivingProfile.motorcycle.usesVehicleParams, isFalse);
    });
  });

  group('VehicleOptions.toQueryParams', () {
    test('includes both capacity and container_feet when set', () {
      const options = VehicleOptions(capacity: 2000, containerFeet: 40);
      expect(options.toQueryParams(), {
        'capacity': '2000',
        'container_feet': '40',
      });
    });

    test('includes only capacity when containerFeet is null', () {
      const options = VehicleOptions(capacity: 2000);
      expect(options.toQueryParams(), {'capacity': '2000'});
    });

    test('includes only container_feet when capacity is null', () {
      const options = VehicleOptions(containerFeet: 20);
      expect(options.toQueryParams(), {'container_feet': '20'});
    });

    test('returns an empty map when no fields are set', () {
      const options = VehicleOptions();
      expect(options.toQueryParams(), isEmpty);
    });

    test('rejects non-positive capacity', () {
      expect(() => VehicleOptions(capacity: 0), throwsAssertionError);
      expect(() => VehicleOptions(capacity: -1), throwsAssertionError);
    });

    test('rejects non-positive containerFeet', () {
      expect(() => VehicleOptions(containerFeet: 0), throwsAssertionError);
    });
  });

  group('MapNavigationViewController.buildRoute', () {
    test('truck with capacity sends profile and capacity vehicleParams',
        () async {
      final controller = MapNavigationViewController(11, null);
      final ok = await controller.buildRoute(
        waypoints: waypoints,
        profile: DrivingProfile.truck,
        vehicle: const VehicleOptions(capacity: 2000),
      );

      expect(ok, isTrue);
      expect(calls, hasLength(1));
      expect(calls.single.method, 'buildRoute');
      final args = calls.single.arguments as Map;
      expect(args['profile'], 'truck');
      expect(args['vehicleParams'], {'capacity': '2000'});
    });

    test('container with containerFeet sends container_feet vehicleParams',
        () async {
      final controller = MapNavigationViewController(11, null);
      await controller.buildRoute(
        waypoints: waypoints,
        profile: DrivingProfile.container,
        vehicle: const VehicleOptions(containerFeet: 40),
      );

      final args = calls.single.arguments as Map;
      expect(args['profile'], 'container');
      expect(args['vehicleParams'], {'container_feet': '40'});
    });

    test('drivingTraffic with a vehicle sends empty vehicleParams', () async {
      final controller = MapNavigationViewController(11, null);
      await controller.buildRoute(
        waypoints: waypoints,
        vehicle: const VehicleOptions(capacity: 2000, containerFeet: 40),
      );

      final args = calls.single.arguments as Map;
      expect(args['profile'], 'driving-traffic');
      expect(args['vehicleParams'], isEmpty);
    });

    test('drivingTraffic without a vehicle sends empty vehicleParams',
        () async {
      final controller = MapNavigationViewController(11, null);
      await controller.buildRoute(waypoints: waypoints);

      final args = calls.single.arguments as Map;
      expect(args['vehicleParams'], isEmpty);
    });

    test('truck without capacity fails the debug assertion', () async {
      final controller = MapNavigationViewController(11, null);
      await expectLater(
        controller.buildRoute(
          waypoints: waypoints,
          profile: DrivingProfile.truck,
          vehicle: const VehicleOptions(containerFeet: 40),
        ),
        throwsAssertionError,
      );
      expect(calls, isEmpty);
    });

    test('truck without any vehicle fails the debug assertion', () async {
      final controller = MapNavigationViewController(11, null);
      await expectLater(
        controller.buildRoute(
          waypoints: waypoints,
          profile: DrivingProfile.truck,
        ),
        throwsAssertionError,
      );
      expect(calls, isEmpty);
    });
  });

  group('MapNavigationViewController.buildAndStartNavigation', () {
    test('truck with capacity sends profile and vehicleParams', () async {
      final controller = MapNavigationViewController(11, null);
      final ok = await controller.buildAndStartNavigation(
        waypoints: waypoints,
        profile: DrivingProfile.truck,
        vehicle: const VehicleOptions(capacity: 2000),
      );

      expect(ok, isTrue);
      expect(calls.single.method, 'buildAndStartNavigation');
      final args = calls.single.arguments as Map;
      expect(args['profile'], 'truck');
      expect(args['vehicleParams'], {'capacity': '2000'});
    });

    test('non-vehicle profile sends empty vehicleParams', () async {
      final controller = MapNavigationViewController(11, null);
      await controller.buildAndStartNavigation(
        waypoints: waypoints,
        profile: DrivingProfile.walking,
        vehicle: const VehicleOptions(capacity: 2000),
      );

      final args = calls.single.arguments as Map;
      expect(args['profile'], 'walking');
      expect(args['vehicleParams'], isEmpty);
    });

    test('truck without capacity fails the debug assertion', () async {
      final controller = MapNavigationViewController(11, null);
      await expectLater(
        controller.buildAndStartNavigation(
          waypoints: waypoints,
          profile: DrivingProfile.truck,
        ),
        throwsAssertionError,
      );
      expect(calls, isEmpty);
    });
  });
}
