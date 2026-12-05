package br.ninja500.dash

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Navegação própria: acompanha a posição na rota, fala as manobras e recalcula. */
object NavEngine {
    @Volatile var route: Router.Route? = null
    @Volatile var version = 0
    @Volatile var next = 0
    @Volatile var distToNext = 0.0
    @Volatile var remainM = 0.0
    @Volatile var remainSec = 0.0
    @Volatile var arrived = false
    @Volatile var rerouting = false

    private var cum = DoubleArray(0)
    private var nearest = 0
    private var offCount = 0
    private var lastReroute = 0L
    private var spokenAlert = -1
    private var spokenPre = -1
    private val main = Handler(Looper.getMainLooper())

    val active get() = route != null

    fun start(r: Router.Route, announce: Boolean = true) {
        cum = DoubleArray(r.pts.size)
        for (i in 1 until r.pts.size) cum[i] = cum[i - 1] + Geo.dist(r.pts[i - 1], r.pts[i])
        route = r
        nearest = 0; offCount = 0; spokenAlert = -1; spokenPre = -1; arrived = false
        next = if (r.man.size > 1) 1 else 0
        distToNext = if (r.man.size > 1) cum[r.man[1].begin.coerceIn(0, cum.size - 1)] else 0.0
        remainM = cum.lastOrNull() ?: 0.0
        remainSec = r.sec
        version++
        if (announce) Voice.say(r.man.firstOrNull()?.verbalPre ?: "Rota iniciada")
        BikeState.changed()
    }

    fun stop() {
        route = null; version++; rerouting = false
        BikeState.changed()
    }

    fun update(p: LL, speedMs: Float) {
        val r = route ?: return
        if (r.pts.size < 2) return
        var best = Double.MAX_VALUE; var bi = nearest; var bt = 0.0
        val from = max(0, nearest - 5)
        val to = min(r.pts.size - 2, nearest + 400)
        for (i in from..to) {
            val (d, t) = Geo.pointSeg(p, r.pts[i], r.pts[i + 1])
            if (d < best) { best = d; bi = i; bt = t }
        }
        if (best > 60) {
            offCount++
            if (offCount >= 3) reroute(p)
            BikeState.changed()
            return
        }
        offCount = 0
        nearest = bi
        val along = cum[bi] + bt * (cum[bi + 1] - cum[bi])
        val total = cum.last()

        var n = r.man.indexOfFirst { it.begin > bi }
        if (n < 0) n = r.man.size - 1
        next = n
        distToNext = max(0.0, cum[r.man[n].begin.coerceIn(0, cum.size - 1)] - along)
        remainM = max(0.0, total - along)
        remainSec = if (total > 0) r.sec * remainM / total else 0.0

        val m = r.man[n]
        val preDist = max(60.0, speedMs * 7.0)
        if (distToNext <= preDist && spokenPre != n) {
            Voice.say(m.verbalPre ?: m.text); spokenPre = n
        } else if (distToNext in 300.0..800.0 && spokenAlert != n && spokenPre != n) {
            val alert = (m.verbalAlert ?: m.text).replaceFirstChar { it.lowercase(Locale("pt", "BR")) }
            Voice.say("Em ${roundDist(distToNext)}, $alert"); spokenAlert = n
        }
        if (remainM < 30 && !arrived) {
            arrived = true
            Voice.say("Você chegou ao destino")
        }
        BikeState.changed()
    }

    private fun reroute(p: LL) {
        val r = route ?: return
        val now = SystemClock.elapsedRealtime()
        if (rerouting || now - lastReroute < 15000) return
        rerouting = true; lastReroute = now
        Voice.say("Recalculando")
        Thread {
            try {
                val nr = Router.route(p, r.dest, r.destName)
                main.post { if (route != null) start(nr, announce = false) }
            } catch (_: Exception) {
            } finally { rerouting = false; BikeState.changed() }
        }.start()
    }

    private fun roundDist(m: Double): String =
        if (m >= 1000) String.format(Locale("pt", "BR"), "%.1f quilômetros", m / 1000)
        else "${((m / 50).roundToInt() * 50)} metros"

    fun fmtDist(m: Double): String =
        if (m >= 1000) String.format(Locale.US, "%.1f km", m / 1000) else "${((m / 10).roundToInt() * 10)} m"

    /** Seta para o tipo de manobra do Valhalla. */
    fun glyph(type: Int): String = when (type) {
        4, 5, 6 -> "🏁"
        9, 18, 20, 23 -> "↗"
        10 -> "→"
        11 -> "↘"
        12, 13 -> "↶"
        14 -> "↙"
        15 -> "←"
        16, 19, 21, 24 -> "↖"
        26, 27 -> "⟳"
        25 -> "⤨"
        else -> "↑"
    }
}
