package br.ninja500.dash

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class LL(val lat: Double, val lon: Double)

object Geo {
    private const val R = 6371000.0

    fun dist(a: LL, b: LL): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * R * atan2(sqrt(h), sqrt(1 - h))
    }

    fun bearing(a: LL, b: LL): Double {
        val la1 = Math.toRadians(a.lat)
        val la2 = Math.toRadians(b.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val y = sin(dLon) * cos(la2)
        val x = cos(la1) * sin(la2) - sin(la1) * cos(la2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    /** Distância do ponto p ao segmento a-b (metros) e a fração t ao longo do segmento. */
    fun pointSeg(p: LL, a: LL, b: LL): Pair<Double, Double> {
        val k = cos(Math.toRadians(p.lat))
        val ax = (a.lon - p.lon) * k; val ay = a.lat - p.lat
        val bx = (b.lon - p.lon) * k; val by = b.lat - p.lat
        val dx = bx - ax; val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
        val cx = ax + t * dx; val cy = ay + t * dy
        return Pair(sqrt(cx * cx + cy * cy) * 111_320.0, t)
    }

    /** Polyline com precisão 1e6 (formato do Valhalla). */
    fun decode6(s: String): List<LL> {
        val out = ArrayList<LL>()
        var i = 0; var lat = 0L; var lon = 0L
        while (i < s.length) {
            var shift = 0; var res = 0L; var b: Int
            do { b = s[i++].code - 63; res = res or ((b and 0x1f).toLong() shl shift); shift += 5 } while (b >= 0x20)
            lat += if (res and 1L != 0L) (res shr 1).inv() else res shr 1
            shift = 0; res = 0L
            do { b = s[i++].code - 63; res = res or ((b and 0x1f).toLong() shl shift); shift += 5 } while (b >= 0x20)
            lon += if (res and 1L != 0L) (res shr 1).inv() else res shr 1
            out.add(LL(lat / 1e6, lon / 1e6))
        }
        return out
    }
}
