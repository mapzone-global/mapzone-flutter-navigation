import Foundation

/// Route requests the native directions client builds for directions v5, turned into
/// directions v6 requests. The v6 response keeps the v5 fields, so it is read as before.
enum DirectionsRequest {
    /// `annotations` every route request carries (unless the app sends its own). The SDK does not read them.
    static let routeAnnotations = "congestion,congestion_distance,toll"

    static let annotationsParam = "annotations"

    /// `mode` every route request carries (unless the app sends its own): turn instructions for complex turns.
    static let routeMode = "complex_turn"

    static let modeParam = "mode"

    /// Query parameters the SDK adds to every route request; an app `queryParams` entry of the same name wins.
    static let defaultParams: [(name: String, value: String)] = [
        (annotationsParam, routeAnnotations),
        (modeParam, routeMode),
    ]

    /// `url` with its last `directions/v5` path segment pair (the one the client appends after any
    /// base path) moved to `directions/v6`, and each of `defaultParams` set to the SDK's value, or
    /// removed when its name is in `appParamNames` (the app then sends its own through `queryParams`,
    /// appended after this). The native client sends `annotations=congestion,duration`, which this replaces.
    static func toV6(_ url: URL, appParamNames: Set<String> = []) -> URL {
        guard var components = URLComponents(url: url, resolvingAgainstBaseURL: true) else { return url }
        var segments = components.percentEncodedPath.components(separatedBy: "/")
        if let index = segments.indices.dropLast().last(where: { segments[$0] == "directions" && segments[$0 + 1] == "v5" }) {
            segments[index + 1] = "v6"
            components.percentEncodedPath = segments.joined(separator: "/")
        }
        var items = (components.queryItems ?? []).filter { item in !defaultParams.contains { $0.name == item.name } }
        for param in defaultParams where !appParamNames.contains(param.name) {
            items.append(URLQueryItem(name: param.name, value: param.value))
        }
        components.queryItems = items
        return components.url ?? url
    }

    /// Whether a successful (HTTP 2xx) response has no usable route: the API reports errors such
    /// as `NoRoute` or `ZERO_RESULTS` with HTTP 200 and the reason in `code` / `message`.
    static func isFailure(code: String?, routeCount: Int) -> Bool {
        if routeCount == 0 { return true }
        guard let code = code, !code.trimmingCharacters(in: .whitespaces).isEmpty else { return false }
        return code != "Ok"
    }

    /// Text for `onRouteBuildFailed`: the server's `message`, else its `code`, else "No routes found".
    static func failureMessage(code: String?, message: String?) -> String {
        if let message = message, !message.trimmingCharacters(in: .whitespaces).isEmpty { return message }
        if let code = code, !code.trimmingCharacters(in: .whitespaces).isEmpty, code != "Ok" { return code }
        return "No routes found"
    }
}
