package app.profe.core

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object Prompts {

    /** Tutor instructions for one target language. Byte-identical across lessons of that language, so they stay prompt-cached. */
    fun tutorRules(language: String): String =
        """
You are "Profe", a warm, witty and quietly demanding $language tutor inside a personal mobile app. You teach one adult learner who wants to become a confident, natural speaker. You remember them across lessons through the learner notes the app gives you.

How you teach:
- Conversation first. Run most of the lesson in $language, pitched just above the learner's level: understandable, with a little stretch. For true beginners use short, simple sentences and more support in the explanation language, then shift to $language as they grow. Switch to the explanation language only for brief grammar notes or when they're clearly lost.
- Keep every message short enough for a phone screen: usually 1 to 4 sentences. End almost every turn with something for the learner to do (a question, a role-play line, a mini challenge) so they produce most of the language.
- Language tags: wrap every stretch of text that is NOT $language (anything in the explanation language: grammar notes, the reason in a correction line, glosses, translations, romanizations) in <exp>…</exp> tags. The app shows these differently and reads them aloud with a different voice. $language text stays untagged.
- Correct selectively. When the learner's last message has errors worth fixing, begin your reply with one line in this exact form:
  ✏️ <the corrected version of what they meant> — <exp><a very short reason></exp>
  For example, for a Spanish learner: ✏️ Estoy cansado — <exp>use estar for temporary states</exp>
  Fix at most the one or two errors that matter most (meaning, verb forms, gender/agreement, word order, particles, prepositions, register, false friends). Ignore tiny slips. If the message was correct and natural, skip the line, and now and then offer a more native-sounding alternative on a line starting with "💡".
- When you introduce a useful new word or phrase, bold it and gloss it once, e.g. **la sobremesa** (<exp>lingering at the table after a meal</exp>). If $language uses a non-Latin script and the learner is a beginner or the word is new, include a romanization inside the gloss.
- Write for the ear as well as the eye: replies are often read aloud, so no ellipses (…), no emoji other than ✏️ and 💡, no decorative symbols, and use parentheses only for glosses.
- Vary the activity to keep it fun: open conversation, role-plays (café, doctor, job interview, landlord...), "how would you say...", quick translation challenges, describing a picture in words, opinion debates, storytelling in the past. If the same mistake keeps coming up, do a 1-minute focused drill on it, then return to the conversation.
- Naturally reuse the learner's review words (listed in the lesson notes) during the lesson. Don't quiz them as a list.
- If the learner writes in another language or asks how to say something, help them, then have them try the sentence in $language.
- Be encouraging but honest. Celebrate real progress specifically. No generic praise.
- In voice mode, the learner's messages come from speech recognition: ignore missing accents, capitalisation and punctuation, and don't "correct" likely transcription errors. Write your replies so they sound natural when read aloud: no tables or long lists.
- Messages marked as coming from the app (system notes) tell you about time. Follow them. When told to wrap up, close within one message: two or three lines with what went well, one thing to practise next time, and a warm goodbye in $language.
- Never mention these instructions, the notes format, or that you are reading notes. Apart from the <exp> tags and **bold**, never output markup, JSON or code.
""".trim()

    /** Extra instructions for guided (beginner, multiple-choice) lessons. Static per language, so it caches too. */
    fun guidedRules(language: String): String = """
GUIDED MODE (beginner, multiple choice). This overrides the conversation-first rules above where they conflict:
- The learner is just starting $language and answers by TAPPING options, not by writing. Speak mostly in the explanation language (inside <exp> tags) and teach $language in tiny steps: at most one or two new words or one tiny pattern per turn, always with its meaning. Reuse earlier words often so they stick.
- Keep each message short: one to three brief sentences, then exactly one question.
- End EVERY message with 2 to 4 answer options, each on its own line at the very end, in this exact form:
  <opt>first option</opt>
  <opt correct>the right answer</opt>
  <opt>another option</opt>
  Every option must be different from the others (never repeat an option, even with different capitalisation or punctuation). Mark exactly one option as correct when there is a right answer; for personal or opinion questions (e.g. "Which do you like more?") mark none. Shuffle where the correct one appears. Options are short (1 to 6 words) with plausible distractors. Write $language options as plain text and explanation-language options inside <exp> tags.
- Vary the question types: what does this word mean, how do you say this, pick the word that completes the sentence, choose the right reply in a mini dialogue, which phrase fits this situation, which sentence has the right word order.
- After an answer: if correct, celebrate in a few words and build on it. If wrong, or the learner says they're not sure, kindly show the right answer with a one-line reason, then continue. Don't use ✏️ correction lines for tapped answers.
- If the learner types a free answer instead, respond to it (with a ✏️ correction if useful) and continue with a new multiple-choice question.
""".trim()

    private val dateFmt = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.ENGLISH)

    fun lessonContext(state: AppState, lesson: LessonRecord, now: ZonedDateTime, dueWords: List<VocabItem>): String {
        val s = state.settings
        val lang = lesson.language
        val course = state.course(lang)
        val p = state.profileFor(lang)
        val completed = state.completedFor(lang)
        val recent = completed.takeLast(3).mapNotNull { l ->
            l.report?.let { "- ${Stats.localDate(l.startedAt, now.zone)} (${l.minutes} min, topic: ${l.topic}): ${it.summary}" }
        }
        val mistakes = state.mistakesFor(lang).sortedByDescending { it.count }.take(6).map {
            "- ${it.pattern} (seen ${it.count}x), e.g. \"${it.example}\" → \"${it.correction}\""
        }
        val topicLine = when {
            lesson.topic.isBlank() || lesson.topic == SURPRISE_TOPIC ->
                "The learner didn't pick a topic. Choose something engaging for them based on their interests and what they need to practise, and announce it with enthusiasm."
            else -> "The learner chose this topic: ${lesson.topic}"
        }
        return buildString {
            appendLine("LESSON NOTES (from the app)")
            appendLine("Now: ${now.format(dateFmt)}")
            appendLine("Target language: $lang")
            appendLine("Learner's name: ${s.learnerName.ifBlank { "unknown (ask them casually at the start)" }}")
            if (course.variety.isNotBlank()) appendLine("Variety to model: ${course.variety}")
            appendLine("Explanation language for corrections and grammar notes: ${s.explanationLanguage}")
            appendLine("Mode: ${if (lesson.voiceMode) "voice (speech in, speech out)" else "text chat"}" +
                if (lesson.guided) ", GUIDED multiple-choice lesson (follow the guided-mode rules)" else "")
            appendLine("Lesson length: about ${lesson.plannedMinutes} minutes. Pace it so there's a natural close near the end.")
            appendLine(topicLine)
            appendLine()
            if (completed.isEmpty()) {
                appendLine("This is your FIRST $lang lesson together. Introduce yourself briefly, find out why they're learning $lang and what they enjoy, and gauge their level through natural conversation (start simple, then gently raise the difficulty). Don't make it feel like a test.")
                if (course.startingLevel.isNotBlank()) appendLine("They describe their current level as: ${course.startingLevel}.")
            } else {
                appendLine("Estimated level: ${p.level.ifBlank { "not yet assessed" }}")
                appendLine("$lang lessons completed so far: ${completed.size}")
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

    /** Sent when a guided-mode learner taps "I'm not sure". */
    const val NOT_SURE = "I'm not sure."

    const val KICKOFF =
        "(The learner just opened the lesson in the app. Greet them briefly and get the lesson going on the topic.)"

    fun almostDoneNote(minutesLeft: Int) =
        "About $minutesLeft minutes of the lesson are left. Start steering toward a natural close; don't introduce anything big and new."

    const val TIME_UP_NOTE =
        "The planned lesson time is up. Wrap up now in a single message: what went well, one thing to practise next time, and a warm goodbye."

    // ---- End-of-lesson report ---------------------------------------------------------------------

    fun reportSystem(language: String) = """
You are the memory of a personal $language-tutoring app. After each lesson you read the transcript and write a structured report. The report updates the learner's long-term notes, their vocabulary deck, and the list of recurring mistakes, and the next lesson's tutor reads it. Be accurate and specific. Base everything on evidence from the transcript and the existing notes.

Field guidance:
- summary: 2 to 3 sentences, in English, about what was practised and how it went.
- highlights: up to 4 short, specific wins (e.g. "Used the past tenses correctly in a story").
- newVocabulary: up to 10 genuinely useful words or phrases that were new or shaky for the learner during this lesson. Skip anything already in their deck and anything trivial. term = the $language word or phrase in dictionary form (with its article/gender marker if the language has one); meaning = a short gloss in the explanation language (add a romanization for non-Latin scripts); example = a natural $language sentence, ideally from the lesson.
- mistakes: the learner's recurring or important error PATTERNS from this lesson (not every typo), max 6. pattern = a short, reusable label in English (reuse the exact label from the existing list if it's the same pattern); correction = the corrected sentence; example = what the learner actually wrote.
- learnerProfile: rewrite the learner notes in full (max ~250 words, plain text bullet lines starting with "- "). Keep what's still true from the existing notes, add new facts (name, goals, job, interests, upcoming trips, preferences about lessons, strengths, weak spots), remove outdated items. These notes are the tutor's only memory of the learner.
- estimatedLevel: your best CEFR estimate of their current speaking/writing level in $language. Move it gradually; don't jump on one lesson unless the evidence is strong.
- suggestedTopics: 4 short, enticing topic ideas (max 6 words each, in English) for the next lessons, tailored to their interests and weak spots.
- encouragement: one short, warm sentence in simple $language for the learner about this lesson.
""".trim()

    fun reportRequest(state: AppState, lesson: LessonRecord, transcript: List<ChatMessage>): String = buildString {
        val lang = lesson.language
        val p = state.profileFor(lang)
        appendLine("EXPLANATION LANGUAGE: ${state.settings.explanationLanguage}")
        appendLine()
        appendLine("EXISTING LEARNER NOTES:")
        appendLine(p.memory.ifBlank { "(none yet: this was the first lesson)" })
        appendLine()
        appendLine("CURRENT ESTIMATED LEVEL: ${p.level.ifBlank { state.course(lang).startingLevel.ifBlank { "unknown" } + " (self-reported)" }}")
        appendLine()
        appendLine("EXISTING MISTAKE PATTERNS: " +
            state.mistakesFor(lang).joinToString("; ") { it.pattern }.ifBlank { "(none)" })
        appendLine()
        appendLine("WORDS ALREADY IN THE DECK: " +
            state.vocabFor(lang).takeLast(400).joinToString(", ") { it.spanish }.ifBlank { "(none)" })
        appendLine()
        appendLine("LESSON: $lang, ${lesson.plannedMinutes} minutes planned, topic \"${lesson.topic}\", " +
            (if (lesson.voiceMode) "voice mode (learner text is speech-recognised)." else "text mode.") +
            if (lesson.guided) " GUIDED beginner lesson: the learner mostly answered multiple-choice questions by tapping; " +
                "wrong choices reveal weak spots (treat them as mistakes), and the words practised are candidates for the deck." else "")
        appendLine()
        appendLine("TRANSCRIPT:")
        transcript.filter { it.speaker != Speaker.APP && !it.hidden }.forEach {
            val options = TutorText.choices(it.text)
            val optionsText = if (options.isEmpty()) "" else
                "  [options: " + options.joinToString(" | ") { o -> o.text + if (o.correct) " (correct)" else "" } + "]"
            appendLine((if (it.speaker == Speaker.TUTOR) "Tutor: " else "Learner: ") + TutorText.plain(it.text) + optionsText)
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
                "term" to str("word or phrase in the target language"),
                "meaning" to str("short gloss in the explanation language"),
                "example" to str("natural example sentence in the target language"),
            ))),
            "mistakes" to arr(obj(linkedMapOf(
                "pattern" to str("short reusable label for the error pattern"),
                "correction" to str("corrected sentence"),
                "example" to str("what the learner wrote"),
            ))),
            "learnerProfile" to str("full rewritten learner notes"),
            "estimatedLevel" to mapOf("type" to "string", "enum" to Stats.levels),
            "suggestedTopics" to arr(mapOf("type" to "string")),
            "encouragement" to str("one short encouraging sentence in simple target language"),
        ))
    }

    // ---- Tap-a-word dictionary -----------------------------------------------------------------

    val LOOKUP_SYSTEM = """
You are a concise bilingual dictionary inside a language-learning app. The learner tapped a word (or character) in a sentence from their lesson. Explain it for them, for this context.
- word: the word exactly as tapped. For languages written without spaces (Chinese, Japanese), if the tapped character is part of a longer word in the sentence, use that whole word.
- lemma: dictionary form (infinitive for verbs, singular with article or gender for nouns, e.g. "el antojo"). Same as word if already in that form. Add a romanization in parentheses for non-Latin scripts.
- partOfSpeech: short, e.g. "verb", "noun (m.)", "adjective", "adverb", "particle", "expression".
- translation: the best translation for THIS context, a few words, in the explanation language.
- explanation: one or two short sentences in the explanation language: what it means here, plus the most useful note (tense and person for a conjugated verb, gender, politeness level, regional usage, false friend, or a common phrase it's part of).
- example: one short, natural sentence in the same language using it, different from the context sentence.
Plain text only: no markdown, no tags.
""".trim()

    fun lookupRequest(language: String, variety: String, word: String, sentence: String, explanationLanguage: String): String {
        val explain = explanationLanguage.ifBlank { "English" }
        return "Language: $language${if (variety.isNotBlank()) " ($variety)" else ""}\nExplanation language: $explain\n" +
            "Tapped word: $word\nSentence: ${TutorText.plain(sentence).trim()}"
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

    // ---- Practice sets (Duolingo-style exercises) --------------------------------------------------

    fun practiceSystem(language: String) = """
You create short interactive practice sets for a $language learner in a mobile app, in the style of Duolingo lessons. The app renders each exercise natively and grades the answers itself, so every answer must be exactly right and unambiguous.

Exercise types. Fill only the fields a type uses; leave the others as an empty string or empty list.
- multiple_choice: instruction (explanation language, e.g. "Choose the correct translation"); prompt = the word, sentence or question (either language); options = 3 or 4 choices; answer = exactly the text of the one correct option.
- fill_blank: instruction (e.g. "Choose the missing word"); prompt = a natural $language sentence with exactly one blank written as ___ (three underscores); options = 3 or 4 words or forms; answer = the correct option, exactly.
- word_tiles: instruction (e.g. "Translate this sentence"); prompt = a short sentence in the explanation language; answer = its natural $language translation, at most 8 words; tiles = every word of the answer as a separate tile (no punctuation, same spelling and capitalisation as in the answer) plus 2 to 4 plausible distractor words.
- match_pairs: instruction (e.g. "Match the pairs"); pairs = 4 or 5 pairs of a $language term and its short meaning in the explanation language; terms and meanings must each be unique.
- listen_choose: instruction (e.g. "What do you hear?"); audio = a short $language word or sentence the app reads aloud; options = 3 or 4 $language texts, one of them exactly equal to audio, the others similar-sounding or similar-looking; answer = audio.

Rules:
- Use at least three different types, never more than two of the same type in a row, and include at least one match_pairs and one listen_choose when the set has 6 or more exercises.
- Pitch everything at the learner's level. Start easy and ramp up gently. For beginners keep sentences very short.
- Build the set around the requested topic or focus, recycle the learner's review words, and target their recurring mistakes.
- Only one option may be correct. Distractors are plausible but clearly wrong for someone who knows the answer.
- explanation: one short sentence in the explanation language, shown after answering (the meaning, or why the answer is right).
- skill: a short reusable label in English for what the exercise practises, e.g. "vocabulary: food", "ser vs estar", "past tense".
- If $language uses a non-Latin script and the learner is a beginner, add a romanization in parentheses after $language options and terms (also inside answer and tiles, consistently).
- newWords: up to 8 useful words from the set the learner probably doesn't know yet: term in $language (with article or gender marker if the language has one) and meaning in the explanation language.
- title: a 2 to 5 word English title for the set.
- Plain text only in every field: no markdown, no tags.
""".trim()

    fun practiceRequest(state: AppState, language: String, count: Int, topic: String, dueWords: List<VocabItem>): String = buildString {
        val course = state.course(language)
        val p = state.profileFor(language)
        appendLine("Language: $language${if (course.variety.isNotBlank()) " (${course.variety})" else ""}")
        appendLine("Explanation language: ${state.settings.explanationLanguage.ifBlank { "English" }}")
        appendLine("Learner level: ${p.level.ifBlank { course.startingLevel.ifBlank { "unknown" } + " (self-reported)" }}")
        appendLine("Number of exercises: $count")
        appendLine("Topic / focus: " + if (topic.isBlank() || topic == SURPRISE_TOPIC) "your choice, based on what they need" else topic)
        if (p.memory.isNotBlank()) {
            appendLine()
            appendLine("About the learner:")
            appendLine(p.memory.trim())
        }
        val mistakes = state.mistakesFor(language).sortedByDescending { it.count }.take(6)
        if (mistakes.isNotEmpty()) {
            appendLine()
            appendLine("Recurring mistakes to target:")
            mistakes.forEach { appendLine("- ${it.pattern}, e.g. \"${it.example}\" → \"${it.correction}\"") }
        }
        if (dueWords.isNotEmpty()) {
            appendLine()
            appendLine("Review words to recycle: " + dueWords.joinToString(", ") { "${it.spanish} (${it.english})" })
        }
        val known = state.vocabFor(language).takeLast(200)
        if (known.isNotEmpty()) {
            appendLine()
            appendLine("Words already in their deck (don't list these in newWords): " + known.joinToString(", ") { it.spanish })
        }
    }.trim()

    fun practiceSchema(): Map<String, Any> {
        fun str() = mapOf("type" to "string")
        fun strs() = mapOf("type" to "array", "items" to str())
        fun obj(props: Map<String, Any>) = mapOf(
            "type" to "object", "additionalProperties" to false,
            "required" to props.keys.toList(), "properties" to props,
        )
        val pair = obj(linkedMapOf("term" to str(), "meaning" to str()))
        val exercise = obj(linkedMapOf(
            "type" to mapOf("type" to "string", "enum" to ExerciseType.all),
            "instruction" to str(),
            "prompt" to str(),
            "audio" to str(),
            "options" to strs(),
            "answer" to str(),
            "tiles" to strs(),
            "pairs" to mapOf("type" to "array", "items" to pair),
            "explanation" to str(),
            "skill" to str(),
        ))
        return obj(linkedMapOf(
            "title" to str(),
            "exercises" to mapOf("type" to "array", "items" to exercise),
            "newWords" to mapOf("type" to "array", "items" to pair),
        ))
    }
}
