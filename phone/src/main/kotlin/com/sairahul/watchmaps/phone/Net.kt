package com.sairahul.watchmaps.phone

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Network endpoints and the single User-Agent used for every OpenStreetMap service. */
object Net {
    const val USER_AGENT =
        "WatchMaps/1.2 (https://github.com/SaiRahul-22/Watch_n_mobile_Maps; contact via GitHub issues)"

    /** CARTO basemaps, built from OpenStreetMap data. Dark theme for the default night map. */
    const val TILE_DARK_URL = "https://basemaps.cartocdn.com/dark_all/%d/%d/%d.png"

    /** CARTO Voyager basemap for the light day theme. */
    const val TILE_LIGHT_URL = "https://basemaps.cartocdn.com/rastertiles/voyager/%d/%d/%d.png"

    /** Photon geocoder: allows as-you-type suggestions and tolerates small typos. */
    const val PHOTON_SEARCH = "https://photon.komoot.io/api/"

    /**
     * FOSSGIS public OSRM instance with car, bike and foot profiles.
     * The path "driving" is part of the OSRM API; the server profile decides the mode.
     */
    const val OSRM_CAR_BASE = "https://routing.openstreetmap.de/routed-car/route/v1/driving"
    const val OSRM_BIKE_BASE = "https://routing.openstreetmap.de/routed-bike/route/v1/driving"
    const val OSRM_FOOT_BASE = "https://routing.openstreetmap.de/routed-foot/route/v1/driving"

    const val MAP_COPYRIGHT_URL = "https://www.openstreetmap.org/copyright"

    fun httpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
}
