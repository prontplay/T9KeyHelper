package com.applemusickeyhelper

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.radiobutton.MaterialRadioButton

class AppPickerActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_app_picker)

        val mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_MEDIA_WHITELIST
        val title = intent.getStringExtra(EXTRA_TITLE) ?: getString(R.string.app_name)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbarAppPicker)
        toolbar.title = title
        toolbar.setNavigationOnClickListener { finish() }

        val priorityPackages = when (mode) {
            MODE_SCROLL_WHITELIST -> KeyHelperConfig.PRIORITY_SCROLL_PACKAGES
            else -> KeyHelperConfig.PRIORITY_MEDIA_PACKAGES
        }

        val apps = AppHelperUtils.getInstalledLauncherApps(this, priorityPackages)
        val tvEmpty = findViewById<TextView>(R.id.tvAppPickerEmpty)
        val listView = findViewById<ListView>(R.id.lvApps)

        if (apps.isEmpty()) {
            tvEmpty.visibility = View.VISIBLE
            listView.visibility = View.GONE
            return
        }

        val config = AppPrefs.loadConfig(this)
        val isSingleChoice = (mode == MODE_HOME_STAR)
        var selectedSinglePkg = config.homeStarTargetPackage
        val selectedMultiSet = linkedSetOf<String>().apply {
            addAll(
                when (mode) {
                    MODE_MEDIA_WHITELIST -> config.mediaWhitelist
                    MODE_SCROLL_WHITELIST -> config.scrollWhitelist
                    else -> emptySet()
                }
            )
        }

        val adapter = object : ArrayAdapter<InstalledAppItem>(this, 0, apps) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = convertView ?: LayoutInflater.from(context)
                    .inflate(R.layout.item_app_picker, parent, false)
                val item = apps[position]
                val ivIcon = row.findViewById<ImageView>(R.id.ivAppIcon)
                val tvName = row.findViewById<TextView>(R.id.tvAppName)
                val cb = row.findViewById<MaterialCheckBox>(R.id.cbSelected)
                val rb = row.findViewById<MaterialRadioButton>(R.id.rbSelected)

                if (item.icon != null) {
                    ivIcon.setImageDrawable(item.icon)
                } else {
                    ivIcon.setImageResource(android.R.drawable.sym_def_app_icon)
                }
                tvName.text = item.label

                if (isSingleChoice) {
                    cb.visibility = View.GONE
                    rb.visibility = View.VISIBLE
                    rb.isChecked = (item.packageName == selectedSinglePkg)
                } else {
                    rb.visibility = View.GONE
                    cb.visibility = View.VISIBLE
                    cb.isChecked = item.packageName in selectedMultiSet
                }
                return row
            }
        }

        listView.adapter = adapter
        listView.setOnItemClickListener { _, _, position, _ ->
            val pkg = apps[position].packageName
            val latest = AppPrefs.loadConfig(this)
            when (mode) {
                MODE_HOME_STAR -> {
                    selectedSinglePkg = pkg
                    AppPrefs.saveConfig(this, latest.copy(homeStarTargetPackage = pkg))
                    finish()
                }

                MODE_MEDIA_WHITELIST -> {
                    if (!selectedMultiSet.remove(pkg)) {
                        selectedMultiSet.add(pkg)
                    }
                    AppPrefs.saveConfig(this, latest.copy(mediaWhitelist = selectedMultiSet.toSet()))
                    adapter.notifyDataSetChanged()
                }

                MODE_SCROLL_WHITELIST -> {
                    if (!selectedMultiSet.remove(pkg)) {
                        selectedMultiSet.add(pkg)
                    }
                    AppPrefs.saveConfig(this, latest.copy(scrollWhitelist = selectedMultiSet.toSet()))
                    adapter.notifyDataSetChanged()
                }
            }
        }
    }

    companion object {
        private const val EXTRA_MODE = "extra_mode"
        private const val EXTRA_TITLE = "extra_title"

        const val MODE_HOME_STAR = "home_star"
        const val MODE_MEDIA_WHITELIST = "media_whitelist"
        const val MODE_SCROLL_WHITELIST = "scroll_whitelist"

        fun createIntent(context: Context, mode: String, title: String): Intent {
            return Intent(context, AppPickerActivity::class.java)
                .putExtra(EXTRA_MODE, mode)
                .putExtra(EXTRA_TITLE, title)
        }
    }
}
