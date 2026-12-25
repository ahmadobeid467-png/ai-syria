package com.aisyria.app.util

import android.content.Context

object SettingsStore {
    private const val PREFS = "ai_syria_settings"
    private const val KEY_API = "github_pat"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun apiKey(context: Context): String =
        prefs(context).getString(KEY_API, "") ?: ""

    fun setApiKey(context: Context, value: String) {
        prefs(context).edit().putString(KEY_API, value.trim()).apply()
    }
}
