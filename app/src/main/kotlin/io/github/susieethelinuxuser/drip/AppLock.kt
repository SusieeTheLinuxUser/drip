package io.github.susieethelinuxuser.drip

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What to do once Android says it is the owner. */
enum class OwnerWants { OPEN, TURN_ON, TURN_OFF }

/** Whether Drip is locked. Lives as long as the process, so a new process starts locked. */
class AppLock(private val app: Context) {
    private val prefs = app.getSharedPreferences("lock", Context.MODE_PRIVATE)
    private val on = MutableStateFlow(prefs.getBoolean("enabled", false))
    private val shut = MutableStateFlow(on.value)
    val enabled: StateFlow<Boolean> = on
    val locked: StateFlow<Boolean> = shut

    /** One automatic prompt each time it locks. After "cancel" the user taps the button. */
    private var prompted = false

    /** Kept here and not in the activity: the PIN screen of old versions stops Drip and can outlive its activity. */
    private var pending: OwnerWants? = null

    /** True when the phone itself has a PIN, pattern or password, which fingerprint and face need too. */
    fun canLock() = app.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    fun asking(wants: OwnerWants) {
        pending = wants
    }

    fun cancelled() {
        pending = null
    }

    /** A new process forgets the question, but the owner did answer. */
    fun passed() {
        when (pending) {
            OwnerWants.TURN_ON -> turn(true)
            OwnerWants.TURN_OFF -> turn(false)
            OwnerWants.OPEN, null -> Unit
        }
        pending = null
        shut.value = false
    }

    fun turn(enable: Boolean) {
        prefs.edit { putBoolean("enabled", enable) }
        on.value = enable
        if (!enable) shut.value = false
    }

    fun left() {
        if (!on.value || shut.value) return
        prompted = false
        shut.value = true
    }

    /** Returns true when the prompt should open by itself. */
    fun arrived(): Boolean {
        // Removing the phone's screen lock needs its PIN. Without one nobody could ever open Drip again.
        if (shut.value && !canLock()) shut.value = false
        return (shut.value && !prompted && pending == null).also { if (it) prompted = true }
    }
}

/** Asks Android to check the owner. Must be created before the activity starts. */
class OwnerCheck(private val activity: ComponentActivity, private val lock: () -> AppLock) {
    private val oldScreen = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) lock().passed() else lock().cancelled()
    }

    fun ask(wants: OwnerWants) {
        val lock = lock()
        lock.asking(wants)
        val title = activity.getString(R.string.lock_prompt)
        if (Build.VERSION.SDK_INT < 29) {
            // Before Android 10 the fingerprint prompt could not fall back to the PIN.
            @Suppress("DEPRECATION")
            val screen = activity.getSystemService(KeyguardManager::class.java)?.createConfirmDeviceCredentialIntent(title, null)
            if (screen == null) lock.cancelled() else oldScreen.launch(screen)
            return
        }
        val prompt = BiometricPrompt.Builder(activity).setTitle(title)
        if (Build.VERSION.SDK_INT >= 30) {
            prompt.setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION")
            prompt.setDeviceCredentialAllowed(true)
        }
        prompt.build().authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = lock.passed()
            override fun onAuthenticationError(code: Int, message: CharSequence?) = lock.cancelled()
        })
    }
}

/** Keeps amounts out of the picture that Android shows in the list of recent apps. */
internal fun Activity.hideFromRecents(hide: Boolean) {
    if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!hide)
    else if (hide) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
}
