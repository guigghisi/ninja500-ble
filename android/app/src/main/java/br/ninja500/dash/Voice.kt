package br.ninja500.dash

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Voz em português; sai como "guia de navegação" (abaixa a música no fone/intercomunicador). */
object Voice {
    private var tts: TextToSpeech? = null
    @Volatile var enabled = true

    fun init(c: Context) {
        if (tts != null) return
        tts = TextToSpeech(c.applicationContext) { st ->
            if (st == TextToSpeech.SUCCESS) {
                tts?.language = Locale("pt", "BR")
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
            }
        }
    }

    fun say(s: String) {
        if (enabled && s.isNotBlank()) tts?.speak(s, TextToSpeech.QUEUE_ADD, null, "v" + System.nanoTime())
    }
}
