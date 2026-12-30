/*
 * MODUL: Gps.kt
 * APA INI: posisi HP ini (GPS, cadangan lokasi jaringan), hanya saat berbagi lokasi diaktifkan.
 * CATATAN: izin lokasi opsional; tanpa izin, interkom tetap jalan tanpa jarak.
 */
package id.asep.interkom

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import id.asep.interkom.core.Position

private const val INTERVAL_MS = 1000L
private const val GPS_STALE_NS = 10_000_000_000L
private const val NETWORK_STALE_NS = 60_000_000_000L // network fixes arrive far less often

fun hasLocationPermission(context: Context) =
    context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

/** GPS first; the network location (Wi-Fi/cell) covers indoors, where satellites are out of sight. */
class Gps(private val context: Context) : LocationListener {
    private val manager = context.getSystemService(LocationManager::class.java)
    @Volatile private var satellite: Location? = null
    @Volatile private var network: Location? = null
    @Volatile private var running = false

    /** Turns updates on or off; safe to call repeatedly from any thread. */
    @SuppressLint("MissingPermission")
    fun enable(wanted: Boolean) {
        val on = wanted && hasLocationPermission(context)
        if (on == running) return
        running = on
        if (on) {
            for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                if (provider !in manager.allProviders) continue
                manager.requestLocationUpdates(provider, INTERVAL_MS, 0f, this, Looper.getMainLooper())
            }
        } else {
            manager.removeUpdates(this)
            satellite = null
            network = null
        }
    }

    /** null while there is no recent fix from either source. */
    fun position(): Position? = (fresh(satellite, GPS_STALE_NS) ?: fresh(network, NETWORK_STALE_NS))
        ?.let { Position(it.latitude, it.longitude, it.accuracy.toInt()) }

    private fun fresh(fix: Location?, limit: Long) =
        fix?.takeIf { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < limit }

    fun problem(): String = when {
        !hasLocationPermission(context) -> "Jarak: izin lokasi belum diberikan"
        !manager.isLocationEnabled -> "Jarak: nyalakan Lokasi di HP"
        position() == null -> "Jarak: menunggu lokasi"
        fresh(satellite, GPS_STALE_NS) == null -> "Jarak: perkiraan kasar (belum dapat satelit)"
        else -> ""
    }

    override fun onLocationChanged(location: Location) {
        if (location.provider == LocationManager.GPS_PROVIDER) satellite = location else network = location
    }

    // Android 10 has no default implementations for these, so they must exist.
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
    @Deprecated("Deprecated in API 29")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
}
