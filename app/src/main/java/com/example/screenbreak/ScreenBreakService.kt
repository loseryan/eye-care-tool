package com.example.screenbreak

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * 前台监测服务：
 * 1. 统计亮屏使用时长（息屏暂停；若单次息屏达到设定的休息时长，自动清零重计）。
 * 2. 达到使用上限（默认 60 分钟）后立即调用设备管理器息屏锁屏，并进入 10 分钟强制休息期。
 * 3. 休息期间若用户点亮屏幕，弹出全屏倒计时提示并在 2.5 秒后再次息屏（可配置/支持紧急解锁）。
 */
class ScreenBreakService : Service() {

    private lateinit var prefs: ScreenBreakPrefs
    private lateinit var powerManager: PowerManager
    private lateinit var devicePolicyManager: DevicePolicyManager
    private lateinit var notificationManager: NotificationManager

    private val handler = Handler(Looper.getMainLooper())
    private var lastTickElapsedRealtime: Long = 0L
    private var isReceiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> handleScreenOff()
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> handleScreenOn()
            }
        }
    }

    private val relockRunnable = Runnable {
        if (prefs.isEnabled && prefs.isInBreak && prefs.strictLockDuringBreak) {
            if (System.currentTimeMillis() < prefs.breakEndTimeMillis) {
                lockScreenNow()
            }
        }
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!prefs.isEnabled) return
            onTick()
            handler.postDelayed(this, TICK_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = ScreenBreakPrefs(this)
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        devicePolicyManager = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        createNotificationChannel()
        registerScreenReceiver()
        lastTickElapsedRealtime = SystemClock.elapsedRealtime()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                prefs.isEnabled = false
                prefs.resetCycle()
                sendStatusBroadcast()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESET_TIMER -> {
                handler.removeCallbacks(relockRunnable)
                prefs.resetCycle()
                sendBreakEndedBroadcast()
                updateNotification()
                sendStatusBroadcast()
            }
            ACTION_EMERGENCY_UNLOCK -> {
                handler.removeCallbacks(relockRunnable)
                prefs.todayEmergencyCount = prefs.todayEmergencyCount + 1
                prefs.resetCycle()
                sendBreakEndedBroadcast()
                updateNotification()
                sendStatusBroadcast()
            }
            ACTION_REDUCE_BREAK -> {
                val reduceMinutes = intent.getIntExtra(EXTRA_REDUCE_MINUTES, 0)
                if (prefs.isInBreak && reduceMinutes > 0) {
                    prefs.todayEmergencyCount = prefs.todayEmergencyCount + 1
                    val newEnd = prefs.breakEndTimeMillis - reduceMinutes * 60_000L
                    if (newEnd <= System.currentTimeMillis()) {
                        endBreak(completedNaturally = false)
                    } else {
                        prefs.breakEndTimeMillis = newEnd
                        updateNotification()
                        sendStatusBroadcast()
                    }
                }
            }
            ACTION_TRIGGER_TEST_BREAK -> {
                prefs.isEnabled = true
                startForeground(NOTIFICATION_ID, buildNotification())
                startBreak()
            }
            else -> {
                prefs.isEnabled = true
                startForeground(NOTIFICATION_ID, buildNotification())
                startTickerIfNeeded()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(relockRunnable)
        if (isReceiverRegistered) {
            unregisterReceiver(screenReceiver)
            isReceiverRegistered = false
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startTickerIfNeeded() {
        handler.removeCallbacks(tickRunnable)
        lastTickElapsedRealtime = SystemClock.elapsedRealtime()
        handler.post(tickRunnable)
    }

    private fun registerScreenReceiver() {
        if (isReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        isReceiverRegistered = true
    }

    private fun handleScreenOff() {
        handler.removeCallbacks(relockRunnable)
        if (!prefs.isInBreak) {
            prefs.lastScreenOffMillis = System.currentTimeMillis()
        }
        updateNotification()
        sendStatusBroadcast()
    }

    private fun handleScreenOn() {
        val now = System.currentTimeMillis()
        if (prefs.isInBreak) {
            if (now < prefs.breakEndTimeMillis) {
                launchBreakActivity()
                if (prefs.strictLockDuringBreak) {
                    handler.removeCallbacks(relockRunnable)
                    handler.postDelayed(relockRunnable, RELOCK_DELAY_MS)
                }
            } else {
                endBreak()
            }
        } else {
            val lastOff = prefs.lastScreenOffMillis
            val breakMillis = prefs.breakDurationMinutes * 60_000L
            if (lastOff > 0L && (now - lastOff) >= breakMillis) {
                // 用户自主息屏时间已达到休息标准，重置本次累计计时
                prefs.accumulatedWorkMillis = 0L
            }
            prefs.lastScreenOffMillis = 0L
        }
        lastTickElapsedRealtime = SystemClock.elapsedRealtime()
        updateNotification()
        sendStatusBroadcast()
    }

    private fun onTick() {
        val nowElapsed = SystemClock.elapsedRealtime()
        val delta = (nowElapsed - lastTickElapsedRealtime).coerceIn(0L, 5_000L)
        lastTickElapsedRealtime = nowElapsed

        val nowWall = System.currentTimeMillis()

        if (prefs.isInBreak) {
            if (nowWall >= prefs.breakEndTimeMillis) {
                endBreak(completedNaturally = true)
            }
        } else {
            if (powerManager.isInteractive) {
                val updated = prefs.accumulatedWorkMillis + delta
                prefs.accumulatedWorkMillis = updated
                prefs.todayUsageMillis = prefs.todayUsageMillis + delta

                val limitMillis = prefs.workLimitMinutes * 60_000L
                val remainingMillis = limitMillis - updated
                if (prefs.preBreakReminderEnabled &&
                    prefs.workLimitMinutes >= 2 &&
                    !prefs.hasSentPreBreakReminder &&
                    remainingMillis in 1L..60_000L
                ) {
                    prefs.hasSentPreBreakReminder = true
                    sendPreBreakReminderNotification()
                }

                if (updated >= limitMillis) {
                    startBreak()
                    return
                }
            } else {
                val lastOff = prefs.lastScreenOffMillis
                val breakMillis = prefs.breakDurationMinutes * 60_000L
                if (lastOff > 0L && (nowWall - lastOff) >= breakMillis && prefs.accumulatedWorkMillis > 0L) {
                    prefs.accumulatedWorkMillis = 0L
                }
            }
        }

        updateNotification()
        sendStatusBroadcast()
    }

    private fun startBreak() {
        val now = System.currentTimeMillis()
        val breakDurationMillis = prefs.breakDurationMinutes * 60_000L
        prefs.isInBreak = true
        prefs.breakEndTimeMillis = now + breakDurationMillis
        prefs.accumulatedWorkMillis = 0L
        prefs.lastScreenOffMillis = 0L
        prefs.hasSentPreBreakReminder = false
        notificationManager.cancel(REMINDER_NOTIFICATION_ID)

        launchBreakActivity()
        lockScreenNow()
        updateNotification()
        sendStatusBroadcast()
    }

    private fun endBreak(completedNaturally: Boolean = true) {
        handler.removeCallbacks(relockRunnable)
        if (completedNaturally) {
            prefs.todayBreakCount = prefs.todayBreakCount + 1
        }
        prefs.isInBreak = false
        prefs.breakEndTimeMillis = 0L
        prefs.accumulatedWorkMillis = 0L
        prefs.lastScreenOffMillis = 0L
        prefs.hasSentPreBreakReminder = false

        sendBreakEndedBroadcast()
        updateNotification()
        sendStatusBroadcast()
    }

    private fun lockScreenNow() {
        val adminComponent = ScreenLockAdminReceiver.getComponentName(this)
        if (devicePolicyManager.isAdminActive(adminComponent)) {
            devicePolicyManager.lockNow()
        }
    }

    private fun launchBreakActivity() {
        val intent = Intent(this, BreakActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            // 若后台弹出权限受限，前台通知仍会保留全屏意图和倒计时提示
        }
    }

    private fun sendStatusBroadcast() {
        sendBroadcast(Intent(ACTION_STATUS_UPDATED).setPackage(packageName))
    }

    private fun sendBreakEndedBroadcast() {
        sendBroadcast(Intent(ACTION_BREAK_ENDED).setPackage(packageName))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)

            val reminderChannel = NotificationChannel(
                REMINDER_CHANNEL_ID,
                getString(R.string.reminder_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.reminder_channel_desc)
            }
            notificationManager.createNotificationChannel(reminderChannel)
        }
    }

    private fun sendPreBreakReminderNotification() {
        val notification = NotificationCompat.Builder(this, REMINDER_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(getString(R.string.pre_break_notif_title))
            .setContentText(getString(R.string.pre_break_notif_text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        notificationManager.notify(REMINDER_NOTIFICATION_ID, notification)
    }

    private fun updateNotification() {
        notificationManager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val mainIntent = Intent(this, MainActivity::class.java)
        val mainPendingIntent = PendingIntent.getActivity(
            this,
            0,
            mainIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title: String
        val content: String

        if (prefs.isInBreak) {
            val remainingMs = (prefs.breakEndTimeMillis - System.currentTimeMillis()).coerceAtLeast(0L)
            title = getString(R.string.notif_title_breaking)
            content = getString(R.string.notif_content_breaking, formatDuration(remainingMs))
        } else if (powerManager.isInteractive) {
            val usedMs = prefs.accumulatedWorkMillis
            val limitMs = prefs.workLimitMinutes * 60_000L
            title = getString(R.string.notif_title_monitoring)
            content = getString(
                R.string.notif_content_monitoring,
                formatDuration(usedMs),
                formatDuration(limitMs)
            )
        } else {
            title = getString(R.string.notif_title_paused)
            content = getString(
                R.string.notif_content_paused,
                formatDuration(prefs.accumulatedWorkMillis)
            )
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle(title)
            .setContentText(content)
            .setContentIntent(mainPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (prefs.isInBreak) {
            val breakIntent = Intent(this, BreakActivity::class.java)
            val breakPendingIntent = PendingIntent.getActivity(
                this,
                1,
                breakIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.setFullScreenIntent(breakPendingIntent, true)
        }

        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "screen_break_channel"
        private const val REMINDER_CHANNEL_ID = "screen_break_reminder_channel"
        private const val NOTIFICATION_ID = 1001
        private const val REMINDER_NOTIFICATION_ID = 1002
        private const val TICK_INTERVAL_MS = 1000L
        private const val RELOCK_DELAY_MS = 2500L

        const val ACTION_START = "com.example.screenbreak.ACTION_START"
        const val ACTION_STOP = "com.example.screenbreak.ACTION_STOP"
        const val ACTION_RESET_TIMER = "com.example.screenbreak.ACTION_RESET_TIMER"
        const val ACTION_EMERGENCY_UNLOCK = "com.example.screenbreak.ACTION_EMERGENCY_UNLOCK"
        const val ACTION_REDUCE_BREAK = "com.example.screenbreak.ACTION_REDUCE_BREAK"
        const val ACTION_TRIGGER_TEST_BREAK = "com.example.screenbreak.ACTION_TRIGGER_TEST_BREAK"
        const val EXTRA_REDUCE_MINUTES = "extra_reduce_minutes"

        const val ACTION_STATUS_UPDATED = "com.example.screenbreak.ACTION_STATUS_UPDATED"
        const val ACTION_BREAK_ENDED = "com.example.screenbreak.ACTION_BREAK_ENDED"

        fun start(context: Context) {
            val intent = Intent(context, ScreenBreakService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, ScreenBreakService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun resetTimer(context: Context) {
            val intent = Intent(context, ScreenBreakService::class.java).apply {
                action = ACTION_RESET_TIMER
            }
            context.startService(intent)
        }

        fun emergencyUnlock(context: Context) {
            val intent = Intent(context, ScreenBreakService::class.java).apply {
                action = ACTION_EMERGENCY_UNLOCK
            }
            context.startService(intent)
        }

        fun reduceBreakTime(context: Context, minutes: Int) {
            val intent = Intent(context, ScreenBreakService::class.java).apply {
                action = ACTION_REDUCE_BREAK
                putExtra(EXTRA_REDUCE_MINUTES, minutes)
            }
            context.startService(intent)
        }

        fun triggerTestBreak(context: Context) {
            val intent = Intent(context, ScreenBreakService::class.java).apply {
                action = ACTION_TRIGGER_TEST_BREAK
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun formatDuration(millis: Long): String {
            val totalSeconds = (millis / 1000L).coerceAtLeast(0L)
            val minutes = totalSeconds / 60L
            val seconds = totalSeconds % 60L
            return String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
        }
    }
}
