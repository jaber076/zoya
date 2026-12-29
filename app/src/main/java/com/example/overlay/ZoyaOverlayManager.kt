package com.example.overlay

import android.content.Context
import com.example.live.ZoyaState

/**
 * Legacy floating orb overlay removed to slim APK size for the standalone Zoya Agents app.
 * Minimal compatibility stub retained solely for legacy unmounted service callers.
 */
object ZoyaOverlayManager {
    @Volatile
    var isAppInForeground: Boolean = true

    fun setServiceActive(context: Context, active: Boolean) = Unit
    fun onSleepModeChanged(context: Context, isSleeping: Boolean) = Unit
    fun updateState(state: ZoyaState) = Unit
    fun hide() = Unit
}
