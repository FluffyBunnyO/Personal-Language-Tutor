package app.profe.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.profe.BuildConfig
import app.profe.core.Models
import app.profe.core.ReminderPlanner
import app.profe.core.Settings
import app.profe.profe
import app.profe.reminders.Reminders
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val dialects = listOf(
    "Latin American (neutral)", "Mexican", "Spain (Castilian)", "Argentine (Rioplatense)", "Colombian", "Caribbean",
)

/** Rough monthly cost for a 15-minute lesson every day, from typical token usage with prompt caching. */
private val monthlyEstimate = mapOf(Models.OPUS to "≈ $10/month", Models.SONNET to "≈ $5/month", Models.HAIKU to "≈ $0.30/month")

private fun hhmm(min: Int) = "%02d:%02d".format(min / 60, min % 60)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val app = context.profe
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    val state by app.repo.state.collectAsStateWithLifecycle()
    val s = state.settings
    fun update(block: (Settings) -> Settings) = scope.launch {
        app.repo.updateSettings(block)
        Reminders.reschedule(context)
    }

    var keyInput by remember { mutableStateOf("") }
    var keyStatus by remember { mutableStateOf(if (app.keys.hasKey()) "✓ Key saved" else "No key yet") }
    var checking by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<String?>(null) } // "default", "quietStart", "quietEnd"

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(u)!!.use { it.write(app.repo.store.exportBundle().toByteArray()) }
                }.isSuccess
            }
            Toast.makeText(context, if (ok) "Backup saved" else "Backup failed", Toast.LENGTH_SHORT).show()
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(u)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                    app.repo.store.importBundle(text)
                }
            }
            if (result.isSuccess) app.onProgressChanged()
            Toast.makeText(context, if (result.isSuccess) "Backup restored" else "Not a valid Profe backup", Toast.LENGTH_LONG).show()
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Ajustes", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

        SectionCard("Claude API key") {
            Text("Profe uses your own Anthropic API key (pay-as-you-go). It's stored encrypted on this phone only.",
                style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                value = keyInput, onValueChange = { keyInput = it },
                label = { Text("sk-ant-…") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !checking && (keyInput.isNotBlank() || app.keys.hasKey()), onClick = {
                    if (keyInput.isNotBlank()) app.keys.set(keyInput)
                    keyInput = ""
                    checking = true
                    keyStatus = "Checking…"
                    scope.launch {
                        val err = withContext(Dispatchers.IO) { app.tutor.checkKey() }
                        keyStatus = err ?: "✓ Key works"
                        checking = false
                    }
                }) { Text(if (keyInput.isNotBlank()) "Save & test" else "Test") }
                Text(keyStatus, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            }
            TextButton(onClick = { uri.openUri("https://console.anthropic.com/settings/keys") }) { Text("Get a key / add credits →") }
        }

        SectionCard("Tutor") {
            Models.all.forEach { m ->
                Row(Modifier.fillMaxWidth().clickable { update { it.copy(model = m.id) } }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = s.model == m.id, onClick = { update { it.copy(model = m.id) } })
                    Column {
                        Text(m.label, fontWeight = FontWeight.Medium)
                        Text("${m.blurb} · ${monthlyEstimate[m.id]} at 15 min/day", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            var name by remember { mutableStateOf(s.learnerName) }
            OutlinedTextField(
                value = name, onValueChange = { v -> name = v; update { it.copy(learnerName = v) } },
                label = { Text("Your name") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Text("Spanish variety", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                dialects.forEach { d -> FilterChip(selected = s.dialect == d, onClick = { update { it.copy(dialect = d) } }, label = { Text(d) }) }
            }
            var explain by remember { mutableStateOf(s.explanationLanguage) }
            OutlinedTextField(
                value = explain, onValueChange = { v -> explain = v; update { it.copy(explanationLanguage = v) } },
                label = { Text("Explain corrections in…") }, singleLine = true,
                supportingText = { Text("e.g. English, or \"Spanish only\" for full immersion") },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Text("Daily goal", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(5, 10, 15, 20, 30).forEach { g ->
                    FilterChip(selected = s.dailyGoalMinutes == g, onClick = { update { it.copy(dailyGoalMinutes = g) } }, label = { Text("$g min") })
                }
            }
        }

        SectionCard("Voz") {
            ToggleRow("Read every reply aloud", "Voice mode lessons always do", s.autoSpeak) { v -> update { it.copy(autoSpeak = v) } }
            var rate by remember { mutableStateOf(s.speechRate) }
            Text("Speech speed: ${"%.2f".format(rate)}×", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = rate, onValueChange = { rate = it }, valueRange = 0.6f..1.3f,
                onValueChangeFinished = { update { it.copy(speechRate = rate) } },
            )
        }

        SectionCard("Recordatorios") {
            ToggleRow("Daily reminder", null, s.remindersEnabled) { v -> update { it.copy(remindersEnabled = v) } }
            ToggleRow("Learn my best time", "Adapts to when you actually practise", s.adaptiveReminders) { v -> update { it.copy(adaptiveReminders = v) } }
            Text(ReminderPlanner.describe(LocalDate.now(), state, ZoneId.systemDefault()),
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picking = "default" }) { Text("Default ${hhmm(s.defaultReminderMinute)}") }
                OutlinedButton(onClick = { Reminders.show(context, followUp = false, force = true) }) { Text("Test") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                OutlinedButton(onClick = { picking = "quietStart" }) { Text("Quiet from ${hhmm(s.quietStartMinute)}") }
                OutlinedButton(onClick = { picking = "quietEnd" }) { Text("until ${hhmm(s.quietEndMinute)}") }
            }
        }

        SectionCard("Presupuesto") {
            var budgetText by remember(s.monthlyBudgetUsd) { mutableStateOf("%.0f".format(s.monthlyBudgetUsd)) }
            OutlinedTextField(
                value = budgetText,
                onValueChange = { v -> budgetText = v; v.toDoubleOrNull()?.let { d -> update { it.copy(monthlyBudgetUsd = d) } } },
                label = { Text("Monthly API budget (USD)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                supportingText = { Text("You'll see a warning on the home screen if you go over it. For a hard cap, set a spend limit in the Anthropic Console.") },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        SectionCard("Copia de seguridad") {
            Text("Your progress is also included in Android's automatic Google backup.", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                OutlinedButton(onClick = { exporter.launch("profe-backup-${LocalDate.now()}.json") }) { Text("Export") }
                OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("Import") }
            }
        }

        Text("Profe ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    picking?.let { which ->
        val initial = when (which) { "quietStart" -> s.quietStartMinute; "quietEnd" -> s.quietEndMinute; else -> s.defaultReminderMinute }
        TimeDialog(initial, onDismiss = { picking = null }) { minute ->
            update {
                when (which) {
                    "quietStart" -> it.copy(quietStartMinute = minute)
                    "quietEnd" -> it.copy(quietEndMinute = minute)
                    else -> it.copy(defaultReminderMinute = minute)
                }
            }
            picking = null
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(initialMinute: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val st = rememberTimePickerState(initialHour = initialMinute / 60, initialMinute = initialMinute % 60, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { TimePicker(state = st) },
        confirmButton = { TextButton(onClick = { onPick(st.hour * 60 + st.minute) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
