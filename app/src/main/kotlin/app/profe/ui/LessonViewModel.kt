package app.profe.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.profe.ProfeApp
import app.profe.core.ChatMessage
import app.profe.core.LessonRecord
import app.profe.core.Prompts
import app.profe.core.Speaker
import app.profe.core.TutorException
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class LessonOutcome { COMPLETED, ABANDONED }

class LessonViewModel(private val app: ProfeApp, val lessonId: String) : ViewModel() {
    private val repo = app.repo

    /** Full transcript including hidden lines (kickoff, app time notes). */
    val messages = mutableStateListOf<ChatMessage>()
    var streaming by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var finishing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var outcome by mutableStateOf<LessonOutcome?>(null)
        private set
    /** Increments on every new tutor reply; the screen uses it to trigger read-aloud. */
    var tutorReplies by mutableIntStateOf(0)
        private set

    private var job: Job? = null

    /** Tap-a-word popup state; lookups are billed to this lesson. */
    val lookup = WordLookup(app, lessonId, viewModelScope)

    val lesson: LessonRecord? get() = repo.state.value.lessons.firstOrNull { it.id == lessonId }

    /**
     * Fixed for the whole lesson so the system prompt stays byte-identical and prompt-cached:
     * the notes are written "as of" the lesson start, with review words picked once.
     */
    private val systemBlocks: List<String> by lazy {
        val l = lesson!!
        val state = repo.state.value
        listOfNotNull(
            Prompts.tutorRules(l.language),
            if (l.guided) Prompts.guidedRules(l.language) else null,
            Prompts.lessonContext(
                state, l,
                Instant.ofEpochMilli(l.startedAt).atZone(ZoneId.systemDefault()),
                app.repo.dueWords(l.language, 8),
            ),
        )
    }

    init {
        messages.addAll(repo.transcript(lessonId))
        if (lesson != null && messages.none { it.speaker == Speaker.TUTOR }) {
            viewModelScope.launch {
                if (messages.isEmpty()) add(ChatMessage(Speaker.STUDENT, Prompts.KICKOFF, System.currentTimeMillis(), hidden = true))
                requestReply()
            }
        }
    }

    private suspend fun add(m: ChatMessage) {
        repo.addMessage(lessonId, m)
        messages.add(m)
    }

    fun send(text: String) {
        val t = text.trim()
        if (busy || finishing || t.isEmpty()) return
        busy = true
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            add(ChatMessage(Speaker.STUDENT, t, now))
            timeNote(now)?.let { add(ChatMessage(Speaker.APP, it, now, hidden = true)) }
            requestReply()
        }
    }

    /** Re-asks for a reply after an error (the learner's last message is already saved). */
    fun retry() {
        if (busy || finishing) return
        busy = true
        viewModelScope.launch { requestReply() }
    }

    private fun timeNote(now: Long): String? {
        val l = lesson ?: return null
        val remainingSec = l.plannedMinutes * 60 - (now - l.startedAt) / 1000
        val notes = messages.filter { it.speaker == Speaker.APP }.map { it.text }
        val timeUpSent = Prompts.TIME_UP_NOTE in notes
        val almostSent = notes.any { it.contains("minutes of the lesson are left") }
        return when {
            remainingSec <= 0 && !timeUpSent -> Prompts.TIME_UP_NOTE
            remainingSec in 1..120 && l.plannedMinutes >= 10 && !almostSent && !timeUpSent ->
                Prompts.almostDoneNote(((remainingSec + 59) / 60).toInt())
            else -> null
        }
    }

    private fun requestReply() {
        val l = lesson ?: run { busy = false; return }
        busy = true
        error = null
        job = viewModelScope.launch {
            val sb = StringBuilder()
            streaming = ""
            try {
                val result = withContext(Dispatchers.IO) {
                    app.tutor.reply(
                        model = l.model,
                        systemBlocks = systemBlocks,
                        history = messages.toList(),
                        onText = { delta -> sb.append(delta); streaming = sb.toString() },
                        isCancelled = { !isActive },
                    )
                }
                repo.addUsage(lessonId, l.model, result.usage)
                if (result.text.isBlank()) {
                    error = "Profe didn't answer that one. Try rephrasing."
                } else {
                    add(ChatMessage(Speaker.TUTOR, result.text, System.currentTimeMillis()))
                    tutorReplies++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: TutorException) {
                error = e.message
            } catch (e: Exception) {
                error = "Something went wrong: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                streaming = null
                busy = false
            }
        }
    }

    /** Ends the lesson: writes the report (memory, vocab, mistakes) and updates streak, widget and reminders. */
    fun finish() {
        if (finishing) return
        job?.cancel()
        val l = lesson ?: return
        if (l.studentMessages == 0) {
            viewModelScope.launch {
                repo.abandonLesson(lessonId)
                app.onProgressChanged()
                outcome = LessonOutcome.ABANDONED
            }
            return
        }
        finishing = true
        error = null
        // App scope: the report still gets saved if the user leaves the screen meanwhile.
        app.appScope.launch {
            try {
                val transcript = messages.toList()
                val (report, usage) = withContext(Dispatchers.IO) {
                    app.tutor.report(l.model, repo.state.value, l, transcript)
                }
                repo.addUsage(lessonId, l.model, usage)
                repo.completeLesson(lessonId, report)
                app.onProgressChanged()
                outcome = LessonOutcome.COMPLETED
            } catch (e: TutorException) {
                error = e.message
            } catch (e: Exception) {
                error = "Couldn't save the lesson: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                finishing = false
            }
        }
    }
}
