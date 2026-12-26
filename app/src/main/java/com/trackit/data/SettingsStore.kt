package com.trackit.data

import android.content.Context
import android.content.SharedPreferences

object SettingsStore {
    private const val PREFS_NAME = "trackit_settings"

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getAllowedSenders(context: Context): Set<String> =
        prefs(context).getStringSet("allowed_senders", emptySet()) ?: emptySet()

    fun addAllowedSender(context: Context, sender: String) {
        val set = getAllowedSenders(context).toMutableSet()
        set.add(sender)
        prefs(context).edit().putStringSet("allowed_senders", set).apply()
    }

    fun removeAllowedSender(context: Context, sender: String) {
        val set = getAllowedSenders(context).toMutableSet()
        set.remove(sender)
        prefs(context).edit().putStringSet("allowed_senders", set).apply()
    }

    fun isSmsAutoSyncEnabled(context: Context): Boolean =
        prefs(context).getBoolean("sms_auto_sync", true)

    fun setSmsAutoSyncEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("sms_auto_sync", enabled).apply()
    }

    fun getTheme(context: Context): String = prefs(context).getString("theme", "system") ?: "system"

    fun setTheme(context: Context, theme: String) {
        prefs(context).edit().putString("theme", theme).apply()
    }
}
