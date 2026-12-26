package com.monuk7735.nope.upifwd

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * On-device APK builder and installer with quick-select presets for popular UPI apps,
 * installed-forwarder management, and PackageInstaller integration.
 */
class InstallerActivity : Activity() {

    private data class UpiPreset(val name: String, val packageName: String)

    private val presets = listOf(
        UpiPreset("Google Pay", "com.google.android.apps.nbu.paisa.user"),
        UpiPreset("PhonePe", "com.phonepe.app"),
        UpiPreset("Paytm", "net.one97.paytm"),
        UpiPreset("BHIM", "in.org.npci.upiapp"),
        UpiPreset("Amazon Pay", "in.amazon.mShop.android.shopping"),
        UpiPreset("CRED", "com.dreamplug.androidapp"),
        UpiPreset("Navi", "com.naviapp"),
        UpiPreset("Super.money", "money.super.payments"),
        UpiPreset("Tata Neu", "com.tatadigital.tcp"),
        UpiPreset("WhatsApp", "com.whatsapp"),
        UpiPreset("FamPay", "com.fampay.in"),
        UpiPreset("MobiKwik", "com.mobikwik_new")
    )

    private lateinit var packageInput: EditText
    private lateinit var labelInput: EditText
    private lateinit var installButton: Button
    private lateinit var statusText: TextView
    private lateinit var permissionBadge: TextView
    private lateinit var customShortcutsContainer: LinearLayout
    private lateinit var presetsContainer: LinearLayout
    private lateinit var installedContainer: LinearLayout

    private var selectedPackage: String? = null
    private var isProgrammaticEdit = false
    private val executor = Executors.newSingleThreadExecutor()

    private val installReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)

            when (status) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirmIntent = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                    if (confirmIntent != null) {
                        confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivity(confirmIntent)
                        appendStatus("Waiting for system install confirmation...")
                    } else {
                        setBusy(false, "Missing confirmation intent from PackageInstaller.")
                    }
                }
                PackageInstaller.STATUS_SUCCESS -> {
                    setBusy(false, "Installed successfully!")
                    refreshDynamicSections()
                }
                else -> {
                    setBusy(false, "Install failed (status=$status): ${message ?: "unknown error"}")
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val outerContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(COLOR_BG)
            setOnApplyWindowInsetsListener { view, insets ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bars = insets.getInsets(
                        WindowInsets.Type.systemBars() or
                            WindowInsets.Type.displayCutout() or
                            WindowInsets.Type.ime()
                    )
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    view.setPadding(
                        insets.systemWindowInsetLeft,
                        insets.systemWindowInsetTop,
                        insets.systemWindowInsetRight,
                        insets.systemWindowInsetBottom
                    )
                }
                insets
            }
        }

        val rootScroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(18)
            setPadding(pad, dp(16), pad, dp(24))
        }

        root.addView(buildHeaderSection())
        root.addView(spacer(16))
        root.addView(buildBuilderCard())
        root.addView(spacer(16))
        root.addView(buildCustomShortcutsCard())
        root.addView(spacer(16))
        root.addView(buildPresetsCard())
        root.addView(spacer(16))
        root.addView(buildInstalledCard())

        rootScroll.addView(root)
        outerContainer.addView(rootScroll)
        setContentView(outerContainer)
        outerContainer.requestApplyInsets()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.setSystemBarsAppearance(
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            window.statusBarColor = COLOR_BG
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }

        val filter = IntentFilter(ACTION_INSTALL_RESULT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(installReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(installReceiver, filter)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshDynamicSections()
    }

    override fun onDestroy() {
        unregisterReceiver(installReceiver)
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun buildHeaderSection(): View {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(this).apply {
            text = "NopeUPI Forwarder"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setTextColor(COLOR_TEXT_PRIMARY)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        permissionBadge = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            setOnClickListener { openInstallPermissionSettings() }
        }

        topRow.addView(title)
        topRow.addView(permissionBadge)

        val subtitle = TextView(this).apply {
            text = "Build, sign & install upi:// forwarders with any package name directly on-device."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(COLOR_TEXT_SECONDARY)
            setPadding(0, dp(4), 0, 0)
        }

        header.addView(topRow)
        header.addView(subtitle)
        return header
    }

    private fun buildBuilderCard(): View {
        val card = createCardLayout()

        card.addView(sectionTitle("Custom Forwarder"))
        card.addView(spacer(10))

        packageInput = EditText(this).apply {
            hint = "Package name (e.g. com.phonepe.app)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setTextColor(COLOR_TEXT_PRIMARY)
            setHintTextColor(COLOR_TEXT_MUTED)
            background = roundedDrawable(COLOR_INPUT_BG, COLOR_BORDER, 12, 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    if (isProgrammaticEdit) return
                    val current = s?.toString()?.trim()
                    if (selectedPackage != null && current != selectedPackage) {
                        selectedPackage = null
                        populateCustomShortcuts()
                        populatePresets()
                    }
                }
            })
        }

        labelInput = EditText(this).apply {
            hint = "App label (optional, default: NopeUPI Forwarder)"
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setTextColor(COLOR_TEXT_PRIMARY)
            setHintTextColor(COLOR_TEXT_MUTED)
            background = roundedDrawable(COLOR_INPUT_BG, COLOR_BORDER, 12, 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        installButton = Button(this).apply {
            text = "Build & Install Forwarder"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = roundedDrawable(COLOR_PRIMARY, null, 12, 0)
            setPadding(dp(16), dp(13), dp(16), dp(13))
            stateListAnimator = null
            setOnClickListener { onInstallClicked() }
        }

        statusText = TextView(this).apply {
            text = "Ready. Pick a UPI app below or enter a package name."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(COLOR_TEXT_SECONDARY)
            typeface = Typeface.MONOSPACE
            background = roundedDrawable(COLOR_STATUS_BG, COLOR_BORDER, 10, 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        card.addView(packageInput)
        card.addView(spacer(10))
        card.addView(labelInput)
        card.addView(spacer(14))
        card.addView(installButton)
        card.addView(spacer(12))
        card.addView(statusText)
        return card
    }

    private fun buildCustomShortcutsCard(): View {
        val card = createCardLayout()

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(sectionTitle("Saved Shortcuts"))
        titleCol.addView(TextView(this).apply {
            text = "Save custom package names for one-tap reuse."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(COLOR_TEXT_SECONDARY)
            setPadding(0, dp(2), 0, 0)
        })

        val addButton = TextView(this).apply {
            text = "+ Add"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(COLOR_PRIMARY)
            background = roundedDrawable(COLOR_SELECTED_BG, COLOR_PRIMARY, 10, 1)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { showAddShortcutDialog() }
        }

        headerRow.addView(titleCol)
        headerRow.addView(addButton)

        customShortcutsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, 0)
        }

        card.addView(headerRow)
        card.addView(customShortcutsContainer)
        return card
    }

    private fun buildPresetsCard(): View {
        val card = createCardLayout()
        card.addView(sectionTitle("Quick UPI Presets"))
        card.addView(TextView(this).apply {
            text = "Tap any app to fill its package name and label."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(COLOR_TEXT_SECONDARY)
            setPadding(0, dp(2), 0, dp(10))
        })

        presetsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        card.addView(presetsContainer)
        return card
    }

    private fun buildInstalledCard(): View {
        val card = createCardLayout()
        card.addView(sectionTitle("Installed Forwarders"))
        card.addView(TextView(this).apply {
            text = "Active PayProxyActivity handlers registered for upi://pay."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(COLOR_TEXT_SECONDARY)
            setPadding(0, dp(2), 0, dp(10))
        })

        installedContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        card.addView(installedContainer)
        return card
    }

    private fun refreshDynamicSections() {
        updatePermissionBadge()
        populateCustomShortcuts()
        populatePresets()
        populateInstalledForwarders()
    }

    private fun populateCustomShortcuts() {
        customShortcutsContainer.removeAllViews()
        val shortcuts = loadCustomShortcuts()
        if (shortcuts.isEmpty()) {
            customShortcutsContainer.addView(TextView(this).apply {
                text = "No saved shortcuts yet. Tap + Add to store one."
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(COLOR_TEXT_MUTED)
            })
            return
        }

        shortcuts.forEachIndexed { index, shortcut ->
            val isInstalled = isPackageInstalled(shortcut.packageName)
            val isSelected = selectedPackage == shortcut.packageName

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val bg = if (isSelected) COLOR_SELECTED_BG else COLOR_INPUT_BG
                val border = if (isSelected) COLOR_PRIMARY else COLOR_BORDER
                background = roundedDrawable(bg, border, 10, if (isSelected) 2 else 1)
                setPadding(dp(12), dp(10), dp(10), dp(10))
                setOnClickListener {
                    selectOrTogglePreset(shortcut)
                }
            }

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val nameRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            nameRow.addView(TextView(this).apply {
                text = shortcut.name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(COLOR_TEXT_PRIMARY)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            })

            nameRow.addView(TextView(this).apply {
                text = if (isInstalled) "Installed" else "Free"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(if (isInstalled) COLOR_WARN_TEXT else COLOR_SUCCESS_TEXT)
                background = roundedDrawable(if (isInstalled) COLOR_WARN_BG else COLOR_SUCCESS_BG, null, 10, 0)
                setPadding(dp(6), dp(2), dp(6), dp(2))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(8)
                }
            })

            infoCol.addView(nameRow)
            infoCol.addView(TextView(this).apply {
                text = shortcut.packageName
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(COLOR_TEXT_SECONDARY)
                setPadding(0, dp(2), 0, 0)
            })

            val removeBtn = TextView(this).apply {
                text = "Remove"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(COLOR_DANGER_TEXT)
                background = roundedDrawable(COLOR_DANGER_BG, null, 8, 0)
                setPadding(dp(9), dp(5), dp(9), dp(5))
                setOnClickListener {
                    val updated = loadCustomShortcuts().filterNot { it.packageName == shortcut.packageName }
                    saveCustomShortcuts(updated)
                    if (selectedPackage == shortcut.packageName) {
                        isProgrammaticEdit = true
                        try {
                            selectedPackage = null
                            packageInput.setText("")
                            labelInput.setText("")
                        } finally {
                            isProgrammaticEdit = false
                        }
                    }
                    populateCustomShortcuts()
                    populatePresets()
                }
            }

            row.addView(infoCol)
            row.addView(removeBtn)
            customShortcutsContainer.addView(row)

            if (index + 1 < shortcuts.size) {
                customShortcutsContainer.addView(spacer(8))
            }
        }
    }

    private fun showAddShortcutDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(20)
            setPadding(pad, dp(12), pad, 0)
        }

        val nameInput = EditText(this).apply {
            hint = "App name (e.g. My Bank UPI)"
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
            setText(labelInput.text.toString().trim())
        }

        val pkgInput = EditText(this).apply {
            hint = "Package name (e.g. com.bank.upi)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
            setText(packageInput.text.toString().trim())
        }

        container.addView(nameInput)
        container.addView(spacer(10))
        container.addView(pkgInput)

        AlertDialog.Builder(this)
            .setTitle("Save Custom Shortcut")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val pkg = pkgInput.text.toString().trim()
                val rawName = nameInput.text.toString().trim()
                if (!PACKAGE_REGEX.matches(pkg)) {
                    setBusy(false, "Shortcut not saved: invalid package name '$pkg'.")
                    return@setPositiveButton
                }
                val name = rawName.ifBlank { pkg }
                val existing = loadCustomShortcuts().filterNot { it.packageName == pkg }.toMutableList()
                existing.add(0, UpiPreset(name, pkg))
                saveCustomShortcuts(existing)
                populateCustomShortcuts()
                setBusy(false, "Saved shortcut '$name' ($pkg).")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun selectOrTogglePreset(preset: UpiPreset) {
        val isSelected = selectedPackage == preset.packageName
        isProgrammaticEdit = true
        try {
            if (isSelected) {
                selectedPackage = null
                packageInput.setText("")
                labelInput.setText("")
            } else {
                selectedPackage = preset.packageName
                packageInput.setText(preset.packageName)
                labelInput.setText(if (preset.name.startsWith("NopeUPI")) preset.name else "NopeUPI (${preset.name})")
            }
        } finally {
            isProgrammaticEdit = false
        }
        populateCustomShortcuts()
        populatePresets()
    }

    private fun loadCustomShortcuts(): MutableList<UpiPreset> {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val raw = prefs.getString(KEY_CUSTOM_SHORTCUTS, null) ?: return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            MutableList(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                UpiPreset(obj.getString("name"), obj.getString("packageName"))
            }
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    private fun saveCustomShortcuts(shortcuts: List<UpiPreset>) {
        val arr = JSONArray()
        for (item in shortcuts) {
            arr.put(JSONObject().apply {
                put("name", item.name)
                put("packageName", item.packageName)
            })
        }
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putString(KEY_CUSTOM_SHORTCUTS, arr.toString())
            .apply()
    }

    private fun updatePermissionBadge() {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls()
        if (allowed) {
            permissionBadge.text = "Install Allowed"
            permissionBadge.setTextColor(COLOR_SUCCESS_TEXT)
            permissionBadge.background = roundedDrawable(COLOR_SUCCESS_BG, null, 20, 0)
        } else {
            permissionBadge.text = "Grant Install"
            permissionBadge.setTextColor(COLOR_WARN_TEXT)
            permissionBadge.background = roundedDrawable(COLOR_WARN_BG, null, 20, 0)
        }
    }

    private fun populatePresets() {
        presetsContainer.removeAllViews()

        for (i in presets.indices step 2) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            row.addView(createPresetTile(presets[i]), tileLayoutParams(endMarginDp = 8))

            if (i + 1 < presets.size) {
                row.addView(createPresetTile(presets[i + 1]), tileLayoutParams(startMarginDp = 0))
            } else {
                row.addView(View(this), tileLayoutParams())
            }

            presetsContainer.addView(row)
            if (i + 2 < presets.size) {
                presetsContainer.addView(spacer(8))
            }
        }
    }

    private fun createPresetTile(preset: UpiPreset): View {
        val isInstalled = isPackageInstalled(preset.packageName)
        val isSelected = selectedPackage == preset.packageName

        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val bg = if (isSelected) COLOR_SELECTED_BG else COLOR_INPUT_BG
            val border = if (isSelected) COLOR_PRIMARY else COLOR_BORDER
            background = roundedDrawable(bg, border, 12, if (isSelected) 2 else 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener {
                selectOrTogglePreset(preset)
            }
        }

        val topLine = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val nameView = TextView(this).apply {
            text = preset.name
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(COLOR_TEXT_PRIMARY)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val badge = TextView(this).apply {
            text = if (isInstalled) "Installed" else "Free"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(if (isInstalled) COLOR_WARN_TEXT else COLOR_SUCCESS_TEXT)
            background = roundedDrawable(if (isInstalled) COLOR_WARN_BG else COLOR_SUCCESS_BG, null, 10, 0)
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }

        topLine.addView(nameView)
        topLine.addView(badge)

        val pkgView = TextView(this).apply {
            text = preset.packageName
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(COLOR_TEXT_MUTED)
            setSingleLine(true)
            setPadding(0, dp(4), 0, 0)
        }

        tile.addView(topLine)
        tile.addView(pkgView)
        return tile
    }

    private fun populateInstalledForwarders() {
        installedContainer.removeAllViews()

        val upiIntent = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay"))
        @Suppress("DEPRECATION")
        val matches = packageManager.queryIntentActivities(upiIntent, PackageManager.MATCH_DEFAULT_ONLY)
            .filter { it.activityInfo.name.endsWith("PayProxyActivity") }

        if (matches.isEmpty()) {
            installedContainer.addView(TextView(this).apply {
                text = "No forwarder apps installed yet."
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(COLOR_TEXT_MUTED)
            })
            return
        }

        matches.forEachIndexed { index, resolveInfo ->
            val pkg = resolveInfo.activityInfo.packageName
            val appLabel = resolveInfo.loadLabel(packageManager).toString()

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedDrawable(COLOR_INPUT_BG, COLOR_BORDER, 10, 1)
                setPadding(dp(12), dp(10), dp(10), dp(10))
            }

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            infoCol.addView(TextView(this).apply {
                text = appLabel
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(COLOR_TEXT_PRIMARY)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            })
            infoCol.addView(TextView(this).apply {
                text = pkg
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(COLOR_TEXT_SECONDARY)
            })

            val uninstallBtn = TextView(this).apply {
                text = "Uninstall"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(COLOR_DANGER_TEXT)
                background = roundedDrawable(COLOR_DANGER_BG, null, 8, 0)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                setOnClickListener {
                    val deleteIntent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))
                    startActivity(deleteIntent)
                }
            }

            row.addView(infoCol)
            row.addView(uninstallBtn)
            installedContainer.addView(row)

            if (index + 1 < matches.size) {
                installedContainer.addView(spacer(8))
            }
        }
    }

    private fun onInstallClicked() {
        val targetPkg = packageInput.text.toString().trim()
        val targetLabel = labelInput.text.toString().trim()

        if (!PACKAGE_REGEX.matches(targetPkg)) {
            setBusy(false, "Invalid package name: '$targetPkg' (e.g. com.vendor.upi)")
            return
        }

        if (targetPkg == packageName) {
            setBusy(false, "Target package cannot match the installer ($packageName).")
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            setBusy(false, "Enable 'Install unknown apps' for NopeUPI Installer, then try again.")
            openInstallPermissionSettings()
            return
        }

        setBusy(true, "Patching & signing APK for $targetPkg...")
        if (isPackageInstalled(targetPkg)) {
            appendStatus("Note: $targetPkg is already installed (will fail if signed by another key).")
        }

        executor.execute {
            try {
                val signedApk = ApkBuilder.buildSignedApk(this, targetPkg, targetLabel)
                runOnUiThread {
                    appendStatus("Signed APK (${signedApk.length() / 1024} KB). Launching PackageInstaller...")
                    installApk(signedApk)
                }
            } catch (t: Throwable) {
                runOnUiThread {
                    setBusy(false, "Build/sign failed: ${t.javaClass.simpleName}: ${t.message}")
                }
            }
        }
    }

    private fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
            )
        }
    }

    private fun installApk(apkFile: File) {
        val installer = packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val sessionId = installer.createSession(params)

        installer.openSession(sessionId).use { session ->
            session.openWrite("base.apk", 0, apkFile.length()).use { out ->
                apkFile.inputStream().use { input -> input.copyTo(out) }
                session.fsync(out)
            }

            val callbackIntent = Intent(ACTION_INSTALL_RESULT).setPackage(packageName)
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(this, sessionId, callbackIntent, flags)
            session.commit(pendingIntent.intentSender)
        }
    }

    private fun isPackageInstalled(pkg: String): Boolean {
        return try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(pkg, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun setBusy(busy: Boolean, message: String) {
        installButton.isEnabled = !busy
        installButton.alpha = if (busy) 0.6f else 1f
        statusText.text = message
    }

    private fun appendStatus(message: String) {
        statusText.text = "${statusText.text}\n$message"
    }

    private fun createCardLayout(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedDrawable(COLOR_CARD, COLOR_BORDER, 16, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
    }

    private fun sectionTitle(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(COLOR_TEXT_PRIMARY)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
    }

    private fun roundedDrawable(fillColor: Int, strokeColor: Int?, radiusDp: Int, strokeDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fillColor)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeColor != null && strokeDp > 0) {
                setStroke(dp(strokeDp), strokeColor)
            }
        }
    }

    private fun tileLayoutParams(startMarginDp: Int = 0, endMarginDp: Int = 0): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(startMarginDp)
            marginEnd = dp(endMarginDp)
        }
    }

    private fun spacer(heightDp: Int): View {
        return View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp))
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    companion object {
        private const val ACTION_INSTALL_RESULT = "com.monuk7735.nope.upifwd.INSTALL_RESULT"
        private const val PREFS_NAME = "nopeupi_prefs"
        private const val KEY_CUSTOM_SHORTCUTS = "custom_shortcuts"
        private val PACKAGE_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

        private val COLOR_BG = Color.parseColor("#F4F6FA")
        private val COLOR_CARD = Color.parseColor("#FFFFFF")
        private val COLOR_INPUT_BG = Color.parseColor("#F8FAFC")
        private val COLOR_STATUS_BG = Color.parseColor("#F1F5F9")
        private val COLOR_SELECTED_BG = Color.parseColor("#EEF2FF")
        private val COLOR_BORDER = Color.parseColor("#E2E8F0")
        private val COLOR_PRIMARY = Color.parseColor("#4F46E5")
        private val COLOR_TEXT_PRIMARY = Color.parseColor("#0F172A")
        private val COLOR_TEXT_SECONDARY = Color.parseColor("#475569")
        private val COLOR_TEXT_MUTED = Color.parseColor("#94A3B8")
        private val COLOR_SUCCESS_BG = Color.parseColor("#DCFCE7")
        private val COLOR_SUCCESS_TEXT = Color.parseColor("#166534")
        private val COLOR_WARN_BG = Color.parseColor("#FEF3C7")
        private val COLOR_WARN_TEXT = Color.parseColor("#92400E")
        private val COLOR_DANGER_BG = Color.parseColor("#FEE2E2")
        private val COLOR_DANGER_TEXT = Color.parseColor("#991B1B")
    }
}
