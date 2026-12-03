package app.profe.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PracticeTest {
    private val rnd = Random(1)

    @Test fun sanitizeRepairsAndDrops() {
        val set = PracticeSet("  ", listOf(
            Exercise(ExerciseType.MULTIPLE_CHOICE, prompt = "gato", options = listOf("dog", "house"), answer = "cat"),
            Exercise(ExerciseType.MULTIPLE_CHOICE, prompt = "", options = listOf("a", "b"), answer = "a"),           // no prompt
            Exercise(ExerciseType.FILL_BLANK, prompt = "Yo ____ cansado", options = listOf("estoy", "soy"), answer = "estoy"),
            Exercise(ExerciseType.FILL_BLANK, prompt = "No blank here", options = listOf("x", "y"), answer = "x"),   // dropped
            Exercise(ExerciseType.WORD_TILES, prompt = "I am tired", answer = "Estoy muy cansado.", tiles = listOf("Estoy", "cansado", "soy", "perro")),
            Exercise(ExerciseType.MATCH_PAIRS, pairs = listOf(MatchPair("gato", "cat"), MatchPair("perro", "dog"))), // too few
            Exercise(ExerciseType.LISTEN_CHOOSE, audio = "hola", options = listOf("ola", "hora"), answer = ""),
            Exercise("dance", prompt = "?"),
        ))
        val out = Practice.sanitize(set, rnd)
        assertEquals("Practice", out.title)
        assertEquals(listOf(ExerciseType.MULTIPLE_CHOICE, ExerciseType.FILL_BLANK, ExerciseType.WORD_TILES, ExerciseType.LISTEN_CHOOSE), out.exercises.map { it.type })
        assertTrue("cat" in out.exercises[0].options)
        assertEquals("Yo ___ cansado", out.exercises[1].prompt)
        val tiles = out.exercises[2].tiles
        assertTrue(listOf("Estoy", "muy", "cansado").all { it in tiles }, "answer words present: $tiles")
        assertTrue("soy" in tiles && "perro" in tiles)
        assertEquals("hola", out.exercises[3].answer)
        assertTrue("hola" in out.exercises[3].options)
    }

    @Test fun gradingIgnoresCaseAndPunctuation() {
        val e = Exercise(ExerciseType.WORD_TILES, prompt = "I am tired", answer = "¡Estoy muy cansado!")
        assertTrue(Practice.check(e, "estoy muy cansado"))
        assertFalse(Practice.check(e, "estoy cansado muy"))
        assertEquals(listOf("Estoy", "muy", "cansado"), Practice.tokens("¡Estoy muy cansado!"))
        assertEquals(6, Practice.countFor(5)); assertEquals(12, Practice.countFor(10)); assertEquals(24, Practice.countFor(30))
    }

    @Test fun applyRecordsMistakesWordsAndCompletion() {
        val lesson = LessonRecord("P", 0, plannedMinutes = 10, topic = "food", model = Models.OPUS, language = "Spanish", practice = true)
        val s0 = AppState(lessons = listOf(lesson), profiles = mapOf("Spanish" to LearnerProfile(memory = "- keep me", level = "A2")))
        val set = PracticeSet("Food basics", listOf(
            Exercise(ExerciseType.FILL_BLANK, prompt = "Yo ___ hambre", options = listOf("tengo", "soy"), answer = "tengo", skill = "tener expressions"),
            Exercise(ExerciseType.MATCH_PAIRS, pairs = listOf(MatchPair("pan", "bread"), MatchPair("agua", "water"), MatchPair("leche", "milk"))),
            Exercise(ExerciseType.MULTIPLE_CHOICE, prompt = "manzana", options = listOf("apple", "pear"), answer = "apple"),
        ), newWords = listOf(MatchPair("la manzana", "apple")))
        val results = listOf(ExerciseResult(false, "soy"), ExerciseResult(true, "", mistakes = 1), ExerciseResult(true, "apple"))
        val s1 = Practice.apply(s0, "P", set, results, 100)
        val l = s1.lessons.single()
        assertEquals(LessonStatus.COMPLETED, l.status)
        assertEquals("Practice set “Food basics”: 2 of 3 correct.", l.report!!.summary)
        assertEquals("Yo soy hambre", s1.mistakesFor("Spanish").single().example)
        assertEquals("Yo tengo hambre", s1.mistakesFor("Spanish").single().correction)
        assertEquals(listOf("la manzana"), s1.vocabFor("Spanish").map { it.spanish })
        assertEquals("- keep me", s1.profileFor("Spanish").memory) // notes untouched
        assertTrue(s1.profileFor("Spanish").levelHistory.isEmpty())
    }

    @Test fun schemaIsStrict() {
        @Suppress("UNCHECKED_CAST")
        val ex = ((Prompts.practiceSchema()["properties"] as Map<String, Any>)["exercises"] as Map<String, Any>)["items"] as Map<String, Any>
        assertEquals((ex["properties"] as Map<*, *>).keys.toList(), ex["required"])
        assertEquals(false, ex["additionalProperties"])
    }
}
