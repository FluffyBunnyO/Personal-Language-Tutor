package app.profe.core

import java.time.ZoneId
import java.util.UUID

/** Domain operations on top of [ProfeStore]. Pure state transitions live in the companion so they're testable. */
class ProfeRepository(
    val store: ProfeStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    val state get() = store.state

    suspend fun startLesson(
        plannedMinutes: Int, topic: String, voiceMode: Boolean, language: String,
        style: String = LessonStyle.CONVERSATION,
    ): LessonRecord {
        val guided = style == LessonStyle.GUIDED
        val now = clock()
        val lesson = LessonRecord(
            id = UUID.randomUUID().toString(),
            startedAt = now,
            plannedMinutes = plannedMinutes,
            topic = topic,
            model = store.state.value.settings.model,
            language = language,
            voiceMode = voiceMode,
            guided = guided,
            practice = style == LessonStyle.PRACTICE,
        )
        store.update { s ->
            // One lesson in progress per language; an older unfinished one is marked abandoned.
            val lessons = s.lessons.map {
                if (it.status == LessonStatus.IN_PROGRESS && it.language == language) it.copy(status = LessonStatus.ABANDONED) else it
            }
            s.copy(
                // Remember the chosen style for next time.
                settings = s.settings.copy(courses = s.settings.courses.map { if (it.language == language) it.copy(guided = guided, style = style) else it }),
                lessons = lessons + lesson,
                signals = ReminderPlanner.pruneSignals(s.signals, now) + ReminderSignal(now, SignalType.LESSON_STARTED),
            )
        }
        return lesson
    }

    fun transcript(lessonId: String) = store.transcript(lessonId)

    suspend fun addMessage(lessonId: String, message: ChatMessage) {
        store.appendMessage(lessonId, message)
        store.update { s ->
            s.copy(lessons = s.lessons.map {
                if (it.id != lessonId) it
                else it.copy(
                    lastActivityAt = message.at,
                    studentMessages = it.studentMessages + if (message.speaker == Speaker.STUDENT && !message.hidden) 1 else 0,
                )
            })
        }
    }

    suspend fun addUsage(lessonId: String, model: String, usage: TokenUsage) = store.update { s ->
        s.copy(lessons = s.lessons.map {
            if (it.id != lessonId) it
            else it.copy(usage = it.usage + usage, costUsd = it.costUsd + Models.costUsd(model, usage))
        })
    }

    suspend fun completeLesson(lessonId: String, report: LessonReport) =
        store.update { applyReport(it, lessonId, report, clock()) }

    /** Saves a finished practice set: transcript lines for history, then results into mistakes / deck / streak. */
    suspend fun completePractice(lessonId: String, set: PracticeSet, results: List<ExerciseResult>) {
        set.exercises.zip(results).forEach { (e, r) ->
            val t = clock()
            store.appendMessage(lessonId, ChatMessage(Speaker.TUTOR, Practice.describe(e), t))
            val answer = if (e.type == ExerciseType.MATCH_PAIRS) "${if (r.mistakes == 0) "no" else r.mistakes} wrong tries" else r.response
            val shown = (if (r.correct) "✓ " else "✗ ") + answer +
                if (!r.correct && e.type != ExerciseType.MATCH_PAIRS) "  (answer: ${Practice.spokenAnswer(e).ifBlank { e.answer }})" else ""
            store.appendMessage(lessonId, ChatMessage(Speaker.STUDENT, shown, t))
        }
        store.update { Practice.apply(it, lessonId, set, results, clock()) }
    }

    suspend fun abandonLesson(lessonId: String) = store.update { s ->
        s.copy(lessons = s.lessons.map {
            if (it.id == lessonId && it.status == LessonStatus.IN_PROGRESS)
                it.copy(status = LessonStatus.ABANDONED, endedAt = it.lastActivityAt) else it
        })
    }

    suspend fun recordSignal(type: SignalType) {
        val now = clock()
        store.update { s -> s.copy(signals = ReminderPlanner.pruneSignals(s.signals, now) + ReminderSignal(now, type)) }
    }

    suspend fun updateSettings(block: (Settings) -> Settings) = store.update { it.copy(settings = block(it.settings)) }

    suspend fun updateMemory(language: String, text: String) = store.update {
        it.copy(profiles = it.profiles + (language to it.profileFor(language).copy(memory = text, updatedAt = clock())))
    }

    // ---- Courses (languages) ------------------------------------------------------------------

    suspend fun completeOnboarding(name: String, explanationLanguage: String, courses: List<Course>) = store.update {
        it.copy(settings = it.settings.copy(
            learnerName = name.trim(),
            explanationLanguage = explanationLanguage.trim().ifBlank { "English" },
            courses = courses,
            activeLanguage = courses.first().language,
        ))
    }

    /** Adds a language, or updates its variety if it's already there. Re-adding a removed language restores its history. */
    suspend fun upsertCourse(course: Course) = store.update { s ->
        val existing = s.settings.courses.indexOfFirst { it.language == course.language }
        val courses = if (existing >= 0) s.settings.courses.toMutableList().also { it[existing] = course } else s.settings.courses + course
        s.copy(settings = s.settings.copy(courses = courses, activeLanguage = s.settings.activeLanguage.ifBlank { course.language }))
    }

    /** Hides a language. Its lessons and words are kept, so adding it back restores them. */
    suspend fun removeCourse(language: String) = store.update { s ->
        val courses = s.settings.courses.filterNot { it.language == language }
        if (courses.isEmpty()) s
        else s.copy(settings = s.settings.copy(
            courses = courses,
            activeLanguage = if (s.settings.activeLanguage == language) courses.first().language else s.settings.activeLanguage,
        ))
    }

    suspend fun setActiveLanguage(language: String) = store.update { it.copy(settings = it.settings.copy(activeLanguage = language)) }

    suspend fun reviewWord(id: String, grade: Grade) = store.update { s ->
        s.copy(vocab = s.vocab.map { if (it.id == id) it.copy(srs = Srs.review(it.srs, grade, clock())) else it })
    }

    suspend fun deleteWord(id: String) = store.update { s -> s.copy(vocab = s.vocab.filterNot { it.id == id }) }

    suspend fun addWord(language: String, term: String, meaning: String, example: String = "") = store.update { s ->
        if (s.vocab.any { it.language == language && norm(it.spanish) == norm(term) }) s
        else s.copy(vocab = s.vocab + VocabItem(UUID.randomUUID().toString(), term.trim(), meaning.trim(), example.trim(), clock(),
            SrsState(dueAt = clock()), language))
    }

    fun dueWords(language: String, limit: Int = Int.MAX_VALUE): List<VocabItem> = dueWords(store.state.value, language, clock(), limit)

    fun streak(zone: ZoneId = ZoneId.systemDefault()) =
        Stats.streak(store.state.value.lessons, Stats.localDate(clock(), zone), zone)

    companion object {
        fun norm(s: String) = s.trim().lowercase()
            .removePrefix("el ").removePrefix("la ").removePrefix("los ").removePrefix("las ")
            .replace(Regex("[¡!¿?.,]"), "").trim()

        fun dueWords(state: AppState, language: String, now: Long, limit: Int): List<VocabItem> =
            state.vocab.filter { it.language == language && it.srs.dueAt <= now }.sortedBy { it.srs.dueAt }.take(limit)

        /** Folds a lesson report into long-term memory: profile, level history, vocab deck, mistake patterns. */
        fun applyReport(s: AppState, lessonId: String, report: LessonReport, now: Long): AppState {
            val lesson = s.lessons.firstOrNull { it.id == lessonId } ?: return s
            val lang = lesson.language

            val knownWords = s.vocab.filter { it.language == lang }.map { norm(it.spanish) }.toMutableSet()
            val newWords = report.newVocabulary.filter { it.spanish.isNotBlank() && knownWords.add(norm(it.spanish)) }.map {
                VocabItem(UUID.randomUUID().toString(), it.spanish.trim(), it.english.trim(), it.example.trim(), now,
                    SrsState(dueAt = Srs.newCardDueAt(now)), lang)
            }

            val mistakes = s.mistakes.toMutableList()
            report.mistakes.filter { it.pattern.isNotBlank() }.forEach { m ->
                val i = mistakes.indexOfFirst { it.language == lang && norm(it.pattern) == norm(m.pattern) }
                if (i >= 0) mistakes[i] = mistakes[i].copy(
                    count = mistakes[i].count + 1, lastSeen = now, example = m.example, correction = m.correction)
                else mistakes += MistakeRecord(m.pattern.trim(), m.correction, m.example, 1, now, now, lang)
            }

            val old = s.profileFor(lang)
            val level = report.estimatedLevel.trim().uppercase().takeIf { Stats.levelValue(it) != null } ?: old.level
            val profile = old.copy(
                memory = report.learnerProfile.trim().ifBlank { old.memory },
                level = level,
                levelHistory = if (level.isBlank()) old.levelHistory else old.levelHistory + LevelPoint(now, level),
                suggestedTopics = report.suggestedTopics.filter { it.isNotBlank() }.take(4).ifEmpty { old.suggestedTopics },
                updatedAt = now,
            )

            return s.copy(
                profiles = s.profiles + (lang to profile),
                vocab = s.vocab + newWords,
                mistakes = mistakes,
                lessons = s.lessons.map {
                    if (it.id == lesson.id) it.copy(status = LessonStatus.COMPLETED, endedAt = now, report = report) else it
                },
            )
        }
    }
}
