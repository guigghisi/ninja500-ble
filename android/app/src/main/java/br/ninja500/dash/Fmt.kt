package br.ninja500.dash

import java.util.Locale

object Fmt {
    fun gear(g: Int?) = when (g) { null -> "–"; 0 -> "N"; else -> g.toString() }
    fun int(v: Int?) = v?.toString() ?: "–"
    fun temp(v: Int?) = if (v == null) "–" else "$v°"
    fun volt(v: Float?) = if (v == null) "–" else String.format(Locale.US, "%.1f V", v)
    fun pct(v: Float?) = if (v == null) "–" else String.format(Locale.US, "%.0f %%", v)
    fun km(v: Double) = String.format(Locale.US, "%.1f km", v)
    fun dur(ms: Long): String {
        val s = ms / 1000
        return String.format(Locale.US, "%d:%02d", s / 3600, (s / 60) % 60)
    }
    fun avg(km: Double, ms: Long) = if (ms < 10_000) "–" else String.format(Locale.US, "%.0f km/h", km / (ms / 3_600_000.0))
}
