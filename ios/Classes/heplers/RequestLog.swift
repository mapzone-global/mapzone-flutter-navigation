import Foundation

/// Counts the HTTP requests the SDK sends — routes (route build, reroutes) and the traffic API — and, in
/// debug builds, prints one line just before each is sent. Every line carries both totals since the app
/// started (all map views), so the last line tells how many were sent; the line ends with the request's
/// URL. Filter the console on `[MapZoneRequest]`. Port of the Android `RequestLog`.
enum RequestLog {
    private static let lock = NSLock()
    private static var routes = 0
    private static var traffic = 0

    /// A route request about to be sent; `detail` e.g. "build driving-traffic GET", `url` the route's GET
    /// URL (via the MapZone gateway, its GET equivalent: gateway + `directions/v6/...` + parameters).
    /// Returns its number.
    @discardableResult
    static func route(_ detail: String, url: String) -> Int {
        count(kind: "route", detail: detail, url: url) { routes += 1; return routes }
    }

    /// A traffic API request about to be sent to `url`; `detail` e.g. "navigation vertices 12..523/600".
    /// Returns its number, for `trafficFailed`.
    @discardableResult
    static func traffic(_ detail: String, url: String) -> Int {
        count(kind: "traffic", detail: detail, url: url) { traffic += 1; return traffic }
    }

    /// Traffic request `number` gave nothing usable (`status`: "http 500", "failed"…).
    static func trafficFailed(_ number: Int, status: String, millis: Int) {
        #if DEBUG
        NSLog("[MapZoneRequest] traffic #%d failed: %@, %d ms", number, status, millis)
        #endif
    }

    private static func count(kind: String, detail: String, url: String, increment: () -> Int) -> Int {
        lock.lock()
        defer { lock.unlock() }
        let number = increment()
        #if DEBUG
        NSLog("[MapZoneRequest] %@ #%d %@ | total route=%d traffic=%d | %@", kind, number, detail, routes, traffic, url)
        #endif
        return number
    }
}
