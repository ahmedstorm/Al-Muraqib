package com.almuraqib.app.data

enum class IntentCategory(val labelAr: String) {
    PORNOGRAPHY_SITE("موقع إباحي"),
    EXPLICIT_ARABIC("ألفاظ جنسية / إباحية (فصحى)"),
    EXPLICIT_EGYPTIAN("ألفاظ جنسية / إباحية (مصري / فرانكو)"),
    EXPLICIT_ENGLISH("ألفاظ جنسية / إباحية (إنجليزي)")
}

enum class Sensitivity(val labelAr: String, val threshold: Double) {
    LOW("منخفضة (أقل تنبيهات)", 0.85),
    BALANCED("متوازنة (موصى بها)", 0.65),
    STRICT("مشددة (أقصى حماية)", 0.45)
}

enum class EscalationTier(val level: Int, val dismissDelaySec: Int) {
    GENTLE_WARNING(1, 2),
    REFLECTION_OVERLAY(2, 3),
    LOCK_NUDGE(3, 3)
}

data class QuranVerse(
    val id: String,
    val category: String,
    val tier: Int,
    val arabic: String,
    val reference: String,
    val reflectionPrompt: String
)

data class ClassificationResult(
    val triggered: Boolean,
    val category: IntentCategory?,
    val score: Double,
    val stageOneMatched: Boolean,
    val benignOffsetApplied: Double
)

data class MetricsSnapshot(
    val earlyExits: Int = 0,
    val reflectedDismisses: Int = 0,
    val totalInterventions: Int = 0,
    val sessionStabilityStartMs: Long = System.currentTimeMillis(),
    val bestStabilityMs: Long = 0L,
    val timeOfDayBuckets: MutableList<Int> = MutableList(24) { 0 }
)
