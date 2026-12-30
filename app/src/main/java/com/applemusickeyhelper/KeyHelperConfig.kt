package com.applemusickeyhelper

import org.json.JSONArray
import org.json.JSONObject

data class KeyHelperConfig(
    val enableHomeStarLaunch: Boolean = true,
    val enableHomePoundManner: Boolean = true,
    val showMannerModeToast: Boolean = true,
    val enableMediaControl: Boolean = true,
    val enablePageScroll: Boolean = false,
    val pauseWhenImeVisible: Boolean = true,
    val enableSeekUiFallback: Boolean = true,
    val longPressTimeoutMs: Long = 500L,
    val seekStepMs: Long = DEFAULT_SEEK_STEP_MS,
    val pageScrollAmountPercent: Int = DEFAULT_PAGE_SCROLL_PERCENT,
    val mediaWhitelist: Set<String> = setOf(APPLE_MUSIC_PACKAGE),
    val scrollWhitelist: Set<String> = emptySet(),
    val homeStarTargetPackage: String = APPLE_MUSIC_PACKAGE
) {
    fun toJson(): String {
        val root = JSONObject()
        root.put("enableHomeStarLaunch", enableHomeStarLaunch)
        root.put("enableHomePoundManner", enableHomePoundManner)
        root.put("showMannerModeToast", showMannerModeToast)
        root.put("enableMediaControl", enableMediaControl)
        root.put("enablePageScroll", enablePageScroll)
        root.put("pauseWhenImeVisible", pauseWhenImeVisible)
        root.put("enableSeekUiFallback", enableSeekUiFallback)
        root.put("longPressTimeoutMs", longPressTimeoutMs.coerceIn(MIN_LONG_PRESS_MS, MAX_LONG_PRESS_MS))
        root.put("seekStepMs", seekStepMs.coerceIn(MIN_SEEK_STEP_MS, MAX_SEEK_STEP_MS))
        root.put(
            "pageScrollAmountPercent",
            pageScrollAmountPercent.coerceIn(MIN_PAGE_SCROLL_PERCENT, MAX_PAGE_SCROLL_PERCENT)
        )
        root.put("mediaWhitelist", JSONArray(mediaWhitelist.filter { it.isNotBlank() }.sorted()))
        root.put("scrollWhitelist", JSONArray(scrollWhitelist.filter { it.isNotBlank() }.sorted()))
        root.put("homeStarTargetPackage", homeStarTargetPackage.ifBlank { APPLE_MUSIC_PACKAGE })
        return root.toString(2)
    }

    companion object {
        const val APPLE_MUSIC_PACKAGE = "com.apple.android.music"
        const val MIN_LONG_PRESS_MS = 300L
        const val MAX_LONG_PRESS_MS = 1000L
        const val MIN_SEEK_STEP_SEC = 1
        const val MAX_SEEK_STEP_SEC = 10
        const val DEFAULT_SEEK_STEP_MS = 5000L
        const val MIN_SEEK_STEP_MS = 1000L
        const val MAX_SEEK_STEP_MS = 60000L
        const val MIN_PAGE_SCROLL_PERCENT = 15
        const val MAX_PAGE_SCROLL_PERCENT = 80
        const val DEFAULT_PAGE_SCROLL_PERCENT = 45

        val PRIORITY_MEDIA_PACKAGES = listOf(
            "com.apple.android.music",
            "com.spotify.music",
            "com.google.android.apps.youtube.music",
            "com.google.android.youtube",
            "com.amazon.mp3",
            "jp.co.linecorp.linemusic.android",
            "com.soundcloud.android",
            "org.videolan.vlc",
            "com.maxmpz.audioplayer"
        )

        val PRIORITY_SCROLL_PACKAGES = listOf(
            "com.android.chrome",
            "com.twitter.android",
            "org.mozilla.firefox",
            "com.microsoft.emmx",
            "jp.co.yahoo.android.yjtop"
        )

        fun fromJson(raw: String): KeyHelperConfig {
            val defaults = KeyHelperConfig()
            val obj = JSONObject(raw)

            val mediaSet = parseStringSet(obj.optJSONArray("mediaWhitelist"), defaults.mediaWhitelist)
            val scrollSet = parseStringSet(obj.optJSONArray("scrollWhitelist"), defaults.scrollWhitelist)

            return KeyHelperConfig(
                enableHomeStarLaunch = obj.optBoolean("enableHomeStarLaunch", defaults.enableHomeStarLaunch),
                enableHomePoundManner = obj.optBoolean("enableHomePoundManner", defaults.enableHomePoundManner),
                showMannerModeToast = obj.optBoolean("showMannerModeToast", defaults.showMannerModeToast),
                enableMediaControl = obj.optBoolean("enableMediaControl", defaults.enableMediaControl),
                enablePageScroll = obj.optBoolean("enablePageScroll", defaults.enablePageScroll),
                pauseWhenImeVisible = obj.optBoolean("pauseWhenImeVisible", defaults.pauseWhenImeVisible),
                enableSeekUiFallback = obj.optBoolean("enableSeekUiFallback", defaults.enableSeekUiFallback),
                longPressTimeoutMs = obj.optLong("longPressTimeoutMs", defaults.longPressTimeoutMs)
                    .coerceIn(MIN_LONG_PRESS_MS, MAX_LONG_PRESS_MS),
                seekStepMs = obj.optLong("seekStepMs", defaults.seekStepMs)
                    .coerceIn(MIN_SEEK_STEP_MS, MAX_SEEK_STEP_MS),
                pageScrollAmountPercent = obj.optInt(
                    "pageScrollAmountPercent",
                    defaults.pageScrollAmountPercent
                ).coerceIn(MIN_PAGE_SCROLL_PERCENT, MAX_PAGE_SCROLL_PERCENT),
                mediaWhitelist = mediaSet,
                scrollWhitelist = scrollSet,
                homeStarTargetPackage = obj.optString("homeStarTargetPackage", defaults.homeStarTargetPackage)
                    .ifBlank { APPLE_MUSIC_PACKAGE }
            )
        }

        private fun parseStringSet(array: JSONArray?, fallback: Set<String>): Set<String> {
            if (array == null) return fallback
            val result = linkedSetOf<String>()
            for (i in 0 until array.length()) {
                val value = array.optString(i).trim()
                if (value.isNotEmpty()) {
                    result.add(value)
                }
            }
            return result
        }
    }
}
