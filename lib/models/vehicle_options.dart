/// Vehicle parameters for the `truck` and `container` route profiles.
///
/// Names and units follow VietMap Route v4 (`capacity`, `container_feet`) so a
/// navigation route and a Route v4 route for the same vehicle are requested
/// with the same configuration. They are sent only with
/// `DrivingProfile.truck` / `DrivingProfile.container`.
class VehicleOptions {
  /// Gross vehicle weight in kilograms (`capacity`). Required for
  /// `DrivingProfile.truck`.
  final int? capacity;

  /// Container length in feet (`container_feet`), e.g. 20 or 40. Used with
  /// `DrivingProfile.container`.
  final int? containerFeet;

  const VehicleOptions({this.capacity, this.containerFeet})
      : assert(capacity == null || capacity > 0,
            'capacity must be a positive weight in kilograms'),
        assert(containerFeet == null || containerFeet > 0,
            'containerFeet must be a positive length in feet');

  /// Query parameters appended to the route request, keyed by their API names.
  Map<String, String> toQueryParams() => <String, String>{
        if (capacity != null) 'capacity': capacity.toString(),
        if (containerFeet != null) 'container_feet': containerFeet.toString(),
      };
}
