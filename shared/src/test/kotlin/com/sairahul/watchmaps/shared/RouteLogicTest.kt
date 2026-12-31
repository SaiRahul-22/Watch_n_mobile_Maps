package com.sairahul.watchmaps.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RouteLogicTest {
    private val start = LatLon(0.0, 0.0)
    private val turnPoint = LatLon(0.0, 0.005)
    private val end = LatLon(0.0, 0.01)
    private val routeLength = haversineMeters(start, end) // ~1111.95 m

    private fun route(): RouteData = RouteData(
        version = 1,
        distanceMeters = routeLength,
        durationSeconds = 800.0,
        destinationName = "End",
        destination = end,
        points = listOf(LatLon(0.0, 0.0), LatLon(0.0, 0.0025), LatLon(0.0, 0.005), LatLon(0.0, 0.0075), LatLon(0.0, 0.01)),
        steps = listOf(
            RouteStep("Start on First Street", routeLength / 2, 400.0, start, "depart", "east", "First Street", 0.0),
            RouteStep("Turn left onto Second Street", routeLength / 2, 400.0, turnPoint, "turn", "left", "Second Street", routeLength / 2),
            RouteStep("Arrive at destination", 0.0, 0.0, end, "arrive", "", "", routeLength)
        )
    )

    @Test
    fun projectionAtStartAndAlongTheRoute() {
        val route = route()
        val atStart = RouteProjector.progress(start, route)
        assertEquals(0.0, atStart.distanceFromRouteMeters, 0.01)
        assertEquals(0.0, atStart.distanceAlongRouteMeters, 0.01)
        assertEquals(routeLength, atStart.remainingMeters, 0.01)
        assertEquals(800.0, atStart.remainingSeconds, 0.01)
        assertEquals("Turn left onto Second Street", atStart.nextTurnText)
        assertEquals(routeLength / 2, atStart.nextTurnDistanceMeters!!, 0.05)

        val middle = RouteProjector.progress(LatLon(0.0, 0.0025), route)
        assertEquals(0.0, middle.distanceFromRouteMeters, 0.01)
        assertEquals(routeLength / 4, middle.distanceAlongRouteMeters, 0.05)
        assertEquals("Turn left onto Second Street", middle.nextTurnText)
        assertEquals(routeLength / 4, middle.nextTurnDistanceMeters!!, 0.05)

        val afterTurn = RouteProjector.progress(LatLon(0.0, 0.006), route)
        assertEquals("Arrive at destination", afterTurn.nextTurnText)
        assertEquals(routeLength * 0.4, afterTurn.remainingMeters, 0.1)
        assertEquals(320.0, afterTurn.remainingSeconds, 0.1)
        assertEquals(routeLength * 0.4, afterTurn.nextTurnDistanceMeters!!, 0.1)

        val atEnd = RouteProjector.progress(end, route)
        assertEquals(0.0, atEnd.remainingMeters, 0.01)
        assertEquals(0.0, atEnd.remainingSeconds, 0.01)
        assertEquals("Arrive at destination", atEnd.nextTurnText)
    }

    @Test
    fun projectionFindsDistanceFromRouteWhenOffRoute() {
        val route = route()
        // 0.0005 degrees of latitude is about 55.6 m north of the route.
        val off = RouteProjector.progress(LatLon(0.0005, 0.0025), route)
        assertTrue(abs(off.distanceFromRouteMeters - 55.6) < 0.5)
        assertEquals(routeLength / 4, off.distanceAlongRouteMeters, 0.2)
        assertEquals(0.0, off.nearestPoint.lat, 1e-6)
        assertEquals(0.0025, off.nearestPoint.lon, 1e-6)
    }

    @Test
    fun projectionSnapsToNearestEndWhenBeyondTheRoute() {
        val route = route()
        val beyond = RouteProjector.progress(LatLon(0.0, 0.02), route)
        assertTrue(beyond.distanceAlongRouteMeters >= routeLength)
        assertEquals(0.0, beyond.remainingMeters, 1e-6)
        assertEquals(end.lon, beyond.nearestPoint.lon, 1e-6)
    }

    @Test
    fun nextStepSkipsDepartureAndHandlesNoSteps() {
        val route = route()
        assertEquals("Turn left onto Second Street", RouteProjector.nextStep(0.0, route.steps)!!.instruction)
        assertEquals("Arrive at destination", RouteProjector.nextStep(0.0, listOf(route.steps[0], route.steps[2]))!!.instruction)
        assertNull(RouteProjector.nextStep(0.0, emptyList()))
        // Up to 5 metres before the maneuver it is still the next turn. Closer than that, show the one after it.
        assertEquals("Turn left onto Second Street", RouteProjector.nextStep(routeLength / 2 - 6.0, route.steps)!!.instruction)
        assertEquals("Arrive at destination", RouteProjector.nextStep(routeLength / 2 - 4.0, route.steps)!!.instruction)
    }

    @Test
    fun rerouteDeciderCoversAllCases() {
        val now = 1_000_000L
        // Not navigating.
        assertEquals(NavAction.NONE, RerouteDecider.decide(false, 500.0, 200.0, now, 0L, false))
        // Arrival wins even when off the route or while a request is in flight.
        assertEquals(NavAction.ARRIVE, RerouteDecider.decide(true, 25.0, 0.0, now, now, true))
        assertEquals(NavAction.ARRIVE, RerouteDecider.decide(true, 10.0, 500.0, now, now, true))
        // On route, or only a little off.
        assertEquals(NavAction.NONE, RerouteDecider.decide(true, 500.0, 0.0, now, 0L, false))
        assertEquals(NavAction.NONE, RerouteDecider.decide(true, 500.0, 20.0, now, 0L, false))
        // Clearly off route (more than 20 m) and cooldown passed -> re-route.
        assertEquals(NavAction.REROUTE, RerouteDecider.decide(true, 500.0, 20.1, now, 0L, false))
        // Cooldown not passed.
        assertEquals(NavAction.NONE, RerouteDecider.decide(true, 500.0, 80.0, now, now - 4_999L, false))
        assertEquals(NavAction.REROUTE, RerouteDecider.decide(true, 500.0, 80.0, now, now - 5_000L, false))
        // A request is already running.
        assertEquals(NavAction.NONE, RerouteDecider.decide(true, 500.0, 80.0, now, 0L, true))
    }

    @Test
    fun formattingIsShortForSmallScreens() {
        assertEquals("0 m", formatDistance(0.0))
        assertEquals("80 m", formatDistance(80.4))
        assertEquals("120 m", formatDistance(123.0))
        assertEquals("1.2 km", formatDistance(1234.0))
        assertEquals("12 km", formatDistance(12345.0))
        assertEquals("--", formatDistance(-1.0))
        assertEquals("--", formatDuration(Double.NaN))
        assertEquals("40 s", formatDuration(40.0))
        assertEquals("12 min", formatDuration(720.0))
        assertEquals("1 h 05 min", formatDuration(3900.0))
        assertEquals("2 h", formatDuration(7200.0))
    }

    @Test
    fun bearingPointsFromNorthClockwise() {
        assertEquals(0f, bearingDegrees(LatLon(0.0, 0.0), LatLon(1.0, 0.0)), 0.01f)
        assertEquals(90f, bearingDegrees(LatLon(0.0, 0.0), LatLon(0.0, 1.0)), 0.01f)
        assertEquals(180f, bearingDegrees(LatLon(0.0, 0.0), LatLon(-1.0, 0.0)), 0.01f)
        assertEquals(270f, bearingDegrees(LatLon(0.0, 0.0), LatLon(0.0, -1.0)), 0.01f)
        assertEquals(359f, normalizeBearing(-1.0), 0.001f)
        assertEquals(1f, normalizeBearing(361.0), 0.001f)
    }

    @Test
    fun haversineDistanceIsSane() {
        // One degree of latitude is about 111.195 km anywhere.
        assertEquals(111_195.0, haversineMeters(LatLon(0.0, 0.0), LatLon(1.0, 0.0)), 30.0)
        // One degree of longitude at 60 degrees north is half of that (cos 60 = 0.5).
        assertEquals(55_597.0, haversineMeters(LatLon(60.0, 0.0), LatLon(60.0, 1.0)), 30.0)
        assertEquals(0.0, haversineMeters(LatLon(10.0, 20.0), LatLon(10.0, 20.0)), 1e-9)
    }
}
