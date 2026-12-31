package com.applemusickeyhelper

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import kotlin.math.abs

class AppleMusicAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "T9KeyHelper"

        private const val LAUNCHER3_PACKAGE = "com.android.launcher3"
        private const val APPLE_MUSIC_PACKAGE = KeyHelperConfig.APPLE_MUSIC_PACKAGE
        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
        private const val ANDROID_SYSTEM_PACKAGE = "android"

        private const val REPEAT_INTERVAL_MS = 1000L
        private const val SEEK_DRAG_DURATION_MS = 200L
        private const val MIN_SEEK_MOVE_RATIO = 0.015f
        private const val MINI_PLAYER_TAP_DURATION_MS = 20L
        private const val PAGE_SCROLL_DURATION_MS = 250L
        private const val MANNER_VIBRATE_MS = 60L
        private const val PLAY_PAUSE_FALLBACK_DELAY_MS = 320L
        private const val SKIP_FALLBACK_DELAY_MS = 400L
        private const val REBIND_THROTTLE_MS = 15_000L

        private val PLAY_PAUSE_LABELS = listOf("再生", "一時停止", "Play", "Pause")
        private val NEXT_PRIMARY_LABELS = listOf("次の曲", "次へ", "Next")
        private val NEXT_SECONDARY_LABELS = listOf("早送り", "Forward")
        private val PREV_PRIMARY_LABELS = listOf("前の曲", "前へ", "Previous")
        private val PREV_SECONDARY_LABELS = listOf("巻き戻し", "Rewind")

        private val MINI_PLAYER_BUTTON_EXCLUSIONS = listOf(
            "再生", "一時停止", "Play", "Pause",
            "次の曲", "次へ", "Next",
            "前の曲", "前へ", "Previous"
        )
        private val VOLUME_EXCLUSIONS = listOf("音量", "volume")
        private val PROGRESS_HINTS = listOf("scrubber", "progress", "seek", "time", "track", "再生位置", "シーク", "進行")

        private val BOTTOM_NAV_TAB_LABELS = listOf(
            "ホーム", "見つける", "新規", "ラジオ", "ライブラリ", "検索",
            "Home", "New", "Browse", "Radio", "Library", "Search"
        )

        // Matches elapsed time ("0:00", "1:23") or remaining time ("-3:45", "−3:45")
        private val PLAYBACK_TIME_REGEX = Regex("^[-−]?\\d{1,2}:\\d{2}$")
    }

    private enum class AppleMusicControlButton {
        PLAY_PAUSE,
        NEXT,
        PREVIOUS
    }

    private data class CenterKeyState(
        val downTime: Long,
        val targetPackage: String,
        val wasAppleMusicFullPlayer: Boolean,
        val longPressTimeoutMs: Long
    )

    private data class SeekKeyState(
        val downTime: Long,
        val targetPackage: String,
        val longPressTimeoutMs: Long,
        var repeatStarted: Boolean = false,
        var runnable: Runnable? = null
    )

    private val handler = Handler(Looper.getMainLooper())
    private var currentForegroundPackage: String? = null
    private var knownImePackages: Set<String> = emptySet()
    private var homePackages: Set<String> = setOf(LAUNCHER3_PACKAGE)

    private val activeMediaKeys = mutableSetOf<Int>()
    private val activeScrollKeys = mutableSetOf<Int>()
    private val centerKeyStates = mutableMapOf<Int, CenterKeyState>()
    private val seekKeyStates = mutableMapOf<Int, SeekKeyState>()
    private var playPauseFallbackRunnable: Runnable? = null
    private var skipFallbackRunnable: Runnable? = null
    private var lastRebindRequestTimeMs: Long = 0L

    // Independent timer state for '*' (app launch)
    private var starIntercepted = false
    private var starTargetPackage: String = APPLE_MUSIC_PACKAGE
    private val starLongPressRunnable = Runnable {
        if (starIntercepted) {
            val fgPkg = getCurrentForegroundPackage()
            val config = AppPrefs.loadConfig(this)
            if ((!config.pauseWhenImeVisible || !isImeOrEditableInputActive()) &&
                config.enableHomeStarLaunch &&
                isLauncherForeground(fgPkg)
            ) {
                launchTargetApp(starTargetPackage)
            }
        }
    }

    // Independent timer state for '#' (manner mode toggle)
    private var poundIntercepted = false
    private val poundLongPressRunnable = Runnable {
        if (poundIntercepted) {
            val fgPkg = getCurrentForegroundPackage()
            val config = AppPrefs.loadConfig(this)
            if ((!config.pauseWhenImeVisible || !isImeOrEditableInputActive()) &&
                config.enableHomePoundManner &&
                isLauncherForeground(fgPkg)
            ) {
                toggleMannerMode(showToast = config.showMannerModeToast)
            }
        }
    }

    private var mannerToast: Toast? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        refreshKnownImePackages()
        homePackages = AppHelperUtils.getInstalledHomePackages(this)
        if (AppHelperUtils.isNotificationListenerEnabled(this)) {
            AppHelperUtils.requestNotificationListenerRebind(this)
        }
        serviceInfo = serviceInfo?.apply {
            eventTypes = eventTypes or
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            flags = flags or
                AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS or
                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val type = event?.eventType ?: return
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            val pkg = event.packageName?.toString()
            if (!pkg.isNullOrEmpty() && !isSystemUiOrImePackage(pkg)) {
                currentForegroundPackage = pkg
            }
        }
    }

    override fun onInterrupt() {
        clearAllPendingState()
    }

    override fun onDestroy() {
        clearAllPendingState()
        mannerToast?.cancel()
        mannerToast = null
        super.onDestroy()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        val isInitialDown = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0

        // Allow already-intercepted keys to finish their repeat/UP cleanup cleanly
        if (keyCode == KeyEvent.KEYCODE_STAR && starIntercepted && !isInitialDown) {
            return handleStarKeyEvent(event, null, 0L)
        }
        if (keyCode == KeyEvent.KEYCODE_POUND && poundIntercepted && !isInitialDown) {
            return handlePoundKeyEvent(event, 0L)
        }
        if (keyCode in activeScrollKeys && !isInitialDown) {
            return handleScrollKeyEvent(event, KeyHelperConfig.DEFAULT_PAGE_SCROLL_PERCENT)
        }
        if (keyCode in activeMediaKeys && !isInitialDown) {
            return when (keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER -> handleCenterKeyEvent(event, null, 0L)

                KeyEvent.KEYCODE_DPAD_LEFT -> handleSeekableKeyEvent(event, isRight = false, null, 0L)
                KeyEvent.KEYCODE_DPAD_RIGHT -> handleSeekableKeyEvent(event, isRight = true, null, 0L)
                else -> false
            }
        }

        val config = AppPrefs.loadConfig(this)

        // Global IME / editable input field auto-passthrough
        if (config.pauseWhenImeVisible && isImeOrEditableInputActive()) {
            return false
        }

        val fgPkg = getCurrentForegroundPackage()

        // Feature 5: Home screen shortcuts ('*' launch app, '#' manner mode toggle)
        if (keyCode == KeyEvent.KEYCODE_STAR) {
            if (config.enableHomeStarLaunch && isLauncherForeground(fgPkg)) {
                return handleStarKeyEvent(event, config.homeStarTargetPackage, config.longPressTimeoutMs)
            }
            return false
        }
        if (keyCode == KeyEvent.KEYCODE_POUND) {
            if (config.enableHomePoundManner && isLauncherForeground(fgPkg)) {
                return handlePoundKeyEvent(event, config.longPressTimeoutMs)
            }
            return false
        }

        // Feature 4: Page scroll (1 = scroll up, 3 = scroll down)
        if (keyCode == KeyEvent.KEYCODE_1 || keyCode == KeyEvent.KEYCODE_3) {
            if (config.enablePageScroll && fgPkg != null && fgPkg in config.scrollWhitelist) {
                return handleScrollKeyEvent(event, config.pageScrollAmountPercent)
            }
            return false
        }

        // Feature 1: Media control for whitelisted apps
        if (isMediaTargetKey(keyCode) &&
            config.enableMediaControl &&
            fgPkg != null &&
            fgPkg in config.mediaWhitelist
        ) {
            return when (keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER -> handleCenterKeyEvent(event, fgPkg, config.longPressTimeoutMs)

                KeyEvent.KEYCODE_DPAD_LEFT -> handleSeekableKeyEvent(
                    event,
                    isRight = false,
                    targetPackage = fgPkg,
                    longPressTimeoutMs = config.longPressTimeoutMs
                )
                KeyEvent.KEYCODE_DPAD_RIGHT -> handleSeekableKeyEvent(
                    event,
                    isRight = true,
                    targetPackage = fgPkg,
                    longPressTimeoutMs = config.longPressTimeoutMs
                )
                else -> false
            }
        }

        return false
    }

    // -------------------------------------------------------------------------
    // Environment & Foreground / IME Detection
    // -------------------------------------------------------------------------

    private fun refreshKnownImePackages() {
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            knownImePackages = imm?.enabledInputMethodList
                ?.mapNotNull { it.packageName }
                ?.toSet()
                .orEmpty()
        } catch (_: Exception) {
            knownImePackages = emptySet()
        }
    }

    private fun isSystemUiOrImePackage(pkg: String): Boolean {
        if (pkg == SYSTEM_UI_PACKAGE || pkg == ANDROID_SYSTEM_PACKAGE) {
            return true
        }
        if (pkg in knownImePackages) {
            return true
        }
        val currentWindows = windows ?: return false
        return currentWindows.any { window ->
            window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
                window.root?.packageName?.toString() == pkg
        }
    }

    private fun isMediaTargetKey(keyCode: Int): Boolean {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
    }

    private fun isImeOrEditableInputActive(): Boolean {
        val currentWindows = windows
        if (currentWindows != null) {
            val imeVisible = currentWindows.any { window ->
                if (window.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    return@any false
                }
                val bounds = Rect()
                window.getBoundsInScreen(bounds)
                !bounds.isEmpty && bounds.width() > 0 && bounds.height() > 0
            }
            if (imeVisible) return true
        }

        val focusedInput = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focusedInput?.isEditable == true) {
            return true
        }
        return false
    }

    private fun getCurrentForegroundPackage(): String? {
        val activePkg = rootInActiveWindow?.packageName?.toString()
        if (!activePkg.isNullOrEmpty() && !isSystemUiOrImePackage(activePkg)) {
            return activePkg
        }
        return currentForegroundPackage
    }

    private fun isLauncherForeground(fgPkg: String?): Boolean {
        return fgPkg != null && (fgPkg == LAUNCHER3_PACKAGE || fgPkg in homePackages)
    }

    // -------------------------------------------------------------------------
    // Home Screen Shortcuts: '*' Launch App & '#' Manner Mode Toggle
    // -------------------------------------------------------------------------

    private fun handleStarKeyEvent(
        event: KeyEvent,
        targetPackage: String?,
        longPressTimeoutMs: Long
    ): Boolean {
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0 && targetPackage != null) {
                    cancelStarTimer()
                    starIntercepted = true
                    starTargetPackage = targetPackage
                    handler.postDelayed(starLongPressRunnable, longPressTimeoutMs)
                    true
                } else {
                    starIntercepted
                }
            }

            KeyEvent.ACTION_UP -> {
                if (!starIntercepted) return false
                cancelStarTimer()
                true
            }

            else -> starIntercepted
        }
    }

    private fun cancelStarTimer() {
        handler.removeCallbacks(starLongPressRunnable)
        starIntercepted = false
    }

    private fun handlePoundKeyEvent(event: KeyEvent, longPressTimeoutMs: Long): Boolean {
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    cancelPoundTimer()
                    poundIntercepted = true
                    handler.postDelayed(poundLongPressRunnable, longPressTimeoutMs)
                    true
                } else {
                    poundIntercepted
                }
            }

            KeyEvent.ACTION_UP -> {
                if (!poundIntercepted) return false
                cancelPoundTimer()
                true
            }

            else -> poundIntercepted
        }
    }

    private fun cancelPoundTimer() {
        handler.removeCallbacks(poundLongPressRunnable)
        poundIntercepted = false
    }

    private fun launchTargetApp(packageName: String) {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(launchIntent)
        } catch (_: Exception) {
            // Ignore if the activity cannot be launched.
        }
    }

    private fun toggleMannerMode(showToast: Boolean) {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val nextMode = if (audioManager.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            AudioManager.RINGER_MODE_VIBRATE
        } else {
            AudioManager.RINGER_MODE_NORMAL
        }
        try {
            audioManager.ringerMode = nextMode
            if (nextMode == AudioManager.RINGER_MODE_VIBRATE) {
                vibrateBriefly()
                if (showToast) {
                    showMannerToast(getString(R.string.toast_manner_vibrate))
                }
            } else {
                if (showToast) {
                    showMannerToast(getString(R.string.toast_manner_normal))
                }
            }
        } catch (_: SecurityException) {
            if (showToast) {
                showMannerToast(getString(R.string.toast_manner_error))
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateBriefly() {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(MANNER_VIBRATE_MS, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                vibrator.vibrate(MANNER_VIBRATE_MS)
            }
        } catch (_: Exception) {
            // Ignore vibration failures.
        }
    }

    private fun showMannerToast(message: String) {
        mannerToast?.cancel()
        mannerToast = Toast.makeText(this, message, Toast.LENGTH_SHORT).also { it.show() }
    }

    // -------------------------------------------------------------------------
    // Page Scroll (1 = Scroll Up / swipe down, 3 = Scroll Down / swipe up)
    // -------------------------------------------------------------------------

    private fun handleScrollKeyEvent(event: KeyEvent, scrollAmountPercent: Int): Boolean {
        val keyCode = event.keyCode
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    activeScrollKeys.add(keyCode)
                    performPageScroll(
                        scrollUp = (keyCode == KeyEvent.KEYCODE_1),
                        scrollAmountPercent = scrollAmountPercent
                    )
                }
                true
            }

            KeyEvent.ACTION_UP -> {
                activeScrollKeys.remove(keyCode)
                true
            }

            else -> true
        }
    }

    private fun performPageScroll(scrollUp: Boolean, scrollAmountPercent: Int) {
        val metrics = resources.displayMetrics
        val width = metrics.widthPixels.toFloat()
        val height = metrics.heightPixels.toFloat()
        val maxX = (width - 1f).coerceAtLeast(0f)
        val maxY = (height - 1f).coerceAtLeast(0f)

        val span = scrollAmountPercent.coerceIn(
            KeyHelperConfig.MIN_PAGE_SCROLL_PERCENT,
            KeyHelperConfig.MAX_PAGE_SCROLL_PERCENT
        ) / 100f
        val topFrac = (0.52f - span / 2f).coerceIn(0.08f, 0.44f)
        val bottomFrac = (0.52f + span / 2f).coerceIn(0.56f, 0.92f)

        val x = (width * 0.50f).coerceIn(0f, maxX)
        val startY = (height * if (scrollUp) topFrac else bottomFrac).coerceIn(0f, maxY)
        val endY = (height * if (scrollUp) bottomFrac else topFrac).coerceIn(0f, maxY)

        val path = Path().apply {
            moveTo(x, startY)
            lineTo(x, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, PAGE_SCROLL_DURATION_MS)
        val gesture = GestureDescription.Builder()
            .addStroke(stroke)
            .build()

        try {
            dispatchGesture(gesture, null, null)
        } catch (e: Exception) {
            Log.w(TAG, "Page scroll dispatchGesture failed", e)
        }
    }

    // -------------------------------------------------------------------------
    // Media Keys Handling (Apple Music Full/Mini split + Generic Whitelisted Apps)
    // -------------------------------------------------------------------------

    private fun handleCenterKeyEvent(
        event: KeyEvent,
        targetPackage: String?,
        longPressTimeoutMs: Long
    ): Boolean {
        val keyCode = event.keyCode
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0 && targetPackage != null) {
                    val isAppleMusic = targetPackage == APPLE_MUSIC_PACKAGE
                    val wasFullPlayer = if (isAppleMusic) isFullPlayerVisible() else true
                    activeMediaKeys.add(keyCode)
                    centerKeyStates[keyCode] = CenterKeyState(
                        downTime = SystemClock.uptimeMillis(),
                        targetPackage = targetPackage,
                        wasAppleMusicFullPlayer = wasFullPlayer,
                        longPressTimeoutMs = longPressTimeoutMs
                    )
                }
                true
            }

            KeyEvent.ACTION_UP -> {
                activeMediaKeys.remove(keyCode)
                val state = centerKeyStates.remove(keyCode)
                if (state != null && (event.flags and KeyEvent.FLAG_CANCELED) == 0) {
                    val elapsed = SystemClock.uptimeMillis() - state.downTime
                    if (elapsed < state.longPressTimeoutMs) {
                        if (state.targetPackage == APPLE_MUSIC_PACKAGE && !state.wasAppleMusicFullPlayer) {
                            openFullPlayerFromMiniPlayer()
                        } else {
                            performPlayPause(state.targetPackage)
                        }
                    }
                }
                true
            }

            else -> true
        }
    }

    private fun handleSeekableKeyEvent(
        event: KeyEvent,
        isRight: Boolean,
        targetPackage: String?,
        longPressTimeoutMs: Long
    ): Boolean {
        val keyCode = event.keyCode

        // On Apple Music Mini-Player, pass Left/Right keys through for normal navigation
        if (targetPackage == APPLE_MUSIC_PACKAGE &&
            !activeMediaKeys.contains(keyCode) &&
            !isFullPlayerVisible()
        ) {
            return false
        }

        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0 && targetPackage != null) {
                    cancelSeekState(keyCode)
                    activeMediaKeys.add(keyCode)

                    val state = SeekKeyState(
                        downTime = SystemClock.uptimeMillis(),
                        targetPackage = targetPackage,
                        longPressTimeoutMs = longPressTimeoutMs
                    )
                    val repeatRunnable = object : Runnable {
                        override fun run() {
                            val current = seekKeyStates[keyCode] ?: return
                            val config = AppPrefs.loadConfig(this@AppleMusicAccessibilityService)
                            val fgPkg = getCurrentForegroundPackage()
                            if (!config.enableMediaControl ||
                                (config.pauseWhenImeVisible && isImeOrEditableInputActive()) ||
                                fgPkg != current.targetPackage ||
                                (current.targetPackage == APPLE_MUSIC_PACKAGE && !isFullPlayerVisible())
                            ) {
                                cancelSeekState(keyCode)
                                return
                            }
                            current.repeatStarted = true
                            performSeek(current.targetPackage, isForward = isRight, config = config)
                            handler.postDelayed(this, REPEAT_INTERVAL_MS)
                        }
                    }
                    state.runnable = repeatRunnable
                    seekKeyStates[keyCode] = state
                    handler.postDelayed(repeatRunnable, longPressTimeoutMs)
                }
                true
            }

            KeyEvent.ACTION_UP -> {
                activeMediaKeys.remove(keyCode)
                val state = cancelSeekState(keyCode)
                if (state != null &&
                    !state.repeatStarted &&
                    (event.flags and KeyEvent.FLAG_CANCELED) == 0
                ) {
                    val elapsed = SystemClock.uptimeMillis() - state.downTime
                    if (elapsed < state.longPressTimeoutMs) {
                        performSkip(state.targetPackage, isNext = isRight)
                    }
                }
                true
            }

            else -> true
        }
    }

    private fun cancelSeekState(keyCode: Int): SeekKeyState? {
        val state = seekKeyStates.remove(keyCode)
        state?.runnable?.let { handler.removeCallbacks(it) }
        return state
    }

    private fun cancelPlayPauseFallback() {
        playPauseFallbackRunnable?.let { handler.removeCallbacks(it) }
        playPauseFallbackRunnable = null
    }

    private fun cancelSkipFallback() {
        skipFallbackRunnable?.let { handler.removeCallbacks(it) }
        skipFallbackRunnable = null
    }

    private fun clearAllPendingState() {
        cancelStarTimer()
        cancelPoundTimer()
        cancelPlayPauseFallback()
        cancelSkipFallback()
        seekKeyStates.values.forEach { state ->
            state.runnable?.let { handler.removeCallbacks(it) }
        }
        seekKeyStates.clear()
        centerKeyStates.clear()
        activeMediaKeys.clear()
        activeScrollKeys.clear()
    }

    // -------------------------------------------------------------------------
    // Apple Music Mini-Player -> Expand Full Player
    // -------------------------------------------------------------------------

    private fun openFullPlayerFromMiniPlayer() {
        val metrics = resources.displayMetrics
        val screenWidth = metrics.widthPixels
        val screenHeight = metrics.heightPixels

        val root = getAppleMusicRootNode()
        if (root != null) {
            val allNodes = collectAllNodes(root)
            val navTopY = detectBottomNavTopY(allNodes, screenHeight)
            val miniBarCandidate = findMiniPlayerBarNode(allNodes, screenWidth, screenHeight, navTopY)

            if (miniBarCandidate != null) {
                val (node, rect) = miniBarCandidate
                val maxContainerHeight = (screenHeight * 0.25f).toInt()
                if (performClickOnBoundedNodeOrParent(node, maxContainerHeight)) {
                    Log.d(TAG, "Opened Full Player via mini-player ACTION_CLICK: bounds=$rect")
                    return
                }

                val tapX = rect.left + rect.width() * 0.30f
                val tapY = rect.exactCenterY()
                if (dispatchSingleTap(tapX, tapY, MINI_PLAYER_TAP_DURATION_MS)) {
                    Log.d(TAG, "Opened Full Player via mini-player bar tap at ($tapX, $tapY)")
                    return
                }
            }
        }

        val fallbackX = screenWidth * 0.30f
        val fallbackY = screenHeight * 0.84f
        dispatchSingleTap(fallbackX, fallbackY, MINI_PLAYER_TAP_DURATION_MS)
    }

    private fun detectBottomNavTopY(allNodes: List<AccessibilityNodeInfo>, screenHeight: Int): Int {
        val bottomZoneStart = screenHeight * 0.78f
        var minTop = Int.MAX_VALUE

        for (node in allNodes) {
            if (!node.isVisibleToUser) continue
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val isNavLabel = BOTTOM_NAV_TAB_LABELS.any {
                text.equals(it, ignoreCase = true) || desc.equals(it, ignoreCase = true)
            }
            if (!isNavLabel) continue

            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (!rect.isEmpty && rect.centerY() >= bottomZoneStart) {
                var top = rect.top
                val parentRect = Rect()
                node.parent?.getBoundsInScreen(parentRect)
                if (!parentRect.isEmpty && parentRect.height() < screenHeight * 0.20f) {
                    top = minOf(top, parentRect.top)
                }
                minTop = minOf(minTop, top)
            }
        }

        return if (minTop < Int.MAX_VALUE) minTop else (screenHeight * 0.91f).toInt()
    }

    private fun findMiniPlayerBarNode(
        allNodes: List<AccessibilityNodeInfo>,
        screenWidth: Int,
        screenHeight: Int,
        navTopY: Int
    ): Pair<AccessibilityNodeInfo, Rect>? {
        val halfHeight = (screenHeight * 0.50f).toInt()
        val maxBarHeight = (screenHeight * 0.18f).toInt()
        val minBarHeight = (screenHeight * 0.03f).toInt()
        val navMargin = (screenHeight * 0.02f).toInt()

        val wideClickableBars = mutableListOf<Pair<AccessibilityNodeInfo, Rect>>()
        val titleTextNodes = mutableListOf<Pair<AccessibilityNodeInfo, Rect>>()

        for (node in allNodes) {
            if (!node.isVisibleToUser) continue
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val text = node.text?.toString()?.trim().orEmpty()

            if (MINI_PLAYER_BUTTON_EXCLUSIONS.any {
                    desc.equals(it, ignoreCase = true) || text.equals(it, ignoreCase = true)
                }
            ) {
                continue
            }

            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.isEmpty || rect.width() <= 0 || rect.height() <= 0) continue

            if (rect.centerY() < halfHeight || rect.centerY() >= navTopY) continue
            if (rect.bottom > navTopY + navMargin) continue
            if (rect.height() > maxBarHeight) continue

            if (node.isClickable && rect.width() >= screenWidth * 0.45f && rect.height() >= minBarHeight) {
                wideClickableBars.add(node to rect)
            } else if (text.isNotEmpty() &&
                rect.centerY() >= navTopY - (screenHeight * 0.16f) &&
                rect.centerX() < screenWidth * 0.72f
            ) {
                titleTextNodes.add(node to rect)
            }
        }

        if (wideClickableBars.isNotEmpty()) {
            return wideClickableBars.maxByOrNull { it.second.bottom }
        }
        if (titleTextNodes.isNotEmpty()) {
            return titleTextNodes.maxByOrNull { it.second.bottom }
        }
        return null
    }

    private fun performClickOnBoundedNodeOrParent(
        node: AccessibilityNodeInfo,
        maxParentHeightPx: Int
    ): Boolean {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 8) {
            val rect = Rect()
            current.getBoundsInScreen(rect)
            if (rect.height() > maxParentHeightPx) {
                break
            }
            if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            current = current.parent
            depth++
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun dispatchSingleTap(x: Float, y: Float, durationMs: Long): Boolean {
        val maxX = (resources.displayMetrics.widthPixels - 1).coerceAtLeast(0).toFloat()
        val maxY = (resources.displayMetrics.heightPixels - 1).coerceAtLeast(0).toFloat()
        val safeX = x.coerceIn(0f, maxX)
        val safeY = y.coerceIn(0f, maxY)

        val path = Path().apply {
            moveTo(safeX, safeY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder()
            .addStroke(stroke)
            .build()

        return try {
            dispatchGesture(gesture, null, null)
        } catch (e: Exception) {
            Log.w(TAG, "dispatchGesture tap failed", e)
            false
        }
    }

    // -------------------------------------------------------------------------
    // MediaSessionManager & OS-Standard Media Control
    // -------------------------------------------------------------------------

    private fun maybeRequestNotificationListenerRebind() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastRebindRequestTimeMs < REBIND_THROTTLE_MS) return
        if (!AppHelperUtils.isNotificationListenerEnabled(this)) return
        lastRebindRequestTimeMs = now
        AppHelperUtils.requestNotificationListenerRebind(this)
    }

    private fun isSessionUsable(controller: MediaController?): Boolean {
        val state = controller?.playbackState?.state ?: return false
        return state == PlaybackState.STATE_PLAYING ||
            state == PlaybackState.STATE_PAUSED ||
            state == PlaybackState.STATE_BUFFERING ||
            state == PlaybackState.STATE_FAST_FORWARDING ||
            state == PlaybackState.STATE_REWINDING ||
            state == PlaybackState.STATE_SKIPPING_TO_NEXT ||
            state == PlaybackState.STATE_SKIPPING_TO_PREVIOUS
    }

    private fun buildTrackSnapshot(controller: MediaController?): String? {
        val metadata = controller?.metadata ?: return null
        val mediaId = metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID).orEmpty()
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        val combined = "$mediaId|$title|$artist"
        return if (combined == "||") null else combined
    }

    private fun findController(targetPackage: String): MediaController? {
        val manager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            ?: return null
        val listenerComponent = ComponentName(this, MediaSessionNotificationListener::class.java)
        val sessions = try {
            manager.getActiveSessions(listenerComponent)
        } catch (e: SecurityException) {
            Log.w(TAG, "getActiveSessions SecurityException", e)
            maybeRequestNotificationListenerRebind()
            return null
        } catch (e: Exception) {
            Log.w(TAG, "getActiveSessions failed", e)
            return null
        }

        if (sessions.isEmpty()) {
            maybeRequestNotificationListenerRebind()
            return null
        }

        val matching = sessions.filter { it.packageName == targetPackage }
        if (matching.isEmpty()) return null

        return matching.firstOrNull { controller ->
            val st = controller.playbackState?.state
            st == PlaybackState.STATE_PLAYING ||
                st == PlaybackState.STATE_PAUSED ||
                st == PlaybackState.STATE_BUFFERING
        } ?: matching.first()
    }

    private fun getInterpolatedPositionMs(controller: MediaController): Long? {
        val playbackState = controller.playbackState ?: return null
        val rawPos = playbackState.position
        if (rawPos == PlaybackState.PLAYBACK_POSITION_UNKNOWN) {
            return null
        }
        var currentPos = rawPos
        if (playbackState.state == PlaybackState.STATE_PLAYING &&
            playbackState.lastPositionUpdateTime > 0L
        ) {
            val elapsed = SystemClock.elapsedRealtime() - playbackState.lastPositionUpdateTime
            if (elapsed > 0L) {
                val speed = if (playbackState.playbackSpeed > 0f) {
                    playbackState.playbackSpeed
                } else {
                    1.0f
                }
                currentPos += (elapsed * speed).toLong()
            }
        }
        return currentPos.coerceAtLeast(0L)
    }

    private fun performPlayPause(targetPackage: String) {
        cancelPlayPauseFallback()
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val controller = findController(targetPackage)

        if (targetPackage == APPLE_MUSIC_PACKAGE && !isSessionUsable(controller)) {
            if (clickAppleMusicControlButton(AppleMusicControlButton.PLAY_PAUSE)) {
                Log.d(TAG, "Play/Pause executed via direct UI click (no usable MediaSession)")
                return
            }
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
            return
        }

        val wasPlaying = if (controller != null) {
            controller.playbackState?.state == PlaybackState.STATE_PLAYING
        } else {
            audioManager.isMusicActive
        }

        val mediaKey = if (wasPlaying) KeyEvent.KEYCODE_MEDIA_PAUSE else KeyEvent.KEYCODE_MEDIA_PLAY
        dispatchMediaKey(mediaKey)

        if (targetPackage == APPLE_MUSIC_PACKAGE) {
            lateinit var fallback: Runnable
            fallback = Runnable {
                if (playPauseFallbackRunnable !== fallback) return@Runnable
                playPauseFallbackRunnable = null
                if (getCurrentForegroundPackage() != APPLE_MUSIC_PACKAGE || !isFullPlayerVisible()) {
                    return@Runnable
                }
                val afterState = findController(APPLE_MUSIC_PACKAGE)?.playbackState?.state
                val changed = if (wasPlaying) {
                    afterState != PlaybackState.STATE_PLAYING &&
                        (afterState != null || !audioManager.isMusicActive)
                } else {
                    afterState == PlaybackState.STATE_PLAYING ||
                        afterState == PlaybackState.STATE_BUFFERING ||
                        audioManager.isMusicActive
                }
                if (!changed) {
                    Log.d(TAG, "Media key Play/Pause had no effect (wasPlaying=$wasPlaying, afterState=$afterState); falling back to UI click")
                    clickAppleMusicControlButton(AppleMusicControlButton.PLAY_PAUSE)
                }
            }
            playPauseFallbackRunnable = fallback
            handler.postDelayed(fallback, PLAY_PAUSE_FALLBACK_DELAY_MS)
        }
    }

    private fun performSkip(targetPackage: String, isNext: Boolean) {
        cancelSkipFallback()
        val button = if (isNext) AppleMusicControlButton.NEXT else AppleMusicControlButton.PREVIOUS
        val mediaKey = if (isNext) KeyEvent.KEYCODE_MEDIA_NEXT else KeyEvent.KEYCODE_MEDIA_PREVIOUS
        val controller = findController(targetPackage)

        if (targetPackage == APPLE_MUSIC_PACKAGE && !isSessionUsable(controller)) {
            if (clickAppleMusicControlButton(button)) {
                Log.d(TAG, "Skip ($button) executed via direct UI click (no usable MediaSession)")
                return
            }
            dispatchMediaKey(mediaKey)
            return
        }

        val beforeTrackKey = buildTrackSnapshot(controller)
        val beforePos = controller?.let { getInterpolatedPositionMs(it) } ?: -1L
        dispatchMediaKey(mediaKey)

        if (targetPackage == APPLE_MUSIC_PACKAGE) {
            lateinit var fallback: Runnable
            fallback = Runnable {
                if (skipFallbackRunnable !== fallback) return@Runnable
                skipFallbackRunnable = null
                if (getCurrentForegroundPackage() != APPLE_MUSIC_PACKAGE || !isFullPlayerVisible()) {
                    return@Runnable
                }
                val afterController = findController(APPLE_MUSIC_PACKAGE)
                val afterState = afterController?.playbackState?.state
                val afterTrackKey = buildTrackSnapshot(afterController)
                val afterPos = afterController?.let { getInterpolatedPositionMs(it) } ?: -1L

                val trackChanged = beforeTrackKey != null && afterTrackKey != null &&
                    afterTrackKey != beforeTrackKey
                val skippingState = afterState == PlaybackState.STATE_BUFFERING ||
                    afterState == PlaybackState.STATE_SKIPPING_TO_NEXT ||
                    afterState == PlaybackState.STATE_SKIPPING_TO_PREVIOUS
                val restartedPrev = !isNext && beforePos >= 2500L && afterPos in 0L..2000L

                if (!trackChanged && !skippingState && !restartedPrev) {
                    Log.d(TAG, "Media key Skip ($button) had no effect; falling back to UI click")
                    clickAppleMusicControlButton(button)
                }
            }
            skipFallbackRunnable = fallback
            handler.postDelayed(fallback, SKIP_FALLBACK_DELAY_MS)
        }
    }

    private fun clickAppleMusicControlButton(button: AppleMusicControlButton): Boolean {
        val root = getAppleMusicRootNode() ?: return false
        val metrics = resources.displayMetrics
        val screenWidth = metrics.widthPixels
        val screenHeight = metrics.heightPixels
        val allNodes = collectAllNodes(root)

        val seekBar = findPlaybackSeekBar(allNodes, screenWidth, screenHeight)
        val seekBarRect = Rect()
        val hasSeekBar = seekBar != null && run {
            seekBar.getBoundsInScreen(seekBarRect)
            !seekBarRect.isEmpty && seekBarRect.height() > 0
        }
        val minControlY = if (hasSeekBar) {
            (seekBarRect.bottom - (screenHeight * 0.02f).toInt())
        } else {
            (screenHeight * 0.45f).toInt()
        }
        val maxControlY = (screenHeight * 0.94f).toInt()
        val maxParentHeightPx = (screenHeight * 0.22f).toInt()

        val labelPasses = when (button) {
            AppleMusicControlButton.PLAY_PAUSE -> listOf(PLAY_PAUSE_LABELS)
            AppleMusicControlButton.NEXT -> listOf(NEXT_PRIMARY_LABELS, NEXT_SECONDARY_LABELS)
            AppleMusicControlButton.PREVIOUS -> listOf(PREV_PRIMARY_LABELS, PREV_SECONDARY_LABELS)
        }

        // Pass 1: Match by contentDescription / text inside control area
        for (labels in labelPasses) {
            val matches = allNodes.mapNotNull { node ->
                if (!node.isVisibleToUser) return@mapNotNull null
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                val text = node.text?.toString()?.trim().orEmpty()
                val isMatch = labels.any { label ->
                    desc.contains(label, ignoreCase = true) || text.contains(label, ignoreCase = true)
                }
                if (!isMatch) return@mapNotNull null

                val rect = Rect()
                node.getBoundsInScreen(rect)
                if (rect.isEmpty || rect.centerY() < screenHeight * 0.45f || rect.centerY() > maxControlY) {
                    return@mapNotNull null
                }
                node to rect
            }

            if (matches.isNotEmpty()) {
                val ordered = matches.sortedWith(
                    compareByDescending<Pair<AccessibilityNodeInfo, Rect>> { (_, rect) ->
                        rect.centerY() >= minControlY
                    }.thenBy { (_, rect) ->
                        val targetY = if (hasSeekBar) {
                            seekBarRect.bottom + (screenHeight * 0.08f)
                        } else {
                            screenHeight * 0.78f
                        }
                        abs(rect.centerY() - targetY)
                    }
                )
                for ((node, rect) in ordered) {
                    if (performClickOnBoundedNodeOrParent(node, maxParentHeightPx)) {
                        Log.d(TAG, "Clicked Apple Music $button by label: bounds=$rect")
                        return true
                    }
                }
            }
        }

        // Pass 2: Positional fallback — 3-button horizontal transport row below SeekBar
        val rowMinY = if (hasSeekBar) seekBarRect.bottom else (screenHeight * 0.62f).toInt()
        val rowMaxY = (screenHeight * 0.90f).toInt()
        val minBtnSize = (screenWidth * 0.05f).toInt()
        val maxBtnWidth = (screenWidth * 0.35f).toInt()
        val maxBtnHeight = (screenHeight * 0.16f).toInt()

        val clickableButtons = allNodes.mapNotNull { node ->
            if (!node.isVisibleToUser || !node.isClickable) return@mapNotNull null
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.isEmpty ||
                rect.centerY() < rowMinY || rect.centerY() > rowMaxY ||
                rect.width() < minBtnSize || rect.height() < minBtnSize ||
                rect.width() > maxBtnWidth || rect.height() > maxBtnHeight
            ) {
                return@mapNotNull null
            }
            node to rect
        }

        val rowToleranceY = (screenHeight * 0.06f).toInt()
        var bestRow: List<Pair<AccessibilityNodeInfo, Rect>> = emptyList()
        for ((_, anchorRect) in clickableButtons) {
            val row = clickableButtons.filter { (_, r) ->
                abs(r.centerY() - anchorRect.centerY()) <= rowToleranceY
            }
            if (row.size >= 3 && row.size > bestRow.size) {
                bestRow = row
            }
        }

        if (bestRow.size >= 3) {
            val sortedRow = bestRow.sortedBy { it.second.centerX() }
            val target = when (button) {
                AppleMusicControlButton.PREVIOUS -> sortedRow.first()
                AppleMusicControlButton.PLAY_PAUSE -> sortedRow[sortedRow.size / 2]
                AppleMusicControlButton.NEXT -> sortedRow.last()
            }
            if (target.first.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                Log.d(TAG, "Clicked Apple Music $button by positional row: bounds=${target.second}")
                return true
            }
        }

        return false
    }

    private fun performSeek(targetPackage: String, isForward: Boolean, config: KeyHelperConfig) {
        val seekStepMs = config.seekStepMs
        if (config.enableSeekUiFallback && targetPackage == APPLE_MUSIC_PACKAGE) {
            performAppleMusicSeekBarDrag(isForward, seekStepMs)
            return
        }

        val controller = findController(targetPackage)
        val currentPos = controller?.let { getInterpolatedPositionMs(it) }
        if (controller != null && currentPos != null) {
            val duration = controller.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            val targetPos = if (isForward) {
                if (duration > 0L) (currentPos + seekStepMs).coerceAtMost(duration)
                else currentPos + seekStepMs
            } else {
                (currentPos - seekStepMs).coerceAtLeast(0L)
            }
            controller.transportControls.seekTo(targetPos)
            return
        }

        val fallbackKey = if (isForward) {
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
        } else {
            KeyEvent.KEYCODE_MEDIA_REWIND
        }
        dispatchMediaKey(fallbackKey)
    }

    private fun performAppleMusicSeekBarDrag(isForward: Boolean, seekStepMs: Long) {
        val metrics = resources.displayMetrics
        val screenWidth = metrics.widthPixels
        val screenHeight = metrics.heightPixels

        val root = getAppleMusicRootNode()
        val seekBar = root?.let { findPlaybackSeekBar(collectAllNodes(it), screenWidth, screenHeight) }

        val bounds = Rect()
        if (seekBar != null) {
            seekBar.getBoundsInScreen(bounds)
        }
        val hasSeekBarBounds = !bounds.isEmpty && bounds.width() > 0 && bounds.height() > 0
        if (!hasSeekBarBounds) {
            bounds.set(
                (screenWidth * 0.08f).toInt(),
                (screenHeight * 0.67f).toInt(),
                (screenWidth * 0.92f).toInt(),
                (screenHeight * 0.71f).toInt()
            )
        }

        val barLeft = bounds.left.toFloat()
        val barWidth = bounds.width().toFloat().coerceAtLeast(1f)
        val minX = barLeft + barWidth * 0.01f
        val maxX = barLeft + barWidth * 0.99f
        val minMove = barWidth * MIN_SEEK_MOVE_RATIO

        val controller = findController(APPLE_MUSIC_PACKAGE)
        val currentPos = controller?.let { getInterpolatedPositionMs(it) }
        val duration = controller?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val range = seekBar?.rangeInfo

        var startX: Float
        var endX: Float

        if (currentPos != null && duration > 0L) {
            val currentRatio = (currentPos.toFloat() / duration.toFloat()).coerceIn(0.01f, 0.99f)
            val targetPos = if (isForward) {
                (currentPos + seekStepMs).coerceAtMost(duration)
            } else {
                (currentPos - seekStepMs).coerceAtLeast(0L)
            }
            val targetRatio = (targetPos.toFloat() / duration.toFloat()).coerceIn(0.01f, 0.99f)
            startX = barLeft + barWidth * currentRatio
            endX = barLeft + barWidth * targetRatio
        } else if (range != null && range.max > range.min) {
            val span = range.max - range.min
            val currentRatio = ((range.current - range.min) / span).coerceIn(0.01f, 0.99f)
            val stepUnits = if (span < seekStepMs.toFloat()) seekStepMs / 1000f else seekStepMs.toFloat()
            val targetValue = if (isForward) {
                (range.current + stepUnits).coerceAtMost(range.max)
            } else {
                (range.current - stepUnits).coerceAtLeast(range.min)
            }
            val targetRatio = ((targetValue - range.min) / span).coerceIn(0.01f, 0.99f)
            startX = barLeft + barWidth * currentRatio
            endX = barLeft + barWidth * targetRatio
        } else {
            val fallbackDelta = barWidth * 0.025f
            startX = bounds.exactCenterX()
            endX = startX + if (isForward) fallbackDelta else -fallbackDelta
        }

        if (abs(endX - startX) < minMove) {
            endX = startX + if (isForward) minMove else -minMove
        }

        startX = startX.coerceIn(minX, maxX)
        endX = endX.coerceIn(minX, maxX)

        if (abs(endX - startX) < minMove) {
            if (isForward) {
                startX = (endX - minMove).coerceAtLeast(minX)
            } else {
                startX = (endX + minMove).coerceAtMost(maxX)
            }
        }

        val y = bounds.centerY().toFloat().coerceIn(0f, (screenHeight - 1).coerceAtLeast(0).toFloat())

        val path = Path().apply {
            moveTo(startX, y)
            lineTo(endX, y)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, SEEK_DRAG_DURATION_MS)
        val gesture = GestureDescription.Builder()
            .addStroke(stroke)
            .build()

        try {
            dispatchGesture(gesture, null, null)
        } catch (e: Exception) {
            Log.w(TAG, "SeekBar dispatchGesture failed", e)
        }
    }

    // -------------------------------------------------------------------------
    // UI Node & Screen Mode Helpers
    // -------------------------------------------------------------------------

    private fun getAppleMusicRootNode(): AccessibilityNodeInfo? {
        val activeRoot = rootInActiveWindow
        if (activeRoot != null && activeRoot.packageName?.toString() == APPLE_MUSIC_PACKAGE) {
            return activeRoot
        }
        val appWindowRoot = windows?.firstOrNull { window ->
            window.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                window.root?.packageName?.toString() == APPLE_MUSIC_PACKAGE
        }?.root
        return appWindowRoot ?: activeRoot
    }

    private fun collectAllNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        fun traverse(node: AccessibilityNodeInfo) {
            nodes.add(node)
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { traverse(it) }
            }
        }
        traverse(root)
        return nodes
    }

    private fun isFullPlayerVisible(): Boolean {
        val root = getAppleMusicRootNode() ?: return false
        val allNodes = collectAllNodes(root)
        return allNodes.any { node ->
            if (!node.isVisibleToUser) return@any false
            if (isSeekBarNode(node)) return@any true

            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            isPlaybackTimeLabel(text) || isPlaybackTimeLabel(desc)
        }
    }

    private fun isPlaybackTimeLabel(label: String): Boolean {
        if (label.isEmpty() || label.length > 10) return false
        if (label.startsWith("0:")) return true
        return PLAYBACK_TIME_REGEX.matches(label)
    }

    private fun isSeekBarNode(node: AccessibilityNodeInfo): Boolean {
        val cls = node.className?.toString().orEmpty()
        return cls == "android.widget.SeekBar" ||
            cls.endsWith(".SeekBar") ||
            node.rangeInfo != null
    }

    private fun findPlaybackSeekBar(
        allNodes: List<AccessibilityNodeInfo>,
        screenWidth: Int,
        screenHeight: Int
    ): AccessibilityNodeInfo? {
        val primaryCandidates = allNodes.filter { node ->
            if (!isSeekBarNode(node)) return@filter false
            val rect = Rect()
            node.getBoundsInScreen(rect)
            !rect.isEmpty && rect.width() > 0 && rect.height() > 0
        }

        val rawCandidates = if (primaryCandidates.isNotEmpty()) {
            primaryCandidates
        } else {
            allNodes.filter { node ->
                if (!node.isVisibleToUser) return@filter false
                val rect = Rect()
                node.getBoundsInScreen(rect)
                rect.width() >= screenWidth * 0.50f &&
                    rect.height() > 0 &&
                    rect.height() <= screenHeight * 0.08f &&
                    rect.centerY() >= screenHeight * 0.45f &&
                    rect.centerY() <= screenHeight * 0.85f
            }
        }
        if (rawCandidates.isEmpty()) return null

        val nonVolume = rawCandidates.filterNot { node ->
            val desc = node.contentDescription?.toString().orEmpty()
            val resId = node.viewIdResourceName.orEmpty()
            VOLUME_EXCLUSIONS.any {
                desc.contains(it, ignoreCase = true) || resId.contains(it, ignoreCase = true)
            }
        }
        val pool = if (nonVolume.isNotEmpty()) nonVolume else rawCandidates

        return pool.sortedWith(
            compareByDescending<AccessibilityNodeInfo> { node ->
                isSeekBarNode(node)
            }.thenByDescending { node ->
                val desc = node.contentDescription?.toString().orEmpty()
                val resId = node.viewIdResourceName.orEmpty()
                PROGRESS_HINTS.any {
                    desc.contains(it, ignoreCase = true) || resId.contains(it, ignoreCase = true)
                }
            }.thenByDescending { node ->
                (node.rangeInfo?.max ?: 0f) > 100f
            }.thenByDescending { node ->
                node.isVisibleToUser
            }.thenBy { node ->
                val r = Rect()
                node.getBoundsInScreen(r)
                r.centerY()
            }
        ).firstOrNull()
    }

    private fun dispatchMediaKey(mediaKeyCode: Int) {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val now = SystemClock.uptimeMillis()
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, mediaKeyCode, 0))
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, mediaKeyCode, 0))
    }
}
