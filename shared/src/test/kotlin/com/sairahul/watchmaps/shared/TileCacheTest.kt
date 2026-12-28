package com.sairahul.watchmaps.shared

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TileCacheTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun key(x: Int, y: Int = 0, z: Int = 3) = TileKey.of(z, x, y)
    private fun bytes(size: Int, fill: Byte = 7) = ByteArray(size) { fill }

    @Test
    fun putGetAndContains() {
        val cache = TileCache(temp.newFolder("tiles"), maxBytes = 1000)
        val k = TileKey.of(16, 35203, 21505)
        assertFalse(cache.contains(k))
        assertNull(cache.get(k))

        val data = bytes(100, 42)
        assertTrue(cache.put(k, data))
        assertTrue(cache.contains(k))
        assertArrayEquals(data, cache.get(k))
        assertEquals(100, cache.totalBytes())

        // The file layout is z/x/y.tile so it is readable and easy to inspect.
        val expected = java.io.File(java.io.File(java.io.File(temp.root, "tiles"), "16"), "35203")
        assertTrue(java.io.File(expected, "21505.tile").isFile)
    }

    @Test
    fun rejectsEmptyAndOversizedTiles() {
        val cache = TileCache(temp.newFolder("tiles"), maxBytes = 1000, maxTileBytes = 50)
        assertFalse(cache.put(key(1), ByteArray(0)))
        assertFalse(cache.put(key(2), ByteArray(51)))
        assertTrue(cache.put(key(3), ByteArray(50)))
        assertFalse(cache.contains(key(1)))
        assertTrue(cache.contains(key(3)))
        assertEquals(50, cache.totalBytes())
    }

    @Test
    fun leastRecentlyUsedTilesAreEvicted() {
        var now = 10_000L
        val cache = TileCache(temp.newFolder("tiles"), maxBytes = 100, clock = { now })
        val a = key(1)
        val b = key(2)
        val c = key(3)
        val d = key(4)
        now = 10_000; assertTrue(cache.put(a, bytes(40, 1)))
        now = 11_000; assertTrue(cache.put(b, bytes(40, 2)))
        now = 12_000; assertTrue(cache.put(c, bytes(40, 3)))
        // 120 bytes > 100: A is the oldest and gets removed.
        assertFalse(cache.contains(a))
        assertTrue(cache.contains(b))
        assertTrue(cache.contains(c))
        assertEquals(80, cache.totalBytes())

        // Reading B makes it newer than C.
        now = 13_000
        assertNotNull(cache.get(b))
        now = 14_000
        assertTrue(cache.put(d, bytes(40, 4)))
        // C is now the least recently used one.
        assertFalse(cache.contains(c))
        assertTrue(cache.contains(b))
        assertTrue(cache.contains(d))
        assertEquals(80, cache.totalBytes())
        assertArrayEquals(bytes(40, 2), cache.get(b))
        assertArrayEquals(bytes(40, 4), cache.get(d))
    }

    @Test
    fun corruptEmptyFileIsRemovedAndRefetched() {
        val dir = temp.newFolder("tiles")
        val cache = TileCache(dir, maxBytes = 1000)
        val k = key(5)
        val file = cache.fileFor(k)
        file.parentFile!!.mkdirs()
        file.writeBytes(ByteArray(0))
        assertNull(cache.get(k))
        assertFalse("empty file must be deleted", file.exists())

        file.writeBytes("not really an image".toByteArray())
        assertNotNull(cache.get(k)) // the cache stores opaque bytes; image validation is done by TileStore
        assertTrue(cache.put(k, bytes(20, 9)))
        assertArrayEquals(bytes(20, 9), cache.get(k))
    }

    @Test
    fun sameTileIsStoredOnlyOnceAndClearRemovesAll() {
        val cache = TileCache(temp.newFolder("tiles"), maxBytes = 1000)
        val k = key(6, 2)
        assertTrue(cache.put(k, bytes(30, 1)))
        assertTrue(cache.put(k, bytes(60, 2)))
        assertEquals(60, cache.totalBytes())
        assertArrayEquals(bytes(60, 2), cache.get(k))
        cache.put(key(7, 1), bytes(10, 3))
        assertEquals(70, cache.totalBytes())
        cache.clear()
        assertEquals(0, cache.totalBytes())
        assertFalse(cache.contains(k))
    }

    @Test
    fun limiterReservesSpacingBetweenRequests() {
        var now = 10_000L
        val limiter = MinIntervalLimiter(1_000L, nowMs = { now })
        assertEquals(0L, limiter.reserveDelayMs())
        assertEquals(1_000L, limiter.reserveDelayMs())
        assertEquals(2_000L, limiter.reserveDelayMs())
        // The third call reserved 12_000. At 13_500 the fourth call can run now and reserves 14_500.
        now = 13_500L
        assertEquals(0L, limiter.reserveDelayMs())
        assertEquals(1_000L, limiter.reserveDelayMs())
        now = 15_000L
        assertEquals(500L, limiter.reserveDelayMs())
        assertEquals(1_500L, limiter.reserveDelayMs())
        // Seven calls reserved up to 17_500, so at 17_000 the next call waits 500 ms and reserves 18_500.
        now = 17_000L
        assertEquals(500L, limiter.reserveDelayMs())
        now = 18_000L
        assertEquals(500L, limiter.reserveDelayMs())
        now = 20_000L
        assertEquals(0L, limiter.reserveDelayMs())
    }
}
