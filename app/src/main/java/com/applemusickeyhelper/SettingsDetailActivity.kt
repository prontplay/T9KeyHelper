package com.applemusickeyhelper

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.MaterialAutoCompleteTextView

class SettingsDetailActivity : AppCompatActivity() {

    private var category: String = CATEGORY_STATUS
    private var refreshCallback: (() -> Unit)? = null

    private val launcherAliasComponent by lazy {
        ComponentName(this, "$packageName.LauncherAlias")
    }

    private val exportConfigLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            exportConfigToUri(uri)
        }
    }

    private val importConfigLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            importConfigFromUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings_detail)

        category = intent.getStringExtra(EXTRA_CATEGORY) ?: CATEGORY_STATUS

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbarDetail)
        toolbar.setNavigationOnClickListener { finish() }

        val container = findViewById<FrameLayout>(R.id.detailContentContainer)
        val inflater = LayoutInflater.from(this)

        when (category) {
            CATEGORY_STATUS -> {
                toolbar.setTitle(R.string.card_status_title)
                val page = inflater.inflate(R.layout.page_status, container, false)
                container.addView(page)
                bindStatusPage(page)
            }

            CATEGORY_HOME -> {
                toolbar.setTitle(R.string.card_home_title)
                val page = inflater.inflate(R.layout.page_home_shortcuts, container, false)
                container.addView(page)
                bindHomePage(page)
            }

            CATEGORY_MEDIA -> {
                toolbar.setTitle(R.string.card_media_title)
                val page = inflater.inflate(R.layout.page_media_control, container, false)
                container.addView(page)
                bindMediaPage(page)
            }

            CATEGORY_SCROLL -> {
                toolbar.setTitle(R.string.card_scroll_title)
                val page = inflater.inflate(R.layout.page_page_scroll, container, false)
                container.addView(page)
                bindScrollPage(page)
            }

            CATEGORY_ADVANCED -> {
                toolbar.setTitle(R.string.card_advanced_title)
                val page = inflater.inflate(R.layout.page_advanced_settings, container, false)
                container.addView(page)
                bindAdvancedPage(page)
            }

            else -> finish()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshCallback?.invoke()
    }

    // -------------------------------------------------------------------------
    // Status Page
    // -------------------------------------------------------------------------

    private fun bindStatusPage(view: View) {
        val tvAccessibility = view.findViewById<TextView>(R.id.tvAccessibilityStatus)
        val tvNotification = view.findViewById<TextView>(R.id.tvNotificationStatus)
        val tvBattery = view.findViewById<TextView>(R.id.tvBatteryStatus)

        view.findViewById<MaterialButton>(R.id.btnAccessibilitySettings).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        view.findViewById<MaterialButton>(R.id.btnNotificationSettings).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        view.findViewById<MaterialButton>(R.id.btnBatteryOptimization).setOnClickListener {
            AppHelperUtils.openBatteryOptimizationSettings(this)
        }
        view.findViewById<View>(R.id.rowSetupWizard).setOnClickListener {
            startActivity(Intent(this, SetupWizardActivity::class.java))
        }

        refreshCallback = {
            val accEnabled = AppHelperUtils.isAccessibilityServiceEnabled(this)
            val notiEnabled = AppHelperUtils.isNotificationListenerEnabled(this)
            val batteryExempt = AppHelperUtils.isIgnoringBatteryOptimizations(this)
            applyStatusPill(
                tvAccessibility,
                accEnabled,
                getString(if (accEnabled) R.string.status_on else R.string.status_off)
            )
            applyStatusPill(
                tvNotification,
                notiEnabled,
                getString(if (notiEnabled) R.string.status_on else R.string.status_off)
            )
            applyStatusPill(
                tvBattery,
                batteryExempt,
                getString(
                    if (batteryExempt) R.string.status_battery_exempt else R.string.status_battery_optimized
                )
            )
            if (notiEnabled) {
                AppHelperUtils.requestNotificationListenerRebind(this)
            }
        }
    }

    private fun applyStatusPill(view: TextView, enabled: Boolean, label: String) {
        view.text = label
        val bgColor = ContextCompat.getColor(
            this,
            if (enabled) R.color.status_on_bg else R.color.status_off_bg
        )
        val textColor = ContextCompat.getColor(
            this,
            if (enabled) R.color.status_on_text else R.color.status_off_text
        )
        view.backgroundTintList = ColorStateList.valueOf(bgColor)
        view.setTextColor(textColor)
    }

    // -------------------------------------------------------------------------
    // Home Shortcuts Page (auto-save)
    // -------------------------------------------------------------------------

    private fun bindHomePage(view: View) {
        val swStar = view.findViewById<MaterialSwitch>(R.id.swHomeStar)
        val rowPickStar = view.findViewById<View>(R.id.rowPickHomeStarApp)
        val ivStarIcon = view.findViewById<ImageView>(R.id.ivHomeStarIcon)
        val tvStarLabel = view.findViewById<TextView>(R.id.tvHomeStarAppLabel)
        val swPound = view.findViewById<MaterialSwitch>(R.id.swHomePound)
        val swMannerToast = view.findViewById<MaterialSwitch>(R.id.swMannerToast)

        rowPickStar.setOnClickListener {
            startActivity(
                AppPickerActivity.createIntent(
                    context = this,
                    mode = AppPickerActivity.MODE_HOME_STAR,
                    title = getString(R.string.label_home_star_target)
                )
            )
        }

        refreshCallback = {
            val config = AppPrefs.loadConfig(this)
            swStar.setOnCheckedChangeListener(null)
            swPound.setOnCheckedChangeListener(null)
            swMannerToast.setOnCheckedChangeListener(null)

            swStar.isChecked = config.enableHomeStarLaunch
            swPound.isChecked = config.enableHomePoundManner
            swMannerToast.isChecked = config.showMannerModeToast

            tvStarLabel.text = AppHelperUtils.getAppLabel(this, config.homeStarTargetPackage)
            val icon = AppHelperUtils.getAppIcon(this, config.homeStarTargetPackage)
            if (icon != null) {
                ivStarIcon.setImageDrawable(icon)
            } else {
                ivStarIcon.setImageResource(android.R.drawable.sym_def_app_icon)
            }

            swStar.setOnCheckedChangeListener { _, isChecked ->
                val latest = AppPrefs.loadConfig(this)
                AppPrefs.saveConfig(this, latest.copy(enableHomeStarLaunch = isChecked))
            }
            swPound.setOnCheckedChangeListener { _, isChecked ->
                val latest = AppPrefs.loadConfig(this)
                AppPrefs.saveConfig(this, latest.copy(enableHomePoundManner = isChecked))
            }
            swMannerToast.setOnCheckedChangeListener { _, isChecked ->
                val latest = AppPrefs.loadConfig(this)
                AppPrefs.saveConfig(this, latest.copy(showMannerModeToast = isChecked))
            }
        }
    }

    // -------------------------------------------------------------------------
    // Media Control Page (auto-save + conditional Apple Music section)
    // -------------------------------------------------------------------------

    private fun bindMediaPage(view: View) {
        val swMedia = view.findViewById<MaterialSwitch>(R.id.swMediaEnable)
        val rowSelectApps = view.findViewById<View>(R.id.rowSelectMediaApps)
        val tvCount = view.findViewById<TextView>(R.id.tvMediaAppsCount)
        val actvSeek = view.findViewById<MaterialAutoCompleteTextView>(R.id.actvSeekSeconds)
        val sectionAppleMusic = view.findViewById<View>(R.id.sectionAppleMusic)
        val swSeekUiFallback = view.findViewById<MaterialSwitch>(R.id.swSeekUiFallback)

        rowSelectApps.setOnClickListener {
            startActivity(
                AppPickerActivity.createIntent(
                    context = this,
                    mode = AppPickerActivity.MODE_MEDIA_WHITELIST,
                    title = getString(R.string.label_select_media_apps)
                )
            )
        }

        val seekValues = (KeyHelperConfig.MIN_SEEK_STEP_SEC..KeyHelperConfig.MAX_SEEK_STEP_SEC).toList()
        val seekLabels = seekValues.map { getString(R.string.seek_seconds_format, it) }
        val seekAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, seekLabels)
        actvSeek.setAdapter(seekAdapter)
        actvSeek.setOnItemClickListener { _, _, position, _ ->
            val selectedSec = seekValues[position]
            val latest = AppPrefs.loadConfig(this)
            AppPrefs.saveConfig(this, latest.copy(seekStepMs = selectedSec * 1000L))
        }

        refreshCallback = {
            val config = AppPrefs.loadConfig(this)
            swMedia.setOnCheckedChangeListener(null)
            swSeekUiFallback.setOnCheckedChangeListener(null)

            swMedia.isChecked = config.enableMediaControl
            tvCount.text = getString(R.string.label_media_apps_count, config.mediaWhitelist.size)

            val selectedSeekSec = (config.seekStepMs / 1000L).toInt()
                .coerceIn(KeyHelperConfig.MIN_SEEK_STEP_SEC, KeyHelperConfig.MAX_SEEK_STEP_SEC)
            actvSeek.setText(seekLabels[selectedSeekSec - 1], false)

            val hasAppleMusic = KeyHelperConfig.APPLE_MUSIC_PACKAGE in config.mediaWhitelist
            sectionAppleMusic.visibility = if (hasAppleMusic) View.VISIBLE else View.GONE
            swSeekUiFallback.isChecked = config.enableSeekUiFallback

            swMedia.setOnCheckedChangeListener { _, isChecked ->
                val latest = AppPrefs.loadConfig(this)
                AppPrefs.saveConfig(this, latest.copy(enableMediaControl = isChecked))
            }
            swSeekUiFallback.setOnCheckedChangeListener { _, isChecked ->
                val latest = AppPrefs.loadConfig(this)
                AppPrefs.saveConfig(this, latest.copy(enableSeekUiFallback = isChecked))
            }
        }
    }

    // -------------------------------------------------------------------------
    // Page Scroll Page (auto-save)
    // -------------------------------------------------------------------------

    private fun bindScrollPage(view: View) {
        val swScroll = view.findViewById<MaterialSwitch>(R.id.swScrollEnable)
        val rowSelectApps = view.findViewById<View>(R.id.rowSelectScrollApps)
        val tvCount = view.findViewById<TextView>(R.id.tvScrollAppsCount)
        val tvScrollAmount = view.findViewById<TextView>(R.id.tvScrollAmountLabel)
        val sliderScroll = view.findViewById<Slider>(R.id.sliderScrollAmount)

        rowSelectApps.setOnClickListener {
            startActivity(
                AppPickerActivity.createIntent(
                    context = this,
                    mode = AppPickerActivity.MODE_SCROLL_WHITELIST,
                    title = getString(R.string.label_select_scroll_apps)
                )
            )
        }

        sliderScroll.addOnChangeListener { _, value, fromUser ->
            val percent = value.toInt()
            tvScrollAmount.text = getString(
                R.string.scroll_amount_format,
                percent,
                scrollAmountDescriptor(percent)
            )
            if (fromUser) {
                val latest = AppPrefs.loadConfig(this)
                AppPrefs.saveConfig(this, latest.copy(pageScrollAmountPercent = percent))
            }
        }

        refreshCallback = {
            val config = AppPrefs.loadConfig(this)
            swScroll.setOnCheckedChangeListener(null)

            swScroll.isChecked = config.enablePageScroll
            tvCount.text = getString(R.string.label_scroll_apps_count, config.scrollWhitelist.size)

            val snapped = ((config.pageScrollAmountPercent + 2) / 5 * 5)
                .coerceIn(KeyHelperConfig.MIN_PAGE_SCROLL_PERCENT, KeyHelperConfig.MAX_PAGE_SCROLL_PERCENT)
            sliderScroll.value = snapped.toFloat()
            tvScrollAmount.text = getString(
                R.string.scroll_amount_format,
                snapped,
                scrollAmountDescriptor(snapped)
            )

            swScroll.setOnCheckedChangeListener { _, isChecked ->
                val latest = AppPrefs.loadConfig(this)
                AppPrefs.saveConfig(this, latest.copy(enablePageScroll = isChecked))
            }
        }
    }

    private fun scrollAmountDescriptor(percent: Int): String {
        return when {
            percent <= 30 -> getString(R.string.scroll_amount_small)
            percent >= 60 -> getString(R.string.scroll_amount_large)
            else -> getString(R.string.scroll_amount_medium)
        }
    }

    // -------------------------------------------------------------------------
    // Advanced Settings Page (auto-save)
    // -------------------------------------------------------------------------

    private fun bindAdvancedPage(view: View) {
        val swIme = view.findViewById<MaterialSwitch>(R.id.swImePause)
        val tvLongPress = view.findViewById<TextView>(R.id.tvLongPressLabel)
        val sliderLongPress = view.findViewById<Slider>(R.id.sliderLongPress)
        val rowExport = view.findViewById<View>(R.id.rowExportJson)
        val rowImport = view.findViewById<View>(R.id.rowImportJson)
        val swHideIcon = view.findViewById<MaterialSwitch>(R.id.swHideIcon)

        sliderLongPress.addOnChangeListener { _, value, fromUser ->
            val ms = value.toLong()
            tvLongPress.text = getString(R.string.long_press_format, ms)
            if (fromUser) {
                val latest = AppPrefs.loadConfig(this)
                AppPrefs.saveConfig(this, latest.copy(longPressTimeoutMs = ms))
            }
        }

        rowExport.setOnClickListener {
            exportConfigLauncher.launch("t9_keyhelper_config.json")
        }
        rowImport.setOnClickListener {
            importConfigLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
        }

        refreshCallback = {
            val config = AppPrefs.loadConfig(this)
            swIme.setOnCheckedChangeListener(null)
            swHideIcon.setOnCheckedChangeListener(null)

            swIme.isChecked = config.pauseWhenImeVisible

            val snappedMs = ((config.longPressTimeoutMs + 25L) / 50L * 50L)
                .coerceIn(KeyHelperConfig.MIN_LONG_PRESS_MS, KeyHelperConfig.MAX_LONG_PRESS_MS)
            sliderLongPress.value = snappedMs.toFloat()
            tvLongPress.text = getString(R.string.long_press_format, snappedMs)

            swHideIcon.isChecked = isLauncherIconHidden()

            swIme.setOnCheckedChangeListener { _, isChecked ->
                val latest = AppPrefs.loadConfig(this)
                AppPrefs.saveConfig(this, latest.copy(pauseWhenImeVisible = isChecked))
            }
            swHideIcon.setOnCheckedChangeListener { _, isChecked ->
                setLauncherIconHidden(isChecked)
            }
        }
    }

    // -------------------------------------------------------------------------
    // JSON Export / Import (SAF)
    // -------------------------------------------------------------------------

    private fun exportConfigToUri(uri: Uri) {
        try {
            val json = AppPrefs.loadConfig(this).toJson()
            contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(json.toByteArray(Charsets.UTF_8))
                stream.flush()
            } ?: error("OutputStream is null")
            Toast.makeText(this, R.string.toast_export_success, Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, R.string.toast_export_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun importConfigFromUri(uri: Uri) {
        try {
            val raw = contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).readText()
            } ?: error("InputStream is null")
            val imported = KeyHelperConfig.fromJson(raw)
            AppPrefs.saveConfig(this, imported)
            refreshCallback?.invoke()
            Toast.makeText(this, R.string.toast_import_success, Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, R.string.toast_import_failed, Toast.LENGTH_SHORT).show()
        }
    }

    // -------------------------------------------------------------------------
    // Launcher Alias Icon Toggle
    // -------------------------------------------------------------------------

    private fun isLauncherIconHidden(): Boolean {
        return packageManager.getComponentEnabledSetting(launcherAliasComponent) ==
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    }

    private fun setLauncherIconHidden(hidden: Boolean) {
        if (isLauncherIconHidden() == hidden) return
        val newState = if (hidden) {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
        packageManager.setComponentEnabledSetting(
            launcherAliasComponent,
            newState,
            PackageManager.DONT_KILL_APP
        )
    }

    companion object {
        private const val EXTRA_CATEGORY = "extra_category"

        const val CATEGORY_STATUS = "status"
        const val CATEGORY_HOME = "home"
        const val CATEGORY_MEDIA = "media"
        const val CATEGORY_SCROLL = "scroll"
        const val CATEGORY_ADVANCED = "advanced"

        fun createIntent(context: Context, category: String): Intent {
            return Intent(context, SettingsDetailActivity::class.java)
                .putExtra(EXTRA_CATEGORY, category)
        }
    }
}
