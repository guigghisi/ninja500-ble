package br.ninja500.dash

import android.os.SystemClock
import kotlin.math.abs

/** Alertas de radar: base do OpenStreetMap + notificações do Radarbot (se ele publicar). */
object Radars {
    data class Cam(val ll: LL, val max: Int?)

    @Volatile var enabled = true
    @Volatile var cams: List<Cam> = emptyList()
    @Volatile var version = 0
    @Volatile var alert: Cam? = null
    @Volatile var alertDist = 0.0
    @Volatile var extText: String? = null   // texto da notificação do Radarbot
    @Volatile var extTs = 0L

    private var center: LL? = null
    @Volatile private var fetching = false
    private val announced = HashSet<LL>()

    val extActive get() = extText != null && SystemClock.elapsedRealtime() - extTs < 60_000

    fun update(p: LL, bearing: Float?) {
        if (!enabled) { alert = null; return }
        val c = center
        if (c == null || Geo.dist(c, p) > 10_000) fetch(p)
        var best: Cam? = null
        var bd = Double.MAX_VALUE
        for (cam in cams) {
            val d = Geo.dist(p, cam.ll)
            if (d > 500 || d >= bd) continue
            if (bearing != null && d > 40) {
                val b = Geo.bearing(p, cam.ll)
                val diff = abs(((b - bearing + 540) % 360) - 180)
                if (diff > 50) continue
            }
            best = cam; bd = d
        }
        alert = best
        alertDist = bd
        if (best != null && announced.add(best.ll)) {
            Voice.say("Radar à frente" + (best.max?.let { ", limite $it" } ?: ""))
        }
    }

    private fun fetch(p: LL) {
        if (fetching) return
        fetching = true
        center = p
        Thread {
            try {
                cams = Router.radars(p, 25_000)
                version++
            } catch (_: Exception) {
                center = null
            } finally {
                fetching = false
                BikeState.changed()
            }
        }.start()
    }

    fun setExternal(text: String?) {
        extText = text
        extTs = SystemClock.elapsedRealtime()
        BikeState.changed()
    }
}
