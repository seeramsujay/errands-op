package io.github.seeramsujay.errands.core

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object Haversine {
    private const val EARTH_RADIUS_M = 6_371_000.0

    /** Great-circle distance in metres. */
    fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return EARTH_RADIUS_M * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    fun roadDistance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double =
        distance(lat1, lon1, lat2, lon2) * Constants.ROAD_TORTUOSITY

    fun travelSeconds(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double =
        roadDistance(lat1, lon1, lat2, lon2) / Constants.URBAN_SPEED_MPS
}

object Geohash {
    private const val BASE32 = "0123456789bcdefghjkmnpqrstuvwxyz"

    fun encode(lat: Double, lon: Double, precision: Int = Constants.GEOHASH_PRECISION): String {
        var latMin = -90.0; var latMax = 90.0
        var lonMin = -180.0; var lonMax = 180.0
        val sb = StringBuilder()
        var even = true; var bit = 0; var ch = 0
        while (sb.length < precision) {
            if (even) {
                val mid = (lonMin + lonMax) / 2
                if (lon >= mid) { ch = ch or (1 shl (4 - bit)); lonMin = mid } else lonMax = mid
            } else {
                val mid = (latMin + latMax) / 2
                if (lat >= mid) { ch = ch or (1 shl (4 - bit)); latMin = mid } else latMax = mid
            }
            even = !even
            if (bit < 4) bit++ else { sb.append(BASE32[ch]); bit = 0; ch = 0 }
        }
        return sb.toString()
    }

    /** Centre of the cell as (lat, lon). */
    fun decode(hash: String): Pair<Double, Double> {
        var latMin = -90.0; var latMax = 90.0
        var lonMin = -180.0; var lonMax = 180.0
        var even = true
        for (c in hash.lowercase()) {
            val cd = BASE32.indexOf(c)
            if (cd < 0) continue
            for (j in 0 until 5) {
                val set = cd and (1 shl (4 - j)) != 0
                if (even) {
                    val mid = (lonMin + lonMax) / 2
                    if (set) lonMin = mid else lonMax = mid
                } else {
                    val mid = (latMin + latMax) / 2
                    if (set) latMin = mid else latMax = mid
                }
                even = !even
            }
        }
        return (latMin + latMax) / 2 to (lonMin + lonMax) / 2
    }
}
