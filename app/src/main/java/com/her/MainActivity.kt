package com.her

import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.view.WindowManager
import android.view.animation.PathInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.her.ui.HerApp
import com.her.ui.HerViewModel
import com.her.ui.components.HerButton
import com.her.ui.theme.HerTheme
import com.her.notify.Notifier

class MainActivity : ComponentActivity() {
    private val vm: HerViewModel by viewModels()

    /** The unlock prompt is up; it can stop this activity without them leaving. */
    private var prompting = false

    /** Ask by itself once per lock; after a cancel they tap Unlock. */
    private var askOnResume = true

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Hold the splash until the profile row is known, so the first frame is the right stage.
        splash.setKeepOnScreenCondition { vm.profile.value == null }
        splash.setOnExitAnimationListener { provider ->
            // Hand off to the loading orb: the icon swells away while the ground dissolves.
            provider.iconView.animate()
                .scaleX(1.2f)
                .scaleY(1.2f)
                .alpha(0f)
                .setDuration(SPLASH_EXIT_MS)
                .setInterpolator(EmphasizedAccelerate)
                .start()
            provider.view.animate()
                .alpha(0f)
                .setDuration(SPLASH_EXIT_MS)
                .setInterpolator(EmphasizedDecelerate)
                .withEndAction { provider.remove() }
                .start()
        }
        enableEdgeToEdge()
        // A rotation starts her again with the same share, which is already waiting.
        if (savedInstanceState == null) handleShare(intent)
        setContent {
            HerTheme {
                val locked by vm.locked.collectAsState()
                val appLock = vm.settings.collectAsState().value.appLock
                LaunchedEffect(appLock) { hideFromRecents(appLock) }
                Box {
                    // Covered, not removed: the open tab and an unsent draft are still there after unlocking.
                    Box(if (locked) Modifier.clearAndSetSemantics {} else Modifier) { HerApp(vm) }
                    if (locked) {
                        Box(
                            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                                .clickable(interactionSource = null, indication = null) {},
                            contentAlignment = Alignment.Center,
                        ) { HerButton(stringResource(R.string.app_lock_unlock), onClick = ::askToUnlock) }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Notifier.clearSeenNotifications(this)
        if (vm.locked.value && askOnResume && !prompting) {
            askOnResume = false
            askToUnlock()
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vm.finishOutside()
        // ponytail: locks on every leave, even a trip to the dialer she opened; add a grace period if that annoys.
        if (!isChangingConfigurations && !prompting) {
            vm.lock()
            askOnResume = true
        }
    }

    private fun askToUnlock() {
        if (prompting) return
        // With no screen lock left on the phone there is nothing to check, and they must not be locked out of their own data.
        if (!getSystemService(KeyguardManager::class.java).isDeviceSecure) return vm.unlock()
        val prompt = BiometricPrompt.Builder(this).setTitle(getString(R.string.app_lock_prompt)).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            else @Suppress("DEPRECATION") setDeviceCredentialAllowed(true)
        }.build()
        prompting = true
        prompt.authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                prompting = false
                vm.unlock()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                prompting = false
            }
        })
    }

    /** Recents shows a blank card instead of her. Before Android 13 that takes FLAG_SECURE, which also blocks screenshots. */
    private fun hideFromRecents(hide: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(!hide)
        else if (hide) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    @Suppress("DEPRECATION") // the typed overloads are API 33+
    private fun handleShare(intent: Intent?) {
        // A file comes as a stream, whatever its type (a .txt file is text/plain too); words and links come as text.
        val files: List<android.net.Uri> = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<android.net.Uri>(Intent.EXTRA_STREAM).orEmpty()
            else -> return
        }
        if (files.isNotEmpty()) {
            // Several files share one broad type (image/*, */*), so each is read by its own.
            vm.attach(files, intent.type?.takeIf { files.size == 1 && '*' !in it })
            return
        }
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        if (text.isNotBlank()) vm.consumeShare(text)
    }

    private companion object {
        const val SPLASH_EXIT_MS = 320L
        val EmphasizedAccelerate = PathInterpolator(0.3f, 0f, 0.8f, 0.15f)
        val EmphasizedDecelerate = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
    }
}
