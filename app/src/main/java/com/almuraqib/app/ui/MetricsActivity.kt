package com.almuraqib.app.ui

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.almuraqib.app.R
import com.almuraqib.app.data.MetricsRepository
import com.almuraqib.app.data.SecurityManager
import com.almuraqib.app.databinding.ActivityMetricsBinding

class MetricsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMetricsBinding
    private lateinit var metricsRepo: MetricsRepository
    private lateinit var security: SecurityManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        binding = ActivityMetricsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        metricsRepo = MetricsRepository(this)
        security = SecurityManager(this)

        renderMetrics()
        binding.btnBackMetrics.setOnClickListener { finish() }
        binding.btnResetMetrics.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(R.string.reset_metrics_title)
                .setMessage(R.string.reset_metrics_desc)
                .setPositiveButton(R.string.action_reset) { _, _ ->
                    metricsRepo.resetMetrics()
                    security.appendAuditEvent("تصفير الإحصاءات")
                    renderMetrics()
                }
                .setNegativeButton(R.string.action_cancel, null)
                .show()
        }
    }

    private fun renderMetrics() {
        val snap = metricsRepo.getSnapshot()
        binding.tvEarlyExitsCount.text = snap.earlyExits.toString()
        binding.tvReflectedDismissCount.text = snap.reflectedDismisses.toString()
        binding.tvTotalInterventions.text = snap.totalInterventions.toString()

        val bestHours = (snap.bestStabilityMs / 3_600_000L).coerceAtLeast(0L)
        binding.tvBestStability.text = getString(R.string.hours_short, bestHours)

        val bucketsText = buildString {
            for (h in 0 until 24) {
                val count = snap.timeOfDayBuckets.getOrElse(h) { 0 }
                if (count > 0) {
                    append(String.format("%02d:00  %s (%d)\n", h, "▪".repeat(count.coerceAtMost(12)), count))
                }
            }
        }.ifBlank { getString(R.string.metrics_no_patterns_yet) }

        binding.tvTimePatterns.text = bucketsText
        binding.tvAuditTrailInfo.text = getString(
            R.string.audit_detail,
            security.getAuditCount(),
            security.getLastAuditEvent(),
            security.getAuditChainPreview()
        )
    }
}
