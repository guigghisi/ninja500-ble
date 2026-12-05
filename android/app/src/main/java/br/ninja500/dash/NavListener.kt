package br.ninja500.dash

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Lê a notificação de navegação do Waze e do Google Maps (próxima manobra,
 * distância, rua e a seta) para mostrar no painel e na faixa.
 */
class NavListener : NotificationListenerService() {

    private val apps = mapOf("com.waze" to "Waze", "com.google.android.apps.maps" to "Maps")

    override fun onListenerConnected() {
        try { activeNotifications?.forEach { onNotificationPosted(it) } } catch (_: Exception) {}
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName.contains("radarbot", ignoreCase = true)) {
            val ex = sbn.notification.extras
            val t = listOfNotNull(
                ex.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
                ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ).filter { it.isNotBlank() }.joinToString(" · ")
            BikeState.navDebug = "Radarbot: $t"
            if (t.isNotBlank()) Radars.setExternal(t)
            return
        }
        val app = apps[sbn.packageName] ?: return
        val n = sbn.notification
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val big = ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val sub = ex.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val ongoing = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0

        BikeState.navDebug = "$app ongoing=$ongoing\ntitle=$title\ntext=$text\nbig=$big\nsub=$sub\ncategory=${n.category}"
        if (!ongoing) { BikeState.changed(); return }

        val icon = try { n.getLargeIcon()?.loadDrawable(this)?.let { toBitmap(it) } } catch (_: Exception) { null }
        val line2 = listOfNotNull(big ?: text, sub).filter { it.isNotBlank() }.joinToString(" · ")
        BikeState.setNav(app, title, line2.ifBlank { null }, icon, sbn.key)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName.contains("radarbot", ignoreCase = true)) { Radars.setExternal(null); return }
        if (sbn.key == BikeState.navKey) BikeState.clearNav()
    }

    private fun toBitmap(d: Drawable): Bitmap {
        if (d is BitmapDrawable && d.bitmap != null) return d.bitmap
        val w = d.intrinsicWidth.takeIf { it > 0 } ?: 96
        val hgt = d.intrinsicHeight.takeIf { it > 0 } ?: 96
        val b = Bitmap.createBitmap(w, hgt, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        d.setBounds(0, 0, w, hgt)
        d.draw(c)
        return b
    }
}
