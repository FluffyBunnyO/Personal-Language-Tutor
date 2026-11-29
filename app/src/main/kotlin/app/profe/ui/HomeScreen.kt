package app.profe.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.profe.core.Languages
import app.profe.core.Stats
import app.profe.profe
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(onStart: () -> Unit, onWords: () -> Unit, onSettings: () -> Unit, onLesson: (String) -> Unit) {
    val app = LocalContext.current.profe
    val scope = rememberCoroutineScope()
    val state by app.repo.state.collectAsStateWithLifecycle()
    val course = state.activeCourse ?: return
    val lang = course.language
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val streak = Stats.streak(state.lessons, today, zone)
    val minutesToday = Stats.minutesByDay(state.lessons, zone)[today] ?: 0
    val goal = state.settings.dailyGoalMinutes
    val due = app.repo.dueWords(lang).size
    val spent = Stats.costThisMonth(state.lessons, today, zone)
    val hasKey = app.keys.hasKey()
    val hour = LocalTime.now().hour
    val greeting = when { hour < 12 -> "Good morning"; hour < 18 -> "Good afternoon"; else -> "Good evening" } +
        (state.settings.learnerName.trim().takeIf { it.isNotEmpty() }?.let { ", $it!" } ?: "!")

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(greeting, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        CourseChips(state) { l -> scope.launch { app.repo.setActiveLanguage(l); app.onProgressChanged() } }

        if (!hasKey) {
            SectionCard("Connect Claude first", container = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.clickable(onClick = onSettings)) {
                Text("Paste your Anthropic API key in Settings so your tutor can talk to you. Tap here.")
            }
        }

        SectionCard(container = if (streak.doneToday) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🔥", fontSize = 40.sp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("${streak.current}-day streak", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        when {
                            streak.doneToday -> "Done for today. See you tomorrow!"
                            streak.current > 0 -> "Practise today to keep it going."
                            else -> "Start a streak today."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(progress = { (minutesToday / goal.toFloat()).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            Text("$minutesToday / $goal min today · best streak ${streak.longest}", style = MaterialTheme.typography.bodySmall)
        }

        Button(onClick = onStart, modifier = Modifier.fillMaxWidth().height(64.dp), enabled = hasKey) {
            Text(
                (if (state.activeLesson(lang) != null) "Continue " else "Start ") + "${Languages.flag(lang)} $lang lesson",
                style = MaterialTheme.typography.titleMedium,
            )
        }

        if (due > 0) {
            SectionCard(modifier = Modifier.clickable(onClick = onWords)) {
                Text("🧠 $due ${if (due == 1) "word" else "words"} to review", style = MaterialTheme.typography.titleMedium)
                Text("Quick flashcards. Your tutor will also slip them into today's chat.", style = MaterialTheme.typography.bodySmall)
            }
        }

        val p = state.profileFor(lang)
        if (p.level.isNotBlank()) {
            SectionCard("$lang level: ${p.level}") {
                Text("${state.completedFor(lang).size} lessons · ${state.vocabFor(lang).size} words in your deck", style = MaterialTheme.typography.bodyMedium)
            }
        }

        state.completedFor(lang).lastOrNull()?.let { last ->
            SectionCard("Last lesson", modifier = Modifier.clickable { onLesson(last.id) }) {
                Text(last.topic, fontWeight = FontWeight.Medium)
                last.report?.let { Text(it.summary, style = MaterialTheme.typography.bodyMedium, maxLines = 3) }
            }
        }

        if (spent > state.settings.monthlyBudgetUsd) {
            SectionCard(container = MaterialTheme.colorScheme.errorContainer) {
                Text("⚠️ API spend this month is ${formatUsd(spent)}, over your ${formatUsd(state.settings.monthlyBudgetUsd)} budget. Consider a cheaper model in Settings.")
            }
        }
    }
}
