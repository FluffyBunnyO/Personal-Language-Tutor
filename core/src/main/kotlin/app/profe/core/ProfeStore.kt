package app.profe.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * All learner data lives in plain JSON files inside [dir]:
 *  - state.json: settings, profile/memory, lessons, vocab, mistakes, reminder signals
 *  - transcripts/<lessonId>.jsonl: one chat line per row
 * Small, human-readable, easy to back up, and no database migrations to manage.
 */
class ProfeStore(private val dir: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutex = Mutex()
    private val stateFile = File(dir, "state.json")
    private val transcriptsDir = File(dir, "transcripts")

    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppState> = _state.asStateFlow()

    private fun load(): AppState {
        dir.mkdirs()
        transcriptsDir.mkdirs()
        if (!stateFile.exists()) return AppState(version = AppState.CURRENT_VERSION)
        return try {
            AppState.migrate(json.decodeFromString(AppState.serializer(), stateFile.readText()))
        } catch (e: Exception) {
            // Keep the unreadable file for manual recovery instead of silently overwriting it.
            stateFile.copyTo(File(dir, "state.corrupt-${System.currentTimeMillis()}.json"), overwrite = true)
            AppState(version = AppState.CURRENT_VERSION)
        }
    }

    private fun writeAtomically(file: File, text: String) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "Could not write ${file.name}" }
        }
    }

    suspend fun update(block: (AppState) -> AppState): AppState = mutex.withLock {
        val next = block(_state.value)
        if (next != _state.value) {
            writeAtomically(stateFile, json.encodeToString(AppState.serializer(), next))
            _state.value = next
        }
        next
    }

    fun transcript(lessonId: String): List<ChatMessage> {
        val f = File(transcriptsDir, "$lessonId.jsonl")
        if (!f.exists()) return emptyList()
        return f.readLines().filter { it.isNotBlank() }.mapNotNull {
            runCatching { json.decodeFromString(ChatMessage.serializer(), it) }.getOrNull()
        }
    }

    suspend fun appendMessage(lessonId: String, message: ChatMessage) = mutex.withLock {
        File(transcriptsDir, "$lessonId.jsonl")
            .appendText(json.encodeToString(ChatMessage.serializer(), message) + "\n")
    }

    // ---- Backup -------------------------------------------------------------------------------

    @Serializable
    private data class Bundle(val state: AppState, val transcripts: Map<String, List<ChatMessage>>)

    fun exportBundle(): String {
        val s = _state.value
        return json.encodeToString(Bundle.serializer(), Bundle(s, s.lessons.associate { it.id to transcript(it.id) }))
    }

    suspend fun importBundle(text: String) {
        val decoded = json.decodeFromString(Bundle.serializer(), text)
        val bundle = decoded.copy(state = AppState.migrate(decoded.state))
        mutex.withLock {
            transcriptsDir.listFiles()?.forEach { it.delete() }
            bundle.transcripts.forEach { (id, msgs) ->
                File(transcriptsDir, "$id.jsonl").writeText(
                    msgs.joinToString("") { json.encodeToString(ChatMessage.serializer(), it) + "\n" })
            }
            writeAtomically(stateFile, json.encodeToString(AppState.serializer(), bundle.state))
            _state.value = bundle.state
        }
    }
}
