# PowerTouchFreeze (Android / Kotlin)

A native Android (Kotlin) app that freezes screen touch input when the Power button is pressed, keeps the screen awake, and requires **Power button + Face Unlock / Fingerprint / PIN / Password** to unfreeze.

## Technical Reality: Android OS & `android.jar`

- **Language:** Kotlin (native Android) is the right language. No programming language (Java, Kotlin, C++, Rust) can bypass Android's OS-level security sandbox.
- **Hidden `android.jar` on GitHub:** Using a modified `android.jar` with hidden AOSP APIs only exposes method signatures at **compile time**. On a standard non-rooted Android phone, the OS still blocks third-party apps from intercepting/consuming `KEYCODE_POWER` or calling `PowerManager.goToSleep()`/`PhoneWindowManager` directly.
- **How this app solves it on stock (non-rooted) Android:**
  1. Runs a `ForegroundService` (`specialUse`) listening for `Intent.ACTION_SCREEN_OFF`.
  2. When the Power button is pressed while **Armed**, it immediately acquires a screen wake lock (`ACQUIRE_CAUSES_WAKEUP`), attaches a full-screen `TYPE_APPLICATION_OVERLAY` touch-blocking shield, and launches `UnlockActivity` with `setShowWhenLocked(true)`, `setTurnScreenOn(true)`, and `FLAG_KEEP_SCREEN_ON`.
  3. On the **second** Power button press while **Frozen**, it lifts the overlay temporarily and launches `BiometricPrompt` configured with `BIOMETRIC_WEAK or DEVICE_CREDENTIAL` (Android 11+) or `setDeviceCredentialAllowed(true)` (Android 9–10), supporting **Face Unlock, Fingerprint, PIN, Pattern, and Password**.
  4. On successful authentication, the touch freeze is lifted and the phone returns to **Armed** mode.

> **Known Stock-Android Limitation:** The screen may blink off briefly (~0.3–1.0s) when the Power button is pressed before the wake lock and `UnlockActivity` bring it right back on. Completely eliminating that blink requires system/OEM signing or root (Xposed/Magisk module hooking `PhoneWindowManager`).

## Build & Run in Android Studio

1. Extract this archive and open the `PowerTouchFreeze` folder in **Android Studio** (Ladybug or newer).
2. Let Gradle sync (it downloads `androidx.biometric:biometric:1.1.0` and Material 3 dependencies).
3. Connect an Android 9+ (API 28–35) physical device with a **screen lock + fingerprint/face unlock** configured.
4. Click **Run**.
5. Grant **Display Over Other Apps** and **Notification** permissions, then tap **Arm Power Button Freeze**.

## Emergency Recovery (if testing on an emulator/device)

If you ever need to force-stop the freeze while developing via USB:

```bash
adb shell am force-stop com.example.powertouchfreeze
```
