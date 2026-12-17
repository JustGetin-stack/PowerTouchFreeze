package com.example.powertouchfreeze

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import com.example.powertouchfreeze.databinding.ActivityUnlockBinding

/**
 * Full-screen activity shown above the lock screen whenever the touch freeze is active.
 * Keeps the screen awake and launches BiometricPrompt (face, fingerprint, or device password)
 * when triggered by the second power button press.
 */
class UnlockActivity : AppCompatActivity() {

    private lateinit var binding: ActivityUnlockBinding
    private lateinit var biometricPrompt: BiometricPrompt
    private var promptActive = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreenWindow()

        binding = ActivityUnlockBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Block hardware/gesture Back navigation while frozen
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Intentionally ignored until authenticated
            }
        })

        setupBiometricPrompt()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureLockScreenWindow()
        handleIntent(intent)
    }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        // Consume all touches when frozen and not actively displaying BiometricPrompt
        if (!promptActive) {
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun handleIntent(intent: Intent) {
        val shouldPrompt = intent.getBooleanExtra(EXTRA_TRIGGER_BIOMETRIC, false)
        if (shouldPrompt) {
            binding.unlockStatusText.text = getString(R.string.unlock_prompt_message)
            showAuthenticationPrompt()
        } else {
            binding.unlockStatusText.text = getString(R.string.overlay_frozen_message)
        }
    }

    private fun configureLockScreenWindow() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setShowWhenLocked(true)
        setTurnScreenOn(true)

        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        keyguardManager.requestDismissKeyguard(this, null)
    }

    private fun setupBiometricPrompt() {
        val executor = ContextCompat.getMainExecutor(this)
        biometricPrompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    promptActive = false
                    notifyServiceUnlocked()
                    Toast.makeText(
                        this@UnlockActivity,
                        getString(R.string.toast_unlocked),
                        Toast.LENGTH_SHORT
                    ).show()
                    finish()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    promptActive = false
                    // Re-engage the touch freeze overlay if the user cancels or fails
                    if (FreezeStateManager.isFrozen) {
                        val reFreezeIntent = Intent(this@UnlockActivity, TouchFreezeService::class.java).apply {
                            action = TouchFreezeService.ACTION_FREEZE_NOW
                        }
                        ContextCompat.startForegroundService(this@UnlockActivity, reFreezeIntent)
                    }
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    Toast.makeText(
                        this@UnlockActivity,
                        getString(R.string.toast_auth_failed),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        )
    }

    private fun showAuthenticationPrompt() {
        if (promptActive) return

        val biometricManager = BiometricManager.from(this)
        val promptInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // BIOMETRIC_WEAK covers both Class 2 Face Unlock and Class 3 Fingerprint,
            // plus DEVICE_CREDENTIAL covers PIN, pattern, and password.
            val authenticators =
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL

            when (biometricManager.canAuthenticate(authenticators)) {
                BiometricManager.BIOMETRIC_SUCCESS -> {
                    BiometricPrompt.PromptInfo.Builder()
                        .setTitle(getString(R.string.biometric_title))
                        .setSubtitle(getString(R.string.biometric_subtitle))
                        .setAllowedAuthenticators(authenticators)
                        .build()
                }
                else -> {
                    Toast.makeText(this, getString(R.string.toast_no_security), Toast.LENGTH_LONG).show()
                    notifyServiceUnlocked()
                    finish()
                    return
                }
            }
        } else {
            @Suppress("DEPRECATION")
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.biometric_title))
                .setSubtitle(getString(R.string.biometric_subtitle))
                .setDeviceCredentialAllowed(true)
                .build()
        }

        promptActive = true
        biometricPrompt.authenticate(promptInfo)
    }

    private fun notifyServiceUnlocked() {
        val unlockIntent = Intent(this, TouchFreezeService::class.java).apply {
            action = TouchFreezeService.ACTION_UNLOCK_SUCCESS
        }
        startService(unlockIntent)
    }

    companion object {
        const val EXTRA_TRIGGER_BIOMETRIC = "extra_trigger_biometric"
    }
}
