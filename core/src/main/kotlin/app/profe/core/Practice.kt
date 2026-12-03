package app.profe.core

import kotlinx.serialization.Serializable
import java.util.UUID
import kotlin.random.Random

/** Exercise kinds in a practice set (wire names used in the JSON schema). */
object ExerciseType {
    const val MULTIPLE_CHOICE = "multiple_choice"
    const val FILL_BLANK = "fill_blank"
    const val WORD_TILES = "word_tiles"
    const val MATCH_PAIRS = "match_pairs"
    const val LISTEN_CHOOSE = "listen_choose"
    val all = listOf(MULTIPLE_CHOICE, FILL_BLANK, WORD_TILES, MATCH_PAIRS, LISTEN_CHOOSE)
}

@Serializable
data class MatchPair(val term: String, val meaning: String)

/** One exercise. A single flat shape for all types; fields a type doesn't use are empty. */
@Serializable
data class Exercise(
    val type: String,
    val instruction: String = "",
    val prompt: String = "",
    val audio: String = "",
    val options: List<String> = emptyList(),
    val answer: String = "",
    val tiles: List<String> = emptyList(),
    val pairs: List<MatchPair> = emptyList(),
    val explanation: String = "",
    val skill: String = "",
)

@Serializable
data class PracticeSet(
    val title: String,
    val exercises: List<Exercise>,
    val newWords: List<MatchPair> = emptyList(),
)

/** How the learner did on one exercise. */
@Serializable
data class ExerciseResult(val correct: Boolean, val response: String, val mistakes: Int = 0)

object Practice {
    const val BLANK = "___"

    /** Exercises for a lesson length: roughly one per 50 seconds, within sensible bounds. */
    fun countFor(minutes: Int) = (minutes * 6 / 5).coerceIn(6, 24)

    fun normalize(s: String): String = s.lowercase()
        .replace(Regex("[¿¡?!.,;:\"“”«»()]"), " ")
        .replace('’', '\'')
        .replace(Regex("\\s+"), " ")
        .trim()

    fun same(a: String, b: String) = normalize(a) == normalize(b)

    /** Grades a chosen option (multiple choice, fill-in-the-blank, listening) or a sentence built from tiles. */
    fun check(e: Exercise, response: String): Boolean = when (e.type) {
        ExerciseType.MATCH_PAIRS -> true // graded pair by pair in the UI
        else -> same(response, e.answer)
    }

    /**
     * Drops exercises the app can't render or grade reliably, repairs small issues (answer missing from the options,
     * a tile missing from the bank), and shuffles options, tiles and pairs.
     */
    fun sanitize(set: PracticeSet, random: Random = Random.Default): PracticeSet {
        val exercises = set.exercises.mapNotNull { e -> clean(e, random) }
        return set.copy(
            title = set.title.trim().ifBlank { "Practice" },
            exercises = exercises,
            newWords = set.newWords.filter { it.term.isNotBlank() && it.meaning.isNotBlank() }.distinctBy { normalize(it.term) },
        )
    }

    private fun choiceOptions(e: Exercise, random: Random): List<String>? {
        val opts = e.options.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { normalize(it) }.toMutableList()
        if (e.answer.isBlank()) return null
        if (opts.none { same(it, e.answer) }) opts += e.answer.trim()
        if (opts.size < 2) return null
        return opts.shuffled(random)
    }

    private fun clean(e: Exercise, random: Random): Exercise? = when (e.type) {
        ExerciseType.MULTIPLE_CHOICE ->
            choiceOptions(e, random)?.takeIf { e.prompt.isNotBlank() }?.let { e.copy(options = it) }
        ExerciseType.FILL_BLANK -> {
            val prompt = Regex("_{2,}").replace(e.prompt, BLANK)
            choiceOptions(e, random)?.takeIf { prompt.windowed(BLANK.length).count { w -> w == BLANK } == 1 }
                ?.let { e.copy(prompt = prompt, options = it) }
        }
        ExerciseType.LISTEN_CHOOSE -> {
            val audio = e.audio.ifBlank { e.answer }.trim()
            choiceOptions(e.copy(answer = audio), random)?.takeIf { audio.isNotEmpty() }?.let { e.copy(audio = audio, answer = audio, options = it) }
        }
        ExerciseType.WORD_TILES -> {
            val answerWords = tokens(e.answer)
            if (answerWords.isEmpty() || answerWords.size > 12 || e.prompt.isBlank()) null
            else {
                // The bank is the answer's words plus a few distractors (tiles that aren't part of the answer).
                val pool = e.tiles.map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
                for (w in answerWords) {
                    val i = pool.indexOfFirst { same(it, w) }
                    if (i >= 0) pool.removeAt(i)
                }
                val distractors = pool.distinctBy { normalize(it) }.filter { d -> answerWords.none { same(it, d) } }.take(5)
                e.copy(tiles = (answerWords + distractors).shuffled(random))
            }
        }
        ExerciseType.MATCH_PAIRS -> {
            val pairs = e.pairs.filter { it.term.isNotBlank() && it.meaning.isNotBlank() }
                .distinctBy { normalize(it.term) }.distinctBy { normalize(it.meaning) }.take(6)
            if (pairs.size < 3) null else e.copy(pairs = pairs.shuffled(random))
        }
        else -> null
    }

    /** Words of a sentence as tiles (punctuation dropped, original case kept). */
    fun tokens(sentence: String): List<String> =
        sentence.split(Regex("\\s+")).map { it.trim('¿', '¡', '?', '!', '.', ',', ';', ':', '"', '“', '”', '«', '»') }.filter { it.isNotEmpty() }

    /** The text to read aloud after answering (the target-language part), if any. */
    fun spokenAnswer(e: Exercise): String = when (e.type) {
        ExerciseType.WORD_TILES, ExerciseType.LISTEN_CHOOSE -> e.answer
        ExerciseType.FILL_BLANK -> e.prompt.replace(BLANK, e.answer)
        else -> ""
    }

    /** One-line description of an exercise for the history transcript. */
    fun describe(e: Exercise): String = when (e.type) {
        ExerciseType.MATCH_PAIRS -> "🧩 ${e.instruction.ifBlank { "Match the pairs" }}: " + e.pairs.joinToString(", ") { "${it.term} = ${it.meaning}" }
        ExerciseType.LISTEN_CHOOSE -> "🎧 ${e.instruction.ifBlank { "What did you hear?" }} (“${e.audio}”)"
        else -> "🧩 ${e.instruction}${if (e.instruction.isNotBlank()) ": " else ""}${e.prompt}"
    }

    /**
     * Folds a finished practice set into the learner's data: the lesson is completed with a locally written report,
     * wrong answers become mistake patterns, and new words join the deck. Learner notes and level are left alone
     * (those come from conversation lessons).
     */
    fun apply(s: AppState, lessonId: String, set: PracticeSet, results: List<ExerciseResult>, now: Long): AppState {
        val lesson = s.lessons.firstOrNull { it.id == lessonId } ?: return s
        val lang = lesson.language
        val graded = set.exercises.zip(results)
        val correct = graded.count { it.second.correct }

        val wrongNotes = graded.filter { !it.second.correct && it.first.type != ExerciseType.MATCH_PAIRS }.map { (e, r) ->
            MistakeNote(
                pattern = e.skill.trim().ifBlank { "vocabulary" },
                correction = spokenAnswer(e).ifBlank { e.answer },
                example = if (e.type == ExerciseType.FILL_BLANK) e.prompt.replace(BLANK, r.response) else r.response,
            )
        }
        val mistakes = s.mistakes.toMutableList()
        wrongNotes.distinctBy { ProfeRepository.norm(it.pattern) }.forEach { m ->
            val i = mistakes.indexOfFirst { it.language == lang && ProfeRepository.norm(it.pattern) == ProfeRepository.norm(m.pattern) }
            if (i >= 0) mistakes[i] = mistakes[i].copy(count = mistakes[i].count + 1, lastSeen = now, example = m.example, correction = m.correction)
            else mistakes += MistakeRecord(m.pattern, m.correction, m.example, 1, now, now, lang)
        }

        val known = s.vocab.filter { it.language == lang }.map { ProfeRepository.norm(it.spanish) }.toMutableSet()
        val newWords = set.newWords.filter { known.add(ProfeRepository.norm(it.term)) }.map {
            VocabItem(UUID.randomUUID().toString(), it.term.trim(), it.meaning.trim(), "", now, SrsState(dueAt = Srs.newCardDueAt(now)), lang)
        }

        val byType = graded.groupBy { it.first.type }
        val highlights = byType.filter { (_, l) -> l.all { it.second.correct } }.keys.map { "All ${label(it)} exercises right" }.take(4)
        val profile = s.profileFor(lang)
        val report = LessonReport(
            summary = "Practice set “${set.title}”: $correct of ${graded.size} correct.",
            highlights = highlights,
            newVocabulary = newWords.map { VocabSuggestion(it.spanish, it.english, "") },
            mistakes = wrongNotes,
            learnerProfile = profile.memory,
            estimatedLevel = profile.level,
            suggestedTopics = profile.suggestedTopics,
            encouragement = when {
                graded.isEmpty() -> "Nice start!"
                correct * 10 >= graded.size * 9 -> "Excellent work! 🌟"
                correct * 10 >= graded.size * 6 -> "Good job, keep it up!"
                else -> "Every mistake is practice. Well done for finishing!"
            },
        )
        return s.copy(
            vocab = s.vocab + newWords,
            mistakes = mistakes,
            lessons = s.lessons.map {
                if (it.id == lessonId) it.copy(status = LessonStatus.COMPLETED, endedAt = now, report = report) else it
            },
        )
    }

    fun label(type: String) = when (type) {
        ExerciseType.MULTIPLE_CHOICE -> "multiple-choice"
        ExerciseType.FILL_BLANK -> "fill-in-the-blank"
        ExerciseType.WORD_TILES -> "translation"
        ExerciseType.MATCH_PAIRS -> "matching"
        ExerciseType.LISTEN_CHOOSE -> "listening"
        else -> type
    }
}
