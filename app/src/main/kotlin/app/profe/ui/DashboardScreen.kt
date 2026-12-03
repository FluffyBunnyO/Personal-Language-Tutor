package app.profe.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.profe.core.LessonStatus
import app.profe.core.Srs
import app.profe.core.Stats
import app.profe.profe
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.launch

private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM")
private val shortFmt = DateTimeFormatter.ofPattern("d/M")

@Composable
fun DashboardScreen(onLesson: (String) -> Unit) {
    val app = LocalContext.current.profe
    val state by app.repo.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val lang = state.activeCourse?.language ?: return
    val streak = Stats.streak(state.lessons, today, zone)
    val completed = state.completedFor(lang)
    val totalMin = completed.sumOf { it.minutes }
    val vocab = state.vocabFor(lang)
    val learned = vocab.count { Srs.isLearned(it.srs) }
    val profile = state.profileFor(lang)
    var editingMemory by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Your progress", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        CourseChips(state) { l -> scope.launch { app.repo.setActiveLanguage(l); app.onProgressChanged() } }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("🔥 Streak", "${streak.current}", "best ${streak.longest}", Modifier.weight(1f))
            StatTile("📚 Lessons", "${completed.size}", formatMinutes(totalMin), Modifier.weight(1f))
            StatTile("🎯 Level", profile.level.ifBlank { "—" }, "estimated", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("🧠 Words", "${vocab.size}", "$learned learned", Modifier.weight(1f))
            StatTile("⏰ Review", "${app.repo.dueWords(lang).size}", "due now", Modifier.weight(1f))
            StatTile("💳 This month", formatUsd(Stats.costThisMonth(state.lessons, today, zone)), "API spend", Modifier.weight(1f))
        }

        SectionCard("Activity, all languages (12 weeks)") { Heatmap(Stats.minutesByDay(state.lessons, zone), today, state.settings.dailyGoalMinutes) }
        SectionCard("Minutes per week, all languages") { WeeklyBars(Stats.weeklyMinutes(state.lessons, today, zone, 8)) }

        val levels = profile.levelHistory.mapNotNull { p -> Stats.levelValue(p.level)?.let { it to p } }
        if (levels.size >= 2) {
            SectionCard("$lang level") {
                Text("${levels.first().second.level} → ${levels.last().second.level} over ${levels.size} lessons",
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                LevelLine(levels.map { it.first })
            }
        }

        val mistakes = state.mistakesFor(lang)
        if (mistakes.isNotEmpty()) {
            SectionCard("Common mistakes") {
                mistakes.sortedByDescending { it.count }.take(5).forEachIndexed { i, m ->
                    if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    Row {
                        Text(m.pattern, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        Text("×${m.count}", style = MaterialTheme.typography.bodyMedium)
                    }
                    Text("✓ ${m.correction}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        SectionCard("What Profe knows about you ($lang)", modifier = Modifier.clickable { editingMemory = true }) {
            Text(profile.memory.ifBlank { "Nothing yet. Profe writes notes about you after each lesson." },
                style = MaterialTheme.typography.bodyMedium)
            Text("Tap to edit or correct", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }

        val spent = Stats.costThisMonth(state.lessons, today, zone)
        val budget = state.settings.monthlyBudgetUsd
        SectionCard("API spend this month") {
            Text("${formatUsd(spent)} of ${formatUsd(budget)} budget")
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(progress = { if (budget > 0) (spent / budget).toFloat().coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth())
            Text("Estimated from token usage. All-time: ${formatUsd(state.lessons.sumOf { it.costUsd })}",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        }

        val history = state.lessonsFor(lang).filter { it.status != LessonStatus.IN_PROGRESS }.asReversed().take(40)
        if (history.isNotEmpty()) {
            SectionCard("History") {
                history.forEachIndexed { i, l ->
                    if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    Column(Modifier.fillMaxWidth().clickable { onLesson(l.id) }.padding(vertical = 2.dp)) {
                        Row {
                            Text(Stats.localDate(l.startedAt, zone).format(dayFmt), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                            Text(if (l.status == LessonStatus.ABANDONED) "unfinished" else "${l.minutes} min", style = MaterialTheme.typography.labelMedium)
                        }
                        Text((if (l.practice) "🎯 " else if (l.guided) "🧩 " else "") + l.topic, fontWeight = FontWeight.Medium)
                        l.report?.let { Text(it.summary, style = MaterialTheme.typography.bodySmall, maxLines = 2) }
                    }
                }
            }
        }
    }

    if (editingMemory) {
        var text by remember { mutableStateOf(profile.memory) }
        AlertDialog(
            onDismissRequest = { editingMemory = false },
            title = { Text("Learner notes") },
            text = {
                OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth().height(320.dp))
            },
            confirmButton = {
                TextButton(onClick = { scope.launch { app.repo.updateMemory(lang, text) }; editingMemory = false }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingMemory = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun StatTile(label: String, value: String, sub: String, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** GitHub-style calendar: one column per week, Monday on top. Single-hue sequential scale; tap a day for details. */
@Composable
private fun Heatmap(byDay: Map<LocalDate, Int>, today: LocalDate, goal: Int) {
    val weeks = 12
    val start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks((weeks - 1).toLong())
    val empty = MaterialTheme.colorScheme.surface
    val hue = MaterialTheme.colorScheme.primary
    val steps = listOf(0.35f, 0.6f, 0.8f, 1f).map { lerp(empty, hue, it) }
    fun color(min: Int): Color = when {
        min <= 0 -> empty
        min < goal / 2 -> steps[0]
        min < goal -> steps[1]
        min < goal * 2 -> steps[2]
        else -> steps[3]
    }
    var selected by remember { mutableStateOf<LocalDate?>(null) }
    Canvas(
        Modifier.fillMaxWidth().aspectRatio(weeks / 7f).pointerInput(start) {
            detectTapGestures { o ->
                val cell = size.width / weeks.toFloat()
                val w = (o.x / cell).toInt().coerceIn(0, weeks - 1)
                val d = (o.y / cell).toInt().coerceIn(0, 6)
                val date = start.plusDays((w * 7 + d).toLong())
                selected = if (date.isAfter(today)) null else date
            }
        }
    ) {
        val cell = size.width / weeks
        val gap = 2.dp.toPx()
        for (w in 0 until weeks) for (d in 0 until 7) {
            val date = start.plusDays((w * 7 + d).toLong())
            if (date.isAfter(today)) continue
            drawRoundRect(
                color = color(byDay[date] ?: 0),
                topLeft = Offset(w * cell + gap / 2, d * cell + gap / 2),
                size = Size(cell - gap, cell - gap),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
            if (date == selected) {
                drawRoundRect(
                    color = hue, topLeft = Offset(w * cell + gap / 2, d * cell + gap / 2),
                    size = Size(cell - gap, cell - gap), cornerRadius = CornerRadius(4.dp.toPx()),
                    style = Stroke(2.dp.toPx()),
                )
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            selected?.let { "${it.format(dayFmt)}: ${byDay[it] ?: 0} min" } ?: "Tap a day for details",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
        )
        Text("less ", style = MaterialTheme.typography.labelSmall)
        (listOf(empty) + steps).forEach { c ->
            Canvas(Modifier.width(12.dp).height(12.dp)) { drawRoundRect(c, cornerRadius = CornerRadius(3.dp.toPx())) }
            Spacer(Modifier.width(2.dp))
        }
        Text(" more", style = MaterialTheme.typography.labelSmall)
    }
}

/** Thin single-series bars with rounded tops anchored to the baseline. Tap a bar to see its value. */
@Composable
private fun WeeklyBars(weeks: List<Pair<LocalDate, Int>>) {
    val max = (weeks.maxOfOrNull { it.second } ?: 0).coerceAtLeast(10)
    val bar = MaterialTheme.colorScheme.primary
    val axis = MaterialTheme.colorScheme.outlineVariant
    var selected by remember { mutableIntStateOf(weeks.lastIndex) }
    Text(
        weeks.getOrNull(selected)?.let { (d, m) -> "Week of ${d.format(dayFmt)}: ${formatMinutes(m)}" } ?: "",
        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
    )
    Spacer(Modifier.height(8.dp))
    Canvas(
        Modifier.fillMaxWidth().height(120.dp).pointerInput(weeks.size) {
            detectTapGestures { o -> selected = (o.x / (size.width / weeks.size.toFloat())).toInt().coerceIn(0, weeks.lastIndex) }
        }
    ) {
        val slot = size.width / weeks.size
        val barW = slot * 0.5f
        val r = 4.dp.toPx()
        weeks.forEachIndexed { i, (_, m) ->
            if (m <= 0) return@forEachIndexed
            val h = (m / max.toFloat()) * (size.height - r)
            val left = i * slot + (slot - barW) / 2
            val path = Path().apply {
                // rounded top corners only; square at the baseline
                moveTo(left, size.height)
                lineTo(left, size.height - h + r)
                quadraticTo(left, size.height - h, left + r, size.height - h)
                lineTo(left + barW - r, size.height - h)
                quadraticTo(left + barW, size.height - h, left + barW, size.height - h + r)
                lineTo(left + barW, size.height)
                close()
            }
            drawPath(path, color = if (i == selected) bar else bar.copy(alpha = 0.55f))
        }
        drawLine(axis, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
    }
    Row(Modifier.fillMaxWidth()) {
        weeks.forEach { (d, _) ->
            Text(d.format(shortFmt), Modifier.weight(1f), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** CEFR estimate after each lesson (A1 = 1 … C2 = 10): 2px line with 8px markers. */
@Composable
private fun LevelLine(values: List<Int>) {
    val line = MaterialTheme.colorScheme.primary
    val ring = MaterialTheme.colorScheme.surfaceVariant
    val lo = (values.min() - 1).coerceAtLeast(0)
    val hi = values.max() + 1
    Canvas(Modifier.fillMaxWidth().height(100.dp)) {
        val inset = 6.dp.toPx()
        val stepX = if (values.size > 1) (size.width - 2 * inset) / (values.size - 1) else 0f
        fun pt(i: Int) = Offset(inset + i * stepX, size.height - (values[i] - lo) / (hi - lo).toFloat() * size.height)
        val path = Path().apply {
            moveTo(pt(0).x, pt(0).y)
            for (i in 1 until values.size) lineTo(pt(i).x, pt(i).y)
        }
        drawPath(path, line, style = Stroke(2.dp.toPx()))
        val last = values.lastIndex
        for (i in values.indices) {
            if (i != 0 && i != last && values.size > 12) continue
            drawCircle(ring, radius = 5.dp.toPx(), center = pt(i))
            drawCircle(line, radius = 4.dp.toPx(), center = pt(i))
        }
    }
}
