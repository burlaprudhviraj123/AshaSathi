package org.arogyasathi.app.agent

import org.json.JSONObject
import java.io.InputStream
import java.util.Locale
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Tiny, zero-dependency, zero-hallucination TF-IDF + char n-gram linear intent classifier.
 *
 * Loaded from `assets/models/intent_model_en_te.json` (~108 KB disk, < 1 MB RAM, < 0.5 ms inference).
 * Predicts strictly over a closed set of ASHA tool intents and rejects low-confidence or
 * `OUT_OF_SCOPE` inputs so it never hallucinates actions.
 */
class DistilledIntentClassifier(
    private val intents: List<String>,
    private val vocabIndex: Map<String, Int>,
    private val idf: FloatArray,
    private val biases: FloatArray,
    private val sparseWeights: Array<List<Pair<Int, Float>>>,
    val confidenceThreshold: Float,
    val heldOutAccuracy: Float,
    val wordWeight: Float = DEFAULT_WORD_WEIGHT,
    val bigramWeight: Float = DEFAULT_BIGRAM_WEIGHT,
    val charWeight: Float = DEFAULT_CHAR_WEIGHT,
) : NluEngine {

    data class Prediction(val intent: String, val confidence: Float)

    override fun analyze(rawText: String): NluOutput? {
        val vec = vectorize(rawText)
        if (vec.isEmpty()) return null
        val probs = predictProbs(vec)
        var bestC = 0
        for (c in 1 until probs.size) {
            if (probs[c] > probs[bestC]) bestC = c
        }
        val bestIntent = intents[bestC]
        val bestProb = probs[bestC]
        val refusalReason = when (bestIntent) {
            "REFUSE_MEDICAL_ADVICE" -> RefusalReason.MEDICAL_ADVICE
            "REFUSE_UNRELATED", OUT_OF_SCOPE -> RefusalReason.UNRELATED
            else -> null
        }
        return NluOutput(
            intent = bestIntent,
            confidence = bestProb,
            slots = emptyMap(),
            refusalReason = refusalReason,
            source = "distilled-linear",
        )
    }

    fun predict(rawText: String): Prediction? {
        val out = analyze(rawText) ?: return null
        if (out.refusalReason != null || out.confidence < confidenceThreshold) {
            return null
        }
        return Prediction(out.intent, out.confidence)
    }

    private fun predictProbs(vec: Map<Int, Float>): FloatArray {
        val logits = FloatArray(intents.size) { c ->
            var sum = biases[c]
            val row = sparseWeights[c]
            for (k in row.indices) {
                val (idx, weight) = row[k]
                val v = vec[idx]
                if (v != null) sum += weight * v
            }
            sum
        }
        return softmax(logits)
    }

    private fun extractFeatures(rawText: String): Map<String, Float> {
        val clean = rawText
            .lowercase(Locale.ROOT)
            .replace("?", "")
            .replace("!", "")
            .replace(".", "")
            .trim()
            .replace(Regex("""\s+"""), " ")
        if (clean.isEmpty()) return emptyMap()

        val feats = HashMap<String, Float>()
        val words = clean.split(' ')
        for (w in words) {
            val key = "w:$w"
            feats[key] = (feats[key] ?: 0f) + wordWeight
        }
        for (i in 0 until words.size - 1) {
            val key = "b:${words[i]}_${words[i + 1]}"
            feats[key] = (feats[key] ?: 0f) + bigramWeight
        }
        val padded = "^$clean$"
        for (n in 3..4) {
            if (padded.length >= n) {
                for (i in 0..padded.length - n) {
                    val gram = padded.substring(i, i + n)
                    if (gram.trim().length >= 2) {
                        val key = "c:$gram"
                        feats[key] = (feats[key] ?: 0f) + charWeight
                    }
                }
            }
        }
        return feats
    }

    private fun vectorize(rawText: String): Map<Int, Float> {
        val feats = extractFeatures(rawText)
        val vec = HashMap<Int, Float>()
        var sumSq = 0.0
        for ((f, value) in feats) {
            val idx = vocabIndex[f] ?: continue
            val weighted = value * idf[idx]
            vec[idx] = weighted
            sumSq += weighted * weighted
        }
        if (sumSq > 0.0) {
            val norm = sqrt(sumSq).toFloat()
            val keys = vec.keys.toList()
            for (k in keys) {
                vec[k] = vec[k]!! / norm
            }
        }
        return vec
    }

    private fun softmax(logits: FloatArray): FloatArray {
        var maxLogit = logits[0]
        for (i in 1 until logits.size) if (logits[i] > maxLogit) maxLogit = logits[i]
        val exps = FloatArray(logits.size)
        var sum = 0.0
        for (i in logits.indices) {
            val e = exp((logits[i] - maxLogit).toDouble()).toFloat()
            exps[i] = e
            sum += e
        }
        val denom = sum.toFloat().coerceAtLeast(1e-8f)
        for (i in exps.indices) exps[i] /= denom
        return exps
    }

    companion object {
        const val OUT_OF_SCOPE = "OUT_OF_SCOPE"
        const val ASSET_PATH = "models/intent_model_en_te.json"
        const val DEFAULT_WORD_WEIGHT = 1.6f
        const val DEFAULT_BIGRAM_WEIGHT = 1.1f
        const val DEFAULT_CHAR_WEIGHT = 0.25f

        fun fromStream(inputStream: InputStream): DistilledIntentClassifier {
            val text = inputStream.bufferedReader(Charsets.UTF_8).readText()
            return fromJson(text)
        }

        fun fromJson(rawJson: String): DistilledIntentClassifier {
            val root = JSONObject(rawJson)
            val intentsArr = root.getJSONArray("intents")
            val intents = List(intentsArr.length()) { intentsArr.getString(it) }

            val vocabArr = root.getJSONArray("vocab")
            val vocabIndex = HashMap<String, Int>(vocabArr.length())
            for (i in 0 until vocabArr.length()) {
                vocabIndex[vocabArr.getString(i)] = i
            }

            val idfArr = root.getJSONArray("idf")
            val idf = FloatArray(idfArr.length()) { idfArr.getDouble(it).toFloat() }

            val biasArr = root.getJSONArray("biases")
            val biases = FloatArray(biasArr.length()) { biasArr.getDouble(it).toFloat() }

            val weightsArr = root.getJSONArray("sparseWeights")
            val sparseWeights = Array(weightsArr.length()) { c ->
                val rowArr = weightsArr.getJSONArray(c)
                List(rowArr.length()) { k ->
                    val pair = rowArr.getJSONArray(k)
                    pair.getInt(0) to pair.getDouble(1).toFloat()
                }
            }
            val fw = root.optJSONObject("featureWeights")

            return DistilledIntentClassifier(
                intents = intents,
                vocabIndex = vocabIndex,
                idf = idf,
                biases = biases,
                sparseWeights = sparseWeights,
                confidenceThreshold = root.optDouble("confidenceThreshold", 0.50).toFloat(),
                heldOutAccuracy = root.optDouble("heldOutAccuracy", 0.0).toFloat(),
                wordWeight = fw?.optDouble("word", DEFAULT_WORD_WEIGHT.toDouble())?.toFloat() ?: DEFAULT_WORD_WEIGHT,
                bigramWeight = fw?.optDouble("bigram", DEFAULT_BIGRAM_WEIGHT.toDouble())?.toFloat() ?: DEFAULT_BIGRAM_WEIGHT,
                charWeight = fw?.optDouble("char", DEFAULT_CHAR_WEIGHT.toDouble())?.toFloat() ?: DEFAULT_CHAR_WEIGHT,
            )
        }
    }
}
