import CoreLocation
import VietMap
import VietMapTurf
import VietMapNavigation

/// Snaps a raw GPS location onto the nearest drivable road in the rendered road
/// network — used **for display only** when the navigation engine falls back to
/// raw GPS (off-route / GPS drift). It never feeds back into route progress or
/// off-route detection.
///
/// Performance: road geometry is queried via `visibleFeatures(in:)` and cached
/// geographically. We only re-query when the GPS fix leaves the cached region or
/// the zoom changes.
class RoadSnapper {

    // MARK: - Debug snapshot

    struct DebugSnapshot {
        /// Geographic bbox corners: [NE, NW, SW, SE].
        let bboxCorners: [CLLocationCoordinate2D]
        /// All road polylines currently in cache.
        let cachedLines: [[CLLocationCoordinate2D]]
        /// Best candidate snap point (may be beyond threshold — useful for debug).
        let bestPoint: CLLocationCoordinate2D?
    }

    // MARK: - State

    private let mapViewProvider: () -> NavigationMapView?

    private var roadLayerIds: [String] = []
    private var cachedLines: [[CLLocationCoordinate2D]] = []
    private var cacheCenter: CLLocationCoordinate2D?
    private var cacheZoom: Double = .nan

    private var validRadiusM: Double {
        Constants.snapToRoadQueryRadiusM - Constants.snapToRoadRequeryMarginM
    }

    /// Latest debug data; updated on every query and snap call.
    private(set) var lastDebugSnapshot: DebugSnapshot?

    // MARK: - Init

    init(mapViewProvider: @escaping () -> NavigationMapView?) {
        self.mapViewProvider = mapViewProvider
    }

    // MARK: - Public API

    func setRoadLayerIds(_ ids: [String]) {
        roadLayerIds = ids
        invalidate()
    }

    func hasRoadLayers() -> Bool { !roadLayerIds.isEmpty }

    func invalidate() {
        cachedLines = []
        cacheCenter = nil
        cacheZoom = .nan
    }

    /// Snap [location] to the nearest drivable road.
    ///
    /// - Returns: a copy of [location] moved onto the road (course/speed preserved),
    ///   or `nil` when no road is within `Constants.maxSnapToRoadMeters` or the
    ///   road network is unavailable (caller should then keep the raw GPS).
    func snapToNearestRoad(_ location: CLLocation) -> CLLocation? {
        guard let mapView = mapViewProvider() else { return nil }
        guard !roadLayerIds.isEmpty else { return nil }

        let gps = location.coordinate
        refreshCacheIfNeeded(mapView: mapView, gps: gps)
        guard !cachedLines.isEmpty else { return nil }

        let reliableBearing = location.course >= 0 &&
            location.speed >= Constants.snapToRoadMinSpeedMps

        var bestCoord: CLLocationCoordinate2D? = nil
        var bestScoreM = Double.greatestFiniteMagnitude
        var bestDistM = Double.greatestFiniteMagnitude

        for line in cachedLines {
            guard line.count >= 2 else { continue }
            let lineString = LineString(line)
            guard let closest = lineString.closestCoordinate(to: gps) else { continue }
            let distM = closest.distance  // already meters

            var scoreM = distM
            if reliableBearing {
                let idx = closest.index
                let segBearing: Double
                if idx < line.count - 1 {
                    segBearing = line[idx].direction(to: line[idx + 1])
                } else {
                    segBearing = line[idx - 1].direction(to: line[idx])
                }
                let folded = foldedBearingDiff(location.course, segBearing)
                scoreM += Constants.snapToRoadBearingPenaltyM * (folded / 90.0)
            }

            if scoreM < bestScoreM {
                bestScoreM = scoreM
                bestDistM = distM
                bestCoord = closest.coordinate
            }
        }

        // Always record best candidate for debug overlay, even if beyond threshold.
        lastDebugSnapshot = lastDebugSnapshot.map { $0.with(bestPoint: bestCoord) }
            ?? DebugSnapshot(bboxCorners: [], cachedLines: cachedLines, bestPoint: bestCoord)

        guard let snapped = bestCoord else { return nil }
        guard bestDistM <= Constants.maxSnapToRoadMeters else { return nil }

        return CLLocation(
            coordinate: snapped,
            altitude: location.altitude,
            horizontalAccuracy: location.horizontalAccuracy,
            verticalAccuracy: location.verticalAccuracy,
            course: location.course,
            speed: location.speed,
            timestamp: location.timestamp
        )
    }

    // MARK: - Private

    private func refreshCacheIfNeeded(mapView: NavigationMapView, gps: CLLocationCoordinate2D) {
        let zoom = mapView.zoomLevel
        let zoomStale = cacheZoom.isNaN ||
            abs(zoom - cacheZoom) > Constants.snapToRoadZoomInvalidateDelta
        let outsideRegion: Bool
        if let center = cacheCenter {
            outsideRegion = gps.distance(to: center) > validRadiusM
        } else {
            outsideRegion = true
        }
        guard zoomStale || outsideRegion || cachedLines.isEmpty else { return }
        queryRoadsAround(mapView: mapView, center: gps)
        cacheCenter = gps
        cacheZoom = zoom
    }

    private func queryRoadsAround(mapView: NavigationMapView, center: CLLocationCoordinate2D) {
        let rM = Constants.snapToRoadQueryRadiusM
        let north = center.coordinate(at: rM, facing: 0)
        let south = center.coordinate(at: rM, facing: 180)
        let east  = center.coordinate(at: rM, facing: 90)
        let west  = center.coordinate(at: rM, facing: 270)

        let neScreen = mapView.convert(
            CLLocationCoordinate2D(latitude: north.latitude, longitude: east.longitude),
            toPointTo: mapView)
        let swScreen = mapView.convert(
            CLLocationCoordinate2D(latitude: south.latitude, longitude: west.longitude),
            toPointTo: mapView)

        let rect = CGRect(
            x: min(neScreen.x, swScreen.x),
            y: min(neScreen.y, swScreen.y),
            width: abs(neScreen.x - swScreen.x),
            height: abs(neScreen.y - swScreen.y)
        )

        let features = mapView.visibleFeatures(
            in: rect,
            styleLayerIdentifiers: Set(roadLayerIds)
        )

        var lines: [[CLLocationCoordinate2D]] = []
        for feature in features {
            if let polyline = feature as? MLNPolylineFeature {
                lines.append(extractCoordinates(from: polyline))
            } else if let multi = feature as? MLNMultiPolylineFeature {
                for p in multi.polylines {
                    lines.append(extractCoordinates(from: p))
                }
            }
        }
        cachedLines = lines

        let bboxCorners: [CLLocationCoordinate2D] = [
            CLLocationCoordinate2D(latitude: north.latitude, longitude: east.longitude),  // NE
            CLLocationCoordinate2D(latitude: north.latitude, longitude: west.longitude),  // NW
            CLLocationCoordinate2D(latitude: south.latitude, longitude: west.longitude),  // SW
            CLLocationCoordinate2D(latitude: south.latitude, longitude: east.longitude),  // SE
        ]
        lastDebugSnapshot = DebugSnapshot(bboxCorners: bboxCorners, cachedLines: lines, bestPoint: nil)
    }

    private func extractCoordinates(from polyline: MLNPolyline) -> [CLLocationCoordinate2D] {
        let count = Int(polyline.pointCount)
        var coords = [CLLocationCoordinate2D](repeating: CLLocationCoordinate2D(), count: count)
        polyline.getCoordinates(&coords, range: NSRange(location: 0, length: count))
        return coords
    }

    /// Shortest angular difference between two bearings, folded to [0, 90] because
    /// a road carries traffic in both directions.
    private func foldedBearingDiff(_ a: Double, _ b: Double) -> Double {
        var d = abs(a - b).truncatingRemainder(dividingBy: 360.0)
        if d > 180.0 { d = 360.0 - d }
        if d > 90.0  { d = 180.0 - d }
        return d
    }
}

// MARK: - DebugSnapshot helpers

private extension RoadSnapper.DebugSnapshot {
    func with(bestPoint: CLLocationCoordinate2D?) -> RoadSnapper.DebugSnapshot {
        RoadSnapper.DebugSnapshot(
            bboxCorners: bboxCorners,
            cachedLines: cachedLines,
            bestPoint: bestPoint
        )
    }
}
