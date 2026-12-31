package com.almuraqib.app.data

import android.content.Context
import com.google.gson.Gson

class VersesRepository(private val context: Context) {

    private data class VersesPayload(val verses: List<QuranVerse>)

    private val cachedVerses: List<QuranVerse> by lazy { loadVerses() }

    private fun loadVerses(): List<QuranVerse> {
        return runCatching {
            val json = context.assets.open("verses.json").bufferedReader().use { it.readText() }
            Gson().fromJson(json, VersesPayload::class.java)?.verses.orEmpty()
        }.getOrDefault(emptyList()).ifEmpty {
            listOf(
                QuranVerse(
                    id = "fallback_alaq_14",
                    category = IntentCategory.EXPLICIT_ARABIC.name,
                    tier = 1,
                    arabic = "أَلَمْ يَعْلَم بِأَنَّ اللَّهَ يَرَىٰ",
                    reference = "سورة العلق (آية 14)",
                    reflectionPrompt = "قف لحظة وارجع لما ينفعك."
                )
            )
        }
    }

    fun selectVerse(category: IntentCategory, tier: EscalationTier): QuranVerse {
        val exact = cachedVerses.filter { it.category == category.name && it.tier == tier.level }
        if (exact.isNotEmpty()) return exact.random()
        val byCategory = cachedVerses.filter { it.category == category.name }
        if (byCategory.isNotEmpty()) return byCategory.random()
        return cachedVerses.random()
    }
}
