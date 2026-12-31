package com.almuraqib.app.data

import android.content.Context
import com.google.gson.Gson
import java.util.Calendar

class MetricsRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()

    @Synchronized
    fun getSnapshot(): MetricsSnapshot {
        val raw = prefs.getString(KEY_METRICS_JSON, null) ?: return MetricsSnapshot().also { save(it) }
        return runCatching {
            val parsed = gson.fromJson(raw, MetricsSnapshot::class.java)
            if (parsed.timeOfDayBuckets.size != 24) {
                parsed.copy(timeOfDayBuckets = MutableList(24) { idx ->
                    parsed.timeOfDayBuckets.getOrElse(idx) { 0 }
                })
            } else {
                parsed
            }
        }.getOrElse { MetricsSnapshot() }
    }

    @Synchronized
    fun recordInterventionTriggered() {
        val snap = getSnapshot()
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY).coerceIn(0, 23)
        val now = System.currentTimeMillis()
        val currentStability = (now - snap.sessionStabilityStartMs).coerceAtLeast(0L)
        val best = maxOf(snap.bestStabilityMs, currentStability)
        snap.timeOfDayBuckets[hour] = snap.timeOfDayBuckets[hour] + 1
        save(
            snap.copy(
                totalInterventions = snap.totalInterventions + 1,
                bestStabilityMs = best,
                sessionStabilityStartMs = now
            )
        )
    }

    @Synchronized
    fun recordEarlyExit() {
        val snap = getSnapshot()
        save(snap.copy(earlyExits = snap.earlyExits + 1))
    }

    @Synchronized
    fun recordReflectedDismiss() {
        val snap = getSnapshot()
        save(snap.copy(reflectedDismisses = snap.reflectedDismisses + 1))
    }

    @Synchronized
    fun resetMetrics() {
        save(MetricsSnapshot())
    }

    private fun save(snapshot: MetricsSnapshot) {
        prefs.edit().putString(KEY_METRICS_JSON, gson.toJson(snapshot)).apply()
    }

    companion object {
        private const val PREFS_NAME = "almuraqib_metrics"
        private const val KEY_METRICS_JSON = "metrics_json"
    }
}
