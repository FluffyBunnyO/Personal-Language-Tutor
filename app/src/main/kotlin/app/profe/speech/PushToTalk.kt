package app.profe.speech

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Hold-to-talk speech input. Recording continues while the button is held: if the recognizer ends a
 * segment on a pause (slow speakers!), it's restarted and the text keeps accumulating. Releasing stops
 * listening and delivers everything heard. Must be used from the main thread.
 */
class PushToTalk(
    context: Context,
    private val onUpdate: (String) -> Unit,
    private val onDone: (String) -> Unit,
    private val onError: (String) -> Unit,
) : RecognitionListener {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var holding = false
    private var listening = false
    private var finished = true
    private var failuresInARow = 0
    private val committed = StringBuilder()
    private var partial = ""
    private var tag = "es-MX"

    /** Starts listening; false if speech recognition isn't available. */
    fun start(localeTag: String): Boolean {
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            onError("Speech recognition isn't available on this phone.")
            return false
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(appContext).also { it.setRecognitionListener(this) }
        }
        main.removeCallbacksAndMessages(null)
        tag = localeTag
        committed.setLength(0)
        partial = ""
        failuresInARow = 0
        holding = true
        finished = false
        begin()
        return true
    }

    private fun begin() {
        if (!holding) return
        listening = true
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            // Hints only (many recognizers ignore them); the restart loop is what really keeps it going.
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 10_000L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 10_000L)
        recognizer?.startListening(intent)
    }

    /** Finger lifted: stop and deliver the text (after the recognizer's final result, or a timeout). */
    fun release() {
        if (finished) return
        holding = false
        if (listening) recognizer?.stopListening() else finish()
        main.postDelayed({
            if (!finished) {
                recognizer?.cancel()
                listening = false
                finish()
            }
        }, 3_000)
    }

    private fun current(): String = (committed.toString() + " " + partial).trim()

    private fun commit(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        if (committed.isNotEmpty()) committed.append(' ')
        committed.append(t)
    }

    private fun finish() {
        if (finished) return
        finished = true
        val text = current()
        partial = ""
        onDone(text)
    }

    override fun onPartialResults(partialResults: Bundle?) {
        val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        if (p.isNotBlank()) partial = p
        onUpdate(current())
    }

    override fun onResults(results: Bundle?) {
        listening = false
        failuresInARow = 0
        val r = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        commit(r.ifBlank { partial })
        partial = ""
        onUpdate(current())
        if (holding) main.post { begin() } else finish()
    }

    override fun onError(error: Int) {
        listening = false
        commit(partial) // keep what was heard in the interrupted segment
        partial = ""
        val recoverable = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
            error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT
        when {
            holding && recoverable && ++failuresInARow <= 8 ->
                main.postDelayed({ begin() }, if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 300L else 80L)
            holding -> {
                holding = false
                onError(message(error))
                finish()
            }
            else -> finish()
        }
    }

    private fun message(error: Int) = when (error) {
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is needed for voice input."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Voice input needs an internet connection."
        SpeechRecognizer.ERROR_AUDIO -> "Couldn't access the microphone."
        else -> "Voice input stopped (error $error). Try again."
    }

    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onEvent(eventType: Int, params: Bundle?) {}

    fun destroy() {
        main.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer = null
    }
}
