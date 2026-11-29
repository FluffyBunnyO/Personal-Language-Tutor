package app.profe.core

import kotlinx.serialization.Serializable

/** Who wrote a chat line. APP lines are hidden notes the app sends to the tutor (e.g. "time is up"). */
@Serializable
enum class Speaker { STUDENT, TUTOR, APP }

@Serializable
data class ChatMessage(
    val speaker: Speaker,
    val text: String,
    val at: Long,
    /** Hidden lines are sent to the model but not shown in the chat UI. */
    val hidden: Boolean = false,
)

@Serializable
data class TokenUsage(
    val input: Long = 0,
    val output: Long = 0,
    val cacheRead: Long = 0,
    val cacheWrite: Long = 0,
) {
    operator fun plus(o: TokenUsage) =
        TokenUsage(input + o.input, output + o.output, cacheRead + o.cacheRead, cacheWrite + o.cacheWrite)
}

@Serializable
enum class LessonStatus { IN_PROGRESS, COMPLETED, ABANDONED }

@Serializable
data class VocabSuggestion(val spanish: String, val english: String, val example: String)

@Serializable
data class MistakeNote(val pattern: String, val correction: String, val example: String)

/** What Claude writes after each lesson. This is how the tutor "remembers" between sessions. */
@Serializable
data class LessonReport(
    val summary: String,
    val highlights: List<String> = emptyList(),
    val newVocabulary: List<VocabSuggestion> = emptyList(),
    val mistakes: List<MistakeNote> = emptyList(),
    val learnerProfile: String,
    val estimatedLevel: String,
    val suggestedTopics: List<String> = emptyList(),
    val encouragement: String = "",
)

/** Tap-a-word dictionary entry. */
@Serializable
data class WordInfo(
    val word: String,
    val lemma: String = "",
    val partOfSpeech: String = "",
    val translation: String,
    val explanation: String = "",
    val example: String = "",
)

@Serializable
data class LessonRecord(
    val id: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val plannedMinutes: Int,
    val topic: String,
    val model: String,
    val voiceMode: Boolean = false,
    val status: LessonStatus = LessonStatus.IN_PROGRESS,
    val report: LessonReport? = null,
    val usage: TokenUsage = TokenUsage(),
    val costUsd: Double = 0.0,
    val studentMessages: Int = 0,
    val lastActivityAt: Long = startedAt,
) {
    /** Minutes actually spent, capped so a lesson left open overnight doesn't count as 10 hours. */
    val minutes: Int
        get() {
            val end = endedAt ?: lastActivityAt
            val raw = ((end - startedAt) / 60_000.0).toInt()
            return raw.coerceIn(1, plannedMinutes + 20)
        }
}

@Serializable
data class SrsState(
    val reps: Int = 0,
    val lapses: Int = 0,
    val ease: Double = 2.5,
    val intervalDays: Double = 0.0,
    val dueAt: Long = 0,
)

@Serializable
data class VocabItem(
    val id: String,
    val spanish: String,
    val english: String,
    val example: String = "",
    val addedAt: Long,
    val srs: SrsState = SrsState(),
)

@Serializable
data class MistakeRecord(
    val pattern: String,
    val correction: String,
    val example: String,
    val count: Int = 1,
    val firstSeen: Long,
    val lastSeen: Long,
)

@Serializable
data class LevelPoint(val at: Long, val level: String)

@Serializable
data class LearnerProfile(
    /** Free-text memory Claude maintains about the learner (goals, interests, weak spots...). User-editable. */
    val memory: String = "",
    val level: String = "",
    val levelHistory: List<LevelPoint> = emptyList(),
    val suggestedTopics: List<String> = emptyList(),
    val updatedAt: Long = 0,
)

@Serializable
enum class SignalType { LESSON_STARTED, NOTIFICATION_TAPPED, SNOOZED, DISMISSED }

/** Evidence about when the learner is available; feeds the adaptive reminder time. */
@Serializable
data class ReminderSignal(val at: Long, val type: SignalType)

@Serializable
data class Settings(
    val learnerName: String = "",
    val model: String = Models.DEFAULT,
    val explanationLanguage: String = "English",
    val dialect: String = "Latin American (neutral)",
    val adaptiveReminders: Boolean = true,
    /** Minutes after midnight. Used until the app has learned your habits (or if adaptive is off). */
    val defaultReminderMinute: Int = 19 * 60,
    val quietStartMinute: Int = 22 * 60,
    val quietEndMinute: Int = 8 * 60,
    val remindersEnabled: Boolean = true,
    val autoSpeak: Boolean = false,
    val speechRate: Float = 0.95f,
    val dailyGoalMinutes: Int = 10,
    val monthlyBudgetUsd: Double = 10.0,
)

@Serializable
data class AppState(
    val version: Int = 1,
    val settings: Settings = Settings(),
    val profile: LearnerProfile = LearnerProfile(),
    val lessons: List<LessonRecord> = emptyList(),
    val vocab: List<VocabItem> = emptyList(),
    val mistakes: List<MistakeRecord> = emptyList(),
    val signals: List<ReminderSignal> = emptyList(),
) {
    val activeLesson: LessonRecord? get() = lessons.lastOrNull { it.status == LessonStatus.IN_PROGRESS }
    val completedLessons: List<LessonRecord> get() = lessons.filter { it.status == LessonStatus.COMPLETED }
}
