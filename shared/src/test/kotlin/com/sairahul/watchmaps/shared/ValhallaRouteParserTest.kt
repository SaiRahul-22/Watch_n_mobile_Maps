package com.sairahul.watchmaps.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ValhallaRouteParserTest {
    private val sampleJson = """
        {
          "trip": {
            "summary": {"length": 1.25, "time": 180.0},
            "legs": [
              {
                "shape": "_p~iF~ps|U_ulLnnqC_mqNvxq`@",
                "maneuvers": [
                  {"type": 1, "instruction": "Drive north on Main Street.", "length": 0.5, "time": 70.0, "begin_shape_index": 0, "street_names": ["Main Street"]},
                  {"type": 15, "instruction": "Turn left onto Side Road.", "length": 0.75, "time": 110.0, "begin_shape_index": 1, "street_names": ["Side Road"]},
                  {"type": 4, "instruction": "You have arrived at your destination.", "length": 0.0, "time": 0.0, "begin_shape_index": 2}
                ]
              }
            ]
          }
        }
    """.trimIndent()

    @Test
    fun parsesMotorbikeRouteWithManeuvers() {
        // The shape in this sample is precision 5 data, so use the decoder directly for that check.
        val points = ValhallaRouteParser.decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 5)
        assertEquals(3, points.size)
        assertEquals(38.5, points[0].lat, 1e-6)
        assertEquals(-120.2, points[0].lon, 1e-6)
        assertEquals(43.252, points[2].lat, 1e-6)
        assertEquals(-126.453, points[2].lon, 1e-6)

        val route = ValhallaRouteParser.parse(sampleJson, "Home", version = 9, profile = "bike")
        assertNotNull(route)
        route!!
        assertEquals(9, route.version)
        assertEquals(1250.0, route.distanceMeters, 0.001)
        assertEquals(180.0, route.durationSeconds, 0.001)
        assertEquals("Home", route.destinationName)
        assertEquals("bike", route.profile)
        assertEquals(3, route.steps.size)
        assertEquals("depart", route.steps[0].type)
        assertEquals("turn", route.steps[1].type)
        assertEquals("left", route.steps[1].modifier)
        assertEquals("arrive", route.steps[2].type)
        assertEquals(0.0, route.steps[0].cumulativeStartMeters, 0.001)
        assertEquals(500.0, route.steps[1].cumulativeStartMeters, 0.001)
        assertEquals("Turn left onto Side Road", route.steps[1].instruction)
        assertEquals(route, RouteCodec.decode(RouteCodec.encode(route)))
    }

    @Test
    fun rejectsBadValhallaResponses() {
        assertNull(ValhallaRouteParser.parse("", "X", 1))
        assertNull(ValhallaRouteParser.parse("{}", "X", 1))
        assertNull(ValhallaRouteParser.parse(sampleJson, "X", 0))
        assertNull(ValhallaRouteParser.parse("""{"trip":{"summary":{"length":1,"time":1},"legs":[]}}""", "X", 1))
    }

    @Test
    fun mapsManeuverTypesToGlyphs() {
        assertEquals("turn" to "right", ValhallaRouteParser.mapManeuver(10))
        assertEquals("turn" to "uturn", ValhallaRouteParser.mapManeuver(13))
        assertEquals("roundabout" to "", ValhallaRouteParser.mapManeuver(26))
        assertEquals("arrive" to "", ValhallaRouteParser.mapManeuver(4))
        assertTrue(ValhallaRouteParser.mapManeuver(99).first == "continue")
    }
}
