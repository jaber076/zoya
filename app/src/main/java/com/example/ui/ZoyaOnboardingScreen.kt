package com.example.ui

import android.content.Context

object ZoyaOnboardingPrefs {
    private const val PREFS_NAME = "ZoyaPrefs"
    private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed_v4"
    private const val KEY_PENDING_BOSS_WELCOME = "pending_boss_welcome"
    private const val KEY_WELCOME_VARIANT_INDEX = "zoya_welcome_variant_idx"

    fun isCompleted(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ONBOARDING_COMPLETED, false)
    }

    fun markCompleted(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ONBOARDING_COMPLETED, true)
            .apply()
    }

    fun markPendingBossWelcome(context: Context, pending: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PENDING_BOSS_WELCOME, pending)
            .apply()
    }

    fun consumePendingBossWelcome(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val pending = prefs.getBoolean(KEY_PENDING_BOSS_WELCOME, false)
        if (pending) {
            prefs.edit().putBoolean(KEY_PENDING_BOSS_WELCOME, false).apply()
        }
        return pending
    }

    fun nextWelcomeVariant(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getInt(KEY_WELCOME_VARIANT_INDEX, 0).coerceAtLeast(0) % 3
        prefs.edit().putInt(KEY_WELCOME_VARIANT_INDEX, (current + 1) % 3).apply()
        return current
    }
}
