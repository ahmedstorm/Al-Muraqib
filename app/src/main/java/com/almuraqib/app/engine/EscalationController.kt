package com.almuraqib.app.engine

import com.almuraqib.app.data.AppPreferences
import com.almuraqib.app.data.EscalationTier

class EscalationController(private val prefs: AppPreferences) {

    private val recentTriggerTimestamps = ArrayDeque<Long>()

    @Synchronized
    fun canTrigger(nowMs: Long = System.currentTimeMillis()): Boolean {
        val last = prefs.lastInterventionMs
        if (last <= 0L || last > nowMs) return true
        val cooldownMs = prefs.cooldownSeconds * 1000L
        return (nowMs - last) >= cooldownMs
    }

    @Synchronized
    fun peekNextTier(nowMs: Long = System.currentTimeMillis()): EscalationTier {
        pruneOld(nowMs)
        val projectedCount = recentTriggerTimestamps.size + 1
        return when {
            projectedCount >= 4 -> EscalationTier.LOCK_NUDGE
            projectedCount >= 2 -> EscalationTier.REFLECTION_OVERLAY
            else -> EscalationTier.GENTLE_WARNING
        }
    }

    @Synchronized
    fun commitTrigger(nowMs: Long = System.currentTimeMillis()) {
        prefs.lastInterventionMs = nowMs
        pruneOld(nowMs)
        recentTriggerTimestamps.addLast(nowMs)
    }

    private fun pruneOld(nowMs: Long) {
        val cutoff = nowMs - ROLLING_WINDOW_MS
        while (recentTriggerTimestamps.isNotEmpty() && recentTriggerTimestamps.first() < cutoff) {
            recentTriggerTimestamps.removeFirst()
        }
    }

    companion object {
        private const val ROLLING_WINDOW_MS = 15L * 60L * 1000L
    }
}
