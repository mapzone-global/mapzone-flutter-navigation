import 'package:vietmap_gl_platform_interface/vietmap_gl_platform_interface.dart'
    show VietmapPolylineDecoder;

/// Decodes and encodes route geometries (polyline / polyline6), e.g.
/// `MapZonePolylineDecoder.decodePolyline(route.geometry!, true)`.
typedef MapZonePolylineDecoder = VietmapPolylineDecoder;
