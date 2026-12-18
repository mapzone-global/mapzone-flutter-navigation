import Foundation

/// A coordinate of the traffic code. Kept free of CoreLocation so it is plain arithmetic.
struct GeoPoint: Equatable {
    let lat: Double
    let lng: Double
}

/// A closed stretch of the route (`closures`), only drawn: from vertex `fromVertex` to vertex `toVertex`
/// of the route geometry. Apps get closures as `road_closed` `RouteIncident`s.
struct RouteClosure: Equatable {
    let fromVertex: Int
    let toVertex: Int
    let distanceFromStart: Double
    let length: Double
    let points: [GeoPoint]

    var distanceToEnd: Double { distanceFromStart + length }
}

/// An incident on the route (`incidents`: road closure, construction, accident…), or a `road_closed`
/// incident the SDK makes for a closure that comes without one.
/// - `type`: the API's string as is (`road_closed`, `construction`…); `unknown` when missing.
/// - `lat` / `lng`: the API's position of the incident (the closure start for an incident the SDK made).
/// - `distanceFromStart`: distance (m) along the route geometry to where the incident starts: the closure
///   start when the incident belongs to a closure, otherwise the API's `at_m`.
/// - `length`: length (m) of the closure holding the incident; 0 for a point.
/// - `onClosure`: the incident belongs to a closure, whose mid icon stands for it (no icon of its own).
/// - `closureEnd`: end of the closure holding the incident (nil for a point), to tell the closure apart
///   across traffic calls.
struct RouteIncident {
    let type: String
    let title: String?
    let text: String?
    let until: String?
    let updated: String?
    let lat: Double
    let lng: Double
    var distanceFromStart: Double
    var length: Double = 0
    var onClosure = false
    var closureEnd: GeoPoint?

    var distanceToEnd: Double { distanceFromStart + length }

    /// Tells the same incident apart across traffic calls (the API has no id): type + position to ~10 m.
    /// An incident of a closure takes the closure end: it does not move when the closure start is cut at the
    /// window start (the user inside it), nor when the next call sends the closure with or without its
    /// `road_closed` incident.
    var key: String {
        let at = closureEnd ?? GeoPoint(lat: lat, lng: lng)
        return "\(type)@\(Int64((at.lat * 1e4).rounded())),\(Int64((at.lng * 1e4).rounded()))"
    }
}

/// The traffic API data for the part of the route from vertex `fromVertex` to `toVertex`.
/// `congestion` has one level per segment of that part; `closures` and `incidents` (the incidents made for
/// closures included, in the order met) are placed on the whole route.
struct TrafficUpdate {
    let fromVertex: Int
    let toVertex: Int
    let congestion: [String]
    let closures: [RouteClosure]
    var incidents: [RouteIncident] = []
}

/// Plain core (no networking, no map SDK) of the traffic shown while navigating.
///
/// The API takes the route geometry (`polyline6`) and returns one congestion level per segment of
/// that very geometry, the closed stretches (`closures`, vertex indices) and incidents. Each call sends
/// the route from the current position up to `maxWindowMeters` ahead (the API refuses more than 300 km).
///
/// Port of `android/.../navigation/core/RouteTrafficApi.kt`: keep the constants and the arithmetic identical.
enum RouteTrafficApi {
    /// The traffic API, through the MapZone proxy; apps cannot change it.
    static let url = "https://driving.map.zone/api/traffic/route"
    /// Longest stretch sent at once (the API limit is 300 km, with room for measurement differences).
    static let maxWindowMeters = 290_000.0
    /// No call once less than this (m) of the route is left.
    static let minWindowMeters = 300.0
    /// A `road_closed` incident within this distance (along the route) of a closure belongs to it.
    static let incidentMatchMeters = 50.0
    /// An incident before the end of the first one of a cluster plus this (m, along the route) shares its alert.
    static let incidentClusterMeters = 100.0
    /// Default of `TrafficOptions.incidentAlertDistance`: alert this many meters before an incident.
    static let defaultIncidentAlertMeters = 1000.0
    static let unknown = "unknown"
    static let roadClosed = "road_closed"
    static let construction = "construction"
    /// Names an accident may come with (not settled by the backend yet).
    static let accidentTypes: Set<String> = ["accident", "crash", "collision"]

    /// The 5 levels the SDK knows; others (e.g. `closed`) are mapped onto them.
    private static let congestionLevels: Set<String> = [unknown, "low", "moderate", "heavy", "severe"]
    private static let metersPerDegreeLat = 110_540.0
    private static let metersPerDegreeLng = 111_320.0

    /// Walking and cycling need no traffic: the API is not called.
    static func supportsProfile(_ profile: String) -> Bool {
        profile != "walking" && profile != "cycling"
    }

    /// Last vertex of the window starting at vertex `fromVertex`: the farthest one keeping the window
    /// within `maxWindowMeters` (one segment at least). Nil when less than `minWindowMeters` is left.
    static func windowEnd(cum: [Double], fromVertex: Int) -> Int? {
        guard fromVertex >= 0, fromVertex < cum.count - 1,
              let total = cum.last, total - cum[fromVertex] >= minWindowMeters else { return nil }
        var end = fromVertex + 1
        while end < cum.count - 1 && cum[end + 1] - cum[fromVertex] <= maxWindowMeters { end += 1 }
        return end
    }

    /// JSON body for the part of `line` from vertex `fromVertex` to `toVertex` (both included).
    static func requestBody(line: [GeoPoint], fromVertex: Int, toVertex: Int) -> Data? {
        let encoded = encodePolyline(Array(line[fromVertex...toVertex]), precision: 1e6)
        return try? JSONSerialization.data(withJSONObject: ["polyline6": encoded])
    }

    /// Reads the response for the window `fromVertex...toVertex` of `line`. Nil when it is unusable:
    /// `ok` false, no `congestion`, or not one level per segment sent.
    static func parse(_ data: Data, line: [GeoPoint], cum: [Double], fromVertex: Int, toVertex: Int) -> TrafficUpdate? {
        guard let root = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              (root["ok"] as? Bool) != false,
              let levels = root["congestion"] as? [Any] else { return nil }
        let segments = toVertex - fromVertex
        guard levels.count == segments else { return nil }
        let congestion = levels.map { normalizeLevel($0 as? String) }

        let closures: [RouteClosure] = objects(root["closures"]).compactMap { closure in
            guard let fromIndex = intValue(closure["from_index"]), let toIndex = intValue(closure["to_index"]) else { return nil }
            let from = fromVertex + min(max(fromIndex, 0), segments)
            let to = fromVertex + min(max(toIndex, 0), segments)
            guard to > from else { return nil }
            return RouteClosure(fromVertex: from, toVertex: to, distanceFromStart: cum[from],
                                length: cum[to] - cum[from], points: Array(line[from...to]))
        }.sorted { $0.fromVertex < $1.fromVertex }
        let incidents = incidentsOnWindow(
            parseIncidents(objects(root["incidents"]), line: line, cum: cum, fromVertex: fromVertex, toVertex: toVertex),
            closures: closures
        )
        return TrafficUpdate(fromVertex: fromVertex, toVertex: toVertex, congestion: congestion,
                             closures: closures, incidents: incidents)
    }

    /// Incidents of the window `fromVertex...toVertex`, placed on the whole route. `at_m` counts from the
    /// window start; an incident without `at_m` or outside the window is dropped, one without a position
    /// gets the point of the route at `at_m`.
    private static func parseIncidents(_ list: [[String: Any]], line: [GeoPoint], cum: [Double],
                                       fromVertex: Int, toVertex: Int) -> [RouteIncident] {
        let windowLength = cum[toVertex] - cum[fromVertex]
        return list.compactMap { o -> RouteIncident? in
            guard let at = doubleValue(o["at_m"]), at >= 0, at <= windowLength + incidentMatchMeters else { return nil }
            let along = cum[fromVertex] + min(at, windowLength)
            var lat = doubleValue(o["lat"])
            var lng = doubleValue(o["lng"])
            if lat == nil || lng == nil {
                let point = pointAt(line: line, cum: cum, alongMeters: along)
                lat = point.lat
                lng = point.lng
            }
            let type = (o["type"] as? String).flatMap { $0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : $0 }
            return RouteIncident(type: type ?? unknown, title: o["title"] as? String, text: o["text"] as? String,
                                 until: o["until"] as? String, updated: o["updated"] as? String,
                                 lat: lat!, lng: lng!, distanceFromStart: along)
        }
    }

    /// Ties each `road_closed` incident to the closure holding it (within `incidentMatchMeters`): placed at
    /// the closure start, with the closure length. A closure without any `road_closed` incident gets one
    /// (no title) at its start, so apps are still warned.
    private static func incidentsOnWindow(_ incidents: [RouteIncident], closures: [RouteClosure]) -> [RouteIncident] {
        func closure(of incident: RouteIncident) -> RouteClosure? {
            closures.first {
                incident.type == roadClosed &&
                    incident.distanceFromStart >= $0.distanceFromStart - incidentMatchMeters &&
                    incident.distanceFromStart <= $0.distanceToEnd + incidentMatchMeters
            }
        }
        let matched = incidents.map { incident -> RouteIncident in
            guard let c = closure(of: incident) else { return incident }
            var tied = incident
            tied.distanceFromStart = c.distanceFromStart
            tied.length = c.length
            tied.onClosure = true
            tied.closureEnd = c.points.last
            return tied
        }
        let made = closures.filter { c in !incidents.contains { closure(of: $0) == c } }.map { c in
            RouteIncident(type: roadClosed, title: nil, text: nil, until: nil, updated: nil,
                          lat: c.points[0].lat, lng: c.points[0].lng, distanceFromStart: c.distanceFromStart,
                          length: c.length, onClosure: true, closureEnd: c.points.last)
        }
        // Stable: incidents at the same place keep the API's order (like Kotlin's sortedBy).
        return (matched + made).enumerated().sorted {
            ($0.element.distanceFromStart, $0.offset) < ($1.element.distanceFromStart, $1.offset)
        }.map { $0.element }
    }

    /// Congestion of the whole route (`segments` segments) after `update`: the window takes the new
    /// levels, the rest keeps `previous` (`unknown` when it is missing or does not fit).
    static func mergeCongestion(previous: [String]?, segments: Int, update: TrafficUpdate) -> [String] {
        var merged = previous?.count == segments ? previous! : [String](repeating: unknown, count: segments)
        for (i, level) in update.congestion.enumerated() {
            let k = update.fromVertex + i
            if k >= 0 && k < segments { merged[k] = level }
        }
        return merged
    }

    /// Closures not driven past yet, `alongMeters` along the route.
    static func closuresAhead(_ closures: [RouteClosure], alongMeters: Double) -> [RouteClosure] {
        closures.filter { $0.distanceToEnd > alongMeters }
    }

    /// Incidents not driven past (a point: not reached yet), `alongMeters` along the route.
    static func incidentsAhead(_ incidents: [RouteIncident], alongMeters: Double) -> [RouteIncident] {
        incidents.filter { $0.distanceToEnd > alongMeters }
    }

    /// Priority of an incident type (smaller = more important): road closure, accident, construction, other.
    /// Decides which incident leads an alert and which icon stays on top where they overlap.
    static func incidentPriority(_ type: String) -> Int {
        if type == roadClosed { return 0 }
        if accidentTypes.contains(type) { return 1 }
        return type == construction ? 2 : 3
    }

    /// Groups `incidents` into clusters in the order met: an incident before the end of the cluster's first
    /// one (its closure end, or the point itself) plus `clusterMeters` along the route joins it, so incidents
    /// inside a closure go with its alert. Each cluster is sorted by `incidentPriority`, then by position.
    static func incidentClusters(_ incidents: [RouteIncident],
                                 clusterMeters: Double = incidentClusterMeters) -> [[RouteIncident]] {
        var clusters: [[RouteIncident]] = []
        let ordered = incidents.enumerated().sorted {
            ($0.element.distanceFromStart, $0.offset) < ($1.element.distanceFromStart, $1.offset)
        }.map { $0.element }
        for incident in ordered {
            if let first = clusters.last?.first, incident.distanceFromStart - first.distanceToEnd <= clusterMeters {
                clusters[clusters.count - 1].append(incident)
            } else {
                clusters.append([incident])
            }
        }
        return clusters.map { cluster in
            cluster.enumerated().sorted {
                (incidentPriority($0.element.type), $0.element.distanceFromStart, $0.offset) <
                    (incidentPriority($1.element.type), $1.element.distanceFromStart, $1.offset)
            }.map { $0.element }
        }
    }

    /// The incidents to alert now, or nil: those not in `alerted` (`RouteIncident.key`) of the nearest cluster
    /// still ahead, at most `alertMeters` from `alongMeters` (to its nearest incident), in the cluster's
    /// priority order. One cluster at a time, so nearby clusters do not alert all at once; incidents already
    /// alerted are not sent again when a new one shows up at the same place.
    static func nextIncidentAlert(_ incidents: [RouteIncident], alongMeters: Double, alertMeters: Double,
                                  alerted: Set<String>) -> [RouteIncident]? {
        for cluster in incidentClusters(incidentsAhead(incidents, alongMeters: alongMeters)) {
            let fresh = cluster.filter { !alerted.contains($0.key) }
            let nearest = cluster.map { $0.distanceFromStart }.min() ?? .greatestFiniteMagnitude
            if !fresh.isEmpty && nearest - alongMeters <= alertMeters { return fresh }
        }
        return nil
    }

    /// Payload of the `routeIncidentsAhead` event: one cluster (sorted by priority), with the distance from
    /// `alongMeters`. `scale` turns geometry meters into the route's distance unit (`route.distance /
    /// geometry length`), so apps can compare them with `RouteProgressEvent.distanceTraveled`.
    static func incidentsEventJson(_ incidents: [RouteIncident], alongMeters: Double, scale: Double = 1) -> String {
        let list: [[String: Any]] = incidents.map { i in
            [
                "type": i.type,
                "title": i.title as Any? ?? NSNull(),
                "text": i.text as Any? ?? NSNull(),
                "until": i.until as Any? ?? NSNull(),
                "updated": i.updated as Any? ?? NSNull(),
                "lat": i.lat,
                "lng": i.lng,
                "distanceFromStart": i.distanceFromStart * scale,
                "distanceAhead": max(0, i.distanceFromStart - alongMeters) * scale,
                "length": i.length * scale,
            ]
        }
        return jsonText(["incidents": list]) ?? "{\"incidents\":[]}"
    }

    /// Point halfway (by length) along `points`, where the closure icon goes.
    static func midpoint(_ points: [GeoPoint]) -> GeoPoint? {
        guard let first = points.first else { return nil }
        guard points.count >= 2 else { return first }
        let cum = cumulativeLengths(points)
        let target = cum[cum.count - 1] / 2
        var j = 0
        while j < points.count - 2 && cum[j + 1] < target { j += 1 }
        let span = cum[j + 1] - cum[j]
        let t = span == 0 ? 0 : min(1, max(0, (target - cum[j]) / span))
        let a = points[j]
        let b = points[j + 1]
        return GeoPoint(lat: a.lat + t * (b.lat - a.lat), lng: a.lng + t * (b.lng - a.lng))
    }

    /// Point of `line` `alongMeters` from its first vertex (clamped to the line).
    static func pointAt(line: [GeoPoint], cum: [Double], alongMeters: Double) -> GeoPoint {
        guard line.count >= 2 else { return line[0] }
        let j = vertexAt(cum: cum, alongMeters: alongMeters)
        let span = cum[j + 1] - cum[j]
        let t = span == 0 ? 0 : min(1, max(0, (alongMeters - cum[j]) / span))
        let a = line[j]
        let b = line[j + 1]
        return GeoPoint(lat: a.lat + t * (b.lat - a.lat), lng: a.lng + t * (b.lng - a.lng))
    }

    /// First vertex of the segment holding the point `alongMeters` from the start (clamped to `0...segments − 1`).
    static func vertexAt(cum: [Double], alongMeters: Double) -> Int {
        guard cum.count >= 2 else { return 0 }
        var k = 0
        while k < cum.count - 2 && cum[k + 1] <= alongMeters { k += 1 }
        return k
    }

    /// Segment length (m) in a local flat frame around the latitude of `a`.
    static func segmentLength(_ a: GeoPoint, _ b: GeoPoint) -> Double {
        let k = cos(radians(a.lat)) * metersPerDegreeLng
        let dx = (b.lng - a.lng) * k
        let dy = (b.lat - a.lat) * metersPerDegreeLat
        return (dx * dx + dy * dy).squareRoot()
    }

    static func cumulativeLengths(_ points: [GeoPoint]) -> [Double] {
        var cum = [Double](repeating: 0, count: points.count)
        if points.count > 1 {
            for i in 1..<points.count { cum[i] = cum[i - 1] + segmentLength(points[i - 1], points[i]) }
        }
        return cum
    }

    /// Encodes `points` as an encoded polyline (`1e6` for polyline6).
    static func encodePolyline(_ points: [GeoPoint], precision: Double) -> String {
        var result = ""
        var lastLat = 0
        var lastLng = 0
        func append(_ value: Int) {
            var v = value < 0 ? ~(value << 1) : (value << 1)
            while v >= 0x20 {
                result.unicodeScalars.append(UnicodeScalar(UInt8((0x20 | (v & 0x1f)) + 63)))
                v >>= 5
            }
            result.unicodeScalars.append(UnicodeScalar(UInt8(v + 63)))
        }
        for p in points {
            let lat = Int((p.lat * precision).rounded())
            let lng = Int((p.lng * precision).rounded())
            append(lat - lastLat)
            append(lng - lastLng)
            lastLat = lat
            lastLng = lng
        }
        return result
    }

    /// Decodes an encoded polyline (`1e6` for navigation geometry); nil when malformed.
    static func decodePolyline(_ encoded: String, precision: Double) -> [GeoPoint]? {
        let bytes = Array(encoded.utf8)
        var points: [GeoPoint] = []
        var index = 0
        var lat = 0
        var lng = 0
        func next() -> Int? {
            var result = 0
            var shift = 0
            while true {
                guard index < bytes.count else { return nil }
                let b = Int(bytes[index]) - 63
                index += 1
                guard b >= 0, shift < 64 else { return nil }
                result |= (b & 0x1f) << shift
                shift += 5
                if b < 0x20 { break }
            }
            return (result & 1) != 0 ? ~(result >> 1) : (result >> 1)
        }
        while index < bytes.count {
            guard let dLat = next(), let dLng = next() else { return nil }
            lat += dLat
            lng += dLng
            points.append(GeoPoint(lat: Double(lat) / precision, lng: Double(lng) / precision))
        }
        return points
    }

    // MARK: - Private

    private static func radians(_ degrees: Double) -> Double { degrees * .pi / 180 }

    /// Distance (m) from `p` to segment `a`–`b` and the projection parameter `t` in 0...1 (also used by
    /// `RouteTolls`).
    static func distanceToSegment(_ p: GeoPoint, _ a: GeoPoint, _ b: GeoPoint) -> (Double, Double) {
        let k = cos(radians(p.lat)) * metersPerDegreeLng
        let ax = (a.lng - p.lng) * k
        let ay = (a.lat - p.lat) * metersPerDegreeLat
        let bx = (b.lng - p.lng) * k
        let by = (b.lat - p.lat) * metersPerDegreeLat
        let dx = bx - ax
        let dy = by - ay
        let len2 = dx * dx + dy * dy
        let t = len2 == 0 ? 0 : min(1, max(0, (-ax * dx - ay * dy) / len2))
        let x = ax + t * dx
        let y = ay + t * dy
        return ((x * x + y * y).squareRoot(), t)
    }

    /// Unknown level names map onto the SDK's 5 (the iOS SDK force-unwraps level names): `closed` → `severe`.
    private static func normalizeLevel(_ level: String?) -> String {
        guard let level = level else { return unknown }
        if congestionLevels.contains(level) { return level }
        return level == "closed" ? "severe" : unknown
    }

    private static func jsonText(_ object: [String: Any]) -> String? {
        guard let data = try? JSONSerialization.data(withJSONObject: object) else { return nil }
        return String(data: data, encoding: .utf8)
    }

    /// The objects of a JSON array, skipping elements that are not objects (like the Kotlin port).
    private static func objects(_ value: Any?) -> [[String: Any]] {
        (value as? [Any] ?? []).compactMap { $0 as? [String: Any] }
    }

    private static func intValue(_ value: Any?) -> Int? { (value as? NSNumber)?.intValue }
    private static func doubleValue(_ value: Any?) -> Double? { (value as? NSNumber)?.doubleValue }
}
