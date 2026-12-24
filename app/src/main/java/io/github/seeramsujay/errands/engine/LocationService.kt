package io.github.seeramsujay.errands.engine

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import io.github.seeramsujay.errands.core.GeoPoint

enum class LocationStart { STARTED, SERVICE_DISABLED, PERMISSION_DENIED, UNSUPPORTED }

/** Platform LocationManager (no Play Services). Raw fixes go to the geofence, which filters them. */
class LocationService(context: Context) {
    private val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager?
    private var listener: LocationListener? = null

    val isTracking get() = listener != null

    @SuppressLint("MissingPermission") // checked by the caller
    fun start(onFix: (GeoPoint) -> Unit): LocationStart {
        stop()
        val lm = manager ?: return LocationStart.UNSUPPORTED
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        if (providers.isEmpty()) return LocationStart.SERVICE_DISABLED
        val l = LocationListener { loc: Location ->
            onFix(GeoPoint(loc.latitude, loc.longitude, if (loc.hasAccuracy()) loc.accuracy.toDouble() else 50.0, loc.time))
        }
        return try {
            providers.forEach { lm.requestLocationUpdates(it, 2000L, 5f, l, Looper.getMainLooper()) }
            providers.firstNotNullOfOrNull { lm.getLastKnownLocation(it) }?.let(l::onLocationChanged)
            listener = l
            LocationStart.STARTED
        } catch (_: SecurityException) {
            LocationStart.PERMISSION_DENIED
        }
    }

    fun stop() {
        listener?.let { manager?.removeUpdates(it) }
        listener = null
    }
}
