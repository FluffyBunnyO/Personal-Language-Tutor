package app.profe.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.profe.ProfeApp
import app.profe.core.ProfeRepository
import app.profe.core.TutorException
import app.profe.core.TutorText
import app.profe.core.WordInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val EXP = "exp"

/** One line of tutor text: <exp> parts in italics (and marked so taps on them are ignored), plus **bold**. */
fun tutorLine(line: String, expColor: Color): AnnotatedString = buildAnnotatedString {
    TutorText.segments(line).forEach { seg ->
        if (seg.explanation) {
            pushStringAnnotation(EXP, "1")
            withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = expColor)) { append(markdown(seg.text)) }
            pop()
        } else {
            append(markdown(seg.text))
        }
    }
}

/** Text where tapping a word (outside <exp> parts) reports the word and its character range. */
@Composable
fun TappableText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    highlight: IntRange? = null,
    onWord: ((word: String, range: IntRange) -> Unit)? = null,
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val hl = MaterialTheme.colorScheme.tertiaryContainer
    val shown = remember(text, highlight, hl) {
        if (highlight == null || highlight.last >= text.length) text
        else buildAnnotatedString {
            append(text)
            addStyle(SpanStyle(background = hl), highlight.first, highlight.last + 1)
        }
    }
    val currentOnWord by rememberUpdatedState(onWord)
    Text(
        shown,
        modifier = if (onWord == null) modifier else modifier.pointerInput(text) {
            detectTapGestures { pos ->
                val l = layout ?: return@detectTapGestures
                val range = TutorText.wordAt(text.text, l.getOffsetForPosition(pos)) ?: return@detectTapGestures
                if (text.getStringAnnotations(EXP, range.first, range.last + 1).isNotEmpty()) return@detectTapGestures
                currentOnWord?.invoke(text.text.substring(range), range)
            }
        },
        style = style,
        color = color,
        onTextLayout = { layout = it },
    )
}

/** State + logic for the tap-a-word popup. Checks your deck first, then asks Claude (results cached per sentence). */
class WordLookup(private val app: ProfeApp, private val lessonId: String?, private val scope: CoroutineScope) {
    data class Target(val word: String, val sentence: String, val messageAt: Long, val line: Int, val range: IntRange)

    var target by mutableStateOf<Target?>(null)
        private set
    var info by mutableStateOf<WordInfo?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var added by mutableStateOf(false)
        private set

    private val cache = mutableMapOf<String, WordInfo>()
    private var job: Job? = null

    /** The lesson's language (falls back to the active course). */
    private val language: String
        get() {
            val st = app.repo.state.value
            return st.lessons.firstOrNull { it.id == lessonId }?.language ?: st.activeCourse?.language ?: "Spanish"
        }

    fun open(t: Target) {
        job?.cancel()
        target = t
        info = null
        error = null
        added = false
        loading = false
        val lang = language
        val deck = app.repo.state.value.vocabFor(lang).firstOrNull { ProfeRepository.norm(it.spanish) == ProfeRepository.norm(t.word) }
        if (deck != null) {
            info = WordInfo(word = t.word, lemma = deck.spanish, translation = deck.english, example = deck.example,
                explanation = "Already in your word deck.")
            return
        }
        val key = lang + "|" + t.word.lowercase() + "|" + t.sentence
        cache[key]?.let { info = it; return }
        loading = true
        job = scope.launch {
            try {
                val st = app.repo.state.value
                val s = st.settings
                val (result, usage) = withContext(Dispatchers.IO) {
                    app.tutor.lookup(s.model, lang, st.course(lang).variety, t.word, t.sentence, s.explanationLanguage)
                }
                cache[key] = result
                lessonId?.let { app.repo.addUsage(it, s.model, usage) }
                if (target == t) info = result
            } catch (e: TutorException) {
                if (target == t) error = e.message
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (target == t) error = "Couldn't look that up: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                if (target == t) loading = false
            }
        }
    }

    fun close() {
        job?.cancel()
        target = null
    }

    fun isInDeck(): Boolean {
        val i = info ?: return false
        val vocab = app.repo.state.value.vocabFor(language)
        return vocab.any { ProfeRepository.norm(it.spanish) == ProfeRepository.norm(i.lemma.ifBlank { i.word }) }
    }

    suspend fun addToDeck() {
        val i = info ?: return
        app.repo.addWord(language, i.lemma.ifBlank { i.word }, i.translation, i.example)
        added = true
    }
}

@Composable
fun WordLookupDialog(lookup: WordLookup, onSpeak: (String) -> Unit) {
    val t = lookup.target ?: return
    val scope = rememberCoroutineScope()
    val info = lookup.info
    AlertDialog(
        onDismissRequest = { lookup.close() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.word, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
                TextButton(onClick = { onSpeak(info?.lemma?.ifBlank { null } ?: t.word) }) { Text("🔊") }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when {
                    lookup.loading -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("Looking it up…")
                    }
                    lookup.error != null -> Text(lookup.error ?: "", color = MaterialTheme.colorScheme.error)
                    info != null -> {
                        val meta = listOfNotNull(
                            info.lemma.takeIf { it.isNotBlank() && !it.equals(t.word, ignoreCase = true) },
                            info.partOfSpeech.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(info.translation, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        if (info.explanation.isNotBlank()) Text(info.explanation, style = MaterialTheme.typography.bodyMedium)
                        if (info.example.isNotBlank()) Text("“${info.example}”", style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { lookup.close() }) { Text("Close") } },
        dismissButton = {
            when {
                lookup.added -> TextButton(onClick = {}, enabled = false) { Text("✓ Added") }
                info != null && !lookup.isInDeck() ->
                    TextButton(onClick = { scope.launch { lookup.addToDeck() } }) { Text("+ Add to my words") }
            }
        },
    )
}
