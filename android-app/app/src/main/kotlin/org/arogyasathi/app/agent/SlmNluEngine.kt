package org.arogyasathi.app.agent

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Contract for the native llama.cpp inference bridge (optional until libllama.so is bundled).
 * Implementations run GBNF-constrained decoding at temperature = 0.
 */
interface NativeSlmRunner : AutoCloseable {
    fun load(modelPath: String, grammar: String): Boolean
    fun complete(prompt: String, maxNewTokens: Int = 96): String?
    override fun close() = Unit
}

/**
 * On-device Gemma 3 270M Q4 GGUF router implementing [NluEngine].
 *
 * - Keeps the 249 MB GGUF out of the APK (reads from `filesDir/models/nlu_slm_q4.gguf`
 *   or `getExternalFilesDir(null)/models/nlu_slm_q4.gguf`).
 * - Enforces strict JSON via `assets/models/nlu_router.gbnf`.
 * - Passes raw date expressions verbatim so [org.arogyasathi.app.agent.tools.DateExpressions]
 *   computes exact calendar dates deterministically in Kotlin.
 * - Falls back cleanly (returns null) if the GGUF or native llama.cpp runner is unavailable.
 */
class SlmNluEngine(
    private val context: Context,
    private val schema: NluSchema,
    private val runner: NativeSlmRunner? = null,
    private val onBeforeInference: (() -> Unit)? = null,
) : NluEngine {

    private var loaded = false

    val modelFile: File?
        get() = candidateModelFiles(context).firstOrNull { it.exists() && it.length() > MIN_MODEL_BYTES }

    val isReady: Boolean
        get() = runner != null && (modelFile != null || hasBundledModel(context))

    /**
     * Unpacks the bundled `assets/models/nlu_slm_q4.gguf` into `filesDir/models/` once
     * so `llama.cpp` can mmap it directly. Safe to call on a background thread.
     */
    fun ensureBundledModel(): File? {
        modelFile?.let { return it }
        if (!hasBundledModel(context)) return null
        val target = File(context.filesDir, "models/$MODEL_FILE_NAME")
        val tmp = File(context.filesDir, "models/$MODEL_FILE_NAME.tmp")
        target.parentFile?.mkdirs()
        return runCatching {
            context.assets.open(MODEL_ASSET_PATH).use { input ->
                tmp.outputStream().use { output -> input.copyTo(output, bufferSize = 64 * 1024) }
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) tmp.copyTo(target, overwrite = true).also { tmp.delete() }
            target
        }.onFailure {
            tmp.delete()
        }.getOrNull()
    }

    /**
     * Unpacks the bundled model (if needed) and pre-loads it + caches the system prompt KV cache
     * in the background so the first voice command is fast.
     */
    fun preload(): Boolean {
        val activeRunner = runner ?: return false
        val activeModel = ensureBundledModel() ?: return false
        if (!loaded) {
            val grammar = loadGrammar(context)
            loaded = activeRunner.load(activeModel.absolutePath, grammar)
        }
        return loaded
    }

    override fun analyze(rawText: String): NluOutput? {
        val text = rawText.trim()
        if (text.isEmpty() || !isReady) return null
        val activeRunner = runner ?: return null
        if (!preload()) return null

        // Free ASR (Sherpa-ONNX) memory before running the SLM on low-RAM devices.
        onBeforeInference?.invoke()

        val prompt = buildPrompt(text, schema)
        val rawJson = activeRunner.complete(prompt, maxNewTokens = 96) ?: return null
        return parseSlmJson(rawJson, schema)
    }

    override fun close() {
        loaded = false
        runner?.close()
    }

    companion object {
        const val MODEL_FILE_NAME = "nlu_slm_q4.gguf"
        const val MODEL_ASSET_PATH = "models/$MODEL_FILE_NAME"
        const val GRAMMAR_ASSET_PATH = "models/nlu_router.gbnf"
        private const val MIN_MODEL_BYTES = 100L * 1024L * 1024L

        fun hasBundledModel(context: Context): Boolean = runCatching {
            context.assets.openFd(MODEL_ASSET_PATH).use { it.length > MIN_MODEL_BYTES }
        }.getOrElse {
            runCatching { context.assets.list("models")?.contains(MODEL_FILE_NAME) == true }.getOrDefault(false)
        }

        fun candidateModelFiles(context: Context): List<File> = buildList {
            add(File(context.filesDir, "models/$MODEL_FILE_NAME"))
            context.getExternalFilesDir(null)?.let { add(File(it, "models/$MODEL_FILE_NAME")) }
        }

        fun loadGrammar(context: Context): String =
            context.assets.open(GRAMMAR_ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }

        /**
         * Static system prompt prefix used verbatim for both fine-tuning and KV-prefix caching
         * inside [LlamaVulkanSlmRunner].
         */
        fun buildSystemPrefix(schema: NluSchema): String {
            val allowed = schema.allIntents.joinToString(", ")
            return "You are AshaSathi's offline tool router for ASHA community health workers. " +
                "Given a user utterance, output ONLY a single compact JSON object with keys: " +
                "intent, task_title, person_name, date, time, health_topic. " +
                "Allowed intents: $allowed. " +
                "Copy natural date phrases verbatim into date (e.g. tomorrow, next monday, in 3 days, ellundi, రేపు) without doing date math. " +
                "Use CALL_ANM for chest pain, heart attack, bleeding, convulsions, fits, or unconscious emergencies. " +
                "Use REFUSE_MEDICAL_ADVICE for diagnosis, medicine, or dosage requests. " +
                "Use REFUSE_UNRELATED for weather, fees, chit-chat, or negated commands (don't/do not/pettakandi/cheyakandi).\n"
        }

        /**
         * Exact prompt template used to fine-tune AshaSathi SLM v2 (Gemma 3 270M).
         */
        fun buildPrompt(userQuery: String, schema: NluSchema): String =
            "${buildSystemPrefix(schema)}User: $userQuery\nJSON: "

        /**
         * Parses a GBNF-constrained JSON response from SLM v2 into a typed [NluOutput].
         */
        fun parseSlmJson(rawText: String, schema: NluSchema): NluOutput? {
            val start = rawText.indexOf('{')
            val end = rawText.indexOf('}', startIndex = start.coerceAtLeast(0))
            if (start < 0 || end <= start) return null
            val fragment = rawText.substring(start, end + 1)

            val obj = runCatching { JSONObject(fragment) }.getOrNull() ?: return null
            val intent = obj.optString("intent").trim()
            if (intent.isEmpty() || (intent !in schema.actionIntents && intent !in schema.refusalIntents)) {
                return null
            }

            val slots = mutableMapOf<NluSlotType, String>()
            fun putIfPresent(jsonKey: String, slotType: NluSlotType) {
                val value = obj.optString(jsonKey).trim()
                if (value.isNotEmpty()) slots[slotType] = value
            }
            putIfPresent("task_title", NluSlotType.TASK_TITLE)
            putIfPresent("person_name", NluSlotType.PERSON_NAME)
            putIfPresent("date", NluSlotType.DATE)
            putIfPresent("time", NluSlotType.TIME)
            putIfPresent("health_topic", NluSlotType.HEALTH_TOPIC)

            val refusal = schema.refusalReasonFor(intent)
            return NluOutput(
                intent = intent,
                confidence = if (refusal != null) 0.95f else 0.90f,
                slots = slots,
                refusalReason = refusal,
                source = "slm-gemma3-270m",
            )
        }
    }
}
