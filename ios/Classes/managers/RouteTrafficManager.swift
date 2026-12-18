import Foundation

/// Calls the traffic API for the route being driven, or the route selected on the route preview
/// (`TrafficOptions.congestion`).
///
/// Each call sends one window of the route (see `RouteTrafficApi.windowEnd`) as a JSON
/// `POST {"polyline6": …}`, without blocking any thread. The API needs no authentication yet.
/// Port of the Android `RouteTrafficManager`.
final class RouteTrafficManager {
    /// Wait at most this long for each call (measured 0.1–1.7 s).
    private static let timeoutSeconds: TimeInterval = 10

    private let session: URLSession = {
        let configuration = URLSessionConfiguration.default
        configuration.timeoutIntervalForRequest = RouteTrafficManager.timeoutSeconds
        configuration.timeoutIntervalForResource = RouteTrafficManager.timeoutSeconds
        return URLSession(configuration: configuration)
    }()

    /// Calls the API for the part of `line` from vertex `fromVertex` to `toVertex`. `completion` runs on
    /// the main thread with the data of that window, or nil when the call failed, was cancelled or the
    /// response is unusable. Returns the running call, to cancel it; nil when no call was made.
    /// `purpose` ("navigation" / "preview") goes into the call's log line (`RequestLog`).
    @discardableResult
    func fetch(url: String, line: [GeoPoint], cum: [Double], fromVertex: Int, toVertex: Int,
               purpose: String, completion: @escaping (TrafficUpdate?) -> Void) -> URLSessionDataTask? {
        guard let endpoint = URL(string: url),
              let body = RouteTrafficApi.requestBody(line: line, fromVertex: fromVertex, toVertex: toVertex) else {
            NSLog("[VietMapNav] Traffic API url invalid: %@", url)
            completion(nil)
            return nil
        }
        var request = URLRequest(url: endpoint, timeoutInterval: RouteTrafficManager.timeoutSeconds)
        request.httpMethod = "POST"
        request.httpBody = body
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        let number = RequestLog.traffic("\(purpose) vertices \(fromVertex)..\(toVertex)/\(line.count - 1)",
                                       url: endpoint.absoluteString)
        let startedAt = Date()
        let task = session.dataTask(with: request) { data, response, error in
            let status = (response as? HTTPURLResponse)?.statusCode ?? 0
            var update: TrafficUpdate?
            if let data = data, (200...299).contains(status) {
                update = RouteTrafficApi.parse(data, line: line, cum: cum, fromVertex: fromVertex, toVertex: toVertex)
            }
            // Only failures are logged after the call: each call is logged when sent (RequestLog).
            let cancelled = (error as? URLError)?.code == .cancelled
            if update == nil && !cancelled {
                let reason = error != nil ? "failed" : (200...299).contains(status) ? "http \(status), unusable response" : "http \(status)"
                RequestLog.trafficFailed(number, status: reason, millis: Int(Date().timeIntervalSince(startedAt) * 1000))
            }
            DispatchQueue.main.async { completion(update) }
        }
        task.resume()
        return task
    }
}
