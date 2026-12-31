package com.almuraqib.app.engine

import android.content.Context
import com.almuraqib.app.data.ClassificationResult
import com.almuraqib.app.data.DebugLogger
import com.almuraqib.app.data.IntentCategory
import com.almuraqib.app.data.Sensitivity
import com.google.gson.Gson

class LexiconClassifier(context: Context) {

    private data class CategoryRule(
        val terms: List<String> = emptyList(),
        val patterns: List<String> = emptyList(),
        val ngramRoots: List<String> = emptyList(),
        val weight: Double = 0.85
    )

    private data class LexiconPayload(
        val categories: Map<String, CategoryRule> = emptyMap(),
        val benignContextTerms: List<String> = emptyList()
    )

    private data class CompiledCategory(
        val category: IntentCategory,
        val singleTerms: Set<String>,
        val phraseTerms: List<String>,
        val regexes: List<Regex>,
        val ngramRoots: Set<String>,
        val weight: Double
    )

    private val compiledCategories: List<CompiledCategory>
    private val benignSingleTerms: Set<String>
    private val benignPhraseTerms: List<String>

    init {
        val payload = try {
            val json = context.assets.open("lexicon_rules.json").bufferedReader().use { it.readText() }
            Gson().fromJson(json, LexiconPayload::class.java)
                ?: throw IllegalStateException("Gson returned null for lexicon_rules.json")
        } catch (t: Throwable) {
            DebugLogger.e("Classifier", "Failed to load lexicon_rules.json, using built-in fallback", t)
            buildFallbackPayload()
        }

        val built = payload.categories.mapNotNull { (key, rule) ->
            val category = runCatching { IntentCategory.valueOf(key) }.getOrNull() ?: return@mapNotNull null
            val normTerms = rule.terms.map { TextNormalizer.normalize(it) }.filter { it.isNotEmpty() }
            val singles = normTerms.filter { !it.contains(' ') }.toSet()
            val phrases = normTerms.filter { it.contains(' ') }.distinct()
            val regexes = rule.patterns.mapNotNull { pattern ->
                runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }
                    .onFailure { DebugLogger.w("Classifier", "Invalid regex skipped: $pattern", it) }
                    .getOrNull()
            }
            CompiledCategory(
                category = category,
                singleTerms = singles,
                phraseTerms = phrases,
                regexes = regexes,
                ngramRoots = rule.ngramRoots.map { TextNormalizer.normalize(it) }.filter { it.length >= 3 }.toSet(),
                weight = rule.weight
            )
        }

        compiledCategories = if (built.isNotEmpty()) built else {
            DebugLogger.w("Classifier", "Compiled categories empty, forcing emergency rules")
            listOf(
                CompiledCategory(
                    category = IntentCategory.EXPLICIT_ARABIC,
                    singleTerms = setOf("جنس", "سكس", "اباحيه", "اباحي", "بورن", "porn", "sex", "xxx", "nsfw"),
                    phraseTerms = emptyList(),
                    regexes = emptyList(),
                    ngramRoots = setOf("اباح", "بورن", "porn"),
                    weight = 0.96
                )
            )
        }

        val normBenign = payload.benignContextTerms.map { TextNormalizer.normalize(it) }.filter { it.isNotEmpty() }
        benignSingleTerms = normBenign.filter { !it.contains(' ') }.toSet()
        benignPhraseTerms = normBenign.filter { it.contains(' ') }.distinct()

        lastSummary = "cats=${compiledCategories.size}, singles=${compiledCategories.sumOf { it.singleTerms.size }}, phrases=${compiledCategories.sumOf { it.phraseTerms.size }}, regexes=${compiledCategories.sumOf { it.regexes.size }}, benign=${benignSingleTerms.size + benignPhraseTerms.size}"
        DebugLogger.i("Classifier", "Initialized OK: $lastSummary")
    }

    private fun buildFallbackPayload(): LexiconPayload {
        return LexiconPayload(
            categories = mapOf(
                IntentCategory.EXPLICIT_ARABIC.name to CategoryRule(
                    terms = listOf("جنس", "جنسي", "جنسية", "سكس", "إباحي", "إباحية", "اباحية", "اباحيه", "بورن", "نيك", "تعري"),
                    ngramRoots = listOf("اباح", "بورن"),
                    weight = 0.96
                ),
                IntentCategory.EXPLICIT_ENGLISH.name to CategoryRule(
                    terms = listOf("porn", "pornhub", "xvideos", "xnxx", "sex", "xxx", "nsfw", "nude", "hentai"),
                    ngramRoots = listOf("porn", "nsfw", "hent"),
                    weight = 0.94
                )
            )
        )
    }

    fun classify(rawText: String, sensitivity: Sensitivity): ClassificationResult {
        if (rawText.isBlank()) {
            return ClassificationResult(false, null, 0.0, false, 0.0)
        }

        val rawLower = rawText.lowercase()
        val normalized = TextNormalizer.normalize(rawText)
        val arabizi = TextNormalizer.normalizeArabizi(rawText)
        val combined = "$normalized $arabizi"
        val tokens = combined.split(' ').filter { it.isNotEmpty() }.toHashSet()
        val charGrams = buildCharNGrams(combined, 4)

        var bestCategory: IntentCategory? = null
        var bestStageOneScore = 0.0
        var stageOneMatched = false

        for (compiled in compiledCategories) {
            var hitScore = 0.0

            val singleHit = compiled.singleTerms.any { tokens.contains(it) }
            val phraseHit = if (!singleHit) compiled.phraseTerms.any { combined.contains(it) } else false
            if (singleHit || phraseHit) {
                hitScore = maxOf(hitScore, compiled.weight)
            }

            if (hitScore < 1.0) {
                val regexHit = compiled.regexes.any {
                    it.containsMatchIn(rawLower) || it.containsMatchIn(normalized) || it.containsMatchIn(arabizi)
                }
                if (regexHit) {
                    hitScore = maxOf(hitScore, (compiled.weight + 0.12).coerceAtMost(1.0))
                }
            }

            if (hitScore < compiled.weight) {
                val ngramHits = compiled.ngramRoots.count { root ->
                    charGrams.contains(root) || combined.contains(root)
                }
                if (ngramHits > 0) {
                    val ngramScore = (0.38 + 0.18 * ngramHits).coerceAtMost(0.88) * compiled.weight
                    hitScore = maxOf(hitScore, ngramScore)
                }
            }

            if (hitScore > bestStageOneScore) {
                bestStageOneScore = hitScore
                bestCategory = compiled.category
                stageOneMatched = hitScore >= 0.35
            }
        }

        if (!stageOneMatched || bestCategory == null) {
            return ClassificationResult(false, null, bestStageOneScore, false, 0.0)
        }

        val benignSingleHits = benignSingleTerms.count { tokens.contains(it) }
        val benignPhraseHits = benignPhraseTerms.count { normalized.contains(it) }
        val totalBenign = benignSingleHits + benignPhraseHits
        val benignOffset = (totalBenign * 0.25).coerceAtMost(0.60)
        val finalScore = (bestStageOneScore - benignOffset).coerceIn(0.0, 1.0)
        val triggered = finalScore >= sensitivity.threshold

        DebugLogger.i(
            "Classifier",
            "Stage1 hit cat=${bestCategory.name} s1=${"%.2f".format(bestStageOneScore)} benignOffset=${"%.2f".format(benignOffset)} final=${"%.2f".format(finalScore)} thr=${sensitivity.threshold} triggered=$triggered"
        )

        return ClassificationResult(
            triggered = triggered,
            category = if (triggered) bestCategory else null,
            score = finalScore,
            stageOneMatched = true,
            benignOffsetApplied = benignOffset
        )
    }

    private fun buildCharNGrams(text: String, n: Int): Set<String> {
        val compact = text.replace(" ", "")
        if (compact.length < n) return emptySet()
        val grams = HashSet<String>(compact.length)
        for (i in 0..compact.length - n) {
            grams.add(compact.substring(i, i + n))
        }
        return grams
    }

    companion object {
        @Volatile
        var lastSummary: String = "لم يتم التهيئة بعد"
    }
}
