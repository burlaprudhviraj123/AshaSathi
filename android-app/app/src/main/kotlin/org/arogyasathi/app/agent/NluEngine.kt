package org.arogyasathi.app.agent

import org.json.JSONObject
import java.io.InputStream

enum class RefusalReason(val code: String) {
    MEDICAL_ADVICE("MEDICAL_ADVICE"),
    UNRELATED("UNRELATED"),
    LOW_CONFIDENCE("LOW_CONFIDENCE"),
    AMBIGUOUS("AMBIGUOUS");

    companion object {
        fun fromCode(code: String): RefusalReason? =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) }
    }
}

enum class NluSlotType(val key: String) {
    TASK_TITLE("TASK_TITLE"),
    PERSON_NAME("PERSON_NAME"),
    DATE("DATE"),
    TIME("TIME"),
    HEALTH_TOPIC("HEALTH_TOPIC");

    companion object {
        fun fromKey(key: String): NluSlotType? =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
    }
}

/**
 * Structured output produced by any on-device NLU student model
 * (INT8 ONNX joint intent+BIO-slot model or transitional linear student).
 */
data class NluOutput(
    val intent: String,
    val confidence: Float,
    val slots: Map<NluSlotType, String> = emptyMap(),
    val refusalReason: RefusalReason? = null,
    val source: String = "nlu-student",
)

interface NluEngine : AutoCloseable {
    fun analyze(rawText: String): NluOutput?
    override fun close() = Unit
}

data class NluThresholds(
    val execute: Float,
    val confirm: Float,
    val refuse: Float,
)

data class NluIntentSpec(
    val intent: String,
    val tool: String,
    val requiredSlots: List<NluSlotType>,
    val optionalSlots: List<NluSlotType>,
    val category: String? = null,
    val screen: String? = null,
)

/**
 * Single source of truth loaded from `assets/models/nlu_schema.json`
 * (kept in parity with `tools/nlu_schema.json`).
 */
class NluSchema(
    val schemaVersion: Int,
    val languages: List<String>,
    val thresholds: NluThresholds,
    val bioTags: List<String>,
    val actionIntents: Map<String, NluIntentSpec>,
    val refusalIntents: Map<String, RefusalReason>,
) {
    val allIntents: List<String> = actionIntents.keys.toList() + refusalIntents.keys.toList()

    fun requiredSlotsFor(intent: String): List<NluSlotType> =
        actionIntents[intent]?.requiredSlots ?: emptyList()

    fun isRefusal(intent: String): Boolean = refusalIntents.containsKey(intent)

    fun refusalReasonFor(intent: String): RefusalReason? = refusalIntents[intent]

    companion object {
        const val ASSET_PATH = "models/nlu_schema.json"

        fun fromStream(stream: InputStream): NluSchema =
            fromJson(stream.bufferedReader(Charsets.UTF_8).readText())

        fun fromJson(rawJson: String): NluSchema {
            val root = JSONObject(rawJson)
            val languagesArr = root.getJSONArray("languages")
            val languages = List(languagesArr.length()) { languagesArr.getString(it) }

            val tObj = root.getJSONObject("thresholds")
            val thresholds = NluThresholds(
                execute = tObj.getDouble("execute").toFloat(),
                confirm = tObj.getDouble("confirm").toFloat(),
                refuse = tObj.getDouble("refuse").toFloat(),
            )

            val bioArr = root.getJSONArray("bioTags")
            val bioTags = List(bioArr.length()) { bioArr.getString(it) }

            val actionsObj = root.getJSONObject("actionIntents")
            val actionIntents = linkedMapOf<String, NluIntentSpec>()
            val actionKeys = actionsObj.keys()
            while (actionKeys.hasNext()) {
                val intent = actionKeys.next()
                val spec = actionsObj.getJSONObject(intent)
                val reqArr = spec.getJSONArray("requiredSlots")
                val optArr = spec.getJSONArray("optionalSlots")
                actionIntents[intent] = NluIntentSpec(
                    intent = intent,
                    tool = spec.getString("tool"),
                    requiredSlots = List(reqArr.length()) {
                        requireNotNull(NluSlotType.fromKey(reqArr.getString(it))) {
                            "Unknown required slot in $intent"
                        }
                    },
                    optionalSlots = List(optArr.length()) {
                        requireNotNull(NluSlotType.fromKey(optArr.getString(it))) {
                            "Unknown optional slot in $intent"
                        }
                    },
                    category = if (spec.has("category")) spec.getString("category") else null,
                    screen = if (spec.has("screen")) spec.getString("screen") else null,
                )
            }

            val refusalsObj = root.getJSONObject("refusalIntents")
            val refusalIntents = linkedMapOf<String, RefusalReason>()
            val refusalKeys = refusalsObj.keys()
            while (refusalKeys.hasNext()) {
                val intent = refusalKeys.next()
                val rObj = refusalsObj.getJSONObject(intent)
                val reason = requireNotNull(RefusalReason.fromCode(rObj.getString("reason"))) {
                    "Unknown refusal reason in $intent"
                }
                refusalIntents[intent] = reason
            }

            return NluSchema(
                schemaVersion = root.getInt("schemaVersion"),
                languages = languages,
                thresholds = thresholds,
                bioTags = bioTags,
                actionIntents = actionIntents,
                refusalIntents = refusalIntents,
            )
        }
    }
}
