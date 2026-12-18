package vn.vietmap.navigation.core

import com.google.gson.JsonParser
import com.mapbox.geojson.Point
import com.mapbox.geojson.utils.PolylineUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteTrafficApiTest {

    /** Point [east] m east of the origin, on a straight west–east road. */
    private fun at(east: Double): Point =
        Point.fromLngLat(LNG + east / (111_320.0 * Math.cos(Math.toRadians(LAT))), LAT)

    /** [count] vertices [step] m apart. */
    private fun line(count: Int, step: Double = 100.0): List<Point> = (0 until count).map { at(it * step) }

    private fun response(levels: List<String>, extra: String = ""): String =
        """{"ok":true,"congestion":[${levels.joinToString { "\"$it\"" }}]$extra}"""

    @Test
    fun windowStopsBeforeTheApiLimit() {
        val route = line(400, 1_000.0)
        val cum = RouteTrafficApi.cumulativeLengths(route)
        val end = RouteTrafficApi.windowEnd(cum, 10)!!
        assertTrue(cum[end] - cum[10] <= RouteTrafficApi.MAX_WINDOW_METERS + 1)
        assertTrue(cum[end + 1] - cum[10] > RouteTrafficApi.MAX_WINDOW_METERS)
        // The rest of a short route goes in one window.
        assertEquals(399, RouteTrafficApi.windowEnd(cum, 300))
    }

    @Test
    fun noWindowAtTheEndOfTheRoute() {
        val cum = RouteTrafficApi.cumulativeLengths(line(10))
        assertNull(RouteTrafficApi.windowEnd(cum, 9))
        assertNull(RouteTrafficApi.windowEnd(cum, 8)) // 100 m left
        assertEquals(9, RouteTrafficApi.windowEnd(cum, 6)) // 300 m left
    }

    @Test
    fun requestCarriesTheWindowAsPolyline6() {
        val route = line(10)
        val body = JsonParser.parseString(RouteTrafficApi.requestBody(route, 3, 7)).asJsonObject
        val decoded = PolylineUtils.decode(body.get("polyline6").asString, 6)
        assertEquals(5, decoded.size)
        assertEquals(route[3].longitude(), decoded.first().longitude(), 1e-6)
        assertEquals(route[7].longitude(), decoded.last().longitude(), 1e-6)
    }

    @Test
    fun parsesLevelsOfTheWindow() {
        val route = line(10)
        val cum = RouteTrafficApi.cumulativeLengths(route)
        val update = RouteTrafficApi.parse(
            response(listOf("low", "closed", "jam", "heavy")), route, cum, 2, 6,
        )!!
        assertEquals(listOf("low", "severe", "unknown", "heavy"), update.congestion)
        assertTrue(update.closures.isEmpty())
    }

    @Test
    fun rejectsUnusableResponses() {
        val route = line(10)
        val cum = RouteTrafficApi.cumulativeLengths(route)
        assertNull(RouteTrafficApi.parse(response(listOf("low")), route, cum, 2, 6))
        assertNull(RouteTrafficApi.parse("""{"ok":false,"error":"max 300 km"}""", route, cum, 2, 6))
        assertNull(RouteTrafficApi.parse("not json", route, cum, 2, 6))
    }

    @Test
    fun closuresAndIncidentsAreIndexedOnTheWholeRoute() {
        val route = line(20)
        val cum = RouteTrafficApi.cumulativeLengths(route)
        val extra = ""","closures":[{"from_index":3,"to_index":6}],
            "incidents":[{"type":"construction","title":"Construction zone","text":"Road work","at_m":350,
                          "lat":10.9,"lng":106.8},
                         {"type":"road_closed","title":"Road closed","until":"Apr 2027","at_m":450,
                          "updated":"2026-12-11T21:14:56.243Z","lat":10.9,"lng":106.8}]"""
        val update = RouteTrafficApi.parse(response(List(10) { "low" }, extra), route, cum, 5, 15)!!
        val closure = update.closures.single()
        assertEquals(8, closure.fromVertex)
        assertEquals(11, closure.toVertex)
        assertEquals(800.0, closure.distanceFromStart, 1.0)
        assertEquals(300.0, closure.length, 1.0)
        assertEquals(4, closure.points.size)

        // The road_closed incident takes the closure's extent; the construction one stays a point.
        val (closed, construction) = update.incidents
        assertEquals("road_closed", closed.type)
        assertEquals(800.0, closed.distanceFromStart, 1.0)
        assertEquals(300.0, closed.length, 1.0)
        assertTrue(closed.onClosure)
        assertEquals("Apr 2027", closed.until)
        assertEquals("2026-12-11T21:14:56.243Z", closed.updated)
        assertEquals(10.9, closed.lat, 1e-9)
        assertEquals("construction", construction.type)
        assertEquals(850.0, construction.distanceFromStart, 1.0)
        assertEquals(0.0, construction.length, 1e-9)
        assertFalse(construction.onClosure)
        assertEquals("Road work", construction.text)
    }

    @Test
    fun closureWithoutIncidentGetsARoadClosedIncident() {
        val route = line(20)
        val cum = RouteTrafficApi.cumulativeLengths(route)
        val extra = ""","closures":[{"from_index":3,"to_index":6}],"incidents":[]"""
        val update = RouteTrafficApi.parse(response(List(10) { "low" }, extra), route, cum, 5, 15)!!
        val incident = update.incidents.single()
        assertEquals("road_closed", incident.type)
        assertNull(incident.title)
        assertEquals(800.0, incident.distanceFromStart, 1.0)
        assertEquals(300.0, incident.length, 1.0)
        assertTrue(incident.onClosure)
        assertEquals(route[8].longitude(), incident.lng, 1e-9)
    }

    @Test
    fun incidentsOutsideTheWindowOrWithoutPositionAreDropped() {
        val route = line(20)
        val cum = RouteTrafficApi.cumulativeLengths(route)
        val extra = ""","incidents":[{"type":"construction","at_m":-5},{"type":"construction","at_m":5000},
            {"type":"construction"},"x",{"at_m":250},{"type":"road_closed","at_m":150,"lat":null}]"""
        val update = RouteTrafficApi.parse(response(List(10) { "low" }, extra), route, cum, 5, 15)!!
        val (closed, unknown) = update.incidents
        // A road_closed incident outside any closure is a point; without a position it sits on the route.
        assertEquals("road_closed", closed.type)
        assertFalse(closed.onClosure)
        assertEquals(650.0, closed.distanceFromStart, 1.0)
        assertEquals(at(650.0).longitude(), closed.lng, 1e-7)
        assertEquals("unknown", unknown.type)
        assertEquals(750.0, unknown.distanceFromStart, 1.0)
        assertEquals(2, update.incidents.size)
    }

    @Test
    fun readsTheBackendSamples() {
        val construction = sample("incident-construction.json")
        assertEquals(listOf("low", "moderate", "severe", "severe"), construction.congestion)
        assertTrue(construction.closures.isEmpty())
        val work = construction.incidents.single()
        assertEquals("construction", work.type)
        assertEquals("Road work on Mai Chí Thọ", work.text)
        assertEquals(477.3, work.distanceFromStart, 1e-6)
        assertFalse(work.onClosure)

        val closed = sample("incident-construction-closed.json")
        val closure = closed.closures.single()
        assertEquals(4, closure.fromVertex)
        assertEquals(10, closure.toVertex)
        assertEquals(2, closed.incidents.size)
        // Both incidents are at 256 m: one alert, the road closure first, its distance at the closure start.
        val alert = RouteTrafficApi.nextIncidentAlert(closed.incidents, 0.0, 1_000.0, emptySet())!!
        assertEquals(listOf("road_closed", "construction"), alert.map { it.type })
        assertEquals(closure.distanceFromStart, alert[0].distanceFromStart, 1e-9)
        assertEquals("Closed until 2028", alert[0].until)
        assertNull(RouteTrafficApi.nextIncidentAlert(closed.incidents, 0.0, 1_000.0, alert.map { it.key }.toSet()))
    }

    @Test
    fun aClosureKeepsItsKeyAcrossCalls() {
        val route = line(30)
        val cum = RouteTrafficApi.cumulativeLengths(route)
        val levels = List(20) { "low" }
        // Window from vertex 5: closure 8..11, with its road_closed incident.
        val withIncident = RouteTrafficApi.parse(
            response(levels, ""","closures":[{"from_index":3,"to_index":6}],
                "incidents":[{"type":"road_closed","title":"Road closed","at_m":450,"lat":10.9,"lng":106.8}]"""),
            route, cum, 5, 25,
        )!!.incidents.single()
        // Next call, user inside the closure: the window starts at vertex 9, the closure is cut to 9..11
        // and comes without its incident.
        val cutAlone = RouteTrafficApi.parse(
            response(levels.take(16), ""","closures":[{"from_index":0,"to_index":2}],"incidents":[]"""),
            route, cum, 9, 25,
        )!!.incidents.single()
        assertEquals(800.0, withIncident.distanceFromStart, 1.0)
        assertEquals(900.0, cutAlone.distanceFromStart, 1.0)
        assertEquals(withIncident.key, cutAlone.key)
        assertNull(RouteTrafficApi.nextIncidentAlert(listOf(cutAlone), 950.0, 1_000.0, setOf(withIncident.key)))
    }

    @Test
    fun aNewIncidentAtAnAlertedPlaceIsSentAlone() {
        val closed = RouteIncident("road_closed", null, null, null, null, LAT, LNG, 1_000.0, 200.0, true, at(1_200.0))
        val work = RouteIncident("construction", null, null, null, null, LAT, LNG + 0.001, 1_100.0)
        val alerted = setOf(closed.key)
        assertEquals(listOf(work), RouteTrafficApi.nextIncidentAlert(listOf(closed, work), 500.0, 1_000.0, alerted))
    }

    @Test
    fun nearbyIncidentsShareOneAlertInPriorityOrder() {
        fun incident(type: String, at: Double, lng: Double = LNG + at * 1e-5) =
            RouteIncident(type, null, null, null, null, LAT, lng, at)
        val incidents = listOf(
            incident("construction", 1_000.0),
            incident("weather", 1_040.0),
            incident("accident", 1_090.0),
            incident("construction", 1_150.0), // > 100 m after the first of the cluster
            incident("road_closed", 3_000.0),
        )
        val clusters = RouteTrafficApi.incidentClusters(incidents)
        assertEquals(3, clusters.size)
        assertEquals(listOf("accident", "construction", "weather"), clusters[0].map { it.type })
        assertEquals(1_150.0, clusters[1].single().distanceFromStart, 1e-9)

        // Too far: nothing yet. Within 1 km: only the nearest cluster, even when the next one is due too.
        assertNull(RouteTrafficApi.nextIncidentAlert(incidents, -100.0, 1_000.0, emptySet()))
        val first = RouteTrafficApi.nextIncidentAlert(incidents, 500.0, 1_000.0, emptySet())!!
        assertEquals(3, first.size)
        val alerted = first.map { it.key }.toSet()
        // Once alerted, the same incidents (e.g. from the next traffic call) are not alerted again.
        val second = RouteTrafficApi.nextIncidentAlert(incidents, 500.0, 1_000.0, alerted)!!
        assertEquals(1_150.0, second.single().distanceFromStart, 1e-9)
        val again = incidents.map { it.copy(title = "refreshed") }
        assertNull(RouteTrafficApi.nextIncidentAlert(again, 600.0, 1_000.0, alerted + second.map { it.key }))
        // Incidents driven past are not alerted.
        assertEquals(3_000.0, RouteTrafficApi.nextIncidentAlert(incidents, 2_500.0, 1_000.0, emptySet())!!
            .single().distanceFromStart, 1e-9)
        assertEquals(0, RouteTrafficApi.incidentPriority("road_closed"))
        assertEquals(1, RouteTrafficApi.incidentPriority("crash"))
        assertEquals(3, RouteTrafficApi.incidentPriority("unknown"))
    }
    @Test
    fun badFieldsDropOnlyThemselves() {
        val route = line(20)
        val cum = RouteTrafficApi.cumulativeLengths(route)
        val extra = ""","closures":[{"from_index":null,"to_index":4},"x",{"from_index":1,"to_index":2}],
            "incidents":null"""
        val update = RouteTrafficApi.parse(response(List(10) { "low" }, extra), route, cum, 5, 15)!!
        assertEquals(6, update.closures.single().fromVertex)
        val noArrays = ""","closures":null,"incidents":{}"""
        val bare = RouteTrafficApi.parse(response(List(10) { "low" }, noArrays), route, cum, 5, 15)!!
        assertTrue(bare.closures.isEmpty())
    }

    @Test
    fun eventDistancesUseTheRouteDistanceUnit() {
        val incidents = listOf(
            RouteIncident("road_closed", "Road closed", "Road closure on A", null, null, LAT, LNG, 1_000.0, 200.0, true),
        )
        val reported = JsonParser.parseString(RouteTrafficApi.incidentsEventJson(incidents, 400.0, 1.05))
            .asJsonObject.getAsJsonArray("incidents").single().asJsonObject
        assertEquals("road_closed", reported.get("type").asString)
        assertEquals("Road closure on A", reported.get("text").asString)
        assertTrue(reported.get("until").isJsonNull)
        assertEquals(LAT, reported.get("lat").asDouble, 1e-9)
        assertEquals(1_050.0, reported.get("distanceFromStart").asDouble, 1e-6)
        assertEquals(630.0, reported.get("distanceAhead").asDouble, 1e-6)
        assertEquals(210.0, reported.get("length").asDouble, 1e-6)
        assertEquals(0.0, JsonParser.parseString(RouteTrafficApi.incidentsEventJson(incidents, 1_100.0))
            .asJsonObject.getAsJsonArray("incidents").single().asJsonObject.get("distanceAhead").asDouble, 1e-9)
    }

    @Test
    fun mergeKeepsTheLevelsOutsideTheWindow() {
        val update = TrafficUpdate(2, 4, listOf("heavy", "severe"), emptyList())
        val previous = listOf("low", "low", "low", "low", "moderate")
        assertEquals(
            listOf("low", "low", "heavy", "severe", "moderate"),
            RouteTrafficApi.mergeCongestion(previous, 5, update),
        )
        assertEquals(
            listOf("unknown", "unknown", "heavy", "severe", "unknown"),
            RouteTrafficApi.mergeCongestion(listOf("low"), 5, update),
        )
    }

    @Test
    fun keepsOnlyWhatIsNotDrivenPast() {
        val route = line(20)
        val closures = listOf(
            RouteClosure(2, 4, 200.0, 200.0, route.subList(2, 5)),
            RouteClosure(10, 12, 1_000.0, 200.0, route.subList(10, 13)),
        )
        assertEquals(2, RouteTrafficApi.closuresAhead(closures, 350.0).size)
        assertEquals(1, RouteTrafficApi.closuresAhead(closures, 450.0).size)
        val incidents = listOf(
            RouteIncident("road_closed", null, null, null, null, LAT, LNG, 200.0, 200.0, true),
            RouteIncident("construction", null, null, null, null, LAT, LNG, 300.0),
        )
        assertEquals(2, RouteTrafficApi.incidentsAhead(incidents, 299.0).size)
        assertEquals(listOf("road_closed"), RouteTrafficApi.incidentsAhead(incidents, 300.0).map { it.type })
        assertTrue(RouteTrafficApi.incidentsAhead(incidents, 400.0).isEmpty())
    }

    @Test
    fun geometryHelpers() {
        val route = line(5)
        val cum = RouteTrafficApi.cumulativeLengths(route)
        assertEquals(0, RouteTrafficApi.vertexAt(cum, 0.0))
        assertEquals(2, RouteTrafficApi.vertexAt(cum, 250.0))
        assertEquals(3, RouteTrafficApi.vertexAt(cum, 10_000.0))
        val mid = RouteTrafficApi.midpoint(route)
        assertEquals(at(200.0).longitude(), mid.longitude(), 1e-7)
        assertEquals(at(250.0).longitude(), RouteTrafficApi.pointAt(route, cum, 250.0).longitude(), 1e-7)
        assertEquals(at(400.0).longitude(), RouteTrafficApi.pointAt(route, cum, 9_000.0).longitude(), 1e-7)
        assertTrue(RouteTrafficApi.supportsProfile("driving-traffic"))
        assertTrue(RouteTrafficApi.supportsProfile("truck"))
        assertFalse(RouteTrafficApi.supportsProfile("walking"))
        assertFalse(RouteTrafficApi.supportsProfile("cycling"))
    }

    /**
     * Parses a backend sample of `src/test/resources/route-traffic` on a straight route whose segment
     * lengths follow the sample's `index_spans`.
     */
    private fun sample(name: String): TrafficUpdate {
        val body = javaClass.classLoader!!.getResource("route-traffic/$name")!!.readText()
        val segments = mutableListOf<Double>()
        JsonParser.parseString(body).asJsonObject.getAsJsonArray("index_spans").forEach {
            val span = it.asJsonObject
            val from = span.get("from_index").asInt
            val to = span.get("to_index").asInt
            repeat(to - from) { segments.add(span.get("distance_m").asDouble / (to - from)) }
        }
        val route = mutableListOf(at(0.0))
        segments.fold(0.0) { east, length -> (east + length).also { route.add(at(it)) } }
        val cum = RouteTrafficApi.cumulativeLengths(route)
        return RouteTrafficApi.parse(body, route, cum, 0, route.size - 1)!!
    }

    private companion object {
        const val LAT = 10.8
        const val LNG = 106.7
    }
}
