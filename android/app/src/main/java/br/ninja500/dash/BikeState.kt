package br.ninja500.dash

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.CopyOnWriteArrayList

/** Estado compartilhado: dados da moto, computador de bordo e navegação. */
object BikeState {
    @Volatile var status = "desconectado"
    @Volatile var connected = false
    @Volatile var rpm: Int? = null
    @Volatile var kmh: Int? = null
    @Volatile var gear: Int? = null
    @Volatile var throttle: Float? = null
    @Volatile var water: Int? = null
    @Volatile var air: Int? = null
    @Volatile var battery: Float? = null
    @Volatile var vin: String? = null
    @Volatile var frames = 0L

    // computador de bordo
    @Volatile var tripKm = 0.0
    @Volatile var engineMs = 0L
    @Volatile var movingMs = 0L
    @Volatile var maxKmh = 0
    @Volatile var maxRpm = 0
    private var lastMidTs = 0L

    // navegação (lida da notificação do Waze / Google Maps)
    @Volatile var navApp: String? = null
    @Volatile var navTitle: String? = null
    @Volatile var navText: String? = null
    @Volatile var navIcon: Bitmap? = null
    @Volatile var navKey: String? = null
    @Volatile var navTs = 0L
    @Volatile var navDebug = "nenhuma notificação de navegação recebida ainda"

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    @Volatile private var pending = false

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    fun changed() {
        if (pending) return
        pending = true
        main.postDelayed({ pending = false; listeners.forEach { it() } }, 100)
    }

    fun setStatus(s: String, conn: Boolean = connected) {
        status = s; connected = conn; changed()
    }

    fun onFrame(d: ByteArray) {
        frames++
        fun u(i: Int) = if (i < d.size) d[i].toInt() and 0xFF else -1
        when (u(0)) {
            0x4A -> if (d.size > 14) {
                val r = ((u(11) and 0x7F) shl 8) or u(12)
                val k = ((u(9) and 0x01) shl 8) or u(10)
                rpm = r; kmh = k
                gear = u(13) and 0x0F
                throttle = u(14) * 0.3921569f
                trip(k, r)
            }
            0x41 -> if (d.size > 14 && u(14) != 0xFF) battery = u(14) * 20f / 256f
            0x45 -> if (d.size > 20) {
                water = if (u(17) == 0xFF) null else u(17) - 40
                air = if (u(20) == 0xFF) null else u(20) - 40
            }
            0x03 -> vin = Kawi.parseVin(d) ?: vin
            else -> return
        }
        changed()
    }

    private fun trip(k: Int, r: Int) {
        val now = SystemClock.elapsedRealtime()
        if (lastMidTs > 0) {
            val dt = now - lastMidTs
            if (dt in 1..2000) {
                tripKm += k * dt / 3_600_000.0
                if (r > 0) engineMs += dt
                if (k > 0) movingMs += dt
            }
        }
        lastMidTs = now
        if (k in (maxKmh + 1)..249) maxKmh = k
        if (r in (maxRpm + 1)..15999) maxRpm = r
    }

    fun resetTrip() {
        tripKm = 0.0; engineMs = 0; movingMs = 0; maxKmh = 0; maxRpm = 0; lastMidTs = 0
        changed()
    }

    fun clearLive() {
        rpm = null; kmh = null; gear = null; throttle = null; lastMidTs = 0
        changed()
    }

    fun setNav(app: String, title: String?, text: String?, icon: Bitmap?, key: String) {
        navApp = app; navTitle = title; navText = text; navIcon = icon; navKey = key
        navTs = SystemClock.elapsedRealtime()
        changed()
    }

    fun clearNav() {
        navApp = null; navTitle = null; navText = null; navIcon = null; navKey = null; navTs = 0
        changed()
    }

    val navActive get() = navTs > 0
}
