package com.almuraqib.app.data

import android.content.Context
import android.os.Build
import android.util.Log
import com.almuraqib.app.BuildConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DebugLogger {

    private const val PREFS_NAME = "almuraqib_diag_logs"
    private const val KEY_LOGS = "logs_lines"
    private const val MAX_LINES = 250
    private const val LOGCAT_TAG = "AlMuraqib"

    private val lock = Any()
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Volatile
    private var appContext: Context? = null
    private val memoryLines = ArrayDeque<String>(MAX_LINES)

    fun init(context: Context) {
        appContext = context.applicationContext
        synchronized(lock) {
            if (memoryLines.isEmpty()) {
                val prefs = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val saved = prefs?.getString(KEY_LOGS, null)
                if (!saved.isNullOrBlank()) {
                    saved.split('\n').filter { it.isNotBlank() }.takeLast(MAX_LINES).forEach {
                        memoryLines.addLast(it)
                    }
                }
            }
        }
    }

    fun i(tag: String, message: String) {
        Log.i(LOGCAT_TAG, "[$tag] $message")
        append("I", tag, message)
    }

    fun w(tag: String, message: String, error: Throwable? = null) {
        Log.w(LOGCAT_TAG, "[$tag] $message", error)
        val extra = error?.let { " | ${it::class.java.simpleName}: ${it.message}" }.orEmpty()
        append("W", tag, "$message$extra")
    }

    fun e(tag: String, message: String, error: Throwable? = null) {
        Log.e(LOGCAT_TAG, "[$tag] $message", error)
        val stack = error?.let { "\n" + Log.getStackTraceString(it).take(1200) }.orEmpty()
        append("E", tag, "$message$stack")
    }

    private fun append(level: String, tag: String, message: String) {
        val ts = synchronized(timeFormat) { timeFormat.format(Date()) }
        val line = "$ts [$level/$tag] $message"
        synchronized(lock) {
            memoryLines.addLast(line)
            while (memoryLines.size > MAX_LINES) {
                memoryLines.removeFirst()
            }
            persistLocked()
        }
    }

    private fun persistLocked() {
        val ctx = appContext ?: return
        runCatching {
            val serialized = memoryLines.joinToString("\n")
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LOGS, serialized)
                .apply()
        }
    }

    fun getAllLogs(headerExtra: String = ""): String {
        val header = buildString {
            append("=== Al-Muraqib Diagnostic Report ===\n")
            append("App: ${BuildConfig.APPLICATION_ID} v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n")
            append("Device: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
            if (headerExtra.isNotBlank()) {
                append(headerExtra.trimEnd()).append('\n')
            }
            append("====================================\n")
        }
        val body = synchronized(lock) {
            if (memoryLines.isEmpty()) "(لا توجد سجلات بعد)" else memoryLines.joinToString("\n")
        }
        return header + body
    }

    fun clear() {
        synchronized(lock) {
            memoryLines.clear()
            appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ?.edit()
                ?.remove(KEY_LOGS)
                ?.apply()
        }
        i("Logs", "تم مسح سجل التشخيص")
    }
}
