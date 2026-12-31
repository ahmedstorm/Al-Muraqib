package com.almuraqib.app.ui

import android.Manifest
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import com.almuraqib.app.R
import com.almuraqib.app.data.AppPreferences
import com.almuraqib.app.data.EscalationTier
import com.almuraqib.app.data.IntentCategory
import com.almuraqib.app.data.MetricsRepository
import com.almuraqib.app.data.SecurityManager
import com.almuraqib.app.databinding.ActivityMainBinding
import com.almuraqib.app.service.GuardForegroundService
import com.almuraqib.app.service.MuraqibAccessibilityService
import com.almuraqib.app.service.MuraqibDeviceAdminReceiver
import com.almuraqib.app.service.OverlayInterventionController
import com.almuraqib.app.service.ScreenSampleService
import com.almuraqib.app.service.WatchdogWorker
import com.google.android.material.textfield.TextInputEditText

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: AppPreferences
    private lateinit var metricsRepo: MetricsRepository
    private lateinit var security: SecurityManager

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshStatus()
        }

    private val screenCaptureLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                val svcIntent = Intent(this, ScreenSampleService::class.java).apply {
                    putExtra(ScreenSampleService.EXTRA_RESULT_CODE, result.resultCode)
                    putExtra(ScreenSampleService.EXTRA_DATA, result.data)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(svcIntent)
                } else {
                    startService(svcIntent)
                }
                prefs.screenSamplingEnabled = true
                Toast.makeText(this, R.string.sampling_started, Toast.LENGTH_SHORT).show()
            } else {
                prefs.screenSamplingEnabled = false
                binding.switchScreenSampling.isChecked = false
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = AppPreferences(this)
        metricsRepo = MetricsRepository(this)
        security = SecurityManager(this)

        requestNotificationPermissionIfNeeded()
        setupActions()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun setupActions() {
        binding.btnEnableAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.btnEnableOverlay.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        binding.btnEnableAdmin.setOnClickListener {
            val admin = ComponentName(this, MuraqibDeviceAdminReceiver::class.java)
            val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, getString(R.string.device_admin_explanation))
            }
            startActivity(intent)
        }

        binding.switchScreenSampling.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked && !prefs.screenSamplingEnabled) {
                val mpm = getSystemService(MediaProjectionManager::class.java)
                screenCaptureLauncher.launch(mpm.createScreenCaptureIntent())
            } else if (!isChecked && prefs.screenSamplingEnabled) {
                prefs.screenSamplingEnabled = false
                ScreenSampleService.stop(this)
                Toast.makeText(this, R.string.sampling_stopped, Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnPreviewOverlay.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, R.string.overlay_required_first, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            OverlayInterventionController(this).show(
                IntentCategory.EXPLICIT_ARABIC,
                EscalationTier.GENTLE_WARNING
            )
        }

        binding.btnOpenSettings.setOnClickListener {
            openProtectedSettings()
        }

        binding.btnOpenMetrics.setOnClickListener {
            startActivity(Intent(this, MetricsActivity::class.java))
        }

        binding.btnOpenLogs.setOnClickListener {
            startActivity(Intent(this, LogsActivity::class.java))
        }
    }

    private fun openProtectedSettings() {
        if (prefs.biometricLockEnabled && canUseBiometrics()) {
            showBiometricPrompt {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
            return
        }
        if (security.hasPin()) {
            showPinDialog {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
            return
        }
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    private fun canUseBiometrics(): Boolean {
        val manager = BiometricManager.from(this)
        return manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun showBiometricPrompt(onSuccess: () -> Unit) {
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(this, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.auth_title))
            .setSubtitle(getString(R.string.auth_subtitle))
            .setNegativeButtonText(getString(R.string.action_cancel))
            .build()
        prompt.authenticate(info)
    }

    private fun showPinDialog(onSuccess: () -> Unit) {
        val input = TextInputEditText(this).apply {
            hint = getString(R.string.pin_hint)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.pin_dialog_title)
            .setView(input)
            .setPositiveButton(R.string.action_unlock) { _, _ ->
                val entered = input.text?.toString().orEmpty()
                if (security.verifyPin(entered)) {
                    onSuccess()
                } else {
                    security.appendAuditEvent("محاولة رمز سري خاطئ")
                    Toast.makeText(this, R.string.pin_incorrect, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun refreshStatus() {
        val accessibilityOk = WatchdogWorker.isAccessibilityEnabled(this)
        val overlayOk = Settings.canDrawOverlays(this)
        val dpm = getSystemService(DevicePolicyManager::class.java)
        val adminActive = dpm.isAdminActive(ComponentName(this, MuraqibDeviceAdminReceiver::class.java))

        val a11yRunning = MuraqibAccessibilityService.isRunning
        binding.tvStatusTitle.text = when {
            accessibilityOk && a11yRunning && overlayOk && prefs.isProtectionEnabled ->
                getString(R.string.status_active)
            accessibilityOk && !a11yRunning ->
                getString(R.string.status_reconnect_needed)
            else ->
                getString(R.string.status_setup_needed)
        }
        binding.tvAccessibilityState.text = when {
            accessibilityOk && a11yRunning -> getString(R.string.state_connected)
            accessibilityOk -> getString(R.string.state_needs_restart)
            else -> getString(R.string.state_disabled)
        }
        binding.tvOverlayState.text = if (overlayOk) getString(R.string.state_enabled) else getString(R.string.state_disabled)
        binding.tvAdminState.text = if (adminActive) getString(R.string.state_enabled) else getString(R.string.state_optional)
        binding.tvAuditBadge.text = getString(R.string.audit_summary, security.getAuditCount(), security.getAuditChainPreview())

        val metrics = metricsRepo.getSnapshot()
        binding.tvEarlyExitsQuick.text = metrics.earlyExits.toString()
        val stabilityHours = ((System.currentTimeMillis() - metrics.sessionStabilityStartMs) / 3_600_000L).coerceAtLeast(0L)
        binding.tvStabilityQuick.text = getString(R.string.hours_short, stabilityHours)

        binding.switchScreenSampling.isChecked = prefs.screenSamplingEnabled

        if (prefs.isProtectionEnabled) {
            GuardForegroundService.start(this)
            WatchdogWorker.schedule(this)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
