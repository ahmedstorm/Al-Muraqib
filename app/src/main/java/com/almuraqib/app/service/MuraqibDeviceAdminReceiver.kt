package com.almuraqib.app.service

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import com.almuraqib.app.data.SecurityManager

class MuraqibDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        SecurityManager(context).appendAuditEvent("تفعيل قفل مدير الجهاز")
    }

    override fun onDisabled(context: Context, intent: Intent) {
        SecurityManager(context).appendAuditEvent("إيقاف قفل مدير الجهاز")
    }
}
