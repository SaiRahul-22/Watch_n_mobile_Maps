package com.sairahul.watchmaps.shared

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {
    @Test
    fun liveStateRoundTripKeepsAllFields() {
        val state = LiveState(
            navActive = true,
            arrived = false,
            lat = 52.5163,
            lon = 13.3777,
            accuracyMeters = 6.5f,
            bearingDegrees = 91.2f,
            speedMps = 1.4f,
            locationSource = "phone",
            locationAtMs = 1_700_000_000_000L,
            destinationName = "Café Zürich 🚉",
            destinationLat = 47.3769,
            destinationLon = 8.5417,
            distanceRemainingMeters = 1234.5,
            etaSeconds = 850.0,
            nextTurnText = "Turn right onto Bahnhofstrasse",
            nextTurnDistanceMeters = 45.0,
            routeVersion = 7,
            offRoute = false,
            message = "Re-routing...",
            sentAtMs = 1_700_000_000_000L
        )
        val decoded = StateCodec.decode(StateCodec.encode(state))
        assertEquals(state, decoded)
        assertTrue("state message must stay small", StateCodec.encode(state).size < 800)
    }

    @Test
    fun liveStateRoundTripWithNullsAndDefaults() {
        val state = LiveState()
        val decoded = StateCodec.decode(StateCodec.encode(state))
        assertEquals(state, decoded)
        val empty = LiveState(lat = 1.0, lon = 2.0, routeVersion = 0)
        val decoded2 = StateCodec.decode(StateCodec.encode(empty))
        assertEquals(1.0, decoded2!!.lat!!, 0.0)
        assertEquals(2.0, decoded2.lon!!, 0.0)
        assertNull(decoded2.nextTurnText)
        assertEquals(LatLon(1.0, 2.0), decoded2.position)
    }

    @Test
    fun liveStateRejectsGarbageAndOutOfRangeCoordinates() {
        assertNull(StateCodec.decode("not json".toByteArray()))
        assertNull(StateCodec.decode(ByteArray(0)))
        val bad = JSONObject(StateCodec.toJson(LiveState()).toString()).put("lat", 123.0)
        assertNull(StateCodec.decode(bad.toString().toByteArray()))
        val badVersion = JSONObject(StateCodec.toJson(LiveState()).toString()).put("routeVersion", -1)
        assertNull(StateCodec.decode(badVersion.toString().toByteArray()))
        // Extra unknown fields from a future app version must be ignored.
        val future = JSONObject(StateCodec.toJson(LiveState(navActive = true)).toString()).put("newField", "x")
        assertEquals(true, StateCodec.decode(future.toString().toByteArray())!!.navActive)
    }

    @Test
    fun watchLocationRoundTrip() {
        val fix = WatchLocation(52.5, 13.4, accuracyMeters = 12f, bearingDegrees = 180f, speedMps = 0.7f, timeMs = 99L)
        assertEquals(fix, WatchLocationCodec.decode(WatchLocationCodec.encode(fix)))
        assertNull(WatchLocationCodec.decode("{\"lat\":200,\"lon\":0}".toByteArray()))
        assertNull(WatchLocationCodec.decode("oops".toByteArray()))
    }

    @Test
    fun routeRoundTrip() {
        val route = RouteData(
            version = 3,
            distanceMeters = 321.5,
            durationSeconds = 240.0,
            destinationName = "Café Zürich 🚉",
            destination = LatLon(48.1, 11.5),
            points = listOf(LatLon(48.0, 11.4), LatLon(48.05, 11.45), LatLon(48.1, 11.5)),
            steps = listOf(
                RouteStep("Head north on Main Street", 100.0, 80.0, LatLon(48.0, 11.4), "depart", "north", "Main Street", 0.0),
                RouteStep("Turn right onto Side Road", 221.5, 160.0, LatLon(48.05, 11.45), "turn", "right", "Side Road", 100.0),
                RouteStep("Arrive at destination", 0.0, 0.0, LatLon(48.1, 11.5), "arrive", "", "", 321.5)
            )
        )
        val bytes = RouteCodec.encode(route)
        val decoded = RouteCodec.decode(bytes)
        assertEquals(route, decoded)
        // A route must never be accepted from a malformed channel message.
        assertNull(RouteCodec.decode("{}".toByteArray()))
        assertNull(RouteCodec.decode("[]".toByteArray()))
        val onePoint = JSONObject(RouteCodec.toJson(route).toString()).put("points", org.json.JSONArray().put(org.json.JSONArray().put(1.0).put(2.0)))
        assertNull(RouteCodec.decode(onePoint.toString().toByteArray()))
    }

    @Test
    fun channelPathsAreParsedSafely() {
        val key = TileKey(16, 35203, 21505)
        val tilePath = Wire.tileChannelPath(key, 123456789L)
        assertEquals("/wm/tile/16/35203/21505/123456789", tilePath)
        assertEquals(key, Wire.parseTileChannelPath(tilePath))
        assertNull(Wire.parseTileChannelPath("/wm/tile/16/35203"))
        assertNull(Wire.parseTileChannelPath("/wm/tile/99/1/1/1"))
        assertNull(Wire.parseTileChannelPath("/wm/other/16/1/1/1"))
        assertNull(Wire.parseTileChannelPath("/wm/tile/a/b/c/1"))

        assertEquals("/wm/route/42", Wire.routeChannelPath(42))
        assertEquals(42, Wire.parseRouteChannelPath("/wm/route/42"))
        assertNull(Wire.parseRouteChannelPath("/wm/route/abc"))
        assertNull(Wire.parseRouteChannelPath("/wm/state"))
        assertNull(Wire.parseRouteChannelPath("/wm/route/"))
    }

    @Test
    fun pathConstantsAreStable() {
        // Changing these strings breaks pairing with an older watch/phone app.
        assertEquals("/wm/hello", Wire.PATH_HELLO)
        assertEquals("/wm/state", Wire.PATH_STATE)
        assertEquals("/wm/tile_request", Wire.PATH_TILE_REQUEST)
        assertEquals("/wm/request_route", Wire.PATH_ROUTE_REQUEST)
        assertEquals("/wm/watch_location", Wire.PATH_WATCH_LOCATION)
        assertEquals(1, Wire.PROTOCOL_VERSION)
        assertNotNull(Wire.parseTileChannelPath(Wire.tileChannelPath(TileKey.of(0, 0, 0), 1L)))
    }
}
