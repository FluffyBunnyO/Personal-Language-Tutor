package app.profe.core

import java.time.ZoneId
import java.util.UUID

/** Domain operations on top of [ProfeStore]. Pure state transitions live in the companion so they're testable. */
class ProfeRepository(
    val store: ProfeStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    val state get() = store.state

    suspend fun startLesson(plannedMinutes: Int, topic: String, voiceMode: Boolean): LessonRecord {
        val now = clock()
        val lesson = LessonRecord(
            id = UUID.randomUUID().toString(),
            startedAt = now,
            plannedMinutes = plannedMinutes,
            topic = topic,
            model = store.state.value.settings.model,
            voiceMode = voiceMode,
        )
        store.update { s ->
            // Only one lesson can be in progress; an older unfinished one is marked abandoned.
            val lessons = s.lessons.map {
                if (it.status == LessonStatus.IN_PROGRESS) it.copy(status = LessonStatus.ABANDONED) else it
            }
            s.copy(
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

    suspend fun updateMemory(text: String) = store.update { it.copy(profile = it.profile.copy(memory = text, updatedAt = clock())) }

    suspend fun reviewWord(id: String, grade: Grade) = store.update { s ->
        s.copy(vocab = s.vocab.map { if (it.id == id) it.copy(srs = Srs.review(it.srs, grade, clock())) else it })
    }

    suspend fun deleteWord(id: String) = store.update { s -> s.copy(vocab = s.vocab.filterNot { it.id == id }) }

    suspend fun addWord(spanish: String, english: String, example: String = "") = store.update { s ->
        if (s.vocab.any { norm(it.spanish) == norm(spanish) }) s
        else s.copy(vocab = s.vocab + VocabItem(UUID.randomUUID().toString(), spanish.trim(), english.trim(), example.trim(), clock(), SrsState(dueAt = clock())))
    }

    fun dueWords(limit: Int = Int.MAX_VALUE): List<VocabItem> = dueWords(store.state.value, clock(), limit)

    fun streak(zone: ZoneId = ZoneId.systemDefault()) =
        Stats.streak(store.state.value.lessons, Stats.localDate(clock(), zone), zone)

    companion object {
        fun norm(s: String) = s.trim().lowercase()
            .removePrefix("el ").removePrefix("la ").removePrefix("los ").removePrefix("las ")
            .replace(Regex("[¡!¿?.,]"), "").trim()

        fun dueWords(state: AppState, now: Long, limit: Int): List<VocabItem> =
            state.vocab.filter { it.srs.dueAt <= now }.sortedBy { it.srs.dueAt }.take(limit)

        /** Folds a lesson report into long-term memory: profile, level history, vocab deck, mistake patterns. */
        fun applyReport(s: AppState, lessonId: String, report: LessonReport, now: Long): AppState {
            val lesson = s.lessons.firstOrNull { it.id == lessonId } ?: return s

            val knownWords = s.vocab.map { norm(it.spanish) }.toMutableSet()
            val newWords = report.newVocabulary.filter { it.spanish.isNotBlank() && knownWords.add(norm(it.spanish)) }.map {
                VocabItem(UUID.randomUUID().toString(), it.spanish.trim(), it.english.trim(), it.example.trim(), now,
                    SrsState(dueAt = Srs.newCardDueAt(now)))
            }

            val mistakes = s.mistakes.toMutableList()
            report.mistakes.filter { it.pattern.isNotBlank() }.forEach { m ->
                val i = mistakes.indexOfFirst { norm(it.pattern) == norm(m.pattern) }
                if (i >= 0) mistakes[i] = mistakes[i].copy(
                    count = mistakes[i].count + 1, lastSeen = now, example = m.example, correction = m.correction)
                else mistakes += MistakeRecord(m.pattern.trim(), m.correction, m.example, 1, now, now)
            }

            val level = report.estimatedLevel.trim().uppercase().takeIf { Stats.levelValue(it) != null } ?: s.profile.level
            val profile = s.profile.copy(
                memory = report.learnerProfile.trim().ifBlank { s.profile.memory },
                level = level,
                levelHistory = if (level.isBlank()) s.profile.levelHistory else s.profile.levelHistory + LevelPoint(now, level),
                suggestedTopics = report.suggestedTopics.filter { it.isNotBlank() }.take(4).ifEmpty { s.profile.suggestedTopics },
                updatedAt = now,
            )

            return s.copy(
                profile = profile,
                vocab = s.vocab + newWords,
                mistakes = mistakes,
                lessons = s.lessons.map {
                    if (it.id == lesson.id) it.copy(status = LessonStatus.COMPLETED, endedAt = now, report = report) else it
                },
            )
        }
    }
}
