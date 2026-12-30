package com.sairahul.watchmaps.shared

/**
 * Seven game map styles, based on the worlds of the Waypoint reference app.
 * All styles use free OpenStreetMap raster tiles (no API key). Each style changes the tile
 * colours on the device with a 4x5 colour matrix. The default style (Los Santos) in dark mode
 * turns the OSM tiles into a clean dark map; in light mode it shows plain OSM.
 * Each style has its own route and car colour.
 */
data class MapStyle(
    val id: String,
    val name: String,
    /** 4x5 colour matrix (row major) applied to the OSM raster tiles. */
    val matrix: FloatArray,
    /** Route line colour, "#RRGGBB". */
    val routeColor: String,
    /** Navigation car icon colour, "#RRGGBB". */
    val navColor: String
)

object MapStyles {
    val LOS_SANTOS = MapStyle(
        id = "los_santos",
        name = "Los Santos",
        // Plain light OSM in light mode; [LOS_SANTOS_DARK_MATRIX] is used in dark mode.
        matrix = floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        ),
        routeColor = "#B786ED",
        navColor = "#E53935"
    )

    val NIGHT_CITY = MapStyle(
        id = "night_city",
        name = "Night City",
        // Dark neon city: bright roads turn cyan/blue.
        matrix = floatArrayOf(
            -0.45f, 0f, 0f, 0f, 135f,
            0f, -0.75f, 0f, 0f, 220f,
            0f, 0f, -0.95f, 0f, 287f,
            0f, 0f, 0f, 1f, 0f
        ),
        routeColor = "#F6E75C",
        navColor = "#F6E75C"
    )

    val OLD_WEST = MapStyle(
        id = "old_west",
        name = "Old West",
        // Warm sepia paper map.
        matrix = floatArrayOf(
            0.98f, 0f, 0f, 0f, 6f,
            0f, 0.88f, 0f, 0f, 4f,
            0f, 0f, 0.62f, 0f, 8f,
            0f, 0f, 0f, 1f, 0f
        ),
        routeColor = "#B52E31",
        navColor = "#8B5A2B"
    )

    val PIXEL = MapStyle(
        id = "pixel",
        name = "Pixel World",
        // Green blocky world.
        matrix = floatArrayOf(
            0.72f, 0.15f, 0f, 0f, 0f,
            0.15f, 0.76f, 0f, 0f, 6f,
            0f, 0f, 0.55f, 0f, 20f,
            0f, 0f, 0f, 1f, 0f
        ),
        routeColor = "#E95345",
        navColor = "#E95345"
    )

    val GREEN_TERMINAL = MapStyle(
        id = "green_terminal",
        name = "Green Terminal",
        // Green CRT terminal: dark ground, bright green roads.
        matrix = floatArrayOf(
            -0.036f, -0.071f, -0.013f, 0f, 31f,
            -0.285f, -0.561f, -0.105f, 0f, 242f,
            -0.066f, -0.130f, -0.024f, 0f, 56f,
            0f, 0f, 0f, 1f, 0f
        ),
        routeColor = "#D5FF9B",
        navColor = "#9AF477"
    )

    val EXCLUSION_ZONE = MapStyle(
        id = "exclusion_zone",
        name = "Exclusion Zone",
        // STALKER style: muted olive field map.
        matrix = floatArrayOf(
            0.72f, 0.08f, 0.02f, 0f, 8f,
            0.08f, 0.76f, 0.02f, 0f, 6f,
            0.02f, 0.05f, 0.55f, 0f, 4f,
            0f, 0f, 0f, 1f, 0f
        ),
        routeColor = "#9EE376",
        navColor = "#9EE376"
    )

    val MACHINE_ATLAS = MapStyle(
        id = "machine_atlas",
        name = "Machine Atlas",
        // NieR style: warm light beige.
        matrix = floatArrayOf(
            0.255f, 0.5015f, 0.0935f, 0f, 30f,
            0.246f, 0.4838f, 0.0902f, 0f, 28f,
            0.21f, 0.413f, 0.077f, 0f, 20f,
            0f, 0f, 0f, 1f, 0f
        ),
        routeColor = "#A14F37",
        navColor = "#8C503D"
    )

    /** The default style: clean dark Los Santos look with a red car icon. */
    val DEFAULT = LOS_SANTOS

    private val IDENTITY_MATRIX = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )

    /**
     * Dark map for the default style: inverts the light OSM tile colours and adds a
     * neutral charcoal tint like the Los Santos ground, and dark text becomes light.
     */
    private val LOS_SANTOS_DARK_MATRIX = floatArrayOf(
        -0.88f, 0f, 0f, 0f, 238f,
        0f, -0.88f, 0f, 0f, 233f,
        0f, 0f, -0.88f, 0f, 226f,
        0f, 0f, 0f, 1f, 0f
    )

    /** Colour matrix that turns the OSM tile image into the final look of the style. */
    fun tileMatrix(styleId: String?, dark: Boolean): FloatArray {
        val style = byId(styleId)
        if (style.id == LOS_SANTOS.id) return if (dark) LOS_SANTOS_DARK_MATRIX else IDENTITY_MATRIX
        return style.matrix
    }

    val ALL: List<MapStyle> = listOf(
        LOS_SANTOS, NIGHT_CITY, OLD_WEST, PIXEL,
        GREEN_TERMINAL, EXCLUSION_ZONE, MACHINE_ATLAS
    )

    fun byId(id: String?): MapStyle = ALL.firstOrNull { it.id == id } ?: DEFAULT
}
