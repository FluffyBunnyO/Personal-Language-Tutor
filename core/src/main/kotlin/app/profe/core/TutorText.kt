package app.profe.core

/**
 * The tutor wraps every non-Spanish stretch (explanations, glosses, correction reasons) in <exp>…</exp>.
 * This parses that markup for display and for text-to-speech (Spanish voice vs explanation-language voice).
 */
object TutorText {
    data class Segment(val text: String, val explanation: Boolean)

    /** A multiple-choice answer in guided mode: `<opt>…</opt>` or `<opt correct>…</opt>`. */
    data class Choice(val text: String, val correct: Boolean)

    private val optionTag = Regex("<opt(\\s+correct)?\\s*>(.*?)</opt>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    /** An option still streaming in (or a cut-off "<op"), hidden until complete. */
    private val partialOption = Regex("<opt[^\\n]*$|<(o(p(t)?)?)?$", RegexOption.IGNORE_CASE)

    /**
     * The answer options at the end of a guided-mode message. Options with the same text (ignoring case and
     * punctuation) are merged into one, which is correct if any copy was marked correct: the tutor only ever
     * sees the text of the answer, so two identical buttons must never be graded differently.
     */
    fun choices(raw: String): List<Choice> {
        val parsed = optionTag.findAll(raw).map { m ->
            Choice(plain(m.groupValues[2]).trim(), m.groupValues[1].isNotBlank())
        }.filter { it.text.isNotEmpty() }.toList()
        return parsed.groupBy { Practice.normalize(it.text) }.values.map { copies ->
            copies.first().copy(correct = copies.any { it.correct })
        }
    }

    /** Message text without the answer options. */
    fun body(raw: String): String = raw.replace(optionTag, "").replace(partialOption, "").trimEnd()

    private const val OPEN = "<exp>"
    private const val CLOSE = "</exp>"
    /** A tag cut off mid-stream, e.g. "...hola <ex" or "...</e". */
    private val partialTag = Regex("</?e?x?p?$")

    /** Splits text into Spanish / explanation segments. Tolerates unclosed and stray tags (and partial tags while streaming). */
    fun segments(raw: String): List<Segment> {
        val text = body(raw).replace(partialTag, "")
        val out = mutableListOf<Segment>()
        var i = 0
        var inExp = false
        while (i < text.length) {
            val tag = if (inExp) CLOSE else OPEN
            val other = if (inExp) OPEN else CLOSE
            val next = text.indexOf(tag, i, ignoreCase = true)
            val stray = text.indexOf(other, i, ignoreCase = true)
            // Drop a stray tag of the wrong kind (e.g. "</exp>" with no opener).
            if (stray >= 0 && (next < 0 || stray < next)) {
                if (stray > i) out += Segment(text.substring(i, stray), inExp)
                i = stray + other.length
                continue
            }
            val end = if (next < 0) text.length else next
            if (end > i) out += Segment(text.substring(i, end), inExp)
            if (next < 0) break
            i = next + tag.length
            inExp = !inExp
        }
        // Merge neighbours of the same kind.
        return out.fold(mutableListOf()) { acc, s ->
            val last = acc.lastOrNull()
            if (last != null && last.explanation == s.explanation) acc[acc.lastIndex] = last.copy(text = last.text + s.text)
            else acc += s
            acc
        }
    }

    /** Text without the language tags. */
    fun plain(raw: String): String = segments(raw).joinToString("") { it.text }

    /** Segments cleaned for text-to-speech, blank ones dropped. */
    fun speech(raw: String): List<Segment> =
        segments(raw).map { it.copy(text = cleanForSpeech(it.text)) }.filter { it.text.any(Char::isLetterOrDigit) }

    /** Removes symbols TTS engines read out loud ("paréntesis", "punto punto punto", emoji names...). */
    fun cleanForSpeech(s: String): String = s
        .replace("**", "").replace("__", "")
        .replace(Regex("\\.{2,}|…"), ", ")
        .replace(Regex("\\s+[—–-]\\s+|\\s*[—–]\\s*"), ", ")
        .replace(Regex("[()\\[\\]{}]"), ", ")
        .replace(Regex("[\"“”«»‹›*_#~`|<>^=+\\\\]"), "")
        .replace("/", " ")
        .replace(Regex("[\\p{So}\\p{Sk}\\p{Cs}\\uFE0F\\u200D]"), "")
        .replace(Regex("\\s+([,.!?;:])"), "$1")
        .replace(Regex(",\\s*(?=[,.!?;:])"), "")
        .replace(Regex("([¿¡])[,\\s]+"), "$1")
        .replace(Regex("\\s{2,}"), " ")
        .trim()
        .trim(',', ' ')

    private fun isWordChar(c: Char) = c.isLetter() || c == '\'' || c == '’'

    /** Scripts written without spaces: a tap selects one character and the lookup works out the word. */
    private fun isCjk(c: Char): Boolean {
        val b = Character.UnicodeBlock.of(c)
        return b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS || b == Character.UnicodeBlock.HIRAGANA ||
            b == Character.UnicodeBlock.KATAKANA || b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
            b == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS
    }

    /** The word around [offset] in [text] (letters incl. accents/ñ), or null if the tap wasn't on a word. */
    fun wordAt(text: String, offset: Int): IntRange? {
        if (text.isEmpty()) return null
        var i = offset.coerceIn(0, text.length)
        if (i == text.length || !isWordChar(text[i])) {
            if (i > 0 && isWordChar(text[i - 1])) i-- else return null
        }
        if (isCjk(text[i])) return i..i
        var s = i
        while (s > 0 && isWordChar(text[s - 1])) s--
        var e = i
        while (e < text.lastIndex && isWordChar(text[e + 1])) e++
        while (s <= e && !text[s].isLetter()) s++
        while (e >= s && !text[e].isLetter()) e--
        return if (s <= e) s..e else null
    }
}
