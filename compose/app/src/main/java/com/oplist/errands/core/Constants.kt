package com.oplist.errands.core

/** System-wide tuning constants (see docs/NOTES.md and docs/Architecture.md). */
object Constants {
    // Geofencing. The inner ring is each store's own radius; the outer exit
    // ring is that radius scaled by OUTER_TO_INNER (40 m -> 80 m by default).
    const val INNER_ARRIVAL_RADIUS_M = 40.0
    const val OUTER_TO_INNER = 2.0
    const val ENTRY_DWELL_SECONDS = 120
    const val EXIT_GRACE_SECONDS = 180
    const val MAX_GPS_ACCURACY_M = 30.0

    // Spatial matrix & routing
    const val ROAD_TORTUOSITY = 1.28
    const val URBAN_SPEED_MPS = 11.1 // ~40 km/h
    const val DISPLACEMENT_THRESHOLD_M = 500.0
    const val GEOHASH_PRECISION = 6
    const val MATRIX_CACHE_TTL_DAYS = 7L

    // VRPTW objective weights, all in "equivalent seconds".
    /** Cost per perishable item per second carried before reaching home. */
    const val THERMAL_GAMMA = 0.5
    /** Extra cost per second spent waiting for a store to open. */
    const val WAIT_BETA = 0.5
    /** Seconds of travel a fully confident store preference is worth. */
    const val PREFERENCE_WEIGHT_S = 600.0
    /** Stores trailing the favourite by more than this are not considered. */
    const val PREFERENCE_CUTOFF = 0.35
    /** Penalty per second of lateness once windows are relaxed. */
    const val LATE_PENALTY_PER_S = 50.0
    /** Exact DP up to this many tasks; greedy above. */
    const val EXACT_MAX_TASKS = 12
    const val MAX_CANDIDATES_PER_TASK = 4
    const val MAX_LABELS_PER_STATE = 4

    // Layout learning
    const val WALK_DECAY_SIGMA_S = 300.0
    const val WALK_MAX_DELTA_S = 1800.0
    const val WALK_CONFIDENCE_THRESHOLD = 0.1

    // Home Assistant
    const val DEFAULT_HA_ENTITY = "todo.shopping_list"
    const val DEFAULT_WS_PORT = 8123
    const val MAX_RETRY_DELAY_MS = 30_000L
    const val BASE_RETRY_DELAY_MS = 1_000L
    const val MAX_MUTATION_RETRIES = 5

    /** Used until the user sets a home (Bangalore city centre, like the sample stores). */
    const val DEFAULT_HOME_LAT = 12.9698
    const val DEFAULT_HOME_LON = 77.5986
}
