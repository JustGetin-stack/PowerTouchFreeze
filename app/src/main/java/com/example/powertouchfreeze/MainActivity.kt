package com.example.powertouchfreeze

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.powertouchfreeze.databinding.ActivityMainBinding
import kotlinx.coroutines.launch

/**
 * Main control panel for granting permissions and arming/disarming the TouchFreezeService.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            updatePermissionUI()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnGrantOverlay.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        binding.btnGrantNotifications.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        binding.btnToggleArm.setOnClickListener {
            if (FreezeStateManager.isArmed) {
                sendServiceAction(TouchFreezeService.ACTION_STOP_DISARM, startForeground = false)
            } else {
                if (!Settings.canDrawOverlays(this)) {
                    Toast.makeText(this, R.string.toast_need_overlay, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                sendServiceAction(TouchFreezeService.ACTION_START_ARM, startForeground = true)
            }
        }

        binding.btnFreezeNow.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, R.string.toast_need_overlay, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            sendServiceAction(TouchFreezeService.ACTION_FREEZE_NOW, startForeground = true)
        }

        observeStatus()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionUI()
    }

    private fun observeStatus() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                FreezeStateManager.status.collect { status ->
                    when (status) {
                        FreezeStateManager.Status.DISARMED -> {
                            binding.statusBadge.text = getString(R.string.status_disarmed)
                            binding.btnToggleArm.text = getString(R.string.btn_arm)
                            binding.btnToggleArm.isEnabled = true
                        }
                        FreezeStateManager.Status.ARMED -> {
                            binding.statusBadge.text = getString(R.string.status_armed)
                            binding.btnToggleArm.text = getString(R.string.btn_disarm)
                            binding.btnToggleArm.isEnabled = true
                        }
                        FreezeStateManager.Status.FROZEN -> {
                            binding.statusBadge.text = getString(R.string.status_frozen)
                            binding.btnToggleArm.text = getString(R.string.btn_locked)
                            binding.btnToggleArm.isEnabled = false
                        }
                        FreezeStateManager.Status.UNLOCKING -> {
                            binding.statusBadge.text = getString(R.string.status_unlocking)
                            binding.btnToggleArm.text = getString(R.string.btn_locked)
                            binding.btnToggleArm.isEnabled = false
                        }
                    }
                }
            }
        }
    }

    private fun updatePermissionUI() {
        val hasOverlay = Settings.canDrawOverlays(this)
        binding.btnGrantOverlay.isEnabled = !hasOverlay
        binding.btnGrantOverlay.text =
            if (hasOverlay) getString(R.string.perm_overlay_granted)
            else getString(R.string.perm_overlay_grant)

        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        binding.btnGrantNotifications.isEnabled = !hasNotif
        binding.btnGrantNotifications.text =
            if (hasNotif) getString(R.string.perm_notif_granted)
            else getString(R.string.perm_notif_grant)
    }

    private fun sendServiceAction(action: String, startForeground: Boolean) {
        val intent = Intent(this, TouchFreezeService::class.java).apply {
            this.action = action
        }
        if (startForeground) {
            ContextCompat.startForegroundService(this, intent)
        } else {
            startService(intent)
        }
    }
}
