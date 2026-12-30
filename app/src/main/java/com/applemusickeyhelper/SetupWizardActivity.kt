package com.applemusickeyhelper

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator

class SetupWizardActivity : AppCompatActivity() {

    private lateinit var tvStep: TextView
    private lateinit var progressWizard: LinearProgressIndicator
    private lateinit var tvTitle: TextView
    private lateinit var tvDesc: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnAction: MaterialButton
    private lateinit var btnBack: MaterialButton
    private lateinit var btnNext: MaterialButton

    private var currentStep = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup_wizard)

        currentStep = savedInstanceState?.getInt(STATE_STEP, 0) ?: 0

        tvStep = findViewById(R.id.tvWizardStep)
        progressWizard = findViewById(R.id.progressWizard)
        tvTitle = findViewById(R.id.tvWizardTitle)
        tvDesc = findViewById(R.id.tvWizardDesc)
        tvStatus = findViewById(R.id.tvWizardStatus)
        btnAction = findViewById(R.id.btnWizardAction)
        btnBack = findViewById(R.id.btnWizardBack)
        btnNext = findViewById(R.id.btnWizardNext)

        btnAction.setOnClickListener {
            when (currentStep) {
                0 -> startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                1 -> startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                2 -> AppHelperUtils.openBatteryOptimizationSettings(this)
            }
        }

        btnBack.setOnClickListener {
            if (currentStep > 0) {
                currentStep--
                renderStep()
            }
        }

        btnNext.setOnClickListener {
            if (currentStep < 3) {
                currentStep++
                renderStep()
            } else {
                AppPrefs.setOnboardingDone(this, true)
                startActivity(Intent(this, MainActivity::class.java))
                finish()
            }
        }

        renderStep()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_STEP, currentStep)
    }

    override fun onResume() {
        super.onResume()
        renderStep()
    }

    private fun renderStep() {
        tvStep.text = getString(R.string.wizard_step_format, currentStep + 1)
        progressWizard.progress = currentStep + 1
        btnBack.visibility = if (currentStep == 0) View.INVISIBLE else View.VISIBLE

        when (currentStep) {
            0 -> {
                val enabled = AppHelperUtils.isAccessibilityServiceEnabled(this)
                tvTitle.setText(R.string.wizard_step1_title)
                tvDesc.setText(R.string.wizard_step1_desc)
                tvStatus.visibility = View.VISIBLE
                applyStatusPill(
                    enabled = enabled,
                    label = getString(if (enabled) R.string.status_on else R.string.status_off)
                )
                btnAction.visibility = View.VISIBLE
                btnAction.setText(R.string.btn_open_accessibility_settings)
                btnNext.setText(R.string.wizard_btn_next)
            }

            1 -> {
                val enabled = AppHelperUtils.isNotificationListenerEnabled(this)
                if (enabled) {
                    AppHelperUtils.requestNotificationListenerRebind(this)
                }
                tvTitle.setText(R.string.wizard_step2_title)
                tvDesc.setText(R.string.wizard_step2_desc)
                tvStatus.visibility = View.VISIBLE
                applyStatusPill(
                    enabled = enabled,
                    label = getString(if (enabled) R.string.status_on else R.string.status_off)
                )
                btnAction.visibility = View.VISIBLE
                btnAction.setText(R.string.btn_open_notification_settings)
                btnNext.setText(R.string.wizard_btn_next)
            }

            2 -> {
                val exempt = AppHelperUtils.isIgnoringBatteryOptimizations(this)
                tvTitle.setText(R.string.wizard_step_battery_title)
                tvDesc.setText(R.string.wizard_step_battery_desc)
                tvStatus.visibility = View.VISIBLE
                applyStatusPill(
                    enabled = exempt,
                    label = getString(
                        if (exempt) R.string.status_battery_exempt else R.string.status_battery_optimized
                    )
                )
                btnAction.visibility = View.VISIBLE
                btnAction.setText(R.string.btn_disable_battery_optimization)
                btnNext.setText(R.string.wizard_btn_next)
            }

            else -> {
                tvTitle.setText(R.string.wizard_step3_title)
                tvDesc.setText(R.string.wizard_step3_desc)
                tvStatus.visibility = View.GONE
                btnAction.visibility = View.GONE
                btnNext.setText(R.string.wizard_btn_start)
            }
        }
    }

    private fun applyStatusPill(enabled: Boolean, label: String) {
        tvStatus.text = "現在の状態: $label"
        val bgColor = ContextCompat.getColor(
            this,
            if (enabled) R.color.status_on_bg else R.color.status_off_bg
        )
        val textColor = ContextCompat.getColor(
            this,
            if (enabled) R.color.status_on_text else R.color.status_off_text
        )
        tvStatus.backgroundTintList = ColorStateList.valueOf(bgColor)
        tvStatus.setTextColor(textColor)
    }

    companion object {
        private const val STATE_STEP = "wizard_step"
    }
}
