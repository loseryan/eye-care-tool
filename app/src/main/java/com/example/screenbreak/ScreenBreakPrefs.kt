package com.example.screenbreak

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 持久化存储监测配置、累计使用时长、休息状态及今日番茄统计。
 */
class ScreenBreakPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var isEnabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    /** 连续/累计看手机时长上限（分钟），默认 60 分钟 */
    var workLimitMinutes: Int
        get() = prefs.getInt(KEY_WORK_LIMIT_MINUTES, DEFAULT_WORK_MINUTES)
        set(value) = prefs.edit().putInt(KEY_WORK_LIMIT_MINUTES, value.coerceAtLeast(1)).apply()

    /** 强制休息时长（分钟），默认 10 分钟 */
    var breakDurationMinutes: Int
        get() = prefs.getInt(KEY_BREAK_DURATION_MINUTES, DEFAULT_BREAK_MINUTES)
        set(value) = prefs.edit().putInt(KEY_BREAK_DURATION_MINUTES, value.coerceAtLeast(1)).apply()

    /** 休息期间若用户点亮屏幕，是否自动再次息屏 */
    var strictLockDuringBreak: Boolean
        get() = prefs.getBoolean(KEY_STRICT_LOCK, true)
        set(value) = prefs.edit().putBoolean(KEY_STRICT_LOCK, value).apply()

    /** 是否允许在强行息屏期间使用紧急模式减除休息时间 */
    var allowEmergencyMode: Boolean
        get() = prefs.getBoolean(KEY_ALLOW_EMERGENCY_MODE, true)
        set(value) = prefs.edit().putBoolean(KEY_ALLOW_EMERGENCY_MODE, value).apply()

    /** 是否开启息屏前 1 分钟温柔提醒 */
    var preBreakReminderEnabled: Boolean
        get() = prefs.getBoolean(KEY_PRE_BREAK_REMINDER, true)
        set(value) = prefs.edit().putBoolean(KEY_PRE_BREAK_REMINDER, value).apply()

    /** 本轮是否已经发送过“即将息屏”提醒 */
    var hasSentPreBreakReminder: Boolean
        get() = prefs.getBoolean(KEY_HAS_SENT_PRE_REMINDER, false)
        set(value) = prefs.edit().putBoolean(KEY_HAS_SENT_PRE_REMINDER, value).apply()

    /** 当前累计已亮屏使用时长（毫秒） */
    var accumulatedWorkMillis: Long
        get() = prefs.getLong(KEY_ACCUMULATED_WORK_MILLIS, 0L)
        set(value) = prefs.edit().putLong(KEY_ACCUMULATED_WORK_MILLIS, value.coerceAtLeast(0L)).apply()

    /** 上次息屏的时间戳（用于判断自然息屏是否已达到休息时长） */
    var lastScreenOffMillis: Long
        get() = prefs.getLong(KEY_LAST_SCREEN_OFF_MILLIS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_SCREEN_OFF_MILLIS, value).apply()

    /** 是否处于强制休息期 */
    var isInBreak: Boolean
        get() = prefs.getBoolean(KEY_IS_IN_BREAK, false)
        set(value) = prefs.edit().putBoolean(KEY_IS_IN_BREAK, value).apply()

    /** 强制休息结束的目标时间戳（毫秒） */
    var breakEndTimeMillis: Long
        get() = prefs.getLong(KEY_BREAK_END_TIME_MILLIS, 0L)
        set(value) = prefs.edit().putLong(KEY_BREAK_END_TIME_MILLIS, value).apply()

    // --- 今日统计（跨天自动清零） ---

    private fun ensureTodayStats() {
        val today = currentDateString()
        val savedDate = prefs.getString(KEY_STATS_DATE, "")
        if (savedDate != today) {
            prefs.edit()
                .putString(KEY_STATS_DATE, today)
                .putLong(KEY_TODAY_USAGE_MILLIS, 0L)
                .putInt(KEY_TODAY_BREAK_COUNT, 0)
                .putInt(KEY_TODAY_EMERGENCY_COUNT, 0)
                .apply()
        }
    }

    var todayUsageMillis: Long
        get() {
            ensureTodayStats()
            return prefs.getLong(KEY_TODAY_USAGE_MILLIS, 0L)
        }
        set(value) {
            ensureTodayStats()
            prefs.edit().putLong(KEY_TODAY_USAGE_MILLIS, value.coerceAtLeast(0L)).apply()
        }

    var todayBreakCount: Int
        get() {
            ensureTodayStats()
            return prefs.getInt(KEY_TODAY_BREAK_COUNT, 0)
        }
        set(value) {
            ensureTodayStats()
            prefs.edit().putInt(KEY_TODAY_BREAK_COUNT, value.coerceAtLeast(0)).apply()
        }

    var todayEmergencyCount: Int
        get() {
            ensureTodayStats()
            return prefs.getInt(KEY_TODAY_EMERGENCY_COUNT, 0)
        }
        set(value) {
            ensureTodayStats()
            prefs.edit().putInt(KEY_TODAY_EMERGENCY_COUNT, value.coerceAtLeast(0)).apply()
        }

    fun resetCycle() {
        prefs.edit()
            .putLong(KEY_ACCUMULATED_WORK_MILLIS, 0L)
            .putLong(KEY_LAST_SCREEN_OFF_MILLIS, 0L)
            .putBoolean(KEY_IS_IN_BREAK, false)
            .putLong(KEY_BREAK_END_TIME_MILLIS, 0L)
            .putBoolean(KEY_HAS_SENT_PRE_REMINDER, false)
            .apply()
    }

    private fun currentDateString(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    companion object {
        private const val PREFS_NAME = "screen_break_prefs"
        private const val KEY_ENABLED = "is_enabled"
        private const val KEY_WORK_LIMIT_MINUTES = "work_limit_minutes"
        private const val KEY_BREAK_DURATION_MINUTES = "break_duration_minutes"
        private const val KEY_STRICT_LOCK = "strict_lock_during_break"
        private const val KEY_ALLOW_EMERGENCY_MODE = "allow_emergency_mode"
        private const val KEY_PRE_BREAK_REMINDER = "pre_break_reminder"
        private const val KEY_HAS_SENT_PRE_REMINDER = "has_sent_pre_reminder"
        private const val KEY_ACCUMULATED_WORK_MILLIS = "accumulated_work_millis"
        private const val KEY_LAST_SCREEN_OFF_MILLIS = "last_screen_off_millis"
        private const val KEY_IS_IN_BREAK = "is_in_break"
        private const val KEY_BREAK_END_TIME_MILLIS = "break_end_time_millis"

        private const val KEY_STATS_DATE = "stats_date"
        private const val KEY_TODAY_USAGE_MILLIS = "today_usage_millis"
        private const val KEY_TODAY_BREAK_COUNT = "today_break_count"
        private const val KEY_TODAY_EMERGENCY_COUNT = "today_emergency_count"

        const val DEFAULT_WORK_MINUTES = 60
        const val DEFAULT_BREAK_MINUTES = 10
    }
}
