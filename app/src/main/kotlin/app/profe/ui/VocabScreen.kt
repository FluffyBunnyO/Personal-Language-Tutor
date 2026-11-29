package app.profe.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.profe.core.Grade
import app.profe.core.Srs
import app.profe.profe
import app.profe.speech.Tts
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun VocabScreen() {
    var tab by remember { mutableIntStateOf(0) }
    val app = LocalContext.current.profe
    val scope = rememberCoroutineScope()
    val state by app.repo.state.collectAsStateWithLifecycle()
    val lang = state.activeCourse?.language ?: return
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Words", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        CourseChips(state) { l -> scope.launch { app.repo.setActiveLanguage(l); app.onProgressChanged() } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Review") })
            FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("All words") })
        }
        // key: restart the review session when switching language
        androidx.compose.runtime.key(lang) { if (tab == 0) Review(lang) else AllWords(lang) }
    }
}

@Composable
private fun Review(lang: String) {
    val context = LocalContext.current
    val app = context.profe
    val scope = rememberCoroutineScope()
    val state by app.repo.state.collectAsStateWithLifecycle()
    // Snapshot the queue when the session starts so cards don't reshuffle while reviewing.
    var queue by remember { mutableStateOf(app.repo.dueWords(lang, 50).map { it.id }) }
    var revealed by remember { mutableStateOf(false) }
    var done by remember { mutableIntStateOf(0) }
    val tts = remember { Tts(context) }
    DisposableEffect(Unit) { onDispose { tts.shutdown() } }
    tts.locale = Tts.localeFor(lang, state.course(lang).variety)

    val current = queue.firstOrNull()?.let { id -> state.vocab.firstOrNull { it.id == id } }
    if (current == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (done > 0) "🎉" else "✨", style = MaterialTheme.typography.displaySmall)
                Text(
                    if (done > 0) "Done! $done reviewed." else if (state.vocabFor(lang).isEmpty()) "Your deck fills up automatically with new words from your lessons." else "Nothing due right now. Nice work!",
                    textAlign = TextAlign.Center,
                )
                if (state.vocabFor(lang).isNotEmpty()) {
                    TextButton(onClick = { queue = app.repo.dueWords(lang, 50).map { it.id }; done = 0 }) { Text("Check again") }
                }
            }
        }
        return
    }

    fun grade(g: Grade) {
        scope.launch { app.repo.reviewWord(current.id, g) }
        // "Again" puts the card back at the end of this session.
        queue = queue.drop(1) + if (g == Grade.AGAIN) listOf(current.id) else emptyList()
        revealed = false
        done++
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("${queue.size} to go", style = MaterialTheme.typography.labelMedium)
        SectionCard(modifier = Modifier.heightIn(min = 220.dp)) {
            Text(current.spanish, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            TextButton(onClick = { tts.speak(current.spanish, state.settings.speechRate) }) { Text("🔊 Listen") }
            if (revealed) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(current.english, style = MaterialTheme.typography.titleMedium)
                if (current.example.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text("“${current.example}”", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (!revealed) {
            Button(onClick = { revealed = true }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Show") }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { grade(Grade.AGAIN) }, Modifier.weight(1f)) { Text("Again") }
                OutlinedButton(onClick = { grade(Grade.HARD) }, Modifier.weight(1f)) { Text("Hard") }
                Button(onClick = { grade(Grade.GOOD) }, Modifier.weight(1f)) { Text("Good") }
                Button(
                    onClick = { grade(Grade.EASY) }, Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                ) { Text("Easy") }
            }
        }
    }
}

@Composable
private fun AllWords(lang: String) {
    val app = LocalContext.current.profe
    val scope = rememberCoroutineScope()
    val state by app.repo.state.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    val words = state.vocabFor(lang).asReversed().filter {
        query.isBlank() || it.spanish.contains(query, true) || it.english.contains(query, true)
    }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Search") },
                modifier = Modifier.weight(1f), singleLine = true)
            TextButton(onClick = { adding = true }) { Text("+ Add") }
        }
        Text("${state.vocabFor(lang).size} words · ${state.vocabFor(lang).count { Srs.isLearned(it.srs) }} learned",
            style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(vertical = 6.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(words, key = { it.id }) { w ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(w.spanish + if (Srs.isLearned(w.srs)) "  ✓" else "", fontWeight = FontWeight.SemiBold)
                        Text(w.english, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { scope.launch { app.repo.deleteWord(w.id) } }) { Text("✕") }
                }
                HorizontalDivider()
            }
        }
    }
    if (adding) {
        var es by remember { mutableStateOf("") }
        var en by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Add a word") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(es, { es = it }, label = { Text(lang) }, singleLine = true)
                    OutlinedTextField(en, { en = it }, label = { Text("Meaning") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = es.isNotBlank() && en.isNotBlank(), onClick = {
                    scope.launch { app.repo.addWord(lang, es, en) }
                    adding = false
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } },
        )
    }
}
