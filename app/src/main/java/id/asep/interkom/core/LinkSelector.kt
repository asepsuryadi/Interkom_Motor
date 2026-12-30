/*
 * MODUL: LinkSelector.kt   LOKASI: core/
 * APA INI: memutuskan suara dikirim lewat BLE, Wi-Fi, atau keduanya.
 * CARA KERJA: Wi-Fi diam > 600 ms -> BLE; baru hidup lagi -> keduanya; stabil 3 detik -> Wi-Fi saja.
 */
package id.asep.interkom.core

enum class Route(val ble: Boolean, val wifi: Boolean) { BLE(true, false), BOTH(true, true), WIFI(false, true) }

class LinkSelector(private val deadMs: Long = 600, private val stableMs: Long = 3000) {
    private var lastRx: Long? = null
    private var aliveSince = 0L

    @Synchronized
    fun onWifiReceived(now: Long) {
        if (lastRx?.let { now - it <= deadMs } != true) aliveSince = now
        lastRx = now
    }

    @Synchronized
    fun route(now: Long): Route {
        val last = lastRx
        return when {
            last == null || now - last > deadMs -> Route.BLE
            now - aliveSince < stableMs -> Route.BOTH
            else -> Route.WIFI
        }
    }
}
