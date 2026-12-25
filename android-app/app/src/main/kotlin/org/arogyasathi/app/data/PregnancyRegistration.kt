package org.arogyasathi.app.data

import android.content.ContentValues
import android.content.Context
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

enum class PregnancyStep {
    WOMAN_NAME,
    HUSBAND_NAME,
    AADHAAR,
    LMP_DATE,
}

data class PregnancyDraft(
    val step: PregnancyStep = PregnancyStep.WOMAN_NAME,
    val womanName: String = "",
    val husbandName: String = "",
    val aadhaarLast4: String = "",
    val lmpDate: LocalDate? = null,
)

data class PregnancyStepOutcome(
    val nextDraft: PregnancyDraft?,
    val prompt: String,
    val completedMemberId: String? = null,
    val eddDate: LocalDate? = null,
)

/**
 * Multi-turn English + Telugu voice workflow for registering a newly pregnant beneficiary:
 *   1. Woman's name
 *   2. Husband's name
 *   3. 12-digit Aadhaar number (validated, only last 4 digits stored in relation/display for privacy)
 *   4. Last Menstrual Period (LMP) date -> automatically calculates EDD = LMP + 280 days (ANC-1.1)
 */
object PregnancyRegistrationFlow {

    private val triggerRegex = Regex(
        """\b(?:register|new|add)\s+(?:a\s+)?(?:pregnant|pregnancy|anc)\b|\bpregnant\s+woman\b|\bpregnancy\s+registration\b|గర్భిణీ?\s*నమోదు|కొత్త\s*గర్భిణీ?|గర్భవతి\s*నమోదు|ప్రెగ్నెంట్""",
        RegexOption.IGNORE_CASE,
    )

    private val cancelWords = setOf("cancel", "stop", "exit", "nevermind", "రద్దు", "ఆపు")
    private val skipWords = setOf("skip", "later", "no", "none", "దాటవేయి", "తర్వాత", "వద్దు")

    private val numericDatePatterns = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("d-M-yyyy", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("d/M/yyyy", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("d M yyyy", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH),
    )

    fun isTrigger(text: String): Boolean = triggerRegex.containsMatchIn(text.trim())

    fun start(isTelugu: Boolean): PregnancyStepOutcome = PregnancyStepOutcome(
        nextDraft = PregnancyDraft(step = PregnancyStep.WOMAN_NAME),
        prompt = if (isTelugu) {
            "గర్భిణీ నమోదు ప్రారంభిస్తున్నాను. గర్భిణీ పేరు ఏమిటి?"
        } else {
            "Starting pregnancy registration. What is the pregnant woman's name?"
        },
    )

    fun advance(
        context: Context,
        draft: PregnancyDraft,
        input: String,
        ashaId: String,
        village: String,
        isTelugu: Boolean,
    ): PregnancyStepOutcome {
        val clean = input.trim()
        val lower = clean.lowercase(Locale.ROOT)
        if (lower in cancelWords) {
            return PregnancyStepOutcome(
                nextDraft = null,
                prompt = if (isTelugu) "సరే, గర్భిణీ నమోదు రద్దు చేశాను." else "Okay, cancelled pregnancy registration.",
            )
        }

        return when (draft.step) {
            PregnancyStep.WOMAN_NAME -> {
                if (clean.length < 2) {
                    PregnancyStepOutcome(
                        nextDraft = draft,
                        prompt = if (isTelugu) "దయచేసి గర్భిణీ పేరు స్పష్టంగా చెప్పండి." else "Please say the pregnant woman's full name.",
                    )
                } else {
                    val englishName = toEnglishName(clean)
                    PregnancyStepOutcome(
                        nextDraft = draft.copy(step = PregnancyStep.HUSBAND_NAME, womanName = englishName),
                        prompt = if (isTelugu) {
                            "$clean గారి భర్త పేరు ఏమిటి?"
                        } else {
                            "Got $englishName. What is her husband's name?"
                        },
                    )
                }
            }

            PregnancyStep.HUSBAND_NAME -> {
                if (clean.length < 2) {
                    PregnancyStepOutcome(
                        nextDraft = draft,
                        prompt = if (isTelugu) "దయచేసి భర్త పేరు స్పష్టంగా చెప్పండి." else "Please say her husband's name.",
                    )
                } else {
                    val englishHusband = toEnglishName(clean)
                    PregnancyStepOutcome(
                        nextDraft = draft.copy(step = PregnancyStep.AADHAAR, husbandName = englishHusband),
                        prompt = if (isTelugu) {
                            "ఆమె 12 అంకెల ఆధార్ నంబర్ చెప్పండి (లేదా దాటవేయడానికి 'దాటవేయి' అని చెప్పండి)."
                        } else {
                            "What is her 12-digit Aadhaar number? (Or say skip.)"
                        },
                    )
                }
            }

            PregnancyStep.AADHAAR -> {
                if (lower in skipWords) {
                    return PregnancyStepOutcome(
                        nextDraft = draft.copy(step = PregnancyStep.LMP_DATE, aadhaarLast4 = ""),
                        prompt = if (isTelugu) {
                            "సరే, ఆధార్ దాటవేశాను. చివరి రుతుస్రావం తేదీ (LMP) చెప్పండి?"
                        } else {
                            "Okay, skipped Aadhaar. What was her Last Menstrual Period (LMP) date?"
                        },
                    )
                }
                val normalized = spokenWordsToDigits(clean)
                val digits = normalized.filter { it.isDigit() }
                if (digits.length != 12) {
                    PregnancyStepOutcome(
                        nextDraft = draft,
                        prompt = if (isTelugu) {
                            "ఆధార్ నంబర్ 12 అంకెలు ఉండాలి (${digits.length} అంకెలు మాత్రమే వచ్చాయి). మళ్ళీ చెప్పండి లేదా 'దాటవేయి' అనండి."
                        } else {
                            "Aadhaar must be 12 digits (got ${digits.length}). Please repeat it or say skip."
                        },
                    )
                } else {
                    val last4 = digits.takeLast(4)
                    PregnancyStepOutcome(
                        nextDraft = draft.copy(step = PregnancyStep.LMP_DATE, aadhaarLast4 = last4),
                        prompt = if (isTelugu) {
                            "ఆధార్ ****$last4 సేవ్ చేశాను. చివరి రుతుస్రావం తేదీ (LMP) చెప్పండి?"
                        } else {
                            "Saved Aadhaar ending in $last4. What was her Last Menstrual Period (LMP) date?"
                        },
                    )
                }
            }

            PregnancyStep.LMP_DATE -> {
                val parsedLmp = parseLmpDate(clean)
                if (parsedLmp == null || parsedLmp.isAfter(LocalDate.now())) {
                    return PregnancyStepOutcome(
                        nextDraft = draft,
                        prompt = if (isTelugu) {
                            "చివరి రుతుస్రావం తేదీ (LMP) అర్థం కాలేదు. ఉదాహరణకు 'పదిహేను ఆగస్టు 2026', '15 August', లేదా 'రెండు నెలల క్రితం' అని చెప్పండి."
                        } else {
                            "I didn't catch a valid past LMP date. Try saying 15 August 2026, August 15, 15/08/2026, or 2 months ago."
                        },
                    )
                }
                val edd = parsedLmp.plusDays(280) // MoHFW ANC-1.1 rule
                val memberId = saveMember(context, draft.copy(lmpDate = parsedLmp), edd, ashaId, village)
                val msg = if (isTelugu) {
                    "${draft.womanName} (భర్త: ${draft.husbandName}) గర్భిణీ నమోదు పూర్తయింది. LMP: $parsedLmp, ప్రసవ తేదీ (EDD): $edd."
                } else {
                    "Registered ${draft.womanName} (husband: ${draft.husbandName}). LMP: $parsedLmp, calculated EDD: $edd."
                }
                PregnancyStepOutcome(
                    nextDraft = null,
                    prompt = msg,
                    completedMemberId = memberId,
                    eddDate = edd,
                )
            }
        }
    }

    private val singleDigitWords: Map<String, String> = mapOf(
        // English
        "zero" to "0", "oh" to "0", "one" to "1", "two" to "2", "to" to "2", "too" to "2",
        "three" to "3", "four" to "4", "for" to "4", "five" to "5", "six" to "6",
        "seven" to "7", "eight" to "8", "ate" to "8", "nine" to "9",
        // Telugu script
        "సున్నా" to "0", "సున్న" to "0", "ఒకటి" to "1", "ఒక" to "1", "రెండు" to "2",
        "మూడు" to "3", "నాలుగు" to "4", "ఐదు" to "5", "ఆరు" to "6", "ఏడు" to "7",
        "ఎనిమిది" to "8", "తొమ్మిది" to "9",
        // Tenglish
        "sunna" to "0", "okati" to "1", "rendu" to "2", "moodu" to "3", "nalugu" to "4",
        "naalugu" to "4", "aidu" to "5", "aaru" to "6", "edu" to "7", "enimidi" to "8",
        "thommidi" to "9", "thommidhi" to "9", "tommidi" to "9",
    )

    private val teluguMonths: Map<String, String> = mapOf(
        "జనవరీ" to "January", "జనవరి" to "January",
        "ఫిబ్రవరి" to "February", "ఫెబ్రవరి" to "February", "ఫిబ్రవరీ" to "February",
        "మార్చి" to "March", "మార్చ్" to "March", "మార్చు" to "March",
        "ఏప్రిల్" to "April", "ఏప్రిలు" to "April", "ఎప్రిల్" to "April",
        "మే" to "May",
        "జూన్" to "June", "జూను" to "June",
        "జూలై" to "July", "జులై" to "July", "జూలై" to "July",
        "ఆగస్టు" to "August", "ఆగస్ట్" to "August", "ఆగష్టు" to "August", "ఆగష్ట్" to "August", "అగస్టు" to "August",
        "సెప్టెంబర్" to "September", "సెప్టెంబరు" to "September", "సెప్టెమ్బర్" to "September",
        "అక్టోబర్" to "October", "అక్టోబరు" to "October",
        "నవంబర్" to "November", "నవంబరు" to "November",
        "డిసెంబర్" to "December", "డిసెంబరు" to "December",
    )

    private val enMonthNumbers: Map<String, Int> = mapOf(
        "jan" to 1, "january" to 1,
        "feb" to 2, "february" to 2,
        "mar" to 3, "march" to 3,
        "apr" to 4, "april" to 4,
        "may" to 5,
        "jun" to 6, "june" to 6,
        "jul" to 7, "july" to 7,
        "aug" to 8, "august" to 8,
        "sep" to 9, "sept" to 9, "september" to 9,
        "oct" to 10, "october" to 10,
        "nov" to 11, "november" to 11,
        "dec" to 12, "december" to 12,
    )

    private val lmpCompoundNumbers: List<Pair<String, String>> = listOf(
        // Spoken years (English & Telugu)
        "రెండు వేల ఇరవై ఏడు" to "2027", "రెండు వేల ఇరవై ఆరు" to "2026", "రెండు వేల ఇరవై ఐదు" to "2025",
        "రెండు వేల ఇరవై నాలుగు" to "2024", "రెండు వేల ఇరవై" to "2020",
        "two thousand twenty seven" to "2027", "two thousand twenty six" to "2026",
        "two thousand twenty five" to "2025", "two thousand twenty four" to "2024",
        "twenty twenty six" to "2026", "twenty twenty five" to "2025", "twenty twenty four" to "2024",
        // Telugu 10..31 (longest first so prefixes don't partially match)
        "ముప్పై ఒకటి" to "31", "ముప్ఫై ఒకటి" to "31", "ముప్పై" to "30", "ముప్ఫై" to "30",
        "ఇరవై తొమ్మిది" to "29", "ఇరవై ఎనిమిది" to "28", "ఇరవై ఏడు" to "27", "ఇరవై ఆరు" to "26",
        "ఇరవై ఐదు" to "25", "ఇరవై నాలుగు" to "24", "ఇరవై మూడు" to "23", "ఇరవై రెండు" to "22",
        "ఇరవై ఒకటి" to "21", "ఇరవై" to "20", "ఇరువై" to "20",
        "పంతొమ్మిది" to "19", "పద్దెనిమిది" to "18", "పధ్ధెనిమిది" to "18", "పదిహేడు" to "17",
        "పదహారు" to "16", "పదిహేను" to "15", "పద్నాలుగు" to "14", "పధ్నాలుగు" to "14",
        "పదమూడు" to "13", "పన్నెండు" to "12", "పదకొండు" to "11", "పది" to "10",
        // Tenglish 10..31
        "muppai okati" to "31", "muppai" to "30",
        "iravai thommidi" to "29", "iravai enimidi" to "28", "iravai edu" to "27", "iravai aaru" to "26",
        "iravai aidu" to "25", "iravai nalugu" to "24", "iravai moodu" to "23", "iravai rendu" to "22",
        "iravai okati" to "21", "iravai" to "20",
        "panthommidi" to "19", "paddenimidi" to "18", "padihedu" to "17", "padaharu" to "16",
        "padihenu" to "15", "padnalugu" to "14", "padamoodu" to "13", "pannendu" to "12",
        "padakondu" to "11", "padi" to "10",
        // English 10..31 + ordinals
        "thirty first" to "31", "thirty one" to "31", "thirtieth" to "30", "thirty" to "30",
        "twenty ninth" to "29", "twenty nine" to "29", "twenty eighth" to "28", "twenty eight" to "28",
        "twenty seventh" to "27", "twenty seven" to "27", "twenty sixth" to "26", "twenty six" to "26",
        "twenty fifth" to "25", "twenty five" to "25", "twenty fourth" to "24", "twenty four" to "24",
        "twenty third" to "23", "twenty three" to "23", "twenty second" to "22", "twenty two" to "22",
        "twenty first" to "21", "twenty one" to "21", "twentieth" to "20", "twenty" to "20",
        "nineteenth" to "19", "nineteen" to "19", "eighteenth" to "18", "eighteen" to "18",
        "seventeenth" to "17", "seventeen" to "17", "sixteenth" to "16", "sixteen" to "16",
        "fifteenth" to "15", "fifteen" to "15", "fourteenth" to "14", "fourteen" to "14",
        "thirteenth" to "13", "thirteen" to "13", "twelfth" to "12", "twelve" to "12",
        "eleventh" to "11", "eleven" to "11", "tenth" to "10", "ten" to "10",
        "ninth" to "9", "eighth" to "8", "seventh" to "7", "sixth" to "6",
        "fifth" to "5", "fourth" to "4", "third" to "3", "second" to "2", "first" to "1",
    )

    private val commonTeluguNames: Map<String, String> = mapOf(
        "లక్ష్మి" to "Lakshmi", "లక్ష్మీ" to "Lakshmi", "సునీత" to "Sunitha", "సునిత" to "Sunitha",
        "కవిత" to "Kavitha", "సరిత" to "Saritha", "అనిత" to "Anitha", "గీత" to "Geetha",
        "సీత" to "Seetha", "పద్మ" to "Padma", "రాణి" to "Rani", "దుర్గ" to "Durga",
        "భాగ్య" to "Bhagya", "అంజలి" to "Anjali", "భవాని" to "Bhavani", "జ్యోతి" to "Jyothi",
        "స్వాతి" to "Swathi", "దివ్య" to "Divya", "శ్రావణి" to "Sravani", "మౌనిక" to "Mounika",
        "కీర్తి" to "Keerthi", "రమ్య" to "Ramya", "హారిక" to "Harika", "అఖిల" to "Akhila",
        "రమేష్" to "Ramesh", "సురేష్" to "Suresh", "వెంకటేష్" to "Venkatesh", "మహేష్" to "Mahesh",
        "నరేష్" to "Naresh", "గణేష్" to "Ganesh", "దినేష్" to "Dinesh", "రాజేష్" to "Rajesh",
        "సతీష్" to "Satish", "హరీష్" to "Harish", "ప్రసాద్" to "Prasad", "రాజు" to "Raju",
        "శ్రీనివాస్" to "Srinivas", "నరసింహ" to "Narasimha", "కిరణ్" to "Kiran", "కృష్ణ" to "Krishna",
        "రామ" to "Rama", "రాము" to "Ramu", "శివ" to "Shiva", "సాయి" to "Sai",
        "రావు" to "Rao", "రెడ్డి" to "Reddy", "నాయుడు" to "Naidu", "శర్మ" to "Sharma",
        "కుమార్" to "Kumar", "దేవి" to "Devi", "బాయి" to "Bai", "యద్ల" to "Yedla",
        "రవి" to "Ravi", "మోహన్" to "Mohan", "విజయ్" to "Vijay", "విజయ" to "Vijaya",
        "అశోక్" to "Ashok", "ప్రవీణ్" to "Praveen", "నవీన్" to "Naveen", "చంద్ర" to "Chandra",
        "శేఖర్" to "Shekhar", "బాబూ" to "Babu", "బాబు" to "Babu", "అన్నపూర్ణ" to "Annapurna",
        "కళ్యాణి" to "Kalyani", "సౌమ్య" to "Sowmya", "సౌజన్య" to "Sowjanya", "ప్రియా" to "Priya",
        "ప్రియ" to "Priya", "రేణుక" to "Renuka", "సుజాత" to "Sujatha", "వసంత" to "Vasantha",
        "జానకి" to "Janaki", "భారతి" to "Bharathi", "సావిత్రి" to "Savitri", "పార్వతి" to "Parvathi",
        "శ్యామల" to "Shyamala", "ఉమ" to "Uma", "ఉష" to "Usha", "సుధ" to "Sudha",
    )

    private val teVowels: Map<Char, String> = mapOf(
        'అ' to "a", 'ఆ' to "aa", 'ఇ' to "i", 'ఈ' to "ee", 'ఉ' to "u", 'ఊ' to "oo",
        'ఋ' to "ru", 'ౠ' to "roo", 'ఎ' to "e", 'ఏ' to "e", 'ఐ' to "ai",
        'ఒ' to "o", 'ఓ' to "o", 'ఔ' to "au",
    )

    private val teMatras: Map<Char, String> = mapOf(
        'ా' to "a", 'ి' to "i", 'ీ' to "i", 'ు' to "u", 'ూ' to "oo",
        'ృ' to "ru", 'ౄ' to "roo", 'ె' to "e", 'ే' to "e", 'ై' to "ai",
        'ొ' to "o", 'ో' to "o", 'ౌ' to "au",
    )

    private val teConsonants: Map<Char, String> = mapOf(
        'క' to "k", 'ఖ' to "kh", 'గ' to "g", 'ఘ' to "gh", 'ఙ' to "ng",
        'చ' to "ch", 'ఛ' to "chh", 'జ' to "j", 'ఝ' to "jh", 'ఞ' to "ny",
        'ట' to "t", 'ఠ' to "th", 'డ' to "d", 'ఢ' to "dh", 'ణ' to "n",
        'త' to "t", 'థ' to "th", 'ద' to "d", 'ధ' to "dh", 'న' to "n",
        'ప' to "p", 'ఫ' to "ph", 'బ' to "b", 'భ' to "bh", 'మ' to "m",
        'య' to "y", 'ర' to "r", 'ఱ' to "r", 'ల' to "l", 'ళ' to "l", 'ఴ' to "zh",
        'వ' to "v", 'శ' to "sh", 'ష' to "sh", 'స' to "s", 'హ' to "h",
    )

    private fun toEnglishName(raw: String): String {
        val cleaned = raw.trim().replace(Regex("""\s+"""), " ")
        if (cleaned.none { it in '\u0C00'..'\u0C7F' }) {
            return cleaned.split(" ").joinToString(" ") { word ->
                word.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
            }
        }
        return cleaned.split(" ").joinToString(" ") { word ->
            commonTeluguNames[word]
                ?: transliterateTelugu(word).replaceFirstChar { it.titlecase(Locale.ROOT) }
        }
    }

    private fun transliterateTelugu(word: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < word.length) {
            val ch = word[i]
            when {
                ch in '\u0C66'..'\u0C6F' -> out.append((ch - '\u0C66' + '0'.code).toChar())
                teVowels.containsKey(ch) -> out.append(teVowels[ch])
                teConsonants.containsKey(ch) -> {
                    out.append(teConsonants[ch])
                    val next = word.getOrNull(i + 1)
                    when {
                        next == '్' -> i++ // virama suppresses inherent 'a'
                        next != null && teMatras.containsKey(next) -> {
                            out.append(teMatras[next])
                            i++
                        }
                        else -> out.append('a')
                    }
                }
                ch == 'ం' -> {
                    val next = word.getOrNull(i + 1)
                    out.append(if (next != null && next in "పఫబభమ") 'm' else 'n')
                }
                ch == 'ః' -> out.append('h')
                ch == '్' || teMatras.containsKey(ch) -> Unit
                else -> out.append(ch)
            }
            i++
        }
        return out.toString()
    }

    /**
     * Converts spoken English / Telugu / Tenglish number words (including "double five", "triple zero")
     * into digits so Sherpa-ONNX transcripts work reliably for Aadhaar numbers and dates.
     */
    private fun spokenWordsToDigits(raw: String): String {
        val tokens = raw.lowercase(Locale.ROOT)
            .replace(Regex("""[,.;:-]+"""), " ")
            .trim()
            .split(Regex("""\s+"""))
            .filter { it.isNotEmpty() }
        val out = StringBuilder()
        var i = 0
        while (i < tokens.size) {
            val tok = tokens[i]
            val repeat = when (tok) {
                "double" -> 2
                "triple" -> 3
                else -> 1
            }
            if (repeat > 1 && i + 1 < tokens.size) {
                val next = tokens[i + 1]
                val digit = singleDigitWords[next] ?: next.takeIf { it.length == 1 && it[0].isDigit() }
                if (digit != null) {
                    repeat(repeat) { out.append(digit) }
                    i += 2
                    continue
                }
            }
            val mapped = singleDigitWords[tok]
            if (mapped != null) {
                out.append(mapped)
            } else {
                out.append(tok)
            }
            out.append(' ')
            i++
        }
        return out.toString().trim()
    }

    private fun parseLmpDate(raw: String, today: LocalDate = LocalDate.now()): LocalDate? {
        // 1. Convert Telugu digits to ASCII and normalize punctuation/whitespace
        var s = buildString(raw.length) {
            for (ch in raw.trim()) {
                append(if (ch in '\u0C66'..'\u0C6F') (ch - '\u0C66' + '0'.code).toChar() else ch)
            }
        }
            .replace(",", " ")
            .replace("'", " ")
            .replace(Regex("""\s+"""), " ")
            .lowercase(Locale.ROOT)

        // 2. Replace Telugu month names with English equivalents
        for ((te, en) in teluguMonths) {
            s = s.replace(te, " ${en.lowercase(Locale.ROOT)} ")
        }

        // 3. Replace compound number words (years & 10..31 & ordinals) longest-first
        for ((phrase, digit) in lmpCompoundNumbers) {
            if (s.contains(phrase)) {
                s = s.replace(phrase, " $digit ")
            }
        }

        // 4. Convert remaining single-digit words while keeping word boundaries
        s = s.replace(Regex("""\s+"""), " ").trim()
            .split(" ")
            .joinToString(" ") { tok ->
                singleDigitWords[tok] ?: tok
            }

        // 5. Handle relative past offsets ("2 months ago", "రెండు నెలల క్రితం", "last month", etc.)
        Regex("""\b(\d+)\s*(?:months?|నెల(?:లు|ల|లకి)?)\s*(?:ago|back|క్రితం|క్రితమే|ముందు)""").find(s)?.let { m ->
            val n = m.groupValues[1].toLongOrNull()
            if (n != null && n in 1..12) return today.minusMonths(n)
        }
        Regex("""\b(?:a|one|ఒక)\s*(?:month|నెల)\s*(?:ago|back|క్రితం|ముందు)""").find(s)?.let {
            return today.minusMonths(1)
        }
        if (s.contains("last month") || s.contains("గత నెల") || s.contains("పోయిన నెల")) {
            return today.minusMonths(1)
        }
        Regex("""\b(\d+)\s*(?:weeks?|వార(?:ం|ాలు|ాల)?)\s*(?:ago|back|క్రితం|ముందు)""").find(s)?.let { m ->
            val n = m.groupValues[1].toLongOrNull()
            if (n != null && n in 1..52) return today.minusWeeks(n)
        }
        Regex("""\b(?:a|one|ఒక)\s*(?:week|వారం)\s*(?:ago|back|క్రితం|ముందు)""").find(s)?.let {
            return today.minusWeeks(1)
        }
        if (s.contains("last week") || s.contains("గత వారం") || s.contains("పోయిన వారం")) {
            return today.minusWeeks(1)
        }
        Regex("""\b(\d+)\s*(?:days?|రోజు(?:లు|ల)?)\s*(?:ago|back|క్రితం|ముందు)""").find(s)?.let { m ->
            val n = m.groupValues[1].toLongOrNull()
            if (n != null && n in 1..365) return today.minusDays(n)
        }
        if (s.contains("yesterday") || s.contains("ninna") || s.contains("నిన్న")) {
            return today.minusDays(1)
        }

        // 6. Strip filler words & ordinal suffixes (e.g. "15th of august" -> "15 august")
        val cleaned = s
            .replace(Regex("""\b(\d{1,2})(?:st|nd|rd|th)\b"""), "$1")
            .replace(Regex("""\b(?:of|on|the|date|lmp|was|it|is|on|in|from)\b"""), " ")
            .replace(Regex("""(?:తేదీన|తేదీ|తారీఖున|తారీఖు)"""), " ")
            .replace(Regex("""(?<=\d|\s)(?:వ|న)(?=\s|$)"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        val monthAlt = enMonthNumbers.keys.sortedByDescending { it.length }.joinToString("|")

        // 7. ISO YYYY-MM-DD / YYYY/MM/DD
        Regex("""\b(\d{4})[/-](\d{1,2})[/-](\d{1,2})\b""").find(cleaned)?.let { m ->
            val y = m.groupValues[1].toIntOrNull()
            val mo = m.groupValues[2].toIntOrNull()
            val d = m.groupValues[3].toIntOrNull()
            if (y != null && mo != null && d != null) {
                runCatching { LocalDate.of(y, mo, d) }.getOrNull()?.let { return it }
            }
        }

        // 8. YYYY Month DD ("2026 August 15")
        Regex("""\b(\d{4})\s+($monthAlt)\s+(\d{1,2})\b""").find(cleaned)?.let { m ->
            val y = m.groupValues[1].toIntOrNull()
            val mo = enMonthNumbers[m.groupValues[2]]
            val d = m.groupValues[3].toIntOrNull()
            if (y != null && mo != null && d != null) {
                runCatching { LocalDate.of(y, mo, d) }.getOrNull()?.let { return it }
            }
        }

        // 9. DD Month [YYYY] ("15 August 2026", "15 August")
        Regex("""\b(\d{1,2})\s+($monthAlt)(?:\s+(\d{2,4}))?\b""").find(cleaned)?.let { m ->
            val d = m.groupValues[1].toIntOrNull()
            val mo = enMonthNumbers[m.groupValues[2]]
            val yRaw = m.groupValues[3].toIntOrNull()
            if (d != null && mo != null) {
                resolvePastDate(mo, d, yRaw, today)?.let { return it }
            }
        }

        // 10. Month DD [YYYY] ("August 15 2026", "August 15")
        Regex("""\b($monthAlt)\s+(\d{1,2})(?:\s+(\d{2,4}))?\b""").find(cleaned)?.let { m ->
            val mo = enMonthNumbers[m.groupValues[1]]
            val d = m.groupValues[2].toIntOrNull()
            val yRaw = m.groupValues[3].toIntOrNull()
            if (d != null && mo != null) {
                resolvePastDate(mo, d, yRaw, today)?.let { return it }
            }
        }

        // 11. Numeric DD/MM[/YYYY] or DD-MM[-YYYY] or DD MM YYYY (Indian day-first order)
        Regex("""\b(\d{1,2})[/-](\d{1,2})(?:[/-](\d{2,4}))?\b""").find(cleaned)?.let { m ->
            val d = m.groupValues[1].toIntOrNull()
            val mo = m.groupValues[2].toIntOrNull()
            val yRaw = m.groupValues[3].toIntOrNull()
            if (d != null && mo != null && mo in 1..12) {
                resolvePastDate(mo, d, yRaw, today)?.let { return it }
            }
        }
        Regex("""\b(\d{1,2})\s+(\d{1,2})\s+(\d{2,4})\b""").find(cleaned)?.let { m ->
            val d = m.groupValues[1].toIntOrNull()
            val mo = m.groupValues[2].toIntOrNull()
            val yRaw = m.groupValues[3].toIntOrNull()
            if (d != null && mo != null && mo in 1..12) {
                resolvePastDate(mo, d, yRaw, today)?.let { return it }
            }
        }

        // 12. Fallback to strict numeric formatters
        for (fmt in numericDatePatterns) {
            runCatching { LocalDate.parse(cleaned, fmt) }.getOrNull()?.let { return it }
        }
        return null
    }

    private fun resolvePastDate(month: Int, day: Int, explicitYear: Int?, today: LocalDate): LocalDate? {
        if (explicitYear != null) {
            val year = if (explicitYear < 100) 2000 + explicitYear else explicitYear
            return runCatching { LocalDate.of(year, month, day) }.getOrNull()
        }
        // LMP is always in the past: if this year's month/day is in the future, use last year.
        val thisYear = runCatching { LocalDate.of(today.year, month, day) }.getOrNull() ?: return null
        return if (thisYear.isAfter(today)) {
            runCatching { LocalDate.of(today.year - 1, month, day) }.getOrNull()
        } else {
            thisYear
        }
    }

    private fun saveMember(
        context: Context,
        draft: PregnancyDraft,
        edd: LocalDate,
        ashaId: String,
        village: String,
    ): String {
        val memberId = "M-REG-${UUID.randomUUID().toString().take(8).uppercase(Locale.ROOT)}"
        val householdId = "HH-REG-${UUID.randomUUID().toString().take(6).uppercase(Locale.ROOT)}"
        val aadhaarNote = if (draft.aadhaarLast4.isNotBlank()) " · Aadhaar ****${draft.aadhaarLast4}" else ""
        val relationText = "W/o ${draft.husbandName}$aadhaarNote"

        val db = ArogyasathiDbHelper.getInstance(context.applicationContext).writableDatabase
        val cv = ContentValues().apply {
            put("member_id", memberId)
            put("household_id", householdId)
            put("village", village)
            put("asha_id", ashaId)
            put("name", draft.womanName)
            put("relation", relationText)
            put("sex", "F")
            put("dob", "")
            put("is_pregnant", 1)
            put("lmp_date", draft.lmpDate.toString())
            put("edd", edd.toString())
            put("anc_visit_dates", "")
            put("td_booster_eligible", 0)
            put("bilateral_pitting_oedema", 0)
        }
        db.insertWithOnConflict(ArogyasathiDbHelper.TABLE_MEMBERS, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        return memberId
    }
}
