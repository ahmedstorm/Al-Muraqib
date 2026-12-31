package com.almuraqib.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.media.AudioManager
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.almuraqib.app.R
import com.almuraqib.app.data.AppPreferences
import com.almuraqib.app.data.DebugLogger
import com.almuraqib.app.databinding.ActivityLogsBinding
import com.almuraqib.app.engine.LexiconClassifier
import com.almuraqib.app.service.MuraqibAccessibilityService
import com.almuraqib.app.service.WatchdogWorker

class LogsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLogsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        binding = ActivityLogsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBackLogs.setOnClickListener { finish() }
        binding.btnRefreshLogs.setOnClickListener { renderLogs() }
        binding.btnCopyLogs.setOnClickListener { copyAllLogs() }
        binding.btnClearLogs.setOnClickListener {
            DebugLogger.clear()
            renderLogs()
            Toast.makeText(this, R.string.logs_cleared, Toast.LENGTH_SHORT).show()
        }

        renderLogs()
    }

    private fun buildStatusHeader(): String {
        val prefs = AppPreferences(this)
        val a11yEnabledInSettings = WatchdogWorker.isAccessibilityEnabled(this)
        val a11yRunning = MuraqibAccessibilityService.isRunning
        val overlayPerm = Settings.canDrawOverlays(this)
        val audio = getSystemService(AudioManager::class.java)
        val mediaVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val mediaMax = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val ringer = when (audio.ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> "NORMAL"
            AudioManager.RINGER_MODE_VIBRATE -> "VIBRATE"
            else -> "SILENT"
        }
        return buildString {
            append("ProtectionEnabled: ${prefs.isProtectionEnabled}\n")
            append("AccessibilityInSettings: $a11yEnabledInSettings | ServiceRunning: $a11yRunning\n")
            append("OverlayPermission: $overlayPerm\n")
            append("CooldownSec: ${prefs.cooldownSeconds} | Sensitivity: ${prefs.sensitivity.name}\n")
            append("MediaVolume: $mediaVol/$mediaMax | RingerMode: $ringer\n")
            append("Lexicon: ${LexiconClassifier.lastSummary}")
        }
    }

    private fun renderLogs() {
        binding.tvLogsHeader.text = buildStatusHeader()
        binding.tvLogsContent.text = DebugLogger.getAllLogs(buildStatusHeader())
    }

    private fun copyAllLogs() {
        val fullText = DebugLogger.getAllLogs(buildStatusHeader())
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("Al-Muraqib Logs", fullText))
        Toast.makeText(this, R.string.logs_copied, Toast.LENGTH_SHORT).show()
    }
}
