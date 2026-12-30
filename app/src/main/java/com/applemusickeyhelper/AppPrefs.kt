package com.applemusickeyhelper

import android.content.Context

object AppPrefs {
    private const val PREFS_NAME = "applemusic_keyhelper_prefs"
    const val KEY_IS_ONBOARDING_DONE = "is_onboarding_done"
    const val KEY_CONFIG_JSON = "key_helper_config_json"
    private const val KEY_LEGACY_SEEK_UI_FALLBACK = "enable_seek_ui_fallback"

    @Volatile
    private var cachedRawJson: String? = null

    @Volatile
    private var cachedConfig: KeyHelperConfig? = null

    fun isOnboardingDone(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_IS_ONBOARDING_DONE, false)
    }

    fun setOnboardingDone(context: Context, done: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_IS_ONBOARDING_DONE, done)
            .apply()
    }

    fun loadConfig(context: Context): KeyHelperConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CONFIG_JSON, null)
        if (raw == null) {
            // Migrate legacy seek fallback flag if present on upgrade,
            // and pre-check installed priority media apps as default.
            val legacySeekFallback = prefs.getBoolean(KEY_LEGACY_SEEK_UI_FALLBACK, true)
            val initialConfig = KeyHelperConfig(
                enableSeekUiFallback = legacySeekFallback,
                mediaWhitelist = AppHelperUtils.getDefaultMediaWhitelist(context)
            )
            saveConfig(context, initialConfig)
            return initialConfig
        }

        val currentCached = cachedConfig
        if (currentCached != null && cachedRawJson == raw) {
            return currentCached
        }

        val parsed = try {
            KeyHelperConfig.fromJson(raw)
        } catch (_: Exception) {
            KeyHelperConfig(mediaWhitelist = AppHelperUtils.getDefaultMediaWhitelist(context))
        }
        cachedRawJson = raw
        cachedConfig = parsed
        return parsed
    }

    fun saveConfig(context: Context, config: KeyHelperConfig) {
        val raw = config.toJson()
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CONFIG_JSON, raw)
            .apply()
        cachedRawJson = raw
        cachedConfig = config
    }
}
