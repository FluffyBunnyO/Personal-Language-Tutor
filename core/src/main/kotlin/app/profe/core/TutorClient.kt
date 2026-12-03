package app.profe.core

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.BadRequestException
import com.anthropic.errors.InternalServerException
import com.anthropic.errors.OverloadedException
import com.anthropic.errors.PaymentRequiredException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.helpers.MessageAccumulator
import com.anthropic.models.messages.CacheControlEphemeral
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import com.anthropic.models.messages.TextBlockParam
import com.anthropic.models.messages.Usage
import kotlinx.serialization.json.Json
import java.time.Duration
import java.util.concurrent.CancellationException

/** A friendly, user-facing error. */
class TutorException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class TurnResult(val text: String, val usage: TokenUsage, val stoppedEarly: Boolean)

/**
 * Thin wrapper around the official Anthropic Java SDK.
 * All calls are blocking; call them from a background dispatcher.
 */
class TutorClient(private val apiKey: () -> String?) {
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var cached: Pair<String, AnthropicClient>? = null
    /** Set if the API ever rejects the server-side refusal-fallback parameter; we then stop sending it. */
    @Volatile private var fallbackUnsupported = false

    private fun client(): AnthropicClient {
        val key = apiKey()?.trim().orEmpty()
        if (key.isEmpty()) throw TutorException("Add your Anthropic API key in Settings first.")
        cached?.let { (k, c) -> if (k == key) return c }
        val c = AnthropicOkHttpClient.builder()
            .apiKey(key)
            .timeout(Duration.ofMinutes(3))
            .maxRetries(2)
            .build()
        cached = key to c
        return c
    }

    private fun MessageCreateParams.Builder.withFallback(model: String): MessageCreateParams.Builder {
        if (!fallbackUnsupported && Models.info(model).supportsServerFallback) {
            putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01")
            putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))
        }
        return this
    }

    /** Builds the conversation. App notes become mid-conversation system messages where the API allows it. */
    internal fun MessageCreateParams.Builder.addHistory(history: List<ChatMessage>): MessageCreateParams.Builder {
        var pendingNote: String? = null
        var lastRole: Speaker? = null
        history.forEachIndexed { i, m ->
            when (m.speaker) {
                Speaker.STUDENT -> {
                    val text = pendingNote?.let { "(Note from the app: $it)\n\n${m.text}" } ?: m.text
                    pendingNote = null
                    addUserMessage(text)
                    lastRole = Speaker.STUDENT
                }
                Speaker.TUTOR -> {
                    if (lastRole == null) addUserMessage(Prompts.KICKOFF) // conversation must start with the user
                    addAssistantMessage(m.text.ifBlank { "…" })
                    lastRole = Speaker.TUTOR
                }
                Speaker.APP -> {
                    val next = history.getOrNull(i + 1)?.speaker
                    val canBeSystem = lastRole == Speaker.STUDENT && (next == null || next == Speaker.TUTOR)
                    if (canBeSystem) addSystemMessage(m.text)
                    else pendingNote = listOfNotNull(pendingNote, m.text).joinToString(" ")
                }
            }
        }
        if (lastRole == null || lastRole == Speaker.TUTOR) addUserMessage(pendingNote ?: Prompts.KICKOFF)
        return this
    }

    /** Streams the tutor's next reply. [onText] receives text deltas; [isCancelled] is polled between events. */
    fun reply(
        model: String,
        systemBlocks: List<String>,
        history: List<ChatMessage>,
        onText: (String) -> Unit,
        isCancelled: () -> Boolean = { false },
    ): TurnResult = guarded {
        val system = systemBlocks.mapIndexed { i, text ->
            TextBlockParam.builder().text(text).apply {
                // Cache the system prompt; the top-level cacheControl below caches the growing chat too.
                if (i == systemBlocks.lastIndex) cacheControl(CacheControlEphemeral.builder().build())
            }.build()
        }
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(4000L)
            .systemOfTextBlockParams(system)
            .cacheControl(CacheControlEphemeral.builder().build())
            .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).build())
            .addHistory(history)
            .withFallback(model)
            .build()

        val acc = MessageAccumulator.create()
        client().messages().createStreaming(params).use { stream ->
            val it = stream.stream().iterator()
            while (it.hasNext()) {
                if (isCancelled()) throw CancellationException("Lesson turn cancelled")
                val event = acc.accumulate(it.next())
                event.contentBlockDelta().flatMap { d -> d.delta().text() }.ifPresent { t -> onText(t.text()) }
            }
        }
        val msg = acc.message()
        TurnResult(text = msg.text(), usage = msg.usage().toTokenUsage(), stoppedEarly = msg.isRefusalOrTruncated())
    }

    /** Writes the end-of-lesson report using structured outputs. */
    fun report(model: String, state: AppState, lesson: LessonRecord, transcript: List<ChatMessage>): Pair<LessonReport, TokenUsage> = guarded {
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(16000L)
            .system(Prompts.reportSystem(lesson.language))
            .outputConfig(
                OutputConfig.builder()
                    .effort(OutputConfig.Effort.MEDIUM)
                    .format(
                        JsonOutputFormat.builder()
                            .schema(schemaOf(Prompts.reportSchema()))
                            .build()
                    )
                    .build()
            )
            .addUserMessage(Prompts.reportRequest(state, lesson, transcript))
            .withFallback(model)
            .build()
        val msg = client().messages().create(params)
        if (msg.stopReason().orElse(null) == StopReason.REFUSAL) {
            throw TutorException("Claude declined to write this lesson's report.")
        }
        val report = try {
            json.decodeFromString(LessonReport.serializer(), msg.text())
        } catch (e: Exception) {
            throw TutorException("The lesson report came back malformed. Try finishing again.", e)
        }
        report to msg.usage().toTokenUsage()
    }

    /** Tap-a-word lookup: a short structured answer at low effort. */
    fun lookup(
        model: String, language: String, variety: String, word: String, sentence: String, explanationLanguage: String,
    ): Pair<WordInfo, TokenUsage> = guarded {
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(2000L)
            .system(Prompts.LOOKUP_SYSTEM)
            .outputConfig(
                OutputConfig.builder()
                    .effort(OutputConfig.Effort.LOW)
                    .format(JsonOutputFormat.builder().schema(schemaOf(Prompts.lookupSchema())).build())
                    .build()
            )
            .addUserMessage(Prompts.lookupRequest(language, variety, word, sentence, explanationLanguage))
            .withFallback(model)
            .build()
        val msg = client().messages().create(params)
        val info = try {
            json.decodeFromString(WordInfo.serializer(), msg.text())
        } catch (e: Exception) {
            throw TutorException("Couldn't look that word up. Try again.", e)
        }
        info to msg.usage().toTokenUsage()
    }

    /** Generates a practice set in one structured-output call (validated and shuffled before use). */
    fun practiceSet(model: String, language: String, request: String): Pair<PracticeSet, TokenUsage> = guarded {
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(16000L)
            .system(Prompts.practiceSystem(language))
            .outputConfig(
                OutputConfig.builder()
                    .effort(OutputConfig.Effort.MEDIUM)
                    .format(JsonOutputFormat.builder().schema(schemaOf(Prompts.practiceSchema())).build())
                    .build()
            )
            .addUserMessage(request)
            .withFallback(model)
            .build()
        val msg = client().messages().create(params)
        if (msg.stopReason().orElse(null) == StopReason.REFUSAL) throw TutorException("Claude declined to create this practice set.")
        val raw = try {
            json.decodeFromString(PracticeSet.serializer(), msg.text())
        } catch (e: Exception) {
            throw TutorException("The practice set came back malformed. Try again.", e)
        }
        val set = Practice.sanitize(raw)
        if (set.exercises.size < 3) throw TutorException("The practice set came back incomplete. Try again.")
        set to msg.usage().toTokenUsage()
    }

    private fun schemaOf(map: Map<String, Any>): JsonOutputFormat.Schema =
        JsonOutputFormat.Schema.builder().apply { map.forEach { (k, v) -> putAdditionalProperty(k, JsonValue.from(v)) } }.build()

    /** Cheap check that the key works (listing models costs nothing). Returns null when OK, else an error message. */
    fun checkKey(): String? = try {
        guarded { client().models().list(); Unit }
        null
    } catch (e: TutorException) {
        e.message
    }

    private fun <T> guarded(block: () -> T): T {
        try {
            return block()
        } catch (e: BadRequestException) {
            val m = e.apiMessage().orElse(e.message ?: "")
            if (!fallbackUnsupported && m.contains("fallback", ignoreCase = true)) {
                fallbackUnsupported = true
                return guarded(block) // retry once without the fallback parameter
            }
            if (m.contains("credit balance", ignoreCase = true)) {
                throw TutorException("Your Anthropic API credit balance is empty. Top up at console.anthropic.com → Billing.", e)
            }
            throw TutorException("The request was rejected: $m", e)
        } catch (e: UnauthorizedException) {
            throw TutorException("Your API key was rejected. Check it in Settings.", e)
        } catch (e: PermissionDeniedException) {
            throw TutorException("This API key doesn't have access to that model.", e)
        } catch (e: PaymentRequiredException) {
            throw TutorException("Your Anthropic account needs credits. Top up at console.anthropic.com → Billing.", e)
        } catch (e: RateLimitException) {
            throw TutorException("Rate limited by the API. Wait a moment and try again.", e)
        } catch (e: OverloadedException) {
            throw TutorException("Claude is busy right now. Try again in a minute.", e)
        } catch (e: InternalServerException) {
            throw TutorException("Claude had a hiccup. Try again.", e)
        } catch (e: AnthropicServiceException) {
            throw TutorException("API error ${e.statusCode()}: ${e.apiMessage().orElse(e.message ?: "")}", e)
        } catch (e: AnthropicIoException) {
            throw TutorException("Can't reach Claude. Check your internet connection.", e)
        }
    }

    private fun Message.text(): String =
        content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("").trim()

    private fun Message.isRefusalOrTruncated(): Boolean =
        stopReason().orElse(null).let { it == StopReason.REFUSAL || it == StopReason.MAX_TOKENS }

    private fun Usage.toTokenUsage() = TokenUsage(
        input = inputTokens(),
        output = outputTokens(),
        cacheRead = cacheReadInputTokens().orElse(0L),
        cacheWrite = cacheCreationInputTokens().orElse(0L),
    )
}
