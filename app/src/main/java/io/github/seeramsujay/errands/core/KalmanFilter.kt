package io.github.seeramsujay.errands.core

import kotlin.math.sqrt

data class GeoPoint(
    val lat: Double,
    val lon: Double,
    val accuracy: Double = 5.0,
    val timeMs: Long,
)

/**
 * Scalar-variance 2D Kalman filter for GPS fixes. Fixes worse than
 * [maxAccuracy] metres are rejected outright.
 */
class KalmanGpsFilter(
    private val maxAccuracy: Double = Constants.MAX_GPS_ACCURACY_M,
    private val processNoise: Double = 3.0,
) {
    private var lat: Double? = null
    private var lon: Double? = null
    private var variance = 0.0
    private var lastTime = 0L

    fun reset() { lat = null; lon = null }

    fun process(raw: GeoPoint): GeoPoint? {
        if (raw.accuracy > maxAccuracy) return null
        val curLat = lat
        val curLon = lon
        if (curLat == null || curLon == null) {
            lat = raw.lat; lon = raw.lon
            variance = raw.accuracy * raw.accuracy
            lastTime = raw.timeMs
            return raw
        }
        val dt = (raw.timeMs - lastTime) / 1000.0
        lastTime = raw.timeMs
        if (dt > 0) variance += dt * processNoise * processNoise
        val r = raw.accuracy * raw.accuracy
        val k = variance / (variance + r)
        val newLat = curLat + k * (raw.lat - curLat)
        val newLon = curLon + k * (raw.lon - curLon)
        lat = newLat; lon = newLon
        variance *= (1 - k)
        return GeoPoint(newLat, newLon, sqrt(variance), raw.timeMs)
    }
}
