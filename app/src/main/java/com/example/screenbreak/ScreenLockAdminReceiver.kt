package com.example.screenbreak

import android.app.admin.DeviceAdminReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.Toast

/**
 * 设备管理器接收器：授予后应用可调用 DevicePolicyManager.lockNow() 立即息屏并锁屏。
 */
class ScreenLockAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        Toast.makeText(context, R.string.admin_enabled_toast, Toast.LENGTH_SHORT).show()
    }

    override fun onDisabled(context: Context, intent: Intent) {
        Toast.makeText(context, R.string.admin_disabled_toast, Toast.LENGTH_SHORT).show()
    }

    companion object {
        fun getComponentName(context: Context): ComponentName {
            return ComponentName(context, ScreenLockAdminReceiver::class.java)
        }
    }
}
