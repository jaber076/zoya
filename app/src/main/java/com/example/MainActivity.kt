package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.license.ZoyaLicenseController
import com.example.notifications.ZoyaNotificationHelper
import com.example.overlay.ZoyaOverlayManager
import com.example.ui.ZoyaLicenseGateRoot
import com.example.ui.ZoyaOnboardingPrefs
import com.example.ui.ZoyaOnboardingScreen
import com.example.ui.ZoyaScreen
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var openNotificationsTrigger by mutableIntStateOf(0)
    private var openIntruderVaultTrigger by mutableIntStateOf(0)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.entries.all { it.value }
        if (allGranted) {
            Log.i("ZoyaDiagnostic", "All permissions granted.")
        } else {
            Log.w("ZoyaDiagnostic", "Some permissions denied.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        requestHighRefreshRateDisplay()

        if (intent?.getBooleanExtra(ZoyaNotificationHelper.EXTRA_OPEN_NOTIFICATIONS, false) == true) {
            openNotificationsTrigger++
        }
        if (intent?.getBooleanExtra(ZoyaNotificationHelper.EXTRA_OPEN_INTRUDER_VAULT, false) == true) {
            openIntruderVaultTrigger++
        }

        val integrityStatus = com.example.security.ZoyaIntegrityGuard.verify(applicationContext)
        if (integrityStatus.isTrusted) {
            ZoyaLicenseController.startLaunchVerification(applicationContext)
            if (!ZoyaOnboardingPrefs.isCompleted(applicationContext)) {
                com.example.live.VoicePreviewPlayer.warmUpWelcomeAudio(applicationContext)
            }
        }

        setContent {
            var onboardingDone by remember {
                mutableStateOf(ZoyaOnboardingPrefs.isCompleted(applicationContext))
            }

            MyApplicationTheme(darkTheme = true) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    if (!integrityStatus.isTrusted) {
                        androidx.compose.foundation.layout.Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = androidx.compose.ui.Alignment.Center
                        ) {
                            androidx.compose.foundation.layout.Column(
                                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(28.dp)
                            ) {
                                androidx.compose.material3.Text(
                                    text = "Security Alert",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                                androidx.compose.material3.Text(
                                    text = integrityStatus.reason
                                        ?: "Unofficial or modified APK detected. Please install the official Zoya app.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    } else if (!onboardingDone) {
                        ZoyaOnboardingScreen(
                            onCompleted = {
                                ZoyaOnboardingPrefs.markCompleted(applicationContext)
                                onboardingDone = true
                            }
                        )
                    } else {
                        ZoyaLicenseGateRoot { accessMode ->
                            ZoyaScreen(
                                openNotificationsTrigger = openNotificationsTrigger,
                                openIntruderVaultTrigger = openIntruderVaultTrigger,
                                accessMode = accessMode
                            )
                        }
                    }
                }
            }
        }

        // Run notification channel setup off the UI thread so first frame commits immediately
        lifecycleScope.launch(Dispatchers.IO) {
            ZoyaNotificationHelper.ensureUpdatesChannel(applicationContext)
            ZoyaNotificationHelper.ensureSecurityChannel(applicationContext)
        }

        // Launch runtime permission sheet only after MainActivity finishes its initial frame
        // and only if first-time voice-guided onboarding is already completed.
        if (ZoyaOnboardingPrefs.isCompleted(applicationContext)) {
            lifecycleScope.launch {
                delay(450L)
                checkPermissions()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(ZoyaNotificationHelper.EXTRA_OPEN_NOTIFICATIONS, false)) {
            openNotificationsTrigger++
        }
        if (intent.getBooleanExtra(ZoyaNotificationHelper.EXTRA_OPEN_INTRUDER_VAULT, false)) {
            openIntruderVaultTrigger++
        }
    }

    override fun onStart() {
        super.onStart()
        ZoyaOverlayManager.onAppForegroundChanged(this, inForeground = true)
        com.example.overlay.ZoyaChargingAnimationManager.registerForegroundMonitor(this)
    }

    override fun onResume() {
        super.onResume()
        requestHighRefreshRateDisplay()
        ZoyaOverlayManager.onAppForegroundChanged(this, inForeground = true)
        ZoyaLicenseController.refreshLiveStatus(applicationContext, force = false)
    }

    override fun onStop() {
        super.onStop()
        com.example.overlay.ZoyaChargingAnimationManager.unregisterForegroundMonitor(this)
        if (!isChangingConfigurations) {
            ZoyaOverlayManager.onAppForegroundChanged(this, inForeground = false)
        }
    }

    private fun checkPermissions() {
        if (isFinishing || isDestroyed) return
        val permissions = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun requestHighRefreshRateDisplay() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                val win = window ?: return
                val params = win.attributes
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    params.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    } else {
                        android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                val currentDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    display
                } else {
                    @Suppress("DEPRECATION")
                    windowManager.defaultDisplay
                }
                if (currentDisplay != null) {
                    val activeMode = currentDisplay.mode
                    val bestMode = currentDisplay.supportedModes
                        .filter {
                            it.physicalWidth == activeMode.physicalWidth &&
                                it.physicalHeight == activeMode.physicalHeight
                        }
                        .maxByOrNull { it.refreshRate }

                    if (bestMode != null) {
                        params.preferredDisplayModeId = bestMode.modeId
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            params.preferredRefreshRate = bestMode.refreshRate
                        }
                    }
                }
                win.attributes = params
            }
        }
    }
}
