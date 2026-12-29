package com.example.screenbreak

import android.Manifest
import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.screenbreak.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: ScreenBreakPrefs
    private lateinit var devicePolicyManager: DevicePolicyManager
    private lateinit var powerManager: PowerManager

    private var isReceiverRegistered = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        refreshPermissionStatus()
    }

    private val deviceAdminLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        refreshPermissionStatus()
    }

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == ScreenBreakService.ACTION_STATUS_UPDATED) {
                refreshServiceStatus()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = ScreenBreakPrefs(this)
        devicePolicyManager = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager

        setupInputs()
        setupListeners()

        ContextCompat.registerReceiver(
            this,
            statusReceiver,
            IntentFilter(ScreenBreakService.ACTION_STATUS_UPDATED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        isReceiverRegistered = true
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStatus()
        refreshServiceStatus()
    }

    override fun onDestroy() {
        if (isReceiverRegistered) {
            unregisterReceiver(statusReceiver)
            isReceiverRegistered = false
        }
        super.onDestroy()
    }

    private fun setupInputs() {
        binding.etWorkMinutes.setText(prefs.workLimitMinutes.toString())
        binding.etBreakMinutes.setText(prefs.breakDurationMinutes.toString())
        binding.switchStrictLock.isChecked = prefs.strictLockDuringBreak
        binding.switchAllowEmergency.isChecked = prefs.allowEmergencyMode
    }

    private fun setupListeners() {
        binding.btnToggleService.setOnClickListener {
            if (prefs.isEnabled) {
                ScreenBreakService.stop(this)
                prefs.isEnabled = false
                refreshServiceStatus()
            } else {
                if (!isDeviceAdminActive()) {
                    Toast.makeText(this, R.string.need_device_admin_first, Toast.LENGTH_SHORT).show()
                    requestDeviceAdmin()
                    return@setOnClickListener
                }
                saveSettingsFromInputs()
                ScreenBreakService.start(this)
                prefs.isEnabled = true
                refreshServiceStatus()
            }
        }

        binding.btnSaveSettings.setOnClickListener {
            saveSettingsFromInputs()
            Toast.makeText(this, R.string.settings_saved, Toast.LENGTH_SHORT).show()
            refreshServiceStatus()
        }

        binding.btnResetTimer.setOnClickListener {
            if (prefs.isEnabled) {
                ScreenBreakService.resetTimer(this)
            } else {
                prefs.resetCycle()
            }
            refreshServiceStatus()
            Toast.makeText(this, R.string.timer_reset_toast, Toast.LENGTH_SHORT).show()
        }

        binding.btnTestBreak.setOnClickListener {
            if (!isDeviceAdminActive()) {
                Toast.makeText(this, R.string.need_device_admin_first, Toast.LENGTH_SHORT).show()
                requestDeviceAdmin()
                return@setOnClickListener
            }
            saveSettingsFromInputs()
            ScreenBreakService.triggerTestBreak(this)
        }

        binding.switchStrictLock.setOnCheckedChangeListener { _, isChecked ->
            prefs.strictLockDuringBreak = isChecked
        }

        binding.switchAllowEmergency.setOnCheckedChangeListener { _, isChecked ->
            prefs.allowEmergencyMode = isChecked
        }

        binding.btnGrantAdmin.setOnClickListener { requestDeviceAdmin() }
        binding.btnGrantNotification.setOnClickListener { requestNotificationPermission() }
        binding.btnGrantOverlay.setOnClickListener { requestOverlayPermission() }
        binding.btnGrantBattery.setOnClickListener { requestIgnoreBatteryOptimization() }
    }

    private fun saveSettingsFromInputs() {
        val workMin = binding.etWorkMinutes.text.toString().toIntOrNull()?.coerceIn(1, 360)
            ?: ScreenBreakPrefs.DEFAULT_WORK_MINUTES
        val breakMin = binding.etBreakMinutes.text.toString().toIntOrNull()?.coerceIn(1, 120)
            ?: ScreenBreakPrefs.DEFAULT_BREAK_MINUTES

        prefs.workLimitMinutes = workMin
        prefs.breakDurationMinutes = breakMin
        prefs.strictLockDuringBreak = binding.switchStrictLock.isChecked
        prefs.allowEmergencyMode = binding.switchAllowEmergency.isChecked

        binding.etWorkMinutes.setText(workMin.toString())
        binding.etBreakMinutes.setText(breakMin.toString())
    }

    private fun refreshServiceStatus() {
        val enabled = prefs.isEnabled
        if (enabled) {
            binding.btnToggleService.text = getString(R.string.btn_stop_service)
        } else {
            binding.btnToggleService.text = getString(R.string.btn_start_service)
        }

        if (!enabled) {
            binding.tvStatusTitle.text = getString(R.string.status_stopped)
            binding.tvStatusDetail.text = getString(
                R.string.status_stopped_detail,
                prefs.workLimitMinutes,
                prefs.breakDurationMinutes
            )
            binding.progressWork.progress = 0
            return
        }

        if (prefs.isInBreak) {
            val remainingMs = (prefs.breakEndTimeMillis - System.currentTimeMillis()).coerceAtLeast(0L)
            binding.tvStatusTitle.text = getString(R.string.status_breaking)
            binding.tvStatusDetail.text = getString(
                R.string.status_breaking_detail,
                ScreenBreakService.formatDuration(remainingMs)
            )
            binding.progressWork.max = 100
            binding.progressWork.progress = 100
        } else {
            val usedMs = prefs.accumulatedWorkMillis
            val limitMs = (prefs.workLimitMinutes * 60_000L).coerceAtLeast(1L)
            binding.tvStatusTitle.text = getString(R.string.status_monitoring)
            binding.tvStatusDetail.text = getString(
                R.string.status_monitoring_detail,
                ScreenBreakService.formatDuration(usedMs),
                ScreenBreakService.formatDuration(limitMs)
            )
            binding.progressWork.max = 100
            binding.progressWork.progress = ((usedMs * 100L) / limitMs).toInt().coerceIn(0, 100)
        }
    }

    private fun refreshPermissionStatus() {
        val adminOk = isDeviceAdminActive()
        binding.tvAdminStatus.text = if (adminOk) {
            getString(R.string.perm_granted)
        } else {
            getString(R.string.perm_not_granted)
        }
        binding.btnGrantAdmin.isEnabled = !adminOk

        val notifOk = isNotificationPermissionGranted()
        binding.tvNotificationStatus.text = if (notifOk) {
            getString(R.string.perm_granted)
        } else {
            getString(R.string.perm_not_granted)
        }
        binding.btnGrantNotification.isEnabled = !notifOk

        val overlayOk = Settings.canDrawOverlays(this)
        binding.tvOverlayStatus.text = if (overlayOk) {
            getString(R.string.perm_granted)
        } else {
            getString(R.string.perm_not_granted)
        }
        binding.btnGrantOverlay.isEnabled = !overlayOk

        val batteryOk = powerManager.isIgnoringBatteryOptimizations(packageName)
        binding.tvBatteryStatus.text = if (batteryOk) {
            getString(R.string.perm_granted)
        } else {
            getString(R.string.perm_not_granted)
        }
        binding.btnGrantBattery.isEnabled = !batteryOk
    }

    private fun isDeviceAdminActive(): Boolean {
        return devicePolicyManager.isAdminActive(ScreenLockAdminReceiver.getComponentName(this))
    }

    private fun isNotificationPermissionGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun requestDeviceAdmin() {
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(
                DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                ScreenLockAdminReceiver.getComponentName(this@MainActivity)
            )
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                getString(R.string.device_admin_description)
            )
        }
        deviceAdminLauncher.launch(intent)
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimization() {
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }
}
