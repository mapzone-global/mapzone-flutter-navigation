package vn.vietmap.navigation.core

import org.junit.Assert.assertEquals
import org.junit.Test

class RequestLogTest {

    @Test
    fun eachRequestIsNumberedPerKindAndTheLineCarriesBothTotals() {
        val route = RequestLog.route(debug = false, detail = "build driving-traffic GET", url = ROUTE_URL)
        val traffic = RequestLog.traffic(debug = false, detail = "preview vertices 0..10/10", url = TRAFFIC_URL)
        assertEquals(route + 1, RequestLog.route(debug = false, detail = "reroute driving-traffic GET", url = ROUTE_URL))
        assertEquals(traffic + 1, RequestLog.traffic(debug = false, detail = "navigation vertices 3..10/10", url = TRAFFIC_URL))

        assertEquals(
            "route #${route + 1} reroute driving-traffic GET | total route=${route + 1} traffic=${traffic + 1} | $ROUTE_URL",
            RequestLog.message("route", route + 1, "reroute driving-traffic GET", ROUTE_URL),
        )
    }

    private companion object {
        const val ROUTE_URL = "https://example.com/route/directions/v6/mapbox/driving-traffic/1,2;3,4.json?apikey=k"
        const val TRAFFIC_URL = "https://example.com/traffic"
    }
}
