package org.arogyasathi.app.agent

import org.arogyasathi.app.agent.tools.DateExpressions
import java.time.LocalDate
import java.util.Locale

/**
 * Deterministic, zero-LLM command router for ASHA field workflows.
 * Supports English (en-IN) and Telugu (te-IN) commands offline with zero hallucinations.
 */
object CommandRouter {

    private val enAddRegex = Regex(
        """\b(?:add|create|new)\s+(?:a\s+)?(?:todo|to-do|task|visit)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val enCompleteRegex = Regex(
        """\b(?:complete|finish|done|mark\s+done)\s+(?:the\s+)?(?:todo|to-do|task|visit)?\s*(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val enRemindRegex = Regex(
        """\bremind\s+(?:me\s+)?(?:about\s+|for\s+|to\s+)?(.+?)\s+at\s+(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\b""",
        RegexOption.IGNORE_CASE
    )

    // Telugu command prefixes (transcribed by Sherpa-ONNX te-IN model)
    private val teAddMarkers = listOf("పని జోడించు", "టాస్క్ జోడించు", "విజిట్ జోడించు", "జోడించు")
    private val teCompleteMarkers = listOf("పూర్తి అయింది", "పూర్తి చేయి", "పూర్తి", "అయిపోయింది")

    fun defaultSuggestions(languageTag: String): List<String> = if (languageTag.startsWith("te")) {
        listOf(
            "పని జోడించు లక్ష్మి ఇంటికి రేపు",
            "జాగ్రత్తలు ANC",
            "క్యాలెండర్",
        )
    } else {
        listOf(
            "Add a task visit Lakshmi tomorrow",
            "Open ANC checklist",
            "Open calendar",
        )
    }

    fun route(
        rawCommand: String,
        languageTag: String = "en-IN",
        today: LocalDate = LocalDate.now(),
        classifier: DistilledIntentClassifier? = null,
    ): RouteResult {
        val clean = rawCommand.trim().trimEnd('.', '!', '?')
        if (clean.isEmpty()) return RouteResult.NoMatch(defaultSuggestions(languageTag))
        val lower = clean.lowercase(Locale.ROOT)

        // 0. Field shortcuts (f7–f12)
        if (lower.contains("daily report") || lower.contains("report") || lower.contains("sync") ||
            clean.contains("నివేదిక") || clean.contains("రిపోర్ట్") || clean.contains("సింక్")
        ) {
            return RouteResult.Matched(AshaTool.OpenDailyReport)
        }
        if (lower.contains("referral") || clean.contains("రిఫరల్")) {
            return RouteResult.Matched(AshaTool.OpenReferralSlip)
        }
        if ((lower.contains("call") && (lower.contains("anm") || lower.contains("doctor") || lower.contains("nurse"))) ||
            clean.contains("కాల్ చేయి")
        ) {
            return RouteResult.Matched(AshaTool.CallAnm)
        }
        if (lower.contains("camp") || clean.contains("క్యాంప్") || clean.contains("శిబిర")) {
            return RouteResult.Matched(AshaTool.OpenCamps)
        }
        if (lower.contains("beneficiar") || lower.contains("famil") || lower.contains("household") ||
            clean.contains("లబ్ధిదార") || clean.contains("కుటుంబ")
        ) {
            return RouteResult.Matched(AshaTool.OpenBeneficiaries)
        }
        if (lower.contains("profile") || lower.contains("sub centre") || lower.contains("sub-centre") ||
            clean.contains("ప్రొఫైల్") || clean.contains("సబ్ సెంటర్")
        ) {
            return RouteResult.Matched(AshaTool.OpenProfile)
        }

        // 1. Language / voice setup (f6)
        if (lower.contains("language") || lower.contains("voice pack") ||
            clean.contains("భాష") || clean.contains("వాయిస్")
        ) {
            return RouteResult.Matched(AshaTool.OpenLanguageSetup)
        }

        // 2. Precaution checklist (f4)
        if (lower.contains("checklist") || lower.contains("precaution") ||
            clean.contains("జాగ్రత్తలు") || clean.contains("జాగ్రత్త")
        ) {
            return RouteResult.Matched(
                AshaTool.OpenPrecautionChecklist(detectCategory(clean))
            )
        }

        // 3. Reminder (f3) — English digits or Telugu ("గుర్తు చేయు" / "రిమైండర్") + spoken time words
        enRemindRegex.find(clean)?.let { m ->
            val query = m.groupValues[1].trim()
            val rawHour = m.groupValues[2].toIntOrNull() ?: return@let
            val minute = (m.groupValues[3].toIntOrNull() ?: 0).coerceIn(0, 59)
            val amPm = m.groupValues[4].lowercase(Locale.ROOT)
            val hour24 = when {
                amPm == "pm" && rawHour in 1..11 -> rawHour + 12
                amPm == "am" && rawHour == 12 -> 0
                rawHour in 0..23 -> rawHour
                else -> return@let
            }
            if (query.isNotBlank()) {
                return RouteResult.Matched(AshaTool.SetReminder(query, hour24, minute))
            }
        }
        if (clean.contains("గుర్తు") || clean.contains("రిమైండర్") || lower.contains("remind")) {
            val parsedTime = parseTimeSlot(clean)
            val stripped = clean
                .replace(Regex("""(?:గుర్తు\s*చే(?:యి|యు|యండి|య్య)|రిమైండర్(?:\s*పెట్టు|\s*పెట్టండి)?|అని)"""), "")
                .replace(Regex("""\b(?:remind(?:\s+me)?(?:\s+to|\s+for|\s+about)?|set\s+(?:a\s+)?reminder(?:\s+for|\s+to)?)\b""", RegexOption.IGNORE_CASE), "")
                .let { DateExpressions.extractDate(it, today).first }
                .replace(Regex("""\b(?:at\s+)?(?:\d{1,2}(?::\d{2})?\s*(?:am|pm)?|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)\s*(?:am|pm|o'clock)?\b""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""(?:తొమ్మిది|ఎనిమిది|ఏడు|ఆరు|ఐదు|నాలుగు|మూడు|రెండు|ఒకటి|పది|పదకొండు|పన్నెండు)\s*(?:గంటలకి|గంటలకు)?"""), "")
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (parsedTime != null && stripped.isNotBlank()) {
                return RouteResult.Matched(AshaTool.SetReminder(stripped, parsedTime.first, parsedTime.second))
            }
            if (stripped.isNotBlank()) {
                return RouteResult.NeedsSlot(
                    intent = "SET_REMINDER",
                    slotName = NluSlotType.TIME.key,
                    prompt = if (languageTag.startsWith("te")) "ఏ సమయానికి గుర్తు చేయాలి?" else "At what time should I remind you?",
                    knownSlots = mapOf(NluSlotType.TASK_TITLE to stripped),
                )
            }
        }

        // 4. Add task — English or Telugu (f1)
        enAddRegex.find(clean)?.let { m ->
            val (title, dueDate) = extractDate(m.groupValues[1].trim(), today)
            if (title.isNotEmpty()) {
                return RouteResult.Matched(
                    AshaTool.AddTask(title, dueDate, detectCategoryOrNull(title))
                )
            }
        }
        for (marker in teAddMarkers) {
            val idx = clean.indexOf(marker)
            if (idx >= 0) {
                val remainder = clean.substring(idx + marker.length).trim()
                val (title, dueDate) = extractDate(remainder, today)
                if (title.isNotEmpty()) {
                    return RouteResult.Matched(
                        AshaTool.AddTask(title, dueDate, detectCategoryOrNull(title))
                    )
                }
            }
        }

        // 5. Complete task — English or Telugu (f2)
        enCompleteRegex.find(clean)?.let { m ->
            val query = m.groupValues[1].trim()
            if (query.isNotEmpty()) {
                return RouteResult.Matched(AshaTool.CompleteTask(query))
            }
        }
        for (marker in teCompleteMarkers) {
            if (clean.contains(marker)) {
                val query = clean.replace(marker, "").trim()
                if (query.isNotEmpty()) {
                    return RouteResult.Matched(AshaTool.CompleteTask(query))
                }
            }
        }

        // 6. Screen navigation (f5)
        return when {
            lower.contains("calendar") || clean.contains("క్యాలెండర్") || clean.contains("వారం") ->
                RouteResult.Matched(AshaTool.Navigate(AppScreen.Calendar))

            lower.contains("todo") || lower.contains("to-do") || lower.contains("task") ||
                clean.contains("పనులు") || clean.contains("టాస్క్") ->
                RouteResult.Matched(AshaTool.Navigate(AppScreen.Tasks))

            lower.contains("home") || lower.contains("today") ||
                clean.contains("హోమ్") || clean.contains("ఈరోజు") ->
                RouteResult.Matched(AshaTool.Navigate(AppScreen.Home))

            else -> routeWithClassifier(clean, languageTag, today, classifier)
        }
    }

    /**
     * Pure dynamic, model-driven dispatcher over `(intent, confidence, slots)` produced by
     * any [NluEngine] (paired per-language INT8 ONNX student or transitional linear student).
     *
     * - Typed refusals (`REFUSE_MEDICAL_ADVICE`, `REFUSE_UNRELATED`) return [RouteResult.Refused].
     * - Low confidence returns [RouteResult.Refused] with [RefusalReason.LOW_CONFIDENCE].
     * - Missing required slots return [RouteResult.NeedsSlot] (never passes raw sentences as titles).
     * - Borderline confidence returns [RouteResult.Confirm] (1-tap confirmation, no silent guessing).
     * - High confidence returns [RouteResult.Matched].
     */
    fun dispatch(
        output: NluOutput,
        languageTag: String = "en-IN",
        today: LocalDate = LocalDate.now(),
        thresholds: NluThresholds = NluThresholds(execute = 0.72f, confirm = 0.48f, refuse = 0.45f),
    ): RouteResult {
        val isTe = languageTag.startsWith("te")

        // 1. Explicit typed refusal classes (zero hallucination)
        val explicitRefusal = output.refusalReason ?: when (output.intent) {
            "REFUSE_MEDICAL_ADVICE" -> RefusalReason.MEDICAL_ADVICE
            "REFUSE_UNRELATED", DistilledIntentClassifier.OUT_OF_SCOPE -> RefusalReason.UNRELATED
            else -> null
        }
        if (explicitRefusal != null) {
            return RouteResult.Refused(explicitRefusal, refusalMessage(explicitRefusal, isTe))
        }

        // 2. Low-confidence guard
        if (output.confidence < thresholds.confirm) {
            return RouteResult.Refused(
                RefusalReason.LOW_CONFIDENCE,
                refusalMessage(RefusalReason.LOW_CONFIDENCE, isTe),
            )
        }

        // 3. Dynamic tool construction from predicted intent + extracted slots
        val taskSlot = output.slots[NluSlotType.TASK_TITLE]?.trim().orEmpty()
        val personSlot = output.slots[NluSlotType.PERSON_NAME]?.trim().orEmpty()
        val topicSlot = output.slots[NluSlotType.HEALTH_TOPIC]?.trim().orEmpty()
        val dateSlot = output.slots[NluSlotType.DATE]?.trim().orEmpty()
        val timeSlot = output.slots[NluSlotType.TIME]?.trim().orEmpty()

        val resolvedDate = parseDateSlot(dateSlot, today)
        val combinedTask = listOf(taskSlot, personSlot)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .replace(
                Regex("""^(?:add|create|new|remind\s+me(?:\s+(?:to|about|for))?)\s+(?:(?:this|that|it|a|the)\s+)?(?:(?:todo|to-do|task|visit)\s+)?""", RegexOption.IGNORE_CASE),
                "",
            )
            .trim()
        val isFillerOnly = combinedTask.lowercase(Locale.ROOT) in setOf(
            "this", "that", "it", "something", "task", "todo", "to-do", "visit",
            "add this", "add that", "add it", "add task",
            "ఇది", "అది", "పని",
        )

        val tool: AshaTool = when (output.intent) {
            "ADD_TASK" -> {
                if (combinedTask.isBlank() || isFillerOnly) {
                    return RouteResult.NeedsSlot(
                        output.intent,
                        NluSlotType.TASK_TITLE.key,
                        if (isTe) "ఏ పనిని జోడించాలి?" else "What task or visit should I add?",
                        knownSlots = output.slots,
                    )
                }
                AshaTool.AddTask(combinedTask, resolvedDate, detectCategoryOrNull("$combinedTask $topicSlot"))
            }
            "COMPLETE_TASK" -> {
                if (combinedTask.isBlank() || isFillerOnly) {
                    return RouteResult.NeedsSlot(
                        output.intent,
                        NluSlotType.TASK_TITLE.key,
                        if (isTe) "ఏ పనిని పూర్తిగా గుర్తించాలి?" else "Which task should I mark complete?",
                        knownSlots = output.slots,
                    )
                }
                AshaTool.CompleteTask(combinedTask)
            }
            "SET_REMINDER" -> {
                if (combinedTask.isBlank() || isFillerOnly) {
                    return RouteResult.NeedsSlot(
                        output.intent,
                        NluSlotType.TASK_TITLE.key,
                        if (isTe) "దేని కోసం రిమైండర్ పెట్టాలి?" else "What should I remind you about?",
                        knownSlots = output.slots,
                    )
                }
                val parsedTime = parseTimeSlot(timeSlot)
                    ?: return RouteResult.NeedsSlot(
                        output.intent,
                        NluSlotType.TIME.key,
                        if (isTe) "ఏ సమయానికి రిమైండర్ పెట్టాలి?" else "What time should I set the reminder for?",
                        knownSlots = output.slots,
                    )
                AshaTool.SetReminder(combinedTask, parsedTime.first, parsedTime.second)
            }
            "OPEN_CHECKLIST_ANC" -> AshaTool.OpenPrecautionChecklist(PrecautionCategory.ANC)
            "OPEN_CHECKLIST_IMM" -> AshaTool.OpenPrecautionChecklist(PrecautionCategory.Immunization)
            "OPEN_CHECKLIST_HBNC" -> AshaTool.OpenPrecautionChecklist(PrecautionCategory.Newborn)
            "OPEN_CHECKLIST_ORS" -> AshaTool.OpenPrecautionChecklist(PrecautionCategory.Diarrhoea)
            "NAV_HOME" -> AshaTool.Navigate(AppScreen.Home)
            "NAV_TASKS" -> AshaTool.Navigate(AppScreen.Tasks)
            "NAV_CALENDAR" -> AshaTool.Navigate(AppScreen.Calendar)
            "OPEN_LANGUAGE" -> AshaTool.OpenLanguageSetup
            "OPEN_DAILY_REPORT" -> AshaTool.OpenDailyReport
            "OPEN_BENEFICIARIES" -> AshaTool.OpenBeneficiaries
            "OPEN_CAMPS" -> AshaTool.OpenCamps
            "OPEN_PROFILE" -> AshaTool.OpenProfile
            "CALL_ANM" -> AshaTool.CallAnm
            "OPEN_REFERRAL_SLIP" -> AshaTool.OpenReferralSlip
            else -> return RouteResult.Refused(
                RefusalReason.UNRELATED,
                refusalMessage(RefusalReason.UNRELATED, isTe),
            )
        }

        // 4. Calibrated confirmation gate for borderline confidence (prevents live-demo errors)
        return if (output.confidence >= thresholds.execute) {
            RouteResult.Matched(tool, source = output.source, confidence = output.confidence)
        } else {
            RouteResult.Confirm(tool, output.confidence, confirmationPrompt(tool, isTe))
        }
    }

    private fun refusalMessage(reason: RefusalReason, isTe: Boolean): String = when (reason) {
        RefusalReason.MEDICAL_ADVICE -> if (isTe) {
            "నేను వ్యాధి నిర్ధారణ లేదా మందుల డోస్ చెప్పలేను. దయచేసి జాగ్రత్తల జాబితా చూడండి లేదా ANM / 108 కి కాల్ చేయండి."
        } else {
            "I can't diagnose or prescribe medicine. Please open the precaution checklist or call your ANM / 108."
        }
        RefusalReason.UNRELATED -> if (isTe) {
            "నేను కేవలం ASHA పనులు, రిమైండర్లు, ఆరోగ్య జాగ్రత్తలు మరియు గ్రామ రికార్డులకు మాత్రమే సహాయం చేస్తాను."
        } else {
            "I only help with ASHA tasks, reminders, precaution checklists, and village records."
        }
        RefusalReason.LOW_CONFIDENCE, RefusalReason.AMBIGUOUS -> if (isTe) {
            "మీ మాట స్పష్టంగా అర్థం కాలేదు. దయచేసి మళ్ళీ చెప్పండి."
        } else {
            "I didn't catch that clearly. Please rephrase your request."
        }
    }

    private fun confirmationPrompt(tool: AshaTool, isTe: Boolean): String {
        val label = when (tool) {
            is AshaTool.AddTask -> if (isTe) "'${tool.title}' పనిని జోడించాలా?" else "Add task '${tool.title}' (${tool.dueDate})?"
            is AshaTool.CompleteTask -> if (isTe) "'${tool.query}' పూర్తిగా గుర్తించాలా?" else "Mark '${tool.query}' complete?"
            is AshaTool.SetReminder -> {
                val timeStr = String.format(Locale.ROOT, "%02d:%02d", tool.hour24, tool.minute)
                if (isTe) "'${tool.query}' కోసం $timeStr కి రిమైండర్ పెట్టాలా?" else "Set reminder for '${tool.query}' at $timeStr?"
            }
            is AshaTool.OpenPrecautionChecklist -> if (isTe) "${tool.category.teluguLabel} తెరవాలా?" else "Open ${tool.category.label} checklist?"
            is AshaTool.Navigate -> if (isTe) "${tool.screen.title} తెరవాలా?" else "Go to ${tool.screen.title}?"
            AshaTool.OpenLanguageSetup -> if (isTe) "భాష సెట్టింగ్స్ తెరవాలా?" else "Open language settings?"
            AshaTool.OpenDailyReport -> if (isTe) "రోజువారీ నివేదిక తెరవాలా?" else "Open daily report?"
            AshaTool.OpenBeneficiaries -> if (isTe) "లబ్ధిదారుల జాబితా తెరవాలా?" else "Open village families?"
            AshaTool.OpenCamps -> if (isTe) "ఆరోగ్య శిబిరాలు తెరవాలా?" else "Open health camps?"
            AshaTool.OpenProfile -> if (isTe) "ప్రొఫైల్ తెరవాలా?" else "Open your profile?"
            AshaTool.CallAnm -> if (isTe) "ANM కి కాల్ చేయాలా?" else "Call your ANM now?"
            AshaTool.OpenReferralSlip -> if (isTe) "రిఫరల్ స్లిప్ PDF తయారు చేయాలా?" else "Generate referral slip PDF?"
        }
        return if (isTe) "దయచేసి నిర్ధారించండి: $label" else "Did you mean: $label"
    }

    private fun parseDateSlot(raw: String, today: LocalDate): LocalDate =
        if (raw.isBlank()) today else (DateExpressions.parseDate(raw, today) ?: today)

    private fun parseTimeSlot(raw: String): Pair<Int, Int>? {
        val clean = raw.trim().lowercase(Locale.ROOT)
        if (clean.isEmpty()) return null

        val isPmCue = clean.contains("pm") || clean.contains("p.m") ||
            clean.contains("afternoon") || clean.contains("evening") || clean.contains("night") ||
            clean.contains("sayantram") || clean.contains("madhyanam") || clean.contains("ratri") ||
            clean.contains("సాయంత్రం") || clean.contains("రాత్రి")
        val isAmCue = clean.contains("am") || clean.contains("a.m") ||
            clean.contains("morning") || clean.contains("udayam") || clean.contains("ఉదయం")

        // Normalize spoken English/Telugu number words to digits so ASR outputs like "nine am" work.
        val normalized = normalizeSpokenNumbers(clean)

        // Special phrases: "half past 9", "quarter past 10", "quarter to 5"
        Regex("""half\s+past\s+(\d{1,2})""").find(normalized)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return@let
            return adjustAmPm(h, 30, isAmCue, isPmCue)
        }
        Regex("""quarter\s+past\s+(\d{1,2})""").find(normalized)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return@let
            return adjustAmPm(h, 15, isAmCue, isPmCue)
        }
        Regex("""quarter\s+to\s+(\d{1,2})""").find(normalized)?.let { m ->
            val h = (m.groupValues[1].toIntOrNull() ?: return@let) - 1
            return adjustAmPm(if (h <= 0) 12 else h, 45, isAmCue, isPmCue)
        }

        // Standard digit forms: "9 am", "4:30 pm", "9 30 am", "9 o'clock", "16:00", "9"
        val m = Regex("""(\d{1,2})(?:[:.\s]+(\d{2}))?\s*(a\.?m\.?|p\.?m\.?)?""").find(normalized) ?: return null
        val rawHour = m.groupValues[1].toIntOrNull() ?: return null
        val minute = (m.groupValues[2].toIntOrNull() ?: 0).coerceIn(0, 59)
        val suffix = m.groupValues[3].replace(".", "")
        return adjustAmPm(
            rawHour,
            minute,
            isAm = isAmCue || suffix == "am",
            isPm = isPmCue || suffix == "pm",
        )
    }

    private fun adjustAmPm(rawHour: Int, minute: Int, isAm: Boolean, isPm: Boolean): Pair<Int, Int>? {
        val hour24 = when {
            isPm && rawHour in 1..11 -> rawHour + 12
            isAm && rawHour == 12 -> 0
            rawHour in 0..23 -> rawHour
            else -> return null
        }
        return hour24 to minute
    }

    private fun normalizeSpokenNumbers(input: String): String {
        val replacements = listOf(
            "forty five" to "45", "forty-five" to "45",
            "thirty five" to "35", "thirty-five" to "35",
            "twenty five" to "25", "twenty-five" to "25",
            "twenty" to "20", "thirty" to "30", "forty" to "40", "fifty" to "50",
            "twelve" to "12", "eleven" to "11", "ten" to "10",
            "nine" to "9", "eight" to "8", "seven" to "7", "six" to "6",
            "five" to "5", "four" to "4", "three" to "3", "two" to "2", "one" to "1",
            "fifteen" to "15", "o'clock" to "", "oclock" to "",
            "పన్నెండు" to "12", "పదకొండు" to "11", "పది" to "10",
            "తొమ్మిది" to "9", "ఎనిమిది" to "8", "ఏడు" to "7", "ఆరు" to "6",
            "ఐదు" to "5", "నాలుగు" to "4", "మూడు" to "3", "రెండు" to "2", "ఒకటి" to "1",
            "enimidi" to "8", "tommidi" to "9", "padi" to "10", "aidu" to "5",
        )
        var out = input
        for ((word, digit) in replacements) {
            out = if (word.first().code < 128 && word.last().code < 128) {
                out.replace(Regex("""\b${Regex.escape(word)}\b"""), digit)
            } else {
                out.replace(word, digit)
            }
        }
        return out
    }

    /**
     * Calibrated fallback using the tiny distilled EN/TE linear classifier (< 1 MB RAM).
     * Strictly maps high-confidence predictions to closed-set tools; rejects everything else.
     */
    private fun routeWithClassifier(
        clean: String,
        languageTag: String,
        today: LocalDate,
        classifier: DistilledIntentClassifier?,
    ): RouteResult {
        val prediction = classifier?.predict(clean)
            ?: return RouteResult.NoMatch(defaultSuggestions(languageTag))
        val tool: AshaTool = when (prediction.intent) {
            "ADD_TASK" -> {
                val (title, dueDate) = extractDate(clean, today)
                AshaTool.AddTask(title.ifBlank { clean }, dueDate, detectCategoryOrNull(clean))
            }
            "COMPLETE_TASK" -> AshaTool.CompleteTask(clean)
            "OPEN_CHECKLIST_ANC" -> AshaTool.OpenPrecautionChecklist(PrecautionCategory.ANC)
            "OPEN_CHECKLIST_IMM" -> AshaTool.OpenPrecautionChecklist(PrecautionCategory.Immunization)
            "OPEN_CHECKLIST_HBNC" -> AshaTool.OpenPrecautionChecklist(PrecautionCategory.Newborn)
            "OPEN_CHECKLIST_ORS" -> AshaTool.OpenPrecautionChecklist(PrecautionCategory.Diarrhoea)
            "NAV_HOME" -> AshaTool.Navigate(AppScreen.Home)
            "NAV_TASKS" -> AshaTool.Navigate(AppScreen.Tasks)
            "NAV_CALENDAR" -> AshaTool.Navigate(AppScreen.Calendar)
            "OPEN_LANGUAGE" -> AshaTool.OpenLanguageSetup
            "OPEN_DAILY_REPORT" -> AshaTool.OpenDailyReport
            "OPEN_BENEFICIARIES" -> AshaTool.OpenBeneficiaries
            "OPEN_CAMPS" -> AshaTool.OpenCamps
            "OPEN_PROFILE" -> AshaTool.OpenProfile
            "CALL_ANM" -> AshaTool.CallAnm
            "OPEN_REFERRAL_SLIP" -> AshaTool.OpenReferralSlip
            else -> return RouteResult.NoMatch(defaultSuggestions(languageTag))
        }
        return RouteResult.Matched(tool, source = "distilled-model", confidence = prediction.confidence)
    }

    /** Extracts natural-language EN/TE/Tenglish date expressions and strips them from the title. */
    private fun extractDate(rawTitle: String, today: LocalDate): Pair<String, LocalDate> =
        DateExpressions.extractDate(rawTitle, today)

    fun detectCategory(text: String): PrecautionCategory = detectCategoryOrNull(text) ?: PrecautionCategory.ANC

    fun detectCategoryOrNull(text: String): PrecautionCategory? {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            lower.contains("anc") || lower.contains("pregnan") || lower.contains("mother") ||
                text.contains("గర్భిణి") || text.contains("గర్భిణీ") || text.contains("తల్లి") ->
                PrecautionCategory.ANC

            lower.contains("vaccin") || lower.contains("immun") || lower.contains("polio") ||
                text.contains("టీకా") || text.contains("పోలియో") ->
                PrecautionCategory.Immunization

            lower.contains("newborn") || lower.contains("hbnc") || lower.contains("baby") ||
                text.contains("శిశువు") || text.contains("బిడ్డ") ->
                PrecautionCategory.Newborn

            lower.contains("ors") || lower.contains("diarr") || lower.contains("fever") ||
                text.contains("జ్వరం") || text.contains("విరేచనాలు") ->
                PrecautionCategory.Diarrhoea

            else -> null
        }
    }

    /**
     * Picks the best matching OPEN task first (exact -> prefix -> substring),
     * falling back to completed tasks only if none are open.
     */
    fun findBestTaskMatch(
        query: String,
        candidates: List<Pair<String, Boolean>>, // index-aligned (title, completed)
    ): Int? {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return null

        val openIndices = candidates.indices.filter { !candidates[it].second }
        val pool = openIndices.ifEmpty { candidates.indices.toList() }

        return pool.firstOrNull { candidates[it].first.lowercase(Locale.ROOT) == q }
            ?: pool.firstOrNull { candidates[it].first.lowercase(Locale.ROOT).startsWith(q) }
            ?: pool.firstOrNull { candidates[it].first.lowercase(Locale.ROOT).contains(q) }
    }
}
