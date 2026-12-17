package app.geckopresence.host

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.IntentFilter
import android.net.Uri
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.text.TextWatcher
import android.text.Editable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.WindowInsets
import android.widget.Button
import android.widget.ArrayAdapter
import android.widget.AdapterView
import android.widget.Spinner
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.util.Log
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.util.Calendar
import app.geckopresence.host.core.PresenceRules
import app.geckopresence.host.core.PresenceActivityMapper
import app.geckopresence.host.core.AppPresenceProfile
import app.geckopresence.host.core.RuntimeTogglePolicy
import app.geckopresence.host.core.PresenceTimestampPolicy

class MainActivity : Activity() {
    private val COLOR_BACKGROUND: Int get() = getColor(R.color.app_background)
    private val COLOR_PANEL: Int get() = getColor(R.color.app_surface)
    private val COLOR_ACCENT: Int get() = getColor(R.color.app_accent)
    private val COLOR_TEXT: Int get() = getColor(R.color.app_text)
    private val COLOR_TEXT_SECONDARY: Int get() = getColor(R.color.app_text_secondary)
    private val COLOR_MUTED: Int get() = getColor(R.color.app_text_muted)
    private val COLOR_LINE: Int get() = getColor(R.color.app_outline)
    private val COLOR_DIVIDER: Int get() = getColor(R.color.app_divider)
    private val COLOR_DISCORD_CARD: Int get() = getColor(R.color.app_surface_deep)
    private val COLOR_CYAN: Int get() = getColor(R.color.app_info)
    private val COLOR_MAGENTA: Int get() = getColor(R.color.app_danger)
    private val COLOR_GREEN: Int get() = getColor(R.color.app_success)
    private val COLOR_PANEL_RAISED: Int get() = getColor(R.color.app_surface_raised)

    private val settings by lazy { getSharedPreferences(PREFS_SETTINGS, MODE_PRIVATE) }
    private val runtime by lazy { getSharedPreferences(PREFS_RUNTIME, MODE_PRIVATE) }
    private lateinit var pageContent: LinearLayout
    private lateinit var bodyScroll: ScrollView
    private lateinit var navContainer: LinearLayout
    private lateinit var engineStatus: TextView
    private lateinit var discordStatus: TextView
    private lateinit var activitySignalStatus: TextView
    private lateinit var currentActivity: TextView
    private lateinit var statusMessage: TextView
    private lateinit var appSourceStatus: TextView
    private lateinit var mediaSourceStatus: TextView
    private lateinit var developerEngineStatus: TextView
    private lateinit var developerRpcStatus: TextView
    private lateinit var developerMessage: TextView
    private lateinit var developerActivity: TextView
    private lateinit var developerEventLog: TextView
    private lateinit var developerCrashStatus: TextView
    private var runtimeToggleButton: Button? = null
    private var activePage = PAGE_DASHBOARD
    private val pageHistory = java.util.ArrayDeque<String>()
    private var receiverRegistered = false
    private var artworkPreviewExecutor: java.util.concurrent.ExecutorService? = null
    private var studioSyncHandler: Handler? = null
    private var studioSyncTask: Runnable? = null
    @Volatile private var artworkUploadInProgress = false
    @Volatile private var artworkImportInProgress = false

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != PresenceEngineService.ACTION_STATUS_CHANGED) return
            renderRuntimeStatus(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        buildShell()
        showPage(activePage)
    }

    override fun onDestroy() {
        studioSyncHandler?.removeCallbacksAndMessages(null)
        studioSyncHandler = null
        studioSyncTask = null
        artworkPreviewExecutor?.shutdownNow()
        artworkPreviewExecutor = null
        super.onDestroy()
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun onStart() {
        super.onStart()
        if (!receiverRegistered) {
            val filter = IntentFilter(PresenceEngineService.ACTION_STATUS_CHANGED)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else {
                @Suppress("DEPRECATION")
                registerReceiver(statusReceiver, filter)
            }
            receiverRegistered = true
        }
    }

    override fun onResume() {
        super.onResume()
        if (DiscordWebViewIsolation.isAvailable() && DiscordWebSessionCleanup.hasPendingCleanup(this)) {
            DiscordWebSessionCleanup.clear(this)
        }
        showPage(activePage)
    }

    override fun onStop() {
        if (receiverRegistered) {
            runCatching { unregisterReceiver(statusReceiver) }
            receiverRegistered = false
        }
        super.onStop()
    }

    @Deprecated("Uses the platform document picker for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_DISCORD_SESSION_IMPORT) {
            if (resultCode == RESULT_OK) {
                Toast.makeText(this, "Discord session stored securely", Toast.LENGTH_SHORT).show()
            }
            showPage(PAGE_SETTINGS)
            return
        }
        if (requestCode == REQUEST_ARTWORK_PICKER) {
            if (resultCode == RESULT_OK) {
                val uri = data?.data
                if (uri != null) importArtworkSelection(uri) else clearPendingArtworkSelection()
            } else {
                clearPendingArtworkSelection()
            }
            return
        }
        if (requestCode != REQUEST_EXPORT_CRASH_BUNDLE || resultCode != RESULT_OK) return
        val destination = data?.data ?: return
        val exported = runCatching {
            contentResolver.openOutputStream(destination)?.use { output ->
                CrashDiagnostics.exportBundle(this, output)
            } ?: 0
        }.getOrElse { error ->
            Toast.makeText(this, "Crash export failed: ${error.javaClass.simpleName}", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "Exported $exported diagnostic files", Toast.LENGTH_LONG).show()
    }

    @Deprecated("Use the Android system Back gesture")
    override fun onBackPressed() {
        if (pageHistory.isNotEmpty()) {
            showPage(pageHistory.removeLast(), recordHistory = false)
        } else {
            super.onBackPressed()
        }
    }

    private fun buildShell() {
        val wideLayout = resources.configuration.screenWidthDp >= 600 && resources.configuration.screenHeightDp >= 600
        val expandedLayout = resources.configuration.screenWidthDp >= 840 && resources.configuration.screenHeightDp >= 600
        val compactNavHeight = maxOf(80, (24 + resources.configuration.fontScale.coerceAtMost(2f) * 56).toInt())
        val root = LinearLayout(this).apply {
            orientation = if (wideLayout) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setBackgroundColor(COLOR_BACKGROUND)
            setOnApplyWindowInsetsListener { view, insets ->
                val systemInsets = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bars = insets.getInsets(
                        WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
                    )
                    intArrayOf(bars.left, bars.top, bars.right, bars.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    intArrayOf(
                        insets.systemWindowInsetLeft,
                        insets.systemWindowInsetTop,
                        insets.systemWindowInsetRight,
                        insets.systemWindowInsetBottom,
                    )
                }
                val imeBottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    insets.getInsets(WindowInsets.Type.ime()).bottom
                } else 0
                view.setPadding(
                    systemInsets[0], systemInsets[1], systemInsets[2],
                    maxOf(systemInsets[3], imeBottom),
                )
                insets
            }
        }

        navContainer = LinearLayout(this).apply {
            orientation = if (wideLayout) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(COLOR_PANEL)
            setPadding(if (wideLayout) dp(8) else dp(4), dp(8), if (wideLayout) dp(8) else dp(4), dp(8))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(COLOR_BACKGROUND)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        val mark = ImageView(this).apply {
            setImageResource(R.drawable.ic_gecko_mark)
            contentDescription = null
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        header.addView(mark, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(12) })
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(text("GECKO", 19, COLOR_TEXT, true).apply { letterSpacing = 0.04f })
        brand.addView(text("PRESENCE / LOCAL", 11, COLOR_MUTED, true, mono = true), marginTop(2))
        header.addView(brand, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(text("ANDROID · 0.6.6", 11, COLOR_MUTED, mono = true).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        })
        content.addView(header)
        content.addView(divider())

        val bodyFrame = FrameLayout(this)
        bodyScroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        pageContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val inset = if (wideLayout) 28 else 20
            setPadding(dp(inset), dp(if (wideLayout) 24 else 20), dp(inset), dp(32))
        }
        bodyScroll.addView(pageContent)
        val railWidth = if (expandedLayout) 224 else 88
        val availableContentWidth = (resources.configuration.screenWidthDp - railWidth - 32).coerceAtLeast(320)
        val bodyWidth = if (wideLayout) dp(minOf(if (expandedLayout) 840 else 680, availableContentWidth))
        else ViewGroup.LayoutParams.MATCH_PARENT
        bodyFrame.addView(bodyScroll, FrameLayout.LayoutParams(
            bodyWidth,
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL,
        ))
        content.addView(bodyFrame, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f,
        ))

        if (wideLayout) {
            root.addView(navContainer, LinearLayout.LayoutParams(dp(if (expandedLayout) 224 else 88), ViewGroup.LayoutParams.MATCH_PARENT))
            root.addView(content, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        } else {
            root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            root.addView(divider())
            root.addView(navContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(compactNavHeight)))
        }
        setContentView(root)
        buildNavigation()
    }

    private fun buildNavigation() {
        navContainer.removeAllViews()
        val wideLayout = resources.configuration.screenWidthDp >= 600 && resources.configuration.screenHeightDp >= 600
        val expandedLayout = resources.configuration.screenWidthDp >= 840 && resources.configuration.screenHeightDp >= 600
        val destinations = listOf(
            Triple("Home", PAGE_DASHBOARD, R.drawable.ic_gecko_nav_home),
            Triple("Sources", PAGE_SOURCES, R.drawable.ic_gecko_nav_sources),
            Triple("Studio", PAGE_STUDIO, R.drawable.ic_gecko_nav_studio),
            Triple("Library", PAGE_LIBRARY, R.drawable.ic_gecko_nav_library),
            Triple("Settings", PAGE_SETTINGS, R.drawable.ic_gecko_nav_settings),
        )
        val selectedDestination = when (activePage) {
            PAGE_AUTOMATION, PAGE_DEVELOPER -> PAGE_SETTINGS
            else -> activePage
        }
        destinations.forEach { (label, destination, icon) ->
            val selected = selectedDestination == destination
            val horizontalItem = wideLayout && expandedLayout
            val item = LinearLayout(this).apply {
                orientation = if (horizontalItem) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                gravity = if (horizontalItem) Gravity.CENTER_VERTICAL else Gravity.CENTER
                isClickable = true
                isFocusable = true
                isSelected = selected
                minimumHeight = dp(if (wideLayout) if (horizontalItem) 56 else 72 else 60)
                setPadding(dp(if (horizontalItem) 16 else 4), dp(6), dp(if (horizontalItem) 16 else 4), dp(6))
                background = interactiveBackground(
                    if (selected) COLOR_PANEL_RAISED else Color.TRANSPARENT,
                    if (selected) COLOR_ACCENT else COLOR_TEXT_SECONDARY,
                )
                contentDescription = if (selected) "Open $label, selected" else "Open $label"
                setOnClickListener { showPage(destination) }
            }
            val iconView = ImageView(this).apply {
                setImageResource(icon)
                setColorFilter(if (selected) COLOR_ACCENT else COLOR_MUTED)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            item.addView(iconView, LinearLayout.LayoutParams(dp(24), dp(24)).apply {
                if (horizontalItem) marginEnd = dp(12)
                else bottomMargin = dp(4)
            })
            item.addView(text(label, if (wideLayout) 11 else 10, if (selected) COLOR_ACCENT else COLOR_MUTED, true).apply {
                gravity = if (horizontalItem) Gravity.CENTER_VERTICAL else Gravity.CENTER
            })
            val params = if (wideLayout) {
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(4)
                    bottomMargin = dp(4)
                }
            } else {
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    marginStart = dp(2)
                    marginEnd = dp(2)
                }
            }
            navContainer.addView(item, params)
        }
    }

    private fun showPage(page: String, recordHistory: Boolean = true) {
        if (recordHistory && page != activePage) {
            pageHistory.addLast(activePage)
            while (pageHistory.size > 16) pageHistory.removeFirst()
        }
        activePage = page
        if (page == PAGE_SETTINGS) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        buildNavigation()
        pageContent.removeAllViews()
        bodyScroll.scrollTo(0, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pageContent.accessibilityPaneTitle = when (page) {
                PAGE_DASHBOARD -> "Home"
                PAGE_AUTOMATION -> "Automation"
                PAGE_DEVELOPER -> "Diagnostics"
                PAGE_LIBRARY -> "Library"
                else -> page
            }
        }
        when (page) {
            PAGE_DASHBOARD -> buildDashboard()
            PAGE_SOURCES -> buildSources()
            PAGE_STUDIO -> buildStudio()
            PAGE_AUTOMATION -> buildAutomation()
            PAGE_LIBRARY -> buildLibrary()
            PAGE_SETTINGS -> buildSettings()
            PAGE_DEVELOPER -> buildDeveloper()
        }
    }

    private fun buildDashboard() {
        pageContent.addView(sectionTitle("Home", "Your presence, from local signal to Discord"))
        val statusCard = card()
        val engineState = runtime.getString(PresenceEngineService.KEY_ENGINE_STATE, "STOPPED").orEmpty()
        val gatewayState = runtime.getString(PresenceEngineService.KEY_GATEWAY_STATE, "GATEWAY_DISCONNECTED").orEmpty()
        val activityPreview = runtime.getString(PresenceEngineService.KEY_PRESENCE_PREVIEW, "No active source").orEmpty()
        engineStatus = text(engineState.lowercase().replaceFirstChar { it.uppercase() }, 13, COLOR_TEXT, true)
            .apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        activitySignalStatus = text(activitySignalLabel(activityPreview), 13, COLOR_TEXT, true)
            .apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        discordStatus = text(gatewaySignalLabel(gatewayState), 13, COLOR_CYAN, true)
            .apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        statusMessage = text(runtime.getString(PresenceEngineService.KEY_STATUS_MESSAGE, "Turn on Gecko to start detection and connect Discord.").orEmpty(), 14, COLOR_TEXT_SECONDARY).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val signalPath = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        addSignalNode(signalPath, "ENGINE", engineStatus)
        signalPath.addView(View(this).apply { setBackgroundColor(COLOR_DIVIDER) }, LinearLayout.LayoutParams(dp(12), dp(1)))
        addSignalNode(signalPath, "PRESENCE", activitySignalStatus)
        signalPath.addView(View(this).apply { setBackgroundColor(COLOR_DIVIDER) }, LinearLayout.LayoutParams(dp(12), dp(1)))
        addSignalNode(signalPath, "GATEWAY", discordStatus)
        statusCard.addView(text("LIVE SIGNAL", 11, COLOR_MUTED, true, mono = true))
        statusCard.addView(signalPath, marginTop(12))
        statusCard.addView(statusMessage, marginTop(12))
        runtimeToggleButton = actionButton(runtimeToggleLabel(), true) { toggleRuntime() }.apply {
            minHeight = dp(56)
            textSize = 15f
        }
        statusCard.addView(runtimeToggleButton, marginTop(16))
        pageContent.addView(statusCard)

        pageContent.addView(sectionTitle("Current activity", "LOCAL ACTIVITY PREVIEW · Discord delivery shown separately"), marginTop(24))
        val previewCard = card()
        previewCard.addView(text("LOCAL ACTIVITY PREVIEW", 11, COLOR_CYAN, true, mono = true))
        currentActivity = text(runtime.getString(PresenceEngineService.KEY_PRESENCE_PREVIEW, "No active source").orEmpty(), 18, COLOR_TEXT, true)
        previewCard.addView(currentActivity, marginTop(10))
        previewCard.addView(text("This preview is local candidate state. A preview does not confirm Discord delivery.", 13, COLOR_MUTED), marginTop(8))
        pageContent.addView(previewCard)

        pageContent.addView(sectionTitle("Detection", "Signals Gecko can currently observe"), marginTop(24))
        val sourceCard = card()
        appSourceStatus = text(runtime.getString(PresenceEngineService.KEY_APP_TRACKER_STATUS, "App detector not started").orEmpty(), 14, COLOR_TEXT_SECONDARY)
        mediaSourceStatus = text(runtime.getString(PresenceEngineService.KEY_MEDIA_TRACKER_STATUS, "Media detector not started").orEmpty(), 14, COLOR_TEXT_SECONDARY)
        sourceCard.addView(text("ANDROID APPS", 11, COLOR_CYAN, true))
        sourceCard.addView(appSourceStatus, marginTop(6))
        sourceCard.addView(divider(), marginTop(12))
        sourceCard.addView(text("MEDIA SESSIONS", 11, COLOR_CYAN, true), marginTop(12))
        sourceCard.addView(mediaSourceStatus, marginTop(6))
        sourceCard.addView(actionButton("MANAGE SOURCES", false) { showPage(PAGE_SOURCES) }, marginTop(16))
        pageContent.addView(sourceCard)

        pageContent.addView(actionButton("OPEN DIAGNOSTICS", false) { showPage(PAGE_DEVELOPER) }, marginTop(16))
        renderDashboardStatus()
    }

    private fun buildSources() {
        pageContent.addView(sectionTitle("Sources", "Choose the signals Gecko can publish"))

        if (!BuildConfig.AUTOMATION_SOURCES_ENABLED) {
            val secureCard = card()
            secureCard.addView(text("This build keeps permissions minimal", 17, COLOR_TEXT, true))
            secureCard.addView(text("Automatic app, media, and browser monitoring are not included. This variant does not declare Usage Access, Notification Listener, or Accessibility Service permissions.", 13, COLOR_TEXT_SECONDARY), marginTop(8))
            pageContent.addView(secureCard)
            val customOnly = card()
            customOnly.addView(text("Manual presence", 17, COLOR_TEXT, true))
            customOnly.addView(text("Create a user-authored activity in Studio. It stays active until you release the override.", 13, COLOR_MUTED), marginTop(8))
            customOnly.addView(actionButton("OPEN STUDIO", false) { showPage(PAGE_STUDIO) }, marginTop(12))
            pageContent.addView(customOnly, marginTop(12))
            return
        }

        val appCard = card()
        appCard.addView(text("Android apps", 17, COLOR_TEXT, true))
        appCard.addView(text("Usage Access identifies only apps you select. Gecko does not read their screen contents or notifications.", 13, COLOR_TEXT_SECONDARY), marginTop(6))
        addSwitch(appCard, "Track selected Android apps", AppPresencePolicy.KEY_TRACK_APPS, false) {
            updateSources(PresenceEngineService.ACTION_UPDATE_APP_TRACKING)
        }
        appCard.addView(text("Usage Access · ${if (UsageAppTracker.hasUsageAccess(this)) "Granted" else "Not granted"}", 13, COLOR_MUTED), marginTop(8))
        appCard.addView(actionButton("SELECT APPLICATIONS", false) { showAppPicker() }, marginTop(8))
        appCard.addView(actionButton("OPEN USAGE ACCESS SETTINGS", false) {
            openSystemSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        }, marginTop(8))
        pageContent.addView(appCard)

        val mediaCard = card()
        mediaCard.addView(text("Media sessions", 17, COLOR_TEXT, true))
        mediaCard.addView(text("Reads active playback metadata from supported media apps. Notification contents are not read or stored.", 13, COLOR_TEXT_SECONDARY), marginTop(6))
        addSwitch(mediaCard, "Track active media sessions", PresenceEngineService.KEY_TRACK_MEDIA_SESSIONS, false) {
            updateSources(PresenceEngineService.ACTION_UPDATE_MEDIA_TRACKING)
        }
        addSwitch(mediaCard, "Share track / video titles", MediaSessionPresenceTracker.KEY_SHARE_MEDIA_TITLES, false) {
            updateSources(PresenceEngineService.ACTION_UPDATE_MEDIA_TRACKING)
        }
        mediaCard.addView(text("Notification Listener · ${if (MediaSessionPresenceTracker.hasNotificationAccess(this)) "Granted" else "Not granted"}", 13, COLOR_MUTED), marginTop(8))
        mediaCard.addView(actionButton("OPEN NOTIFICATION ACCESS SETTINGS", false) {
            openSystemSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }, marginTop(8))
        pageContent.addView(mediaCard, marginTop(12))

        val browserCard = card()
        browserCard.addView(text("Browser hosts", 17, COLOR_TEXT, true))
        browserCard.addView(text("The optional Accessibility Service reads only the visible address field in browsers you select, then keeps the hostname. It does not read page content, paths, queries, titles, or history.", 13, COLOR_TEXT_SECONDARY), marginTop(6))
        addSwitch(browserCard, "Detect browser website host", BrowserAccessibilityService.KEY_TRACK_BROWSER, false) { enabled ->
            if (enabled) {
                if (settings.getStringSet(BrowserAccessibilityService.KEY_BROWSER_PACKAGES, emptySet()).orEmpty().isEmpty()) {
                    showBrowserPicker()
                    return@addSwitch
                }
                openSystemSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            } else {
                sendBroadcast(Intent(PresenceEngineService.ACTION_BROWSER_CLEAR)
                    .setPackage(packageName)
                    .putExtra(PresenceEngineService.EXTRA_SOURCE_TYPE, "website"), PresenceEngineService.INTERNAL_BROADCAST_PERMISSION)
            }
            sendBroadcast(Intent(BrowserAccessibilityService.ACTION_RECONFIGURE).setPackage(packageName), PresenceEngineService.INTERNAL_BROADCAST_PERMISSION)
        }
        browserCard.addView(text("Accessibility Service · ${accessibilityServiceStatus()}", 13, COLOR_MUTED), marginTop(8))
        browserCard.addView(text("Selected browsers · ${settings.getStringSet(BrowserAccessibilityService.KEY_BROWSER_PACKAGES, emptySet()).orEmpty().size}", 13, COLOR_MUTED), marginTop(4))
        browserCard.addView(actionButton("SELECT SUPPORTED BROWSERS", false) { showBrowserPicker() }, marginTop(8))
        browserCard.addView(actionButton("OPEN ACCESSIBILITY SETTINGS", false) {
            openSystemSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        }, marginTop(8))
        pageContent.addView(browserCard, marginTop(12))

        val policyCard = card()
        policyCard.addView(text("Protected sources", 16, COLOR_TEXT, true))
        policyCard.addView(text("Banking, finance, identity, health, messaging, email, system and password-manager apps are excluded from app tracking. Sensitive website hosts are excluded by the domain filter.", 12, COLOR_MUTED))
        pageContent.addView(policyCard, marginTop(12))

        val custom = card()
        custom.addView(text("Manual presence", 17, COLOR_TEXT, true))
        custom.addView(text("Create a user-authored activity in Presence Studio. It runs as a manual override until released.", 12, COLOR_MUTED), marginTop(8))
        custom.addView(actionButton("OPEN PRESENCE STUDIO", false) { showPage(PAGE_STUDIO) }, marginTop(8))
        pageContent.addView(custom, marginTop(12))
    }

    private fun buildStudio() {
        pageContent.addView(sectionTitle("Studio", "Shape the activity Discord will receive"))
        val editor = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val previewCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = surfaceBackground(COLOR_DISCORD_CARD, 18f)
        }
        previewCard.addView(text("LOCAL DISCORD PREVIEW", 11, COLOR_CYAN, true, mono = true))
        val previewType = text("PLAYING", 10, COLOR_CYAN, true, mono = true)
        val previewActivityRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val previewArtworkStack = FrameLayout(this).apply {
            background = outline(COLOR_CYAN, COLOR_PANEL)
            clipToOutline = true
        }
        val previewLargeArtwork = ImageView(this).apply {
            contentDescription = "Large Discord artwork preview"
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(android.R.drawable.ic_menu_gallery)
        }
        previewArtworkStack.addView(previewLargeArtwork, FrameLayout.LayoutParams(dp(104), dp(104)))
        val previewSmallArtwork = ImageView(this).apply {
            contentDescription = "Small Discord artwork overlay preview"
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(android.R.drawable.ic_menu_gallery)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(COLOR_DISCORD_CARD)
                setStroke(dp(2), COLOR_CYAN)
            }
            clipToOutline = true
            visibility = View.GONE
        }
        previewArtworkStack.addView(
            previewSmallArtwork,
            FrameLayout.LayoutParams(dp(36), dp(36), Gravity.BOTTOM or Gravity.END).apply {
                rightMargin = dp(3)
                bottomMargin = dp(3)
            },
        )
        previewActivityRow.addView(previewArtworkStack, LinearLayout.LayoutParams(dp(104), dp(104)))
        val previewCopy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        val previewName = text("Playing Gecko Presence", 14, COLOR_TEXT, true)
        previewCopy.addView(previewType)
        previewCopy.addView(previewName, marginTop(5))
        val previewDetails = text("No details", 12, COLOR_TEXT_SECONDARY)
        previewCopy.addView(previewDetails, marginTop(4))
        val previewState = text("Android · Native", 11, COLOR_MUTED)
        previewCopy.addView(previewState, marginTop(4))
        previewActivityRow.addView(previewCopy, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        previewCard.addView(previewActivityRow, marginTop(12))
        val previewTimestamp = text("ELAPSED · STARTS NOW", 10, COLOR_MUTED, mono = true)
        previewCard.addView(previewTimestamp, marginTop(12))
        val previewPlatform = text("PLATFORM · NONE", 10, COLOR_MUTED, mono = true)
        previewCard.addView(previewPlatform, marginTop(5))
        val previewButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val previewButtonOne = text("", 10, COLOR_TEXT, true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = outline(COLOR_CYAN, COLOR_DISCORD_CARD)
            visibility = View.GONE
        }
        val previewButtonTwo = text("", 10, COLOR_TEXT, true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = outline(COLOR_CYAN, COLOR_DISCORD_CARD)
            visibility = View.GONE
        }
        previewButtons.addView(previewButtonOne, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        previewButtons.addView(previewButtonTwo, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        previewCard.addView(previewButtons, marginTop(12))
        val previewAccountStatus = text("ACCOUNT · ONLINE", 10, COLOR_MUTED, true, mono = true)
        previewCard.addView(previewAccountStatus, marginTop(12))
        editor.addView(previewCard, marginTop(10))

        var updatePreview: () -> Unit = {}
        var scheduleStudioSync: () -> Unit = {}
        val name = textField("Activity name", "studio_draft_name", "Gecko Presence", 80)
        val details = textField("Details", "studio_draft_details", "Working on something", 120)
        val state = textField("State", "studio_draft_state", "Android · Native", 120)
        val activityType = optionSpinner(
            "Activity type",
            "studio_draft_type",
            listOf("Playing", "Streaming", "Listening", "Watching", "Custom Status", "Competing"),
            0,
            onSelectionChanged = { updatePreview(); scheduleStudioSync() },
        )
        val accountStatus = optionSpinner(
            "Account status",
            "studio_draft_account_status_index",
            listOf("Online", "Idle", "Do Not Disturb", "Invisible", "Offline"),
            0,
            onSelectionChanged = { updatePreview(); scheduleStudioSync() },
        )
        val timestampDisplayMode = optionSpinner(
            "Timer display mode",
            "studio_draft_timestamp_display_mode_index",
            listOf("Elapsed", "Countdown", "Activity Range"),
            0,
            onSelectionChanged = { updatePreview(); scheduleStudioSync() },
        )
        val platform = optionSpinner(
            "Platform",
            "studio_draft_platform_index",
            listOf(
                "PC / Desktop", "PlayStation 4", "PlayStation 5", "Xbox",
                "Samsung", "Android", "iOS", "Embedded", "None",
            ),
            8,
            onSelectionChanged = { updatePreview(); scheduleStudioSync() },
        )
        val uriInput = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        val streamUrl = textField("Twitch or YouTube URL (Streaming only)", "studio_draft_stream_url", "", 512, uriInput)
        val nameLabel = text("ACTIVITY NAME", 10, COLOR_MUTED, true, mono = true)
        val detailsLabel = text("DETAILS", 10, COLOR_MUTED, true, mono = true)
        val stateLabel = text("STATE", 10, COLOR_MUTED, true, mono = true)
        val streamUrlLabel = text("STREAMING URL", 10, COLOR_MUTED, true, mono = true)
        val largeImage = textField("Large image: picked artwork, HTTPS URL, mp: reference, or asset ID", "studio_draft_large_image", "", 300, uriInput)
        val largeTooltip = textField("Large image tooltip", "studio_draft_large_tooltip", "", 128)
        val smallImage = textField("Small image: picked artwork, HTTPS URL, mp: reference, or asset ID", "studio_draft_small_image", "", 300, uriInput)
        val smallTooltip = textField("Small image tooltip", "studio_draft_small_tooltip", "", 128)
        val button1Label = textField("Button 1 label", "studio_draft_button1_label", "", 32)
        val button1Url = textField("Button 1 HTTPS URL", "studio_draft_button1_url", "", 512, uriInput)
        val button2Label = textField("Button 2 label", "studio_draft_button2_label", "", 32)
        val button2Url = textField("Button 2 HTTPS URL", "studio_draft_button2_url", "", 512, uriInput)
        val startsAt = textField("Start timestamp · Unix seconds (optional, defaults to now)", "studio_draft_start_timestamp", "", 16).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val endsAt = textField("End timestamp · Unix seconds (optional)", "studio_draft_end_timestamp", "", 16).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        startsAt.visibility = View.GONE
        endsAt.visibility = View.GONE
        val timestampsSection = card()
        val startTimestampValue = text("START · Not set (defaults to now)", 12, COLOR_TEXT)
        val endTimestampValue = text("END · Not set", 12, COLOR_TEXT)
        timestampsSection.addView(text("Timing", 16, COLOR_TEXT, true))
        timestampsSection.addView(text("Optional start and end times", 13, COLOR_MUTED), marginTop(4))
        timestampsSection.addView(startTimestampValue, marginTop(7))
        val startActions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val startPrimaryActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        startPrimaryActions.addView(actionButton("PICK START", false) {
            showPresenceTimestampPicker("Choose start date and time", startsAt.text.toString().toLongOrNull()) {
                startsAt.setText(it.toString())
            }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        startPrimaryActions.addView(actionButton("SET NOW", false) {
            startsAt.setText((System.currentTimeMillis() / 1_000L).toString())
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        startActions.addView(startPrimaryActions)
        startActions.addView(actionButton("CLEAR", false) { startsAt.setText("") }, marginTop(4))
        timestampsSection.addView(startActions, marginTop(6))
        timestampsSection.addView(endTimestampValue, marginTop(12))
        val endActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        endActions.addView(actionButton("PICK END", false) {
            showPresenceTimestampPicker("Choose end date and time", endsAt.text.toString().toLongOrNull()) {
                endsAt.setText(it.toString())
            }
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(4) })
        endActions.addView(actionButton("CLEAR END", false) { endsAt.setText("") },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(4) })
        timestampsSection.addView(endActions, marginTop(6))
        val artworkSection = card()
        val buttonsSection = card()
        updatePreview = {
            val activityLabel = name.text.toString().trim()
            val activityDetails = details.text.toString().trim()
            val selectedType = app.geckopresence.host.core.PresenceActivityType.entries
                .getOrElse(activityType.selectedItemPosition) { app.geckopresence.host.core.PresenceActivityType.PLAYING }
            val isCustomStatus = selectedType == app.geckopresence.host.core.PresenceActivityType.CUSTOM_STATUS
            val isStreaming = selectedType == app.geckopresence.host.core.PresenceActivityType.STREAMING
            previewType.text = selectedType.displayLabel.uppercase()

            nameLabel.visibility = if (isCustomStatus) View.GONE else View.VISIBLE
            name.visibility = if (isCustomStatus) View.GONE else View.VISIBLE
            detailsLabel.visibility = if (isCustomStatus) View.GONE else View.VISIBLE
            details.visibility = if (isCustomStatus) View.GONE else View.VISIBLE
            stateLabel.text = if (isCustomStatus) "CUSTOM STATUS TEXT" else "STATE"
            state.hint = if (isCustomStatus) "Your Discord status text" else "Activity state"
            streamUrlLabel.visibility = if (isStreaming) View.VISIBLE else View.GONE
            streamUrl.visibility = if (isStreaming) View.VISIBLE else View.GONE
            previewArtworkStack.visibility = if (isCustomStatus) View.GONE else View.VISIBLE
            artworkSection.visibility = if (isCustomStatus) View.GONE else View.VISIBLE
            buttonsSection.visibility = if (isCustomStatus) View.GONE else View.VISIBLE
            previewButtons.visibility = if (isCustomStatus) View.GONE else View.VISIBLE
            timestampsSection.visibility = if (isCustomStatus) View.GONE else View.VISIBLE

            val preview = app.geckopresence.host.core.PresenceActivityDisplayFormatter.format(
                type = selectedType,
                name = activityLabel.ifBlank { "Gecko Presence" },
                details = activityDetails,
                state = PresenceActivityMapper.stateLine(state.text.toString()),
            )
            previewName.text = preview.headline
            previewDetails.text = preview.details ?: "No additional details"
            previewDetails.visibility = if (isCustomStatus || preview.details == null) View.GONE else View.VISIBLE
            previewState.text = preview.state.orEmpty()
            previewState.visibility = if (preview.state == null) View.GONE else View.VISIBLE
            val editingEntry = ManualPresenceStore.editingEntry(this)
            val startSeconds = startsAt.text.toString().trim().toLongOrNull()
                ?: editingEntry?.startTimestampSeconds?.takeIf { it > 0L }
            val endSeconds = endsAt.text.toString().trim().toLongOrNull()
                ?: editingEntry?.endsAtEpochSeconds
            startTimestampValue.text = "START · ${formatPresenceTimestamp(startSeconds) ?: "Not set (defaults to now)"}"
            endTimestampValue.text = "END · ${formatPresenceTimestamp(endSeconds) ?: "Not set"}"
            val selectedTimerMode = app.geckopresence.host.core.PresenceTimestampDisplayMode.entries
                .getOrElse(timestampDisplayMode.selectedItemPosition) {
                    app.geckopresence.host.core.PresenceTimestampDisplayMode.ELAPSED
                }
            previewTimestamp.text = when (selectedTimerMode) {
                app.geckopresence.host.core.PresenceTimestampDisplayMode.ELAPSED ->
                    startSeconds?.let { "ELAPSED · START ${formatPresenceTimestamp(it)}" } ?: "ELAPSED · STARTS NOW"
                app.geckopresence.host.core.PresenceTimestampDisplayMode.COUNTDOWN ->
                    endSeconds?.let { "COUNTDOWN · END ${formatPresenceTimestamp(it)}" } ?: "COUNTDOWN · END NOT SET"
                app.geckopresence.host.core.PresenceTimestampDisplayMode.ACTIVITY_RANGE ->
                    "RANGE · ${formatPresenceTimestamp(startSeconds) ?: "STARTS NOW"} → ${formatPresenceTimestamp(endSeconds) ?: "END NOT SET"}"
            }
            val selectedPlatform = app.geckopresence.host.core.PresencePlatform.entries
                .getOrElse(platform.selectedItemPosition) { app.geckopresence.host.core.PresencePlatform.NONE }
            previewPlatform.text = "PLATFORM · ${selectedPlatform.displayLabel.uppercase()}"
            previewTimestamp.visibility = if (isCustomStatus) View.GONE else View.VISIBLE
            previewButtonOne.text = button1Label.text.toString().trim()
            previewButtonTwo.text = button2Label.text.toString().trim()
            previewButtonOne.visibility = if (previewButtonOne.text.isNullOrBlank()) View.GONE else View.VISIBLE
            previewButtonTwo.visibility = if (previewButtonTwo.text.isNullOrBlank()) View.GONE else View.VISIBLE
            previewSmallArtwork.visibility = if (smallImage.text.toString().isBlank()) View.GONE else View.VISIBLE
            val accountLabel = when (accountStatus.selectedItemPosition) {
                1 -> "IDLE"
                2 -> "DND"
                3 -> "INVISIBLE"
                4 -> "OFFLINE"
                else -> "ONLINE"
            }
            previewAccountStatus.text = "ACCOUNT · $accountLabel"
            loadArtworkPreview(previewLargeArtwork, largeImage.text.toString())
            loadArtworkPreview(previewSmallArtwork, smallImage.text.toString())
        }
        listOf(
            name, details, state, streamUrl, largeImage, largeTooltip, smallImage, smallTooltip,
            button1Label, button1Url, button2Label, button2Url, startsAt, endsAt,
        ).forEach { field ->
            field.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    updatePreview()
                    scheduleStudioSync()
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        val activityFields = card()
        activityFields.addView(text("Activity", 17, COLOR_TEXT, true))
        activityFields.addView(nameLabel, marginTop(12))
        activityFields.addView(name, marginTop(6))
        activityFields.addView(detailsLabel, marginTop(12))
        activityFields.addView(details, marginTop(6))
        activityFields.addView(stateLabel, marginTop(12))
        activityFields.addView(state, marginTop(6))
        activityFields.addView(text("ACTIVITY TYPE", 11, COLOR_MUTED, true), marginTop(16))
        activityFields.addView(activityType, marginTop(6))
        editor.addView(activityFields, marginTop(12))

        val optionsFields = card()
        optionsFields.addView(text("Presence details", 17, COLOR_TEXT, true))
        optionsFields.addView(text("Account status, timer, platform, and stream link", 13, COLOR_MUTED), marginTop(4))
        optionsFields.addView(text("ACCOUNT STATUS", 11, COLOR_MUTED, true), marginTop(16))
        optionsFields.addView(accountStatus, marginTop(6))
        optionsFields.addView(text("TIMER DISPLAY MODE", 11, COLOR_MUTED, true), marginTop(12))
        optionsFields.addView(timestampDisplayMode, marginTop(6))
        optionsFields.addView(text("NATIVE PLATFORM", 11, COLOR_MUTED, true), marginTop(12))
        optionsFields.addView(platform, marginTop(6))
        optionsFields.addView(streamUrlLabel, marginTop(12))
        optionsFields.addView(streamUrl, marginTop(6))
        editor.addView(optionsFields, marginTop(12))
        artworkSection.addView(text("Artwork", 17, COLOR_TEXT, true))
        artworkSection.addView(text("Choose images from your private Gallery", 13, COLOR_MUTED), marginTop(4))
        artworkSection.addView(text("LARGE IMAGE", 11, COLOR_MUTED, true), marginTop(16))
        artworkSection.addView(largeImage, marginTop(6))
        artworkSection.addView(actionButton("PICK FROM GALLERY", false) { launchArtworkPicker(KEY_STUDIO_DRAFT_LARGE_IMAGE) }, marginTop(8))
        artworkSection.addView(largeTooltip, marginTop(8))
        artworkSection.addView(text("Discord shows this text when someone hovers over the large artwork.", 12, COLOR_MUTED), marginTop(4))
        artworkSection.addView(text("SMALL IMAGE", 11, COLOR_MUTED, true), marginTop(16))
        artworkSection.addView(smallImage, marginTop(6))
        artworkSection.addView(actionButton("PICK FROM GALLERY", false) { launchArtworkPicker(KEY_STUDIO_DRAFT_SMALL_IMAGE) }, marginTop(8))
        artworkSection.addView(smallTooltip, marginTop(8))
        artworkSection.addView(text("Discord shows this text when someone hovers over the small artwork.", 12, COLOR_MUTED), marginTop(4))
        editor.addView(artworkSection, marginTop(12))
        buttonsSection.addView(text("Buttons", 17, COLOR_TEXT, true))
        buttonsSection.addView(text("Add up to two HTTPS links", 13, COLOR_MUTED), marginTop(4))
        buttonsSection.addView(button1Label, marginTop(12))
        buttonsSection.addView(button1Url, marginTop(8))
        buttonsSection.addView(button2Label, marginTop(12))
        buttonsSection.addView(button2Url, marginTop(8))
        editor.addView(buttonsSection, marginTop(12))
        editor.addView(timestampsSection, marginTop(12))
        val deliveryInfo = card()
        deliveryInfo.addView(text("What Discord displays", 16, COLOR_TEXT, true))
        deliveryInfo.addView(text("Discord formats the headline by activity type. Streaming uses Details; Custom Status uses State. Other fields remain separate metadata.", 13, COLOR_TEXT_SECONDARY), marginTop(8))
        deliveryInfo.addView(text("When a manual override is active, edits validate and publish after a short pause. Gallery artwork is hosted automatically through your configured Discord webhook.", 13, COLOR_MUTED), marginTop(8))
        editor.addView(deliveryInfo, marginTop(12))
        val applyStudio: (Boolean) -> Boolean = applyStudio@{ showConfirmation ->
            val selectedType = app.geckopresence.host.core.PresenceActivityType.entries
                .getOrElse(activityType.selectedItemPosition) { app.geckopresence.host.core.PresenceActivityType.PLAYING }
            val isCustomStatus = selectedType == app.geckopresence.host.core.PresenceActivityType.CUSTOM_STATUS
            val currentName = if (isCustomStatus) "Custom Status" else name.text.toString().trim()
            val currentDetails = if (isCustomStatus) "" else details.text.toString().trim()
            val currentState = state.text.toString().trim().takeIf(String::isNotEmpty)
            if (currentName.isEmpty()) {
                if (showConfirmation) Toast.makeText(this, "Activity name is required", Toast.LENGTH_SHORT).show()
                return@applyStudio false
            }
            val startRaw = if (isCustomStatus) "" else startsAt.text.toString().trim()
            val startValue = startRaw.takeIf(String::isNotEmpty)?.toLongOrNull()
            if (startRaw.isNotEmpty() && startValue == null) {
                if (showConfirmation) Toast.makeText(this, "Start timestamp must be Unix seconds", Toast.LENGTH_LONG).show()
                return@applyStudio false
            }
            val editingEntry = ManualPresenceStore.editingEntry(this)
            val existingStart = editingEntry?.startTimestampSeconds ?: 0L
            val resolvedStart = startValue ?: if (editingEntry != null && existingStart > 0L) {
                existingStart
            } else {
                System.currentTimeMillis() / 1_000L
            }
            val endRaw = if (isCustomStatus) "" else endsAt.text.toString().trim()
            val endValue = endRaw.takeIf(String::isNotEmpty)?.toLongOrNull()
            if (endRaw.isNotEmpty() && endValue == null) {
                if (showConfirmation) Toast.makeText(this, "End timestamp must be Unix seconds", Toast.LENGTH_LONG).show()
                return@applyStudio false
            }
            fun assetFrom(image: EditText, tooltip: EditText): app.geckopresence.host.core.PresenceAsset? {
                val reference = image.text.toString().trim().takeIf(String::isNotEmpty) ?: return null
                return app.geckopresence.host.core.PresenceAsset(
                    reference,
                    tooltip.text.toString().trim().takeIf(String::isNotEmpty),
                )
            }
            val buttons = if (isCustomStatus) {
                emptyList<app.geckopresence.host.core.PresenceButton>()
            } else buildList {
                val label1 = button1Label.text.toString().trim()
                val url1 = button1Url.text.toString().trim()
                if (label1.isNotEmpty() || url1.isNotEmpty()) add(app.geckopresence.host.core.PresenceButton(label1, url1))
                val label2 = button2Label.text.toString().trim()
                val url2 = button2Url.text.toString().trim()
                if (label2.isNotEmpty() || url2.isNotEmpty()) add(app.geckopresence.host.core.PresenceButton(label2, url2))
            }
            val candidate = app.geckopresence.host.core.PresenceActivity(
                name = currentName,
                type = selectedType,
                details = currentDetails,
                state = currentState,
                startedAtEpochSeconds = resolvedStart.takeUnless { isCustomStatus },
                endsAtEpochSeconds = endValue,
                timestampDisplayMode = app.geckopresence.host.core.PresenceTimestampDisplayMode.entries
                    .getOrElse(timestampDisplayMode.selectedItemPosition) {
                        app.geckopresence.host.core.PresenceTimestampDisplayMode.ELAPSED
                    },
                platform = app.geckopresence.host.core.PresencePlatform.entries
                    .getOrElse(platform.selectedItemPosition) {
                        app.geckopresence.host.core.PresencePlatform.NONE
                    }.takeUnless { it == app.geckopresence.host.core.PresencePlatform.NONE },
                largeImage = if (isCustomStatus) null else assetFrom(largeImage, largeTooltip),
                smallImage = if (isCustomStatus) null else assetFrom(smallImage, smallTooltip),
                buttons = buttons,
                streamUrl = if (selectedType == app.geckopresence.host.core.PresenceActivityType.STREAMING)
                    streamUrl.text.toString().trim().takeIf(String::isNotEmpty) else null,
            )
            val validationErrors = candidate.validate()
            if (validationErrors.isNotEmpty()) {
                if (showConfirmation) Toast.makeText(this, validationErrors.first(), Toast.LENGTH_LONG).show()
                return@applyStudio false
            }
            val accountStatuses = listOf("online", "idle", "dnd", "invisible", "offline")
            val selectedStatus = accountStatuses.getOrElse(accountStatus.selectedItemPosition) { "online" }
            val entry = ManualPresenceEntry(
                id = editingEntry?.id ?: ManualPresenceStore.newId(),
                name = candidate.name,
                details = candidate.details.orEmpty(),
                state = candidate.state,
                activityType = candidate.type,
                startTimestampSeconds = candidate.startedAtEpochSeconds ?: 0L,
                endsAtEpochSeconds = candidate.endsAtEpochSeconds,
                timestampDisplayMode = candidate.timestampDisplayMode,
                platform = candidate.platform,
                streamUrl = candidate.streamUrl,
                largeImage = candidate.largeImage,
                smallImage = candidate.smallImage,
                buttons = candidate.buttons,
                accountStatus = selectedStatus,
            )
            if (!ManualPresenceStore.save(this, entry)) {
                if (showConfirmation) Toast.makeText(this, "Could not save the manual override", Toast.LENGTH_LONG).show()
                return@applyStudio false
            }
            settings.edit().putString(PresenceEngineService.KEY_PRESENCE_STATUS, selectedStatus).apply()
            ManualPresenceStore.setEditingId(this, entry.id)
            val engineRunning = runtime.getString(
                PresenceEngineService.KEY_ENGINE_STATE,
                PresenceEngineService.STATE_STOPPED,
            ) == PresenceEngineService.STATE_RUNNING
            if (engineRunning) {
                startServiceAction(PresenceEngineService.ACTION_APPLY_MANUAL)
            } else if (showConfirmation) {
                Toast.makeText(this, "Presence saved. Press TURN ON on Home to publish it.", Toast.LENGTH_LONG).show()
            }
            if (showConfirmation && engineRunning) Toast.makeText(this, "Manual Rich Presence applied", Toast.LENGTH_SHORT).show()
            if (showConfirmation) showPage(PAGE_STUDIO)
            true
        }
        studioSyncHandler?.removeCallbacksAndMessages(null)
        val studioSyncHandler = Handler(Looper.getMainLooper()).also { this@MainActivity.studioSyncHandler = it }
        val studioSyncTask = Runnable {
            if (ManualPresenceStore.editingEntry(this) != null) {
                applyStudio(false)
            }
        }.also { this@MainActivity.studioSyncTask = it }
        scheduleStudioSync = {
            if (ManualPresenceStore.editingEntry(this) != null) {
                studioSyncHandler.removeCallbacks(studioSyncTask)
                studioSyncHandler.postDelayed(studioSyncTask, STUDIO_SYNC_DEBOUNCE_MS)
            }
        }
        val studioActions = card()
        studioActions.addView(text("Apply this presence", 16, COLOR_TEXT, true))
        studioActions.addView(text("Changes save locally. Active overrides publish automatically after a short pause. Applying keeps other stacked overrides.", 13, COLOR_MUTED), marginTop(4))
        studioActions.addView(actionButton("APPLY MANUAL OVERRIDE", true) { applyStudio(true) }, marginTop(12))
        studioActions.addView(actionButton("NEW STACKED OVERRIDE", false) {
            studioSyncHandler.removeCallbacks(studioSyncTask)
            startNewStudioManualOverride()
        }, marginTop(8))
        studioActions.addView(actionButton("RELEASE ALL MANUAL OVERRIDES", false) {
            studioSyncHandler.removeCallbacks(studioSyncTask)
            ManualPresenceStore.clear(this)
            if (runtime.getString(PresenceEngineService.KEY_ENGINE_STATE, PresenceEngineService.STATE_STOPPED) == PresenceEngineService.STATE_RUNNING) {
                startServiceAction(PresenceEngineService.ACTION_CLEAR_MANUAL)
            }
            Toast.makeText(this, "Manual overrides released", Toast.LENGTH_SHORT).show()
            showPage(PAGE_STUDIO)
        }, marginTop(8))
        studioActions.addView(actionButton("SAVE TO LIBRARY", false) { showSavePresetDialog(name.text.toString(), details.text.toString(), state.text.toString()) }, marginTop(8))
        editor.addView(studioActions, marginTop(12))
        val storedManuals = ManualPresenceStore.list(this)
        if (storedManuals.isNotEmpty()) {
            val stackCard = card()
            stackCard.addView(text("Stacked manual overrides", 16, COLOR_TEXT, true))
            stackCard.addView(text("Each active override is a separate candidate. Stack more from Studio or with STACK PRESET in Library.", 13, COLOR_MUTED), marginTop(4))
            val currentEditingId = ManualPresenceStore.editingEntry(this)?.id
            storedManuals.forEach { entry ->
                val marker = if (entry.id == currentEditingId) " · EDITING" else ""
                stackCard.addView(text("${entry.name}$marker", 14, COLOR_TEXT, true), marginTop(12))
                val summary = listOf(entry.details, entry.state.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
                if (summary.isNotBlank()) {
                    stackCard.addView(text(summary, 12, COLOR_MUTED), marginTop(2))
                }
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                row.addView(actionButton("EDIT", false) {
                    studioSyncHandler.removeCallbacks(studioSyncTask)
                    stageManualEntryInStudio(entry)
                    showPage(PAGE_STUDIO)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
                row.addView(actionButton("REMOVE", false) {
                    studioSyncHandler.removeCallbacks(studioSyncTask)
                    ManualPresenceStore.remove(this, entry.id)
                    if (runtime.getString(PresenceEngineService.KEY_ENGINE_STATE, PresenceEngineService.STATE_STOPPED) == PresenceEngineService.STATE_RUNNING) {
                        startServiceAction(PresenceEngineService.ACTION_APPLY_MANUAL)
                    }
                    showPage(PAGE_STUDIO)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
                stackCard.addView(row, marginTop(6))
            }
            editor.addView(stackCard, marginTop(12))
        }
        pageContent.addView(editor)
        updatePreview()
        buildAppProfileEditor()
    }

    private fun buildAppProfileEditor() {
        pageContent.addView(
            sectionTitle("Profiles", "Give selected apps their own presence"),
            marginTop(22),
        )
        val profileCard = card()
        profileCard.addView(text("App profiles", 17, COLOR_TEXT, true))
        profileCard.addView(
            text(
                "A profile applies only when its selected app wins source arbitration. Package names stay local; manual presence remains separate.",
                13, COLOR_TEXT_SECONDARY,
            ), marginTop(6),
        )

        val selectedPackages = settings.getStringSet(AppPresencePolicy.KEY_TRACKED_PACKAGES, emptySet()).orEmpty()
        val availableApps = UsageAppTracker.selectableApps(this)
            .filter { it.packageName in selectedPackages }
            .sortedBy { it.label.lowercase() }
        var selectedPackage = settings.getString(KEY_STUDIO_PROFILE_PACKAGE, "").orEmpty()
        if (availableApps.none { it.packageName == selectedPackage }) selectedPackage = ""
        val selectedApp = availableApps.firstOrNull { it.packageName == selectedPackage }
        val selectedLabel = text(
            selectedApp?.let { "${it.label}\n${it.packageName}" } ?: "No selected app",
            12, COLOR_TEXT, true, mono = selectedApp == null,
        )
        profileCard.addView(text("TARGET APPLICATION", 10, COLOR_MUTED, true, mono = true), marginTop(14))
        profileCard.addView(selectedLabel, marginTop(6))
        profileCard.addView(actionButton("CHOOSE SELECTED APP", false) {
            if (availableApps.isEmpty()) {
                AlertDialog.Builder(this).setTitle("No app selected")
                    .setMessage("Select applications in Sources first. Only allow-listed apps can have automatic profiles.")
                    .setNegativeButton("CLOSE", null)
                    .setPositiveButton("OPEN SOURCES") { _, _ -> showPage(PAGE_SOURCES) }.show()
                return@actionButton
            }
            val items = availableApps.map { "${it.label}\n${it.packageName}" }.toTypedArray()
            AlertDialog.Builder(this).setTitle("Choose app profile").setItems(items) { _, index ->
                val packageName = availableApps[index].packageName
                settings.edit().putString(KEY_STUDIO_PROFILE_PACKAGE, packageName).apply()
                showPage(PAGE_STUDIO)
            }.setNegativeButton("CANCEL", null).show()
        }, marginTop(8))

        if (selectedApp == null) {
            profileCard.addView(text("Select apps in Sources, then choose one here to create its profile.", 11, COLOR_MUTED), marginTop(12))
            pageContent.addView(profileCard, marginTop(12))
            return
        }

        val stored = AppPresenceProfileStore.get(this, selectedPackage)
        fun field(field: String, label: String, fallback: String, max: Int, input: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) =
            textField(label, appProfileDraftKey(selectedPackage, field), fallback, max, input)
        val uriInput = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        val numberInput = InputType.TYPE_CLASS_NUMBER
        val labelField = field("label", "Activity name", stored?.activityLabel ?: selectedApp.label.take(40), 40)
        val detailsField = field("details", "Details", stored?.details ?: PresenceRules.defaultAppDetails(selectedPackage, selectedApp.label), 120)
        val stateField = field("state", "State (optional)", stored?.state.orEmpty(), 120)
        val typeKey = appProfileDraftKey(selectedPackage, "type")
        if (!settings.contains(typeKey)) settings.edit().putInt(typeKey, stored?.activityType?.wireValue ?: 0).apply()
        var updateProfileTypeVisibility: () -> Unit = {}
        val typeSpinner = optionSpinner(
            "Activity type", typeKey,
            listOf("Playing", "Streaming", "Listening", "Watching", "Custom Status", "Competing"),
            stored?.activityType?.wireValue ?: 0,
            onSelectionChanged = { updateProfileTypeVisibility() },
        )
        val streamField = field("streamUrl", "Twitch / YouTube URL (Streaming only)", stored?.streamUrl.orEmpty(), 512, uriInput)
        val largeField = field("largeImage", "Large image URL / asset key", stored?.largeImage?.image.orEmpty(), 300, uriInput)
        val largeTooltip = field("largeTooltip", "Large image tooltip", stored?.largeImage?.tooltip.orEmpty(), 128)
        val smallField = field("smallImage", "Small image URL / asset key", stored?.smallImage?.image.orEmpty(), 300, uriInput)
        val smallTooltip = field("smallTooltip", "Small image tooltip", stored?.smallImage?.tooltip.orEmpty(), 128)
        val button1Label = field("button1Label", "Button 1 label", stored?.buttons?.getOrNull(0)?.label.orEmpty(), 32)
        val button1Url = field("button1Url", "Button 1 HTTPS URL", stored?.buttons?.getOrNull(0)?.url.orEmpty(), 512, uriInput)
        val button2Label = field("button2Label", "Button 2 label", stored?.buttons?.getOrNull(1)?.label.orEmpty(), 32)
        val button2Url = field("button2Url", "Button 2 HTTPS URL", stored?.buttons?.getOrNull(1)?.url.orEmpty(), 512, uriInput)
        val startField = field("startedAt", "Start timestamp · Unix seconds (optional)", stored?.startedAtEpochSeconds?.toString().orEmpty(), 16, numberInput)
        val endField = field("endsAt", "End timestamp · Unix seconds (optional)", stored?.endsAtEpochSeconds?.toString().orEmpty(), 16, numberInput)
        startField.visibility = View.GONE
        endField.visibility = View.GONE
        val profileTimestamps = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val profileStartValue = text("START · ${formatPresenceTimestamp(startField.text.toString()) ?: "Not set (use app detection time)"}", 12, COLOR_TEXT)
        val profileEndValue = text("END · ${formatPresenceTimestamp(endField.text.toString()) ?: "Not set"}", 12, COLOR_TEXT)
        profileTimestamps.addView(profileStartValue)
        val profileStartActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        profileStartActions.addView(actionButton("PICK START", false) {
            showPresenceTimestampPicker("Choose app profile start", startField.text.toString().toLongOrNull()) {
                startField.setText(it.toString())
                profileStartValue.text = "START · ${formatPresenceTimestamp(it)}"
            }
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(4) })
        profileStartActions.addView(actionButton("CLEAR", false) {
            startField.setText("")
            profileStartValue.text = "START · Not set (use app detection time)"
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(4) })
        profileTimestamps.addView(profileStartActions, marginTop(6))
        profileTimestamps.addView(profileEndValue, marginTop(12))
        val profileEndActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        profileEndActions.addView(actionButton("PICK END", false) {
            showPresenceTimestampPicker("Choose app profile end", endField.text.toString().toLongOrNull()) {
                endField.setText(it.toString())
                profileEndValue.text = "END · ${formatPresenceTimestamp(it)}"
            }
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(4) })
        profileEndActions.addView(actionButton("CLEAR END", false) {
            endField.setText("")
            profileEndValue.text = "END · Not set"
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(4) })
        profileTimestamps.addView(profileEndActions, marginTop(6))
        val priorityField = field("priority", "Priority override · 0–1000 (blank = source default)", stored?.priorityOverride?.toString().orEmpty(), 4, numberInput)
        val statusKey = appProfileDraftKey(selectedPackage, "accountStatus")
        val statusIndex = when (stored?.accountStatus) {
            "online" -> 1; "idle" -> 2; "dnd" -> 3; "invisible" -> 4; "offline" -> 5; else -> 0
        }
        if (!settings.contains(statusKey)) settings.edit().putInt(statusKey, statusIndex).apply()
        val statusSpinner = optionSpinner(
            "Account status override", statusKey,
            listOf("Use global setting", "Online", "Idle", "Do Not Disturb", "Invisible", "Offline"),
            statusIndex,
        )
        val enabledSwitch = Switch(this).apply {
            text = "Enable this app profile"
            setTextColor(COLOR_TEXT)
            textSize = 13f
            isChecked = stored?.enabled ?: true
        }

        val profileNameDetails = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        profileNameDetails.addView(text("ACTIVITY NAME", 10, COLOR_MUTED, true, mono = true), marginTop(14))
        profileNameDetails.addView(labelField, marginTop(6))
        profileNameDetails.addView(text("DETAILS", 10, COLOR_MUTED, true, mono = true), marginTop(12))
        profileNameDetails.addView(detailsField, marginTop(6))
        profileCard.addView(profileNameDetails)
        val profileStateLabel = text("STATE · OPTIONAL", 10, COLOR_MUTED, true, mono = true)
        profileCard.addView(profileStateLabel, marginTop(12))
        profileCard.addView(stateField, marginTop(6))
        profileCard.addView(text("ACTIVITY TYPE", 10, COLOR_MUTED, true, mono = true), marginTop(12))
        profileCard.addView(typeSpinner, marginTop(6))
        val profileStreamSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        profileStreamSection.addView(text("STREAMING URL", 10, COLOR_MUTED, true, mono = true), marginTop(12))
        profileStreamSection.addView(streamField, marginTop(6))
        profileCard.addView(profileStreamSection)
        val profileArtworkSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        profileArtworkSection.addView(text("LARGE ARTWORK", 10, COLOR_ACCENT, true, mono = true), marginTop(14))
        profileArtworkSection.addView(largeField, marginTop(6))
        profileArtworkSection.addView(actionButton("PICK / UPLOAD LARGE ARTWORK", false) { launchArtworkPicker(appProfileDraftKey(selectedPackage, "largeImage")) }, marginTop(5))
        profileArtworkSection.addView(largeTooltip, marginTop(6))
        profileArtworkSection.addView(text("SMALL ARTWORK", 10, COLOR_ACCENT, true, mono = true), marginTop(12))
        profileArtworkSection.addView(smallField, marginTop(6))
        profileArtworkSection.addView(actionButton("PICK / UPLOAD SMALL ARTWORK", false) { launchArtworkPicker(appProfileDraftKey(selectedPackage, "smallImage")) }, marginTop(5))
        profileArtworkSection.addView(smallTooltip, marginTop(6))
        profileCard.addView(profileArtworkSection)
        val profileButtonsSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        profileButtonsSection.addView(text("BUTTONS · MAXIMUM TWO", 10, COLOR_ACCENT, true, mono = true), marginTop(14))
        profileButtonsSection.addView(button1Label, marginTop(6))
        profileButtonsSection.addView(button1Url, marginTop(6))
        profileButtonsSection.addView(button2Label, marginTop(6))
        profileButtonsSection.addView(button2Url, marginTop(6))
        profileCard.addView(profileButtonsSection)
        profileCard.addView(text("TIMESTAMPS & PRIORITY", 10, COLOR_MUTED, true, mono = true), marginTop(14))
        profileCard.addView(profileTimestamps, marginTop(6))
        profileCard.addView(priorityField, marginTop(6))
        updateProfileTypeVisibility = {
            val customStatus = app.geckopresence.host.core.PresenceActivityType.entries
                .getOrElse(typeSpinner.selectedItemPosition) { app.geckopresence.host.core.PresenceActivityType.PLAYING } ==
                app.geckopresence.host.core.PresenceActivityType.CUSTOM_STATUS
            val streaming = app.geckopresence.host.core.PresenceActivityType.entries
                .getOrElse(typeSpinner.selectedItemPosition) { app.geckopresence.host.core.PresenceActivityType.PLAYING } ==
                app.geckopresence.host.core.PresenceActivityType.STREAMING
            profileNameDetails.visibility = if (customStatus) View.GONE else View.VISIBLE
            profileStateLabel.text = if (customStatus) "CUSTOM STATUS TEXT" else "STATE · OPTIONAL"
            stateField.hint = if (customStatus) "Your Discord status text" else "State (optional)"
            profileStreamSection.visibility = if (streaming) View.VISIBLE else View.GONE
            profileArtworkSection.visibility = if (customStatus) View.GONE else View.VISIBLE
            profileButtonsSection.visibility = if (customStatus) View.GONE else View.VISIBLE
            profileTimestamps.visibility = if (customStatus) View.GONE else View.VISIBLE
        }
        updateProfileTypeVisibility()
        profileCard.addView(text("ACCOUNT STATUS OVERRIDE", 10, COLOR_MUTED, true, mono = true), marginTop(12))
        profileCard.addView(statusSpinner, marginTop(6))
        profileCard.addView(enabledSwitch, marginTop(10))
        profileCard.addView(text("Picked artwork is hosted automatically through your Discord webhook. External image URLs must be publicly reachable by Discord. Blank timestamps use the app-detection start time.", 10, COLOR_MUTED), marginTop(8))

        profileCard.addView(actionButton("SAVE ADVANCED APP PROFILE", true) {
            fun optionalLong(field: EditText, label: String): Long? {
                val raw = field.text.toString().trim()
                if (raw.isEmpty()) return null
                return raw.toLongOrNull()?.takeIf { it > 0L } ?: throw IllegalArgumentException("$label must be a positive Unix timestamp")
            }
            fun asset(image: EditText, tooltip: EditText): app.geckopresence.host.core.PresenceAsset? {
                val reference = image.text.toString().trim().takeIf(String::isNotEmpty) ?: return null
                return app.geckopresence.host.core.PresenceAsset(reference, tooltip.text.toString().trim().takeIf(String::isNotEmpty))
            }
            val selectedProfileType = app.geckopresence.host.core.PresenceActivityType.entries
                .getOrElse(typeSpinner.selectedItemPosition) { app.geckopresence.host.core.PresenceActivityType.PLAYING }
            val customStatus = selectedProfileType == app.geckopresence.host.core.PresenceActivityType.CUSTOM_STATUS
            val candidate = try {
                val priorityRaw = priorityField.text.toString().trim()
                val priority = if (priorityRaw.isEmpty()) null else priorityRaw.toIntOrNull()
                    ?: throw IllegalArgumentException("Priority must be an integer between 0 and 1000")
                app.geckopresence.host.core.AppPresenceProfile(
                    activityLabel = labelField.text.toString().trim(),
                    details = detailsField.text.toString().trim(),
                    state = stateField.text.toString().trim().takeIf(String::isNotEmpty),
                    activityType = selectedProfileType,
                    streamUrl = streamField.text.toString().trim().takeIf { selectedProfileType == app.geckopresence.host.core.PresenceActivityType.STREAMING && it.isNotEmpty() },
                    largeImage = if (customStatus) null else asset(largeField, largeTooltip),
                    smallImage = if (customStatus) null else asset(smallField, smallTooltip),
                    buttons = if (customStatus) emptyList() else buildList {
                        val l1 = button1Label.text.toString().trim(); val u1 = button1Url.text.toString().trim()
                        if (l1.isNotEmpty() || u1.isNotEmpty()) add(app.geckopresence.host.core.PresenceButton(l1, u1))
                        val l2 = button2Label.text.toString().trim(); val u2 = button2Url.text.toString().trim()
                        if (l2.isNotEmpty() || u2.isNotEmpty()) add(app.geckopresence.host.core.PresenceButton(l2, u2))
                    },
                    startedAtEpochSeconds = if (customStatus) null else optionalLong(startField, "Start timestamp"),
                    endsAtEpochSeconds = if (customStatus) null else optionalLong(endField, "End timestamp"),
                    priorityOverride = priority,
                    accountStatus = when (statusSpinner.selectedItemPosition) {
                        1 -> "online"; 2 -> "idle"; 3 -> "dnd"; 4 -> "invisible"; 5 -> "offline"; else -> null
                    },
                    enabled = enabledSwitch.isChecked,
                )
            } catch (error: IllegalArgumentException) {
                Toast.makeText(this, error.message ?: "Invalid profile", Toast.LENGTH_LONG).show()
                return@actionButton
            }
            val errors = app.geckopresence.host.core.AppPresenceProfilePolicy.validate(candidate)
            if (errors.isNotEmpty()) {
                Toast.makeText(this, errors.first(), Toast.LENGTH_LONG).show()
                return@actionButton
            }
            if (!AppPresenceProfileStore.save(this, selectedPackage, candidate)) {
                Toast.makeText(this, "Could not save this app profile", Toast.LENGTH_LONG).show()
                return@actionButton
            }
            listOf("label", "details", "state", "type", "streamUrl", "largeImage", "largeTooltip", "smallImage", "smallTooltip", "button1Label", "button1Url", "button2Label", "button2Url", "startedAt", "endsAt", "priority", "accountStatus").forEach {
                settings.edit().remove(appProfileDraftKey(selectedPackage, it)).apply()
            }
            updateSources(PresenceEngineService.ACTION_UPDATE_APP_TRACKING)
            Toast.makeText(this, "Advanced profile saved for ${selectedApp.label}", Toast.LENGTH_SHORT).show()
            showPage(PAGE_STUDIO)
        }, marginTop(16))
        profileCard.addView(actionButton("RESET APP PROFILE", false) {
            AppPresenceProfileStore.remove(this, selectedPackage)
            settings.edit().remove(typeKey).apply()
            listOf("label", "details", "state", "type", "streamUrl", "largeImage", "largeTooltip", "smallImage", "smallTooltip", "button1Label", "button1Url", "button2Label", "button2Url", "startedAt", "endsAt", "priority", "accountStatus").forEach {
                settings.edit().remove(appProfileDraftKey(selectedPackage, it)).apply()
            }
            updateSources(PresenceEngineService.ACTION_UPDATE_APP_TRACKING)
            Toast.makeText(this, "Default profile restored for ${selectedApp.label}", Toast.LENGTH_SHORT).show()
            showPage(PAGE_STUDIO)
        }, marginTop(8))
        profileCard.addView(text(if (stored == null) "No custom profile saved · automatic defaults are active." else "Profile saved · ${if (stored.enabled) "enabled" else "disabled"} · type ${stored.activityType?.displayLabel ?: "Playing"} · status ${stored.accountStatus ?: "global"}.", 10, COLOR_MUTED), marginTop(10))
        pageContent.addView(profileCard, marginTop(12))
    }

    private fun showPresenceTimestampPicker(
        title: String,
        initialEpochSeconds: Long?,
        onSelected: (Long) -> Unit,
    ) {
        val initial = Calendar.getInstance().apply {
            if (initialEpochSeconds != null && initialEpochSeconds > 0L &&
                initialEpochSeconds <= Long.MAX_VALUE / 1_000L
            ) timeInMillis = initialEpochSeconds * 1_000L
        }
        DatePickerDialog(
            this,
            { _, year, month, day ->
                TimePickerDialog(
                    this,
                    { _, hour, minute ->
                        onSelected(PresenceTimestampPolicy.fromLocalFields(year, month, day, hour, minute))
                    },
                    initial.get(Calendar.HOUR_OF_DAY),
                    initial.get(Calendar.MINUTE),
                    android.text.format.DateFormat.is24HourFormat(this),
                ).show()
            },
            initial.get(Calendar.YEAR),
            initial.get(Calendar.MONTH),
            initial.get(Calendar.DAY_OF_MONTH),
        ).apply { setTitle(title) }.show()
    }

    private fun formatPresenceTimestamp(epochSeconds: Long?): String? =
        PresenceTimestampPolicy.format(epochSeconds)

    private fun formatPresenceTimestamp(raw: String): String? =
        PresenceTimestampPolicy.parse(raw)?.let { PresenceTimestampPolicy.format(it) }

    private fun appProfileDraftKey(packageName: String, field: String): String =
        "studio_app_profile_${packageName}_$field"

    private fun isAllowedArtworkTarget(targetKey: String): Boolean {
        if (targetKey == KEY_STUDIO_DRAFT_LARGE_IMAGE ||
            targetKey == KEY_STUDIO_DRAFT_SMALL_IMAGE
        ) return true

        val trackedPackages = settings
            .getStringSet(AppPresencePolicy.KEY_TRACKED_PACKAGES, emptySet())
            .orEmpty()

        return trackedPackages.any { packageName ->
            targetKey == appProfileDraftKey(packageName, "largeImage") ||
                targetKey == appProfileDraftKey(packageName, "smallImage")
        }
    }

    private fun buildAutomation() {
        pageContent.addView(sectionTitle("Automation", "Choose which source wins when signals overlap"))
        val rules = card()
        rules.addView(text("AUTOMATIC SOURCE ENGINE", 11, COLOR_ACCENT, true, mono = true))
        addSwitch(rules, "Allow automatic source detection", PresenceEngineService.KEY_AUTO_SOURCES_ENABLED, true) { enabled ->
            updateSources(PresenceEngineService.ACTION_UPDATE_APP_TRACKING)
            updateSources(PresenceEngineService.ACTION_UPDATE_MEDIA_TRACKING)
            if (!enabled) {
                sendBroadcast(Intent(PresenceEngineService.ACTION_BROWSER_CLEAR)
                    .setPackage(packageName)
                    .putExtra(PresenceEngineService.EXTRA_SOURCE_TYPE, "website"), PresenceEngineService.INTERNAL_BROADCAST_PERMISSION)
            }
            sendBroadcast(Intent(BrowserAccessibilityService.ACTION_RECONFIGURE).setPackage(packageName), PresenceEngineService.INTERNAL_BROADCAST_PERMISSION)
        }
        rules.addView(text("Manual override", 12, COLOR_TEXT, true), marginTop(12))
        rules.addView(text("Priority 100 · stays active until released", 11, COLOR_MUTED), marginTop(4))
        rules.addView(text("Automatic source priorities", 10, COLOR_ACCENT, true, mono = true), marginTop(16))
        addPriorityRow(rules, "Media sessions", "media-session")
        addPriorityRow(rules, "Android applications", "android-app")
        addPriorityRow(rules, "Website host", "website")
        pageContent.addView(rules)

        val behavior = card()
        behavior.addView(text("CONFLICT RESOLUTION", 11, COLOR_ACCENT, true, mono = true))
        behavior.addView(text("Only the highest-priority unexpired source is published. When a source clears or expires, the next valid candidate becomes active. Browser candidates expire if address-bar updates stop.", 12, COLOR_MUTED))
        pageContent.addView(behavior, marginTop(12))
    }

    private fun addPriorityRow(parent: LinearLayout, label: String, sourceType: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val labelView = text(label, 12, COLOR_TEXT, true)
        row.addView(labelView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val priority = PresencePriorityPolicy.get(this, sourceType)
        row.addView(text("$priority", 12, COLOR_ACCENT, true, mono = true))
        row.addView(actionButton("SET", false) {
            val values = arrayOf("70", "80", "85", "90", "95", "98", "99")
            AlertDialog.Builder(this)
                .setTitle("$label priority")
                .setItems(values) { _, which ->
                    PresencePriorityPolicy.set(this, sourceType, values[which].toInt())
                    showPage(PAGE_AUTOMATION)
                }.show()
        }, LinearLayout.LayoutParams(dp(84), dp(48)).apply { marginStart = dp(10) })
        parent.addView(row)
        parent.addView(divider())
    }

    private fun buildLibrary() {
        pageContent.addView(sectionTitle("Library", "Artwork and reusable presence presets"))
        buildArtworkGallerySection()
        pageContent.addView(text("Presets", 18, COLOR_TEXT, true), marginTop(24))
        pageContent.addView(text("Keep reusable activity drafts on this device", 13, COLOR_MUTED), marginTop(4))
        val savePreset = card()
        savePreset.addView(text("Save the current Studio draft", 16, COLOR_TEXT, true))
        savePreset.addView(actionButton("SAVE CURRENT DRAFT", true) {
            val name = settings.getString(KEY_STUDIO_DRAFT_NAME, "Gecko Presence").orEmpty()
            val details = settings.getString(KEY_STUDIO_DRAFT_DETAILS, "Custom activity").orEmpty()
            val state = settings.getString(KEY_STUDIO_DRAFT_STATE, "").orEmpty()
            showSavePresetDialog(name, details, state)
        }, marginTop(12))
        pageContent.addView(savePreset, marginTop(10))
        val presets = PresencePresetStore.list(this)
        if (presets.isEmpty()) {
            val empty = card()
            empty.addView(text("No saved presets", 15, COLOR_TEXT, true))
            empty.addView(text("Create a presence in Studio and save it here for reuse.", 12, COLOR_MUTED), marginTop(6))
            pageContent.addView(empty, marginTop(12))
            return
        }
        presets.forEach { preset ->
            val entry = card()
            entry.addView(text(preset.label, 17, COLOR_TEXT, true))
            val presetArtworkRef = runCatching {
                org.json.JSONObject(preset.advancedFieldsJson).optString(KEY_STUDIO_DRAFT_LARGE_IMAGE)
            }.getOrDefault("")
            val previewRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val presetArtworkPreview = ImageView(this).apply {
                contentDescription = "${preset.label} artwork preview"
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = outline(COLOR_LINE, COLOR_PANEL_RAISED)
                setImageResource(android.R.drawable.ic_menu_gallery)
            }
            previewRow.addView(presetArtworkPreview, LinearLayout.LayoutParams(dp(80), dp(80)).apply { marginEnd = dp(12) })
            loadArtworkPreview(presetArtworkPreview, presetArtworkRef)
            val presetDetails = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            presetDetails.addView(text(preset.name, 15, COLOR_TEXT, true))
            presetDetails.addView(text("${preset.details}${preset.state?.let { "\n$it" }.orEmpty()}", 13, COLOR_MUTED), marginTop(4))
            previewRow.addView(presetDetails, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            entry.addView(previewRow, marginTop(10))
            entry.addView(text("PRESET ID · ${preset.id}", 11, COLOR_MUTED, mono = true), marginTop(12))
            entry.addView(actionButton("COPY PRESET ID", false) { copyText(preset.id, "Preset ID copied") }, marginTop(4))
            entry.addView(actionButton("DUPLICATE PRESET", false) {
                PresencePresetStore.duplicate(this, preset.id)
                showPage(PAGE_LIBRARY)
            }, marginTop(8))
            entry.addView(actionButton("LOAD INTO STUDIO", true) {
                settings.edit()
                    .putString(KEY_STUDIO_DRAFT_NAME, preset.name)
                    .putString(KEY_STUDIO_DRAFT_DETAILS, preset.details)
                    .putString(KEY_STUDIO_DRAFT_STATE, preset.state.orEmpty())
                    .apply()
                applyAdvancedStudioDraft(preset.advancedFieldsJson)
                ManualPresenceStore.setEditingId(this, null)
                activePage = PAGE_STUDIO
                showPage(PAGE_STUDIO)
            }, marginTop(10))
            entry.addView(actionButton("STACK PRESET AS OVERRIDE", false) {
                stackPresetAsManualEntry(preset)
            }, marginTop(8))
            entry.addView(actionButton("DELETE PRESET", false) {
                AlertDialog.Builder(this)
                    .setTitle("Delete preset?")
                    .setMessage(preset.label)
                    .setNegativeButton("CANCEL", null)
                    .setPositiveButton("DELETE") { _, _ ->
                        PresencePresetStore.delete(this, preset.id)
                        showPage(PAGE_LIBRARY)
                    }.show()
            }, marginTop(8))
            pageContent.addView(entry, marginTop(10))
        }
    }

    private fun buildDeveloper() {
        pageContent.addView(sectionTitle("Diagnostics", "Runtime, Gateway, and exportable reports"))

        val runtimeCard = card()
        runtimeCard.addView(text("RUNTIME STATE", 10, COLOR_ACCENT, true, mono = true))
        developerEngineStatus = text("ENGINE · ${runtime.getString(PresenceEngineService.KEY_ENGINE_STATE, "STOPPED").orEmpty()}", 12, COLOR_TEXT, true, mono = true)
        developerRpcStatus = text("GATEWAY · ${runtime.getString(PresenceEngineService.KEY_GATEWAY_STATE, "GATEWAY_DISCONNECTED").orEmpty()}", 12, COLOR_TEXT, true, mono = true)
        developerMessage = text(runtime.getString(PresenceEngineService.KEY_STATUS_MESSAGE, "Local engine has not been started.").orEmpty(), 11, COLOR_MUTED)
        runtimeCard.addView(developerEngineStatus, marginTop(8))
        runtimeCard.addView(developerRpcStatus, marginTop(5))
        runtimeCard.addView(developerMessage, marginTop(10))
        runtimeCard.addView(
            text("Runtime is controlled from Home with one Turn On / Turn Off control. This console is diagnostics-only so the engine and Gateway cannot drift into separate states.", 11, COLOR_MUTED),
            marginTop(12),
        )
        pageContent.addView(runtimeCard)

        val activityCard = card()
        activityCard.addView(text("WINNING ACTIVITY PAYLOAD", 10, COLOR_ACCENT, true, mono = true))
        developerActivity = text(runtime.getString(PresenceEngineService.KEY_PRESENCE_PREVIEW, "No active source").orEmpty(), 12, COLOR_TEXT, true, mono = true)
        activityCard.addView(developerActivity, marginTop(8))
        activityCard.addView(text("Local preview is available while Gateway is disconnected. A preview does not imply Discord accepted an update.", 10, COLOR_MUTED), marginTop(8))
        pageContent.addView(activityCard, marginTop(12))

        val identityCard = card()
        identityCard.addView(text("BUILD / TRANSPORT IDENTITY", 10, COLOR_ACCENT, true, mono = true))
        identityCard.addView(text(
            "PACKAGE / $packageName\nANDROID / ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\nTRANSPORT / Ktor 2.3.13 Gateway WebSocket\nNATIVE DISCORD SDK / REMOVED\nAPPLICATION ID / ${if (BuildConfig.DISCORD_APP_ID > 0L) BuildConfig.DISCORD_APP_ID else "NOT SET"}",
            10, COLOR_TEXT, mono = true,
        ), marginTop(8))
        pageContent.addView(identityCard, marginTop(12))

        val events = card()
        events.addView(text("ENGINE EVENT LOG", 10, COLOR_ACCENT, true, mono = true))
        developerEventLog = text("No events recorded", 10, COLOR_MUTED, mono = true)
        events.addView(developerEventLog, marginTop(8))
        events.addView(actionButton("COPY DIAGNOSTICS + EVENT LOG", false) { copyDiagnostics() }, marginTop(10))
        pageContent.addView(events, marginTop(12))

        val crashCard = card()
        crashCard.addView(text("APP / PROCESS EXIT DIAGNOSTICS", 10, COLOR_ACCENT, true, mono = true))
        developerCrashStatus = text(CrashDiagnostics.summary(this), 10, COLOR_TEXT, mono = true)
        crashCard.addView(developerCrashStatus, marginTop(8))
        crashCard.addView(actionButton("COPY LATEST CRASH REPORT", false) {
            val report = CrashDiagnostics.latestReportText(this)
            if (report.isNullOrBlank()) {
                Toast.makeText(this, "No crash report recorded", Toast.LENGTH_SHORT).show()
            } else {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Gecko Presence crash report", report))
                Toast.makeText(this, "Crash report copied", Toast.LENGTH_SHORT).show()
            }
        }, marginTop(10))
        crashCard.addView(actionButton("SHARE LATEST CRASH REPORT", false) {
            val report = CrashDiagnostics.latestReportText(this)
            if (report.isNullOrBlank()) {
                Toast.makeText(this, "No crash report recorded", Toast.LENGTH_SHORT).show()
            } else {
                val share = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Gecko Presence crash report")
                    .putExtra(Intent.EXTRA_TEXT, report)
                startActivity(Intent.createChooser(share, "Share crash report"))
            }
        }, marginTop(8))
        crashCard.addView(actionButton("EXPORT REDACTED CRASH REPORTS (TXT ONLY)", false) {
            if (CrashDiagnostics.exportableFileCount(this) == 0) {
                Toast.makeText(this, "No crash files are available to export", Toast.LENGTH_SHORT).show()
            } else {
                val create = Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/zip")
                    .putExtra(Intent.EXTRA_TITLE, "GeckoPresence-Crash-Diagnostics.zip")
                startActivityForResult(create, REQUEST_EXPORT_CRASH_BUNDLE)
            }
        }, marginTop(8))
        pageContent.addView(crashCard, marginTop(12))
        renderDeveloperStatus()
    }

    private fun buildArtworkUploadSettings() {
        val card = card()
        card.addView(text("DISCORD ARTWORK", 11, COLOR_ACCENT, true, mono = true))
        card.addView(text("Automatic artwork delivery", 17, COLOR_TEXT, true), marginTop(8))
        card.addView(
            text(
                "Gecko hosts artwork through a private Discord webhook that you create once in a server you own: Server Settings > Integrations > Webhooks > New Webhook > Copy Webhook URL. Covers, app icons and Studio images are then uploaded, registered with Discord and refreshed automatically. No third-party image host and no copy-pasting image IDs. Artwork is visible to anyone who obtains its Discord media link.",
                11, COLOR_MUTED,
            ),
            marginTop(7),
        )

        val webhook = EditText(this).apply {
            hint = if (ArtworkUploadCredentialVault.hasCredential(this@MainActivity)) {
                "Webhook saved securely · paste a new URL to replace it"
            } else {
                "Webhook URL · https://discord.com/api/webhooks/..."
            }
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            filters = arrayOf(android.text.InputFilter.LengthFilter(256))
            setTextColor(COLOR_TEXT)
            setHintTextColor(COLOR_MUTED)
            background = inputBackground()
            setPadding(dp(12), dp(10), dp(12), dp(10))
            minHeight = dp(48)
        }
        card.addView(webhook, marginTop(10))

        card.addView(actionButton("SAVE WEBHOOK", true) {
            val normalized = app.geckopresence.host.core.DiscordArtworkPolicy.normalizeWebhookUrl(webhook.text.toString())
            if (normalized == null) {
                Toast.makeText(this, "Paste a valid Discord webhook URL (discord.com/api/webhooks/ID/TOKEN)", Toast.LENGTH_LONG).show()
                return@actionButton
            }
            try {
                ArtworkUploadCredentialVault.save(this, normalized)
                webhook.setText("")
                Toast.makeText(this, "Webhook saved on this device", Toast.LENGTH_SHORT).show()
                showPage(PAGE_SETTINGS)
            } catch (error: Exception) {
                Toast.makeText(this, error.message ?: "Could not save webhook", Toast.LENGTH_LONG).show()
            }
        }, marginTop(10))

        card.addView(actionButton("SEND TEST IMAGE", false) {
            val savedWebhook = runCatching { ArtworkUploadCredentialVault.loadForUpload(this) }.getOrNull()
                ?.let(app.geckopresence.host.core.DiscordArtworkPolicy::normalizeWebhookUrl)
            if (savedWebhook == null) {
                Toast.makeText(this, "Save a Discord webhook first", Toast.LENGTH_LONG).show()
                return@actionButton
            }
            Toast.makeText(this, "Testing the full artwork path…", Toast.LENGTH_SHORT).show()
            runBackground("gecko-artwork-test", { Toast.makeText(this, "Artwork test failed", Toast.LENGTH_LONG).show() }) {
                val bitmap = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(COLOR_ACCENT)
                val bytes = java.io.ByteArrayOutputStream().use { out ->
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                    out.toByteArray()
                }
                bitmap.recycle()
                val hash = app.geckopresence.host.core.ArtworkMediaPolicy.sha256(bytes)
                val result = DiscordArtworkUploader.uploadAndReference(
                    savedWebhook, bytes, hash
                )
                val registered = (result as? DiscordArtworkUploader.Result.Success<*>)
                    ?.value as? DiscordArtworkUploader.Registered
                if (registered != null) {
                    DiscordArtworkUploader.deleteWebhookMessage(savedWebhook, registered.messageId)
                }

                val diagnostic = when (result) {
                    is DiscordArtworkUploader.Result.Success<*> ->
                        if (registered != null) {
                            "WEBHOOK TEST / SUCCESS: Discord attachment uploaded and artwork reference validated."
                        } else {
                            "WEBHOOK TEST / FAILURE: Discord returned an unexpected upload result."
                        }
                    is DiscordArtworkUploader.Result.Failure ->
                        "WEBHOOK TEST / FAILURE: ${result.message}"
                }

                // Store in the same persistent event log displayed by Developer Console.
                val runtimePrefs = getSharedPreferences(
                    PresenceEngineService.PREFS_RUNTIME, MODE_PRIVATE
                )
                val oldLog = runtimePrefs.getString(
                    PresenceEngineService.KEY_EVENT_LOG, ""
                ).orEmpty()
                val safeDiagnostic =
                    app.geckopresence.host.core.SensitiveDataRedactor.redact(diagnostic)
                val updatedLog = (oldLog.split('\n').filter { it.isNotBlank() } +
                    "${System.currentTimeMillis()} $safeDiagnostic").takeLast(100)
                runtimePrefs.edit()
                    .putString(PresenceEngineService.KEY_EVENT_LOG, updatedLog.joinToString("\n"))
                    .apply()

                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    showPage(PAGE_DEVELOPER)
                    renderDeveloperStatus()
                }
            }
        }, marginTop(8))

        card.addView(actionButton("REMOVE WEBHOOK", false) {
            AlertDialog.Builder(this)
                .setTitle("Remove webhook?")
                .setMessage("This deletes the saved webhook from this device. Automatic artwork stops until a new webhook is saved. Messages already posted in your channel are not deleted.")
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("REMOVE") { _, _ ->
                    runCatching { ArtworkUploadCredentialVault.clear(this) }
                    Toast.makeText(this, "Webhook removed", Toast.LENGTH_SHORT).show()
                    showPage(PAGE_SETTINGS)
                }.show()
        }, marginTop(8))

        addSwitch(card, "Automatic artwork for media covers, app icons and Studio images", ArtworkAutoPublisher.KEY_AUTO_ARTWORK, true)
        pageContent.addView(card, marginTop(12))
    }

    private fun buildArtworkGallerySection() {
        val items = ArtworkGalleryStore.list(this)
        val gallery = card()
        gallery.addView(text("Artwork", 17, COLOR_TEXT, true))
        gallery.addView(text("Private files stay on this device. Gecko hosts selected artwork through your Discord webhook when presence needs it.", 13, COLOR_TEXT_SECONDARY), marginTop(6))
        gallery.addView(text("${items.size} of 40 images · 64 MiB maximum", 11, COLOR_MUTED, true, mono = true), marginTop(10))
        val autoArtworkEnabled = settings.getBoolean(ArtworkAutoPublisher.KEY_AUTO_ARTWORK, true)
        val artworkWebhookSaved = ArtworkUploadCredentialVault.hasCredential(this)
        val deliveryStatus = when {
            !autoArtworkEnabled -> "Automatic delivery is off. Gallery files stay private on this device."
            !artworkWebhookSaved -> "No artwork webhook saved. Configure one in Settings before automatic delivery."
            else -> "Webhook saved. Gecko will use it for automatic artwork delivery when presence publishes."
        }
        gallery.addView(text(deliveryStatus, 13, COLOR_TEXT_SECONDARY), marginTop(8))
        if (items.isEmpty()) {
            gallery.addView(text("Your Gallery is empty", 15, COLOR_TEXT, true), marginTop(16))
            gallery.addView(text("Choose artwork from Studio to store a private copy here. Automatic delivery remains separate and uses your configured Discord webhook.", 13, COLOR_MUTED), marginTop(6))
            gallery.addView(actionButton("OPEN STUDIO", false) { showPage(PAGE_STUDIO) }, marginTop(12))
        } else {
            items.forEachIndexed { index, item ->
                if (index > 0) gallery.addView(divider(), marginTop(16))
                val entry = LinearLayout(this).apply {
                    val constrained = resources.configuration.screenWidthDp < 360
                    orientation = if (constrained) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                    gravity = if (constrained) Gravity.START else Gravity.TOP
                    setPadding(0, dp(16), 0, 0)
                }
                val thumbnail = ImageView(this).apply {
                    contentDescription = "${item.displayName} artwork"
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = outline(COLOR_LINE, COLOR_PANEL_RAISED)
                    setImageResource(android.R.drawable.ic_menu_gallery)
                }
                entry.addView(thumbnail, LinearLayout.LayoutParams(dp(88), dp(88)).apply {
                    if (resources.configuration.screenWidthDp >= 360) marginEnd = dp(12)
                    else bottomMargin = dp(12)
                })
                loadArtworkPreview(thumbnail, item.id)
                val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                details.addView(text(item.displayName, 15, COLOR_TEXT, true))
                details.addView(text("${item.mimeType} · ${item.byteCount / 1024} KiB", 11, COLOR_MUTED, mono = true), marginTop(4))
                val localRef = app.geckopresence.host.core.DiscordArtworkPolicy.localReference(item.id).orEmpty()
                val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                actions.addView(actionButton("USE LARGE", false) {
                    settings.edit().putString(KEY_STUDIO_DRAFT_LARGE_IMAGE, localRef).apply()
                    showPage(PAGE_STUDIO)
                }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(4) })
                actions.addView(actionButton("USE SMALL", false) {
                    settings.edit().putString(KEY_STUDIO_DRAFT_SMALL_IMAGE, localRef).apply()
                    showPage(PAGE_STUDIO)
                }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(4) })
                details.addView(actions, marginTop(8))
                details.addView(actionButton("DELETE ARTWORK", false) {
                    AlertDialog.Builder(this)
                        .setTitle("Delete artwork?")
                        .setMessage("This removes the local copy and Gallery entry. Messages already posted to your webhook channel are not deleted.")
                        .setNegativeButton("CANCEL", null)
                        .setPositiveButton("DELETE") { _, _ ->
                            ArtworkGalleryStore.delete(this, item.id)
                            showPage(PAGE_LIBRARY)
                        }.show()
                }, marginTop(4))
                entry.addView(details, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                gallery.addView(entry)
            }
        }
        pageContent.addView(gallery, marginTop(12))
    }

    private fun launchArtworkPicker(targetKey: String) {
        if (artworkUploadInProgress || artworkImportInProgress) {
            Toast.makeText(this, "An artwork operation is already running", Toast.LENGTH_SHORT).show()
            return
        }
        if (!isAllowedArtworkTarget(targetKey)) {
            Toast.makeText(this, "Invalid Studio artwork destination", Toast.LENGTH_SHORT).show()
            return
        }
        // Persist a logical target, not an EditText reference that can disappear when
        // the Activity is recreated or the user visits Settings.
        settings.edit()
            .putString(KEY_PENDING_ARTWORK_TARGET, targetKey)
            .remove(KEY_PENDING_ARTWORK_ID)
            .commit()
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("image/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { startActivityForResult(picker, REQUEST_ARTWORK_PICKER) }
            .onFailure {
                clearPendingArtworkSelection()
                Toast.makeText(this, "Could not open the Android image picker", Toast.LENGTH_LONG).show()
            }
    }

    private fun importArtworkSelection(uri: Uri) {
        if (artworkImportInProgress) return
        artworkImportInProgress = true
        Toast.makeText(this, "Preparing artwork editor…", Toast.LENGTH_SHORT).show()
        runBackground("gecko-artwork-import", {
            finishArtworkImport(ArtworkGalleryStore.ImportResult.Rejected("Artwork processing failed. Try a different image."))
        }) {
            val bytes = readArtworkBytes(uri)
            val format = bytes?.let(app.geckopresence.host.core.ArtworkMediaPolicy::detectImage)
            if (bytes == null || format == null) {
                runOnUiThread {
                    finishArtworkImport(ArtworkGalleryStore.ImportResult.Rejected(
                        "Could not read the image. Supported formats are JPEG, PNG, WebP and GIF, up to 50 MiB.",
                    ))
                }
                return@runBackground
            }
            if (format.extension == "gif") {
                val result = ArtworkGalleryStore.importEditedBytes(this, bytes, uri.lastPathSegment ?: "Animated GIF")
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(this, "Animated GIF kept original to preserve every frame and its timing.", Toast.LENGTH_LONG).show()
                        finishArtworkImport(result)
                    }
                }
                return@runBackground
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (!app.geckopresence.host.core.ArtworkMediaPolicy.hasValidDimensions(bounds.outWidth, bounds.outHeight)) {
                runOnUiThread {
                    finishArtworkImport(ArtworkGalleryStore.ImportResult.Rejected("Image dimensions are invalid or exceed 40 megapixels."))
                }
                return@runBackground
            }
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > 2_048 || bounds.outHeight / sampleSize > 2_048) sampleSize *= 2
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
            if (bitmap == null) {
                runOnUiThread {
                    finishArtworkImport(ArtworkGalleryStore.ImportResult.Rejected("The selected image could not be decoded."))
                }
                return@runBackground
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    bitmap.recycle()
                    artworkImportInProgress = false
                    clearPendingArtworkSelection()
                } else {
                    showArtworkCropDialog(bitmap, uri.lastPathSegment ?: "Edited artwork")
                }
            }
        }
    }

    private fun readArtworkBytes(uri: Uri): ByteArray? = runCatching {
        if (!uri.scheme.equals("content", ignoreCase = true)) return null
        contentResolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > ArtworkGalleryStore.MAX_FILE_BYTES) return null
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
    }.getOrNull()

    private fun showArtworkCropDialog(source: Bitmap, displayName: String) {
        val cropView = ArtworkCropView(this, source)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(4))
        }
        content.addView(cropView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300)))
        content.addView(text("Drag to position · pinch to zoom · crop is square", 11, COLOR_MUTED), marginTop(8))
        val modes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        modes.addView(actionButton("FIT", false) { cropView.setMode(ArtworkCropView.Mode.FIT) },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(4) })
        modes.addView(actionButton("FILL", false) { cropView.setMode(ArtworkCropView.Mode.FILL) },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
        modes.addView(actionButton("ORIGINAL", false) { cropView.setMode(ArtworkCropView.Mode.ORIGINAL) },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(4) })
        content.addView(modes, marginTop(8))
        var accepted = false
        val dialog = AlertDialog.Builder(this)
            .setTitle("Artwork editor")
            .setView(content)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("USE CROP", null)
            .create()
        dialog.setOnDismissListener {
            if (!accepted) {
                artworkImportInProgress = false
                clearPendingArtworkSelection()
            }
            if (!source.isRecycled) source.recycle()
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val cropped = runCatching { cropView.cropBitmap() }.getOrNull()
                if (cropped == null) {
                    Toast.makeText(this, "Could not crop this image", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                accepted = true
                dialog.dismiss()
                runBackground("gecko-artwork-crop-save", {
                    finishArtworkImport(ArtworkGalleryStore.ImportResult.Rejected("Artwork processing failed. Try a different image."))
                }) {
                    val scaled = if (maxOf(cropped.width, cropped.height) > 1_024) {
                        val ratio = 1_024f / maxOf(cropped.width, cropped.height)
                        Bitmap.createScaledBitmap(cropped, (cropped.width * ratio).toInt().coerceAtLeast(1),
                            (cropped.height * ratio).toInt().coerceAtLeast(1), true).also { if (it !== cropped) cropped.recycle() }
                    } else cropped
                    val encoded = ByteArrayOutputStream().use { output ->
                        scaled.compress(Bitmap.CompressFormat.PNG, 100, output)
                        output.toByteArray()
                    }
                    val finalBytes = if (encoded.size <= app.geckopresence.host.core.ArtworkMediaPolicy.MAX_STATIC_BYTES) encoded else {
                        ByteArrayOutputStream().use { output ->
                            scaled.compress(Bitmap.CompressFormat.WEBP, 92, output)
                            output.toByteArray()
                        }
                    }
                    if (!scaled.isRecycled) scaled.recycle()
                    val result = if (finalBytes.size > app.geckopresence.host.core.ArtworkMediaPolicy.MAX_STATIC_BYTES ||
                        app.geckopresence.host.core.ArtworkMediaPolicy.detectImage(finalBytes) == null
                    ) ArtworkGalleryStore.ImportResult.Rejected("Cropped image is still larger than 8 MiB. Zoom out or use a simpler image.")
                    else ArtworkGalleryStore.importEditedBytes(this, finalBytes, displayName)
                    runOnUiThread { if (!isFinishing && !isDestroyed) finishArtworkImport(result) }
                }
            }
        }
        dialog.show()
    }

    private fun finishArtworkImport(result: ArtworkGalleryStore.ImportResult) {
        artworkImportInProgress = false
        if (isFinishing || isDestroyed) return
        when (result) {
            is ArtworkGalleryStore.ImportResult.Rejected -> {
                clearPendingArtworkSelection()
                Toast.makeText(this, result.reason, Toast.LENGTH_LONG).show()
            }
            is ArtworkGalleryStore.ImportResult.Added -> linkImportedArtwork(result.artwork)
            is ArtworkGalleryStore.ImportResult.Duplicate -> linkImportedArtwork(result.artwork)
        }
    }

    /** Imported artwork is linked by stable reference; the engine hosts and refreshes it automatically. */
    private fun linkImportedArtwork(artwork: ArtworkGalleryStore.Artwork) {
        val targetKey = settings.getString(KEY_PENDING_ARTWORK_TARGET, "").orEmpty()
        val reference = app.geckopresence.host.core.DiscordArtworkPolicy.localReference(artwork.id)
        clearPendingArtworkSelection()
        if (reference == null || !isAllowedArtworkTarget(targetKey)) {
            Toast.makeText(this, "Artwork saved to Gallery", Toast.LENGTH_SHORT).show()
            showPage(PAGE_LIBRARY)
            return
        }
        settings.edit().putString(targetKey, reference).commit()
        showPage(PAGE_STUDIO)
        if (!ArtworkAutoPublisher.isConfigured(this)) {
            Toast.makeText(this, "Artwork linked. Save a Discord webhook in Settings so it can be hosted automatically.", Toast.LENGTH_LONG).show()
            return
        }
        // Verify hosting in the background so a broken webhook is reported now, not silently later.
        runBackground("gecko-artwork-verify", { Toast.makeText(this, "Artwork hosting check failed", Toast.LENGTH_LONG).show() }) {
            val (hosted, error) = ArtworkAutoPublisher.resolveGalleryReferenceBlocking(this, artwork.id)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                Toast.makeText(
                    this,
                    if (hosted != null) "Artwork linked and hosted automatically" else (error ?: "Artwork hosting failed"),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    private fun clearPendingArtworkSelection() {
        settings.edit()
            .remove(KEY_PENDING_ARTWORK_TARGET)
            .remove(KEY_PENDING_ARTWORK_ID)
            .apply()
    }

    private fun copyText(value: String, message: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Gecko Presence", value))
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    /** Local preview lookup is intentionally limited to files Gecko already imported.
     *  It never fetches arbitrary user-entered URLs or performs network I/O on the UI thread.
     */
    private fun loadArtworkPreview(target: ImageView, reference: String) {
        val key = reference.trim()
        val galleryId = app.geckopresence.host.core.DiscordArtworkPolicy.localId(key) ?: key
        if (target.tag == key && target.drawable != null) return
        target.tag = key
        target.setImageResource(android.R.drawable.ic_menu_gallery)
        if (key.isBlank()) return
        val artwork = ArtworkGalleryStore.list(this).firstOrNull {
            it.id == galleryId
        } ?: return
        val file = ArtworkGalleryStore.previewFile(this, artwork) ?: return
        artworkPreviewExecutor().execute {
            if (file.extension.equals("gif", ignoreCase = true) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val drawable = runCatching {
                    ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { decoder, info, _ ->
                        decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) / 480).coerceAtLeast(1))
                    }
                }.getOrNull()
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && target.tag == key && drawable != null) {
                        target.setImageDrawable(drawable)
                        (drawable as? Animatable)?.start()
                    }
                }
                return@execute
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 480 || bounds.outHeight / sample > 480) sample *= 2
            val bitmap = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
            })
            runOnUiThread {
                if (!isFinishing && !isDestroyed && target.tag == key && bitmap != null) {
                    target.setImageBitmap(bitmap)
                }
            }
        }
    }

    private fun runBackground(name: String, onFailure: (() -> Unit)? = null, block: () -> Unit) {
        Thread({
            try {
                block()
            } catch (error: Exception) {
                Log.e(TAG, "Background task failed ($name: ${error.javaClass.simpleName}): ${app.geckopresence.host.core.SensitiveDataRedactor.redact(error.message.orEmpty())}")
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    onFailure?.invoke()
                }
            }
        }, name).apply { isDaemon = true }.start()
    }

    private fun artworkPreviewExecutor(): java.util.concurrent.ExecutorService {
        return artworkPreviewExecutor ?: java.util.concurrent.Executors.newSingleThreadExecutor { task ->
            Thread(task, "gecko-artwork-preview").apply { isDaemon = true }
        }.also { artworkPreviewExecutor = it }
    }

    private fun buildSettings() {
        pageContent.addView(sectionTitle("Settings", "Privacy, access, account, and app controls"))
        pageContent.addView(text("Account & connection", 18, COLOR_TEXT, true), marginTop(12))
        buildDiscordCredentialSection()
        pageContent.addView(text("Artwork delivery", 18, COLOR_TEXT, true), marginTop(24))
        pageContent.addView(text("Optional hosting through your own Discord webhook", 13, COLOR_MUTED), marginTop(4))
        buildArtworkUploadSettings()

        pageContent.addView(text("Privacy & permissions", 18, COLOR_TEXT, true), marginTop(24))
        val privacy = card()
        privacy.addView(text("What Gecko shares", 16, COLOR_TEXT, true))
        if (BuildConfig.AUTOMATION_SOURCES_ENABLED) {
            addSwitch(privacy, "Share track / video titles", MediaSessionPresenceTracker.KEY_SHARE_MEDIA_TITLES, false) {
                updateSources(PresenceEngineService.ACTION_UPDATE_MEDIA_TRACKING)
            }
            privacy.addView(text("Disabled by default. When enabled, titles and artist names from active media sessions may appear in your Discord activity. Notification contents and browser page content are not collected.", 11, COLOR_MUTED), marginTop(6))
            privacy.addView(text("Browser mode stores only the hostname from the visible browser address field. It excludes known sensitive hosts and expires stale candidates.", 11, COLOR_MUTED), marginTop(10))
        } else {
            privacy.addView(text("Automated app, media, and browser detection are not included in this secure build. No Usage Access, Notification Listener, or Accessibility source is registered here.", 11, COLOR_MUTED), marginTop(8))
        }
        pageContent.addView(privacy, marginTop(8))

        val permissions = card()
        permissions.addView(text("Android access", 16, COLOR_TEXT, true))
        if (BuildConfig.AUTOMATION_SOURCES_ENABLED) {
            permissions.addView(text("Usage Access · ${if (UsageAppTracker.hasUsageAccess(this)) "Granted" else "Not granted"}", 13, COLOR_TEXT_SECONDARY), marginTop(10))
            permissions.addView(actionButton("USAGE ACCESS SETTINGS", false) { openSystemSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS) }, marginTop(6))
            permissions.addView(text("Notification Listener · ${if (MediaSessionPresenceTracker.hasNotificationAccess(this)) "Granted" else "Not granted"}", 13, COLOR_TEXT_SECONDARY), marginTop(12))
            permissions.addView(actionButton("NOTIFICATION ACCESS SETTINGS", false) { openSystemSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }, marginTop(6))
            permissions.addView(text("Browser Accessibility · ${accessibilityServiceStatus()}", 13, COLOR_TEXT_SECONDARY), marginTop(12))
            permissions.addView(actionButton("ACCESSIBILITY SETTINGS", false) { openSystemSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) }, marginTop(6))
        } else {
            permissions.addView(text("This secure build does not declare the elevated permissions required by automation sources.", 13, COLOR_MUTED), marginTop(8))
        }
        pageContent.addView(permissions, marginTop(12))

        pageContent.addView(text("Experimental", 18, COLOR_TEXT, true), marginTop(24))
        val experimental = card()
        experimental.addView(text("UNSUPPORTED DISCORD USER-SESSION AUTOMATION", 11, COLOR_MAGENTA, true, mono = true))
        experimental.addView(text("Discord may ignore or reject stacked activities. Enabling this sends all active local candidates in one unsupported normal-user Gateway update; oversized payloads fall back to the top-ranked activity.", 12, COLOR_MUTED), marginTop(8))
        addSwitch(experimental, "Enable Multi-Activity Mode", PresenceEngineService.KEY_MULTI_ACTIVITY_ENABLED, false) {
            sendBroadcast(
                Intent(PresenceEngineService.ACTION_REFRESH_PRESENCE).setPackage(packageName),
                PresenceEngineService.INTERNAL_BROADCAST_PERMISSION,
            )
        }
        pageContent.addView(experimental, marginTop(8))

        pageContent.addView(text("Diagnostics & tools", 18, COLOR_TEXT, true), marginTop(24))
        val diagnostics = card()
        diagnostics.addView(text("RUNTIME", 11, COLOR_ACCENT, true, mono = true))
        diagnostics.addView(text("Engine: ${runtime.getString(PresenceEngineService.KEY_ENGINE_STATE, "STOPPED")}\nDiscord Gateway: ${runtime.getString(PresenceEngineService.KEY_GATEWAY_STATE, "GATEWAY_DISCONNECTED")}\nApp source: ${runtime.getString(PresenceEngineService.KEY_APP_TRACKER_STATUS, "unknown")}\nMedia source: ${runtime.getString(PresenceEngineService.KEY_MEDIA_TRACKER_STATUS, "unknown")}\nApplication ID: ${BuildConfig.DISCORD_APP_ID}", 11, COLOR_TEXT, mono = true), marginTop(8))
        diagnostics.addView(actionButton("COPY REDACTED DIAGNOSTICS", false) { copyDiagnostics() }, marginTop(10))
        pageContent.addView(diagnostics, marginTop(12))

        val tools = card()
        tools.addView(text("MORE CONTROLS", 11, COLOR_ACCENT, true, mono = true))
        tools.addView(text("Source priorities and deep runtime diagnostics live here, away from the primary Turn On / Turn Off action.", 11, COLOR_MUTED), marginTop(6))
        if (BuildConfig.AUTOMATION_SOURCES_ENABLED) {
            tools.addView(actionButton("SOURCE AUTOMATION & PRIORITIES", false) { showPage(PAGE_AUTOMATION) }, marginTop(10))
        }
        tools.addView(actionButton("DEVELOPER CONSOLE", false) { showPage(PAGE_DEVELOPER) }, marginTop(8))
        pageContent.addView(tools, marginTop(12))
    }


    private fun buildDiscordCredentialSection() {
        val credentialCard = card()
        credentialCard.addView(text("Discord session", 17, COLOR_TEXT, true))
        val configured = runCatching { DiscordCredentialVault.hasCredential(this) }.getOrDefault(false)
        credentialCard.addView(
            text(
                if (configured) "Credential stored securely on this device" else "No Discord session stored",
                14, if (configured) COLOR_GREEN else COLOR_TEXT_SECONDARY, true,
            ),
            marginTop(8),
        )
        credentialCard.addView(
            text(
                "This is not OAuth2. Sign in to your own Discord account in an isolated WebView, then press Import; Gecko reads the session from Discord's page storage only on that press and stores it encrypted with Android Keystore. It is a full account bearer secret. After saving, return Home and press Turn On to start the engine and connect the Gateway together.",
                11, COLOR_MUTED,
            ),
            marginTop(8),
        )

        val isolationAvailable = DiscordWebViewIsolation.isAvailable()
        if (!isolationAvailable) {
            credentialCard.addView(
                text("SECURE SIGN-IN DISABLED: this Android runtime could not establish an isolated WebView data directory.", 11, COLOR_MUTED),
                marginTop(8),
            )
        }
        val loginButton = actionButton("IMPORT EXISTING DISCORD SESSION", true) {
            AlertDialog.Builder(this)
                .setTitle("Import your Discord session?")
                .setMessage("Sign in with your own account only. The imported session is a bearer credential with broad account access. Gecko stores it encrypted on this device and does not send it to a Gecko server. This is not OAuth2 and Gateway publishing uses an undocumented user-session connection. Continue only with your own account.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Continue") { _, _ ->
                    runCatching {
                        startActivityForResult(
                            Intent(this, DiscordLoginActivity::class.java),
                            REQUEST_DISCORD_SESSION_IMPORT,
                        )
                    }.onFailure {
                        Toast.makeText(this, "Could not open the Discord sign-in page", Toast.LENGTH_LONG).show()
                    }
                }
                .show()
        }
        loginButton.isEnabled = isolationAvailable
        loginButton.alpha = if (isolationAvailable) 1f else 0.45f
        credentialCard.addView(loginButton, marginTop(10))
        credentialCard.addView(actionButton("REMOVE STORED CREDENTIAL", false) {
            AlertDialog.Builder(this)
                .setTitle("Remove Discord credential?")
                .setMessage("The encrypted value and its Android Keystore key will be deleted from this device.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove") { _, _ ->
                    runCatching { DiscordCredentialVault.clear(this) }
                        .onSuccess { Toast.makeText(this, "Credential removed", Toast.LENGTH_SHORT).show() }
                        .onFailure { Toast.makeText(this, "Could not completely remove credential storage", Toast.LENGTH_LONG).show() }
                    showPage(PAGE_SETTINGS)
                }
                .show()
        }, marginTop(8))
        pageContent.addView(credentialCard)
    }

    private fun addSwitch(
        parent: LinearLayout,
        label: String,
        key: String,
        defaultValue: Boolean,
        onChanged: ((Boolean) -> Unit)? = null,
    ) {
        val control = Switch(this).apply {
            text = label
            textSize = 13f
            setTextColor(COLOR_TEXT)
            minHeight = dp(50)
            isChecked = settings.getBoolean(key, defaultValue)
            val listener = object : CompoundButton.OnCheckedChangeListener {
                override fun onCheckedChanged(button: CompoundButton, checked: Boolean) {
                    settings.edit().putBoolean(key, checked).apply()
                    try {
                        onChanged?.invoke(checked)
                    } catch (exception: Exception) {
                        Log.e(TAG, "Toggle failed: $key (${exception.javaClass.simpleName}): ${app.geckopresence.host.core.SensitiveDataRedactor.redact(exception.message.orEmpty())}")
                        settings.edit().putBoolean(key, !checked).apply()
                        button.setOnCheckedChangeListener(null)
                        button.isChecked = !checked
                        button.setOnCheckedChangeListener(this)
                        Toast.makeText(this@MainActivity, "Could not apply setting: ${exception.javaClass.simpleName}", Toast.LENGTH_LONG).show()
                    }
                }
            }
            setOnCheckedChangeListener(listener)
        }
        parent.addView(control, marginTop(8))
    }

    private fun optionSpinner(
        label: String,
        key: String,
        options: List<String>,
        defaultIndex: Int,
        onSelectionChanged: (Int) -> Unit = {},
    ): Spinner {
        val spinner = Spinner(this)
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, options).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        spinner.adapter = adapter
        val savedIndex = settings.getInt(key, defaultIndex).coerceIn(options.indices)
        spinner.setSelection(savedIndex, false)
        spinner.minimumHeight = dp(48)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                settings.edit().putInt(key, position).apply()
                onSelectionChanged(position)
            }
        }
        return spinner
    }

    private fun textField(
        label: String,
        key: String,
        fallback: String,
        maxLength: Int,
        keyboardInputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
    ): EditText {
        val field = EditText(this).apply {
            setText(settings.getString(key, fallback))
            setTextColor(COLOR_TEXT)
            setHintTextColor(COLOR_MUTED)
            hint = label
            textSize = 14f
            setSingleLine(true)
            inputType = keyboardInputType
            filters = arrayOf(android.text.InputFilter.LengthFilter(maxLength))
            minHeight = dp(48)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = inputBackground()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    settings.edit().putString(key, s?.toString().orEmpty()).apply()
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        return field
    }

    private fun showAppPicker() {
        if (!UsageAppTracker.hasUsageAccess(this)) {
            AlertDialog.Builder(this)
                .setTitle("Usage Access required")
                .setMessage("Android must grant Usage Access before Gecko Presence can detect selected foreground apps.")
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("OPEN SETTINGS") { _, _ -> openSystemSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS) }
                .show()
            return
        }
        val apps = UsageAppTracker.selectableApps(this)
        if (apps.isEmpty()) {
            Toast.makeText(this, "No eligible launchable applications found", Toast.LENGTH_SHORT).show()
            return
        }
        val selected = settings.getStringSet(AppPresencePolicy.KEY_TRACKED_PACKAGES, emptySet()).orEmpty().toMutableSet()
        val labels = apps.map { "${it.label}\n${it.packageName}" }.toTypedArray()
        val checked = BooleanArray(apps.size) { apps[it].packageName in selected }
        AlertDialog.Builder(this)
            .setTitle("Select applications")
            .setMultiChoiceItems(labels, checked) { _, index, isChecked ->
                val packageName = apps[index].packageName
                if (isChecked) selected.add(packageName) else selected.remove(packageName)
            }
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("SAVE") { _, _ ->
                settings.edit().putStringSet(AppPresencePolicy.KEY_TRACKED_PACKAGES, selected.toSet()).apply()
                updateSources(PresenceEngineService.ACTION_UPDATE_APP_TRACKING)
            }
            .show()
    }

    private fun showBrowserPicker() {
        val browsers = BrowserPackages.installed(this)
        if (browsers.isEmpty()) {
            Toast.makeText(this, "No supported browser package was found", Toast.LENGTH_SHORT).show()
            return
        }
        val selected = settings.getStringSet(BrowserAccessibilityService.KEY_BROWSER_PACKAGES, emptySet()).orEmpty().toMutableSet()
        val labels = browsers.map { it.second }.toTypedArray()
        val checked = BooleanArray(browsers.size) { browsers[it].first in selected }
        AlertDialog.Builder(this)
            .setTitle("Supported browsers")
            .setMultiChoiceItems(labels, checked) { _, index, isChecked ->
                val packageName = browsers[index].first
                if (isChecked) selected.add(packageName) else selected.remove(packageName)
            }
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("SAVE") { _, _ ->
                settings.edit().putStringSet(BrowserAccessibilityService.KEY_BROWSER_PACKAGES, selected.toSet()).apply()
                sendBroadcast(Intent(BrowserAccessibilityService.ACTION_RECONFIGURE).setPackage(packageName), PresenceEngineService.INTERNAL_BROADCAST_PERMISSION)
                if (settings.getBoolean(BrowserAccessibilityService.KEY_TRACK_BROWSER, false) &&
                    settings.getBoolean(PresenceEngineService.KEY_AUTO_SOURCES_ENABLED, true)) {
                    openSystemSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                }
                Toast.makeText(this, "Browser allowlist saved", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun captureAdvancedStudioDraft(): String {
        val keys = listOf(
            "studio_draft_type",
            "studio_draft_account_status_index",
            "studio_draft_stream_url",
            "studio_draft_large_image",
            "studio_draft_large_tooltip",
            "studio_draft_small_image",
            "studio_draft_small_tooltip",
            "studio_draft_button1_label",
            "studio_draft_button1_url",
            "studio_draft_button2_label",
            "studio_draft_button2_url",
            "studio_draft_start_timestamp",
            "studio_draft_end_timestamp",
            "studio_draft_timestamp_display_mode_index",
            "studio_draft_platform_index",
        )
        return org.json.JSONObject().apply {
            keys.forEach { key ->
                if (key.endsWith("_index") || key.endsWith("_type")) put(key, settings.getInt(key, 0))
                else put(key, settings.getString(key, "").orEmpty())
            }
        }.toString()
    }

    private fun studioDraftKeys(): List<String> = listOf(
        "studio_draft_name",
        "studio_draft_details",
        "studio_draft_state",
        "studio_draft_type",
        "studio_draft_account_status_index",
        "studio_draft_stream_url",
        "studio_draft_large_image",
        "studio_draft_large_tooltip",
        "studio_draft_small_image",
        "studio_draft_small_tooltip",
        "studio_draft_button1_label",
        "studio_draft_button1_url",
        "studio_draft_button2_label",
        "studio_draft_button2_url",
        "studio_draft_start_timestamp",
        "studio_draft_end_timestamp",
        "studio_draft_timestamp_display_mode_index",
        "studio_draft_platform_index",
    )

    private fun startNewStudioManualOverride() {
        ManualPresenceStore.setEditingId(this, null)
        val editor = settings.edit()
        studioDraftKeys().forEach(editor::remove)
        editor.putInt("studio_draft_platform_index", 8)
        editor.apply()
        showPage(PAGE_STUDIO)
    }

    private fun stageManualEntryInStudio(entry: ManualPresenceEntry) {
        val typeIndex = app.geckopresence.host.core.PresenceActivityType.entries
            .indexOf(entry.activityType).coerceAtLeast(0)
        val modeIndex = app.geckopresence.host.core.PresenceTimestampDisplayMode.entries
            .indexOf(entry.timestampDisplayMode).coerceAtLeast(0)
        val platformIndex = app.geckopresence.host.core.PresencePlatform.entries
            .indexOf(entry.platform ?: app.geckopresence.host.core.PresencePlatform.NONE).coerceAtLeast(0)
        val accountStatuses = listOf("online", "idle", "dnd", "invisible", "offline")
        val fallbackStatus = settings.getString(PresenceEngineService.KEY_PRESENCE_STATUS, "online") ?: "online"
        val accountStatusIndex = accountStatuses.indexOf(entry.accountStatus ?: fallbackStatus).takeIf { it >= 0 } ?: 0
        val advanced = org.json.JSONObject()
            .put("studio_draft_type", typeIndex)
            .put("studio_draft_account_status_index", accountStatusIndex)
            .put("studio_draft_stream_url", entry.streamUrl.orEmpty())
            .put("studio_draft_large_image", entry.largeImage?.image.orEmpty())
            .put("studio_draft_large_tooltip", entry.largeImage?.tooltip.orEmpty())
            .put("studio_draft_small_image", entry.smallImage?.image.orEmpty())
            .put("studio_draft_small_tooltip", entry.smallImage?.tooltip.orEmpty())
            .put("studio_draft_button1_label", entry.buttons.getOrNull(0)?.label.orEmpty())
            .put("studio_draft_button1_url", entry.buttons.getOrNull(0)?.url.orEmpty())
            .put("studio_draft_button2_label", entry.buttons.getOrNull(1)?.label.orEmpty())
            .put("studio_draft_button2_url", entry.buttons.getOrNull(1)?.url.orEmpty())
            .put("studio_draft_start_timestamp", entry.startTimestampSeconds.takeIf { it > 0L }?.toString().orEmpty())
            .put("studio_draft_end_timestamp", entry.endsAtEpochSeconds?.toString().orEmpty())
            .put("studio_draft_timestamp_display_mode_index", modeIndex)
            .put("studio_draft_platform_index", platformIndex)
        settings.edit()
            .putString(KEY_STUDIO_DRAFT_NAME, entry.name)
            .putString(KEY_STUDIO_DRAFT_DETAILS, entry.details)
            .putString(KEY_STUDIO_DRAFT_STATE, entry.state.orEmpty())
            .apply()
        applyAdvancedStudioDraft(advanced.toString())
        ManualPresenceStore.setEditingId(this, entry.id)
    }

    private fun stackPresetAsManualEntry(preset: PresencePreset) {
        val json = runCatching { org.json.JSONObject(preset.advancedFieldsJson) }.getOrNull()
            ?: org.json.JSONObject()
        val type = app.geckopresence.host.core.PresenceActivityType.entries
            .getOrElse(json.optInt("studio_draft_type", 0).coerceIn(0, 5)) {
                app.geckopresence.host.core.PresenceActivityType.PLAYING
            }
        val isCustomStatus = type == app.geckopresence.host.core.PresenceActivityType.CUSTOM_STATUS
        val currentName = if (isCustomStatus) "Custom Status" else preset.name.trim().take(80)
        val currentDetails = if (isCustomStatus) "" else preset.details.trim().take(120)
        val currentState = preset.state?.trim()?.take(120)?.takeIf(String::isNotEmpty)
        val startValue = json.optString("studio_draft_start_timestamp").trim().toLongOrNull()?.takeIf { it > 0L }
            ?: (System.currentTimeMillis() / 1_000L)
        val endValue = json.optString("studio_draft_end_timestamp").trim().toLongOrNull()?.takeIf { it > 0L }
        fun asset(imageKey: String, tooltipKey: String): app.geckopresence.host.core.PresenceAsset? {
            val reference = json.optString(imageKey).trim().takeIf(String::isNotEmpty) ?: return null
            return app.geckopresence.host.core.PresenceAsset(
                reference,
                json.optString(tooltipKey).trim().takeIf(String::isNotEmpty),
            )
        }
        val buttons = if (isCustomStatus) emptyList() else buildList {
            val label1 = json.optString("studio_draft_button1_label").trim()
            val url1 = json.optString("studio_draft_button1_url").trim()
            if (label1.isNotEmpty() || url1.isNotEmpty()) {
                add(app.geckopresence.host.core.PresenceButton(label1, url1))
            }
            val label2 = json.optString("studio_draft_button2_label").trim()
            val url2 = json.optString("studio_draft_button2_url").trim()
            if (label2.isNotEmpty() || url2.isNotEmpty()) {
                add(app.geckopresence.host.core.PresenceButton(label2, url2))
            }
        }
        val entry = ManualPresenceEntry(
            id = ManualPresenceStore.newId(),
            name = currentName,
            details = currentDetails,
            state = currentState,
            activityType = type,
            startTimestampSeconds = if (isCustomStatus) 0L else startValue,
            endsAtEpochSeconds = if (isCustomStatus) null else endValue,
            timestampDisplayMode = app.geckopresence.host.core.PresenceTimestampDisplayMode.entries
                .getOrElse(json.optInt("studio_draft_timestamp_display_mode_index", 0).coerceIn(0, 2)) {
                    app.geckopresence.host.core.PresenceTimestampDisplayMode.ELAPSED
                },
            platform = app.geckopresence.host.core.PresencePlatform.entries
                .getOrElse(json.optInt("studio_draft_platform_index", 8).coerceIn(0, 8)) {
                    app.geckopresence.host.core.PresencePlatform.NONE
                }.takeUnless { it == app.geckopresence.host.core.PresencePlatform.NONE },
            streamUrl = if (type == app.geckopresence.host.core.PresenceActivityType.STREAMING) {
                json.optString("studio_draft_stream_url").trim().takeIf(String::isNotEmpty)
            } else null,
            largeImage = if (isCustomStatus) null else asset("studio_draft_large_image", "studio_draft_large_tooltip"),
            smallImage = if (isCustomStatus) null else asset("studio_draft_small_image", "studio_draft_small_tooltip"),
            buttons = buttons,
        )
        val errors = PresenceActivityMapper.fromUpdate(entry.toPresenceUpdate()).validate()
        if (errors.isNotEmpty()) {
            Toast.makeText(this, errors.first(), Toast.LENGTH_LONG).show()
            return
        }
        if (!ManualPresenceStore.save(this, entry)) {
            Toast.makeText(this, "Could not save the stacked preset", Toast.LENGTH_LONG).show()
            return
        }
        if (runtime.getString(PresenceEngineService.KEY_ENGINE_STATE, PresenceEngineService.STATE_STOPPED) == PresenceEngineService.STATE_RUNNING) {
            startServiceAction(PresenceEngineService.ACTION_APPLY_MANUAL)
            Toast.makeText(this, "Preset stacked as a manual override", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Preset saved. Press TURN ON on Home to publish it.", Toast.LENGTH_LONG).show()
        }
    }

    private fun applyAdvancedStudioDraft(raw: String) {
        val json = runCatching { org.json.JSONObject(raw) }.getOrNull() ?: return
        val keys = listOf(
            "studio_draft_type",
            "studio_draft_account_status_index",
            "studio_draft_stream_url",
            "studio_draft_large_image",
            "studio_draft_large_tooltip",
            "studio_draft_small_image",
            "studio_draft_small_tooltip",
            "studio_draft_button1_label",
            "studio_draft_button1_url",
            "studio_draft_button2_label",
            "studio_draft_button2_url",
            "studio_draft_start_timestamp",
            "studio_draft_end_timestamp",
            "studio_draft_timestamp_display_mode_index",
            "studio_draft_platform_index",
        )
        val editor = settings.edit()
        keys.forEach { key ->
            if (!json.has(key)) return@forEach
            if (key.endsWith("_index") || key.endsWith("_type")) {
                val maxIndex = when (key) {
                    "studio_draft_timestamp_display_mode_index" -> 2
                    "studio_draft_platform_index" -> 8
                    else -> 5
                }
                editor.putInt(key, json.optInt(key, 0).coerceIn(0, maxIndex))
            } else {
                editor.putString(key, json.optString(key).take(512))
            }
        }
        editor.apply()
    }

    private fun showSavePresetDialog(name: String, details: String, state: String) {
        val label = EditText(this).apply {
            hint = "Preset name"
            setText(name.trim().take(48))
            setTextColor(COLOR_TEXT)
            setHintTextColor(COLOR_MUTED)
            minHeight = dp(48)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = inputBackground()
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(label)
        }
        AlertDialog.Builder(this)
            .setTitle("Save presence preset")
            .setView(container)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("SAVE") { _, _ ->
                val presetName = label.text.toString().trim()
                if (presetName.isBlank()) {
                    Toast.makeText(this, "Preset name is required", Toast.LENGTH_SHORT).show()
                } else {
                    PresencePresetStore.save(this, presetName, name, details, state, captureAdvancedStudioDraft())
                    Toast.makeText(this, "Preset saved locally", Toast.LENGTH_SHORT).show()
                    if (activePage == PAGE_LIBRARY) showPage(PAGE_LIBRARY)
                }
            }.show()
    }

    private fun copyDiagnostics() {
        val value = listOf(
            "Gecko Presence diagnostics",
            "engine=${runtime.getString(PresenceEngineService.KEY_ENGINE_STATE, "STOPPED")}",
            "gateway=${runtime.getString(PresenceEngineService.KEY_GATEWAY_STATE, "GATEWAY_DISCONNECTED")}",
            "appTracker=${runtime.getString(PresenceEngineService.KEY_APP_TRACKER_STATUS, "unknown")}",
            "mediaTracker=${runtime.getString(PresenceEngineService.KEY_MEDIA_TRACKER_STATUS, "unknown")}",
            "usageAccess=${UsageAppTracker.hasUsageAccess(this)}",
            "notificationAccess=${MediaSessionPresenceTracker.hasNotificationAccess(this)}",
            "browserAccessibility=${accessibilityServiceStatus()}",
            "applicationId=${BuildConfig.DISCORD_APP_ID}",
            "lastCheckpoint=${CrashDiagnostics.checkpointSummary(this)}",
            "crashSummary=${CrashDiagnostics.summary(this)}",
            "latestCrashReport=${CrashDiagnostics.latestReportText(this).orEmpty()}",
            "eventLog=${runtime.getString(PresenceEngineService.KEY_EVENT_LOG, "").orEmpty()}",
        ).joinToString("\n")
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Gecko Presence diagnostics", value))
        Toast.makeText(this, "Redacted diagnostics copied", Toast.LENGTH_SHORT).show()
    }

    private fun renderRuntimeStatus(intent: Intent) {
        val engine = intent.getStringExtra(PresenceEngineService.EXTRA_ENGINE_STATE)
            ?: runtime.getString(PresenceEngineService.KEY_ENGINE_STATE, PresenceEngineService.STATE_STOPPED).orEmpty()
        val gateway = intent.getStringExtra(PresenceEngineService.EXTRA_GATEWAY_STATE)
            ?: runtime.getString(PresenceEngineService.KEY_GATEWAY_STATE, DiscordGatewayPublisher.STATE_DISCONNECTED).orEmpty()
        val message = intent.getStringExtra(PresenceEngineService.EXTRA_STATUS_MESSAGE)
        val preview = intent.getStringExtra(PresenceEngineService.EXTRA_PRESENCE_PREVIEW)
            ?: runtime.getString(PresenceEngineService.KEY_PRESENCE_PREVIEW, "No active source").orEmpty()
        if (activePage == PAGE_DASHBOARD) {
            if (::engineStatus.isInitialized) engineStatus.text = engineSignalLabel(engine)
            if (::discordStatus.isInitialized) discordStatus.text = gatewaySignalLabel(gateway)
            if (::activitySignalStatus.isInitialized) activitySignalStatus.text = activitySignalLabel(preview)
            if (::statusMessage.isInitialized && !message.isNullOrBlank()) statusMessage.text = message
            if (::currentActivity.isInitialized) currentActivity.text = preview.ifBlank { "No active source" }
            if (::appSourceStatus.isInitialized) appSourceStatus.text = intent.getStringExtra(PresenceEngineService.EXTRA_APP_TRACKING_STATUS).orEmpty()
            if (::mediaSourceStatus.isInitialized) mediaSourceStatus.text = intent.getStringExtra(PresenceEngineService.EXTRA_MEDIA_TRACKING_STATUS).orEmpty()
            updateRuntimeToggle()
            updateRuntimeStatusColors(engine, gateway)
        }
        if (activePage == PAGE_DEVELOPER) renderDeveloperStatus(intent)
    }

    private fun renderDeveloperStatus(intent: Intent? = null) {
        if (::developerEngineStatus.isInitialized) {
            developerEngineStatus.text = "ENGINE · ${intent?.getStringExtra(PresenceEngineService.EXTRA_ENGINE_STATE) ?: runtime.getString(PresenceEngineService.KEY_ENGINE_STATE, "STOPPED").orEmpty()}"
            developerRpcStatus.text = "GATEWAY · ${intent?.getStringExtra(PresenceEngineService.EXTRA_GATEWAY_STATE) ?: runtime.getString(PresenceEngineService.KEY_GATEWAY_STATE, "GATEWAY_DISCONNECTED").orEmpty()}"
            developerMessage.text = intent?.getStringExtra(PresenceEngineService.EXTRA_STATUS_MESSAGE)
                ?: runtime.getString(PresenceEngineService.KEY_STATUS_MESSAGE, "No status").orEmpty()
            developerActivity.text = intent?.getStringExtra(PresenceEngineService.EXTRA_PRESENCE_PREVIEW)
                ?: runtime.getString(PresenceEngineService.KEY_PRESENCE_PREVIEW, "No active source").orEmpty()
            developerEventLog.text = runtime.getString(PresenceEngineService.KEY_EVENT_LOG, "No events recorded").orEmpty().ifBlank { "No events recorded" }
            if (::developerCrashStatus.isInitialized) developerCrashStatus.text = CrashDiagnostics.summary(this)
        }
    }

    private fun renderDashboardStatus() {
        val engine = runtime.getString(PresenceEngineService.KEY_ENGINE_STATE, PresenceEngineService.STATE_STOPPED).orEmpty()
        val gateway = runtime.getString(PresenceEngineService.KEY_GATEWAY_STATE, DiscordGatewayPublisher.STATE_DISCONNECTED).orEmpty()
        val preview = runtime.getString(PresenceEngineService.KEY_PRESENCE_PREVIEW, "No active source").orEmpty()
        engineStatus.text = engineSignalLabel(engine)
        discordStatus.text = gatewaySignalLabel(gateway)
        activitySignalStatus.text = activitySignalLabel(preview)
        statusMessage.text = runtime.getString(PresenceEngineService.KEY_STATUS_MESSAGE, "Turn on Gecko to start detection and connect Discord.").orEmpty()
        currentActivity.text = preview
        appSourceStatus.text = runtime.getString(PresenceEngineService.KEY_APP_TRACKER_STATUS, "App detector not started").orEmpty()
        mediaSourceStatus.text = runtime.getString(PresenceEngineService.KEY_MEDIA_TRACKER_STATUS, "Media detector not started").orEmpty()
        updateRuntimeToggle()
        updateRuntimeStatusColors(engine, gateway)
    }

    private fun engineSignalLabel(state: String): String = when (state) {
        PresenceEngineService.STATE_RUNNING -> "Running"
        PresenceEngineService.STATE_STARTING -> "Starting"
        PresenceEngineService.STATE_ERROR -> "Error"
        PresenceEngineService.STATE_STOPPED -> "Off"
        else -> "Unknown"
    }

    private fun updateRuntimeStatusColors(engine: String?, gateway: String?) {
        if (::engineStatus.isInitialized) engineStatus.setTextColor(
            when (engine) {
                PresenceEngineService.STATE_RUNNING -> COLOR_GREEN
                PresenceEngineService.STATE_ERROR -> COLOR_MAGENTA
                else -> COLOR_MUTED
            },
        )
        if (::activitySignalStatus.isInitialized) activitySignalStatus.setTextColor(
            if (activitySignalStatus.text == "Selected") COLOR_ACCENT else COLOR_MUTED,
        )
        if (::discordStatus.isInitialized) discordStatus.setTextColor(
            when {
                gateway == DiscordGatewayPublisher.STATE_CONNECTED -> COLOR_CYAN
                gateway == DiscordGatewayPublisher.STATE_ERROR -> COLOR_MAGENTA
                gateway.orEmpty().contains("CONNECTING") || gateway.orEmpty().contains("IDENTIFY") || gateway.orEmpty().contains("RECONNECT") -> COLOR_CYAN
                else -> COLOR_MUTED
            },
        )
    }

    private fun runtimeIsOn(): Boolean = RuntimeTogglePolicy.isOn(
        runtime.getString(PresenceEngineService.KEY_ENGINE_STATE, PresenceEngineService.STATE_STOPPED),
    )

    private fun runtimeToggleLabel(): String = if (runtimeIsOn()) "TURN OFF" else "TURN ON"

    private fun updateRuntimeToggle() {
        val on = runtimeIsOn()
        runtimeToggleButton?.apply {
            text = if (on) "TURN OFF" else "TURN ON"
            background = interactiveBackground(if (on) COLOR_MAGENTA else COLOR_ACCENT, if (on) COLOR_MAGENTA else COLOR_ACCENT)
            setTextColor(COLOR_BACKGROUND)
        }
    }

    private fun toggleRuntime() {
        if (runtimeIsOn()) {
            stopService(Intent(this, PresenceEngineService::class.java))
            Toast.makeText(this, "Turning Gecko off…", Toast.LENGTH_SHORT).show()
            return
        }
        if (!DiscordCredentialVault.hasCredential(this)) {
            AlertDialog.Builder(this)
                .setTitle("Discord connection is not configured")
                .setMessage("Sign in from Settings first. Turn On will then start the local engine and connect the Discord Gateway together.")
                .setNegativeButton("NOT NOW", null)
                .setPositiveButton("OPEN SETTINGS") { _, _ -> showPage(PAGE_SETTINGS) }
                .show()
            return
        }
        requestNotificationPermissionIfNeeded()
        startServiceAction(PresenceEngineService.ACTION_TURN_ON)
    }

    private fun accessibilityServiceStatus(): String {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val component = android.content.ComponentName(this, BrowserAccessibilityService::class.java).flattenToString()
        return if (enabled.split(':').any { it.equals(component, ignoreCase = true) }) "Enabled" else "Not enabled"
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }
    }

    private fun updateSources(action: String) {
        if (!settings.getBoolean(PresenceEngineService.KEY_AUTO_SOURCES_ENABLED, true)) return
        if (runtime.getString(PresenceEngineService.KEY_ENGINE_STATE, PresenceEngineService.STATE_STOPPED) != PresenceEngineService.STATE_RUNNING) return
        startServiceAction(action)
    }

    private fun startServiceAction(action: String): Boolean {
        val intent = Intent(this, PresenceEngineService::class.java).setAction(action)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
            true
        } catch (exception: RuntimeException) {
            Log.e(TAG, "Could not dispatch service action: $action (${exception.javaClass.simpleName}): ${app.geckopresence.host.core.SensitiveDataRedactor.redact(exception.message.orEmpty())}")
            Toast.makeText(this, "Service action failed: ${exception.javaClass.simpleName}", Toast.LENGTH_LONG).show()
            false
        }
    }

    private fun openSystemSettings(action: String) {
        runCatching { startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Toast.makeText(this, "Android settings page is unavailable on this device", Toast.LENGTH_SHORT).show() }
    }

    private fun addSignalNode(parent: LinearLayout, label: String, status: TextView) {
        val node = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        node.addView(text(label, 10, COLOR_MUTED, true, mono = true))
        node.addView(status, marginTop(4))
        parent.addView(node, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun activitySignalLabel(preview: String): String =
        if (preview.isBlank() || preview.equals("No active source", ignoreCase = true)) "No activity" else "Selected"

    private fun gatewaySignalLabel(state: String): String = when {
        state == DiscordGatewayPublisher.STATE_CONNECTED -> "Connected"
        state == DiscordGatewayPublisher.STATE_ERROR -> "Error"
        state.contains("CONNECTING", ignoreCase = true) || state.contains("IDENTIFY", ignoreCase = true) -> "Connecting"
        state.contains("RECONNECT", ignoreCase = true) || state.contains("RESUM", ignoreCase = true) -> "Reconnecting"
        else -> "Disconnected"
    }

    private fun sectionTitle(title: String, subtitle: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(text(title, 24, COLOR_TEXT, true).apply {
            letterSpacing = -0.015f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isAccessibilityHeading = true
        })
        addView(text(subtitle, 14, COLOR_MUTED), marginTop(6))
        setPadding(0, 0, 0, dp(4))
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = surfaceBackground(COLOR_PANEL, 18f)
        elevation = dp(1).toFloat()
    }

    private fun text(
        value: String,
        sizeSp: Int,
        color: Int,
        bold: Boolean = false,
        mono: Boolean = false,
    ): TextView = TextView(this).apply {
        text = value
        textSize = sizeSp.coerceAtLeast(if (mono) 11 else 12).toFloat()
        setTextColor(color)
        typeface = when {
            mono && bold -> Typeface.create("monospace", Typeface.BOLD)
            mono -> Typeface.MONOSPACE
            bold -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
            else -> Typeface.create("sans-serif", Typeface.NORMAL)
        }
        setLineSpacing(dp(3).toFloat(), 1.04f)
    }

    private fun actionButton(label: String, primary: Boolean, action: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 13f
        isAllCaps = false
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(COLOR_MUTED, if (primary) COLOR_BACKGROUND else COLOR_TEXT),
        ))
        minHeight = dp(48)
        setPadding(dp(16), dp(8), dp(16), dp(8))
        background = interactiveBackground(
            fill = if (primary) COLOR_ACCENT else COLOR_PANEL_RAISED,
            focus = if (primary) COLOR_ACCENT else COLOR_TEXT_SECONDARY,
        )
        setOnClickListener { action() }
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(COLOR_DIVIDER)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
    }

    private fun solid(color: Int): GradientDrawable = GradientDrawable().apply { setColor(color); cornerRadius = 0f }

    private fun outline(stroke: Int, fill: Int = COLOR_PANEL_RAISED): GradientDrawable = GradientDrawable().apply {
        setColor(fill)
        setStroke(dp(1), stroke)
        cornerRadius = dp(14).toFloat()
    }

    private fun surfaceBackground(fill: Int, radiusDp: Float): GradientDrawable = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radiusDp.toInt()).toFloat()
    }

    private fun inputBackground(): Drawable = StateListDrawable().apply {
        addState(intArrayOf(-android.R.attr.state_enabled), outline(COLOR_LINE, COLOR_PANEL))
        addState(intArrayOf(android.R.attr.state_focused), outline(COLOR_ACCENT).apply { setStroke(dp(2), COLOR_ACCENT) })
        addState(intArrayOf(), outline(COLOR_LINE))
    }

    private fun interactiveBackground(fill: Int, focus: Int): Drawable {
        val normal = surfaceBackground(fill, 18f)
        val focused = surfaceBackground(fill, 18f).apply { setStroke(dp(2), focus) }
        val disabled = surfaceBackground(COLOR_PANEL, 18f)
        val states = StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled), disabled)
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(), normal)
        }
        val mask = surfaceBackground(Color.WHITE, 18f)
        return RippleDrawable(ColorStateList.valueOf(Color.argb(42, 255, 255, 255)), states, mask)
    }

    private fun marginTop(value: Int): LinearLayout.LayoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { topMargin = dp(value) }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val PAGE_DASHBOARD = "Dashboard"
        private const val PAGE_SOURCES = "Sources"
        private const val PAGE_STUDIO = "Studio"
        private const val PAGE_AUTOMATION = "Automation"
        private const val PAGE_LIBRARY = "Library"
        private const val PAGE_SETTINGS = "Settings"
        private const val PAGE_DEVELOPER = "Developer"
        private const val PREFS_SETTINGS = "gpb_settings"
        private const val PREFS_RUNTIME = "gpb_runtime"
        private const val KEY_STUDIO_DRAFT_NAME = "studio_draft_name"
        private const val KEY_STUDIO_DRAFT_DETAILS = "studio_draft_details"
        private const val KEY_STUDIO_DRAFT_STATE = "studio_draft_state"
        private const val KEY_STUDIO_DRAFT_LARGE_IMAGE = "studio_draft_large_image"
        private const val KEY_STUDIO_DRAFT_SMALL_IMAGE = "studio_draft_small_image"
        private const val KEY_PENDING_ARTWORK_TARGET = "pending_artwork_target"
        private const val KEY_PENDING_ARTWORK_ID = "pending_artwork_id"
        private const val KEY_STUDIO_PROFILE_PACKAGE = "studio_app_profile_package"
        private const val REQUEST_NOTIFICATIONS = 4401
        private const val REQUEST_EXPORT_CRASH_BUNDLE = 4402
        private const val REQUEST_DISCORD_SESSION_IMPORT = 4403
        private const val REQUEST_ARTWORK_PICKER = 4404
        private const val STUDIO_SYNC_DEBOUNCE_MS = 700L
        private const val TAG = "GeckoPresenceUI"

    }
}
