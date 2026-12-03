package app.profe.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.core.content.ContextCompat
import app.profe.core.Languages
import app.profe.speech.PushToTalk
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import kotlinx.coroutines.launch
import app.profe.core.Practice
import app.profe.core.Prompts
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.profe.core.ChatMessage
import app.profe.core.Speaker
import app.profe.core.TutorText
import app.profe.profe
import app.profe.speech.Tts
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LessonScreen(lessonId: String, onBack: () -> Unit, onFinished: (completed: Boolean) -> Unit) {
    val context = LocalContext.current
    val app = context.profe
    val vm: LessonViewModel = viewModel(key = "lesson-$lessonId") { LessonViewModel(app, lessonId) }
    val state by app.repo.state.collectAsStateWithLifecycle()
    val lesson = state.lessons.firstOrNull { it.id == lessonId }
    if (lesson == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Lesson not found") }
        return
    }
    val settings = state.settings

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val remaining = lesson.plannedMinutes * 60 - (now - lesson.startedAt) / 1000
    val timeUp = remaining <= 0

    val course = state.course(lesson.language)
    val localeTag = Languages.localeTag(lesson.language, course.variety)

    // Read-aloud
    val tts = remember { Tts(context) }
    DisposableEffect(Unit) { onDispose { tts.shutdown() } }
    tts.locale = Locale.forLanguageTag(localeTag)
    tts.explanationLocale = Tts.explanationLocale(settings.explanationLanguage)
    val autoSpeak = lesson.voiceMode || settings.autoSpeak
    LaunchedEffect(vm.tutorReplies) {
        if (vm.tutorReplies > 0 && autoSpeak) {
            vm.messages.lastOrNull { it.speaker == Speaker.TUTOR }?.let { tts.speak(it.text, settings.speechRate) }
        }
    }

    // Push-to-talk: hold the mic, release to stop.
    var input by rememberSaveable { mutableStateOf("") }
    var recording by remember { mutableStateOf(false) }
    var heard by remember { mutableStateOf("") }
    val onHeard by rememberUpdatedState<(String) -> Unit> { text ->
        recording = false
        heard = ""
        if (text.isNotBlank()) {
            if (lesson.voiceMode) vm.send(text) else input = (input + " " + text).trim()
        }
    }
    val ptt = remember {
        PushToTalk(
            context,
            onUpdate = { heard = it },
            onDone = { onHeard(it) },
            onError = { msg -> Toast.makeText(context, msg, Toast.LENGTH_LONG).show() },
        )
    }
    DisposableEffect(Unit) { onDispose { ptt.destroy() } }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        Toast.makeText(context, if (granted) "Now hold the mic while you speak" else "Microphone permission is needed for voice input", Toast.LENGTH_LONG).show()
    }
    val micEnabled = !vm.busy && !vm.finishing

    LaunchedEffect(vm.outcome) { vm.outcome?.let { onFinished(it == LessonOutcome.COMPLETED) } }

    val visible = vm.messages.filter { !it.hidden }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val lastTutor = visible.lastOrNull()?.takeIf { it.speaker == Speaker.TUTOR }
    val choices = if (lesson.guided && lastTutor != null && !vm.busy && vm.streaming == null) TutorText.choices(lastTutor.text) else emptyList()
    var picked by remember(lastTutor?.at) { mutableStateOf<TutorText.Choice?>(null) }
    // ✓ / ✗ on answers that were tapped options of a question with a right answer.
    val verdicts: Map<Long, Boolean> = remember(visible.size) {
        buildMap {
            var prevTutor: ChatMessage? = null
            for (m in visible) {
                if (m.speaker == Speaker.TUTOR) prevTutor = m
                else if (m.speaker == Speaker.STUDENT && prevTutor != null) {
                    val opts = TutorText.choices(prevTutor.text)
                    val hits = opts.filter { Practice.same(it.text, m.text) }
                    if (hits.isNotEmpty() && opts.any { it.correct }) put(m.at, hits.any { it.correct })
                }
            }
        }
    }
    var showInput by rememberSaveable { mutableStateOf(!lesson.guided) }
    LaunchedEffect(visible.size, vm.streaming?.length, vm.error) {
        val count = listState.layoutInfo.totalItemsCount
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        TopAppBar(
            title = {
                Column {
                    Text(lesson.topic, maxLines = 1, style = MaterialTheme.typography.titleMedium)
                    val mm = abs(remaining) / 60
                    val ss = abs(remaining) % 60
                    Text(
                        if (timeUp) "⏰ +%d:%02d".format(mm, ss) else "⏱ %d:%02d left".format(mm, ss),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (timeUp) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = {
                TextButton(onClick = { tts.stop(); vm.finish() }, enabled = !vm.finishing) {
                    Text("Finish", fontWeight = if (timeUp) FontWeight.Bold else FontWeight.Normal)
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        if (vm.finishing) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Writing your lesson notes…", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(
                    if (lesson.guided) "Tap an answer · tap any word for its meaning" else "Tap any word for its meaning · hold 🎤 to talk",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            }
            items(visible) { m ->
                Bubble(m, onSpeak = { tts.speak(m.text, settings.speechRate) }, lookup = vm.lookup, verdict = verdicts[m.at])
            }
            vm.streaming?.let { s ->
                item { Bubble(ChatMessage(Speaker.TUTOR, s.ifEmpty { "…" }, 0), onSpeak = null, lookup = null) }
            }
            if (choices.isNotEmpty()) {
                item(key = "choices-${lastTutor?.at}") {
                    ChoiceButtons(choices, picked) { c ->
                        if (picked == null) {
                            picked = c
                            scope.launch {
                                delay(700) // a moment to see ✓ / ✗ before the tutor answers
                                vm.send(c.text)
                            }
                        }
                    }
                }
            }
            vm.error?.let { e ->
                item {
                    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(e)
                            if (!vm.finishing) {
                                Row {
                                    TextButton(onClick = { vm.retry() }) { Text("Retry reply") }
                                    TextButton(onClick = { vm.finish() }) { Text("Retry finishing") }
                                }
                            }
                        }
                    }
                }
            }
            if (timeUp && !vm.finishing) {
                item {
                    OutlinedButton(onClick = { tts.stop(); vm.finish() }, modifier = Modifier.fillMaxWidth()) {
                        Text("⏰ Time's up! Finish and save progress")
                    }
                }
            }
        }

        WordLookupDialog(vm.lookup, onSpeak = { tts.speak(it, settings.speechRate) })

        if (recording) {
            Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("🎙️ Listening… release to stop", style = MaterialTheme.typography.labelLarge)
                    if (heard.isNotBlank()) Text(heard, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        if (!showInput) {
            TextButton(onClick = { showInput = true }, modifier = Modifier.fillMaxWidth().padding(4.dp)) {
                Text("✍️ Type or 🎤 speak instead")
            }
        } else Row(
            Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            recording -> MaterialTheme.colorScheme.error
                            micEnabled -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                    )
                    .pointerInput(micEnabled, localeTag) {
                        detectTapGestures(onPress = press@{
                            if (!micEnabled) return@press
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                micPermission.launch(Manifest.permission.RECORD_AUDIO)
                                return@press
                            }
                            tts.stop()
                            heard = ""
                            val pressedAt = System.currentTimeMillis()
                            if (!ptt.start(localeTag)) return@press
                            recording = true
                            tryAwaitRelease()
                            ptt.release()
                            if (System.currentTimeMillis() - pressedAt < 400) {
                                Toast.makeText(context, "Hold the mic while you speak, release when done", Toast.LENGTH_SHORT).show()
                            }
                        })
                    },
                contentAlignment = Alignment.Center,
            ) { Text(if (recording) "⏺" else "🎤", fontSize = 22.sp) }
            Spacer(Modifier.size(6.dp))
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(if (lesson.voiceMode) "Hold 🎤 to speak, or type" else "Write in ${lesson.language}…") },
                maxLines = 5,
            )
            Spacer(Modifier.size(6.dp))
            FilledIconButton(
                onClick = { vm.send(input); input = "" },
                enabled = input.isNotBlank() && !vm.busy && !vm.finishing,
            ) { Icon(Icons.AutoMirrored.Filled.Send, "Send") }
        }
    }
}

@Composable
private fun Bubble(m: ChatMessage, onSpeak: (() -> Unit)?, lookup: WordLookup?, verdict: Boolean? = null) {
    val mine = m.speaker == Speaker.STUDENT
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Surface(
            color = when {
                !mine -> MaterialTheme.colorScheme.surfaceVariant
                verdict == true -> MaterialTheme.colorScheme.tertiaryContainer
                verdict == false -> MaterialTheme.colorScheme.errorContainer
                else -> MaterialTheme.colorScheme.primaryContainer
            },
            shape = RoundedCornerShape(
                topStart = 16.dp, topEnd = 16.dp,
                bottomStart = if (mine) 16.dp else 4.dp, bottomEnd = if (mine) 4.dp else 16.dp,
            ),
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (mine) {
                    Text(when (verdict) { true -> "✓ "; false -> "✗ "; null -> "" } + m.text)
                } else {
                    TutorMessageText(m, lookup)
                    if (onSpeak != null) {
                        Text(
                            "🔊",
                            modifier = Modifier.align(Alignment.End).padding(top = 2.dp)
                                .clickable(onClick = onSpeak),
                            fontSize = 16.sp,
                        )
                    }
                }
            }
        }
    }
}

/** Tutor message lines: corrections highlighted, explanation parts in italics, words tappable when [lookup] is set. */
@Composable
fun TutorMessageText(m: ChatMessage, lookup: WordLookup?) {
    val expColor = MaterialTheme.colorScheme.tertiary
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TutorText.body(m.text).split("\n").filter { it.isNotBlank() }.forEachIndexed { idx, line ->
            val t = line.trim()
            val annotated = tutorLine(t, expColor)
            val highlight = lookup?.target?.takeIf { it.messageAt == m.at && it.line == idx }?.range
            val onWord: ((String, IntRange) -> Unit)? = lookup?.let { lk ->
                { word, range -> lk.open(WordLookup.Target(word, TutorText.plain(t), m.at, idx, range)) }
            }
            if (t.startsWith("✏️") || t.startsWith("💡")) {
                TappableText(
                    annotated,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    highlight = highlight,
                    onWord = onWord,
                )
            } else {
                TappableText(annotated, highlight = highlight, onWord = onWord)
            }
        }
    }
}

/** Guided-mode answers. After a tap: the right answer turns green, a wrong pick red. */
@Composable
private fun ChoiceButtons(choices: List<TutorText.Choice>, picked: TutorText.Choice?, onPick: (TutorText.Choice) -> Unit) {
    val hasAnswer = choices.any { it.correct }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { c ->
            val container = when {
                picked == null -> Color.Transparent
                hasAnswer && c.correct -> MaterialTheme.colorScheme.tertiaryContainer
                c == picked && hasAnswer -> MaterialTheme.colorScheme.errorContainer
                c == picked -> MaterialTheme.colorScheme.primaryContainer
                else -> Color.Transparent
            }
            OutlinedButton(
                onClick = { onPick(c) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = container),
            ) {
                val mark = if (picked != null && hasAnswer && c.correct) "✓ " else if (picked == c && hasAnswer) "✗ " else ""
                Text(mark + c.text, color = MaterialTheme.colorScheme.onSurface)
            }
        }
        if (picked == null) {
            TextButton(onClick = { onPick(TutorText.Choice(Prompts.NOT_SURE, false)) }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("🤔 I'm not sure")
            }
        }
    }
}
