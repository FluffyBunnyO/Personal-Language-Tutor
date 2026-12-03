package app.profe.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TutorTextTest {
    private fun seg(t: String, e: Boolean) = TutorText.Segment(t, e)

    @Test fun splitsSpanishAndExplanation() {
        assertEquals(
            listOf(seg("✏️ Estoy cansado — ", false), seg("use estar for temporary states", true)),
            TutorText.segments("✏️ Estoy cansado — <exp>use estar for temporary states</exp>"),
        )
        assertEquals(
            listOf(seg("**la sobremesa** (", false), seg("after-meal chat", true), seg("). ¿Te gusta?", false)),
            TutorText.segments("**la sobremesa** (<exp>after-meal chat</exp>). ¿Te gusta?"),
        )
    }

    @Test fun toleratesBrokenAndPartialTags() {
        assertEquals(listOf(seg("Hola ", false), seg("hello", true)), TutorText.segments("Hola <exp>hello"))
        assertEquals(listOf(seg("Hola ", false)), TutorText.segments("Hola <ex"))
        assertEquals(listOf(seg("Hola ", false), seg("hi", true)), TutorText.segments("Hola <exp>hi</e"))
        assertEquals("Hola amigo", TutorText.plain("Hola </exp>amigo"))
        assertEquals("Sin etiquetas.", TutorText.plain("Sin etiquetas."))
    }

    @Test fun cleansSymbolsForSpeech() {
        assertEquals("Bueno, pues, vamos", TutorText.cleanForSpeech("Bueno... pues… vamos"))
        assertEquals("la sobremesa, lingering", TutorText.cleanForSpeech("**la sobremesa** (lingering)"))
        assertEquals("Estoy cansado", TutorText.cleanForSpeech("✏️ Estoy cansado —"))
        assertEquals("¿Qué tal? Genial", TutorText.cleanForSpeech("¿Qué tal? 😄 \"Genial\""))
        assertEquals("él o ella", TutorText.cleanForSpeech("él o ella").let { it })
        assertEquals("él ella", TutorText.cleanForSpeech("él/ella"))
        assertEquals("¿Sabes?", TutorText.cleanForSpeech("¿... Sabes?"))
    }

    @Test fun speechSegmentsDropEmptyPieces() {
        val s = TutorText.speech("✏️ Estoy cansado — <exp>use estar for temporary states</exp>\n¿Y tú?")
        assertEquals(listOf(seg("Estoy cansado", false), seg("use estar for temporary states", true), seg("¿Y tú?", false)), s)
    }

    @Test fun findsTappedWord() {
        val t = "¿Te gusta madrugar, o prefieres dormir?"
        assertEquals("madrugar", t.substring(TutorText.wordAt(t, 12)!!))
        assertEquals("madrugar", t.substring(TutorText.wordAt(t, 18)!!)) // just after the last letter
        assertEquals("Te", t.substring(TutorText.wordAt(t, 1)!!))
        assertNull(TutorText.wordAt(t, 0)) // on "¿"
        assertEquals("niño", "un niño.".substring(TutorText.wordAt("un niño.", 5)!!))
        assertNull(TutorText.wordAt("", 0))
        assertEquals("猫", "我的猫很可爱".substring(TutorText.wordAt("我的猫很可爱", 2)!!))
    }

    @Test fun parsesGuidedChoices() {
        val msg = "<exp>Great! Now, how do you say \"cat\"?</exp>\n<opt>el perro</opt>\n<opt correct>el gato</opt>\n<opt><exp>I'm a cat</exp></opt>"
        assertEquals(
            listOf(TutorText.Choice("el perro", false), TutorText.Choice("el gato", true), TutorText.Choice("I'm a cat", false)),
            TutorText.choices(msg),
        )
        assertEquals("<exp>Great! Now, how do you say \"cat\"?</exp>", TutorText.body(msg))
        assertEquals("Great! Now, how do you say \"cat\"?", TutorText.plain(msg))
        // speech never reads the options
        assertEquals(listOf(seg("Great! Now, how do you say cat?", true)), TutorText.speech(msg))
    }

    @Test fun hidesOptionsWhileStreaming() {
        assertEquals("¿Qué es?", TutorText.plain("¿Qué es?\n<opt>el ga"))
        assertEquals("¿Qué es?", TutorText.plain("¿Qué es?\n<op"))
        assertEquals("¿Qué es?", TutorText.plain("¿Qué es?\n<opt correct>el gato</opt>\n<opt>el pe"))
        assertEquals(emptyList(), TutorText.choices("Hola, ¿qué tal?"))
    }

    @Test fun duplicateChoicesAreMerged() {
        val msg = "¿Cómo se dice cat?\n<opt>el gato</opt>\n<opt>el perro</opt>\n<opt correct>El gato.</opt>\n<opt>la casa</opt>"
        assertEquals(
            listOf(TutorText.Choice("el gato", true), TutorText.Choice("el perro", false), TutorText.Choice("la casa", false)),
            TutorText.choices(msg),
        )
    }
}
