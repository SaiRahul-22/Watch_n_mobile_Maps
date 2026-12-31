package com.sairahul.watchmaps.shared

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.sin

/**
 * A slippy-map tile in XYZ order (z = zoom, x = column from west, y = row from north).
 * x is always wrapped into 0 until 2^z.
 */
data class TileKey(val z: Int, val x: Int, val y: Int) {
    val id: String get() = "$z/$x/$y"

    companion object {
        const val MIN_ZOOM = 0
        const val MAX_ZOOM = 19

        /** Builds a valid key. x wraps around the world; y must be inside the world. */
        fun of(z: Int, x: Int, y: Int): TileKey {
            require(z in MIN_ZOOM..MAX_ZOOM) { "zoom out of range: $z" }
            val n = 1 shl z
            require(y in 0 until n) { "tile y out of range: $y at z=$z" }
            val wrappedX = ((x % n) + n) % n
            return TileKey(z, wrappedX, y)
        }

        /** Parses "z/x/y". Returns null for malformed or out-of-range input. */
        fun parse(text: String): TileKey? {
            val parts = text.trim().split('/')
            if (parts.size != 3) return null
            val z = parts[0].toIntOrNull() ?: return null
            val x = parts[1].toIntOrNull() ?: return null
            val y = parts[2].toIntOrNull() ?: return null
            if (z !in MIN_ZOOM..MAX_ZOOM) return null
            val n = 1 shl z
            if (x !in 0 until n || y !in 0 until n) return null
            return TileKey(z, x, y)
        }
    }
}

/** A tile placement on a map of [widthPx] x [heightPx]. Left/top are in screen pixels. */
data class TilePlacement(
    val key: TileKey,
    val left: Float,
    val top: Float,
    val sizePx: Float
)

/**
 * Web Mercator tile math shared by the phone and the watch. Zoom is an integer on the
 * watch so each tile is drawn at exactly 256 x 256 pixels without scaling blur.
 */
object TileMath {
    const val TILE_SIZE = 256.0
    const val MAX_LATITUDE = 85.05112878
    const val MIN_ZOOM = 3
    const val MAX_ZOOM = 18

    fun clampZoom(zoom: Int): Int = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)

    fun worldSize(zoom: Int): Double = TILE_SIZE * (1 shl zoom.coerceIn(0, TileKey.MAX_ZOOM))

    fun lonToWorldX(lon: Double, zoom: Int): Double {
        val z = zoom.coerceIn(0, TileKey.MAX_ZOOM)
        val wrapped = ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        return (wrapped + 180.0) / 360.0 * worldSize(z)
    }

    fun latToWorldY(lat: Double, zoom: Int): Double {
        val z = zoom.coerceIn(0, TileKey.MAX_ZOOM)
        val clamped = lat.coerceIn(-MAX_LATITUDE, MAX_LATITUDE)
        val s = sin(Math.toRadians(clamped))
        val y = 0.5 - ln((1 + s) / (1 - s)) / (4 * PI)
        return y * worldSize(z)
    }

    fun worldXToLon(x: Double, zoom: Int): Double {
        val ws = worldSize(zoom)
        return x / ws * 360.0 - 180.0
    }

    fun worldYToLat(y: Double, zoom: Int): Double {
        val ws = worldSize(zoom)
        val n = PI - 2.0 * PI * y.coerceIn(0.0, ws) / ws
        return Math.toDegrees(atan(sinh(n)))
    }

    /** Tile column as a double at [zoom], for picking tiles from a point. */
    fun lonToTileX(lon: Double, zoom: Int): Double = lonToWorldX(lon, zoom) / TILE_SIZE

    /** Tile row as a double at [zoom], for picking tiles from a point. */
    fun latToTileY(lat: Double, zoom: Int): Double = latToWorldY(lat, zoom) / TILE_SIZE

    fun tileKeyFor(lat: Double, lon: Double, zoom: Int): TileKey {
        val z = zoom.coerceIn(0, TileKey.MAX_ZOOM)
        val n = 1 shl z
        val tx = floor(lonToTileX(lon, z)).toInt().coerceIn(0, n - 1)
        val ty = floor(latToTileY(lat, z)).toInt().coerceIn(0, n - 1)
        return TileKey.of(z, tx, ty)
    }

    /** Lat/lon of the north-west corner of a tile. */
    fun tileNorthWest(key: TileKey): LatLon = LatLon(
        lat = worldYToLat(key.y * TILE_SIZE, key.z),
        lon = worldXToLon(key.x * TILE_SIZE, key.z)
    )

    /**
     * Tiles that intersect the screen for the given center and integer zoom.
     * The returned left/top already include wrapping around the antimeridian.
     */
    fun visibleTiles(center: LatLon, zoom: Int, widthPx: Float, heightPx: Float): List<TilePlacement> =
        visibleTilesInScreenRect(center, zoom, widthPx, heightPx, 0f, 0f, widthPx, heightPx)

    /**
     * Tiles that intersect a rectangle [minX]..[maxX], [minY]..[maxY] of the screen.
     * The screen is [widthPx] x [heightPx] with the map center at its middle. Use this for a
     * rotated (heading-up) map: pass the box that covers the turned viewport corners.
     */
    fun visibleTilesInScreenRect(
        center: LatLon,
        zoom: Int,
        widthPx: Float,
        heightPx: Float,
        minX: Float,
        minY: Float,
        maxX: Float,
        maxY: Float
    ): List<TilePlacement> {
        if (widthPx <= 0f || heightPx <= 0f || maxX <= minX || maxY <= minY) return emptyList()
        val z = zoom.coerceIn(0, TileKey.MAX_ZOOM)
        val n = 1 shl z
        val centerX = lonToWorldX(center.lon, z)
        val centerY = latToWorldY(center.lat, z)
        val originLeft = centerX - widthPx / 2.0
        val originTop = centerY - heightPx / 2.0
        val left = originLeft + minX
        val top = originTop + minY
        val right = originLeft + maxX
        val bottom = originTop + maxY
        val minTx = floor(left / TILE_SIZE).toInt()
        val maxTx = floor((right - 0.001) / TILE_SIZE).toInt()
        val minTy = floor(top / TILE_SIZE).toInt()
        val maxTy = floor((bottom - 0.001) / TILE_SIZE).toInt()
        val result = ArrayList<TilePlacement>()
        // One world only: tiles outside the world are not wrapped to the other side.
        for (ty in minTy..maxTy) {
            if (ty !in 0 until n) continue
            for (tx in minTx..maxTx) {
                if (tx !in 0 until n) continue
                result += TilePlacement(
                    key = TileKey(z, tx, ty),
                    left = (tx * TILE_SIZE - originLeft).toFloat(),
                    top = (ty * TILE_SIZE - originTop).toFloat(),
                    sizePx = TILE_SIZE.toFloat()
                )
            }
        }
        return result
    }

    /**
     * Center point that puts [point] below the middle of the screen (north-up), so the route
     * ahead stays visible. [offsetDownPx] is how far below the center the point is drawn.
     */
    fun followCenter(point: LatLon, zoom: Int, offsetDownPx: Float): LatLon {
        val z = zoom.coerceIn(0, TileKey.MAX_ZOOM)
        val ws = worldSize(z)
        val x = lonToWorldX(point.lon, z)
        val y = (latToWorldY(point.lat, z) - offsetDownPx).coerceIn(0.0, ws - 1e-6)
        return LatLon(worldYToLat(y, z), worldXToLon(x, z))
    }

    /**
     * Center point for a heading-up map at a fractional (double) zoom. The map is rotated
     * so [bearingDegrees] points up, and [point] is drawn [offsetDownPx] pixels below the
     * screen center. Works for any zoom the phone map uses.
     */
    fun followCenterBearing(point: LatLon, zoom: Double, bearingDegrees: Float, offsetDownPx: Float): LatLon {
        val ws = TILE_SIZE * 2.0.pow(zoom.coerceIn(0.0, TileKey.MAX_ZOOM.toDouble()))
        val wrapped = ((point.lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        val x0 = (wrapped + 180.0) / 360.0 * ws
        val lat = point.lat.coerceIn(-MAX_LATITUDE, MAX_LATITUDE)
        val s = sin(Math.toRadians(lat))
        val y0 = (0.5 - ln((1 + s) / (1 - s)) / (4 * PI)) * ws
        val b = Math.toRadians(bearingDegrees.toDouble())
        // Screen up points along the travel bearing. The center sits above the car on screen.
        val cx = (x0 + offsetDownPx * sin(b)).coerceIn(0.0, ws - 1e-6)
        val cy = (y0 - offsetDownPx * cos(b)).coerceIn(0.0, ws - 1e-6)
        val lon = cx / ws * 360.0 - 180.0
        val n = PI - 2.0 * PI * cy / ws
        return LatLon(Math.toDegrees(atan(sinh(n))), lon)
    }

    /**
     * Moves the camera after the user drags the map content by dx/dy screen pixels.
     * Dragging content to the right moves the center west.
     */
    fun panCenter(center: LatLon, zoom: Int, dxPx: Float, dyPx: Float): LatLon {
        val z = zoom.coerceIn(0, TileKey.MAX_ZOOM)
        val ws = worldSize(z)
        val x = (lonToWorldX(center.lon, z) - dxPx).coerceIn(0.0, ws - 1e-6)
        val y = (latToWorldY(center.lat, z) - dyPx).coerceIn(0.0, ws - 1e-6)
        return LatLon(worldYToLat(y, z), worldXToLon(x, z))
    }

    /** Converts a screen point to lat/lon for a view with the given center. */
    fun screenToLatLon(center: LatLon, zoom: Int, screenX: Float, screenY: Float, widthPx: Float, heightPx: Float): LatLon {
        val z = zoom.coerceIn(0, TileKey.MAX_ZOOM)
        val ws = worldSize(z)
        val x = (lonToWorldX(center.lon, z) + (screenX - widthPx / 2.0)).coerceIn(0.0, ws - 1e-6)
        val y = (latToWorldY(center.lat, z) + (screenY - heightPx / 2.0)).coerceIn(0.0, ws - 1e-6)
        return LatLon(worldYToLat(y, z), worldXToLon(x, z))
    }

    /** Screen position of a lat/lon for a view with the given center. */
    fun latLonToScreen(point: LatLon, center: LatLon, zoom: Int, widthPx: Float, heightPx: Float): Pair<Float, Float> {
        val z = zoom.coerceIn(0, TileKey.MAX_ZOOM)
        val dx = lonToWorldX(point.lon, z) - lonToWorldX(center.lon, z)
        val dy = latToWorldY(point.lat, z) - latToWorldY(center.lat, z)
        return Pair((widthPx / 2.0 + dx).toFloat(), (heightPx / 2.0 + dy).toFloat())
    }
}
