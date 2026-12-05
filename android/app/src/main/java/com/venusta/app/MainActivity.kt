package com.venusta.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.venusta.app.data.PrivacyPreferences
import com.venusta.app.ui.FinanceApp
import com.venusta.app.ui.FrameRateRoot
import com.venusta.app.ui.cleanupSensitiveCaches
import com.venusta.app.ui.theme.VenustaTheme

class MainActivity : FragmentActivity() {
    private var venustaLink by mutableStateOf<VenustaLink?>(null)
    private var unlocked by mutableStateOf(false)
    private var privacy = PrivacyPreferences()
    private var backgroundedAtElapsed: Long? = null
    private var promptOpen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        venustaLink = parseVenustaLink(intent?.dataString)
        cleanupSensitiveCaches(applicationContext)
        PaymentReminderScheduler.schedule(applicationContext)
        enableEdgeToEdge()
        setContent {
            val financeViewModel: FinanceViewModel = viewModel()
            val state by financeViewModel.state.collectAsStateWithLifecycle()
            SideEffect { applyPrivacy(state.privacy) }
            VenustaTheme(state.baseTheme, state.colorTheme) {
                FrameRateRoot {
                    if (state.privacy.appLockEnabled && !unlocked) {
                        LockedFinanceScreen(::requestUnlock)
                    } else {
                        FinanceApp(financeViewModel, venustaLink) { venustaLink = null }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        venustaLink = parseVenustaLink(intent.dataString)
    }

    override fun onStart() {
        super.onStart()
        val leftAt = backgroundedAtElapsed
        if (privacy.appLockEnabled && leftAt != null &&
            SystemClock.elapsedRealtime() - leftAt >= privacy.relockAfterSeconds * 1_000L) {
            unlocked = false
        }
        backgroundedAtElapsed = null
        if (privacy.appLockEnabled && !unlocked) requestUnlock()
    }

    override fun onStop() {
        backgroundedAtElapsed = SystemClock.elapsedRealtime()
        cleanupSensitiveCaches(applicationContext)
        super.onStop()
    }

    private fun applyPrivacy(updated: PrivacyPreferences) {
        val wasEnabled = privacy.appLockEnabled
        privacy = updated
        if (!updated.appLockEnabled) unlocked = true
        else if (!wasEnabled) {
            unlocked = false
            requestUnlock()
        }
        if (updated.blockScreenshots) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!updated.hideInRecents)
    }

    private fun requestUnlock() {
        if (!privacy.appLockEnabled || unlocked || promptOpen || isFinishing) return
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) return
        promptOpen = true
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                promptOpen = false
                unlocked = true
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                promptOpen = false
            }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Venusta")
                .setSubtitle("Use your fingerprint, face, PIN, pattern, or password")
                .setAllowedAuthenticators(authenticators)
                .build()
        )
    }
}

@androidx.compose.runtime.Composable
private fun LockedFinanceScreen(onUnlock: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text("Venusta is locked", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onUnlock) { Text("Unlock") }
    }
}
