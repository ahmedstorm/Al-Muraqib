package com.almuraqib.app.data

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

class SecurityManager(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun hasPin(): Boolean = !prefs.getString(KEY_PIN_HASH, null).isNullOrEmpty()

    fun setPin(rawPin: String) {
        require(rawPin.length >= 4) { "الرمز السري يجب أن يكون 4 أرقام على الأقل" }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = sha256(salt + rawPin.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(KEY_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_PIN_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .apply()
        appendAuditEvent("تحديث الرمز السري")
    }

    fun clearPin() {
        prefs.edit()
            .remove(KEY_PIN_SALT)
            .remove(KEY_PIN_HASH)
            .apply()
        appendAuditEvent("حذف الرمز السري")
    }

    fun verifyPin(rawPin: String): Boolean {
        val saltB64 = prefs.getString(KEY_PIN_SALT, null) ?: return false
        val hashB64 = prefs.getString(KEY_PIN_HASH, null) ?: return false
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val expected = Base64.decode(hashB64, Base64.NO_WRAP)
        val actual = sha256(salt + rawPin.toByteArray(Charsets.UTF_8))
        return MessageDigest.isEqual(expected, actual)
    }

    @Synchronized
    fun appendAuditEvent(eventType: String): Int {
        val count = prefs.getInt(KEY_AUDIT_COUNT, 0) + 1
        val prevHash = prefs.getString(KEY_AUDIT_CHAIN_HASH, GENESIS_HASH) ?: GENESIS_HASH
        val ts = System.currentTimeMillis()
        val entry = "$count|$ts|$eventType|$prevHash"
        val nextHash = Base64.encodeToString(sha256(entry.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        prefs.edit()
            .putInt(KEY_AUDIT_COUNT, count)
            .putString(KEY_AUDIT_CHAIN_HASH, nextHash)
            .putLong(KEY_AUDIT_LAST_TS, ts)
            .putString(KEY_AUDIT_LAST_EVENT, eventType)
            .apply()
        return count
    }

    fun getAuditCount(): Int = prefs.getInt(KEY_AUDIT_COUNT, 0)

    fun getLastAuditEvent(): String = prefs.getString(KEY_AUDIT_LAST_EVENT, "لا يوجد") ?: "لا يوجد"

    fun getAuditChainPreview(): String {
        val full = prefs.getString(KEY_AUDIT_CHAIN_HASH, GENESIS_HASH) ?: GENESIS_HASH
        return full.take(12)
    }

    private fun sha256(input: ByteArray): ByteArray {
        return MessageDigest.getInstance("SHA-256").digest(input)
    }

    companion object {
        private const val PREFS_NAME = "almuraqib_security"
        private const val KEY_PIN_SALT = "pin_salt"
        private const val KEY_PIN_HASH = "pin_hash"
        private const val KEY_AUDIT_COUNT = "audit_count"
        private const val KEY_AUDIT_CHAIN_HASH = "audit_chain_hash"
        private const val KEY_AUDIT_LAST_TS = "audit_last_ts"
        private const val KEY_AUDIT_LAST_EVENT = "audit_last_event"
        private const val GENESIS_HASH = "ALMURAQIB_GENESIS_V2"
    }
}
