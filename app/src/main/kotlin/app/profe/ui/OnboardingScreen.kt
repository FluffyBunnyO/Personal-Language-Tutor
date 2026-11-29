package app.profe.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.profe.core.Course
import app.profe.core.Languages
import app.profe.profe
import kotlinx.coroutines.launch

/** First launch: name, languages to learn (variety + level for each), explanation language, API key. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen() {
    val app = LocalContext.current.profe
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var name by remember { mutableStateOf("") }
    var explain by remember { mutableStateOf("English") }
    var key by remember { mutableStateOf("") }
    var other by remember { mutableStateOf("") }
    val courses = remember { mutableStateListOf<Course>() }
    var saving by remember { mutableStateOf(false) }

    fun toggle(language: String) {
        val i = courses.indexOfFirst { it.language == language }
        if (i >= 0) courses.removeAt(i)
        else courses.add(Course(language, Languages.info(language)?.defaultVariety?.label.orEmpty(), "Basic"))
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("👋 Welcome to Profe", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Your personal AI language tutor. A few quick questions to set things up.")

        OutlinedTextField(name, { name = it }, label = { Text("Your name") }, singleLine = true, modifier = Modifier.fillMaxWidth())

        Text("What do you want to learn?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text("Pick one or more. Each language gets its own tutor memory, words and history.", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Languages.all.forEach { l ->
                FilterChip(selected = courses.any { it.language == l.name }, onClick = { toggle(l.name) }, label = { Text("${l.flag} ${l.name}") })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(other, { other = it }, label = { Text("Another language") }, singleLine = true, modifier = Modifier.weight(1f))
            TextButton(enabled = other.isNotBlank(), onClick = {
                val n = other.trim().replaceFirstChar { it.uppercase() }
                if (courses.none { it.language.equals(n, true) }) courses.add(Course(n, "", "Basic"))
                other = ""
            }) { Text("Add") }
        }

        courses.forEachIndexed { index, c ->
            val info = Languages.info(c.language)
            SectionCard("${Languages.flag(c.language)} ${c.language}") {
                if (info != null && info.varieties.size > 1) {
                    Text("Variety", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        info.varieties.forEach { v ->
                            FilterChip(selected = c.variety == v.label, onClick = { courses[index] = c.copy(variety = v.label) }, label = { Text(v.label) })
                        }
                    }
                }
                Text("Your level now", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Languages.levels.forEach { lv ->
                        FilterChip(selected = c.startingLevel == lv, onClick = { courses[index] = c.copy(startingLevel = lv, guided = lv == "Beginner") }, label = { Text(lv) })
                    }
                }
            }
        }

        OutlinedTextField(
            explain, { explain = it }, label = { Text("Explain things to me in…") }, singleLine = true,
            supportingText = { Text("The language for corrections and grammar notes, e.g. English") },
            modifier = Modifier.fillMaxWidth(),
        )

        SectionCard("Claude API key (you can add it later)") {
            Text("Profe runs on your own Anthropic API key, pay as you go (often under $1–10 a month). It's stored encrypted on this phone.",
                style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(key, { key = it }, label = { Text("sk-ant-…") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            TextButton(onClick = { uri.openUri("https://console.anthropic.com/settings/keys") }) { Text("Get a key →") }
        }

        Button(
            enabled = courses.isNotEmpty() && !saving,
            onClick = {
                saving = true
                if (key.isNotBlank()) app.keys.set(key)
                scope.launch {
                    app.repo.completeOnboarding(name, explain, courses.toList())
                    app.onProgressChanged()
                }
            },
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text(if (courses.isEmpty()) "Pick a language to start" else "Start learning", style = MaterialTheme.typography.titleMedium) }
    }
}
