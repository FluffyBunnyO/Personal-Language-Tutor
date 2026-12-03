package app.profe.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.profe.ProfeApp
import app.profe.core.Exercise
import app.profe.core.ExerciseResult
import app.profe.core.LessonRecord
import app.profe.core.Practice
import app.profe.core.PracticeSet
import app.profe.core.Prompts
import app.profe.core.TutorException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A practice set: generated in one Claude call, then answered and graded entirely on the phone. */
class PracticeViewModel(private val app: ProfeApp, val lessonId: String) : ViewModel() {
    var set by mutableStateOf<PracticeSet?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var index by mutableIntStateOf(0)
        private set
    /** Result of the current exercise once checked (shows the feedback bar). */
    var checked by mutableStateOf<ExerciseResult?>(null)
        private set
    val results = mutableStateListOf<ExerciseResult>()
    var saving by mutableStateOf(false)
        private set
    var done by mutableStateOf(false)
        private set

    val lesson: LessonRecord? get() = app.repo.state.value.lessons.firstOrNull { it.id == lessonId }
    val current: Exercise? get() = set?.exercises?.getOrNull(index)
    val total: Int get() = set?.exercises?.size ?: 0
    val correctCount: Int get() = results.count { it.correct } + if (checked?.correct == true) 1 else 0

    init { generate() }

    fun generate() {
        val l = lesson ?: return
        loading = true
        error = null
        viewModelScope.launch {
            try {
                val st = app.repo.state.value
                val request = Prompts.practiceRequest(st, l.language, Practice.countFor(l.plannedMinutes), l.topic, app.repo.dueWords(l.language, 8))
                val (s, usage) = withContext(Dispatchers.IO) { app.tutor.practiceSet(l.model, l.language, request) }
                app.repo.addUsage(lessonId, l.model, usage)
                set = s
            } catch (e: CancellationException) {
                throw e
            } catch (e: TutorException) {
                error = e.message
            } catch (e: Exception) {
                error = "Couldn't prepare the exercises: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                loading = false
            }
        }
    }

    fun submit(result: ExerciseResult) {
        if (checked == null) checked = result
    }

    fun next() {
        val r = checked ?: return
        results.add(r)
        checked = null
        if (index + 1 >= total) finish() else index++
    }

    private fun finish() {
        val s = set ?: return
        saving = true
        error = null
        app.appScope.launch {
            try {
                app.repo.completePractice(lessonId, s, results.toList())
                app.onProgressChanged()
                done = true
            } catch (e: Exception) {
                error = "Couldn't save your results: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                saving = false
            }
        }
    }

    fun retrySave() = finish()

    fun quit() {
        app.appScope.launch {
            app.repo.abandonLesson(lessonId)
            app.onProgressChanged()
        }
    }
}
