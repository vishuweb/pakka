package app.pakka.llm

import app.pakka.core.nlu.ToolCall
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.google.ai.edge.litertlm.ToolChoice
import com.google.ai.edge.litertlm.tool
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * LiteRT-LM 0.20.1 on the phone (research 01 §2.8). Every engine call runs on one thread, one at a time. The vision
 * encoder is not loaded (Round 2 sends no images); audio runs on the CPU, as Gallery does. Each request is a fresh
 * conversation: the tools as OpenAPI declarations, constrained tool-call syntax (the flag is set only around
 * `createConversation`), no automatic tool calling (nothing runs before the read-back), greedy sampling, thinking
 * off, at most 96 output tokens. Tool choice is "auto": the 0.20.1 runtime rejects any other choice without its
 * LLGuidance constraints ("FAILED_PRECONDITION", seen on the realme, 19 Dec), and a reply with no tool call
 * already becomes "ask again" in the validator. A cancelled request stops the native call.
 */
class LiteRtRuntime(private val cacheDir: String) : LlmRuntime {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "pakka-llm").apply { isDaemon = true } }
    private val llm = executor.asCoroutineDispatcher()

    override suspend fun open(path: String, choice: BackendChoice): LlmModel = withContext(llm) {
        val audio = if (choice.audio) Backend.CPU() else null
        val main = if (choice == BackendChoice.GPU_AUDIO) Backend.GPU() else Backend.CPU()
        val engine = Engine(
            EngineConfig(modelPath = path, backend = main, visionBackend = null, audioBackend = audio, maxNumTokens = MAX_TOKENS, cacheDir = cacheDir),
        )
        try {
            engine.initialize()
        } catch (e: Throwable) {
            runCatching { engine.close() }
            throw e
        }
        LiteRtModel(engine, choice, executor)
    }

    private class DeclaredTool(private val json: String) : OpenApiTool {
        override fun getToolDescriptionJsonString(): String = json
        override fun execute(paramsJsonString: String): String = "{}"   // never called: automatic tool calling is off
    }

    private class LiteRtModel(private val engine: Engine, override val choice: BackendChoice, private val executor: ExecutorService) : LlmModel {
        private val lock = Any()
        private var current: Conversation? = null
        private val tools = Prompt.declarations().map { tool(DeclaredTool(it)) }

        override suspend fun send(wav: ByteArray?, text: String): List<ToolCall> = suspendCancellableCoroutine { cont ->
            val cancelled = AtomicBoolean(false)
            cont.invokeOnCancellation {
                cancelled.set(true)
                synchronized(lock) { current?.let { runCatching { it.cancelProcess() } } }
            }
            executor.execute {
                if (cancelled.get()) return@execute
                val result = runCatching {
                    val conv = newConversation()
                    synchronized(lock) { current = conv }
                    try {
                        val contents = if (wav != null) Contents.of(Content.AudioBytes(wav), Content.Text(text)) else Contents.of(Content.Text(text))
                        conv.sendMessage(contents, toolChoice = ToolChoice.Auto).toolCalls.map { ToolCall(it.name, it.arguments) }
                    } finally {
                        synchronized(lock) {
                            current = null
                            runCatching { conv.close() }
                        }
                    }
                }
                if (cont.isActive) cont.resumeWith(result)
            }
        }

        @OptIn(ExperimentalApi::class)
        private fun newConversation(): Conversation {
            ExperimentalFlags.enableConversationConstrainedDecoding = true
            try {
                return engine.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(Prompt.SYSTEM),
                        tools = tools,
                        samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0, seed = 7),
                        automaticToolCalling = false,
                        maxOutputToken = MAX_OUTPUT,
                        thinkingConfig = ThinkingConfig(enableThinking = false),
                    ),
                )
            } finally {
                ExperimentalFlags.enableConversationConstrainedDecoding = false
            }
        }

        override fun close() {
            executor.execute { runCatching { engine.close() } }
        }
    }

    private companion object {
        const val MAX_TOKENS = 2048
        const val MAX_OUTPUT = 96
    }
}
