package com.almuraqib.app.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.almuraqib.app.AlMuraqibApp
import com.almuraqib.app.R
import com.almuraqib.app.data.AppPreferences
import com.almuraqib.app.data.SecurityManager
import com.almuraqib.app.ui.MainActivity
import java.util.concurrent.TimeUnit

class WatchdogWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {

    override fun doWork(): Result {
        runImmediateCheck(applicationContext)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "almuraqib_watchdog_work"
        private const val ALERT_NOTIF_ID = 2001

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<WatchdogWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun runImmediateCheck(context: Context) {
            val prefs = AppPreferences(context)
            if (!prefs.isProtectionEnabled) return

            val accessibilityOk = isAccessibilityEnabled(context)
            val overlayOk = Settings.canDrawOverlays(context)
            if (!accessibilityOk || !overlayOk) {
                val event = when {
                    !accessibilityOk && !overlayOk -> "إيقاف الوصول والعرض معاً"
                    !accessibilityOk -> "إيقاف خدمة الوصول"
                    else -> "إيقاف العرض فوق التطبيقات"
                }
                SecurityManager(context).appendAuditEvent(event)
                notifyPermissionMissing(context, accessibilityOk, overlayOk)
            }
        }

        fun isAccessibilityEnabled(context: Context): Boolean {
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val targetPkg = context.packageName
            val targetClass = MuraqibAccessibilityService::class.java.name
            return enabledServices.split(':').any { entry ->
                val cn = android.content.ComponentName.unflattenFromString(entry)
                cn != null && cn.packageName == targetPkg && cn.className == targetClass
            }
        }

        private fun notifyPermissionMissing(
            context: Context,
            accessibilityOk: Boolean,
            overlayOk: Boolean
        ) {
            val message = when {
                !accessibilityOk && !overlayOk -> context.getString(R.string.watchdog_missing_both)
                !accessibilityOk -> context.getString(R.string.watchdog_missing_accessibility)
                else -> context.getString(R.string.watchdog_missing_overlay)
            }
            val intent = Intent(context, MainActivity::class.java)
            val pendingIntent = PendingIntent.getActivity(
                context,
                1,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, AlMuraqibApp.CHANNEL_WATCHDOG)
                .setSmallIcon(R.drawable.ic_shield)
                .setContentTitle(context.getString(R.string.watchdog_alert_title))
                .setContentText(message)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            val nm = context.getSystemService(NotificationManager::class.java)
            nm.notify(ALERT_NOTIF_ID, notification)
        }
    }
}
