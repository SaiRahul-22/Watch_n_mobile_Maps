package com.sairahul.watchmaps.phone

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Network endpoints and the single User-Agent used for every OpenStreetMap service. */
object Net {
    const val USER_AGENT =
        "WatchMaps/1.0 (https://github.com/SaiRahul-22/Watch_n_mobile_Maps; contact via GitHub issues)"

    const val TILE_URL = "https://tile.openstreetmap.org/%d/%d/%d.png"
    const val NOMINATIM_SEARCH = "https://nominatim.openstreetmap.org/search"

    /**
     * FOSSGIS runs this public OSRM instance with a walking profile (routed-foot).
     * The path "driving" is part of the OSRM API; the server profile decides the mode.
     */
    const val OSRM_FOOT_BASE = "https://routing.openstreetmap.de/routed-foot/route/v1/driving"

    const val MAP_COPYRIGHT_URL = "https://www.openstreetmap.org/copyright"

    fun httpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
}
