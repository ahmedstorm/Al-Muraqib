package com.almuraqib.app.service

import android.accessibilityservice.AccessibilityService
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.CountDownTimer
import android.provider.Settings
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.TextView
import com.almuraqib.app.R
import com.almuraqib.app.data.AppPreferences
import com.almuraqib.app.data.DebugLogger
import com.almuraqib.app.data.EscalationTier
import com.almuraqib.app.data.IntentCategory
import com.almuraqib.app.data.MetricsRepository
import com.almuraqib.app.data.VersesRepository
import com.google.android.material.button.MaterialButton

class OverlayInterventionController(
    private val context: Context,
    private val accessibilityService: AccessibilityService? = null
) {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val prefs = AppPreferences(context)
    private val versesRepo = VersesRepository(context)
    private val metricsRepo = MetricsRepository(context)

    private var overlayView: View? = null
    private var mediaPlayer: MediaPlayer? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var dismissTimer: CountDownTimer? = null
    private var isMutedForSession: Boolean = false

    fun isShowing(): Boolean = overlayView != null

    /**
     * يُظهر نافذة التدخل في منتصف الشاشة فوق التطبيق الحالي.
     * يعيد true فقط إذا تمت إضافة الواجهة بنجاح إلى WindowManager.
     */
    fun show(category: IntentCategory, tier: EscalationTier): Boolean {
        if (!Settings.canDrawOverlays(context)) {
            DebugLogger.w("Overlay", "Cannot show overlay: SYSTEM_ALERT_WINDOW permission not granted.")
            return false
        }
        if (overlayView != null) {
            return false
        }

        return try {
            val themedContext = ContextThemeWrapper(context, R.style.Theme_AlMuraqib)
            val view = LayoutInflater.from(themedContext).inflate(R.layout.overlay_intervention, null)
            val verse = versesRepo.selectVerse(category, tier)

            val tvTier = view.findViewById<TextView>(R.id.tvOverlayTier)
            val tvCategory = view.findViewById<TextView>(R.id.tvOverlayCategory)
            val tvArabic = view.findViewById<TextView>(R.id.tvOverlayVerseArabic)
            val tvReference = view.findViewById<TextView>(R.id.tvOverlayReference)
            val tvAnchor = view.findViewById<TextView>(R.id.tvOverlayAnchor)
            val tvPrompt = view.findViewById<TextView>(R.id.tvOverlayPrompt)
            val btnPrimary = view.findViewById<MaterialButton>(R.id.btnOverlayPrimaryHome)
            val btnDismiss = view.findViewById<MaterialButton>(R.id.btnOverlayDismiss)
            val btnAudioToggle = view.findViewById<ImageButton>(R.id.btnOverlayAudioToggle)

            tvTier.text = when (tier) {
                EscalationTier.GENTLE_WARNING -> themedContext.getString(R.string.tier_gentle)
                EscalationTier.REFLECTION_OVERLAY -> themedContext.getString(R.string.tier_reflection)
                EscalationTier.LOCK_NUDGE -> themedContext.getString(R.string.tier_lock_nudge)
            }
            tvCategory.text = category.labelAr
            tvArabic.text = verse.arabic
            tvReference.text = verse.reference
            tvAnchor.text = prefs.anchorLine
            tvPrompt.text = verse.reflectionPrompt

            btnPrimary.text = if (tier == EscalationTier.LOCK_NUDGE && isDeviceAdminActive()) {
                themedContext.getString(R.string.action_lock_now)
            } else {
                themedContext.getString(R.string.action_return_home)
            }

            btnPrimary.setOnClickListener {
                metricsRepo.recordEarlyExit()
                performHomeOrLock(tier)
                dismiss()
            }

            btnDismiss.isEnabled = false
            val delayMs = tier.dismissDelaySec * 1000L
            dismissTimer = object : CountDownTimer(delayMs, 250L) {
                override fun onTick(millisUntilFinished: Long) {
                    val secs = ((millisUntilFinished + 999L) / 1000L).toInt().coerceAtLeast(1)
                    btnDismiss.text = themedContext.getString(R.string.action_wait_seconds, secs)
                }

                override fun onFinish() {
                    btnDismiss.isEnabled = true
                    btnDismiss.text = themedContext.getString(R.string.action_continue_consciously)
                }
            }.start()

            btnDismiss.setOnClickListener {
                metricsRepo.recordReflectedDismiss()
                dismiss()
            }

            isMutedForSession = !prefs.audioEnabled
            updateAudioIcon(btnAudioToggle)
            btnAudioToggle.setOnClickListener {
                isMutedForSession = !isMutedForSession
                if (isMutedForSession) {
                    stopAudio()
                } else {
                    startAudioIfAllowed()
                }
                updateAudioIcon(btnAudioToggle)
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER
                dimAmount = 0.78f
            }

            windowManager.addView(view, params)
            overlayView = view
            metricsRepo.recordInterventionTriggered()
            if (!isMutedForSession) {
                startAudioIfAllowed()
            }
            DebugLogger.i("Overlay", "Overlay displayed for category=${category.name}, tier=${tier.level}")
            true
        } catch (t: Throwable) {
            DebugLogger.e("Overlay", "Failed to display intervention overlay", t)
            dismiss()
            false
        }
    }

    fun dismiss() {
        dismissTimer?.cancel()
        dismissTimer = null
        stopAudio()
        overlayView?.let { v ->
            runCatching { windowManager.removeView(v) }
                .onFailure { DebugLogger.w("Overlay", "Error removing overlay view", it) }
        }
        overlayView = null
    }

    private fun performHomeOrLock(tier: EscalationTier) {
        if (tier == EscalationTier.LOCK_NUDGE && isDeviceAdminActive()) {
            val dpm = context.getSystemService(DevicePolicyManager::class.java)
            runCatching { dpm.lockNow() }.onFailure { navigateHome() }
        } else {
            navigateHome()
        }
    }

    private fun navigateHome() {
        val performed = accessibilityService?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) ?: false
        if (!performed) {
            val intent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            runCatching { context.startActivity(intent) }
        }
    }

    private fun isDeviceAdminActive(): Boolean {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        val admin = ComponentName(context, MuraqibDeviceAdminReceiver::class.java)
        return dpm.isAdminActive(admin)
    }

    private fun startAudioIfAllowed() {
        if (prefs.respectRingerMute && audioManager.ringerMode != AudioManager.RINGER_MODE_NORMAL) {
            DebugLogger.i("Overlay", "Audio skipped because device is in silent/vibrate mode.")
            return
        }
        requestAudioDucking()
        try {
            val afd = context.resources.openRawResourceFd(R.raw.recitation_default) ?: return
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                setOnCompletionListener { stopAudio() }
                setOnErrorListener { _, what, extra ->
                    DebugLogger.e("Overlay", "MediaPlayer error what=$what extra=$extra")
                    stopAudio()
                    true
                }
                prepare()
                start()
            }
        } catch (t: Throwable) {
            DebugLogger.e("Overlay", "Failed to start offline audio", t)
            stopAudio()
        }
    }

    private fun requestAudioDucking() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .build()
            audioFocusRequest = request
            audioManager.requestAudioFocus(request)
        }
    }

    private fun stopAudio() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        }
        audioFocusRequest = null
    }

    private fun updateAudioIcon(button: ImageButton) {
        button.setImageResource(if (isMutedForSession) R.drawable.ic_volume_off else R.drawable.ic_volume_on)
    }

    companion object {
        private const val TAG = "AlMuraqibOverlay"
    }
}
