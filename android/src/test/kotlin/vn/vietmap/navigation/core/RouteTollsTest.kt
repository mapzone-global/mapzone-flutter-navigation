package vn.vietmap.navigation.core

import com.google.gson.JsonParser
import com.mapbox.geojson.Point
import com.mapbox.geojson.utils.PolylineUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

class RouteTollsTest {

    /** Point [east] m east of the origin, on a straight west–east road. */
    private fun at(east: Double): Point =
        Point.fromLngLat(LNG + east / (111_320.0 * Math.cos(Math.toRadians(LAT))), LAT)

    private fun line(count: Int, step: Double = 100.0): List<Point> = (0 until count).map { at(it * step) }

    @Test
    fun readsTheTollsOfEachRouteOfADirectionsV6Response() {
        val body = javaClass.classLoader!!.getResource("route-tolls/v6-q1-dau-giay.json")!!.readText()
        val routes = RouteTolls.parseResponse(body)!!
        assertEquals(3, routes.size)
        val first = routes[0]!!
        assertEquals(listOf(232L, 222L), first.map { it.id })
        assertEquals("Trạm Thu Phí Dầu Giây", first[1].name)
        assertEquals("exit", first[1].type)
        assertEquals(113_000L, first.sumOf { it.price })
        assertEquals(3, routes[2]!!.size)

        // Placed along the route geometry, in the order met; the total is the sum of the stations.
        val geometry = JsonParser.parseString(body).asJsonObject.getAsJsonArray("routes")[0].asJsonObject
            .get("geometry").asString
        val line = PolylineUtils.decode(geometry, 6)
        val cum = RouteTrafficApi.cumulativeLengths(line)
        val placed = RouteTolls.alongRoute(first.reversed(), line, cum)
        assertEquals(listOf(232L, 222L), placed.map { it.id })
        assertTrue(placed[0].distanceFromStart > 0 && placed[1].distanceFromStart < cum.last())
        val event = JsonParser.parseString(RouteTolls.eventJson(0, placed)).asJsonObject.getAsJsonObject("route")
        assertEquals(113_000L, event.get("tollCost").asLong)

        // Read and placed in one pass, keyed by the route geometry.
        val byGeometry = RouteTolls.byGeometry(StringReader(body))!!
        assertEquals(3, byGeometry.size)
        val ofFirst = byGeometry.getValue(geometry)
        assertEquals(placed.map { it.distanceFromStart }, ofFirst.stations.map { it.distanceFromStart })
        assertEquals(cum.last(), ofFirst.lineLength, 1e-6)
    }

    @Test
    fun routesWithoutTollsOrGeometryAreNotKeyed() {
        val line = PolylineUtils.encode(line(3), 6)
        val byGeometry = RouteTolls.byGeometry(StringReader(
            """{"routes":[{"geometry":"$line"},{"tolls":[]},{"geometry":"$line","tolls":[]}]}""",
        ))!!
        // A toll-free route is known (empty), unlike one without `tolls`.
        assertTrue(byGeometry.getValue(line).stations.isEmpty())
        assertEquals(1, byGeometry.size)
    }

    @Test
    fun aRouteWithoutTollsIsUnknownNotTollFree() {
        val routes = RouteTolls.parseResponse(
            """{"code":"Ok","waypoints":[],"routes":[{"geometry":"abc"},{"tolls":[]},{"tolls":null},"x"]}""",
        )!!
        assertNull(routes[0])
        assertTrue(routes[1]!!.isEmpty())
        assertNull(routes[2])
        assertNull(routes[3])
    }

    @Test
    fun unusableResponsesGiveNothing() {
        assertNull(RouteTolls.parseResponse("not json"))
        assertNull(RouteTolls.parseResponse("""{"code":"NoRoute"}"""))
        assertNull(RouteTolls.parseResponse("""{"routes":[{"tolls":[""")) // cut off
    }

    @Test
    fun aBadStationDropsOnlyItself() {
        val routes = RouteTolls.parseResponse(
            """{"routes":[{"tolls":[{"id":1,"lat":null,"lng":1},"x",{"id":2,"name":"B","price":"5","lat":10.8,"lng":106.7}]}]}""",
        )!!
        val station = routes[0]!!.single()
        assertEquals(2L, station.id)
        assertEquals(0L, station.price)
    }

    @Test
    fun stationsOffTheLineAreKeptAndPlacedAtTheirProjection() {
        val route = line(20)
        val cum = RouteTrafficApi.cumulativeLengths(route)
        val near = at(1_250.0)
        val off = Point.fromLngLat(at(500.0).longitude(), LAT + 0.002) // ~220 m off the road
        val placed = RouteTolls.alongRoute(
            listOf(
                TollStation(2, "B", "", "", 20_000, near.latitude(), near.longitude()),
                TollStation(3, "C", "", "", 5_000, off.latitude(), off.longitude()),
            ),
            route,
            cum,
        )
        assertEquals(listOf(3L, 2L), placed.map { it.id })
        assertEquals(500.0, placed[0].distanceFromStart, 1.0)
        assertEquals(1_250.0, placed[1].distanceFromStart, 1.0)
    }

    @Test
    fun eventCarriesTheTotalAndDistancesInTheRouteUnit() {
        val tolls = listOf(
            TollStation(1, "A", "", "", 10_000, LAT, LNG, 100.0),
            TollStation(2, "B", "", "exit", 25_000, LAT, LNG, 1_000.0),
        )
        val route = JsonParser.parseString(RouteTolls.eventJson(1, tolls, 1.05))
            .asJsonObject.getAsJsonObject("route")
        assertEquals(1, route.get("routeIndex").asInt)
        assertEquals(35_000L, route.get("tollCost").asLong)
        assertEquals(1_050.0, route.getAsJsonArray("tolls")[1].asJsonObject.get("distanceFromStart").asDouble, 1e-6)
        assertEquals("{\"route\":null}", RouteTolls.eventJson(0, null))
    }

    private companion object {
        const val LAT = 10.8
        const val LNG = 106.7
    }
}
