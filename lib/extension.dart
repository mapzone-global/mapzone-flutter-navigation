import 'embedded/controller.dart';

extension ProfileExtension on DrivingProfile {
  String getValue() {
    switch (this) {
      case DrivingProfile.drivingTraffic:
        return 'driving-traffic';
      case DrivingProfile.cycling:
        return 'cycling';
      case DrivingProfile.walking:
        return 'walking';
      case DrivingProfile.motorcycle:
        return 'motorcycle';
      case DrivingProfile.truck:
        return 'truck';
      case DrivingProfile.container:
        return 'container';
    }
  }

  /// Whether this profile takes vehicle parameters (`VehicleOptions`).
  bool get usesVehicleParams =>
      this == DrivingProfile.truck || this == DrivingProfile.container;
}
