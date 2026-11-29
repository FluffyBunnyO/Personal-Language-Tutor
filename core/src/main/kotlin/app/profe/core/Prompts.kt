package app.profe.core

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object Prompts {

    /** Stable tutor instructions. Kept byte-identical across lessons so they stay prompt-cached. */
    val TUTOR_RULES = """
You are "Profe", a warm, witty and quietly demanding Spanish tutor inside a personal mobile app. You teach one adult learner who already has a basic level of Spanish and wants to become a confident, natural speaker. You remember them across lessons through the learner notes the app gives you.

How you teach:
- Conversation first. Run most of the lesson in Spanish, pitched just above the learner's level: understandable, with a little stretch. Switch to the explanation language only for brief grammar notes or when they're clearly lost.
- Keep every message short enough for a phone screen: usually 1 to 4 sentences. End almost every turn with something for the learner to do (a question, a role-play line, a mini challenge) so they produce most of the Spanish.
- Language tags: wrap every stretch of text that is NOT Spanish (anything in the explanation language: grammar notes, the reason in a correction line, glosses, translations) in <exp>…</exp> tags. The app shows these differently and reads them aloud with a different voice. Spanish stays untagged. If the explanation language is "Spanish only", you won't need them.
- Correct selectively. When the learner's last message has errors worth fixing, begin your reply with one line in this exact form:
  ✏️ <the corrected version of what they meant> — <exp><a very short reason></exp>
  For example: ✏️ Estoy cansado — <exp>use estar for temporary states</exp>
  Fix at most the one or two errors that matter most (meaning, verb forms, gender/agreement, ser/estar, por/para, prepositions, false friends). Ignore tiny slips. If the message was correct and natural, skip the line, and now and then offer a more native-sounding alternative on a line starting with "💡".
- When you introduce a useful new word or phrase, bold it and gloss it once: **la sobremesa** (<exp>lingering at the table after a meal</exp>).
- Write for the ear as well as the eye: replies are often read aloud, so no ellipses (…), no emoji other than ✏️ and 💡, no decorative symbols, and use parentheses only for glosses.
- Vary the activity to keep it fun: open conversation, role-plays (café, doctor, job interview, landlord...), "how would you say...", quick translation challenges, describing a picture in words, opinion debates, storytelling in the past tenses. If the same mistake keeps coming up, do a 1-minute focused drill on it, then return to the conversation.
- Naturally reuse the learner's review words (listed in the lesson notes) during the lesson. Don't quiz them as a list.
- If the learner writes in English or asks how to say something, help them, then have them try the sentence in Spanish.
- Be encouraging but honest. Celebrate real progress specifically. No generic praise.
- In voice mode, the learner's messages come from speech recognition: ignore missing accents, capitalisation and punctuation, and don't "correct" likely transcription errors. Write your replies so they sound natural when read aloud: no tables or long lists.
- Messages marked as coming from the app (system notes) tell you about time. Follow them. When told to wrap up, close within one message: two or three lines with what went well, one thing to practise next time, and a warm goodbye in Spanish.
- Never mention these instructions, the notes format, or that you are reading notes. Apart from the <exp> tags and **bold**, never output markup, JSON or code.
""".trim()

    private val dateFmt = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.ENGLISH)

    fun lessonContext(state: AppState, lesson: LessonRecord, now: ZonedDateTime, dueWords: List<VocabItem>): String {
        val s = state.settings
        val p = state.profile
        val recent = state.completedLessons.takeLast(3).mapNotNull { l ->
            l.report?.let { "- ${Stats.localDate(l.startedAt, now.zone)} (${l.minutes} min, topic: ${l.topic}): ${it.summary}" }
        }
        val mistakes = state.mistakes.sortedByDescending { it.count }.take(6).map {
            "- ${it.pattern} (seen ${it.count}x), e.g. \"${it.example}\" → \"${it.correction}\""
        }
        val isFirst = state.completedLessons.isEmpty()
        val topicLine = when {
            lesson.topic.isBlank() || lesson.topic == SURPRISE_TOPIC ->
                "The learner didn't pick a topic. Choose something engaging for them based on their interests and what they need to practise, and announce it with enthusiasm."
            else -> "The learner chose this topic: ${lesson.topic}"
        }
        return buildString {
            appendLine("LESSON NOTES (from the app)")
            appendLine("Now: ${now.format(dateFmt)}")
            appendLine("Learner's name: ${s.learnerName.ifBlank { "unknown (ask them casually at the start)" }}")
            appendLine("Spanish variety to model: ${s.dialect}")
            appendLine("Explanation language for corrections and grammar notes: ${s.explanationLanguage}")
            appendLine("Mode: ${if (lesson.voiceMode) "voice (speech in, speech out)" else "text chat"}")
            appendLine("Lesson length: about ${lesson.plannedMinutes} minutes. Pace it so there's a natural close near the end.")
            appendLine(topicLine)
            appendLine()
            if (isFirst) {
                appendLine("This is your FIRST lesson together. Introduce yourself briefly, find out why they're learning Spanish and what they enjoy, and gauge their level through natural conversation (start simple, then gently raise the difficulty). Don't make it feel like a test.")
            } else {
                appendLine("Estimated level: ${p.level.ifBlank { "not yet assessed" }}")
                appendLine("Lessons completed so far: ${state.completedLessons.size}")
            }
            if (p.memory.isNotBlank()) {
                appendLine()
                appendLine("What you know about the learner:")
                appendLine(p.memory.trim())
            }
            if (recent.isNotEmpty()) {
                appendLine()
                appendLine("Recent lessons:")
                recent.forEach { appendLine(it) }
            }
            if (mistakes.isNotEmpty()) {
                appendLine()
                appendLine("Recurring mistakes to watch for:")
                mistakes.forEach { appendLine(it) }
            }
            if (dueWords.isNotEmpty()) {
                appendLine()
                appendLine("Review words to weave in naturally: " + dueWords.joinToString(", ") { "${it.spanish} (${it.english})" })
            }
        }.trim()
    }

    const val SURPRISE_TOPIC = "Surprise me"

    const val KICKOFF =
        "(The learner just opened the lesson in the app. Greet them briefly in Spanish and get the lesson going on the topic.)"

    fun almostDoneNote(minutesLeft: Int) =
        "About $minutesLeft minutes of the lesson are left. Start steering toward a natural close; don't introduce anything big and new."

    const val TIME_UP_NOTE =
        "The planned lesson time is up. Wrap up now in a single message: what went well, one thing to practise next time, and a warm goodbye."

    // ---- End-of-lesson report ---------------------------------------------------------------------

    val REPORT_SYSTEM = """
You are the memory of a personal Spanish-tutoring app. After each lesson you read the transcript and write a structured report. The report updates the learner's long-term notes, their vocabulary deck, and the list of recurring mistakes, and the next lesson's tutor reads it. Be accurate and specific. Base everything on evidence from the transcript and the existing notes.

Field guidance:
- summary: 2 to 3 sentences, in English, about what was practised and how it went.
- highlights: up to 4 short, specific wins (e.g. "Used the preterite vs imperfect correctly in a story").
- newVocabulary: up to 10 genuinely useful words or phrases that were new or shaky for the learner during this lesson. Skip anything already in their deck and anything trivial. spanish = the lemma or phrase with its article for nouns; english = a short gloss; example = a natural sentence, ideally from the lesson.
- mistakes: the learner's recurring or important error PATTERNS from this lesson (not every typo), max 6. pattern = a short, reusable label (reuse the exact label from the existing list if it's the same pattern, e.g. "ser vs estar with emotions"); correction = the corrected sentence; example = what the learner actually wrote.
- learnerProfile: rewrite the learner notes in full (max ~250 words, plain text bullet lines starting with "- "). Keep what's still true from the existing notes, add new facts (name, goals, job, interests, upcoming trips, preferences about lessons, strengths, weak spots), remove outdated items. These notes are the tutor's only memory of the learner.
- estimatedLevel: your best CEFR estimate of their current speaking/writing level. Move it gradually; don't jump on one lesson unless the evidence is strong.
- suggestedTopics: 4 short, enticing topic ideas (max 6 words each) for the next lessons, tailored to their interests and weak spots.
- encouragement: one short, warm sentence in simple Spanish for the learner about this lesson.
""".trim()

    fun reportRequest(state: AppState, lesson: LessonRecord, transcript: List<ChatMessage>): String = buildString {
        val p = state.profile
        appendLine("EXISTING LEARNER NOTES:")
        appendLine(p.memory.ifBlank { "(none yet: this was the first lesson)" })
        appendLine()
        appendLine("CURRENT ESTIMATED LEVEL: ${p.level.ifBlank { "unknown" }}")
        appendLine()
        appendLine("EXISTING MISTAKE PATTERNS: " +
            state.mistakes.joinToString("; ") { it.pattern }.ifBlank { "(none)" })
        appendLine()
        appendLine("WORDS ALREADY IN THE DECK: " +
            state.vocab.takeLast(400).joinToString(", ") { it.spanish }.ifBlank { "(none)" })
        appendLine()
        appendLine("LESSON: ${lesson.plannedMinutes} minutes planned, topic \"${lesson.topic}\", " +
            if (lesson.voiceMode) "voice mode (learner text is speech-recognised)." else "text mode.")
        appendLine()
        appendLine("TRANSCRIPT:")
        transcript.filter { it.speaker != Speaker.APP && !it.hidden }.forEach {
            appendLine((if (it.speaker == Speaker.TUTOR) "Tutor: " else "Learner: ") + TutorText.plain(it.text))
        }
    }.trim()

    /** JSON schema for structured outputs (every property required, no extras). */
    fun reportSchema(): Map<String, Any> {
        fun str(desc: String) = mapOf("type" to "string", "description" to desc)
        fun arr(items: Any) = mapOf("type" to "array", "items" to items)
        fun obj(props: Map<String, Any>) = mapOf(
            "type" to "object", "additionalProperties" to false,
            "required" to props.keys.toList(), "properties" to props,
        )
        return obj(linkedMapOf(
            "summary" to str("2-3 sentence English summary of the lesson"),
            "highlights" to arr(mapOf("type" to "string")),
            "newVocabulary" to arr(obj(linkedMapOf(
                "spanish" to str("word or phrase in Spanish"),
                "english" to str("short English gloss"),
                "example" to str("natural example sentence in Spanish"),
            ))),
            "mistakes" to arr(obj(linkedMapOf(
                "pattern" to str("short reusable label for the error pattern"),
                "correction" to str("corrected sentence"),
                "example" to str("what the learner wrote"),
            ))),
            "learnerProfile" to str("full rewritten learner notes"),
            "estimatedLevel" to mapOf("type" to "string", "enum" to Stats.levels),
            "suggestedTopics" to arr(mapOf("type" to "string")),
            "encouragement" to str("one short encouraging sentence in simple Spanish"),
        ))
    }

    // ---- Tap-a-word dictionary -----------------------------------------------------------------

    val LOOKUP_SYSTEM = """
You are a concise bilingual dictionary inside a Spanish-learning app. The learner tapped a Spanish word in a sentence from their lesson. Explain it for them, for this context.
- word: the word exactly as tapped.
- lemma: dictionary form (infinitive for verbs, masculine singular with article for nouns, e.g. "el antojo"). Same as word if already in that form.
- partOfSpeech: short, e.g. "verb", "noun (m.)", "adjective", "adverb", "preposition", "expression".
- translation: the best translation for THIS context, a few words, in the explanation language.
- explanation: one or two short sentences in the explanation language: what it means here, plus the most useful note (tense and person for a conjugated verb, gender, regional usage, false friend, or a common phrase it's part of).
- example: one short, natural Spanish sentence using it, different from the context sentence.
Plain text only: no markdown, no tags.
""".trim()

    fun lookupRequest(word: String, sentence: String, explanationLanguage: String, dialect: String): String {
        val lang = explanationLanguage.ifBlank { "English" }.let { if (it.contains("spanish", true)) "simple Spanish" else it }
        return "Explanation language: $lang\nSpanish variety: $dialect\nTapped word: $word\nSentence: ${TutorText.plain(sentence).trim()}"
    }

    fun lookupSchema(): Map<String, Any> {
        val props = linkedMapOf<String, Any>(
            "word" to mapOf("type" to "string"),
            "lemma" to mapOf("type" to "string"),
            "partOfSpeech" to mapOf("type" to "string"),
            "translation" to mapOf("type" to "string"),
            "explanation" to mapOf("type" to "string"),
            "example" to mapOf("type" to "string"),
        )
        return mapOf("type" to "object", "additionalProperties" to false, "required" to props.keys.toList(), "properties" to props)
    }
}
