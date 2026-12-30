package com.applemusickeyhelper

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.card.MaterialCardView

class MainActivity : AppCompatActivity() {

    private lateinit var cardHeroStatus: MaterialCardView
    private lateinit var heroIconContainer: FrameLayout
    private lateinit var ivHeroIcon: ImageView
    private lateinit var tvHeroTitle: TextView
    private lateinit var tvHeroSummary: TextView
    private lateinit var tvHeroPill: TextView

    private lateinit var tvHomeSummary: TextView
    private lateinit var tvMediaSummary: TextView
    private lateinit var tvScrollSummary: TextView
    private lateinit var tvAdvancedSummary: TextView

    private val launcherAliasComponent by lazy {
        ComponentName(this, "$packageName.LauncherAlias")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!AppPrefs.isOnboardingDone(this)) {
            startActivity(Intent(this, SetupWizardActivity::class.java))
            finish()
            return
        }

        setContentView(R.layout.activity_main)

        cardHeroStatus = findViewById(R.id.cardHeroStatus)
        heroIconContainer = findViewById(R.id.heroIconContainer)
        ivHeroIcon = findViewById(R.id.ivHeroIcon)
        tvHeroTitle = findViewById(R.id.tvHeroTitle)
        tvHeroSummary = findViewById(R.id.tvHeroSummary)
        tvHeroPill = findViewById(R.id.tvHeroPill)

        tvHomeSummary = findViewById(R.id.tvHomeSummary)
        tvMediaSummary = findViewById(R.id.tvMediaSummary)
        tvScrollSummary = findViewById(R.id.tvScrollSummary)
        tvAdvancedSummary = findViewById(R.id.tvAdvancedSummary)

        cardHeroStatus.setOnClickListener {
            openDetail(SettingsDetailActivity.CATEGORY_STATUS)
        }
        findViewById<View>(R.id.rowHomeShortcuts).setOnClickListener {
            openDetail(SettingsDetailActivity.CATEGORY_HOME)
        }
        findViewById<View>(R.id.rowMediaControl).setOnClickListener {
            openDetail(SettingsDetailActivity.CATEGORY_MEDIA)
        }
        findViewById<View>(R.id.rowPageScroll).setOnClickListener {
            openDetail(SettingsDetailActivity.CATEGORY_SCROLL)
        }
        findViewById<View>(R.id.rowAdvanced).setOnClickListener {
            openDetail(SettingsDetailActivity.CATEGORY_ADVANCED)
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::cardHeroStatus.isInitialized) return
        refreshDashboard()
    }

    private fun openDetail(category: String) {
        startActivity(SettingsDetailActivity.createIntent(this, category))
    }

    private fun refreshDashboard() {
        val accessibilityEnabled = AppHelperUtils.isAccessibilityServiceEnabled(this)
        val notificationEnabled = AppHelperUtils.isNotificationListenerEnabled(this)
        val batteryExempt = AppHelperUtils.isIgnoringBatteryOptimizations(this)
        if (notificationEnabled) {
            AppHelperUtils.requestNotificationListenerRebind(this)
        }

        val allReady = accessibilityEnabled && notificationEnabled && batteryExempt
        if (allReady) {
            cardHeroStatus.setCardBackgroundColor(ContextCompat.getColor(this, R.color.hero_active_bg))
            heroIconContainer.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.hero_active_pill_bg))
            ivHeroIcon.setImageResource(R.drawable.ic_check_circle)
            tvHeroTitle.setText(R.string.hero_title_ready)
            tvHeroTitle.setTextColor(ContextCompat.getColor(this, R.color.hero_active_title))
            tvHeroSummary.text = "ユーザー補助・通知・バッテリー除外が有効です"
            tvHeroSummary.setTextColor(ContextCompat.getColor(this, R.color.hero_active_sub))
            tvHeroPill.setText(R.string.hero_pill_active)
            tvHeroPill.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.hero_active_pill_bg))
            tvHeroPill.setTextColor(ContextCompat.getColor(this, R.color.hero_active_pill_text))
        } else {
            cardHeroStatus.setCardBackgroundColor(ContextCompat.getColor(this, R.color.hero_warn_bg))
            heroIconContainer.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.hero_warn_pill_bg))
            ivHeroIcon.setImageResource(R.drawable.ic_warning_circle)
            tvHeroTitle.setText(R.string.hero_title_setup_needed)
            tvHeroTitle.setTextColor(ContextCompat.getColor(this, R.color.hero_warn_title))
            val missing = buildList {
                if (!accessibilityEnabled) add("ユーザー補助")
                if (!notificationEnabled) add("通知へのアクセス")
                if (!batteryExempt) add("バッテリー最適化除外")
            }.joinToString("・")
            tvHeroSummary.text = "${missing}が未設定です（タップして設定）"
            tvHeroSummary.setTextColor(ContextCompat.getColor(this, R.color.hero_warn_sub))
            tvHeroPill.setText(R.string.hero_pill_inactive)
            tvHeroPill.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.hero_warn_pill_bg))
            tvHeroPill.setTextColor(ContextCompat.getColor(this, R.color.hero_warn_pill_text))
        }

        val config = AppPrefs.loadConfig(this)

        val starAppLabel = AppHelperUtils.getAppLabel(this, config.homeStarTargetPackage)
        tvHomeSummary.text = "* 起動: ${onOff(config.enableHomeStarLaunch)}（$starAppLabel）/ # マナー: ${onOff(config.enableHomePoundManner)}"

        val seekSeconds = (config.seekStepMs / 1000L).coerceAtLeast(1L)
        tvMediaSummary.text = "${onOff(config.enableMediaControl)} / 対象: ${config.mediaWhitelist.size}件 / シーク: ${seekSeconds}秒"

        tvScrollSummary.text = "${onOff(config.enablePageScroll)} / 対象: ${config.scrollWhitelist.size}件 / 移動量: ${config.pageScrollAmountPercent}%"

        val iconHidden = isLauncherIconHidden()
        tvAdvancedSummary.text = "IME一時停止: ${onOff(config.pauseWhenImeVisible)} / 長押し: ${config.longPressTimeoutMs} ms / アイコン: ${if (iconHidden) "非表示" else "表示中"}"
    }

    private fun onOff(value: Boolean): String = if (value) "ON" else "OFF"

    private fun isLauncherIconHidden(): Boolean {
        return packageManager.getComponentEnabledSetting(launcherAliasComponent) ==
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    }
}
