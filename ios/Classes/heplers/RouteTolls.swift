import Foundation

/// A toll station on a route; `price` (VND) is for the vehicle of the route request.
/// `distanceFromStart` is the distance (m) along the route geometry from its start to the station.
struct TollStation {
    let id: Int64
    let name: String
    let address: String
    let type: String
    let price: Int64
    let lat: Double
    let lng: Double
    var distanceFromStart: Double = 0
}

/// The toll stations of one route, placed on its geometry (`RouteTolls.alongRoute`). `lineLength` (m) is
/// the geometry length, to turn `distanceFromStart` into the route's distance unit
/// (`route.distance / lineLength`).
struct RouteTollStations {
    let stations: [TollStation]
    let lineLength: Double
}

/// Plain core (no networking, no map SDK) of the toll stations: read from the directions v6 response, where
/// each route (`routes[i]`) has `tolls` (same shape as Route v4: id, name, address, type, price, lat, lng)
/// when the request has `annotations=…toll`. The response gives no position along the route, so the
/// stations are placed on the route geometry.
///
/// Port of `android/.../navigation/core/RouteTolls.kt`: keep the arithmetic identical.
enum RouteTolls {
    /// The stations of one element of the response's `routes`; nil when it has no `tolls` array
    /// (unknown, not toll-free). A station without a position is dropped.
    static func parse(route: [String: Any]) -> [TollStation]? {
        guard let list = route["tolls"] as? [Any] else { return nil }
        return list.compactMap { element -> TollStation? in
            guard let t = element as? [String: Any],
                  let lat = number(t["lat"])?.doubleValue, let lng = number(t["lng"])?.doubleValue else { return nil }
            return TollStation(id: number(t["id"])?.int64Value ?? 0, name: t["name"] as? String ?? "",
                               address: t["address"] as? String ?? "", type: t["type"] as? String ?? "",
                               price: number(t["price"])?.int64Value ?? 0, lat: lat, lng: lng)
        }
    }

    /// `tolls` placed on the whole `line` (the routing engine sent them for this very route, so none is
    /// dropped for its distance to the line), with `distanceFromStart` set, in the order they are met.
    /// `cum`: cumulative lengths of `line` (`RouteTrafficApi.cumulativeLengths`).
    static func alongRoute(_ tolls: [TollStation], line: [GeoPoint], cum: [Double]) -> [TollStation] {
        guard line.count >= 2 else {
            return tolls.map { var station = $0; station.distanceFromStart = 0; return station }
        }
        return tolls.map { t -> TollStation in
            let p = GeoPoint(lat: t.lat, lng: t.lng)
            var best = Double.greatestFiniteMagnitude
            var along = 0.0
            for i in 0..<(line.count - 1) {
                let (distance, f) = RouteTrafficApi.distanceToSegment(p, line[i], line[i + 1])
                if distance < best {
                    best = distance
                    along = cum[i] + f * (cum[i + 1] - cum[i])
                }
            }
            var station = t
            station.distanceFromStart = along
            return station
        }.sorted { $0.distanceFromStart < $1.distanceFromStart }
    }

    /// `tolls` placed on `line` (the route geometry), with the geometry length; done off the main thread when
    /// the route response arrives.
    static func onRoute(_ tolls: [TollStation], line: [GeoPoint]) -> RouteTollStations {
        let cum = RouteTrafficApi.cumulativeLengths(line)
        return RouteTollStations(stations: alongRoute(tolls, line: line, cum: cum), lineLength: cum.last ?? 0)
    }

    /// Payload of the `currentRouteTollsChanged` event: the stations of a route (position `routeIndex` in
    /// its response), `route` null when unknown. `tollCost` is the sum of the stations' `price`.
    /// `scale` turns geometry meters into the route's distance unit (`route.distance / geometry length`),
    /// so apps can compare with `RouteProgressEvent.distanceTraveled`.
    static func eventJson(routeIndex: Int, tolls: [TollStation]?, scale: Double = 1) -> String {
        let route: Any = tolls.map { tolls -> [String: Any] in
            [
                "routeIndex": routeIndex,
                "tollCost": tolls.reduce(Int64(0)) { $0 + $1.price },
                "tolls": tolls.map { t -> [String: Any] in
                    ["id": t.id, "name": t.name, "address": t.address, "type": t.type,
                     "price": t.price, "lat": t.lat, "lng": t.lng, "distanceFromStart": t.distanceFromStart * scale]
                },
            ]
        } ?? NSNull()
        guard let data = try? JSONSerialization.data(withJSONObject: ["route": route]),
              let text = String(data: data, encoding: .utf8) else { return "{\"route\":null}" }
        return text
    }

    /// A JSON number (not a boolean): a broken field drops only its station or value, like the Kotlin port.
    private static func number(_ value: Any?) -> NSNumber? {
        guard let n = value as? NSNumber, CFGetTypeID(n) != CFBooleanGetTypeID() else { return nil }
        return n
    }
}
