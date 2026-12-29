package com.example.screenbreak

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.screenbreak.databinding.ActivityBreakBinding

/**
 * 强制休息全屏倒计时界面：
 * 在休息期间点亮屏幕时弹出，屏蔽返回键，并支持“紧急解锁”二次确认。
 */
class BreakActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBreakBinding
    private lateinit var prefs: ScreenBreakPrefs

    private val handler = Handler(Looper.getMainLooper())
    private var isReceiverRegistered = false

    private val breakEndedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == ScreenBreakService.ACTION_BREAK_ENDED) {
                finish()
            }
        }
    }

    private val countdownRunnable = object : Runnable {
        override fun run() {
            val remaining = prefs.breakEndTimeMillis - System.currentTimeMillis()
            if (!prefs.isInBreak || remaining <= 0L) {
                finish()
                return
            }
            binding.tvCountdown.text = ScreenBreakService.formatDuration(remaining)
            handler.postDelayed(this, 500L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }

        binding = ActivityBreakBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = ScreenBreakPrefs(this)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // 休息期间禁止直接返回退出
            }
        })

        binding.btnEmergencyUnlock.setOnClickListener {
            showEmergencyUnlockDialog()
        }

        ContextCompat.registerReceiver(
            this,
            breakEndedReceiver,
            IntentFilter(ScreenBreakService.ACTION_BREAK_ENDED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        isReceiverRegistered = true
    }

    override fun onResume() {
        super.onResume()
        if (!prefs.isInBreak || System.currentTimeMillis() >= prefs.breakEndTimeMillis) {
            finish()
            return
        }
        handler.removeCallbacks(countdownRunnable)
        handler.post(countdownRunnable)
    }

    override fun onPause() {
        handler.removeCallbacks(countdownRunnable)
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(countdownRunnable)
        if (isReceiverRegistered) {
            unregisterReceiver(breakEndedReceiver)
            isReceiverRegistered = false
        }
        super.onDestroy()
    }

    private fun showEmergencyUnlockDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.emergency_unlock_title)
            .setMessage(R.string.emergency_unlock_message)
            .setPositiveButton(R.string.emergency_unlock_confirm) { _, _ ->
                ScreenBreakService.emergencyUnlock(this)
                finish()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
