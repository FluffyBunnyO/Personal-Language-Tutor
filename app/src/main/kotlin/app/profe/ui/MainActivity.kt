package app.profe.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import app.profe.core.SignalType
import app.profe.profe
import app.profe.reminders.Reminders
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /** Set when opened from the widget or a reminder; the nav host consumes it and jumps to the lesson survey. */
    val startLessonRequest = mutableStateOf(false)

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { ProfeTheme { ProfeNavHost(this) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        if (intent?.action == ACTION_START_LESSON) startLessonRequest.value = true
        if (intent?.getBooleanExtra(EXTRA_FROM_REMINDER, false) == true) {
            intent.removeExtra(EXTRA_FROM_REMINDER)
            Reminders.cancelShown(this)
            lifecycleScope.launch { profe.repo.recordSignal(SignalType.NOTIFICATION_TAPPED) }
        }
    }

    companion object {
        const val ACTION_START_LESSON = "app.profe.action.START_LESSON"
        const val EXTRA_FROM_REMINDER = "from_reminder"
    }
}
