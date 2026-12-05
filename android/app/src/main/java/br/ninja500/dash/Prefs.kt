package br.ninja500.dash

import android.content.Context

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("dash", Context.MODE_PRIVATE)

    fun mac(c: Context): String? = sp(c).getString("mac", null)
    fun setMac(c: Context, v: String?) = sp(c).edit().putString("mac", v).apply()

    fun overlayAuto(c: Context) = sp(c).getBoolean("overlayAuto", true)
    fun setOverlayAuto(c: Context, v: Boolean) = sp(c).edit().putBoolean("overlayAuto", v).apply()

    fun overlayY(c: Context) = sp(c).getInt("overlayY", 80)
    fun setOverlayY(c: Context, v: Int) = sp(c).edit().putInt("overlayY", v).apply()

    fun mapOn(c: Context) = sp(c).getBoolean("mapOn", true)
    fun setMapOn(c: Context, v: Boolean) = sp(c).edit().putBoolean("mapOn", v).apply()

    fun voiceOn(c: Context) = sp(c).getBoolean("voiceOn", true)
    fun setVoiceOn(c: Context, v: Boolean) = sp(c).edit().putBoolean("voiceOn", v).apply()

    fun radarsOn(c: Context) = sp(c).getBoolean("radarsOn", true)
    fun setRadarsOn(c: Context, v: Boolean) = sp(c).edit().putBoolean("radarsOn", v).apply()
}
