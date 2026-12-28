package com.example

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.example.ui.ZoyaAgentTeamScreen
import com.example.ui.theme.MyApplicationTheme

import android.content.Intent
import com.example.agents.LivePlatformConnectors

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        requestHighRefreshRateDisplay()
        LivePlatformConnectors.ensureLoaded(this)
        LivePlatformConnectors.handleOAuthRedirectUri(this, intent?.data)

        setContent {
            MyApplicationTheme(darkTheme = true) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    ZoyaAgentTeamScreen()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        LivePlatformConnectors.handleOAuthRedirectUri(this, intent.data)
    }

    override fun onResume() {
        super.onResume()
        requestHighRefreshRateDisplay()
        LivePlatformConnectors.refreshStatus(this)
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
