/*
 * MODUL: Geo.kt   LOKASI: core/
 * APA INI: posisi GPS dan jarak garis lurus antar rider.
 * CARA KERJA: rumus haversine; kalau jaraknya masih di dalam galat GPS, ditulis "dekat".
 */
package id.asep.interkom.core

import kotlin.math.*

private const val EARTH_RADIUS_M = 6_371_000.0
private const val NEAR_M = 15
private const val VAGUE_M = 100 // combined error above this cannot tell "near" from "a street away"

data class Position(val latitude: Double, val longitude: Double, val accuracyM: Int)

fun distanceMeters(a: Position, b: Position): Double {
    val dLat = Math.toRadians(b.latitude - a.latitude)
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val h = sin(dLat / 2).pow(2) +
        cos(Math.toRadians(a.latitude)) * cos(Math.toRadians(b.latitude)) * sin(dLon / 2).pow(2)
    return 2 * EARTH_RADIUS_M * asin(sqrt(h))
}

/** "dekat", "±180 m", "±1,2 km", or "belum akurat" when both fixes are too rough. */
fun distanceText(a: Position, b: Position): String {
    val meters = distanceMeters(a, b)
    val error = a.accuracyM + b.accuracyM
    if (meters <= maxOf(NEAR_M, error)) return if (error > VAGUE_M) "belum akurat" else "dekat"
    val tens = (meters / 10).roundToInt() * 10
    if (tens < 1000) return "±$tens m"
    val hundreds = (meters / 100).roundToInt()
    return "±${hundreds / 10},${hundreds % 10} km"
}
