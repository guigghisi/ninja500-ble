package br.ninja500.dash

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs

/** Faixa flutuante por cima do Waze/Maps com os dados da moto. */
class OverlayService : Service() {

    companion object {
        @Volatile var showing = false
        fun show(c: Context) {
            if (Settings.canDrawOverlays(c)) c.startService(Intent(c, OverlayService::class.java))
        }
        fun hide(c: Context) { c.stopService(Intent(c, OverlayService::class.java)) }
    }

    private lateinit var wm: WindowManager
    private lateinit var view: View
    private lateinit var lp: WindowManager.LayoutParams
    private val listener: () -> Unit = { render() }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WindowManager::class.java)
        view = LayoutInflater.from(this).inflate(R.layout.overlay, null)
        lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            y = Prefs.overlayY(this@OverlayService)
            x = 0
        }

        // arrastar para cima/baixo; toque abre o painel
        var startY = 0
        var touchY = 0f
        var moved = false
        view.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { startY = lp.y; touchY = e.rawY; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (e.rawY - touchY).toInt()
                    if (abs(dy) > 12) moved = true
                    if (moved) { lp.y = (startY + dy).coerceAtLeast(0); wm.updateViewLayout(view, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) Prefs.setOverlayY(this, lp.y)
                    else startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }
                else -> false
            }
        }

        wm.addView(view, lp)
        showing = true
        BikeState.addListener(listener)
        render()
    }

    override fun onDestroy() {
        BikeState.removeListener(listener)
        try { wm.removeView(view) } catch (_: Exception) {}
        showing = false
        super.onDestroy()
    }

    private fun render() {
        val s = BikeState
        view.findViewById<TextView>(R.id.oGear).text = Fmt.gear(s.gear)
        view.findViewById<TextView>(R.id.oSpeed).text = Fmt.int(s.kmh)
        view.findViewById<TextView>(R.id.oRpm).text = "${Fmt.int(s.rpm)} rpm"
        view.findViewById<TextView>(R.id.oWater).text = "💧${Fmt.temp(s.water)}"
        view.findViewById<TextView>(R.id.oBat).text = Fmt.volt(s.battery)
        view.alpha = if (s.connected) 1f else 0.6f
    }
}
