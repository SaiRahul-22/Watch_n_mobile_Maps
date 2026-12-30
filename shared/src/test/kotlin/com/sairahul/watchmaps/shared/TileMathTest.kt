package com.sairahul.watchmaps.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TileMathTest {
    @Test
    fun knownTileKeys() {
        assertEquals(TileKey(0, 0, 0), TileMath.tileKeyFor(0.0, 0.0, 0))
        assertEquals(TileKey(1, 1, 1), TileMath.tileKeyFor(0.0, 0.0, 1))
        // Null island is at the meeting point of four tiles at zoom 1. A tiny move north-east picks tile (1,1).
        assertEquals(TileKey(1, 1, 0), TileMath.tileKeyFor(0.1, 0.1, 1))
        assertEquals(TileKey(1, 0, 1), TileMath.tileKeyFor(-0.1, -0.1, 1))
    }

    @Test
    fun worldCoordinateRoundTrip() {
        val samples = listOf(
            LatLon(52.5163, 13.3777),
            LatLon(-33.8568, 151.2153),
            LatLon(40.7128, -74.0060),
            LatLon(0.0, 179.9),
            LatLon(0.0, -179.9)
        )
        for (z in 0..18) {
            for (p in samples) {
                val x = TileMath.lonToWorldX(p.lon, z)
                val y = TileMath.latToWorldY(p.lat, z)
                val back = LatLon(TileMath.worldYToLat(y, z), TileMath.worldXToLon(x, z))
                assertEquals(p.lat, back.lat, 1e-7)
                assertEquals(p.lon, back.lon, 1e-7)
            }
        }
    }

    @Test
    fun latitudeIsClampedToMercatorRange() {
        val ws = TileMath.worldSize(5)
        assertEquals(0.0, TileMath.latToWorldY(89.0, 5), 1e-6)
        assertEquals(ws, TileMath.latToWorldY(-89.0, 5), 1e-6)
        assertEquals(TileKey(5, 0, 0), TileMath.tileKeyFor(89.0, -180.0, 5))
    }

    @Test
    fun tileKeyWrapsXAndRejectsBadValues() {
        assertEquals(TileKey(2, 0, 0), TileKey.of(2, 4, 0))
        assertEquals(TileKey(2, 3, 0), TileKey.of(2, -1, 0))
        assertEquals(TileKey(2, 1, 2), TileKey.parse("2/1/2"))
        assertNull(TileKey.parse("2/4/0"))
        assertNull(TileKey.parse("2/0/4"))
        assertNull(TileKey.parse("20/0/0"))
        assertNull(TileKey.parse("x/0/0"))
        assertNull(TileKey.parse("2/0"))
        assertNull(TileKey.parse("2/0/0/9"))
        assertTrue(runCatching { TileKey.of(1, 0, 2) }.isFailure)
    }

    @Test
    fun visibleTilesAtZoomOneCoverTheWholeWorld() {
        val placements = TileMath.visibleTiles(LatLon(0.0, 0.0), 1, 402f, 476f)
        assertEquals(4, placements.size)
        val byKey = placements.associateBy { it.key }
        assertEquals(setOf(TileKey(1, 0, 0), TileKey(1, 1, 0), TileKey(1, 0, 1), TileKey(1, 1, 1)), byKey.keys)
        // Center of the world is at (201, 238). Tile (0,0) starts 55 px left and 18 px above the center.
        assertEquals(-55f, byKey.getValue(TileKey(1, 0, 0)).left, 0.01f)
        assertEquals(-18f, byKey.getValue(TileKey(1, 0, 0)).top, 0.01f)
        assertEquals(201f, byKey.getValue(TileKey(1, 1, 0)).left, 0.01f)
        assertEquals(238f, byKey.getValue(TileKey(1, 0, 1)).top, 0.01f)
    }

    @Test
    fun visibleTilesOnWatchScreenAreOnDemandSized() {
        val center = LatLon(52.5163, 13.3777)
        val placements = TileMath.visibleTiles(center, 16, 402f, 476f)
        assertTrue(placements.size in 6..9)
        assertTrue(placements.any { it.key == TileMath.tileKeyFor(center.lat, center.lon, 16) })
        for (t in placements) {
            assertEquals(16, t.key.z)
            assertEquals(256f, t.sizePx, 0f)
            assertTrue("left=${t.left}", t.left > -256f && t.left < 402f)
            assertTrue("top=${t.top}", t.top > -256f && t.top < 476f)
        }
        assertTrue(TileMath.visibleTiles(center, 16, 0f, 100f).isEmpty())
    }

    @Test
    fun visibleTilesStayInsideOneWorldAtTheAntimeridian() {
        val placements = TileMath.visibleTiles(LatLon(0.0, 179.99), 3, 700f, 400f)
        val xs = placements.map { it.key.x }.toSet()
        // One world only: the tiles from the other side of the map are not repeated.
        assertFalse("x=0 must not be shown next to the east edge, got $xs", xs.contains(0))
        assertTrue("expected tile x=7, got $xs", xs.contains(7))
        for (t in placements) assertTrue(t.key.x in 0..7)
    }

    @Test
    fun followCenterPutsTheCarBelowTheMiddle() {
        val point = LatLon(17.385, 78.4867)
        val center = TileMath.followCenter(point, 17, 60f)
        val (_, y) = TileMath.latLonToScreen(point, center, 17, 402f, 476f)
        assertEquals(238f + 60f, y, 0.5f)
    }

    @Test
    fun panMovesCenterInTheOppositeDirectionOfTheFinger() {
        // Zoom 3: world is 2048 px for 360 degrees, so 256 px is 45 degrees.
        val west = TileMath.panCenter(LatLon(0.0, 0.0), 3, 256f, 0f)
        assertEquals(-45.0, west.lon, 1e-6)
        assertEquals(0.0, west.lat, 1e-6)
        val north = TileMath.panCenter(LatLon(0.0, 0.0), 3, 0f, 256f)
        assertTrue(north.lat > 0.0)
        // Dragging far past the pole is clamped, not NaN.
        val clamped = TileMath.panCenter(LatLon(80.0, 0.0), 3, 0f, 100_000f)
        assertTrue(clamped.lat in 85.0..85.06)
        assertTrue(clamped.lat.isFinite())
    }

    @Test
    fun screenAndLatLonAreInverse() {
        val center = LatLon(52.5163, 13.3777)
        val (sx, sy) = TileMath.latLonToScreen(center, center, 15, 402f, 476f)
        assertEquals(201f, sx, 0.01f)
        assertEquals(238f, sy, 0.01f)
        val back = TileMath.screenToLatLon(center, 15, 300f, 100f, 402f, 476f)
        val (sx2, sy2) = TileMath.latLonToScreen(back, center, 15, 402f, 476f)
        assertEquals(300f, sx2, 0.05f)
        assertEquals(100f, sy2, 0.05f)
        assertNotNull(back)
        assertTrue(abs(back.lon - center.lon) < 0.01)
    }

    @Test
    fun zoomClamping() {
        assertEquals(TileMath.MIN_ZOOM, TileMath.clampZoom(0))
        assertEquals(TileMath.MAX_ZOOM, TileMath.clampZoom(25))
        assertEquals(16, TileMath.clampZoom(16))
    }
}
