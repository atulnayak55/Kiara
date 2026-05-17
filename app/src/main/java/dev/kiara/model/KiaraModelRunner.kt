package dev.kiara.model

import android.content.Context
import dev.kiara.KiaraLog
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Capabilities
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class KiaraModelRunner(private val context: Context) {
    private companion object {
        const val MAX_GENERATION_TOKENS = 6_000
        const val ENABLE_SPECULATIVE_DECODING = true
    }

    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var activeBackendLabel: String? = null
    private var activeSystemInstruction: String? = null

    val modelFile: File
        get() = File(context.filesDir, "models/gemma-4-E4B-it.litertlm")

    fun status(): String {
        val file = modelFile
        val modelStatus = if (file.exists()) {
            "model found (${file.length()} bytes)"
        } else {
            "model missing: ${file.absolutePath}"
        }
        val engineStatus = if (engine == null) {
            "not loaded"
        } else {
            "loaded (${activeBackendLabel ?: "unknown"})"
        }
        return "Model: $modelStatus\nEngine: $engineStatus"
    }

    @Synchronized
    fun load(): String {
        if (engine != null && conversation != null) {
            KiaraLog.d("model.load", "already loaded")
            return "Model already loaded."
        }
        val file = modelFile
        KiaraLog.d("model.file", "${file.absolutePath} exists=${file.exists()} bytes=${file.length()}")
        if (!file.exists()) return "Model file not found: ${file.absolutePath}"

        val gpuResult = runCatching {
            KiaraLog.d(
                "model.load.gpu",
                "initializing Engine backend=GPU maxNumTokens=$MAX_GENERATION_TOKENS cacheDir=null",
            )
            loadWithBackend(file, Backend.GPU(), backendLabel = "GPU")
            KiaraLog.d("model.load.gpu", "success")
            "Model loaded on GPU."
        }
        gpuResult.getOrNull()?.let { return it }

        val gpuError = gpuResult.exceptionOrNull()
        KiaraLog.e("model.load.gpu", gpuError?.message ?: "GPU load failed", gpuError)
        close()

        return runCatching {
            KiaraLog.d(
                "model.load.cpu",
                "initializing Engine backend=CPU maxNumTokens=$MAX_GENERATION_TOKENS cacheDir=null",
            )
            loadWithBackend(file, Backend.CPU(), backendLabel = "CPU")
            KiaraLog.d("model.load.cpu", "success")
            "Model loaded on CPU after GPU failed: ${gpuError?.message}"
        }.getOrElse { cpuError ->
            KiaraLog.e("model.load.cpu", cpuError.message ?: "CPU load failed", cpuError)
            "Failed to load model. GPU: ${gpuError?.message}; CPU: ${cpuError.message}"
        }
    }

    @OptIn(ExperimentalApi::class)
    private fun loadWithBackend(file: File, backend: Backend, backendLabel: String) {
        if (backendLabel == "GPU") {
            loadGpuSampler()
        }
        val config = EngineConfig(
            modelPath = file.absolutePath,
            backend = backend,
            maxNumTokens = MAX_GENERATION_TOKENS,
            cacheDir = null,
        )
        val supportsSpeculativeDecoding = supportsSpeculativeDecoding(file)
        val speculativeDecoding = ENABLE_SPECULATIVE_DECODING
        ExperimentalFlags.enableSpeculativeDecoding = speculativeDecoding
        KiaraLog.d(
            "model.speculative_decoding",
            "requested=$ENABLE_SPECULATIVE_DECODING supported=$supportsSpeculativeDecoding enabled=$speculativeDecoding",
        )
        val newEngine = Engine(config)
        try {
            newEngine.initialize()
        } finally {
            ExperimentalFlags.enableSpeculativeDecoding = false
        }
        val newConversation = newEngine.createConversation(
            conversationConfig(activeSystemInstruction)
        )
        engine = newEngine
        conversation = newConversation
        activeBackendLabel = backendLabel
    }

    @Synchronized
    fun resetConversation(systemInstruction: String? = activeSystemInstruction) {
        val activeEngine = engine ?: return
        conversation?.close()
        activeSystemInstruction = systemInstruction
        conversation = activeEngine.createConversation(conversationConfig(systemInstruction))
    }

    @Synchronized
    fun startTask(systemInstruction: String) {
        if (engine == null) return
        KiaraLog.d("model.task.start", "systemInstructionChars=${systemInstruction.length}")
        resetConversation(systemInstruction)
    }

    @Synchronized
    fun generate(prompt: String, timeoutSeconds: Long = 180): String {
        if (engine == null) return "ERROR: model is not loaded."
        val activeConversation = conversation ?: return "ERROR: model conversation is not available."
        val chunks = StringBuilder()
        val latch = CountDownLatch(1)
        var error: String? = null

        KiaraLog.d(
            "llm.generate.start",
            "promptChars=${prompt.length} timeoutSeconds=$timeoutSeconds maxTokens=$MAX_GENERATION_TOKENS",
        )
        activeConversation.sendMessageAsync(
            Contents.of(listOf(Content.Text(prompt))),
            object : MessageCallback {
                override fun onMessage(message: Message) {
                    val text = message.toString()
                    KiaraLog.d("llm.response.chunk", text)
                    chunks.append(text)
                }

                override fun onDone() {
                    KiaraLog.d("llm.generate.done", "responseChars=${chunks.length}")
                    latch.countDown()
                }

                override fun onError(throwable: Throwable) {
                    error = throwable.message ?: throwable::class.java.simpleName
                    KiaraLog.e("llm.generate.error", error ?: "unknown", throwable)
                    latch.countDown()
                }
            },
            emptyMap(),
        )

        val completed = latch.await(timeoutSeconds, TimeUnit.SECONDS)
        if (!completed) {
            KiaraLog.e("llm.generate.timeout", "Timed out after $timeoutSeconds seconds")
            return "ERROR: timed out after $timeoutSeconds seconds"
        }
        error?.let { return "ERROR: $it" }
        val final = chunks.toString().trim()
        KiaraLog.d("llm.response.final", final.ifBlank { "(empty)" })
        return final
    }

    @Synchronized
    fun close() {
        KiaraLog.d("model.close", "closing")
        runCatching { conversation?.close() }
        runCatching { engine?.close() }
        conversation = null
        engine = null
        activeBackendLabel = null
        activeSystemInstruction = null
    }

    private fun conversationConfig(systemInstruction: String?): ConversationConfig {
        return ConversationConfig(
            samplerConfig = deterministicSampler(),
            systemInstruction = systemInstruction?.let {
                Contents.of(listOf(Content.Text(it)))
            },
        )
    }

    private fun supportsSpeculativeDecoding(file: File): Boolean {
        return runCatching {
            Capabilities(file.absolutePath).use { capabilities ->
                capabilities.hasSpeculativeDecodingSupport()
            }
        }.getOrElse { error ->
            KiaraLog.e("model.capabilities", error.message ?: "Failed to read capabilities", error)
            false
        }
    }

    private fun loadGpuSampler() {
        runCatching {
            System.loadLibrary("LiteRtTopKOpenClSampler")
        }.onSuccess {
            KiaraLog.d("model.gpu_sampler", "Loaded libLiteRtTopKOpenClSampler.so")
        }.onFailure { error ->
            KiaraLog.e("model.gpu_sampler", error.message ?: "Failed to load GPU sampler", error)
        }
    }

    private fun deterministicSampler(): SamplerConfig {
        return SamplerConfig(
            topK = 1,
            topP = 1.0,
            temperature = 0.0,
        )
    }
}
