package com.example.screenbreak

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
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
            when (intent.action) {
                ScreenBreakService.ACTION_BREAK_ENDED -> finish()
                ScreenBreakService.ACTION_STATUS_UPDATED -> {
                    val remaining = prefs.breakEndTimeMillis - System.currentTimeMillis()
                    if (!prefs.isInBreak || remaining <= 0L) {
                        finish()
                    } else {
                        updateCountdownUi(remaining)
                    }
                }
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
            updateCountdownUi(remaining)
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

        binding.tvBreakQuote.text = BREAK_QUOTES.random()

        binding.btnEmergencyUnlock.visibility =
            if (prefs.allowEmergencyMode) View.VISIBLE else View.GONE
        binding.btnEmergencyUnlock.setOnClickListener {
            showEmergencyModeDialog()
        }

        val filter = IntentFilter().apply {
            addAction(ScreenBreakService.ACTION_BREAK_ENDED)
            addAction(ScreenBreakService.ACTION_STATUS_UPDATED)
        }
        ContextCompat.registerReceiver(
            this,
            breakEndedReceiver,
            filter,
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

    private fun showEmergencyModeDialog() {
        val options = arrayOf(
            getString(R.string.emergency_reduce_1_min),
            getString(R.string.emergency_reduce_3_min),
            getString(R.string.emergency_reduce_5_min),
            getString(R.string.emergency_end_now)
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.emergency_mode_title)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> reduceBreak(1)
                    1 -> reduceBreak(3)
                    2 -> reduceBreak(5)
                    3 -> {
                        ScreenBreakService.emergencyUnlock(this)
                        finish()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun updateCountdownUi(remainingMs: Long) {
        binding.tvCountdown.text = ScreenBreakService.formatDuration(remainingMs)
        val totalMs = (prefs.breakDurationMinutes * 60_000L).coerceAtLeast(1L)
        binding.progressBreakRing.max = 100
        binding.progressBreakRing.progress =
            ((remainingMs * 100L) / totalMs).toInt().coerceIn(0, 100)
    }

    private fun reduceBreak(minutes: Int) {
        ScreenBreakService.reduceBreakTime(this, minutes)
        Toast.makeText(
            this,
            getString(R.string.emergency_reduced_toast, minutes),
            Toast.LENGTH_SHORT
        ).show()
    }

    companion object {
        private val BREAK_QUOTES = listOf(
            "远眺 6 米外景物 20 秒，让睫状肌彻底放松。",
            "放下手机，站起来喝口温水、活动一下肩颈。",
            "闭目养神几分钟，好视力比一条信息更重要。",
            "深呼吸，让大脑从信息流中抽离片刻。"
        )
    }
}
