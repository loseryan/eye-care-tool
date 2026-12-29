package com.example.screenbreak

import android.content.Context
import android.content.SharedPreferences

/**
 * 持久化存储监测配置、累计使用时长及休息状态。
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

    fun resetCycle() {
        prefs.edit()
            .putLong(KEY_ACCUMULATED_WORK_MILLIS, 0L)
            .putLong(KEY_LAST_SCREEN_OFF_MILLIS, 0L)
            .putBoolean(KEY_IS_IN_BREAK, false)
            .putLong(KEY_BREAK_END_TIME_MILLIS, 0L)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "screen_break_prefs"
        private const val KEY_ENABLED = "is_enabled"
        private const val KEY_WORK_LIMIT_MINUTES = "work_limit_minutes"
        private const val KEY_BREAK_DURATION_MINUTES = "break_duration_minutes"
        private const val KEY_STRICT_LOCK = "strict_lock_during_break"
        private const val KEY_ALLOW_EMERGENCY_MODE = "allow_emergency_mode"
        private const val KEY_ACCUMULATED_WORK_MILLIS = "accumulated_work_millis"
        private const val KEY_LAST_SCREEN_OFF_MILLIS = "last_screen_off_millis"
        private const val KEY_IS_IN_BREAK = "is_in_break"
        private const val KEY_BREAK_END_TIME_MILLIS = "break_end_time_millis"

        const val DEFAULT_WORK_MINUTES = 60
        const val DEFAULT_BREAK_MINUTES = 10
    }
}
