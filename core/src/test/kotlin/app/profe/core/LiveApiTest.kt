package app.profe.core

import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Opt-in network tests (PROFE_LIVE_TEST=1). With ANTHROPIC_API_KEY set they run a real lesson turn + report;
 * without it they verify that requests serialize and an invalid key maps to a friendly error.
 */
class LiveApiTest {
    private val live = System.getenv("PROFE_LIVE_TEST") != null
    private val key = System.getenv("ANTHROPIC_API_KEY")

    @Test fun invalidKeyGivesFriendlyError() {
        assumeTrue(live)
        val client = TutorClient { "sk-ant-invalid-key-for-test" }
        val e = assertFailsWith<TutorException> {
            client.reply(Models.HAIKU, listOf(Prompts.tutorRules("Spanish"), "notes"),
                listOf(ChatMessage(Speaker.STUDENT, Prompts.KICKOFF, 0, hidden = true)), onText = {})
        }
        assertEquals("Your API key was rejected. Check it in Settings.", e.message)
        assertEquals("Your API key was rejected. Check it in Settings.", client.checkKey())
    }

    @Test fun realTurnAndReport() {
        assumeTrue(live && !key.isNullOrBlank())
        val model = System.getenv("PROFE_TEST_MODEL") ?: Models.DEFAULT
        val client = TutorClient { key }
        val lesson = LessonRecord("t", 0, plannedMinutes = 5, topic = "Comida", model = model)
        val history = mutableListOf(ChatMessage(Speaker.STUDENT, Prompts.KICKOFF, 0, hidden = true))
        val state = AppState(lessons = listOf(lesson))
        val system = listOf(Prompts.tutorRules("Spanish"), Prompts.lessonContext(state, lesson, java.time.ZonedDateTime.now(), emptyList()))
        val sb = StringBuilder()
        val r1 = client.reply(model, system, history, onText = { sb.append(it) })
        assertTrue(r1.text.isNotBlank()); assertEquals(r1.text, sb.toString().trim())
        println("TUTOR: ${r1.text}\nUSAGE: ${r1.usage}")
        history += ChatMessage(Speaker.TUTOR, r1.text, 1)
        history += ChatMessage(Speaker.STUDENT, "Ayer yo comí un tacos muy rico y después estoy cansado", 2)
        history += ChatMessage(Speaker.APP, Prompts.TIME_UP_NOTE, 3, hidden = true)
        val r2 = client.reply(model, system, history, onText = {})
        println("TUTOR: ${r2.text}\nUSAGE: ${r2.usage}")
        history += ChatMessage(Speaker.TUTOR, r2.text, 4)
        val (report, usage) = client.report(model, state, lesson, history)
        println("REPORT: $report\nUSAGE: $usage")
        assertTrue(Stats.levelValue(report.estimatedLevel) != null)
        val (info, lu) = client.lookup(model, "Spanish", "Mexican", "madrugar", "¿Te gusta madrugar los fines de semana?", "English")
        println("LOOKUP: $info\nUSAGE: $lu")
        assertTrue(info.translation.isNotBlank())
        val (set, pu) = client.practiceSet(model, "Spanish", Prompts.practiceRequest(state, "Spanish", 8, "Comida", emptyList()))
        println("PRACTICE: $set\nUSAGE: $pu")
        assertTrue(set.exercises.size >= 3)
    }
}
