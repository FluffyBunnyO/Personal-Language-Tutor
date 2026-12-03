package app.profe.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.profe.core.Exercise
import app.profe.core.ExerciseResult
import app.profe.core.ExerciseType
import app.profe.core.Practice
import app.profe.profe
import app.profe.speech.Tts
import kotlinx.coroutines.delay

@Composable
fun PracticeScreen(lessonId: String, onClose: () -> Unit, onFinished: () -> Unit) {
    val context = LocalContext.current
    val app = context.profe
    val vm: PracticeViewModel = viewModel(key = "practice-$lessonId") { PracticeViewModel(app, lessonId) }
    val state by app.repo.state.collectAsStateWithLifecycle()
    val lesson = state.lessons.firstOrNull { it.id == lessonId }
    if (lesson == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Practice not found") }
        return
    }
    val settings = state.settings
    val tts = remember { Tts(context) }
    DisposableEffect(Unit) { onDispose { tts.shutdown() } }
    tts.locale = Tts.localeFor(lesson.language, state.course(lesson.language).variety)
    tts.explanationLocale = Tts.explanationLocale(settings.explanationLanguage)
    val speak: (String, Float) -> Unit = { text, rate -> tts.speak(text, rate) }

    var confirmQuit by remember { mutableStateOf(false) }
    LaunchedEffect(vm.done) { if (vm.done) onFinished() }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (vm.set == null) { vm.quit(); onClose() } else confirmQuit = true }) {
                Icon(Icons.Filled.Close, "Quit")
            }
            val progress = if (vm.total == 0) 0f else (vm.index + if (vm.checked != null) 1 else 0) / vm.total.toFloat()
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.weight(1f).height(10.dp))
            Spacer(Modifier.size(12.dp))
            Text("✓ ${vm.correctCount}", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.size(8.dp))
        }

        val current = vm.current
        when {
            vm.loading -> Centered {
                CircularProgressIndicator()
                Spacer(Modifier.height(16.dp))
                Text("Preparing your ${lesson.language} exercises…", style = MaterialTheme.typography.titleMedium)
                Text("This takes a few seconds.", style = MaterialTheme.typography.bodySmall)
            }
            vm.set == null -> Centered {
                Text(vm.error ?: "Something went wrong.", textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { vm.generate() }) { Text("Try again") }
            }
            vm.saving -> Centered {
                CircularProgressIndicator()
                Spacer(Modifier.height(16.dp))
                Text("Saving your results…")
            }
            current == null -> Centered {
                Text(vm.error ?: "All done!", textAlign = TextAlign.Center)
                if (vm.error != null) Button(onClick = { vm.retrySave() }) { Text("Retry saving") }
            }
            else -> {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    key(vm.index) {
                        ExerciseView(current, vm.checked, onSubmit = { vm.submit(it) }, speak = speak, rate = settings.speechRate)
                    }
                }
                vm.checked?.let { r ->
                    LaunchedEffect(vm.index) {
                        Practice.spokenAnswer(current).takeIf { it.isNotBlank() }?.let { speak(it, settings.speechRate) }
                    }
                    FeedbackBar(current, r, last = vm.index + 1 >= vm.total, onContinue = { vm.next() })
                }
            }
        }
    }

    if (confirmQuit) {
        AlertDialog(
            onDismissRequest = { confirmQuit = false },
            title = { Text("Quit this practice?") },
            text = { Text("Your answers in this set won't be saved.") },
            confirmButton = { TextButton(onClick = { confirmQuit = false; vm.quit(); onClose() }) { Text("Quit") } },
            dismissButton = { TextButton(onClick = { confirmQuit = false }) { Text("Keep going") } },
        )
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

@Composable
private fun ExerciseView(e: Exercise, checked: ExerciseResult?, onSubmit: (ExerciseResult) -> Unit, speak: (String, Float) -> Unit, rate: Float) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text(
            e.instruction.ifBlank { defaultInstruction(e.type) },
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(16.dp))
        when (e.type) {
            ExerciseType.WORD_TILES -> TilesExercise(e, checked, onSubmit)
            ExerciseType.MATCH_PAIRS -> MatchExercise(e, checked, onSubmit, speak, rate)
            else -> ChoiceExercise(e, checked, onSubmit, speak, rate)
        }
    }
}

private fun defaultInstruction(type: String) = when (type) {
    ExerciseType.FILL_BLANK -> "Choose the missing word"
    ExerciseType.WORD_TILES -> "Translate this sentence"
    ExerciseType.MATCH_PAIRS -> "Match the pairs"
    ExerciseType.LISTEN_CHOOSE -> "What do you hear?"
    else -> "Choose the correct answer"
}

/** Multiple choice, fill-in-the-blank and listening: pick one option, then Check. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.ChoiceExercise(
    e: Exercise, checked: ExerciseResult?, onSubmit: (ExerciseResult) -> Unit, speak: (String, Float) -> Unit, rate: Float,
) {
    var selected by remember { mutableStateOf<String?>(null) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (e.type) {
            ExerciseType.LISTEN_CHOOSE -> {
                LaunchedEffect(Unit) { delay(300); speak(e.audio, rate) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    FilledTonalButton(onClick = { speak(e.audio, rate) }, modifier = Modifier.size(width = 120.dp, height = 72.dp)) { Text("🔊", fontSize = 30.sp) }
                    OutlinedButton(onClick = { speak(e.audio, (rate * 0.65f).coerceAtLeast(0.4f)) }, modifier = Modifier.height(72.dp)) { Text("🐢", fontSize = 26.sp) }
                }
                if (e.prompt.isNotBlank()) Text(e.prompt, style = MaterialTheme.typography.bodyMedium)
            }
            ExerciseType.FILL_BLANK -> {
                val parts = e.prompt.split(Practice.BLANK, limit = 2)
                Text(
                    buildAnnotatedString {
                        append(parts.getOrElse(0) { "" })
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)) {
                            append(selected ?: "      ")
                        }
                        append(parts.getOrElse(1) { "" })
                    },
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
            else -> Text(e.prompt, style = MaterialTheme.typography.headlineSmall)
        }
        Spacer(Modifier.height(8.dp))
        e.options.forEach { o ->
            val isAnswer = Practice.same(o, e.answer)
            val color = when {
                checked != null && isAnswer -> MaterialTheme.colorScheme.tertiaryContainer
                checked != null && o == selected -> MaterialTheme.colorScheme.errorContainer
                o == selected -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surface
            }
            OptionCard(o, color, selected = o == selected, enabled = checked == null) { selected = o }
        }
    }
    if (checked == null) {
        Button(
            onClick = { selected?.let { onSubmit(ExerciseResult(Practice.check(e, it), it)) } },
            enabled = selected != null,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Check", style = MaterialTheme.typography.titleMedium) }
    }
}

@Composable
private fun OptionCard(text: String, color: Color, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        color = color,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick),
    ) {
        Text(text, Modifier.padding(horizontal = 16.dp, vertical = 14.dp), style = MaterialTheme.typography.titleMedium)
    }
}

/** Build the translation by tapping word tiles; tap a placed tile to put it back. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.TilesExercise(e: Exercise, checked: ExerciseResult?, onSubmit: (ExerciseResult) -> Unit) {
    val chosen = remember { mutableStateListOf<Int>() } // indices into e.tiles
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(e.prompt, style = MaterialTheme.typography.headlineSmall)
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
        ) {
            FlowRow(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                chosen.forEach { i ->
                    Tile(e.tiles[i], enabled = checked == null) { chosen.remove(i) }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            e.tiles.forEachIndexed { i, t ->
                val used = i in chosen
                Tile(if (used) " ".repeat(t.length.coerceAtMost(8)) else t, enabled = checked == null && !used, faded = used) { chosen.add(i) }
            }
        }
    }
    if (checked == null) {
        Button(
            onClick = {
                val sentence = chosen.joinToString(" ") { e.tiles[it] }
                onSubmit(ExerciseResult(Practice.check(e, sentence), sentence))
            },
            enabled = chosen.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Check", style = MaterialTheme.typography.titleMedium) }
    }
}

@Composable
private fun Tile(text: String, enabled: Boolean, faded: Boolean = false, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (faded) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = if (faded) 0.dp else 1.dp,
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
    ) {
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
    }
}

/** Tap a term, then its meaning. Matches lock in green; a wrong pair flashes red. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.MatchExercise(
    e: Exercise, checked: ExerciseResult?, onSubmit: (ExerciseResult) -> Unit, speak: (String, Float) -> Unit, rate: Float,
) {
    val meanings = remember(e) { e.pairs.indices.shuffled() } // display order of the right column (pair indices)
    var left by remember { mutableStateOf<Int?>(null) }
    var right by remember { mutableStateOf<Int?>(null) }
    val matched = remember { mutableStateListOf<Int>() }
    var wrong by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var mistakes by remember { mutableIntStateOf(0) }

    fun tryMatch() {
        val l = left ?: return
        val r = right ?: return
        if (l == r) matched.add(l) else { mistakes++; wrong = l to r }
        left = null
        right = null
        if (matched.size == e.pairs.size && checked == null) {
            onSubmit(ExerciseResult(correct = mistakes <= 1, response = "", mistakes = mistakes))
        }
    }
    LaunchedEffect(wrong) { if (wrong != null) { delay(600); wrong = null } }

    Row(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            e.pairs.forEachIndexed { i, p ->
                MatchCell(p.term, i in matched, left == i, wrong?.first == i) {
                    speak(p.term, rate)
                    left = i
                    tryMatch()
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            meanings.forEach { i ->
                MatchCell(e.pairs[i].meaning, i in matched, right == i, wrong?.second == i) {
                    right = i
                    tryMatch()
                }
            }
        }
    }
}

@Composable
private fun MatchCell(text: String, done: Boolean, selected: Boolean, wrong: Boolean, onClick: () -> Unit) {
    val color = when {
        done -> MaterialTheme.colorScheme.tertiaryContainer
        wrong -> MaterialTheme.colorScheme.errorContainer
        selected -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surface
    }
    Surface(
        color = color,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = !done, onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(10.dp)) {
            Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall,
                color = if (done) MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.6f) else Color.Unspecified)
        }
    }
}

@Composable
private fun FeedbackBar(e: Exercise, r: ExerciseResult, last: Boolean, onContinue: () -> Unit) {
    Surface(
        color = if (r.correct) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                when {
                    r.correct && e.type == ExerciseType.MATCH_PAIRS && r.mistakes > 0 -> "✓ Nice! (${r.mistakes} wrong try)"
                    r.correct -> listOf("✓ Correct!", "✓ Great!", "✓ Nice one!", "✓ ¡Perfecto!").random()
                    e.type == ExerciseType.MATCH_PAIRS -> "Done, with ${r.mistakes} wrong tries"
                    else -> "✗ Not quite"
                },
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            )
            if (!r.correct && e.type != ExerciseType.MATCH_PAIRS) {
                Text("Correct answer: ${Practice.spokenAnswer(e).ifBlank { e.answer }}", style = MaterialTheme.typography.titleMedium)
            }
            if (e.explanation.isNotBlank()) Text(e.explanation, style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onContinue, modifier = Modifier.fillMaxWidth().height(52.dp).padding(top = 4.dp)) {
                Text(if (last) "Finish" else "Continue", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
