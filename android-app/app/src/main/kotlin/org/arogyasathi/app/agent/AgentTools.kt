package org.arogyasathi.app.agent

import java.time.LocalDate

enum class AppScreen(val title: String) {
    Home("Today"),
    Patients("Patients"),
    Profile("Profile"),
    ;

    companion object {
        // Backwards compatibility for legacy callers / saved state
        val Tasks: AppScreen get() = Home
        val Calendar: AppScreen get() = Home
    }
}

enum class PrecautionCategory(val label: String, val teluguLabel: String) {
    ANC("Maternal / ANC", "గర్భిణీ సంరక్షణ (ANC)"),
    Immunization("Immunization", "టీకాలు"),
    Newborn("Newborn Care", "నవజాత శిశువు సంరక్షణ"),
    Diarrhoea("ORS & Danger Signs", "ORS & ప్రమాద సంకేతాలు"),
}

/**
 * Typed local tools (f1–f6) invoked by the floating AshaSathi agent.
 * No chatbot or free-form LLM: every command maps directly to a concrete ASHA workflow.
 */
sealed class AshaTool {
    /** f1: Add a task / visit with optional relative due date & auto-detected checklist. */
    data class AddTask(
        val title: String,
        val dueDate: LocalDate,
        val precautionCategory: PrecautionCategory? = null,
    ) : AshaTool()

    /** f2: Mark an open task complete. */
    data class CompleteTask(val query: String) : AshaTool()

    /** f3: Schedule a local notification reminder for a matching open task. */
    data class SetReminder(
        val query: String,
        val hour24: Int,
        val minute: Int,
    ) : AshaTool()

    /** f4: Open an approved patient precaution checklist (tap-through + read aloud). */
    data class OpenPrecautionChecklist(val category: PrecautionCategory) : AshaTool()

    /** f5: Switch between Home, Tasks, and Calendar. */
    data class Navigate(val screen: AppScreen) : AshaTool()

    /** f6: Open the single-language offline voice pack selector. */
    object OpenLanguageSetup : AshaTool()

    /** f7: Open today's auto-generated daily report & Neon Postgres sync panel. */
    object OpenDailyReport : AshaTool()

    /** f8: Open village beneficiaries / high-risk households register. */
    object OpenBeneficiaries : AshaTool()

    /** f9: Open village immunization & health camp updates. */
    object OpenCamps : AshaTool()

    /** f10: Open ASHA worker profile & sub-centre supervision card. */
    object OpenProfile : AshaTool()

    /** f11: 1-tap dialer to the worker's assigned ANM nurse. */
    object CallAnm : AshaTool()

    /** f12: Generate an offline emergency referral slip PDF. */
    object OpenReferralSlip : AshaTool()
}

data class ToolResult(
    val displayMessage: String,
    val spokenReply: String,
    val targetScreen: AppScreen? = null,
    val openChecklist: PrecautionCategory? = null,
    val openLanguageSheet: Boolean = false,
)

sealed class RouteResult {
    data class Matched(val tool: AshaTool, val source: String = "rule", val confidence: Float = 1f) : RouteResult()
    data class Confirm(val tool: AshaTool, val confidence: Float, val prompt: String) : RouteResult()
    data class NeedsSlot(
        val intent: String,
        val slotName: String,
        val prompt: String,
        val knownSlots: Map<NluSlotType, String> = emptyMap(),
    ) : RouteResult()
    data class Refused(val reason: RefusalReason, val message: String) : RouteResult()
    data class NoMatch(val suggestions: List<String>) : RouteResult()
}
