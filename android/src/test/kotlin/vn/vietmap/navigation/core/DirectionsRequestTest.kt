package vn.vietmap.navigation.core

import com.google.gson.JsonParser
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectionsRequestTest {

    private val v5 = ("https://maps.vietmap.vn/api/navigations/route/directions/v5/mapbox/driving-traffic/" +
        "106.67,10.81;106.76,10.87?alternatives=true&geometries=polyline6&annotations=congestion,distance" +
        "&apikey=key").toHttpUrl()

    @Test
    fun movesThePathToV6() {
        val url = DirectionsRequest.toV6(v5)
        assertEquals(
            "/api/navigations/route/directions/v6/mapbox/driving-traffic/106.67,10.81;106.76,10.87",
            url.encodedPath
        )
        assertEquals("maps.vietmap.vn", url.host)
    }

    @Test
    fun leavesAnAppSetParamToTheApp() {
        val url = DirectionsRequest.toV6(v5, appParamNames = setOf("annotations"))
        assertNull(url.queryParameter("annotations"))
        assertEquals("true", url.queryParameter("alternatives"))
        assertEquals("key", url.queryParameter("apikey"))
    }

    @Test
    fun setsTheDefaultParams() {
        val url = DirectionsRequest.toV6(v5)
        assertEquals(listOf("congestion,congestion_distance,toll"), url.queryParameterValues("annotations"))
        assertEquals(listOf("complex_turn"), url.queryParameterValues("mode"))
    }

    @Test
    fun appModeIsSentInsteadOfTheSdkOne() {
        val url = DirectionsRequest.toV6(v5, appParamNames = setOf("mode"))
            .newBuilder().addQueryParameter("mode", "simple").build()
        assertEquals(listOf("simple"), url.queryParameterValues("mode"))
        assertEquals(listOf(DirectionsRequest.ROUTE_ANNOTATIONS), url.queryParameterValues("annotations"))
    }

    @Test
    fun replacesAModeAlreadyInTheUrl() {
        val url = DirectionsRequest.toV6("${v5}&mode=old".toHttpUrl())
        assertEquals(listOf("complex_turn"), url.queryParameterValues("mode"))
    }

    @Test
    fun dropsAModeAlreadyInTheUrlWhenTheAppSendsOne() {
        val url = DirectionsRequest.toV6("${v5}&mode=old".toHttpUrl(), appParamNames = setOf("mode"))
        assertNull(url.queryParameter("mode"))
    }

    @Test
    fun leavesAV6OrOtherPathAlone() {
        val v6 = DirectionsRequest.toV6(v5)
        assertEquals(v6.encodedPath, DirectionsRequest.toV6(v6).encodedPath)
        val custom = "https://example.com/v5/route?annotations=x".toHttpUrl()
        assertEquals("/v5/route", DirectionsRequest.toV6(custom).encodedPath)
    }

    @Test
    fun keepsACustomBasePath() {
        val url = DirectionsRequest.toV6(
            "https://example.com/api/v1/directions/v5/mapbox/car/1,2;3,4".toHttpUrl()
        )
        assertEquals("/api/v1/directions/v6/mapbox/car/1,2;3,4", url.encodedPath)
    }

    @Test
    fun movesOnlyTheClientSegmentWhenTheBaseAlsoHasV5() {
        val url = DirectionsRequest.toV6(
            "https://proxy.example/directions/v5/directions/v5/mapbox/car/1,2;3,4".toHttpUrl()
        )
        assertEquals("/directions/v5/directions/v6/mapbox/car/1,2;3,4", url.encodedPath)
    }

    @Test
    fun treatsANonOkCodeOrNoRouteAsFailure() {
        assertTrue(DirectionsRequest.isFailure("NoRoute", 0))
        assertTrue(DirectionsRequest.isFailure("ZERO_RESULTS", 0))
        assertTrue(DirectionsRequest.isFailure("Ok", 0))
        assertTrue(DirectionsRequest.isFailure(null, 0))
        assertFalse(DirectionsRequest.isFailure("Ok", 2))
        assertFalse(DirectionsRequest.isFailure(null, 1))
    }

    @Test
    fun prefersTheServerMessage() {
        assertEquals(
            "Connection between locations not found",
            DirectionsRequest.failureMessage("NoRoute", "Connection between locations not found")
        )
        assertEquals("ZERO_RESULTS", DirectionsRequest.failureMessage("ZERO_RESULTS", " "))
        assertEquals("No routes found", DirectionsRequest.failureMessage("Ok", null))
        assertEquals("No routes found", DirectionsRequest.failureMessage(null, null))
    }

    private val gateway = "https://driving.map.zone/routing/api/navigations/"

    @Test
    fun gatewayBodyCarriesSubpathAndDefaultParams() {
        val v5Gateway = ("${gateway}directions/v5/mapbox/driving-traffic/106.67,10.81;106.76,10.87" +
            "?geometries=polyline6&annotations=congestion,distance&apikey=key").toHttpUrl()
        val routeUrl = DirectionsRequest.toV6(v5Gateway)
        val body = JsonParser.parseString(DirectionsRequest.gatewayBody(routeUrl, gateway)).asJsonObject

        assertEquals(
            "directions/v6/mapbox/driving-traffic/106.67,10.81;106.76,10.87",
            body.get("mapbox_subpath").asString
        )
        val parameters = body.getAsJsonObject("parameters")
        assertEquals(DirectionsRequest.ROUTE_ANNOTATIONS, parameters.get("annotations").asString)
        assertEquals(DirectionsRequest.ROUTE_MODE, parameters.get("mode").asString)
        assertEquals("polyline6", parameters.get("geometries").asString)
        assertEquals("key", parameters.get("apikey").asString)
    }

    @Test
    fun gatewayBodyKeepsTheLastOfDuplicateNames() {
        val routeUrl = ("${gateway}directions/v6/mapbox/truck/1,2;3,4?capacity=1000&Capacity=2000").toHttpUrl()
        val parameters = JsonParser.parseString(DirectionsRequest.gatewayBody(routeUrl, gateway))
            .asJsonObject.getAsJsonObject("parameters")

        assertEquals(1, parameters.size())
        assertEquals("2000", parameters.get("Capacity").asString)
    }

    @Test
    fun gatewayTargetDropsTheTrailingSlash() {
        assertEquals("https://driving.map.zone/routing/api/navigations", DirectionsRequest.gatewayTarget(gateway))
    }
}
