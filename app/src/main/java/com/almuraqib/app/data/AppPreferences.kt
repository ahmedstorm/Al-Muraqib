package com.almuraqib.app.data

import android.content.Context
import android.content.SharedPreferences

class AppPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var isProtectionEnabled: Boolean
        get() = prefs.getBoolean(KEY_PROTECTION_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_PROTECTION_ENABLED, value).apply()

    var cooldownSeconds: Int
        get() = prefs.getInt(KEY_COOLDOWN_SECONDS, 20).coerceIn(5, 300)
        set(value) = prefs.edit().putInt(KEY_COOLDOWN_SECONDS, value.coerceIn(5, 300)).apply()

    var sensitivity: Sensitivity
        get() = runCatching {
            Sensitivity.valueOf(prefs.getString(KEY_SENSITIVITY, Sensitivity.BALANCED.name) ?: Sensitivity.BALANCED.name)
        }.getOrDefault(Sensitivity.BALANCED)
        set(value) = prefs.edit().putString(KEY_SENSITIVITY, value.name).apply()

    var anchorLine: String
        get() = prefs.getString(KEY_ANCHOR_LINE, DEFAULT_ANCHOR_LINE) ?: DEFAULT_ANCHOR_LINE
        set(value) = prefs.edit().putString(KEY_ANCHOR_LINE, value.trim().ifEmpty { DEFAULT_ANCHOR_LINE }).apply()

    var audioEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUDIO_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_AUDIO_ENABLED, value).apply()

    var respectRingerMute: Boolean
        get() = prefs.getBoolean(KEY_RESPECT_MUTE, true)
        set(value) = prefs.edit().putBoolean(KEY_RESPECT_MUTE, value).apply()

    var screenSamplingEnabled: Boolean
        get() = prefs.getBoolean(KEY_SCREEN_SAMPLING, false)
        set(value) = prefs.edit().putBoolean(KEY_SCREEN_SAMPLING, value).apply()

    var biometricLockEnabled: Boolean
        get() = prefs.getBoolean(KEY_BIOMETRIC_LOCK, false)
        set(value) = prefs.edit().putBoolean(KEY_BIOMETRIC_LOCK, value).apply()

    var lastInterventionMs: Long
        get() = prefs.getLong(KEY_LAST_INTERVENTION_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_INTERVENTION_MS, value).apply()

    companion object {
        private const val PREFS_NAME = "almuraqib_settings"
        private const val KEY_PROTECTION_ENABLED = "protection_enabled"
        private const val KEY_COOLDOWN_SECONDS = "cooldown_seconds"
        private const val KEY_SENSITIVITY = "sensitivity"
        private const val KEY_ANCHOR_LINE = "anchor_line"
        private const val KEY_AUDIO_ENABLED = "audio_enabled"
        private const val KEY_RESPECT_MUTE = "respect_mute"
        private const val KEY_SCREEN_SAMPLING = "screen_sampling_enabled"
        private const val KEY_BIOMETRIC_LOCK = "biometric_lock_enabled"
        private const val KEY_LAST_INTERVENTION_MS = "last_intervention_ms"
        private const val DEFAULT_ANCHOR_LINE = "سلامة قلبي وعقلي أغلى من لحظة اندفاع عابرة."
    }
}
