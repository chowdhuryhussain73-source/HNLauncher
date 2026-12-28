package com.hnlauncher.tv.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.hnlauncher.tv.R
import com.hnlauncher.tv.data.AppRepository
import com.hnlauncher.tv.data.SystemInfoHelper
import com.hnlauncher.tv.model.AppEntry
import com.hnlauncher.tv.model.SystemAction
import com.hnlauncher.tv.model.SystemActionType
import com.hnlauncher.tv.receiver.PackageChangeReceiver
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

class MainActivity : Activity() {

    private enum class Tab { HOME, APPS, SETTINGS }

    private lateinit var appRepo: AppRepository
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    // Tiny low-memory backdrop cache (RGB_565, 160x90 ~= 28KB each -> <250KB total RAM)
    private val backdropCache = object : LruCache<String, Bitmap>(8) {}

    private var activeTab: Tab = Tab.HOME
    private var allApps: List<AppEntry> = emptyList()
    private var lastFocusedPackage: String? = null
    private var lastAnalogMoveMs: Long = 0L

    private lateinit var rootFrame: FrameLayout
    private lateinit var backdropImage: ImageView
    private lateinit var shellLayout: LinearLayout
    private lateinit var tabHomeBtn: TextView
    private lateinit var tabAppsBtn: TextView
    private lateinit var tabSettingsBtn: TextView
    private lateinit var batteryBadgeView: TextView
    private lateinit var clockView: TextView
    private lateinit var bottomBatteryView: TextView
    private lateinit var contentFrame: FrameLayout
    private lateinit var controllerHintView: TextView

    // Dynamic PS5-style selected app details on Home tab
    private var selectedTitleView: TextView? = null
    private var cardAppPkgView: TextView? = null
    private var cardAppTypeView: TextView? = null
    private var cardRamValueView: TextView? = null
    private var cardRamBarFill: View? = null
    private var cardStorageValueView: TextView? = null
    private var firstContentFocusView: View? = null

    private var dynamicReceiverRegistered = false
    private val packageReceiver = PackageChangeReceiver()

    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    private val statusRunnable = object : Runnable {
        override fun run() {
            updateHeaderStatus()
            mainHandler.postDelayed(this, 30_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appRepo = AppRepository(applicationContext)

        buildShellUi()
        setContentView(rootFrame)

        PackageChangeReceiver.onPackagesChanged = {
            mainHandler.post { reloadAppsAsync(preserveFocus = true) }
        }
        registerDynamicPackageReceiver()
        reloadAppsAsync(preserveFocus = false)
    }

    override fun onResume() {
        super.onResume()
        updateHeaderStatus()
        mainHandler.removeCallbacks(statusRunnable)
        mainHandler.postDelayed(statusRunnable, 30_000L)
        reloadAppsAsync(preserveFocus = true)
    }

    override fun onPause() {
        mainHandler.removeCallbacks(statusRunnable)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        switchTab(Tab.HOME, focusContent = true)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(statusRunnable)
        PackageChangeReceiver.onPackagesChanged = null
        unregisterDynamicPackageReceiver()
        backdropCache.evictAll()
        ioExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun registerDynamicPackageReceiver() {
        if (dynamicReceiverRegistered) return
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            }
            registerReceiver(packageReceiver, filter)
            dynamicReceiverRegistered = true
        } catch (_: Throwable) {
        }
    }

    private fun unregisterDynamicPackageReceiver() {
        if (!dynamicReceiverRegistered) return
        try {
            unregisterReceiver(packageReceiver)
        } catch (_: Throwable) {
        }
        dynamicReceiverRegistered = false
    }

    private fun buildShellUi() {
        rootFrame = FrameLayout(this).apply {
            setBackgroundResource(R.drawable.bg_console)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Layer 1: Dynamic selected app/game full-screen backdrop (soft, low-memory)
        backdropImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0f
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        rootFrame.addView(backdropImage)

        // Layer 2: Neutral dark vignette scrim (NO blue/cyan wash — keeps selected app image true-to-color)
        val scrimOverlay = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#33000000"),
                    Color.parseColor("#66000000"),
                    Color.parseColor("#CC000000")
                )
            )
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        rootFrame.addView(scrimOverlay)

        // Layer 3: Foreground Console Shell
        val hPad = TileFactory.dp(this, 34)
        val vPad = TileFactory.dp(this, 18)
        shellLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(hPad, vPad, hPad, TileFactory.dp(this@MainActivity, 14))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Top Bar (matches PS5 layout: L1 | Brand & Tabs | R1 ... Battery % + Clock)
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                TileFactory.dp(this@MainActivity, 48)
            ).apply {
                bottomMargin = TileFactory.dp(this@MainActivity, 14)
            }
        }

        val l1Hint = createShoulderHint("L1")
        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = TileFactory.dp(this@MainActivity, 10)
                rightMargin = TileFactory.dp(this@MainActivity, 22)
            }
        }

        val hnBadge = TextView(this).apply {
            text = "HN"
            setTextColor(Color.parseColor("#041026"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = TileFactory.dp(this@MainActivity, 8).toFloat()
                setColor(TileFactory.COLOR_CYAN)
            }
            layoutParams = LinearLayout.LayoutParams(
                TileFactory.dp(this@MainActivity, 34),
                TileFactory.dp(this@MainActivity, 28)
            ).apply {
                rightMargin = TileFactory.dp(this@MainActivity, 8)
            }
        }

        val brandText = TextView(this).apply {
            text = "HN Launcher"
            setTextColor(TileFactory.COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        brandRow.addView(hnBadge)
        brandRow.addView(brandText)

        tabHomeBtn = createNavTab("Home", Tab.HOME)
        tabAppsBtn = createNavTab("Apps", Tab.APPS)
        tabSettingsBtn = createNavTab("Settings", Tab.SETTINGS)
        val r1Hint = createShoulderHint("R1")

        val tabsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        tabsRow.addView(tabHomeBtn)
        tabsRow.addView(tabAppsBtn)
        tabsRow.addView(tabSettingsBtn)
        tabsRow.addView(r1Hint)

        // Right Status: Battery / Charging % + Clock
        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        batteryBadgeView = TextView(this).apply {
            setTextColor(TileFactory.COLOR_CYAN)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(
                TileFactory.dp(this@MainActivity, 10),
                TileFactory.dp(this@MainActivity, 4),
                TileFactory.dp(this@MainActivity, 10),
                TileFactory.dp(this@MainActivity, 4)
            )
            background = GradientDrawable().apply {
                cornerRadius = TileFactory.dp(this@MainActivity, 14).toFloat()
                setColor(Color.parseColor("#B80A234E"))
                setStroke(TileFactory.dp(this@MainActivity, 1), Color.parseColor("#6600E5FF"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                rightMargin = TileFactory.dp(this@MainActivity, 16)
            }
        }

        clockView = TextView(this).apply {
            setTextColor(TileFactory.COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

        statusRow.addView(batteryBadgeView)
        statusRow.addView(clockView)

        topBar.addView(l1Hint)
        topBar.addView(brandRow)
        topBar.addView(tabsRow)
        topBar.addView(statusRow)

        // Content container
        contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        // Bottom Console Hint Bar (matches PS5 bottom bar)
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = TileFactory.dp(this@MainActivity, 10)
            }
        }

        controllerHintView = TextView(this).apply {
            text = "⊗ OK / A: Launch     ≡ Hold OK / Menu: Options     L1 / R1: Tabs     ○ Back: Home"
            setTextColor(Color.parseColor("#99B8DC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        bottomBatteryView = TextView(this).apply {
            setTextColor(TileFactory.COLOR_CYAN_BRIGHT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

        bottomBar.addView(controllerHintView)
        bottomBar.addView(bottomBatteryView)

        shellLayout.addView(topBar)
        shellLayout.addView(contentFrame)
        shellLayout.addView(bottomBar)
        rootFrame.addView(shellLayout)

        updateHeaderStatus()
        updateTabStyles()
    }

    private fun createShoulderHint(label: String): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.parseColor("#9FC3EB"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(
                TileFactory.dp(this@MainActivity, 6),
                TileFactory.dp(this@MainActivity, 2),
                TileFactory.dp(this@MainActivity, 6),
                TileFactory.dp(this@MainActivity, 2)
            )
            background = GradientDrawable().apply {
                cornerRadius = TileFactory.dp(this@MainActivity, 5).toFloat()
                setColor(Color.parseColor("#800B224C"))
                setStroke(TileFactory.dp(this@MainActivity, 1), Color.parseColor("#4400E5FF"))
            }
        }
    }

    private fun createNavTab(label: String, tab: Tab): TextView {
        return TextView(this).apply {
            id = View.generateViewId()
            text = label
            isFocusable = true
            isFocusableInTouchMode = false
            isClickable = true
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setPadding(
                TileFactory.dp(this@MainActivity, 18),
                TileFactory.dp(this@MainActivity, 7),
                TileFactory.dp(this@MainActivity, 18),
                TileFactory.dp(this@MainActivity, 7)
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                rightMargin = TileFactory.dp(this@MainActivity, 8)
            }

            setOnFocusChangeListener { _, hasFocus ->
                updateTabStyles()
                if (hasFocus && activeTab != tab) {
                    switchTab(tab, focusContent = false)
                }
            }
            setOnClickListener {
                switchTab(tab, focusContent = true)
            }
        }
    }

    private fun updateTabStyles() {
        val pairs = listOf(tabHomeBtn to Tab.HOME, tabAppsBtn to Tab.APPS, tabSettingsBtn to Tab.SETTINGS)
        for ((btn, tab) in pairs) {
            val selected = activeTab == tab
            val focused = btn.hasFocus()
            btn.background = TileFactory.makeTabBackground(this, selected, focused)
            btn.setTextColor(
                when {
                    focused -> Color.parseColor("#041026")
                    selected -> TileFactory.COLOR_CYAN_BRIGHT
                    else -> Color.parseColor("#99B8DC")
                }
            )
        }
    }

    private fun updateHeaderStatus() {
        clockView.text = timeFormat.format(Date())
        val battery = SystemInfoHelper.readBattery(this)
        val label = SystemInfoHelper.formatBatteryLabel(battery)
        batteryBadgeView.text = label
        bottomBatteryView.text = "🎮 $label"
        val tint = if (battery.hasBattery && battery.percent <= 20 && !battery.isCharging) {
            Color.parseColor("#FF6B6B")
        } else {
            TileFactory.COLOR_CYAN
        }
        batteryBadgeView.setTextColor(tint)
    }

    private fun updateBackdropForApp(app: AppEntry?) {
        if (app == null) {
            backdropImage.animate().alpha(0f).setDuration(180L).start()
            return
        }
        val key = app.packageName
        val cached = backdropCache.get(key)
        if (cached != null) {
            backdropImage.setImageBitmap(cached)
            backdropImage.animate().alpha(0.78f).setDuration(220L).start()
            return
        }

        val sourceDrawable = app.banner ?: app.icon ?: run {
            backdropImage.animate().alpha(0f).setDuration(180L).start()
            return
        }

        ioExecutor.execute {
            val bmp = try {
                val w = 320
                val h = 180
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
                val canvas = Canvas(b)
                canvas.drawColor(Color.parseColor("#0A0A0C"))
                val prevBounds = sourceDrawable.copyBounds()
                if (app.banner != null) {
                    sourceDrawable.setBounds(0, 0, w, h)
                } else {
                    val size = 220
                    val left = (w - size) / 2
                    val top = (h - size) / 2
                    sourceDrawable.setBounds(left, top, left + size, top + size)
                }
                sourceDrawable.draw(canvas)
                sourceDrawable.bounds = prevBounds
                b
            } catch (_: Throwable) {
                null
            }

            if (bmp != null) {
                backdropCache.put(key, bmp)
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    if (lastFocusedPackage == key && activeTab == Tab.HOME) {
                        backdropImage.setImageBitmap(bmp)
                        backdropImage.animate().alpha(0.78f).setDuration(220L).start()
                    }
                }
            }
        }
    }

    private fun reloadAppsAsync(preserveFocus: Boolean) {
        ioExecutor.execute {
            val loaded = appRepo.refreshApps()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                allApps = loaded
                if (lastFocusedPackage != null && allApps.none { it.packageName == lastFocusedPackage }) {
                    lastFocusedPackage = null
                }
                renderActiveTab(focusContent = !preserveFocus || currentFocus == null)
            }
        }
    }

    private fun switchTab(tab: Tab, focusContent: Boolean) {
        if (activeTab == tab && contentFrame.childCount > 0) {
            if (focusContent) firstContentFocusView?.requestFocus()
            return
        }
        activeTab = tab
        updateTabStyles()
        if (tab != Tab.HOME) {
            backdropImage.animate().alpha(0.18f).setDuration(180L).start()
        }
        renderActiveTab(focusContent)
    }

    private fun renderActiveTab(focusContent: Boolean) {
        contentFrame.removeAllViews()
        selectedTitleView = null
        cardAppPkgView = null
        cardAppTypeView = null
        cardRamValueView = null
        cardRamBarFill = null
        cardStorageValueView = null
        firstContentFocusView = null

        val view = when (activeTab) {
            Tab.HOME -> buildHomeView()
            Tab.APPS -> buildAppsLibraryView()
            Tab.SETTINGS -> buildSettingsView()
        }
        contentFrame.addView(view)

        if (focusContent) {
            contentFrame.post {
                if (firstContentFocusView?.requestFocus() != true) {
                    tabHomeBtn.requestFocus()
                }
            }
        }
    }

    private fun buildHomeView(): View {
        val dm = resources.displayMetrics
        val availableWidth = dm.widthPixels - TileFactory.dp(this, 68)
        val tileSize = (availableWidth / 6.0f).toInt()
            .coerceIn(TileFactory.dp(this, 118), TileFactory.dp(this, 168))

        val homeScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            isSmoothScrollingEnabled = true
            descendantFocusability = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // Open scenic spacer so the dynamic selected app/game backdrop shines through
        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply {
                minimumHeight = TileFactory.dp(this@MainActivity, 48)
            }
        }
        col.addView(spacer)

        // Horizontal PS5-style Game / App Tile Row (smooth touch + D-pad/controller scroll)
        val featuredApps = appRepo.getFeaturedMainApps(allApps)
        val featuredPkgs = featuredApps.map { it.packageName }.toSet()
        val rowApps = featuredApps + allApps.filter { it.packageName !in featuredPkgs }

        val rowScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isSmoothScrollingEnabled = true
            isFocusable = false
            isFillViewport = false
            clipToPadding = false
            descendantFocusability = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
            setPadding(
                TileFactory.dp(this@MainActivity, 4),
                TileFactory.dp(this@MainActivity, 10),
                TileFactory.dp(this@MainActivity, 24),
                TileFactory.dp(this@MainActivity, 10)
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }

        if (rowApps.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "No launchable apps detected yet. Install an APK to see it appear automatically."
                setTextColor(TileFactory.COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            }
            row.addView(emptyTv)
        } else {
            rowApps.forEachIndexed { idx, app ->
                lateinit var tileRef: FrameLayout
                tileRef = TileFactory.createAppTile(
                    context = this,
                    app = app,
                    widthPx = tileSize,
                    heightPx = tileSize,
                    iconSizeDp = 58,
                    isLarge = true,
                    onFocused = {
                        lastFocusedPackage = app.packageName
                        updateSelectedAppPanel(app)
                        updateBackdropForApp(app)
                        rowScroll.post {
                            val targetX = (tileRef.left - TileFactory.dp(this@MainActivity, 40)).coerceAtLeast(0)
                            rowScroll.smoothScrollTo(targetX, 0)
                        }
                    },
                    onClick = { launchApp(app) },
                    onLongClick = { showAppOptionsDialog(app) }
                )
                tileRef.nextFocusUpId = tabHomeBtn.id
                row.addView(tileRef)
                if (idx == 0 && firstContentFocusView == null) {
                    firstContentFocusView = tileRef
                }
                if (app.packageName == lastFocusedPackage) {
                    firstContentFocusView = tileRef
                }
            }
        }

        // All Apps jump tile at the end of the horizontal row
        lateinit var allAppsTileRef: FrameLayout
        allAppsTileRef = TileFactory.createActionTile(
            context = this,
            title = "All Apps",
            subtitle = "${allApps.size} installed",
            glyph = "⊞",
            widthPx = TileFactory.dp(this, 190),
            heightPx = tileSize,
            onFocused = {
                selectedTitleView?.text = "Application Library"
                cardAppPkgView?.text = "${allApps.size} Apps"
                cardAppTypeView?.text = "Sorted A–Z"
                updateBackdropForApp(null)
                rowScroll.post {
                    val targetX = (allAppsTileRef.left - TileFactory.dp(this@MainActivity, 40)).coerceAtLeast(0)
                    rowScroll.smoothScrollTo(targetX, 0)
                }
            },
            onClick = { switchTab(Tab.APPS, focusContent = true) }
        )
        allAppsTileRef.nextFocusUpId = tabHomeBtn.id
        row.addView(allAppsTileRef)
        if (firstContentFocusView == null) firstContentFocusView = allAppsTileRef

        rowScroll.addView(row)
        col.addView(rowScroll)

        // Large selected App/Game Title (exact position from PS5 reference!)
        selectedTitleView = TextView(this).apply {
            text = rowApps.firstOrNull()?.label ?: "HN Launcher"
            setTextColor(TileFactory.COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = TileFactory.dp(this@MainActivity, 8)
                bottomMargin = TileFactory.dp(this@MainActivity, 14)
                leftMargin = TileFactory.dp(this@MainActivity, 4)
            }
        }
        col.addView(selectedTitleView)

        // 3 Translucent Midnight Blue Info Cards (exact match to PS5 reference bottom row!)
        val summary = SystemInfoHelper.read(this)
        val ramUsedPct = if (summary.totalRamMb > 0) {
            (((summary.totalRamMb - summary.freeRamMb) * 100L) / summary.totalRamMb).toInt().coerceIn(0, 100)
        } else 0
        val freeGb = String.format(Locale.US, "%.1f", summary.freeStorageGb)
        val totalGb = String.format(Locale.US, "%.1f", summary.totalStorageGb)

        val cardsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                TileFactory.dp(this@MainActivity, 118)
            )
        }

        // Card 1: Selected App Details
        val card1 = createInfoCard(marginRightDp = 14)
        card1.addView(createCardHeader("◈  Selected App"))
        cardAppTypeView = createCardPrimaryText("Android TV / App")
        cardAppPkgView = createCardSubText("Select a tile to inspect")
        card1.addView(cardAppTypeView)
        card1.addView(cardAppPkgView)

        // Card 2: Memory & Performance (with Electric Cyan progress bar like PS5 trophies bar!)
        val card2 = createInfoCard(marginRightDp = 14)
        card2.addView(createCardHeader("⚡  Memory Status"))
        cardRamValueView = createCardPrimaryText("${summary.freeRamMb} MB free  /  ${summary.totalRamMb} MB")
        val barTrack = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = TileFactory.dp(this@MainActivity, 4).toFloat()
                setColor(Color.parseColor("#2600E5FF"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                TileFactory.dp(this@MainActivity, 7)
            ).apply {
                topMargin = TileFactory.dp(this@MainActivity, 10)
            }
        }
        cardRamBarFill = View(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = TileFactory.dp(this@MainActivity, 4).toFloat()
                setColor(TileFactory.COLOR_CYAN)
            }
            layoutParams = FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        barTrack.addView(cardRamBarFill)
        barTrack.post {
            val fillW = (barTrack.width * ramUsedPct) / 100
            cardRamBarFill?.layoutParams = FrameLayout.LayoutParams(fillW, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        card2.addView(cardRamValueView)
        card2.addView(barTrack)

        // Card 3: Storage & System
        val card3 = createInfoCard(marginRightDp = 0)
        card3.addView(createCardHeader("◷  Storage & System"))
        cardStorageValueView = createCardPrimaryText("$freeGb GB free / $totalGb GB")
        card3.addView(cardStorageValueView)
        card3.addView(createCardSubText("${allApps.size} apps  •  Android ${summary.androidVersion}"))

        cardsRow.addView(card1)
        cardsRow.addView(card2)
        cardsRow.addView(card3)
        col.addView(cardsRow)

        // Pre-populate backdrop & details for the initial focused app
        val initialApp = rowApps.firstOrNull { it.packageName == lastFocusedPackage } ?: rowApps.firstOrNull()
        if (initialApp != null) {
            updateSelectedAppPanel(initialApp)
            updateBackdropForApp(initialApp)
        }

        homeScroll.addView(col)
        return homeScroll
    }

    private fun createInfoCard(marginRightDp: Int): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = TileFactory.dp(this@MainActivity, 16)
            setPadding(pad, pad, pad, pad)
            background = TileFactory.makePanelBackground(this@MainActivity, radiusDp = 14)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                rightMargin = TileFactory.dp(this@MainActivity, marginRightDp)
            }
        }
    }

    private fun createCardHeader(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(TileFactory.COLOR_CYAN)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = TileFactory.dp(this@MainActivity, 8)
            }
        }
    }

    private fun createCardPrimaryText(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(TileFactory.COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
    }

    private fun createCardSubText(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(TileFactory.COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = TileFactory.dp(this@MainActivity, 6)
            }
        }
    }

    private fun updateSelectedAppPanel(app: AppEntry) {
        selectedTitleView?.text = app.label
        cardAppTypeView?.text = if (app.isLeanback) "Android TV App" else "Installed App"
        cardAppPkgView?.text = app.packageName
    }

    private fun buildAppsLibraryView(): View {
        val dm = resources.displayMetrics
        val cols = 5
        val horizontalGap = TileFactory.dp(this, 14)
        val availableWidth = dm.widthPixels - TileFactory.dp(this, 68) - TileFactory.dp(this, 8)
        val tileW = ((availableWidth - horizontalGap * (cols - 1)) / cols).coerceAtLeast(TileFactory.dp(this, 120))
        val tileH = TileFactory.dp(this, 122)

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = TileFactory.dp(this@MainActivity, 4)
            setPadding(pad, pad, pad, TileFactory.dp(this@MainActivity, 16))
        }

        container.addView(createSectionLabel("APPLICATION LIBRARY (${allApps.size})  •  A–Z"))

        if (allApps.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "No launchable apps found on this device."
                setTextColor(TileFactory.COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setPadding(0, TileFactory.dp(this@MainActivity, 24), 0, 0)
            }
            container.addView(emptyTv)
            scroll.addView(container)
            return scroll
        }

        var rowLayout: LinearLayout? = null
        allApps.forEachIndexed { index, app ->
            if (index % cols == 0) {
                rowLayout = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = TileFactory.dp(this@MainActivity, 14)
                    }
                }
                container.addView(rowLayout)
            }

            val tile = TileFactory.createAppTile(
                context = this,
                app = app,
                widthPx = tileW,
                heightPx = tileH,
                iconSizeDp = 44,
                isLarge = false,
                onFocused = { lastFocusedPackage = app.packageName },
                onClick = { launchApp(app) },
                onLongClick = { showAppOptionsDialog(app) }
            )
            val lp = tile.layoutParams as LinearLayout.LayoutParams
            lp.rightMargin = if (index % cols == cols - 1) 0 else horizontalGap
            tile.layoutParams = lp
            if (index < cols) tile.nextFocusUpId = tabAppsBtn.id

            rowLayout?.addView(tile)
            if (index == 0 && firstContentFocusView == null) firstContentFocusView = tile
            if (app.packageName == lastFocusedPackage) firstContentFocusView = tile
        }

        scroll.addView(container)
        return scroll
    }

    private fun buildSettingsView(): View {
        val summary = SystemInfoHelper.read(this)
        val battery = SystemInfoHelper.readBattery(this)
        val freeGb = String.format(Locale.US, "%.1f", summary.freeStorageGb)
        val totalGb = String.format(Locale.US, "%.1f", summary.totalStorageGb)

        val actions = listOf(
            SystemAction(1, "Wi-Fi", "Manage network connections", "◉", SystemActionType.WIFI),
            SystemAction(2, "Bluetooth", "Controllers & audio devices", "ᛒ", SystemActionType.BLUETOOTH),
            SystemAction(3, "Display", "Resolution, brightness & HDMI", "▣", SystemActionType.DISPLAY),
            SystemAction(4, "Sound", "Volume & audio output", "♪", SystemActionType.SOUND),
            SystemAction(5, "Date & Time", "Clock, timezone & auto sync", "◷", SystemActionType.DATE_TIME),
            SystemAction(6, "Storage", "$freeGb GB free of $totalGb GB", "▤", SystemActionType.STORAGE),
            SystemAction(7, "Installed Apps", "${allApps.size} apps • manage & uninstall", "⊞", SystemActionType.APPS),
            SystemAction(8, "System Info", "${SystemInfoHelper.formatBatteryLabel(battery)} • Android ${summary.androidVersion}", "i", SystemActionType.DEVICE_INFO),
            SystemAction(9, "Default Launcher", "Set HN Launcher as Home", "⌂", SystemActionType.DEFAULT_LAUNCHER),
            SystemAction(10, "Power / Restart", "System power options", "⏻", SystemActionType.POWER_INFO)
        )

        val dm = resources.displayMetrics
        val cols = 3
        val gap = TileFactory.dp(this, 14)
        val availableWidth = dm.widthPixels - TileFactory.dp(this, 68) - TileFactory.dp(this, 8)
        val tileW = ((availableWidth - gap * (cols - 1)) / cols).coerceAtLeast(TileFactory.dp(this, 180))
        val tileH = TileFactory.dp(this, 88)

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = TileFactory.dp(this@MainActivity, 4)
            setPadding(pad, pad, pad, TileFactory.dp(this@MainActivity, 16))
        }

        container.addView(createSectionLabel("SYSTEM SETTINGS & DEVICE FUNCTIONS"))

        var rowLayout: LinearLayout? = null
        actions.forEachIndexed { index, action ->
            if (index % cols == 0) {
                rowLayout = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = TileFactory.dp(this@MainActivity, 14)
                    }
                }
                container.addView(rowLayout)
            }

            val tile = TileFactory.createSettingsTile(
                context = this,
                action = action,
                widthPx = tileW,
                heightPx = tileH,
                onFocused = {},
                onClick = { handleSystemAction(action.type) }
            )
            val lp = tile.layoutParams as LinearLayout.LayoutParams
            lp.rightMargin = if (index % cols == cols - 1) 0 else gap
            tile.layoutParams = lp
            if (index < cols) tile.nextFocusUpId = tabSettingsBtn.id

            rowLayout?.addView(tile)
            if (index == 0) firstContentFocusView = tile
        }

        scroll.addView(container)
        return scroll
    }

    private fun createSectionLabel(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(TileFactory.COLOR_CYAN)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.08f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = TileFactory.dp(this@MainActivity, 10)
            }
        }
    }

    private fun launchApp(app: AppEntry) {
        if (!appRepo.isPackageStillInstalled(app.packageName)) {
            Toast.makeText(this, "${app.label} is no longer installed.", Toast.LENGTH_SHORT).show()
            reloadAppsAsync(preserveFocus = false)
            return
        }
        try {
            startActivity(app.launchIntent)
        } catch (_: Throwable) {
            try {
                val fallback = packageManager.getLaunchIntentForPackage(app.packageName)
                if (fallback != null) {
                    fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(fallback)
                } else {
                    Toast.makeText(this, "Cannot launch ${app.label}", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Throwable) {
                Toast.makeText(this, "Cannot launch ${app.label}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showAppOptionsDialog(app: AppEntry) {
        val options = arrayOf("Launch", "App Info", "Uninstall")
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(app.label)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> launchApp(app)
                    1 -> openAppInfo(app.packageName)
                    2 -> requestUninstall(app.packageName)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openAppInfo(packageName: String) {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (_: Throwable) {
            openSettingsIntent(Settings.ACTION_APPLICATION_SETTINGS, "App Info")
        }
    }

    private fun requestUninstall(packageName: String) {
        try {
            val intent = Intent(Intent.ACTION_DELETE).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Throwable) {
            Toast.makeText(this, "Uninstall is not available for this app.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleSystemAction(type: SystemActionType) {
        when (type) {
            SystemActionType.WIFI -> openSettingsIntent(Settings.ACTION_WIFI_SETTINGS, "Wi-Fi Settings")
            SystemActionType.BLUETOOTH -> openSettingsIntent(Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth Settings")
            SystemActionType.DISPLAY -> openSettingsIntent(Settings.ACTION_DISPLAY_SETTINGS, "Display Settings")
            SystemActionType.SOUND -> openSettingsIntent(Settings.ACTION_SOUND_SETTINGS, "Sound Settings")
            SystemActionType.DATE_TIME -> openSettingsIntent(Settings.ACTION_DATE_SETTINGS, "Date & Time")
            SystemActionType.STORAGE -> openSettingsIntent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS, "Storage Info")
            SystemActionType.APPS -> openSettingsIntent(Settings.ACTION_APPLICATION_SETTINGS, "Installed Apps")
            SystemActionType.DEVICE_INFO -> showSystemInfoDialog()
            SystemActionType.DEFAULT_LAUNCHER -> openDefaultLauncherSettings()
            SystemActionType.POWER_INFO -> showPowerInfoDialog()
        }
    }

    private fun openSettingsIntent(action: String, label: String) {
        try {
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent.resolveActivity(packageManager) != null) {
                startActivity(intent)
                return
            }
            val fallback = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (fallback.resolveActivity(packageManager) != null) {
                startActivity(fallback)
                return
            }
        } catch (_: Throwable) {
        }
        Toast.makeText(this, "$label is not available on this device.", Toast.LENGTH_SHORT).show()
    }

    private fun openDefaultLauncherSettings() {
        val candidates = listOf(
            Settings.ACTION_HOME_SETTINGS,
            "android.settings.MANAGE_DEFAULT_APPS_SETTINGS",
            Settings.ACTION_SETTINGS
        )
        for (action in candidates) {
            try {
                val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (intent.resolveActivity(packageManager) != null) {
                    startActivity(intent)
                    return
                }
            } catch (_: Throwable) {
            }
        }
        Toast.makeText(this, "Press Home button to choose HN Launcher as default.", Toast.LENGTH_LONG).show()
    }

    private fun showSystemInfoDialog() {
        val info = SystemInfoHelper.read(this)
        val battery = SystemInfoHelper.readBattery(this)
        val freeGb = String.format(Locale.US, "%.2f", info.freeStorageGb)
        val totalGb = String.format(Locale.US, "%.2f", info.totalStorageGb)
        val message = """
            Device: ${info.manufacturer} ${info.model}
            Hardware: ${info.hardware}
            Android: ${info.androidVersion} (API ${info.apiLevel})
            Battery: ${SystemInfoHelper.formatBatteryLabel(battery)}
            Resolution: ${info.resolution}
            RAM: ${info.freeRamMb} MB free / ${info.totalRamMb} MB total
            Storage: $freeGb GB free / $totalGb GB total
            Installed Apps: ${allApps.size}
        """.trimIndent()

        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("System Information")
            .setMessage(message)
            .setPositiveButton("Open Android About") { _, _ ->
                openSettingsIntent(Settings.ACTION_DEVICE_INFO_SETTINGS, "About Device")
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showPowerInfoDialog() {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Power / Restart")
            .setMessage(
                "Non-root Android launchers cannot directly reboot the TV box without system permissions.\n\n" +
                    "To restart or power off, hold the Power button on your TV box remote or use the box's physical power button."
            )
            .setPositiveButton("OK", null)
            .show()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_A -> {
                    currentFocus?.performClick()
                    return true
                }
                KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> {
                    if (activeTab != Tab.HOME) {
                        switchTab(Tab.HOME, focusContent = true)
                    } else {
                        firstContentFocusView?.requestFocus()
                    }
                    return true
                }
                KeyEvent.KEYCODE_BUTTON_L1 -> {
                    cycleTab(-1)
                    return true
                }
                KeyEvent.KEYCODE_BUTTON_R1 -> {
                    cycleTab(1)
                    return true
                }
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BUTTON_X -> {
                    currentFocus?.performLongClick()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun cycleTab(delta: Int) {
        val tabs = Tab.values()
        val next = (activeTab.ordinal + delta + tabs.size) % tabs.size
        switchTab(tabs[next], focusContent = true)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val isJoystick = (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
            (event.source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
        if (!isJoystick || event.action != MotionEvent.ACTION_MOVE) {
            return super.onGenericMotionEvent(event)
        }

        val now = System.currentTimeMillis()
        if (now - lastAnalogMoveMs < 220L) return true

        val x = event.getAxisValue(MotionEvent.AXIS_X)
        val y = event.getAxisValue(MotionEvent.AXIS_Y)
        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)

        val moveX = if (abs(hatX) > abs(x)) hatX else x
        val moveY = if (abs(hatY) > abs(y)) hatY else y
        val threshold = 0.55f

        val direction = when {
            moveX < -threshold && abs(moveX) >= abs(moveY) -> View.FOCUS_LEFT
            moveX > threshold && abs(moveX) >= abs(moveY) -> View.FOCUS_RIGHT
            moveY < -threshold -> View.FOCUS_UP
            moveY > threshold -> View.FOCUS_DOWN
            else -> return false
        }

        val focused = currentFocus
        val next = focused?.focusSearch(direction) ?: firstContentFocusView
        if (next != null) {
            next.requestFocus()
            lastAnalogMoveMs = now
            return true
        }
        return super.onGenericMotionEvent(event)
    }
}
