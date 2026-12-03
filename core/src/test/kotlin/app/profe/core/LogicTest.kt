package app.profe.core

import com.anthropic.models.messages.MessageCreateParams
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LogicTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private fun at(date: String, hh: Int, mm: Int = 0) =
        LocalDate.parse(date).atTime(hh, mm).atZone(zone).toInstant().toEpochMilli()

    private fun done(date: String, hh: Int = 19, minutes: Int = 15) = LessonRecord(
        id = "$date-$hh", startedAt = at(date, hh), endedAt = at(date, hh) + minutes * 60_000L,
        plannedMinutes = 15, topic = "t", model = Models.OPUS, status = LessonStatus.COMPLETED,
    )

    @Test fun streakCountsConsecutiveDaysAndSurvivesUntilEndOfToday() {
        val lessons = listOf(done("2026-11-20"), done("2026-11-22"), done("2026-11-23"), done("2026-11-24"))
        val notYet = Stats.streak(lessons, LocalDate.parse("2026-11-25"), zone)
        assertEquals(3, notYet.current)
        assertFalse(notYet.doneToday)
        val broken = Stats.streak(lessons, LocalDate.parse("2026-11-26"), zone)
        assertEquals(0, broken.current)
        assertEquals(3, broken.longest)
        val today = Stats.streak(lessons + done("2026-11-25", 8), LocalDate.parse("2026-11-25"), zone)
        assertEquals(4, today.current)
        assertTrue(today.doneToday)
    }

    @Test fun lessonMinutesAreCapped() {
        val l = done("2026-11-20").copy(endedAt = at("2026-11-21", 9))
        assertEquals(35, l.minutes)
    }

    @Test fun srsIntervalsGrowAndLapsesReset() {
        var s = SrsState()
        val now = 0L
        s = Srs.review(s, Grade.GOOD, now); assertEquals(1.0, s.intervalDays)
        s = Srs.review(s, Grade.GOOD, now); assertEquals(3.0, s.intervalDays)
        s = Srs.review(s, Grade.GOOD, now); assertEquals(7.5, s.intervalDays)
        assertTrue(Srs.isLearned(s))
        s = Srs.review(s, Grade.AGAIN, now)
        assertEquals(0, s.reps); assertEquals(1, s.lapses); assertEquals(10 * 60_000L, s.dueAt)
    }

    @Test fun reminderUsesDefaultUntilItHasEvidence() {
        val state = AppState()
        val now = ZonedDateTime.of(2026, 11, 25, 9, 0, 0, 0, zone)
        val plan = ReminderPlanner.next(now, state)!!
        assertEquals(19, plan.at.hour); assertEquals(0, plan.at.minute)
        assertEquals(ReminderPlanner.Kind.PRIMARY, plan.kind)
    }

    @Test fun reminderLearnsUsualTimeAndLeadsIt() {
        // Weekday lessons around 07:30 for the last two weeks.
        val signals = (1..10).map { d ->
            val date = LocalDate.parse("2026-11-25").minusDays(d.toLong())
            ReminderSignal(date.atTime(7, 30).atZone(zone).toInstant().toEpochMilli(), SignalType.LESSON_STARTED)
        }
        val state = AppState(signals = signals, settings = Settings(quietEndMinute = 6 * 60))
        val now = ZonedDateTime.of(2026, 11, 25, 5, 0, 0, 0, zone) // Wednesday
        val plan = ReminderPlanner.next(now, state)!!
        assertEquals(7, plan.at.hour); assertEquals(15, plan.at.minute)
    }

    @Test fun reminderRespectsQuietHours() {
        val signals = (1..6).map { d ->
            ReminderSignal(LocalDate.parse("2026-11-25").minusDays(d.toLong()).atTime(6, 0).atZone(zone).toInstant().toEpochMilli(), SignalType.LESSON_STARTED)
        }
        val m = ReminderPlanner.primaryMinute(LocalDate.parse("2026-11-25"), Settings(), signals, zone)
        assertEquals(8 * 60, m) // pushed to the end of quiet hours
    }

    @Test fun followUpThenTomorrowAfterLessonDone() {
        val state = AppState()
        val evening = ZonedDateTime.of(2026, 11, 25, 19, 30, 0, 0, zone)
        val f = ReminderPlanner.next(evening, state)!!
        assertEquals(ReminderPlanner.Kind.FOLLOW_UP, f.kind)
        assertEquals(21, f.at.hour); assertEquals(30, f.at.minute) // capped 30 min before quiet hours
        val doneState = AppState(lessons = listOf(done("2026-11-25", 19)))
        val t = ReminderPlanner.next(evening, doneState)!!
        assertEquals(LocalDate.parse("2026-11-26"), t.at.toLocalDate())
    }

    @Test fun reportUpdatesMemoryVocabAndMistakes() {
        val lesson = LessonRecord("L1", 0, plannedMinutes = 10, topic = "food", model = Models.OPUS)
        val s0 = AppState(
            lessons = listOf(lesson),
            vocab = listOf(VocabItem("v1", "la sobremesa", "after-meal chat", addedAt = 0)),
            mistakes = listOf(MistakeRecord("ser vs estar", "Estoy cansado", "Soy cansado", 2, 0, 0)),
        )
        val report = LessonReport(
            summary = "Ordered food.",
            newVocabulary = listOf(
                VocabSuggestion("Sobremesa", "dup", "x"),
                VocabSuggestion("el aguacate", "avocado", "Me encanta el aguacate."),
            ),
            mistakes = listOf(MistakeNote("Ser vs estar", "Estoy feliz", "Soy feliz"), MistakeNote("por vs para", "para ti", "por ti")),
            learnerProfile = "- Likes food",
            estimatedLevel = "b1",
            suggestedTopics = listOf("A", "B", "C", "D", "E"),
        )
        val s1 = ProfeRepository.applyReport(s0, "L1", report, 1000)
        assertEquals(2, s1.vocab.size)
        assertEquals("el aguacate", s1.vocab.last().spanish)
        assertEquals(3, s1.mistakes.first { it.pattern == "ser vs estar" }.count)
        assertEquals(2, s1.mistakes.size)
        assertEquals("B1", s1.profileFor("Spanish").level)
        assertEquals(4, s1.profileFor("Spanish").suggestedTopics.size)
        assertEquals(LessonStatus.COMPLETED, s1.lessons.single().status)
    }

    @Test fun storeRoundTripsAndBacksUp() = runBlocking {
        val dir = Files.createTempDirectory("profe").toFile()
        val store = ProfeStore(dir)
        val repo = ProfeRepository(store) { 5_000L }
        val l = repo.startLesson(10, "viajes", voiceMode = false, language = "Spanish")
        repo.addMessage(l.id, ChatMessage(Speaker.STUDENT, "Hola", 6_000))
        repo.addMessage(l.id, ChatMessage(Speaker.TUTOR, "¡Hola!", 7_000))
        repo.store.update { it.copy(settings = it.settings.copy(courses = listOf(Course("Spanish")))) }
        repo.startLesson(5, "x", voiceMode = false, language = "Spanish", style = LessonStyle.GUIDED)
        assertTrue(store.state.value.course("Spanish").guided)
        assertEquals(LessonStyle.GUIDED, store.state.value.course("Spanish").lastStyle)
        assertTrue(store.state.value.lessons.last().guided)
        repo.abandonLesson(store.state.value.lessons.last().id)
        val reloaded = ProfeStore(dir)
        assertEquals(2, reloaded.state.value.lessons.size)
        assertEquals(1, reloaded.state.value.lessons.first().studentMessages)
        assertEquals(2, reloaded.transcript(l.id).size)

        val bundle = store.exportBundle()
        val other = ProfeStore(Files.createTempDirectory("profe2").toFile())
        other.importBundle(bundle)
        assertEquals(store.state.value, other.state.value)
        assertEquals(2, other.transcript(l.id).size)
        dir.deleteRecursively()
        Unit
    }

    @Test fun historyMapsAppNotesSafely() {
        val client = TutorClient { "test" }
        val h = listOf(
            ChatMessage(Speaker.STUDENT, Prompts.KICKOFF, 0, hidden = true),
            ChatMessage(Speaker.TUTOR, "¡Hola!", 1),
            ChatMessage(Speaker.STUDENT, "Hola, estoy bien", 2),
            ChatMessage(Speaker.APP, "2 minutes left", 3, hidden = true),
            ChatMessage(Speaker.TUTOR, "Genial", 4),
            ChatMessage(Speaker.STUDENT, "una pregunta", 5),
            ChatMessage(Speaker.APP, "time is up", 6, hidden = true),
            // the reply failed, then the learner wrote again:
            ChatMessage(Speaker.STUDENT, "¿hola?", 7),
        )
        val params = with(client) {
            MessageCreateParams.builder().model(Models.OPUS).maxTokens(10).addHistory(h).build()
        }
        val roles = params.messages().map { m ->
            when {
                m.isUser() -> "user"; m.isAssistant() -> "assistant"; m.isSystem() -> "system"; else -> "?"
            }
        }
        assertEquals(listOf("user", "assistant", "user", "system", "assistant", "user", "user"), roles)
        val lastUser = params.messages().last().asUser().content().string().get()
        assertTrue(lastUser.startsWith("(Note from the app: time is up)"))
    }

    @Test fun reportSchemaRequiresEveryProperty() {
        @Suppress("UNCHECKED_CAST")
        val schema = Prompts.reportSchema()
        val props = schema["properties"] as Map<String, Any>
        assertEquals(props.keys.toList(), schema["required"])
        assertEquals(false, schema["additionalProperties"])
    }

    @Test fun migratesSingleLanguageData() {
        val legacy = """{"version":1,"settings":{"learnerName":"Ana","dialect":"Mexican"},
            "profile":{"memory":"- likes tacos","level":"A2"},
            "lessons":[{"id":"L","startedAt":0,"plannedMinutes":10,"topic":"t","model":"m","status":"COMPLETED"}],
            "vocab":[{"id":"v","spanish":"hola","english":"hi","addedAt":0}]}"""
        val dir = Files.createTempDirectory("legacy").toFile()
        File(dir, "state.json").writeText(legacy)
        val s = ProfeStore(dir).state.value
        assertEquals(2, s.version)
        assertEquals(listOf(Course("Spanish", "Mexican")), s.settings.courses)
        assertEquals("Spanish", s.activeCourse?.language)
        assertEquals("A2", s.profileFor("Spanish").level)
        assertEquals("Spanish", s.lessons.single().language)
        assertEquals(1, s.vocabFor("Spanish").size)
        assertFalse(s.needsOnboarding)
        assertTrue(ProfeStore(Files.createTempDirectory("fresh").toFile()).state.value.needsOnboarding)
    }

    @Test fun languagesAreKeptSeparate() {
        val es = LessonRecord("E", 0, plannedMinutes = 10, topic = "t", model = Models.OPUS, language = "Spanish")
        val fr = LessonRecord("F", 0, plannedMinutes = 10, topic = "t", model = Models.OPUS, language = "French")
        var s = AppState(lessons = listOf(es, fr))
        s = ProfeRepository.applyReport(s, "E", LessonReport("s", newVocabulary = listOf(VocabSuggestion("la casa", "house", "")),
            mistakes = listOf(MistakeNote("gender", "la casa", "el casa")), learnerProfile = "- es", estimatedLevel = "B1"), 1)
        s = ProfeRepository.applyReport(s, "F", LessonReport("s", newVocabulary = listOf(VocabSuggestion("la maison", "house", ""), VocabSuggestion("la casa", "?", "")),
            mistakes = listOf(MistakeNote("gender", "la maison", "le maison")), learnerProfile = "- fr", estimatedLevel = "A1"), 2)
        assertEquals(listOf("la casa"), s.vocabFor("Spanish").map { it.spanish })
        assertEquals(listOf("la maison", "la casa"), s.vocabFor("French").map { it.spanish })
        assertEquals(1, s.mistakesFor("French").single().count)
        assertEquals("B1", s.profileFor("Spanish").level)
        assertEquals("- fr", s.profileFor("French").memory)
        assertEquals(2, ProfeRepository.dueWords(s, "French", Long.MAX_VALUE, 10).size)
    }

    @Test fun localeTags() {
        assertEquals("es-ES", Languages.localeTag("Spanish", "Spain (Castilian)"))
        assertEquals("pt-BR", Languages.localeTag("Portuguese", "unknown variety"))
        assertEquals("en-US", Languages.explanationLocaleTag("English"))
        assertEquals("fr-FR", Languages.explanationLocaleTag("french"))
    }

    @Test fun reportDecodesTermAndMeaning() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val r = json.decodeFromString(LessonReport.serializer(),
            """{"summary":"s","newVocabulary":[{"term":"le chat","meaning":"cat","example":"Le chat dort."}],"learnerProfile":"","estimatedLevel":"A1"}""")
        assertEquals("le chat", r.newVocabulary.single().spanish)
        assertEquals("cat", r.newVocabulary.single().english)
    }
}
