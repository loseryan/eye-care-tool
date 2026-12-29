package com.example.screenbreak

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 开机自启接收器：如果用户此前已开启保护，重启手机后自动恢复前台监测服务。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val prefs = ScreenBreakPrefs(context)
            if (prefs.isEnabled) {
                ScreenBreakService.start(context)
            }
        }
    }
}
