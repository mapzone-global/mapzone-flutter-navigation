import 'package:flutter_test/flutter_test.dart';
import 'package:mapzone_flutter_navigation/mapzone_flutter_navigation.dart';

void main() {
  test('MapZonePolylineDecoder round-trips a polyline6 geometry', () {
    const points = [LatLng(10.759164, 106.675966), LatLng(10.800956, 106.656156)];
    final encoded = MapZonePolylineDecoder.encodePolyline(points);
    final decoded = MapZonePolylineDecoder.decodePolyline(encoded, true);
    expect(decoded.length, 2);
    expect(decoded.first.latitude, closeTo(10.759164, 1e-6));
    expect(decoded.last.longitude, closeTo(106.656156, 1e-6));
  });
}
