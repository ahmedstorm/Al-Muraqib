package com.almuraqib.app.ui

import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.almuraqib.app.R
import com.almuraqib.app.data.AppPreferences
import com.almuraqib.app.data.SecurityManager
import com.almuraqib.app.data.Sensitivity
import com.almuraqib.app.databinding.ActivitySettingsBinding

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: AppPreferences
    private lateinit var security: SecurityManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = AppPreferences(this)
        security = SecurityManager(this)

        val sensitivities = Sensitivity.entries.map { it.labelAr }
        binding.spinnerSensitivity.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            sensitivities
        )

        bindCurrentValues()
        binding.btnBack.setOnClickListener { finish() }
        binding.btnSaveSettings.setOnClickListener { saveSettings() }
        binding.btnSetPin.setOnClickListener { savePin() }
        binding.btnClearPin.setOnClickListener {
            security.clearPin()
            Toast.makeText(this, R.string.pin_cleared, Toast.LENGTH_SHORT).show()
        }
    }

    private fun bindCurrentValues() {
        binding.switchProtectionEnabled.isChecked = prefs.isProtectionEnabled
        binding.etCooldownSeconds.setText(prefs.cooldownSeconds.toString())
        binding.etAnchorLine.setText(prefs.anchorLine)
        binding.switchAudioEnabled.isChecked = prefs.audioEnabled
        binding.switchRespectMute.isChecked = prefs.respectRingerMute
        binding.switchBiometricLock.isChecked = prefs.biometricLockEnabled
        binding.spinnerSensitivity.setSelection(prefs.sensitivity.ordinal)
    }

    private fun saveSettings() {
        prefs.isProtectionEnabled = binding.switchProtectionEnabled.isChecked
        prefs.cooldownSeconds = binding.etCooldownSeconds.text?.toString()?.toIntOrNull() ?: 20
        prefs.anchorLine = binding.etAnchorLine.text?.toString().orEmpty()
        prefs.audioEnabled = binding.switchAudioEnabled.isChecked
        prefs.respectRingerMute = binding.switchRespectMute.isChecked
        prefs.biometricLockEnabled = binding.switchBiometricLock.isChecked
        prefs.sensitivity = Sensitivity.entries.getOrElse(binding.spinnerSensitivity.selectedItemPosition) {
            Sensitivity.BALANCED
        }
        security.appendAuditEvent("تحديث الإعدادات")
        Toast.makeText(this, R.string.settings_saved, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun savePin() {
        val raw = binding.etNewPin.text?.toString()?.trim().orEmpty()
        if (raw.length < 4) {
            Toast.makeText(this, R.string.pin_min_length, Toast.LENGTH_SHORT).show()
            return
        }
        security.setPin(raw)
        binding.etNewPin.setText("")
        Toast.makeText(this, R.string.pin_saved, Toast.LENGTH_SHORT).show()
    }
}
