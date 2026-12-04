package com.example.security

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.UserHandle
import android.util.Log
import com.example.features.ZoyaIntruderSelfieManager

class ZoyaDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Log.i(TAG, "Zoya Device Admin enabled for Intruder Selfie watch-login")
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Log.i(TAG, "Zoya Device Admin disabled")
    }

    override fun onPasswordFailed(context: Context, intent: Intent, user: UserHandle) {
        ZoyaIntruderSelfieManager.onPasswordFailedAttempt(
            context = context.applicationContext,
            sourceLabel = "Wrong PIN / Password"
        )
    }

    @Deprecated("Deprecated in Java")
    override fun onPasswordFailed(context: Context, intent: Intent) {
        ZoyaIntruderSelfieManager.onPasswordFailedAttempt(
            context = context.applicationContext,
            sourceLabel = "Wrong PIN / Password"
        )
    }

    override fun onPasswordSucceeded(context: Context, intent: Intent, user: UserHandle) {
        ZoyaIntruderSelfieManager.onDeviceUnlocked(context.applicationContext)
    }

    @Deprecated("Deprecated in Java")
    override fun onPasswordSucceeded(context: Context, intent: Intent) {
        ZoyaIntruderSelfieManager.onDeviceUnlocked(context.applicationContext)
    }

    companion object {
        private const val TAG = "ZoyaDeviceAdmin"

        fun componentName(context: Context): ComponentName {
            return ComponentName(context.applicationContext, ZoyaDeviceAdminReceiver::class.java)
        }

        fun isDeviceAdminActive(context: Context): Boolean {
            return try {
                val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                dpm?.isAdminActive(componentName(context)) == true
            } catch (_: Exception) {
                false
            }
        }

        fun createEnableAdminIntent(context: Context): Intent {
            return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, componentName(context))
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Keu tomar phone-e bhul password, PIN ba pattern dile Zoya chupchap front camera diye tar intruder selfie tule rakhbe."
                )
            }
        }
    }
}
