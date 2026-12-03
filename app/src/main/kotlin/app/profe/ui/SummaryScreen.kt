package app.profe.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.profe.core.LessonRecord
import app.profe.core.LessonStatus
import app.profe.core.Speaker
import app.profe.profe
import app.profe.speech.Tts
import java.util.Locale
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun SummaryScreen(lessonId: String, onDone: () -> Unit) {
    val app = LocalContext.current.profe
    val state by app.repo.state.collectAsStateWithLifecycle()
    val lesson = state.lessons.firstOrNull { it.id == lessonId } ?: return
    val streak = app.repo.streak()
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("🎉", style = MaterialTheme.typography.displayMedium, modifier = Modifier.align(Alignment.CenterHorizontally))
            Text(
                lesson.report?.encouragement?.ifBlank { null } ?: "Great work!",
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "🔥 ${streak.current}-day streak · ${lesson.minutes} min",
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
            ReportBody(lesson)
        }
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth().padding(16.dp).height(56.dp)) { Text("Done") }
    }
}

@Composable
fun ReportBody(lesson: LessonRecord) {
    val r = lesson.report ?: return
    SectionCard("Summary") { Text(r.summary) }
    if (r.highlights.isNotEmpty()) {
        SectionCard("What went well") { r.highlights.forEach { Text("✓ $it") } }
    }
    if (r.newVocabulary.isNotEmpty()) {
        SectionCard("New words (added to your deck)") {
            r.newVocabulary.forEachIndexed { i, v ->
                if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text(v.spanish, fontWeight = FontWeight.SemiBold)
                Text(v.english, style = MaterialTheme.typography.bodyMedium)
                if (v.example.isNotBlank()) Text("“${v.example}”", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (r.mistakes.isNotEmpty()) {
        SectionCard("To practise") {
            r.mistakes.forEachIndexed { i, m ->
                if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text(m.pattern, fontWeight = FontWeight.SemiBold)
                Text("✗ ${m.example}", style = MaterialTheme.typography.bodyMedium)
                Text("✓ ${m.correction}", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    if (!lesson.practice && (r.estimatedLevel.isNotBlank() || r.suggestedTopics.isNotEmpty())) {
        SectionCard(if (r.estimatedLevel.isNotBlank()) "Estimated level: ${r.estimatedLevel}" else "Next time") {
            if (r.suggestedTopics.isNotEmpty()) Text("Next time: " + r.suggestedTopics.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private val detailFmt = DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LessonDetailScreen(lessonId: String, onBack: () -> Unit) {
    val app = LocalContext.current.profe
    val state by app.repo.state.collectAsStateWithLifecycle()
    val lesson = state.lessons.firstOrNull { it.id == lessonId }
    val context = LocalContext.current
    val transcript = remember(lessonId) { app.repo.transcript(lessonId).filter { !it.hidden } }
    val scope = rememberCoroutineScope()
    val lookup = remember(lessonId) { WordLookup(app, lessonId, scope) }
    val tts = remember { Tts(context) }
    DisposableEffect(Unit) { onDispose { tts.shutdown() } }
    tts.locale = Tts.localeFor(lesson?.language ?: "Spanish", state.course(lesson?.language ?: "Spanish").variety)
    tts.explanationLocale = Tts.explanationLocale(state.settings.explanationLanguage)
    WordLookupDialog(lookup, onSpeak = { tts.speak(it, state.settings.speechRate) })
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(lesson?.topic ?: "Lesson", maxLines = 1) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        if (lesson == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Not found") }; return }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                Instant.ofEpochMilli(lesson.startedAt).atZone(ZoneId.systemDefault()).format(detailFmt) +
                    " · ${lesson.minutes} min · ${formatUsd(lesson.costUsd)}" +
                    if (lesson.status == LessonStatus.ABANDONED) " · not finished" else "",
                style = MaterialTheme.typography.bodySmall,
            )
            ReportBody(lesson)
            SectionCard("Conversation") {
                transcript.forEach { m ->
                    Text(
                        (if (m.speaker == Speaker.TUTOR) "Profe: " else "You: "),
                        fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall,
                    )
                    if (m.speaker == Speaker.TUTOR) {
                        Column(Modifier.padding(bottom = 8.dp)) { TutorMessageText(m, lookup) }
                    } else {
                        Text(m.text, modifier = Modifier.padding(bottom = 8.dp))
                    }
                }
                if (transcript.isEmpty()) Text("No messages.")
            }
        }
    }
}
