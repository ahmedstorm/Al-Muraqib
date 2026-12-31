package com.almuraqib.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class WatchdogAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        WatchdogWorker.runImmediateCheck(context)
    }
}
