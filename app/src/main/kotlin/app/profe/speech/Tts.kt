package app.profe.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Reads tutor messages aloud with a Spanish voice matching the chosen dialect. */
class Tts(context: Context) : TextToSpeech.OnInitListener {
    private val tts = TextToSpeech(context.applicationContext, this)
    private var ready = false
    private var pending: Pair<String, Float>? = null
    var locale: Locale = Locale.forLanguageTag("es-MX")

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        pending?.let { (t, r) -> speak(t, r) }
        pending = null
    }

    fun speak(text: String, rate: Float) {
        if (!ready) { pending = text to rate; return }
        val result = tts.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.forLanguageTag("es"))
        }
        tts.setSpeechRate(rate)
        tts.speak(clean(text), TextToSpeech.QUEUE_FLUSH, null, "profe-${text.hashCode()}")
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

        fun clean(text: String) = text
            .replace("**", "")
            .replace("✏️", "")
            .replace("💡", "")
            .replace(" — ", ". ")
            .replace(Regex("[\\p{So}\\p{Cn}]"), "")
            .trim()
    }
}
