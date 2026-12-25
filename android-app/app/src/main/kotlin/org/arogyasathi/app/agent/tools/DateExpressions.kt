package org.arogyasathi.app.agent.tools

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Deterministic natural-language date parser for English, Telugu, and Tenglish.
 * Models pass raw date phrases here without doing date arithmetic themselves.
 */
object DateExpressions {

    const val DATE_EXAMPLES =
        "\"today\", \"tomorrow\", \"day after tomorrow\", \"friday\", \"next monday\", \"in 3 days\", \"28 Dec\", \"repu\", \"రేపు\", \"ఎల్లుండి\""

    private val WEEKDAYS_EN = mapOf(
        "monday" to DayOfWeek.MONDAY, "mon" to DayOfWeek.MONDAY,
        "tuesday" to DayOfWeek.TUESDAY, "tue" to DayOfWeek.TUESDAY, "tues" to DayOfWeek.TUESDAY,
        "wednesday" to DayOfWeek.WEDNESDAY, "wed" to DayOfWeek.WEDNESDAY,
        "thursday" to DayOfWeek.THURSDAY, "thu" to DayOfWeek.THURSDAY, "thur" to DayOfWeek.THURSDAY, "thurs" to DayOfWeek.THURSDAY,
        "friday" to DayOfWeek.FRIDAY, "fri" to DayOfWeek.FRIDAY,
        "saturday" to DayOfWeek.SATURDAY, "sat" to DayOfWeek.SATURDAY,
        "sunday" to DayOfWeek.SUNDAY, "sun" to DayOfWeek.SUNDAY,
    )

    private val WEEKDAYS_TE = mapOf(
        "సోమవారం" to DayOfWeek.MONDAY,
        "మంగళవారం" to DayOfWeek.TUESDAY,
        "బుధవారం" to DayOfWeek.WEDNESDAY,
        "గురువారం" to DayOfWeek.THURSDAY,
        "శుక్రవారం" to DayOfWeek.FRIDAY,
        "శనివారం" to DayOfWeek.SATURDAY,
        "ఆదివారం" to DayOfWeek.SUNDAY,
    )

    private val MONTHS = mapOf(
        "jan" to Month.JANUARY, "january" to Month.JANUARY,
        "feb" to Month.FEBRUARY, "february" to Month.FEBRUARY,
        "mar" to Month.MARCH, "march" to Month.MARCH,
        "apr" to Month.APRIL, "april" to Month.APRIL,
        "may" to Month.MAY,
        "jun" to Month.JUNE, "june" to Month.JUNE,
        "jul" to Month.JULY, "july" to Month.JULY,
        "aug" to Month.AUGUST, "august" to Month.AUGUST,
        "sep" to Month.SEPTEMBER, "sept" to Month.SEPTEMBER, "september" to Month.SEPTEMBER,
        "oct" to Month.OCTOBER, "october" to Month.OCTOBER,
        "nov" to Month.NOVEMBER, "november" to Month.NOVEMBER,
        "dec" to Month.DECEMBER, "december" to Month.DECEMBER,
    )

    private val MONTH_ALT = MONTHS.keys.sortedByDescending { it.length }.joinToString("|")
    private val WEEKDAY_ALT = WEEKDAYS_EN.keys.sortedByDescending { it.length }.joinToString("|")

    private val ISO_REGEX = Regex("""\b(\d{4})-(\d{1,2})-(\d{1,2})\b""")
    private val DMY_REGEX = Regex("""\b(\d{1,2})[/-](\d{1,2})(?:[/-](\d{2,4}))?\b""")
    private val DAY_MONTH_REGEX = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\s+($MONTH_ALT)(?:\s+(\d{4}))?\b""", RegexOption.IGNORE_CASE)
    private val MONTH_DAY_REGEX = Regex("""\b($MONTH_ALT)\s+(\d{1,2})(?:st|nd|rd|th)?(?:\s*,?\s*(\d{4}))?\b""", RegexOption.IGNORE_CASE)
    private val OFFSET_EN_REGEX = Regex("""\b(?:in|after)\s+(\d+|a|an|one)\s+(day|days|week|weeks|month|months)\b""", RegexOption.IGNORE_CASE)
    private val OFFSET_LATER_REGEX = Regex("""\b(\d+)\s+(day|days|week|weeks|month|months)\s+later\b""", RegexOption.IGNORE_CASE)
    private val OFFSET_TE_REGEX = Regex("""(\d+)\s*(రోజుల్లో|రోజుల\s*తర్వాత|వారాల్లో|వారాలలో)""")
    private val WEEKDAY_REGEX = Regex("""\b(?:(next|this|on)\s+)?($WEEKDAY_ALT)\b""", RegexOption.IGNORE_CASE)

    /**
     * Parses a standalone date expression relative to [today]. Returns null if unrecognized.
     */
    fun parseDate(raw: String, today: LocalDate): LocalDate? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase(Locale.ROOT)

        // 1. ISO date: 2026-12-28
        ISO_REGEX.find(text)?.let { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return@let
            val mo = m.groupValues[2].toIntOrNull() ?: return@let
            val d = m.groupValues[3].toIntOrNull() ?: return@let
            runCatching { LocalDate.of(y, mo, d) }.getOrNull()?.let { return it }
        }

        // 2. Relative Telugu / Tenglish / English keywords
        when {
            lower.contains("day after tomorrow") || lower.contains("ellundi") || text.contains("ఎల్లుండి") ->
                return today.plusDays(2)
            lower.contains("tomorrow") || lower.contains("tommorow") || lower.contains("tumoro") ||
                lower.contains("repu") || text.contains("రేపు") ->
                return today.plusDays(1)
            lower.contains("yesterday") || lower.contains("ninna") || text.contains("నిన్న") ->
                return today.minusDays(1)
            lower.contains("today") || lower.contains("ee roju") || lower.contains("eeroju") ||
                lower.contains("iroju") || text.contains("ఈరోజు") ->
                return today
            lower.contains("next week") || lower.contains("next wk") ->
                return today.plusWeeks(1)
            lower.contains("next month") ->
                return today.plusMonths(1)
        }

        // 3. Relative offsets ("in 3 days", "2 weeks later", "3 రోజుల్లో")
        (OFFSET_EN_REGEX.find(lower) ?: OFFSET_LATER_REGEX.find(lower))?.let { m ->
            val nRaw = m.groupValues[1].lowercase(Locale.ROOT)
            val n = when (nRaw) {
                "a", "an", "one" -> 1L
                else -> nRaw.toLongOrNull() ?: return@let
            }
            val unit = m.groupValues[2].lowercase(Locale.ROOT)
            return when {
                unit.startsWith("day") -> today.plusDays(n)
                unit.startsWith("week") -> today.plusWeeks(n)
                unit.startsWith("month") -> today.plusMonths(n)
                else -> null
            }
        }
        OFFSET_TE_REGEX.find(text)?.let { m ->
            val n = m.groupValues[1].toLongOrNull() ?: return@let
            val unit = m.groupValues[2]
            return if (unit.contains("రోజు")) today.plusDays(n) else today.plusWeeks(n)
        }

        // 4. Day + month ("28 Dec", "Dec 28", "28 December 2026")
        DAY_MONTH_REGEX.find(lower)?.let { m ->
            val d = m.groupValues[1].toIntOrNull() ?: return@let
            val mo = MONTHS[m.groupValues[2].lowercase(Locale.ROOT)] ?: return@let
            val explicitYear = m.groupValues[3].toIntOrNull()
            return resolveMonthDay(mo, d, explicitYear, today)
        }
        MONTH_DAY_REGEX.find(lower)?.let { m ->
            val mo = MONTHS[m.groupValues[1].lowercase(Locale.ROOT)] ?: return@let
            val d = m.groupValues[2].toIntOrNull() ?: return@let
            val explicitYear = m.groupValues[3].toIntOrNull()
            return resolveMonthDay(mo, d, explicitYear, today)
        }

        // 5. Numeric DD/MM or DD-MM-YYYY (Indian day-first convention)
        DMY_REGEX.find(text)?.let { m ->
            val d = m.groupValues[1].toIntOrNull() ?: return@let
            val mo = m.groupValues[2].toIntOrNull() ?: return@let
            val yRaw = m.groupValues[3].toIntOrNull()
            val explicitYear = when {
                yRaw == null -> null
                yRaw < 100 -> 2000 + yRaw
                else -> yRaw
            }
            if (mo in 1..12) {
                resolveMonthDay(Month.of(mo), d, explicitYear, today)?.let { return it }
            }
        }

        // 6. Weekdays (EN & TE)
        WEEKDAYS_TE.entries.firstOrNull { text.contains(it.key) }?.let { (_, dow) ->
            return today.with(TemporalAdjusters.nextOrSame(dow))
        }
        WEEKDAY_REGEX.find(lower)?.let { m ->
            val qualifier = m.groupValues[1].lowercase(Locale.ROOT)
            val dow = WEEKDAYS_EN[m.groupValues[2].lowercase(Locale.ROOT)] ?: return@let
            return when (qualifier) {
                "next" -> today.with(TemporalAdjusters.next(dow))
                else -> today.with(TemporalAdjusters.nextOrSame(dow))
            }
        }

        return null
    }

    /**
     * Finds a date phrase inside a longer command/title, strips it cleanly, and returns
     * `(cleanedTitle, resolvedDate)`. Falls back to [today] if no date phrase is found.
     */
    fun extractDate(rawText: String, today: LocalDate): Pair<String, LocalDate> {
        var title = rawText
        val stripPatterns = listOf(
            ISO_REGEX,
            Regex("""\b(?:for\s+|on\s+)?day\s+after\s+tomorrow\b""", RegexOption.IGNORE_CASE),
            Regex("""\b(?:for\s+|on\s+)?(?:tomorrow|tommorow|tumoro|repu)\b""", RegexOption.IGNORE_CASE),
            Regex("""\b(?:for\s+|on\s+)?yesterday|ninna\b""", RegexOption.IGNORE_CASE),
            Regex("""\b(?:for\s+|on\s+)?(?:today|ee\s*roju|eeroju|iroju)\b""", RegexOption.IGNORE_CASE),
            Regex("""\b(?:for\s+)?next\s+(?:week|wk|month)\b""", RegexOption.IGNORE_CASE),
            OFFSET_EN_REGEX,
            OFFSET_LATER_REGEX,
            OFFSET_TE_REGEX,
            DAY_MONTH_REGEX,
            MONTH_DAY_REGEX,
            DMY_REGEX,
            WEEKDAY_REGEX,
        )

        val teluguTokens = listOf("ఎల్లుండి", "రేపు", "నిన్న", "ఈరోజు") + WEEKDAYS_TE.keys

        var resolved: LocalDate? = null

        for (token in teluguTokens) {
            if (title.contains(token)) {
                resolved = parseDate(token, today)
                if (resolved != null) {
                    title = title.replace(token, "")
                    break
                }
            }
        }

        if (resolved == null) {
            for (pattern in stripPatterns) {
                val match = pattern.find(title) ?: continue
                val candidate = parseDate(match.value, today) ?: continue
                resolved = candidate
                title = title.removeRange(match.range)
                break
            }
        }

        val cleaned = title
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trimEnd(',', '-', ' ')
            .trim()
        return cleaned to (resolved ?: today)
    }

    private fun resolveMonthDay(month: Month, day: Int, explicitYear: Int?, today: LocalDate): LocalDate? {
        if (explicitYear != null) {
            return runCatching { LocalDate.of(explicitYear, month, day) }.getOrNull()
        }
        val thisYear = runCatching { LocalDate.of(today.year, month, day) }.getOrNull() ?: return null
        // Roll forward to next year if the day already passed more than 30 days ago.
        return if (thisYear.isBefore(today.minusDays(30))) {
            runCatching { LocalDate.of(today.year + 1, month, day) }.getOrNull() ?: thisYear
        } else {
            thisYear
        }
    }
}
