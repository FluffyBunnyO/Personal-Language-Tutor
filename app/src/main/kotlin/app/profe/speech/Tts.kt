package app.profe.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import app.profe.core.Languages
import app.profe.core.TutorText
import java.util.Locale

/**
 * Reads tutor messages aloud. Target-language parts use a voice matching the course's language and variety;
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
        /** Voice for the target language + variety. */
        fun localeFor(language: String, variety: String): Locale = Locale.forLanguageTag(Languages.localeTag(language, variety))

        /** Voice for the explanation language setting, e.g. "English" → en-US. */
        fun explanationLocale(language: String): Locale = Locale.forLanguageTag(Languages.explanationLocaleTag(language))
    }
}
