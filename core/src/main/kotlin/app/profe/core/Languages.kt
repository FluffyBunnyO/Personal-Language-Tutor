package app.profe.core

import java.util.Locale

/** Languages offered in the picker, with regional varieties and the speech locale used for each. */
object Languages {
    data class Variety(val label: String, val localeTag: String)
    data class Info(val name: String, val flag: String, val varieties: List<Variety>) {
        val defaultVariety get() = varieties.first()
    }

    private fun v(label: String, tag: String) = Variety(label, tag)

    val all = listOf(
        Info("Spanish", "🇪🇸", listOf(
            v("Latin American (neutral)", "es-MX"), v("Mexican", "es-MX"), v("Spain (Castilian)", "es-ES"),
            v("Argentine (Rioplatense)", "es-AR"), v("Colombian", "es-CO"), v("Caribbean", "es-US"),
        )),
        Info("French", "🇫🇷", listOf(v("France", "fr-FR"), v("Canadian (Québec)", "fr-CA"))),
        Info("Italian", "🇮🇹", listOf(v("Italy", "it-IT"))),
        Info("Portuguese", "🇧🇷", listOf(v("Brazilian", "pt-BR"), v("European", "pt-PT"))),
        Info("German", "🇩🇪", listOf(v("Germany", "de-DE"), v("Austrian", "de-AT"), v("Swiss", "de-CH"))),
        Info("English", "🇬🇧", listOf(v("American", "en-US"), v("British", "en-GB"), v("Australian", "en-AU"))),
        Info("Japanese", "🇯🇵", listOf(v("Standard (Tokyo)", "ja-JP"))),
        Info("Korean", "🇰🇷", listOf(v("Standard (Seoul)", "ko-KR"))),
        Info("Mandarin Chinese", "🇨🇳", listOf(v("Mainland (Simplified)", "zh-CN"), v("Taiwan (Traditional)", "zh-TW"))),
        Info("Dutch", "🇳🇱", listOf(v("Netherlands", "nl-NL"), v("Flemish", "nl-BE"))),
        Info("Russian", "🇷🇺", listOf(v("Standard", "ru-RU"))),
        Info("Arabic", "🇸🇦", listOf(v("Modern Standard", "ar-SA"), v("Egyptian", "ar-EG"), v("Levantine", "ar-LB"))),
        Info("Hebrew", "🇮🇱", listOf(v("Modern", "he-IL"))),
        Info("Greek", "🇬🇷", listOf(v("Standard", "el-GR"))),
        Info("Turkish", "🇹🇷", listOf(v("Standard", "tr-TR"))),
        Info("Polish", "🇵🇱", listOf(v("Standard", "pl-PL"))),
        Info("Swedish", "🇸🇪", listOf(v("Standard", "sv-SE"))),
        Info("Hindi", "🇮🇳", listOf(v("Standard", "hi-IN"))),
    )

    val levels = listOf("Beginner", "Basic", "Intermediate", "Advanced")

    fun info(name: String): Info? = all.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    fun flag(name: String): String = info(name)?.flag ?: "🌍"

    /** BCP-47 tag for text-to-speech / speech recognition. Falls back to matching the language name. */
    fun localeTag(language: String, variety: String): String {
        val i = info(language)
        if (i != null) return (i.varieties.firstOrNull { it.label == variety } ?: i.defaultVariety).localeTag
        return byDisplayName(language)?.toLanguageTag() ?: "en-US"
    }

    /** Locale for a language name typed by the user, e.g. "English" → en-US, "French" → fr. */
    fun explanationLocaleTag(language: String): String {
        val l = language.trim()
        if (l.isEmpty() || l.contains("english", ignoreCase = true)) return "en-US"
        info(l)?.let { return it.defaultVariety.localeTag }
        return byDisplayName(l)?.toLanguageTag() ?: "en-US"
    }

    private fun byDisplayName(name: String): Locale? =
        Locale.getAvailableLocales()
            .firstOrNull { it.getDisplayLanguage(Locale.ENGLISH).equals(name.trim(), ignoreCase = true) }
            ?.let { Locale.forLanguageTag(it.language) }
}
