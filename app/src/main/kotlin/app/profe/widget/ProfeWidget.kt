package app.profe.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.profe.core.Languages
import app.profe.core.Stats
import app.profe.profe
import app.profe.ui.MainActivity
import java.time.LocalDate
import java.time.ZoneId

private data class WidgetData(
    val streak: Int,
    val doneToday: Boolean,
    val wordEs: String,
    val wordEn: String,
    val minutesThisWeek: Int,
)

private val starterWords = listOf(
    "la sobremesa" to "lingering at the table after a meal",
    "madrugar" to "to get up early",
    "el antojo" to "a craving",
    "aprovechar" to "to make the most of",
    "la vergüenza ajena" to "second-hand embarrassment",
    "estrenar" to "to use/wear for the first time",
    "el puente" to "long weekend",
    "desvelarse" to "to stay up late",
    "la chispa" to "spark",
    "echar de menos" to "to miss (someone)",
    "a la larga" to "in the long run",
    "el apapacho" to "a warm hug (MX)",
)

class ProfeWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = load(context)
        val open = Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_START_LESSON)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        provideContent { Content(data, open) }
    }

    private fun load(context: Context): WidgetData {
        val state = context.profe.repo.state.value
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val streak = Stats.streak(state.lessons, today, zone)
        val lang = state.activeCourse?.language ?: ""
        val deck = state.vocabFor(lang)
        val (es, en) = when {
            deck.isNotEmpty() -> deck[(today.toEpochDay() % deck.size).toInt()].let { it.spanish to it.english }
            lang == "Spanish" -> starterWords[(today.toEpochDay() % starterWords.size).toInt()]
            lang.isNotEmpty() -> "${Languages.flag(lang)} $lang" to "Words from your lessons will show up here"
            else -> "Profe" to "Open the app to set up"
        }
        val week = Stats.weeklyMinutes(state.lessons, today, zone, 1).single().second
        return WidgetData(streak.current, streak.doneToday, es, en, week)
    }

    @Composable
    private fun Content(d: WidgetData, open: Intent) {
        val bg = if (d.doneToday) Color(0xFF2E7D32) else Color(0xFFE4572E)
        val white = ColorProvider(Color.White)
        val soft = ColorProvider(Color(0xDDFFFFFF))
        Column(
            modifier = GlanceModifier.fillMaxSize().background(bg).cornerRadius(22.dp).padding(14.dp)
                .clickable(actionStartActivity(open)),
            verticalAlignment = Alignment.Vertical.CenterVertically,
            horizontalAlignment = Alignment.Horizontal.Start,
        ) {
            Text("🔥 ${d.streak}", style = TextStyle(color = white, fontSize = 30.sp, fontWeight = FontWeight.Bold))
            Text(
                "day streak",
                style = TextStyle(color = soft, fontSize = 12.sp),
            )
            Spacer(GlanceModifier.height(6.dp))
            Text(
                if (d.doneToday) "✅ Done today!" else "📚 Tap to practise",
                style = TextStyle(color = white, fontSize = 14.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
            Spacer(GlanceModifier.height(6.dp))
            Text(d.wordEs, style = TextStyle(color = white, fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1)
            Text(d.wordEn, style = TextStyle(color = soft, fontSize = 11.sp), maxLines = 2)
            if (d.minutesThisWeek > 0) {
                Text("${d.minutesThisWeek} min this week", style = TextStyle(color = soft, fontSize = 11.sp), maxLines = 1)
            }
        }
    }

    companion object {
        suspend fun refresh(context: Context) = ProfeWidget().updateAll(context)
    }
}

class ProfeWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ProfeWidget()
}
