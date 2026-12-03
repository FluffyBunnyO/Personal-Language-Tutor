package app.profe.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.profe.core.Languages
import app.profe.core.LessonStyle
import app.profe.core.Practice
import app.profe.core.Prompts
import app.profe.profe
import kotlinx.coroutines.launch

private val defaultTopics = listOf(
    "My daily life", "Travel and plans", "Food and restaurants", "Work and tech", "Movies, series and music",
)
private const val OTHER = "__other__"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SurveyScreen(onBack: () -> Unit, onStarted: (lessonId: String, practice: Boolean) -> Unit) {
    val app = LocalContext.current.profe
    val state = app.repo.state.value
    val lang = state.activeCourse?.language ?: return
    val scope = rememberCoroutineScope()
    val times = listOf(5, 10, 15, 20, 30)
    var minutes by rememberSaveable { mutableIntStateOf(times.minByOrNull { kotlin.math.abs(it - state.settings.dailyGoalMinutes) } ?: 10) }
    val suggestions = state.profileFor(lang).suggestedTopics.ifEmpty { defaultTopics }.take(4)
    var topic by rememberSaveable { mutableStateOf<String?>(null) }
    var other by rememberSaveable { mutableStateOf("") }
    var voice by rememberSaveable { mutableStateOf(false) }
    val course = state.course(lang)
    var style by rememberSaveable {
        mutableStateOf(
            if (course.style.isBlank() && !course.guided && state.completedFor(lang).isEmpty() && course.startingLevel == "Beginner") LessonStyle.GUIDED
            else course.lastStyle
        )
    }
    val practice = style == LessonStyle.PRACTICE
    var starting by remember { mutableStateOf(false) }

    val chosenTopic = when (topic) {
        null -> null
        OTHER -> other.trim().takeIf { it.isNotEmpty() }
        else -> topic
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("New ${Languages.flag(lang)} $lang lesson") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("How much time do you have?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                times.forEach { t -> FilterChip(selected = minutes == t, onClick = { minutes = t }, label = { Text("$t min") }) }
            }
            if (practice) Text("About ${Practice.countFor(minutes)} exercises", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Text("Lesson style", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = style == LessonStyle.CONVERSATION, onClick = { style = LessonStyle.CONVERSATION }, label = { Text("💬 Conversation") })
                FilterChip(selected = style == LessonStyle.GUIDED, onClick = { style = LessonStyle.GUIDED }, label = { Text("🧩 Guided chat") })
                FilterChip(selected = practice, onClick = { style = LessonStyle.PRACTICE }, label = { Text("🎯 Practice set") })
            }
            Text(
                when (style) {
                    LessonStyle.GUIDED -> "For beginners: Profe explains in ${state.settings.explanationLanguage.ifBlank { "English" }}, teaches a little $lang at a time, and you answer by tapping options."
                    LessonStyle.PRACTICE -> "Quick exercises: multiple choice, word tiles, matching, fill in the blank and listening, with instant feedback."
                    else -> "Chat freely in $lang, typing or speaking, with corrections as you go."
                },
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(8.dp))
            Text(if (practice) "What should the exercises focus on?" else "What do you want to talk about?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                suggestions.forEach { s -> FilterChip(selected = topic == s, onClick = { topic = s }, label = { Text(s) }) }
                FilterChip(selected = topic == Prompts.SURPRISE_TOPIC, onClick = { topic = Prompts.SURPRISE_TOPIC },
                    label = { Text("🤷 I don't know, surprise me") })
                FilterChip(selected = topic == OTHER, onClick = { topic = OTHER }, label = { Text("✍️ Something else…") })
            }
            if (topic == OTHER) {
                OutlinedTextField(
                    value = other, onValueChange = { other = it },
                    label = { Text("Topic, situation, or grammar point") },
                    placeholder = { Text("e.g. a job interview, the past tense, my next trip") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(8.dp))
            if (!practice) Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("🎙️ Voice mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Hold the mic to speak; Profe reads replies aloud.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = voice, onCheckedChange = { voice = it })
            }
        }
        Button(
            onClick = {
                val t = chosenTopic ?: return@Button
                starting = true
                scope.launch { onStarted(app.repo.startLesson(minutes, t, voice && !practice, lang, style).id, practice) }
            },
            enabled = chosenTopic != null && !starting,
            modifier = Modifier.fillMaxWidth().padding(16.dp).height(56.dp),
        ) { Text("Let's go!", style = MaterialTheme.typography.titleMedium) }
    }
}
