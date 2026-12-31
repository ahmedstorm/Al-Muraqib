package com.almuraqib.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.almuraqib.app.data.AppPreferences
import com.almuraqib.app.data.DebugLogger
import com.almuraqib.app.service.WatchdogWorker

class AlMuraqibApp : Application() {

    override fun onCreate() {
        super.onCreate()
        DebugLogger.init(this)
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            DebugLogger.e("CRASH", "Uncaught exception on thread=${thread.name}", throwable)
            previousHandler?.uncaughtException(thread, throwable)
        }
        DebugLogger.i("App", "Application started")
        createNotificationChannels()
        if (AppPreferences(this).isProtectionEnabled) {
            WatchdogWorker.schedule(this)
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val guardChannel = NotificationChannel(
                CHANNEL_GUARD,
                getString(R.string.notif_channel_guard_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_guard_desc)
                setShowBadge(false)
            }
            val alertChannel = NotificationChannel(
                CHANNEL_WATCHDOG,
                getString(R.string.notif_channel_watchdog_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.notif_channel_watchdog_desc)
            }
            nm.createNotificationChannel(guardChannel)
            nm.createNotificationChannel(alertChannel)
        }
    }

    companion object {
        const val CHANNEL_GUARD = "almuraqib_guard"
        const val CHANNEL_WATCHDOG = "almuraqib_watchdog"
    }
}
