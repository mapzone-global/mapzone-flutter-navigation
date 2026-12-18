package vn.vietmap.navigation.core

import com.google.gson.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * Route requests the native directions client builds for directions v5, turned into
 * directions v6 requests. The v6 response keeps the v5 fields, so it is read as before.
 */
object DirectionsRequest {
    /** `annotations` every route request carries (unless the app sends its own). The SDK does not read them. */
    const val ROUTE_ANNOTATIONS = "congestion,congestion_distance,toll"

    const val ANNOTATIONS_PARAM = "annotations"

    /** `mode` every route request carries (unless the app sends its own): turn instructions for complex turns. */
    const val ROUTE_MODE = "complex_turn"

    const val MODE_PARAM = "mode"

    /** Query parameters the SDK adds to every route request; an app `queryParams` entry of the same name wins. */
    val DEFAULT_PARAMS: Map<String, String> = linkedMapOf(
        ANNOTATIONS_PARAM to ROUTE_ANNOTATIONS,
        MODE_PARAM to ROUTE_MODE,
    )

    /** URL the MapZone gateway call is sent to: [baseUrl] without its trailing "/". */
    fun gatewayTarget(baseUrl: String): String = baseUrl.toHttpUrl().toString().trimEnd('/')

    /**
     * Body of the MapZone gateway call made from the GET route URL [routeUrl] built on [baseUrl]:
     * `{"mapbox_subpath": <path after the base>, "parameters": <query parameters>}`.
     * The gateway rejects duplicate parameter names (case-insensitive), so a repeated name keeps
     * its last value (an app query param or vehicle param overrides the SDK's own).
     */
    fun gatewayBody(routeUrl: HttpUrl, baseUrl: String): String {
        val baseSegments = baseUrl.toHttpUrl().pathSegments.filter { it.isNotEmpty() }
        val segments = routeUrl.pathSegments.filter { it.isNotEmpty() }
        val subpath =
            (if (segments.take(baseSegments.size) == baseSegments) segments.drop(baseSegments.size) else segments)
                .joinToString("/")

        // Lower-cased name -> (name as sent, value); query order puts app/vehicle params last.
        val byName = LinkedHashMap<String, Pair<String, String>>()
        for (i in 0 until routeUrl.querySize) {
            val value = routeUrl.queryParameterValue(i) ?: continue
            byName[routeUrl.queryParameterName(i).lowercase()] = routeUrl.queryParameterName(i) to value
        }
        val parameters = JsonObject()
        byName.values.forEach { (name, value) -> parameters.addProperty(name, value) }
        return JsonObject().apply {
            addProperty("mapbox_subpath", subpath)
            add("parameters", parameters)
        }.toString()
    }

    /**
     * [url] with its last `directions/v5` path segment pair (the one the client appends after any base
     * path) moved to `directions/v6`, and each of [DEFAULT_PARAMS] set to the SDK's value, or removed
     * when its name is in [appParamNames] (the app then sends its own through `queryParams`, added after
     * this). The native client always sends `annotations=congestion,distance`, which this replaces.
     */
    fun toV6(url: HttpUrl, appParamNames: Set<String> = emptySet()): HttpUrl {
        val builder = url.newBuilder()
        val segments = url.pathSegments
        for (i in segments.size - 2 downTo 0) {
            if (segments[i] == "directions" && segments[i + 1] == "v5") {
                builder.setPathSegment(i + 1, "v6")
                break
            }
        }
        DEFAULT_PARAMS.forEach { (name, value) ->
            if (name in appParamNames) builder.removeAllQueryParameters(name)
            else builder.setQueryParameter(name, value)
        }
        return builder.build()
    }

    /**
     * Whether a successful (HTTP 2xx) response has no usable route: the API reports errors such as
     * `NoRoute` or `ZERO_RESULTS` with HTTP 200 and the reason in `code` / `message`.
     */
    fun isFailure(code: String?, routeCount: Int): Boolean =
        routeCount == 0 || (!code.isNullOrBlank() && code != "Ok")

    /** Text for `onRouteBuildFailed`: the server's `message`, else its `code`, else "No routes found". */
    fun failureMessage(code: String?, message: String?): String =
        message?.takeIf { it.isNotBlank() }
            ?: code?.takeIf { it.isNotBlank() && it != "Ok" }
            ?: "No routes found"
}
