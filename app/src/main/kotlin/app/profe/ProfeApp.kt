package app.profe

import android.app.Application
import android.content.Context
import app.profe.core.ProfeRepository
import app.profe.core.ProfeStore
import app.profe.core.TutorClient
import app.profe.reminders.Reminders
import app.profe.widget.ProfeWidget
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ProfeApp : Application() {
    lateinit var repo: ProfeRepository
        private set
    lateinit var keys: ApiKeyStore
        private set
    lateinit var tutor: TutorClient
        private set

    /** App-wide scope for work that must outlive a screen (saving, widget refresh). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        keys = ApiKeyStore(this)
        repo = ProfeRepository(ProfeStore(File(filesDir, "profe")))
        tutor = TutorClient { keys.get() }
        Reminders.createChannel(this)
        Reminders.reschedule(this)
    }

    /** Call after anything that changes streak/progress. */
    fun onProgressChanged() {
        Reminders.reschedule(this)
        appScope.launch { ProfeWidget.refresh(this@ProfeApp) }
    }
}

val Context.profe: ProfeApp get() = applicationContext as ProfeApp
