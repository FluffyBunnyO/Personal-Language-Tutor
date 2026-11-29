package app.profe.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import app.profe.core.TutorText
import java.util.Locale

/**
 * Reads tutor messages aloud. Spanish parts use a Spanish voice matching the chosen dialect;
 * parts the tutor tagged as explanation (<exp>…</exp>) use a voice for the explanation language.
 * Symbols like "(", "…" or emoji are stripped so they aren't read out.
 */
class Tts(context: Context) : TextToSpeech.OnInitListener {
    private val tts = TextToSpeech(context.applicationContext, this)
    private var ready = false
    private var pending: Pair<String, Float>? = null
    var locale: Locale = Locale.forLanguageTag("es-MX")
    var explanationLocale: Locale = Locale.US

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        pending?.let { (t, r) -> speak(t, r) }
        pending = null
    }

    fun speak(text: String, rate: Float) {
        if (!ready) { pending = text to rate; return }
        tts.setSpeechRate(rate)
        TutorText.speech(text).forEachIndexed { i, seg ->
            // The language is captured per utterance, so switching between queued parts is safe.
            setLanguage(if (seg.explanation) explanationLocale else locale)
            tts.speak(seg.text, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "profe-$i-${seg.text.hashCode()}")
        }
    }

    private fun setLanguage(l: Locale) {
        val r = tts.setLanguage(l)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.forLanguageTag(l.language))
        }
    }

    fun stop() { if (ready) tts.stop() }
    fun shutdown() = tts.shutdown()

    companion object {
        fun localeTag(dialect: String): String = when {
            dialect.contains("Spain", true) -> "es-ES"
            dialect.contains("Argentin", true) -> "es-AR"
            dialect.contains("Colombia", true) -> "es-CO"
            dialect.contains("Caribbean", true) -> "es-US"
            else -> "es-MX"
        }

        /** Voice for the explanation language setting, e.g. "English" → en-US, "French" → fr. */
        fun explanationLocale(language: String): Locale {
            val l = language.trim()
            if (l.isEmpty() || l.contains("english", true)) return Locale.US
            if (l.contains("spanish", true)) return Locale.forLanguageTag("es")
            return Locale.getAvailableLocales()
                .firstOrNull { it.getDisplayLanguage(Locale.ENGLISH).equals(l, ignoreCase = true) }
                ?.let { Locale.forLanguageTag(it.language) }
                ?: Locale.US
        }
    }
}
