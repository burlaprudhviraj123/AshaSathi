package org.arogyasathi.app.agent.tools

import kotlinx.coroutines.CancellationException
import org.arogyasathi.app.agent.AshaTool

/**
 * Portable tool-calling contract modeled after TodoAI's AgentTool loop, but wired exclusively
 * to AshaSathi's own offline NLU / SLM (zero Google LiteRT-LM or Gemma 4 E2B dependency).
 */
interface AgentTool {
    val name: String
    val description: String
    val parameters: List<ToolParameter>

    suspend fun execute(arguments: ToolArguments): Map<String, Any?>
}

data class ToolParameter(
    val name: String,
    val type: Type,
    val description: String,
    val isRequired: Boolean = true,
) {
    enum class Type {
        STRING,
        BOOLEAN,
        INTEGER,
    }
}

class ToolArguments(private val values: Map<String, Any?>) {
    fun string(name: String): String? =
        (values[name] as? String)?.trim()?.takeIf { it.isNotEmpty() }

    fun boolean(name: String): Boolean? =
        values[name] as? Boolean

    fun int(name: String): Int? = when (val v = values[name]) {
        is Int -> v
        is Long -> v.toInt()
        is Number -> v.toInt()
        is String -> v.trim().toIntOrNull()
        else -> null
    }

    fun raw(): Map<String, Any?> = values
}

data class ToolCall(
    val name: String,
    val arguments: ToolArguments,
)

data class ToolCallResult(
    val toolName: String,
    val result: Map<String, Any?>,
    val isError: Boolean = false,
)

/**
 * Thrown by a tool when arguments are incomplete or invalid (e.g., unrecognized date).
 * The message is returned cleanly inside `{"error": ...}` so the agent can retry or ask the user.
 */
class ToolException(message: String) : Exception(message)

sealed class AgentLoopEvent {
    data class ToolCalled(val call: ToolCall) : AgentLoopEvent()
    data class ToolFinished(val result: ToolCallResult) : AgentLoopEvent()
    data class Answer(val text: String) : AgentLoopEvent()
}

/**
 * Executes model-produced [ToolCall]s deterministically against registered Kotlin [AgentTool]s.
 * Never lets the model execute code directly or invent results.
 */
class AshaToolDispatcher(tools: List<AgentTool>) {
    private val toolsByName = tools.associateBy { it.name }

    val registeredNames: Set<String> get() = toolsByName.keys

    suspend fun execute(call: ToolCall): ToolCallResult {
        val tool = toolsByName[call.name]
            ?: return ToolCallResult(
                toolName = call.name,
                result = mapOf(
                    "error" to "Unknown tool '${call.name}'. Available tools: ${toolsByName.keys.joinToString()}."
                ),
                isError = true,
            )
        return try {
            ToolCallResult(
                toolName = call.name,
                result = tool.execute(call.arguments),
                isError = false,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ToolCallResult(
                toolName = call.name,
                result = mapOf("error" to (e.message ?: "The tool failed.")),
                isError = true,
            )
        }
    }
}

/** Converts an existing typed [AshaTool] produced by CommandRouter/NLU into a standard [ToolCall]. */
fun AshaTool.toToolCall(): ToolCall = when (this) {
    is AshaTool.AddTask -> ToolCall(
        name = "add_task",
        arguments = ToolArguments(
            mapOf(
                "title" to title,
                "due" to dueDate.toString(),
                "category" to precautionCategory?.name,
            )
        ),
    )
    is AshaTool.CompleteTask -> ToolCall(
        name = "complete_task",
        arguments = ToolArguments(mapOf("query" to query)),
    )
    is AshaTool.SetReminder -> ToolCall(
        name = "set_reminder",
        arguments = ToolArguments(
            mapOf("query" to query, "hour24" to hour24, "minute" to minute)
        ),
    )
    is AshaTool.OpenPrecautionChecklist -> ToolCall(
        name = "open_precaution_checklist",
        arguments = ToolArguments(mapOf("category" to category.name)),
    )
    is AshaTool.Navigate -> ToolCall(
        name = "navigate",
        arguments = ToolArguments(mapOf("screen" to screen.name)),
    )
    AshaTool.OpenLanguageSetup -> ToolCall("open_language_setup", ToolArguments(emptyMap()))
    AshaTool.OpenDailyReport -> ToolCall("open_daily_report", ToolArguments(emptyMap()))
    AshaTool.OpenBeneficiaries -> ToolCall("open_beneficiaries", ToolArguments(emptyMap()))
    AshaTool.OpenCamps -> ToolCall("open_camps", ToolArguments(emptyMap()))
    AshaTool.OpenProfile -> ToolCall("open_profile", ToolArguments(emptyMap()))
    AshaTool.CallAnm -> ToolCall("call_anm", ToolArguments(emptyMap()))
    AshaTool.OpenReferralSlip -> ToolCall("open_referral_slip", ToolArguments(emptyMap()))
}
