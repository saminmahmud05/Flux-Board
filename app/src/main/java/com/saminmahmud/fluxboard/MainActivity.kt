package com.saminmahmud.fluxboard

import android.content.Intent
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val netExec = Executors.newSingleThreadExecutor()
    private var activeTab = "home" // home, themes, langs, dict, corrections, settings
    private var themeSubTab = "themes" // themes, adjustments, typography, animations
    private var previewLang = "en"
    private val expandedLangGroups = mutableSetOf<String>()
    private var dictSubTab = "words" // words | shortcuts
    private var dockOpen = false
    private var dockChatMode = false
    private var dockDraft = ""
    private var dockContainer: LinearLayout? = null
    private var dockMsgTv: TextView? = null
    private var dockEditTextRef: EditText? = null
    private var navPillRef: View? = null
    private var previewSampleKey: View? = null
    private var previewOverlayHost: FrameLayout? = null
    private var previewSampleLabel: String = "g"
    private var dockClearBtn: ImageView? = null
    private var fabBtn: ImageView? = null
    private var mainScrollRef: ScrollView? = null
    private var dockAnimating = false
    private var activeDimSheet: String? = null // e.g. "typing"
    private var currentVersion = "v1.0.0"
    private var inOnboarding = false
    private var showingSplash = true

    // FIX: Auto-detect Step 2 immediately even when system picker closes WITHOUT triggering onResume()!
    private val imePollRunnable = object : Runnable {
        override fun run() {
            if (!inOnboarding) return
            if (isEnabled() && isDefault()) {
                inOnboarding = false
                renderMainShell()
                return
            }
            handler.postDelayed(this, 350)
        }
    }

    private val imeObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            if (inOnboarding && isEnabled() && isDefault()) {
                inOnboarding = false
                handler.removeCallbacks(imePollRunnable)
                renderMainShell()
            }
        }
    }

    private fun requestHighRefreshRate() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            try {
                val modes = display?.supportedModes ?: return
                val best = modes.maxByOrNull { it.refreshRate } ?: return
                val lp = window.attributes
                lp.preferredDisplayModeId = best.modeId
                window.attributes = lp
            } catch (_: Throwable) {}
        }
    }

    private var askedNotifPerm = false

    private fun requestNotificationPermissionIfNeeded() {
        if (askedNotifPerm) return
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                askedNotifPerm = true
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 701)
            }
        }
    }

    private fun renderSplashScreen() {
        val theme = FluxPrefs.getTheme(this)
        window.statusBarColor = Color.parseColor(bgColor())
        window.navigationBarColor = Color.parseColor(bgColor())

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor(bgColor()))
        }
        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
            alpha = 0f
            scaleX = 0.86f
            scaleY = 0.86f
        }
        val logo = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(96)).apply { bottomMargin = dp(18) }
        }
        val title = TextView(this).apply {
            text = "Flux Board"
            textSize = 26f
            paint.isFakeBoldText = true
            letterSpacing = 0.02f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(txtMain()))
        }
        val sub = TextView(this).apply {
            text = "Bangla & English Keyboard"
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(txtMuted()))
            setPadding(0, dp(4), 0, dp(22))
        }
        val barBg = FrameLayout(this).apply {
            background = FluxPrefs.roundedBg(this@MainActivity, if (isUiDark()) "#242426" else "#E6E8EC", 99f)
            layoutParams = LinearLayout.LayoutParams(dp(110), dp(4))
        }
        val barFill = View(this).apply {
            background = FluxPrefs.roundedBg(this@MainActivity, theme.accent, 99f)
            layoutParams = FrameLayout.LayoutParams(dp(0), ViewGroup.LayoutParams.MATCH_PARENT)
        }
        barBg.addView(barFill)

        center.addView(logo)
        center.addView(title)
        center.addView(sub)
        center.addView(barBg)
        root.addView(center)
        setContentView(root)

        val interp = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
        center.animate()
            .alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(420L)
            .setInterpolator(interp)
            .start()

        val anim = android.animation.ValueAnimator.ofInt(0, dp(110)).apply {
            duration = 780L
            interpolator = interp
            addUpdateListener { va ->
                val lp = barFill.layoutParams
                lp.width = va.animatedValue as Int
                barFill.layoutParams = lp
            }
        }
        anim.start()

        handler.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            root.animate().alpha(0f).setDuration(200L).withEndAction {
                showingSplash = false
                renderScreen()
                askStoragePermissionFirstOpen()
            }.start()
        }, 880L)
    }

    private fun askStoragePermissionFirstOpen() {
        val prefs = FluxPrefs.prefs(this)
        if (prefs.getBoolean("asked_storage_once", false)) return
        val perm = when {
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU -> android.Manifest.permission.READ_MEDIA_IMAGES
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M -> android.Manifest.permission.READ_EXTERNAL_STORAGE
            else -> return
        }
        if (checkSelfPermission(perm) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("asked_storage_once", true).apply()
            return
        }
        prefs.edit().putBoolean("asked_storage_once", true).apply()
        android.app.AlertDialog.Builder(this)
            .setTitle("Screenshot suggestions (Optional)")
            .setMessage("Allow photo access only so Flux Board can show your latest screenshot in the suggestion bar. You can skip this and still use the keyboard normally.")
            .setPositiveButton("Allow") { _, _ ->
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                    requestPermissions(arrayOf(perm), 702)
                }
            }
            .setNegativeButton("Skip", null)
            .show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val tab = intent.getStringExtra("open_tab")
        if (!tab.isNullOrEmpty()) {
            activeTab = tab
            activeDimSheet = null
            if (!showingSplash && !inOnboarding) renderMainShell()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestHighRefreshRate()
        currentVersion = FluxPrefs.prefs(this).getString(FluxPrefs.KEY_VERSION, "v1.0.0") ?: "v1.0.0"
        intent?.getStringExtra("open_tab")?.let { if (it.isNotEmpty()) activeTab = it }
        contentResolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD), false, imeObserver)
        contentResolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_INPUT_METHODS), false, imeObserver)
        renderSplashScreen()
        if (intent?.getBooleanExtra("request_mic", false) == true && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 102)
            }
        }
        checkGitHubRelease(false)
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    activeDimSheet != null -> {
                        activeDimSheet = null
                        renderMainShell()
                    }
                    dockOpen -> {
                        toggleDockAnimated(false)
                    }
                    activeTab == "add_lang" -> {
                        activeTab = "langs"
                        renderMainShell()
                    }
                    activeTab.startsWith("set_") -> {
                        activeTab = "settings"
                        renderMainShell()
                    }
                    !inOnboarding && activeTab != "home" -> {
                        activeTab = "home"
                        renderMainShell()
                    }
                    else -> {
                        finish()
                    }
                }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        if (!showingSplash) renderScreen()
    }

    override fun onDestroy() {
        handler.removeCallbacks(imePollRunnable)
        try { contentResolver.unregisterContentObserver(imeObserver) } catch (_: Throwable) {}
        super.onDestroy()
    }

    private fun isEnabled(): Boolean {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        return imm.enabledInputMethodList.any { it.packageName == packageName }
    }

    private fun isDefault(): Boolean {
        val d = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: ""
        return d.startsWith("$packageName/")
    }

    private fun isUiDark(): Boolean {
        return when (FluxPrefs.getAppMode(this)) {
            "light" -> false
            "system" -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            else -> true
        }
    }

    private fun bgColor() = if (isUiDark()) "#141619" else "#F5EFE6"
    private fun cardColor() = if (isUiDark()) "#1D2025" else "#FFFDF9"
    private fun cardBorder() = if (isUiDark()) "#2A2F37" else "#E6DDD0"
    private fun txtMain() = if (isUiDark()) "#F1F3F5" else "#231F1A"
    private fun txtMuted() = if (isUiDark()) "#9BA3AE" else "#6F665B"
    private fun navBg() = if (isUiDark()) "#1B1E23" else "#F0E8DC"

    private fun renderScreen() {
        if (!isEnabled() || !isDefault()) {
            inOnboarding = true
            renderOnboarding()
            handler.removeCallbacks(imePollRunnable)
            handler.postDelayed(imePollRunnable, 350)
            return
        }
        inOnboarding = false
        handler.removeCallbacks(imePollRunnable)
        requestNotificationPermissionIfNeeded()
        renderMainShell()
    }

    private fun renderOnboarding() {
        val enabled = isEnabled()
        val selected = isDefault()
        val theme = FluxPrefs.getTheme(this)
        window.statusBarColor = Color.parseColor("#080808")
        window.navigationBarColor = Color.parseColor("#080808")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.parseColor("#080808"))
            setPadding(dp(22), dp(48), dp(22), dp(36))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Top spacer
        root.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(1, 0, 0.8f) })

        // Centered Flux Board logo & title
        root.addView(ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(118), dp(118)).apply { bottomMargin = dp(18) }
        })
        root.addView(TextView(this).apply {
            text = "Welcome to Flux Board"
            textSize = 23f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        })
        root.addView(TextView(this).apply {
            text = "Turn on both options below to continue to the app."
            textSize = 13.5f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#A3A3A3"))
            setPadding(dp(8), dp(6), dp(8), dp(30))
        })

        // Helper for single-screen toggle setup card
        fun setupToggleCard(title: String, sub: String, isOn: Boolean, isUnlocked: Boolean, onTap: () -> Unit): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                alpha = if (isUnlocked) 1f else 0.45f
                background = FluxPrefs.roundedBg(
                    this@MainActivity,
                    "#141414",
                    18f,
                    if (isOn) theme.accent else "#2A2A2A",
                    if (isOn) 1.6f else 1f
                )
                setPadding(dp(18), dp(16), dp(16), dp(16))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(14) }

                val tc = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) }
                }
                tc.addView(TextView(this@MainActivity).apply {
                    text = title
                    textSize = 15.5f
                    paint.isFakeBoldText = true
                    setTextColor(Color.WHITE)
                })
                tc.addView(TextView(this@MainActivity).apply {
                    text = sub
                    textSize = 12f
                    setTextColor(Color.parseColor("#9E9E9E"))
                    setPadding(0, dp(3), 0, 0)
                })
                addView(tc)

                // Right-side pill toggle reflects REAL Android IME state (never fake-checked!)
                val track = FrameLayout(this@MainActivity).apply {
                    background = FluxPrefs.roundedBg(
                        this@MainActivity,
                        if (isOn) theme.accent else "#CBD5E1",
                        18f
                    )
                    layoutParams = LinearLayout.LayoutParams(dp(50), dp(28))
                }
                val thumb = View(this@MainActivity).apply {
                    background = FluxPrefs.roundedBg(this@MainActivity, "#FFFFFF", 99f)
                    layoutParams = FrameLayout.LayoutParams(
                        dp(22), dp(22),
                        if (isOn) (Gravity.END or Gravity.CENTER_VERTICAL) else (Gravity.START or Gravity.CENTER_VERTICAL)
                    ).apply { marginStart = dp(3); marginEnd = dp(3) }
                }
                track.addView(thumb)
                addView(track)

                if (isUnlocked) {
                    setOnClickListener { onTap() }
                    track.setOnClickListener { onTap() }
                }
            }
        }

        // Option 1: Enable Flux Board in Input Method Settings
        root.addView(setupToggleCard(
            "Enable Flux Board",
            if (enabled) "Enabled in input method settings" else "Turn on Flux Board in Android settings",
            enabled,
            true
        ) {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        })

        // Option 2: Select Flux Board in Choose input method (locked until Option 1 is ON)
        root.addView(setupToggleCard(
            "Select Flux Board",
            when {
                selected -> "Selected as active input method"
                enabled -> "Choose Flux Board as your keyboard"
                else -> "Enable Option 1 first"
            },
            selected,
            enabled
        ) {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
            handler.removeCallbacks(imePollRunnable)
            handler.postDelayed(imePollRunnable, 200)
        })

        // Helper hint at bottom
        root.addView(TextView(this).apply {
            text = when {
                enabled && selected -> "Opening Flux Board..."
                enabled -> "Select Flux Board to unlock Home automatically."
                else -> "Both switches must be ON to open Flux Board."
            }
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#8A8A8A"))
            setPadding(0, dp(10), 0, 0)
        })

        // Bottom spacer
        root.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(1, 0, 1.2f) })
        setContentView(root)
    }

    private fun renderMainShell() {
        val theme = FluxPrefs.getTheme(this)
        window.statusBarColor = Color.parseColor(bgColor())
        window.navigationBarColor = Color.parseColor(bgColor())

        val outer = FrameLayout(this).apply { setBackgroundColor(Color.parseColor(bgColor())) }
        val contentCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (activeTab == "themes") {
            val rootSplit = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            val stickyTop = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.parseColor(bgColor()))
                elevation = dp(4).toFloat()
            }
            val stickyHeader = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(16), dp(16), dp(4))
            }
            addLangHeader(stickyHeader, theme, "Themes", "Keyboard appearance", "home")
            val lpRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, dp(6))
            }
            for ((code, lbl) in listOf("en" to "EN", "avro" to "Avro", "probhat" to "Probhat", "jatiyo" to "Jatiyo")) {
                val sel = previewLang == code
                lpRow.addView(TextView(this).apply {
                    text = lbl; textSize = 12f; paint.isFakeBoldText = sel
                    setTextColor(Color.parseColor(if (sel) theme.accentText else txtMuted()))
                    background = FluxPrefs.roundedBg(this@MainActivity, if (sel) theme.accent else cardColor(), 18f, if (sel) null else cardBorder())
                    setPadding(dp(15), dp(6), dp(15), dp(6))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
                    setOnClickListener { previewLang = code; renderMainShell() }
                })
            }
            stickyHeader.addView(lpRow)
            stickyHeader.addView(TextView(this).apply {
                text = "Tap any key to test pop-up"
                textSize = 11.5f; paint.isFakeBoldText = true
                setTextColor(Color.parseColor(txtMuted()))
                setPadding(dp(2), 0, 0, dp(4))
            })
            stickyTop.addView(stickyHeader)
            // Full-width exact-height live keyboard preview pinned above the scroll area!
            stickyTop.addView(buildMiniKeyboardPreview(theme))
            val tabScroll = android.widget.HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                setPadding(dp(16), dp(10), dp(16), dp(8))
            }
            val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((id, lbl) in listOf("themes" to "Themes", "adjustments" to "Adjustments", "typography" to "Typography", "animations" to "Animations")) {
                val sel = themeSubTab == id
                tabRow.addView(TextView(this).apply {
                    text = lbl; textSize = 13f; paint.isFakeBoldText = sel
                    setTextColor(Color.parseColor(if (sel) theme.accentText else txtMuted()))
                    background = FluxPrefs.roundedBg(this@MainActivity, if (sel) theme.accent else cardColor(), 12f, if (sel) null else cardBorder())
                    setPadding(dp(16), dp(9), dp(16), dp(9))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
                    setOnClickListener { themeSubTab = id; renderMainShell() }
                })
            }
            tabScroll.addView(tabRow)
            stickyTop.addView(tabScroll)
            rootSplit.addView(stickyTop)

            val scroll = ElasticScrollView(this).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                setPadding(dp(16), dp(6), dp(16), dp(if (dockOpen) 420 else 156))
                clipToPadding = false
            }
            mainScrollRef = scroll
            scroll.addView(contentCol)
            rootSplit.addView(scroll)
            outer.addView(rootSplit)
        } else {
            val scroll = ElasticScrollView(this).apply {
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setPadding(dp(16), dp(20), dp(16), dp(if (dockOpen) 420 else 156))
                clipToPadding = false
            }
            mainScrollRef = scroll
            scroll.addView(contentCol)
            outer.addView(scroll)
        }

        when (activeTab) {
            "themes" -> renderThemesPage(contentCol, theme)
            "langs" -> renderLangsPage(contentCol, theme)
            "add_lang" -> renderAddLangPage(contentCol, theme)
            "dict" -> renderDictPage(contentCol, theme)
            "corrections" -> renderCorrectionsPage(contentCol, theme)
            "settings" -> renderSettingsPage(contentCol, theme)
            "set_typing" -> renderSetTyping(contentCol, theme)
            "set_gesture" -> renderSetGesture(contentCol, theme)
            "set_layout" -> renderSetLayout(contentCol, theme)
            "set_emoji" -> renderSetEmoji(contentCol, theme)
            "set_rich" -> renderSetRich(contentCol, theme)
            "set_haptics" -> renderSetHaptics(contentCol, theme)
            "set_about" -> renderSetAbout(contentCol, theme)
            else -> renderHomePage(contentCol, theme)
        }

        // Floating pill icon-only bottom nav bar (Home | Settings) synced to theme accent
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = FluxPrefs.roundedBg(this@MainActivity, navBg(), 30f, cardBorder())
            setPadding(dp(6), dp(6), dp(6), dp(6))
            elevation = dp(6).toFloat()
            layoutParams = FrameLayout.LayoutParams(dp(176), dp(54), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(18)
            }
        }
        val setSel = activeTab == "settings" || activeTab.startsWith("set_")
        val homeSel = !setSel
        nav.addView(ImageView(this).apply {
            setImageDrawable(FluxIcons.get(this@MainActivity, "home", Color.parseColor(if (homeSel) theme.accentText else txtMuted())))
            setPadding(dp(10), dp(9), dp(10), dp(9))
            background = if (homeSel) FluxPrefs.roundedBg(this@MainActivity, theme.accent, 24f) else null
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener { activeTab = "home"; renderMainShell() }
        })
        nav.addView(View(this).apply {
            setBackgroundColor(Color.parseColor(cardBorder()))
            layoutParams = LinearLayout.LayoutParams(dp(1), dp(22)).apply { marginStart = dp(4); marginEnd = dp(4) }
        })
        nav.addView(ImageView(this).apply {
            setImageDrawable(FluxIcons.get(this@MainActivity, "settings", Color.parseColor(if (setSel) theme.accentText else txtMuted())))
            setPadding(dp(10), dp(9), dp(10), dp(9))
            background = if (setSel) FluxPrefs.roundedBg(this@MainActivity, theme.accent, 24f) else null
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener { activeTab = "settings"; renderMainShell() }
        })
        nav.visibility = if (dockOpen) View.GONE else View.VISIBLE
        nav.alpha = if (dockOpen) 0f else 1f
        navPillRef = nav
        outer.addView(nav)

        if (activeDimSheet != null) {
            outer.addView(buildActiveDimSheet(theme))
        }

        val dock = buildInlineTypingDock(theme).apply {
            visibility = if (dockOpen) View.VISIBLE else View.GONE
            translationY = if (dockOpen) 0f else dp(420).toFloat()
            alpha = if (dockOpen) 1f else 0f
        }
        dockContainer = dock
        outer.addView(dock)

        // Floating Keyboard FAB positioned cleanly ABOVE the Home|Settings pill (not aligned with it)
        val fab = ImageView(this).apply {
            setImageDrawable(FluxIcons.get(this@MainActivity, if (dockOpen) "hide" else "keyboard", Color.parseColor(theme.accentText)))
            setPadding(dp(13), dp(13), dp(13), dp(13))
            background = FluxPrefs.roundedBg(this@MainActivity, theme.accent, 16f)
            elevation = dp(12).toFloat()
            layoutParams = FrameLayout.LayoutParams(dp(52), dp(52), Gravity.BOTTOM or Gravity.END).apply {
                rightMargin = dp(18)
                bottomMargin = dp(88)
            }
            setOnClickListener { toggleDockAnimated(!dockOpen) }
        }
        fabBtn = fab
        if (dockOpen) {
            dock.post {
                val targetShift = (dock.height - dp(86)).coerceAtLeast(dp(240)).toFloat()
                fab.translationY = -targetShift
            }
        }
        outer.addView(fab)
        val ov = FrameLayout(this).apply {
            isClickable = false
            isFocusable = false
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        previewOverlayHost = ov
        outer.addView(ov)
        setContentView(outer)
    }

    private fun addHeader(col: LinearLayout, title: String, sub: String, showBack: Boolean = false) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(16))
        }
        if (showBack) {
            row.addView(ImageView(this).apply {
                setImageDrawable(FluxIcons.get(this@MainActivity, "back", Color.parseColor(txtMain())))
                setPadding(dp(4), dp(8), dp(12), dp(8))
                layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
                setOnClickListener { activeTab = "home"; renderMainShell() }
            })
        } else {
            row.addView(ImageView(this).apply {
                setImageResource(R.mipmap.ic_launcher)
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) }
            })
        }
        val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textCol.addView(TextView(this).apply { text = title; textSize = 20f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
        textCol.addView(TextView(this).apply { text = sub; textSize = 12f; setTextColor(Color.parseColor(txtMuted())) })
        row.addView(textCol)
        col.addView(row)
    }

    private fun renderHomePage(col: LinearLayout, theme: FluxTheme) {
        addHeader(col, "Flux Board", "Home · ${FluxPrefs.langLabel(FluxPrefs.getActiveLang(this))}")
        col.addView(menuCard("globe", "Languages", "English, Avro Phonetic, Probhat & Jatiyo") { activeTab = "langs"; renderMainShell() })
        col.addView(menuCard("theme", "Themes and Customization", "${theme.name} · 12 themes, adjustments, fonts & pop-ups") { activeTab = "themes"; renderMainShell() })
        col.addView(menuCard("dict", "Personal Dictionary", "${FluxPrefs.getPersonalDict(this).size} words | ${FluxPrefs.getShortcuts(this).size} shortcuts") { activeTab = "dict"; renderMainShell() })
        col.addView(menuCard("check", "Corrections & suggestions", "Auto-correct, spelling & emoji predictions") { activeTab = "corrections"; renderMainShell() })
    }

    private fun addLangHeader(col: LinearLayout, theme: FluxTheme, title: String, sub: String, backTo: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(18))
        }
        val backBox = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 12f, cardBorder())
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(12) }
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(FluxIcons.get(this@MainActivity, "back", Color.parseColor(txtMain())))
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
            })
            setOnClickListener { activeTab = backTo; renderMainShell() }
        }
        val tc = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        tc.addView(TextView(this).apply {
            text = title; textSize = 19f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain()))
        })
        tc.addView(TextView(this).apply {
            text = sub; textSize = 12f; setTextColor(Color.parseColor(txtMuted()))
        })
        val badgeLabel = when (FluxPrefs.getActiveLang(this)) {
            "avro" -> "অভ্র"
            "jatiyo" -> "জাতীয়"
            "probhat" -> "প্রভাত"
            "en_uk" -> "UK"
            else -> "English"
        }
        val badge = TextView(this).apply {
            text = badgeLabel
            textSize = 12f
            paint.isFakeBoldText = true
            setTextColor(Color.parseColor(theme.accent))
            background = FluxPrefs.softRoundedBg(this@MainActivity, FluxPrefs.withAlpha(theme.accent, 38), 16f, null, false)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        row.addView(backBox)
        row.addView(tc)
        row.addView(badge)
        col.addView(row)
    }

    private fun renderLangsPage(col: LinearLayout, theme: FluxTheme) {
        addLangHeader(col, theme, "Languages", "Active layouts & input variants", "home")

        // Dashed "+ Add Language" button matching screenshots 1-3
        val addBtn = TextView(this).apply {
            text = "+ Add Language"
            textSize = 15f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(theme.accent))
            background = FluxPrefs.softRoundedBg(this@MainActivity, FluxPrefs.withAlpha(theme.accent, 32), 14f, theme.accent, true)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14)
            }
            setOnClickListener { activeTab = "add_lang"; renderMainShell() }
        }
        col.addView(addBtn)

        val added = FluxPrefs.getAddedLangs(this)
        val enabled = FluxPrefs.getEnabledVariants(this)

        data class VariantItem(val code: String, val title: String, val sub: String)

        val groups = listOf(
            Triple("bangla", "বাংলা", listOf(
                VariantItem("avro", "অভ্র", "Phonetic (ami → আমি)"),
                VariantItem("jatiyo", "জাতীয়", "National Bangla layout"),
                VariantItem("probhat", "প্রভাত", "Probhat fixed Unicode layout")
            )),
            Triple("english", "English", listOf(
                VariantItem("en", "QWERTY (US)", "Standard US English layout"),
                VariantItem("en_uk", "QWERTY (UK)", "UK English layout (£ key)")
            )),
            Triple("hindi", "Hindi (Coming soon)", listOf(
                VariantItem("hi", "Latin fallback", "Preview placeholder")
            )),
            Triple("arabic", "Arabic (Coming soon)", listOf(
                VariantItem("ar", "Latin fallback", "Preview placeholder")
            ))
        )

        for ((gid, gTitle, variants) in groups) {
            if (gid !in added) continue
            val isExpanded = gid in expandedLangGroups
            val activeCount = variants.count { it.code in enabled }

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(12)
                }
            }

            // Accordion Header row
            val hdr = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(18), dp(16), dp(18), dp(16))
                setOnClickListener {
                    if (isExpanded) expandedLangGroups.remove(gid) else expandedLangGroups.add(gid)
                    renderMainShell()
                }
            }
            val hdrLeft = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            hdrLeft.addView(TextView(this).apply {
                text = gTitle; textSize = 16f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain()))
            })
            hdrLeft.addView(TextView(this).apply {
                text = "$activeCount of ${variants.size} enabled"
                textSize = 12.5f
                setTextColor(Color.parseColor(txtMuted()))
                setPadding(0, dp(3), 0, 0)
            })
            val chev = TextView(this).apply {
                text = if (isExpanded) "⌃" else "⌄"
                textSize = 18f
                setTextColor(Color.parseColor(txtMuted()))
            }
            hdr.addView(hdrLeft)
            hdr.addView(chev)
            card.addView(hdr)

            if (isExpanded) {
                card.addView(View(this).apply {
                    setBackgroundColor(Color.parseColor(cardBorder()))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
                })
                for ((idx, v) in variants.withIndex()) {
                    val isOn = v.code in enabled
                    val vRow = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(18), dp(14), dp(16), dp(14))
                    }
                    val vLeft = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    vLeft.addView(TextView(this).apply {
                        text = v.title; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain()))
                    })
                    vLeft.addView(TextView(this).apply {
                        text = v.sub; textSize = 12f; setTextColor(Color.parseColor(txtMuted()))
                        setPadding(0, dp(2), 0, 0)
                    })

                    // Custom native pill toggle matching screenshots 2 & 3
                    val track = FrameLayout(this).apply {
                        background = FluxPrefs.roundedBg(
                            this@MainActivity,
                            if (isOn) theme.accent else "#CBD5E1",
                            18f
                        )
                        layoutParams = LinearLayout.LayoutParams(dp(50), dp(28))
                    }
                    val thumb = View(this).apply {
                        background = FluxPrefs.roundedBg(this@MainActivity, "#FFFFFF", 99f)
                        layoutParams = FrameLayout.LayoutParams(
                            dp(22), dp(22),
                            if (isOn) (Gravity.END or Gravity.CENTER_VERTICAL) else (Gravity.START or Gravity.CENTER_VERTICAL)
                        ).apply {
                            marginStart = dp(3); marginEnd = dp(3)
                        }
                    }
                    track.addView(thumb)
                    track.setOnClickListener {
                        val list = FluxPrefs.getEnabledVariants(this@MainActivity)
                        if (isOn) {
                            if (list.size <= 1) {
                                Toast.makeText(this@MainActivity, "Keep at least 1 layout enabled", Toast.LENGTH_SHORT).show()
                                return@setOnClickListener
                            }
                            list.remove(v.code)
                            if (FluxPrefs.getActiveLang(this@MainActivity) == v.code) {
                                FluxPrefs.setActiveLang(this@MainActivity, list.first())
                            }
                        } else {
                            list.add(v.code)
                        }
                        FluxPrefs.setEnabledVariants(this@MainActivity, list)
                        renderMainShell()
                    }
                    vRow.addView(vLeft)
                    vRow.addView(track)
                    card.addView(vRow)

                    // Show mutually exclusive স্মার্ট | এক্সাক্ট selector directly under অভ্র when ON
                    if (v.code == "avro" && isOn) {
                        val curMode = FluxPrefs.getAvroMode(this@MainActivity)
                        val modeWrap = LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(dp(18), dp(2), dp(16), dp(14))
                        }
                        val modeRow = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
                        val opts = listOf(
                            "smart" to "Smart",
                            "exact" to "Exact"
                        )
                        for ((mId, mTitle) in opts) {
                            val mSel = curMode == mId
                            val mCard = LinearLayout(this@MainActivity).apply {
                                orientation = LinearLayout.VERTICAL
                                gravity = Gravity.CENTER
                                background = FluxPrefs.softRoundedBg(
                                    this@MainActivity,
                                    if (mSel) FluxPrefs.withAlpha(theme.accent, 34) else Color.parseColor(cardColor()),
                                    18f,
                                    if (mSel) theme.accent else cardBorder()
                                )
                                setPadding(dp(18), dp(13), dp(18), dp(13))
                                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                    if (mId == "smart") marginEnd = dp(6) else marginStart = dp(6)
                                }
                                addView(TextView(this@MainActivity).apply {
                                    text = mTitle
                                    textSize = 14.5f
                                    gravity = Gravity.CENTER
                                    paint.isFakeBoldText = mSel
                                    setTextColor(Color.parseColor(if (mSel) theme.accent else txtMain()))
                                })
                                setOnClickListener {
                                    FluxPrefs.setAvroMode(this@MainActivity, mId)
                                    renderMainShell()
                                }
                            }
                            modeRow.addView(mCard)
                        }
                        modeWrap.addView(modeRow)
                        card.addView(modeWrap)
                    }

                    if (idx < variants.size - 1) {
                        card.addView(View(this).apply {
                            setBackgroundColor(Color.parseColor(cardBorder()))
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                                marginStart = dp(18); marginEnd = dp(18)
                            }
                        })
                    }
                }
            }
            col.addView(card)
        }
    }

    private fun renderAddLangPage(col: LinearLayout, theme: FluxTheme) {
        addLangHeader(col, theme, "Add Language", "Choose languages to add", "langs")

        col.addView(TextView(this).apply {
            text = "Select languages below to show them on your Language page."
            textSize = 13.5f
            setTextColor(Color.parseColor(txtMuted()))
            setPadding(dp(2), 0, dp(2), dp(14))
        })

        val added = FluxPrefs.getAddedLangs(this)
        val catalog = listOf(
            Triple("english", "English", "QWERTY variants"),
            Triple("bangla", "Bangla", "Avro, Jatiyo & Probhat"),
            Triple("hindi", "Hindi (Coming soon)", "Latin fallback preview"),
            Triple("arabic", "Arabic (Coming soon)", "Latin fallback preview")
        )

        for ((gid, gTitle, gSub) in catalog) {
            val isAdded = gid in added
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
                setPadding(dp(18), dp(16), dp(14), dp(16))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(12)
                }
            }
            val left = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            left.addView(TextView(this).apply {
                text = gTitle; textSize = 16f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain()))
            })
            left.addView(TextView(this).apply {
                text = gSub; textSize = 12.5f; setTextColor(Color.parseColor(txtMuted()))
                setPadding(0, dp(3), 0, 0)
            })

            val actionBtn = TextView(this).apply {
                text = if (isAdded) "✓ Added" else "+ Add"
                textSize = 13f
                paint.isFakeBoldText = true
                gravity = Gravity.CENTER
                if (isAdded) {
                    setTextColor(Color.parseColor(theme.accent))
                    background = FluxPrefs.softRoundedBg(this@MainActivity, FluxPrefs.withAlpha(theme.accent, 32), 12f, theme.accent, false)
                } else {
                    setTextColor(Color.parseColor(theme.accentText))
                    background = FluxPrefs.roundedBg(this@MainActivity, theme.accent, 12f)
                }
                setPadding(dp(14), dp(9), dp(14), dp(9))
                setOnClickListener {
                    val cur = FluxPrefs.getAddedLangs(this@MainActivity)
                    if (isAdded) {
                        if (cur.size <= 1) {
                            Toast.makeText(this@MainActivity, "Keep at least 1 language", Toast.LENGTH_SHORT).show()
                            return@setOnClickListener
                        }
                        cur.remove(gid)
                    } else {
                        cur.add(gid)
                    }
                    FluxPrefs.setAddedLangs(this@MainActivity, cur)
                    renderMainShell()
                }
            }
            card.addView(left)
            card.addView(actionBtn)
            col.addView(card)
        }
    }

    private fun renderDictPage(col: LinearLayout, theme: FluxTheme) {
        addLangHeader(col, theme, "Dictionary", "Saved words & shortcuts", "home")

        // 2-tab switcher: Saved Words | Shortcuts
        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 14f, cardBorder())
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14)
            }
        }
        for ((id, lbl) in listOf("words" to "Saved Words", "shortcuts" to "Shortcuts")) {
            val sel = dictSubTab == id
            tabs.addView(TextView(this).apply {
                text = lbl
                textSize = 13.5f
                paint.isFakeBoldText = sel
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor(if (sel) txtMain() else txtMuted()))
                background = if (sel) FluxPrefs.roundedBg(this@MainActivity, if (isUiDark()) "#0A0A0A" else "#FFFFFF", 10f) else null
                setPadding(dp(8), dp(10), dp(8), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { dictSubTab = id; renderMainShell() }
            })
        }
        col.addView(tabs)

        fun redDeleteBtn(onDel: () -> Unit): TextView {
            return TextView(this).apply {
                text = "Delete"
                textSize = 12.5f
                paint.isFakeBoldText = true
                setTextColor(Color.parseColor("#FF8A80"))
                background = FluxPrefs.softRoundedBg(this@MainActivity, FluxPrefs.withAlpha("#E53935", 32), 10f, "#C96A6A", false)
                setPadding(dp(14), dp(7), dp(14), dp(7))
                setOnClickListener { onDel() }
            }
        }

        if (dictSubTab == "words") {
            val inputRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(12)
                }
            }
            val et = EditText(this).apply {
                hint = "Add a personal word..."
                setHintTextColor(Color.parseColor(txtMuted()))
                setTextColor(Color.parseColor(txtMain()))
                textSize = 14f
                background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 12f, cardBorder())
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
            }
            val addBtn = TextView(this).apply {
                text = "Add"
                textSize = 14f
                paint.isFakeBoldText = true
                setTextColor(Color.parseColor(theme.accentText))
                background = FluxPrefs.roundedBg(this@MainActivity, theme.accent, 12f)
                setPadding(dp(18), dp(12), dp(18), dp(12))
                setOnClickListener {
                    val w = et.text.toString().trim()
                    if (w.isNotEmpty()) {
                        val list = FluxPrefs.getPersonalDict(this@MainActivity)
                        if (w !in list) list.add(0, w)
                        FluxPrefs.savePersonalDict(this@MainActivity, list)
                        renderMainShell()
                    }
                }
            }
            inputRow.addView(et)
            inputRow.addView(addBtn)
            col.addView(inputRow)

            for (w in FluxPrefs.getPersonalDict(this)) {
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 14f, cardBorder())
                    setPadding(dp(16), dp(13), dp(12), dp(13))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(10)
                    }
                }
                card.addView(TextView(this).apply {
                    text = w; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain()))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                card.addView(redDeleteBtn {
                    val next = FluxPrefs.getPersonalDict(this@MainActivity).filter { it != w }
                    FluxPrefs.savePersonalDict(this@MainActivity, next)
                    renderMainShell()
                })
                col.addView(card)
            }
        } else {
            val scKey = EditText(this).apply {
                hint = "Shortcut (e.g. omw)"
                setHintTextColor(Color.parseColor(txtMuted()))
                setTextColor(Color.parseColor(txtMain()))
                textSize = 14f
                isSingleLine = true
                background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 12f, cardBorder())
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                }
            }
            col.addView(scKey)

            val expRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(10)
                }
            }
            val scVal = EditText(this).apply {
                hint = "Expands to (e.g. On my way!)"
                setHintTextColor(Color.parseColor(txtMuted()))
                setTextColor(Color.parseColor(txtMain()))
                textSize = 14f
                isSingleLine = true
                background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 12f, cardBorder())
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
            }
            val addScBtn = TextView(this).apply {
                text = "Add"
                textSize = 14f
                paint.isFakeBoldText = true
                setTextColor(Color.parseColor(theme.accentText))
                background = FluxPrefs.roundedBg(this@MainActivity, theme.accent, 12f)
                setPadding(dp(18), dp(12), dp(18), dp(12))
                setOnClickListener {
                    val k = scKey.text.toString().trim().lowercase()
                    val v = scVal.text.toString().trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) {
                        val list = FluxPrefs.getShortcuts(this@MainActivity).filter { it.first.lowercase() != k }.toMutableList()
                        list.add(0, k to v)
                        FluxPrefs.saveShortcuts(this@MainActivity, list)
                        renderMainShell()
                    }
                }
            }
            expRow.addView(scVal)
            expRow.addView(addScBtn)
            col.addView(expRow)

            col.addView(TextView(this).apply {
                text = "Type a shortcut and press Space to auto-expand."
                textSize = 12f
                setTextColor(Color.parseColor(txtMuted()))
                setPadding(dp(2), 0, dp(2), dp(12))
            })

            for ((k, v) in FluxPrefs.getShortcuts(this)) {
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 14f, cardBorder())
                    setPadding(dp(14), dp(12), dp(12), dp(12))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(10)
                    }
                }
                val badge = TextView(this).apply {
                    text = k
                    textSize = 12.5f
                    paint.isFakeBoldText = true
                    setTextColor(Color.parseColor(theme.accent))
                    background = FluxPrefs.softRoundedBg(this@MainActivity, FluxPrefs.withAlpha(theme.accent, 40), 8f)
                    setPadding(dp(9), dp(4), dp(9), dp(4))
                }
                val arrow = TextView(this).apply {
                    text = "  →  "
                    textSize = 13f
                    setTextColor(Color.parseColor(txtMuted()))
                }
                val exp = TextView(this).apply {
                    text = v
                    textSize = 14.5f
                    paint.isFakeBoldText = true
                    setTextColor(Color.parseColor(txtMain()))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                card.addView(badge)
                card.addView(arrow)
                card.addView(exp)
                card.addView(redDeleteBtn {
                    val next = FluxPrefs.getShortcuts(this@MainActivity).filter { it.first != k }
                    FluxPrefs.saveShortcuts(this@MainActivity, next)
                    renderMainShell()
                })
                col.addView(card)
            }
        }
    }

    private fun renderCorrectionsPage(col: LinearLayout, theme: FluxTheme) {
        addLangHeader(col, theme, "Corrections & suggestions", "Auto-correction, spelling & suggestions", "home")

        fun accentSec(label: String): TextView = TextView(this).apply {
            text = label
            textSize = 12.5f
            paint.isFakeBoldText = true
            setTextColor(Color.parseColor(theme.accent))
            setPadding(dp(4), dp(8), 0, dp(10))
        }

        fun corrCard(title: String, sub: String, isOn: Boolean, onToggle: (Boolean) -> Unit): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
                setPadding(dp(16), dp(15), dp(14), dp(15))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(10)
                }
                val left = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) }
                }
                left.addView(TextView(this@MainActivity).apply {
                    text = title; textSize = 15.5f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain()))
                })
                left.addView(TextView(this@MainActivity).apply {
                    text = sub; textSize = 12.5f; setTextColor(Color.parseColor(txtMuted()))
                    setPadding(0, dp(3), 0, 0)
                })
                addView(left)
                addView(makePillToggle(theme, isOn) { v -> onToggle(v); renderMainShell() })
            }
        }

        col.addView(accentSec("Automatic corrections"))
        col.addView(corrCard("Auto-correction", "Correct words while typing", FluxPrefs.isAutoCorrect(this)) { v ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_AUTO_CORRECT, v).apply()
        })
        col.addView(corrCard("Auto-capitalization", "Capitalize the first word of each sentence while using on-screen keyboard", FluxPrefs.isAutoCap(this)) { v ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_AUTO_CAP, v).apply()
        })

        col.addView(accentSec("Spelling & grammar"))
        col.addView(corrCard("Spell check", "Underline misspelled words in red", FluxPrefs.isSpellCheck(this)) { v ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_SPELL_CHECK, v).apply()
        })
        col.addView(corrCard("Grammar check", "Underline grammatical errors in blue", FluxPrefs.isGrammarCheck(this)) { v ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_GRAMMAR_CHECK, v).apply()
        })

        col.addView(accentSec("Suggestions"))
        col.addView(corrCard("Filter offensive words", "Hide offensive words from suggestions", FluxPrefs.isFilterOffensive(this)) { v ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_FILTER_OFFENSIVE, v).apply()
        })
        col.addView(corrCard("Suggestion strip", "Show suggestions and access features", FluxPrefs.isSuggStripOn(this)) { v ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_SUGG_STRIP, v).apply()
        })
        col.addView(corrCard("Word suggestions", "Show in suggestion strip", FluxPrefs.isWordSuggOn(this)) { v ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_WORD_SUGG, v).apply()
        })
        col.addView(corrCard("Next-word suggestions", "Use previous context to make suggestions", FluxPrefs.isNextWordSuggOn(this)) { v ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_NEXT_WORD_SUGG, v).apply()
        })
        col.addView(corrCard("Suggest contacts", "Access information from contacts for suggestions", FluxPrefs.isSuggContactsOn(this)) { v ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_SUGG_CONTACTS, v).apply()
        })
    }

    private fun makePillToggle(theme: FluxTheme, isOn: Boolean, enabled: Boolean = true, onToggle: (Boolean) -> Unit): FrameLayout {
        val track = FrameLayout(this).apply {
            alpha = if (enabled) 1f else 0.42f
            background = FluxPrefs.roundedBg(this@MainActivity, if (isOn) theme.accent else "#CBD5E1", 18f)
            layoutParams = LinearLayout.LayoutParams(dp(50), dp(28))
        }
        val thumb = View(this).apply {
            background = FluxPrefs.roundedBg(this@MainActivity, "#FFFFFF", 99f)
            layoutParams = FrameLayout.LayoutParams(
                dp(22), dp(22),
                if (isOn) (Gravity.END or Gravity.CENTER_VERTICAL) else (Gravity.START or Gravity.CENTER_VERTICAL)
            ).apply { marginStart = dp(3); marginEnd = dp(3) }
        }
        track.addView(thumb)
        if (enabled) {
            track.setOnClickListener {
                val targetOn = !isOn
                val travelPx = dp(22).toFloat()
                val dir = if (targetOn) travelPx else -travelPx
                track.isEnabled = false
                track.background = FluxPrefs.roundedBg(this@MainActivity, if (targetOn) theme.accent else "#CBD5E1", 18f)
                track.animate().cancel()
                thumb.animate().cancel()
                // Track micro-squash
                track.scaleX = 1.05f; track.scaleY = 0.91f
                track.animate().scaleX(1f).scaleY(1f).setDuration(190L)
                    .setInterpolator(android.view.animation.OvershootInterpolator(2.2f)).start()
                // Thumb elastic squash-stretch slide
                thumb.scaleX = 1.32f; thumb.scaleY = 0.72f
                thumb.animate()
                    .translationX(dir)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(200L)
                    .setInterpolator(android.view.animation.OvershootInterpolator(2.4f))
                    .start()
                handler.postDelayed({
                    if (!isFinishing && !isDestroyed) onToggle(targetOn)
                }, 135L)
            }
        }
        return track
    }

    private fun renderThemesPage(col: LinearLayout, theme: FluxTheme) {
        when (themeSubTab) {
            "adjustments" -> {
                val curSize = FluxPrefs.getKeySizePct(this)
                col.addView(makeAdjSliderCard(theme, "Keyboard Size", "Adjust key height", "$curSize%", 50, curSize - 80, { v -> "${80 + v}%" }) { v ->
                    FluxPrefs.prefs(this).edit().putInt(FluxPrefs.KEY_SIZE, 80 + v).apply()
                })

                val shCard = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
                    setPadding(dp(16), dp(14), dp(14), dp(14))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
                }
                val shTxt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
                shTxt.addView(TextView(this).apply { text = "Key Shadow"; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
                shTxt.addView(TextView(this).apply { text = "Show raised bottom edge under each key"; textSize = 12f; setTextColor(Color.parseColor(txtMuted())) })
                shCard.addView(shTxt)
                shCard.addView(makePillToggle(theme, FluxPrefs.hasKeyShadow(this)) { on ->
                    FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_SHADOW, on).apply()
                    renderMainShell()
                })
                col.addView(shCard)

                val bdCard = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
                    setPadding(dp(16), dp(14), dp(14), dp(14))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
                }
                val bdTxt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
                bdTxt.addView(TextView(this).apply { text = "Key Borders"; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
                bdTxt.addView(TextView(this).apply { text = "Turn off to hide the whole keycap border"; textSize = 12f; setTextColor(Color.parseColor(txtMuted())) })
                bdCard.addView(bdTxt)
                bdCard.addView(makePillToggle(theme, FluxPrefs.hasKeyBorders(this)) { on ->
                    FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_BORDERS, on).apply()
                    renderMainShell()
                })
                col.addView(bdCard)

                val rawRad = FluxPrefs.prefs(this).getInt(FluxPrefs.KEY_RADIUS, -1)
                val radLabel = if (rawRad < 0) "Theme" else "${rawRad}dp"
                val radCard = makeAdjSliderCard(theme, "Key Border Radius", "Sharp square to pill round", radLabel, 28, if (rawRad < 0) theme.radiusDp.toInt() else rawRad, { v -> "${v}dp" }) { v ->
                    FluxPrefs.prefs(this).edit().putInt(FluxPrefs.KEY_RADIUS, v).apply()
                }
                val resetBtn = TextView(this).apply {
                    text = "Reset Adjustments"
                    textSize = 13f
                    paint.isFakeBoldText = true
                    setTextColor(Color.parseColor(txtMain()))
                    background = FluxPrefs.roundedBg(this@MainActivity, if (isUiDark()) "#1E1E1E" else "#F0F2F5", 10f, cardBorder())
                    setPadding(dp(16), dp(9), dp(16), dp(9))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
                    setOnClickListener {
                        FluxPrefs.prefs(this@MainActivity).edit()
                            .putInt(FluxPrefs.KEY_SIZE, 100)
                            .putBoolean(FluxPrefs.KEY_SHADOW, true)
                            .putBoolean(FluxPrefs.KEY_BORDERS, true)
                            .putInt(FluxPrefs.KEY_RADIUS, -1)
                            .apply()
                        renderMainShell()
                    }
                }
                radCard.addView(resetBtn)
                col.addView(radCard)
            }
            "typography" -> {
                val upCard = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
                    setPadding(dp(16), dp(16), dp(16), dp(14))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
                }
                val upTop = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                val upTxt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) } }
                upTxt.addView(TextView(this).apply { text = "Add My Font"; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
                upTxt.addView(TextView(this).apply { text = "Upload .ttf, .otf, or .woff2 for Bangla & English"; textSize = 12f; setTextColor(Color.parseColor(txtMuted())) })
                val upBtn = TextView(this).apply {
                    text = "+\nUpload"
                    textSize = 12.5f
                    paint.isFakeBoldText = true
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor(theme.accentText))
                    background = FluxPrefs.roundedBg(this@MainActivity, theme.accent, 12f)
                    setPadding(dp(16), dp(10), dp(16), dp(10))
                    setOnClickListener {
                        try {
                            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "*/*"
                            }
                            startActivityForResult(intent, 901)
                        } catch (_: Throwable) {
                            Toast.makeText(this@MainActivity, "File picker unavailable", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                upTop.addView(upTxt)
                upTop.addView(upBtn)
                upCard.addView(upTop)
                upCard.addView(TextView(this).apply {
                    text = "No custom font loaded yet"
                    textSize = 12f
                    setTextColor(Color.parseColor(txtMuted()))
                    setPadding(0, dp(10), 0, 0)
                })
                col.addView(upCard)

                fun addTypefaceSection(title: String, sample: String, items: List<Triple<String, String, Typeface>>, selectedId: String, onPick: (String) -> Unit) {
                    col.addView(TextView(this).apply {
                        text = title
                        textSize = 15.5f
                        paint.isFakeBoldText = true
                        setTextColor(Color.parseColor(txtMain()))
                        setPadding(dp(2), dp(12), dp(2), dp(8))
                    })
                    val hs = android.widget.HorizontalScrollView(this).apply {
                        isHorizontalScrollBarEnabled = false
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = dp(8)
                        }
                    }
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(dp(2), dp(2), dp(2), dp(2))
                    }
                    for ((fid, fname, tf) in items) {
                        val sel = selectedId == fid
                        val tile = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            gravity = Gravity.CENTER
                            background = FluxPrefs.softRoundedBg(
                                this@MainActivity,
                                if (sel) FluxPrefs.withAlpha(theme.accent, 34) else Color.parseColor(cardColor()),
                                18f,
                                if (sel) theme.accent else cardBorder()
                            )
                            setPadding(dp(16), dp(14), dp(16), dp(12))
                            layoutParams = LinearLayout.LayoutParams(dp(122), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                marginEnd = dp(8)
                            }
                            setOnClickListener { onPick(fid) }
                        }
                        tile.addView(TextView(this).apply {
                            text = sample
                            textSize = 20f
                            typeface = tf
                            gravity = Gravity.CENTER
                            setTextColor(Color.parseColor(if (sel) theme.accent else txtMain()))
                        })
                        tile.addView(TextView(this).apply {
                            text = fname
                            textSize = 11.5f
                            gravity = Gravity.CENTER
                            maxLines = 1
                            paint.isFakeBoldText = sel
                            setTextColor(Color.parseColor(if (sel) theme.accent else txtMuted()))
                            setPadding(0, dp(6), 0, 0)
                        })
                        row.addView(tile)
                    }
                    hs.addView(row)
                    col.addView(hs)
                }

                addTypefaceSection(
                    "Typeface (English)",
                    "Aa 12",
                    listOf(
                        Triple("system", "System", FluxPrefs.resolveTypefaceEn("system")),
                        Triple("serif", "Classic Serif", FluxPrefs.resolveTypefaceEn("serif")),
                        Triple("vanilla", "Vanilla", FluxPrefs.resolveTypefaceEn("vanilla")),
                        Triple("typewriter", "Typewriter", FluxPrefs.resolveTypefaceEn("typewriter"))
                    ),
                    FluxPrefs.getFontStyleEn(this)
                ) { fid ->
                    FluxPrefs.prefs(this).edit().putString(FluxPrefs.KEY_FONT_EN, fid).apply()
                    renderMainShell()
                }

                addTypefaceSection(
                    "Typeface (Bangla)",
                    "অআ ১২",
                    listOf(
                        Triple("system", "System", FluxPrefs.resolveTypefaceBn("system")),
                        Triple("classic_bn", "Classic Bangla", FluxPrefs.resolveTypefaceBn("classic_bn")),
                        Triple("koi", "Koi", FluxPrefs.resolveTypefaceBn("koi")),
                        Triple("mono_bn", "Bangla Mono", FluxPrefs.resolveTypefaceBn("mono_bn"))
                    ),
                    FluxPrefs.getFontStyleBn(this)
                ) { fid ->
                    FluxPrefs.prefs(this).edit().putString(FluxPrefs.KEY_FONT_BN, fid).apply()
                    renderMainShell()
                }
            }
            "animations" -> {
                val popOn = FluxPrefs.isPopupOn(this)
                val popCard = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
                    setPadding(dp(16), dp(14), dp(14), dp(14))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
                }
                val popTxt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
                popTxt.addView(TextView(this).apply { text = "Key Pop-up Animation"; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
                popTxt.addView(TextView(this).apply { text = "Show animated bubble when tapping a key"; textSize = 12f; setTextColor(Color.parseColor(txtMuted())) })
                popCard.addView(popTxt)
                popCard.addView(makePillToggle(theme, popOn) { on ->
                    FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_POPUP, on).apply()
                    renderMainShell()
                })
                col.addView(popCard)

                val hs = android.widget.HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(4)
                        bottomMargin = dp(12)
                    }
                }
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(dp(2), dp(2), dp(2), dp(2))
                }
                val styles = listOf(
                    "rounded" to "Rounded",
                    "square" to "Square",
                    "fluid" to "Fluid",
                    "burst" to "Burst"
                )
                for ((sid, sname) in styles) {
                    val sel = FluxPrefs.getPopupStyle(this) == sid
                    val tile = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        alpha = if (popOn) 1f else 0.42f
                        background = FluxPrefs.softRoundedBg(
                            this@MainActivity,
                            if (sel && popOn) FluxPrefs.withAlpha(theme.accent, 34) else Color.parseColor(cardColor()),
                            18f,
                            if (sel && popOn) theme.accent else cardBorder()
                        )
                        setPadding(dp(18), dp(14), dp(18), dp(14))
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            marginEnd = dp(8)
                        }
                        if (popOn) setOnClickListener {
                            FluxPrefs.prefs(this@MainActivity).edit().putString(FluxPrefs.KEY_POPUP_STYLE, sid).apply()
                            renderMainShell()
                            val host = previewOverlayHost
                            host?.post {
                                try { showPreviewPopupAnim(theme, sid) } catch (_: Throwable) {}
                            }
                        }
                    }
                    tile.addView(TextView(this).apply {
                        text = sname
                        textSize = 14f
                        maxLines = 1
                        paint.isFakeBoldText = sel && popOn
                        setTextColor(Color.parseColor(if (sel && popOn) theme.accent else txtMain()))
                    })
                    row.addView(tile)
                }
                hs.addView(row)
                col.addView(hs)
            }
            else -> {
                // 2-column grid of joined 4-swatch theme cards matching screenshot 1
                val grid = GridLayout(this).apply { columnCount = 2 }
                for (t in FluxPrefs.THEMES) {
                    val sel = t.id == theme.id
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, if (sel) theme.accent else cardBorder(), if (sel) 2f else 1f)
                        setPadding(dp(12), dp(12), dp(12), dp(12))
                        layoutParams = GridLayout.LayoutParams().apply {
                            width = 0; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                            setMargins(dp(4), dp(4), dp(4), dp(4))
                        }
                        setOnClickListener {
                            FluxPrefs.prefs(this@MainActivity).edit()
                                .putString(FluxPrefs.KEY_THEME, t.id)
                                .putInt(FluxPrefs.KEY_RADIUS, -1)
                                .apply()
                            renderMainShell()
                        }
                    }
                    // Joined 4-color horizontal strip
                    val strip = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)).apply { bottomMargin = dp(10) }
                        background = FluxPrefs.roundedBg(this@MainActivity, t.swatches.first(), 10f)
                        clipToOutline = true
                    }
                    for (sw in t.swatches) {
                        strip.addView(View(this).apply {
                            setBackgroundColor(Color.parseColor(sw))
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                        })
                    }
                    val foot = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                    foot.addView(TextView(this).apply {
                        text = t.name; textSize = 13f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain()))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    if (sel) {
                        foot.addView(TextView(this).apply {
                            text = "✓"; textSize = 14f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain()))
                        })
                    }
                    card.addView(strip)
                    card.addView(foot)
                    grid.addView(card)
                }
                col.addView(grid)
            }
        }
    }

    private fun makeAdjSliderCard(theme: FluxTheme, title: String, sub: String, badgeVal: String, maxVal: Int, curVal: Int, fmt: (Int) -> String, onChange: (Int) -> Unit): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(8)) }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        left.addView(TextView(this).apply { text = title; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
        left.addView(TextView(this).apply { text = sub; textSize = 12f; setTextColor(Color.parseColor(txtMuted())) })
        val badge = TextView(this).apply {
            text = badgeVal; textSize = 12f; paint.isFakeBoldText = true
            setTextColor(Color.parseColor(theme.accent))
            background = FluxPrefs.softRoundedBg(this@MainActivity, FluxPrefs.withAlpha(theme.accent, 38), 14f)
            setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        top.addView(left)
        top.addView(badge)
        card.addView(top)
        card.addView(SeekBar(this).apply {
            max = maxVal
            progress = curVal.coerceIn(0, maxVal)
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(theme.accent))
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(theme.accent))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) { badge.text = fmt(p); onChange(p) }
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) { renderMainShell() }
            })
        })
        return card
    }

    private fun showPreviewPopupAnim(theme: FluxTheme, style: String) {
        try {
            if (isFinishing || isDestroyed) return
            val anchor = previewSampleKey ?: return
            if (!anchor.isAttachedToWindow || anchor.width <= 0 || anchor.height <= 0) return
            val decor = previewOverlayHost ?: return
            val loc = IntArray(2)
            val dLoc = IntArray(2)
            anchor.getLocationInWindow(loc)
            decor.getLocationInWindow(dLoc)

            val rad = when (style) {
                "square" -> 5f
                "fluid" -> 18f
                else -> 32f
            }
            val sizePx = dp(48)
            val leftPos = (loc[0] - dLoc[0]) + (anchor.width - sizePx) / 2
            val topPos = ((loc[1] - dLoc[1]) - sizePx - dp(6)).coerceAtLeast(dp(8))
            val isBn = previewLang in listOf("avro", "probhat", "jatiyo")
            val pv = TextView(this).apply {
                text = previewSampleLabel
                textSize = 22f
                typeface = FluxPrefs.getTypefaceForLang(this@MainActivity, isBn)
                paint.isFakeBoldText = true
                gravity = Gravity.CENTER
                elevation = dp(20).toFloat()
                setTextColor(Color.parseColor(theme.accentText))
                background = FluxPrefs.roundedBg(this@MainActivity, theme.accent, rad)
                pivotX = sizePx / 2f
                pivotY = sizePx.toFloat()
                layoutParams = FrameLayout.LayoutParams(sizePx, sizePx).apply {
                    leftMargin = leftPos
                    topMargin = topPos
                }
            }
            var burstRing: View? = null
            if (style == "burst") {
                burstRing = View(this).apply {
                    elevation = dp(18).toFloat()
                    background = FluxPrefs.roundedBg(this@MainActivity, "#00000000", 36f, theme.accent, 2.5f)
                    layoutParams = FrameLayout.LayoutParams(sizePx, sizePx).apply {
                        leftMargin = leftPos
                        topMargin = topPos
                    }
                    scaleX = 0.7f; scaleY = 0.7f; alpha = 0.95f
                }
                decor.addView(burstRing)
                burstRing.animate().scaleX(1.65f).scaleY(1.65f).alpha(0f).setDuration(300L).start()
            }
            decor.addView(pv)
            when (style) {
                "square" -> {
                    pv.scaleX = 0.88f; pv.scaleY = 0.88f; pv.translationY = dp(4).toFloat(); pv.alpha = 0.7f
                    pv.animate().scaleX(1f).scaleY(1f).translationY(0f).alpha(1f).setDuration(90L).start()
                }
                "fluid" -> {
                    pv.scaleX = 0.5f; pv.scaleY = 1.25f; pv.translationY = dp(16).toFloat()
                    pv.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(240L)
                        .setInterpolator(android.view.animation.OvershootInterpolator(2.2f)).start()
                }
                "burst" -> {
                    pv.scaleX = 0.55f; pv.scaleY = 0.55f; pv.alpha = 0.75f
                    pv.animate().scaleX(1.22f).scaleY(1.22f).alpha(1f).setDuration(110L)
                        .withEndAction {
                            try {
                                if (pv.isAttachedToWindow) pv.animate().scaleX(1f).scaleY(1f).setDuration(100L).start()
                            } catch (_: Throwable) {}
                        }.start()
                }
                else -> {
                    pv.scaleX = 0.74f; pv.scaleY = 0.74f; pv.translationY = dp(8).toFloat(); pv.alpha = 0.85f
                    pv.animate().scaleX(1f).scaleY(1f).translationY(0f).alpha(1f).setDuration(130L)
                        .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
                }
            }
            handler.postDelayed({
                try {
                    pv.animate().cancel()
                    decor.removeView(pv)
                    burstRing?.let { it.animate().cancel(); decor.removeView(it) }
                } catch (_: Throwable) {}
            }, 620L)
        } catch (_: Throwable) {}
    }
    private fun buildMiniKeyboardPreview(theme: FluxTheme): LinearLayout {
        val borders = FluxPrefs.hasKeyBorders(this)
        val shadow = FluxPrefs.hasKeyShadow(this)
        val radius = FluxPrefs.getKeyRadiusDp(this)
        val scale = FluxPrefs.getKeySizePct(this) / 100f
        val largeTxt = FluxPrefs.isLargeKeyText(this)
        val showNumRow = FluxPrefs.showNumberRow(this)
        val showArrows = FluxPrefs.showArrowKeys(this)
        val useGlobe = FluxPrefs.showGlobeKey(this)
        val showHints = FluxPrefs.isTouchHoldSym(this) || FluxPrefs.showLpSymbols(this)
        val isCopperRing = theme.id == "copper-leather"
        val curLang = if (activeTab == "themes") previewLang else FluxPrefs.getActiveLang(this)
        val isBnNow = curLang in listOf("avro", "probhat", "jatiyo")
        val tf = FluxPrefs.getTypefaceForLang(this, isBnNow)
        val kh = dp((49f * scale).toInt()).coerceIn(dp(34), dp(68))

        fun kcBg(bgHex: String, isSpecialKey: Boolean = false): android.graphics.drawable.Drawable? {
            if (!borders) return null
            val bHex = if (isCopperRing) theme.keyBorder else if (isSpecialKey || !bgHex.equals(theme.keyBg, true)) bgHex else theme.keyBorder
            return FluxPrefs.keycapBg(
                this@MainActivity,
                bgHex,
                radius,
                bHex,
                FluxPrefs.shadowForBg(theme, bgHex),
                shadow,
                if (isCopperRing) 1.2f else 0.9f
            )
        }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setBackgroundColor(Color.parseColor(theme.shellBg))
            setPadding(dp(3), dp(4), dp(3), dp(8))
        }

        // Optional Number Row (live sync with Settings -> Number row!)
        if (showNumRow) {
            val nums = if (isBnNow) listOf("১","২","৩","৪","৫","৬","৭","৮","৯","০") else listOf("1","2","3","4","5","6","7","8","9","0")
            val numRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                setPadding(0, 0, 0, dp(4))
            }
            val nKeysEn = listOf("1","2","3","4","5","6","7","8","9","0")
            for ((ni, n) in nums.withIndex()) {
                val pal = theme.perKey[nKeysEn[ni]]
                val nBg = pal?.first ?: theme.keyBg
                val nFg = pal?.second ?: theme.keyText
                numRow.addView(TextView(this).apply {
                    text = n
                    textSize = if (largeTxt) 14f else 12f
                    typeface = tf
                    gravity = Gravity.CENTER
                    setTextColor(if (borders) Color.parseColor(nFg) else FluxPrefs.borderlessTextColor(theme, nBg))
                    background = kcBg(nBg, false)
                    elevation = if (borders && shadow) dp(1).toFloat() else 0f
                    layoutParams = LinearLayout.LayoutParams(0, dp((26f * scale).toInt()).coerceIn(dp(22), dp(34)), 1f).apply { marginStart = dp(1); marginEnd = dp(1) }
                })
            }
            box.addView(numRow)
        }

        val rows = when (curLang) {
            "probhat" -> listOf(listOf("দ","ূ","ী","র","ট","এ","ু","ি","ও","প"), listOf("া","স","ড","ত","গ","হ","জ","ক","ল"), listOf("⇧","য়","শ","চ","আ","ব","ন","ম","⌫"))
            "jatiyo" -> listOf(listOf("ঙ","য","ড","প","ট","চ","জ","হ","গ","ড়"), listOf("ৃ","ু","ি","ব","্","া","ক","ত","দ"), listOf("⇧","ঁ","ো","ে","র","ন","স","ম","⌫"))
            else -> listOf(listOf("q","w","e","r","t","y","u","i","o","p"), listOf("a","s","d","f","g","h","j","k","l"), listOf("⇧","z","x","c","v","b","n","m","⌫"))
        }
        val numHints = mapOf("q" to "1","w" to "2","e" to "3","r" to "4","t" to "5","y" to "6","u" to "7","i" to "8","o" to "9","p" to "0",
                             "a" to "@","s" to "#","d" to "&","f" to "*","g" to "-","h" to "!","j" to "?","k" to "(","l" to ")")

        val enPosRows = listOf(
            listOf("q","w","e","r","t","y","u","i","o","p"),
            listOf("a","s","d","f","g","h","j","k","l"),
            listOf("⇧","z","x","c","v","b","n","m","⌫")
        )
        for ((i, r) in rows.withIndex()) {
            val rl = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                setPadding(if (i == 1) dp(12) else 0, 0, if (i == 1) dp(12) else 0, dp(4))
            }
            for ((ci, k) in r.withIndex()) {
                val isSpec = k == "⇧" || k == "⌫"
                val posK = enPosRows.getOrNull(i)?.getOrNull(ci)
                val pal = theme.perKey[k] ?: posK?.let { theme.perKey[it] }
                val bg = when { isSpec -> if (k == "⇧") theme.specialBg else theme.accent; pal != null -> pal.first; else -> theme.keyBg }
                val fg = when { isSpec -> if (k == "⇧") theme.specialText else theme.accentText; pal != null -> pal.second; else -> theme.keyText }
                val cell = FrameLayout(this).apply {
                    background = kcBg(bg, isSpec)
                    elevation = if (borders && shadow) dp(2).toFloat() else 0f
                    layoutParams = LinearLayout.LayoutParams(0, kh, if (isSpec) 1.45f else 1f).apply { marginStart = dp(1); marginEnd = dp(1) }
                    setOnClickListener {
                        if (!isSpec && dockOpen) { dockDraft += k; refreshDockDraftUi(); return@setOnClickListener }
                        if (k == "⌫" && dockOpen && dockDraft.isNotEmpty()) { dockDraft = dockDraft.dropLast(1); refreshDockDraftUi(); return@setOnClickListener }
                        if (!isSpec && FluxPrefs.isPopupOn(this@MainActivity)) {
                            val style = FluxPrefs.getPopupStyle(this@MainActivity)
                            val rad = when (style) { "square" -> 4f; "fluid", "burst" -> 22f; else -> 12f }
                            val pv = TextView(this@MainActivity).apply {
                                text = k; textSize = 20f; paint.isFakeBoldText = true; gravity = Gravity.CENTER
                                setTextColor(Color.parseColor(theme.accentText))
                                background = FluxPrefs.roundedBg(this@MainActivity, theme.accent, rad)
                            }
                            val pop = android.widget.PopupWindow(pv, dp(44), dp(44), false)
                            try {
                                pop.showAsDropDown(this, (width - dp(44)) / 2, -(height + dp(46)))
                                handler.postDelayed({ try { pop.dismiss() } catch (_: Throwable) {} }, 220)
                            } catch (_: Throwable) {}
                        }
                    }
                }
                cell.addView(TextView(this).apply {
                    text = k
                    textSize = if (isSpec) (if (largeTxt) 16f else 14f) else (if (largeTxt) 17.5f else 15f)
                    typeface = tf; gravity = Gravity.CENTER
                    setTextColor(if (borders) Color.parseColor(fg) else FluxPrefs.borderlessTextColor(theme, bg))
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                })
                if (showHints && curLang in listOf("en", "en_uk", "avro") && numHints.containsKey(k)) {
                    cell.addView(TextView(this).apply {
                        text = numHints[k]; textSize = 7.5f; alpha = 0.72f; paint.isFakeBoldText = true; setTextColor(if (borders) Color.parseColor(fg) else FluxPrefs.borderlessTextColor(theme, bg))
                        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
                            topMargin = dp(1); rightMargin = dp(3)
                        }
                    })
                }
                if (i == 1 && ci == 4) { previewSampleKey = cell; previewSampleLabel = k }
                rl.addView(cell)
            }
            box.addView(rl)
        }

        // Bottom row — exact match to live keyboard colors, 3D keycapBg, Bangla labels, Globe/Emoji setting!
        val bot = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        bot.addView(TextView(this).apply {
            text = if (isBnNow) "?১২৩" else "?123"
            textSize = if (largeTxt) 11.5f else 10.5f; typeface = tf; gravity = Gravity.CENTER
            setTextColor(if (borders) Color.parseColor(theme.specialText) else FluxPrefs.borderlessTextColor(theme, theme.specialBg))
            background = kcBg(theme.specialBg, true)
            layoutParams = LinearLayout.LayoutParams(0, kh, 1.35f).apply { marginEnd = dp(2) }
        })
        bot.addView(ImageView(this).apply {
            setImageDrawable(FluxIcons.get(this@MainActivity, if (useGlobe) "globe" else "emoji", if (borders) Color.parseColor(theme.specialText) else FluxPrefs.borderlessTextColor(theme, theme.specialBg)))
            setPadding(dp(7), dp(7), dp(7), dp(7))
            background = kcBg(theme.specialBg, true)
            layoutParams = LinearLayout.LayoutParams(0, kh, 1f).apply { marginEnd = dp(2) }
        })
        if (useGlobe) {
            val cWrap = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = kcBg(theme.specialBg, true)
                layoutParams = LinearLayout.LayoutParams(0, kh, 0.9f).apply { marginEnd = dp(2) }
            }
            cWrap.addView(TextView(this).apply {
                text = ","
                textSize = 15f; paint.isFakeBoldText = true; includeFontPadding = false
                gravity = Gravity.CENTER
                setTextColor(if (borders) Color.parseColor(theme.specialText) else FluxPrefs.borderlessTextColor(theme, theme.specialBg))
            })
            cWrap.addView(ImageView(this).apply {
                setImageDrawable(FluxIcons.get(this@MainActivity, "emoji", if (borders) Color.parseColor(theme.specialText) else FluxPrefs.borderlessTextColor(theme, theme.specialBg)))
                alpha = 0.72f
                layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply { bottomMargin = dp(2) }
            })
            bot.addView(cWrap)
        } else {
            bot.addView(TextView(this).apply {
                text = ","
                textSize = 20f; paint.isFakeBoldText = true; includeFontPadding = false
                setPadding(0, 0, 0, dp(4)); gravity = Gravity.CENTER
                setTextColor(if (borders) Color.parseColor(theme.specialText) else FluxPrefs.borderlessTextColor(theme, theme.specialBg))
                background = kcBg(theme.specialBg, true)
                layoutParams = LinearLayout.LayoutParams(0, kh, 0.9f).apply { marginEnd = dp(2) }
            })
        }
        bot.addView(TextView(this).apply {
            text = FluxPrefs.langLabel(curLang)
            textSize = if (largeTxt) 12.5f else 11f; typeface = tf; gravity = Gravity.CENTER
            setTextColor(if (borders) Color.parseColor(theme.spaceText) else FluxPrefs.borderlessTextColor(theme, theme.spaceBg))
            background = kcBg(theme.spaceBg, true)
            layoutParams = LinearLayout.LayoutParams(0, kh, 3.3f).apply { marginEnd = dp(2) }
        })
        bot.addView(TextView(this).apply {
            text = if (isBnNow) "।" else "."
            textSize = if (isBnNow) 15f else 17f; paint.isFakeBoldText = true; typeface = tf; gravity = Gravity.CENTER
            setTextColor(if (borders) Color.parseColor(theme.specialText) else FluxPrefs.borderlessTextColor(theme, theme.specialBg))
            background = kcBg(theme.specialBg, true)
            layoutParams = LinearLayout.LayoutParams(0, kh, 0.9f).apply { marginEnd = dp(2) }
        })
        bot.addView(TextView(this).apply {
            text = "↵"; textSize = 14f; typeface = tf; gravity = Gravity.CENTER
            setTextColor(if (borders) Color.parseColor(theme.accentText) else FluxPrefs.borderlessTextColor(theme, theme.accent))
            background = kcBg(theme.accent, true)
            layoutParams = LinearLayout.LayoutParams(0, kh, 1.35f)
        })
        box.addView(bot)

        // Optional Arrow Keys Row (live sync with Settings -> Arrow keys!)
        if (showArrows) {
            val aRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, 0)
            }
            for (ar in listOf("←", "↑", "↓", "→")) {
                aRow.addView(TextView(this).apply {
                    text = ar; textSize = 13f; gravity = Gravity.CENTER
                    setTextColor(if (borders) Color.parseColor(theme.specialText) else FluxPrefs.borderlessTextColor(theme, theme.specialBg))
                    background = kcBg(theme.specialBg, true)
                    layoutParams = LinearLayout.LayoutParams(0, dp(26), 1f).apply { marginStart = dp(2); marginEnd = dp(2) }
                })
            }
            box.addView(aRow)
        }
        return box
    }

    private fun renderSettingsPage(col: LinearLayout, theme: FluxTheme) {
        // Header with Flux Board logo, title, subtitle & active layout pill badge
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(16))
        }
        hdr.addView(ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) }
        })
        val htc = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        htc.addView(TextView(this).apply { text = "Settings"; textSize = 20f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
        htc.addView(TextView(this).apply { text = "Sound, vibration & preferences"; textSize = 12f; setTextColor(Color.parseColor(txtMuted())) })
        val badgeLabel = when (FluxPrefs.getActiveLang(this)) {
            "avro" -> "অভ্র"
            "jatiyo" -> "জাতীয়"
            "probhat" -> "প্রভাত"
            "en_uk" -> "EN-UK"
            else -> "EN-US"
        }
        val badge = TextView(this).apply {
            text = badgeLabel; textSize = 12f; paint.isFakeBoldText = true
            setTextColor(Color.parseColor(theme.accent))
            background = FluxPrefs.softRoundedBg(this@MainActivity, FluxPrefs.withAlpha(theme.accent, 38), 16f, null, false)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        hdr.addView(htc)
        hdr.addView(badge)
        col.addView(hdr)

        fun accentSec(label: String): TextView = TextView(this).apply {
            text = label
            textSize = 12.5f
            paint.isFakeBoldText = true
            setTextColor(Color.parseColor(theme.accent))
            setPadding(dp(4), dp(10), 0, dp(8))
        }

        val sndLabel = if (FluxPrefs.isSoundOn(this)) {
            val st = when (FluxPrefs.getSoundStyle(this)) {
                "pop" -> "Bubble Pop"
                "typewriter" -> "Mechanical"
                "soft" -> "Muted Soft"
                else -> "Tactile Click"
            }
            "Sound: $st (${FluxPrefs.getSoundVolPct(this)}%)"
        } else "Sound: OFF"
        val vibLabel = if (FluxPrefs.isVibrateOn(this)) "Vibration: ${FluxPrefs.getVibrateMs(this)}ms" else "Vibration: OFF"

        col.addView(accentSec("Input & typing"))
        col.addView(menuCard("textedit", "Typing", "Spacing, cursor & quick delete") { activeDimSheet = "typing"; renderMainShell() })
        val gSub = if (FluxPrefs.isGestureTyping(this)) "Glide typing ON" else {
            val parts = mutableListOf<String>()
            if (FluxPrefs.isSlideLeftDelete(this)) parts.add("Slide ← Backspace")
            if (FluxPrefs.isSlideRightSpace(this)) parts.add("Slide → Space")
            if (parts.isEmpty()) "All slide options OFF" else parts.joinToString(" | ")
        }
        col.addView(menuCard("dict", "Gesture Typing", gSub) { activeDimSheet = "gesture"; renderMainShell() })

        col.addView(accentSec("Keys & media"))
        col.addView(menuCard("keyboard", "Layout & keys", "Number row, arrows & key size") { activeDimSheet = "layout"; renderMainShell() })
        col.addView(menuCard("emoji", "Emoji", "Fast-access row, key & predictions") { activeDimSheet = "emoji"; renderMainShell() })
        col.addView(menuCard("mic", "Rich input", "Voice typing & quick clipboard") { activeDimSheet = "rich"; renderMainShell() })

        col.addView(accentSec("Feedback"))
        col.addView(menuCard("settings", "Haptics & Sound", "$sndLabel | $vibLabel") { activeDimSheet = "haptics"; renderMainShell() })

        col.addView(accentSec("App & system"))

        // Theme Mode card with icon + subtitle + 3 rounded pills (System | Light | Dark)
        val curMode = FluxPrefs.getAppMode(this)
        val modeSub = when (curMode) {
            "light" -> "Always light mode"
            "dark" -> "Always AMOLED dark mode"
            else -> "Follows device setting"
        }
        val modeCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        val modeTop = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(12)) }
        modeTop.addView(ImageView(this).apply {
            setImageDrawable(FluxIcons.get(this@MainActivity, "theme", Color.parseColor(txtMain())))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = FluxPrefs.roundedBg(this@MainActivity, if (isUiDark()) "#222222" else "#F0F2F5", 12f)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) }
        })
        val mtc = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        mtc.addView(TextView(this).apply { text = "Theme Mode"; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
        mtc.addView(TextView(this).apply { text = modeSub; textSize = 12f; setTextColor(Color.parseColor(txtMuted())) })
        modeTop.addView(mtc)
        modeCard.addView(modeTop)

        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((mId, mLabel) in listOf("system" to "System", "light" to "Light", "dark" to "Dark")) {
            val sel = curMode == mId
            modeRow.addView(TextView(this).apply {
                text = mLabel; textSize = 13f; paint.isFakeBoldText = sel; gravity = Gravity.CENTER
                setTextColor(Color.parseColor(if (sel) theme.accentText else txtMain()))
                background = FluxPrefs.roundedBg(this@MainActivity, if (sel) theme.accent else (if (isUiDark()) "#0E0E0E" else "#F0F2F5"), 12f, if (sel) null else cardBorder())
                setPadding(dp(6), dp(11), dp(6), dp(11))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(3); marginEnd = dp(3) }
                setOnClickListener { FluxPrefs.prefs(this@MainActivity).edit().putString(FluxPrefs.KEY_APP_MODE, mId).apply(); renderMainShell() }
            })
        }
        modeCard.addView(modeRow)
        col.addView(modeCard)

        // Software Updates card with inline accent "Check for updates" pill button
        val updCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        updCard.addView(ImageView(this).apply {
            setImageDrawable(FluxIcons.get(this@MainActivity, "refresh", Color.parseColor(txtMain())))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = FluxPrefs.roundedBg(this@MainActivity, if (isUiDark()) "#222222" else "#F0F2F5", 12f)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) }
        })
        val utc = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        }
        utc.addView(TextView(this).apply { text = "Software Updates"; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
        utc.addView(TextView(this).apply { text = "Current version $currentVersion"; textSize = 12f; setTextColor(Color.parseColor(txtMuted())) })
        val checkBtn = TextView(this).apply {
            text = "Check for updates"
            textSize = 12.5f
            paint.isFakeBoldText = true
            setTextColor(Color.parseColor(theme.accentText))
            background = FluxPrefs.roundedBg(this@MainActivity, theme.accent, 22f)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener { checkGitHubRelease(true) }
        }
        updCard.addView(utc)
        updCard.addView(checkBtn)
        col.addView(updCard)

        // About Flux Board row (opens floating About sheet matching 1000123066.jpg, no Release section)
        col.addView(menuCard("info", "About Flux Board", "Developer credits & info") {
            activeDimSheet = "about"; renderMainShell()
        })
    }

    private fun renderSetAbout(col: LinearLayout, theme: FluxTheme) {
        addSettingsBackHeader(col, "About Flux Board", "Developer credits & info.")
        buildAboutSheetContent(col, theme)
    }

    private fun buildAboutSheetContent(body: LinearLayout, theme: FluxTheme) {
        body.addView(TextView(this).apply {
            text = "DEVELOPER"
            textSize = 11f
            paint.isFakeBoldText = true
            letterSpacing = 0.08f
            setTextColor(Color.parseColor(txtMuted()))
            setPadding(dp(4), dp(4), dp(4), dp(8))
        })

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 18f, cardBorder())
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val devRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(10))
        }
        devRow.addView(ImageView(this).apply {
            setImageDrawable(FluxIcons.get(this@MainActivity, "dict", Color.parseColor(txtMain())))
            setPadding(dp(9), dp(9), dp(9), dp(9))
            background = FluxPrefs.roundedBg(this@MainActivity, if (isUiDark()) "#222222" else "#F0F2F5", 12f)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(12) }
        })
        devRow.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@MainActivity).apply { text = "Samin Mahmoud"; textSize = 15.5f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
            addView(TextView(this@MainActivity).apply { text = "Developer & Designer"; textSize = 12.5f; setTextColor(Color.parseColor(txtMuted())); setPadding(0, dp(2), 0, 0) })
        })
        card.addView(devRow)

        card.addView(View(this).apply {
            setBackgroundColor(Color.parseColor(cardBorder()))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply { topMargin = dp(2); bottomMargin = dp(2) }
        })

        val ghRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(8))
            setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/saminmahmud05")))
            }
        }
        ghRow.addView(ImageView(this).apply {
            setImageDrawable(FluxIcons.get(this@MainActivity, "github", Color.parseColor(txtMain())))
            setPadding(dp(9), dp(9), dp(9), dp(9))
            background = FluxPrefs.roundedBg(this@MainActivity, if (isUiDark()) "#222222" else "#F0F2F5", 12f)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(12) }
        })
        ghRow.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@MainActivity).apply { text = "GitHub"; textSize = 15.5f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
            addView(TextView(this@MainActivity).apply { text = "github.com/saminmahmud05"; textSize = 12.5f; setTextColor(Color.parseColor(txtMuted())); setPadding(0, dp(2), 0, 0) })
        })
        ghRow.addView(TextView(this).apply {
            text = "↗"
            textSize = 16f
            setTextColor(Color.parseColor(txtMuted()))
            setPadding(dp(8), 0, dp(4), 0)
        })
        card.addView(ghRow)
        body.addView(card)

        body.addView(TextView(this).apply {
            text = "PRIVACY"
            textSize = 11f
            paint.isFakeBoldText = true
            letterSpacing = 0.08f
            setTextColor(Color.parseColor(txtMuted()))
            setPadding(dp(4), dp(14), dp(4), dp(8))
        })
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 18f, cardBorder())
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(TextView(this@MainActivity).apply {
                text = "Your typing, dictionary, shortcuts, and clipboard stay on your device. Password fields disable suggestions, clipboard sync, pop-ups, and voice typing. Only optional Translate (Google), GIF/Sticker previews (Giphy/GitHub), and update checks (GitHub Releases) use HTTPS."
                textSize = 12f
                lineHeight = dp(18)
                setTextColor(Color.parseColor(txtMuted()))
            })
        })

        body.addView(TextView(this).apply {
            text = "© 2026 Flux Board"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(txtMuted()))
            setPadding(0, dp(18), 0, dp(6))
        })
    }

    private fun buildActiveDimSheet(theme: FluxTheme): FrameLayout {
        val backdrop = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#B3000000"))
            isClickable = true
            isFocusable = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { activeDimSheet = null; renderMainShell() }
        }

        val sheetTitle = when (activeDimSheet) {
            "gesture" -> "Gesture Typing"
            "layout" -> "Layout & keys"
            "emoji" -> "Emoji"
            "rich" -> "Rich input"
            "haptics" -> "Haptics & Sound"
            "about" -> "About Flux Board"
            else -> "Typing"
        }
        val sheetSub = when (activeDimSheet) {
            "gesture" -> "Choose glide typing or slide actions on keys."
            "layout" -> "Number row, arrows & key sizing."
            "emoji" -> "Predictions, emoji key & style."
            "rich" -> "Voice typing & clipboard suggestions."
            "haptics" -> "Configure key press sound and vibration feedback."
            "about" -> "Developer credits & info."
            else -> "Spacing, cursor & quick delete."
        }

        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = FluxPrefs.roundedBg(this@MainActivity, if (isUiDark()) "#0A0A0A" else "#FFFFFF", 24f, cardBorder())
            setPadding(dp(18), dp(18), dp(18), dp(14))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply {
                leftMargin = dp(14); rightMargin = dp(14)
                topMargin = dp(48); bottomMargin = dp(24)
            }
        }

        // Header: Title + subtitle + rounded-square X button
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(2), dp(12))
        }
        val htc = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        htc.addView(TextView(this).apply {
            text = sheetTitle; textSize = 20f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain()))
        })
        htc.addView(TextView(this).apply {
            text = sheetSub; textSize = 12.5f; setTextColor(Color.parseColor(txtMuted()))
            setPadding(0, dp(2), 0, 0)
        })
        val closeBtn = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 12f, cardBorder())
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(FluxIcons.get(this@MainActivity, "close", Color.parseColor(txtMain())))
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            })
            setOnClickListener { activeDimSheet = null; renderMainShell() }
        }
        hdr.addView(htc)
        hdr.addView(closeBtn)
        sheet.addView(hdr)

        sheet.addView(View(this).apply {
            setBackgroundColor(Color.parseColor(cardBorder()))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply { bottomMargin = dp(8) }
        })

        val scroll = ElasticScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        when (activeDimSheet) {
            "gesture" -> renderSetGesture(body, theme)
            "layout" -> renderSetLayout(body, theme)
            "emoji" -> renderSetEmoji(body, theme)
            "rich" -> renderSetRich(body, theme)
            "haptics" -> renderSetHaptics(body, theme)
            "about" -> buildAboutSheetContent(body, theme)
            else -> renderSetTyping(body, theme)
        }

        scroll.addView(body)
        sheet.addView(scroll)
        backdrop.addView(sheet)
        return backdrop
    }

    private fun renderSetTyping(col: LinearLayout, theme: FluxTheme) {
        fun accentSec(label: String): TextView = TextView(this).apply {
            text = label
            textSize = 12.5f
            paint.isFakeBoldText = true
            setTextColor(Color.parseColor(theme.accent))
            setPadding(dp(4), dp(8), 0, dp(8))
        }
        fun optCard(title: String, sub: String, isOn: Boolean, onToggle: (Boolean) -> Unit): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
                setPadding(dp(16), dp(14), dp(14), dp(14))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
                val l = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) }
                }
                l.addView(TextView(this@MainActivity).apply { text = title; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
                l.addView(TextView(this@MainActivity).apply { text = sub; textSize = 12f; setTextColor(Color.parseColor(txtMuted())); setPadding(0, dp(2), 0, 0) })
                addView(l)
                addView(makePillToggle(theme, isOn) { v -> onToggle(v); renderMainShell() })
            }
        }

        // Exact options from screenshots 1000123018-1000123020 ONLY:
        col.addView(accentSec("Keys"))
        col.addView(optCard("Number row", "Always show on QWERTY layouts", FluxPrefs.showNumberRow(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_NUM_ROW, on).apply()
        })
        col.addView(optCard("Number row for passwords", "Always show on QWERTY for password input", FluxPrefs.showNumRowPw(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_NUM_ROW_PW, on).apply()
        })
        col.addView(optCard("Language switch key", "Change languages with a dedicated key. This hides the emoji key.", FluxPrefs.showGlobeKey(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_GLOBE, on).apply()
        })

        col.addView(accentSec("Shortcuts"))
        col.addView(optCard("Double-space period", "Double tap on spacebar to add period followed by a space", FluxPrefs.isDoubleSpacePeriod(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_DOUBLE_SPACE, on).apply()
        })
        col.addView(optCard("Auto-space after punctuation", "Automatically insert spaces with punctuation", FluxPrefs.isAutoSpacePunct(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_AUTO_SPACE, on).apply()
        })
        col.addView(optCard("Auto-switch after apostrophes", "Automatically switch back to the letter keyboard after an apostrophe (')", FluxPrefs.isAutoApostrophe(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_AUTO_APOSTROPHE, on).apply()
        })
        col.addView(optCard("Touch & hold keys for symbols", "Long-press a key to insert its hinted symbol", FluxPrefs.isTouchHoldSym(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_TOUCH_HOLD_SYM, on).apply()
        })
        col.addView(optCard("Flick keys to enter symbols", "Touch a key and pull downward to enter its hinted symbol", FluxPrefs.isFlickSym(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_FLICK_SYM, on).apply()
        })

        val curSens = FluxPrefs.getFlickSens(this)
        val sensCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
        }
        sensCard.addView(TextView(this).apply { text = "Flick input sensitivity"; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
        sensCard.addView(TextView(this).apply {
            text = curSens.replaceFirstChar { it.uppercase() }
            textSize = 12f
            setTextColor(Color.parseColor(txtMuted()))
            setPadding(0, dp(2), 0, dp(10))
        })
        val sensRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((id, lbl) in listOf("low" to "Low", "normal" to "Normal", "high" to "High")) {
            val sel = curSens == id
            sensRow.addView(TextView(this).apply {
                text = lbl; textSize = 13f; paint.isFakeBoldText = sel; gravity = Gravity.CENTER
                setTextColor(Color.parseColor(if (sel) theme.accentText else txtMain()))
                background = FluxPrefs.roundedBg(this@MainActivity, if (sel) theme.accent else (if (isUiDark()) "#0E0E0E" else "#F0F2F5"), 12f, if (sel) null else cardBorder())
                setPadding(dp(6), dp(11), dp(6), dp(11))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(3); marginEnd = dp(3) }
                setOnClickListener { FluxPrefs.prefs(this@MainActivity).edit().putString(FluxPrefs.KEY_FLICK_SENS, id).apply(); renderMainShell() }
            })
        }
        sensCard.addView(sensRow)
        col.addView(sensCard)
    }

    private fun renderSetGesture(col: LinearLayout, theme: FluxTheme) {
        val gestureOn = FluxPrefs.isGestureTyping(this)
        val allowSlides = !gestureOn

        val mainCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
        }
        mainCard.addView(ImageView(this).apply {
            setImageDrawable(FluxIcons.get(this@MainActivity, "dict", Color.parseColor(txtMain())))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = FluxPrefs.roundedBg(this@MainActivity, if (isUiDark()) "#222222" else "#F0F2F5", 12f)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) }
        })
        val mtc = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) }
        }
        mtc.addView(TextView(this).apply { text = "Gesture Typing"; textSize = 15.5f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
        mtc.addView(TextView(this).apply { text = "Glide across keys to type words"; textSize = 12f; setTextColor(Color.parseColor(txtMuted())) })
        mainCard.addView(mtc)
        mainCard.addView(makePillToggle(theme, gestureOn) { v ->
            val ed = FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_GESTURE_TYPING, v)
            if (v) {
                ed.putBoolean(FluxPrefs.KEY_SLIDE_LEFT_DEL, false)
                ed.putBoolean(FluxPrefs.KEY_SLIDE_RIGHT_SPACE, false)
            }
            ed.apply()
            renderMainShell()
        })
        col.addView(mainCard)

        col.addView(TextView(this).apply {
            text = "Slide Options (available when Gesture Typing is off)"
            textSize = 12f
            setTextColor(Color.parseColor(txtMuted()))
            setPadding(dp(4), dp(2), dp(4), dp(10))
        })

        fun slideCard(title: String, sub: String, isOn: Boolean, onToggle: (Boolean) -> Unit): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                alpha = if (allowSlides) 1f else 0.42f
                background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
                setPadding(dp(16), dp(14), dp(14), dp(14))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
                val l = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) }
                }
                l.addView(TextView(this@MainActivity).apply { text = title; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
                l.addView(TextView(this@MainActivity).apply { text = sub; textSize = 12f; setTextColor(Color.parseColor(txtMuted())); setPadding(0, dp(2), 0, 0) })
                addView(l)
                addView(makePillToggle(theme, if (allowSlides) isOn else false, allowSlides) { v ->
                    onToggle(v)
                    renderMainShell()
                })
            }
        }

        col.addView(slideCard("Slide left to backspace", "Swipe left across keys to delete a word", FluxPrefs.isSlideLeftDelete(this)) { v ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_SLIDE_LEFT_DEL, v).apply()
        })
        col.addView(slideCard("Slide right to space", "Swipe right across keys to insert a space", FluxPrefs.isSlideRightSpace(this)) { v ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_SLIDE_RIGHT_SPACE, v).apply()
        })
    }

    private fun renderSetLayout(col: LinearLayout, theme: FluxTheme) {
        fun accentSec(label: String): TextView = TextView(this).apply {
            text = label; textSize = 12.5f; paint.isFakeBoldText = true
            setTextColor(Color.parseColor(theme.accent)); setPadding(dp(4), dp(8), 0, dp(8))
        }
        fun optCard(title: String, sub: String, isOn: Boolean, onToggle: (Boolean) -> Unit): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
                setPadding(dp(16), dp(14), dp(14), dp(14))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
                val l = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) }
                }
                l.addView(TextView(this@MainActivity).apply { text = title; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
                l.addView(TextView(this@MainActivity).apply { text = sub; textSize = 12f; setTextColor(Color.parseColor(txtMuted())); setPadding(0, dp(2), 0, 0) })
                addView(l)
                addView(makePillToggle(theme, isOn) { v -> onToggle(v); renderMainShell() })
            }
        }

        col.addView(accentSec("Key layout"))
        col.addView(optCard("Number row", "Always show number row at the top of your keyboard", FluxPrefs.showNumberRow(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_NUM_ROW, on).apply()
        })
        col.addView(optCard("Arrow keys", "Show arrow keys at the bottom of the keyboard", FluxPrefs.showArrowKeys(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_ARROW_KEYS, on).apply()
        })

        col.addView(accentSec("Symbols & accents"))
        col.addView(optCard("Long-press symbols", "Always show corner symbols on the keyboard", FluxPrefs.showLpSymbols(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_LP_SYMBOLS, on).apply()
        })
        col.addView(optCard("Accented characters", "Long-press to see available accents", FluxPrefs.isAccentsOn(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_ACCENTS, on).apply()
        })

        col.addView(accentSec("Sizing & timing"))
        col.addView(optCard("Large key text", "Show larger text on keyboard keys", FluxPrefs.isLargeKeyText(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_LARGE_TEXT, on).apply()
        })
        val lpDur = FluxPrefs.getLpDurationMs(this)
        col.addView(makeAdjSliderCard(theme, "Long-press duration", "Delay for hold symbols & accents", "$lpDur ms", 550, lpDur - 150, { v -> "${150 + v} ms" }) { v ->
            FluxPrefs.prefs(this).edit().putInt(FluxPrefs.KEY_LP_DUR, 150 + v).apply()
        })
    }

    private fun renderSetEmoji(col: LinearLayout, theme: FluxTheme) {
        fun accentSec(label: String): TextView = TextView(this).apply {
            text = label; textSize = 12.5f; paint.isFakeBoldText = true
            setTextColor(Color.parseColor(theme.accent)); setPadding(dp(4), dp(8), 0, dp(8))
        }
        fun optCard(title: String, sub: String, isOn: Boolean, onToggle: (Boolean) -> Unit): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
                setPadding(dp(16), dp(14), dp(14), dp(14))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
                val l = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) }
                }
                l.addView(TextView(this@MainActivity).apply { text = title; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
                l.addView(TextView(this@MainActivity).apply { text = sub; textSize = 12f; setTextColor(Color.parseColor(txtMuted())); setPadding(0, dp(2), 0, 0) })
                addView(l)
                addView(makePillToggle(theme, isOn) { v -> onToggle(v); renderMainShell() })
            }
        }

        col.addView(accentSec("Suggestions & quick access"))
        col.addView(optCard("Emoji predictions", "Suggest emojis on the prediction bar", FluxPrefs.isEmojiPred(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_EMOJI_PRED, on).apply()
        })
        col.addView(optCard("Emoji fast-access row", "Show popular and frequently used emoji in chat apps only", FluxPrefs.isEmojiFastRow(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_EMOJI_FAST_ROW, on).apply()
        })
        col.addView(optCard("Emoji in symbols keyboard", "Show row of recently used emoji", FluxPrefs.isEmojiInSym(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_EMOJI_IN_SYM, on).apply()
        })

        col.addView(accentSec("Emoji keys"))
        col.addView(optCard("Dedicated emoji key", "Place emoji key left of comma (replaces globe key)", !FluxPrefs.showGlobeKey(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_GLOBE, !on).apply()
        })
        col.addView(optCard("Emoji access on enter key", "Don't replace the enter key in chat apps", FluxPrefs.isEmojiOnEnter(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_EMOJI_ON_ENTER, on).apply()
        })

        col.addView(accentSec("Appearance"))
        val curEf = FluxPrefs.getEmojiFont(this)
        val efCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
        }
        efCard.addView(TextView(this).apply { text = "Emoji font"; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
        efCard.addView(TextView(this).apply {
            text = "Select the style used to display emojis on the keyboard."
            textSize = 12f; setTextColor(Color.parseColor(txtMuted())); setPadding(0, dp(2), 0, dp(10))
        })
        val efRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((id, lbl) in listOf("system" to "System Emoji", "classic" to "Classic Style")) {
            val sel = curEf == id
            efRow.addView(TextView(this).apply {
                text = lbl; textSize = 13f; paint.isFakeBoldText = sel; gravity = Gravity.CENTER
                setTextColor(Color.parseColor(if (sel) theme.accentText else txtMain()))
                background = FluxPrefs.roundedBg(this@MainActivity, if (sel) theme.accent else (if (isUiDark()) "#0E0E0E" else "#F0F2F5"), 12f, if (sel) null else cardBorder())
                setPadding(dp(8), dp(11), dp(8), dp(11))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(3); marginEnd = dp(3) }
                setOnClickListener { FluxPrefs.prefs(this@MainActivity).edit().putString(FluxPrefs.KEY_EMOJI_FONT, id).apply(); renderMainShell() }
            })
        }
        efCard.addView(efRow)
        col.addView(efCard)
    }

    private fun renderSetRich(col: LinearLayout, theme: FluxTheme) {
        fun accentSec(label: String): TextView = TextView(this).apply {
            text = label; textSize = 12.5f; paint.isFakeBoldText = true
            setTextColor(Color.parseColor(theme.accent)); setPadding(dp(4), dp(8), 0, dp(8))
        }
        fun optCard(title: String, sub: String, isOn: Boolean, onToggle: (Boolean) -> Unit): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
                setPadding(dp(16), dp(14), dp(14), dp(14))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
                val l = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) }
                }
                l.addView(TextView(this@MainActivity).apply { text = title; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
                l.addView(TextView(this@MainActivity).apply { text = sub; textSize = 12f; setTextColor(Color.parseColor(txtMuted())); setPadding(0, dp(2), 0, 0) })
                addView(l)
                addView(makePillToggle(theme, isOn) { v -> onToggle(v); renderMainShell() })
            }
        }

        col.addView(accentSec("Input methods"))
        col.addView(optCard("Voice typing", "Show microphone shortcut for voice input", FluxPrefs.isVoiceOn(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_VOICE, on).apply()
        })

        col.addView(accentSec("Smart suggestions"))
        col.addView(optCard("Clipboard suggestions", "Offer recently copied text & screenshots in the suggestion bar", FluxPrefs.isClipSugg(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_CLIP_SUGG, on).apply()
        })
        col.addView(optCard("GIF & sticker hints", "Show quick media hints in chat apps", FluxPrefs.isGifSugg(this)) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_GIF_SUGG, on).apply()
        })
    }

    private fun renderSetHaptics(col: LinearLayout, theme: FluxTheme) {
        val sndOn = FluxPrefs.isSoundOn(this)
        val vibOn = FluxPrefs.isVibrateOn(this)

        // Keyboard Sound card
        val sndCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        sndCard.addView(ImageView(this).apply {
            setImageDrawable(FluxIcons.get(this@MainActivity, "settings", Color.parseColor(txtMain())))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = FluxPrefs.roundedBg(this@MainActivity, if (isUiDark()) "#222222" else "#F0F2F5", 12f)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) }
        })
        val stc = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        stc.addView(TextView(this).apply { text = "Keyboard Sound"; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
        stc.addView(TextView(this).apply { text = "Play a sound when tapping keys"; textSize = 12f; setTextColor(Color.parseColor(txtMuted())) })
        sndCard.addView(stc)
        sndCard.addView(makePillToggle(theme, sndOn) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_SOUND, on).apply()
            renderMainShell()
        })
        col.addView(sndCard)

        col.addView(TextView(this).apply {
            text = "Sound Option"; textSize = 12.5f; paint.isFakeBoldText = true
            setTextColor(Color.parseColor(txtMuted())); setPadding(dp(4), dp(4), 0, dp(8))
        })

        // 2x2 Sound Style Grid: Tactile Click | Bubble Pop | Mechanical | Muted Soft
        val curStyle = FluxPrefs.getSoundStyle(this)
        val sGrid = GridLayout(this).apply { columnCount = 2; alpha = if (sndOn) 1f else 0.42f }
        for ((sid, slbl) in listOf("click" to "Tactile Click", "pop" to "Bubble Pop", "typewriter" to "Mechanical", "soft" to "Muted Soft")) {
            val sel = curStyle == sid
            sGrid.addView(TextView(this).apply {
                text = slbl; textSize = 13.5f; paint.isFakeBoldText = true; gravity = Gravity.CENTER
                setTextColor(Color.parseColor(if (sel && sndOn) theme.accentText else txtMain()))
                background = FluxPrefs.roundedBg(this@MainActivity, if (sel && sndOn) theme.accent else cardColor(), 14f, if (sel && sndOn) null else cardBorder())
                setPadding(dp(8), dp(14), dp(8), dp(14))
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
                if (sndOn) setOnClickListener {
                    FluxPrefs.prefs(this@MainActivity).edit().putString(FluxPrefs.KEY_SOUND_STYLE, sid).apply()
                    playSoundPreview(sid)
                    renderMainShell()
                }
            })
        }
        col.addView(sGrid)

        val volCard = makeAdjSliderCard(theme, "Sound Volume", "Key press volume", "${FluxPrefs.getSoundVolPct(this)}%", 100, FluxPrefs.getSoundVolPct(this), { v -> "$v%" }) { v ->
            if (sndOn) FluxPrefs.prefs(this).edit().putInt(FluxPrefs.KEY_SOUND_VOL, v).apply()
        }
        volCard.alpha = if (sndOn) 1f else 0.42f
        col.addView(volCard)

        // Vibration card
        val vibCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4); bottomMargin = dp(10) }
        }
        vibCard.addView(ImageView(this).apply {
            setImageDrawable(FluxIcons.get(this@MainActivity, "onehanded", Color.parseColor(txtMain())))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = FluxPrefs.roundedBg(this@MainActivity, if (isUiDark()) "#222222" else "#F0F2F5", 12f)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) }
        })
        val vtc = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        vtc.addView(TextView(this).apply { text = "Vibration"; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
        vtc.addView(TextView(this).apply { text = "Haptic feedback on key press"; textSize = 12f; setTextColor(Color.parseColor(txtMuted())) })
        vibCard.addView(vtc)
        vibCard.addView(makePillToggle(theme, vibOn) { on ->
            FluxPrefs.prefs(this).edit().putBoolean(FluxPrefs.KEY_VIBRATE, on).apply()
            renderMainShell()
        })
        col.addView(vibCard)

        val vibDurCard = makeAdjSliderCard(theme, "Vibration Duration", "Strength of haptic tap", "${FluxPrefs.getVibrateMs(this)}ms", 55, FluxPrefs.getVibrateMs(this) - 5, { v -> "${5 + v}ms" }) { v ->
            if (vibOn) FluxPrefs.prefs(this).edit().putInt(FluxPrefs.KEY_VIB_MS, 5 + v).apply()
        }
        vibDurCard.alpha = if (vibOn) 1f else 0.42f
        col.addView(vibDurCard)
    }

    private fun addSettingsBackHeader(col: LinearLayout, title: String, sub: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(14))
        }
        row.addView(ImageView(this).apply {
            setImageDrawable(FluxIcons.get(this@MainActivity, "back", Color.parseColor(txtMain())))
            setPadding(dp(4), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            setOnClickListener { activeTab = "settings"; renderMainShell() }
        })
        val tc = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tc.addView(TextView(this).apply { text = title; textSize = 20f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
        tc.addView(TextView(this).apply { text = sub; textSize = 12f; setTextColor(Color.parseColor(txtMuted())) })
        row.addView(tc)
        col.addView(row)
    }

    private fun segCard(title: String, opts: List<Pair<String, String>>, current: String, theme: FluxTheme, onPick: (String) -> Unit): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
        }
        card.addView(TextView(this).apply { text = title; textSize = 14f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())); setPadding(0, 0, 0, dp(8)) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((id, lbl) in opts) {
            val sel = id == current
            row.addView(TextView(this).apply {
                text = lbl; textSize = 12f; paint.isFakeBoldText = sel; gravity = Gravity.CENTER
                setTextColor(Color.parseColor(if (sel) theme.accentText else txtMuted()))
                background = FluxPrefs.roundedBg(this@MainActivity, if (sel) theme.accent else (if (isUiDark()) "#222222" else "#F0F2F5"), 10f)
                setPadding(dp(4), dp(8), dp(4), dp(8))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(2); marginEnd = dp(2) }
                setOnClickListener { onPick(id) }
            })
        }
        card.addView(row)
        return card
    }

    private fun refreshDockDraftUi() {
        val tv = dockMsgTv ?: return
        tv.text = if (dockDraft.isEmpty()) "Type a message..." else dockDraft
        tv.setTextColor(Color.parseColor(if (dockDraft.isEmpty()) txtMuted() else txtMain()))
        dockClearBtn?.alpha = if (dockDraft.isEmpty()) 0.4f else 1f
    }

    private fun rebuildDockInner() {
        val oldDock = dockContainer ?: return
        val parent = oldDock.parent as? FrameLayout ?: return
        val idx = parent.indexOfChild(oldDock)
        val theme = FluxPrefs.getTheme(this)
        val newDock = buildInlineTypingDock(theme).apply {
            visibility = if (dockOpen) View.VISIBLE else View.GONE
            translationY = 0f
            alpha = 1f
        }
        parent.removeViewAt(idx)
        parent.addView(newDock, idx)
        dockContainer = newDock
        if (dockOpen) {
            newDock.post {
                val targetShift = (newDock.height - dp(86)).coerceAtLeast(dp(240)).toFloat()
                fabBtn?.animate()?.translationY(-targetShift)?.setDuration(180)
                    ?.setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f))?.start()
            }
        }
    }

    private fun toggleDockAnimated(open: Boolean) {
        val dock = dockContainer ?: return
        val fab = fabBtn ?: return
        val nav = navPillRef
        val theme = FluxPrefs.getTheme(this)
        if (dockAnimating && dockOpen == open) return
        dockOpen = open
        dockAnimating = true
        val interp = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager

        dock.animate().cancel()
        fab.animate().cancel()
        nav?.animate()?.cancel()

        if (open) {
            // Hide Home | Settings pill smoothly
            if (nav != null) {
                nav.animate().alpha(0f).translationY(dp(40).toFloat()).setDuration(180L).setInterpolator(interp)
                    .withEndAction { nav.visibility = View.GONE }.start()
            }
            dock.visibility = View.VISIBLE
            dock.alpha = 0f
            dock.post {
                val dh = dock.height.coerceAtLeast(dp(116)).toFloat()
                dock.translationY = dh
                dock.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(240L)
                    .setInterpolator(interp)
                    .withEndAction {
                        dockAnimating = false
                        dockEditTextRef?.let { et ->
                            et.requestFocus()
                            imm.showSoftInput(et, InputMethodManager.SHOW_IMPLICIT)
                        }
                    }
                    .start()

                val targetShift = (dh - dp(72)).coerceAtLeast(dp(48).toFloat())
                fab.animate()
                    .translationY(-targetShift)
                    .scaleX(0.92f).scaleY(0.92f)
                    .setDuration(130L)
                    .setInterpolator(interp)
                    .withEndAction {
                        fab.setImageDrawable(FluxIcons.get(this@MainActivity, "hide", Color.parseColor(theme.accentText)))
                        fab.animate().scaleX(1f).scaleY(1f).setDuration(130L).setInterpolator(interp).start()
                    }
                    .start()

                mainScrollRef?.setPadding(dp(16), dp(20), dp(16), (dh + dp(18)).toInt())
            }
        } else {
            // Dismiss the real system keyboard first
            dockEditTextRef?.let { et ->
                try { imm.hideSoftInputFromWindow(et.windowToken, 0) } catch (_: Throwable) {}
                et.clearFocus()
            }
            val dh = dock.height.coerceAtLeast(dp(116)).toFloat()
            dock.animate()
                .translationY(dh)
                .alpha(0f)
                .setDuration(210L)
                .setInterpolator(interp)
                .withEndAction {
                    dock.visibility = View.GONE
                    dockAnimating = false
                }
                .start()

            // Restore Home | Settings pill smoothly
            if (nav != null) {
                nav.visibility = View.VISIBLE
                nav.alpha = 0f
                nav.translationY = dp(32).toFloat()
                nav.animate().alpha(1f).translationY(0f).setDuration(220L).setInterpolator(interp).start()
            }

            fab.animate()
                .translationY(0f)
                .scaleX(0.92f).scaleY(0.92f)
                .setDuration(120L)
                .setInterpolator(interp)
                .withEndAction {
                    fab.setImageDrawable(FluxIcons.get(this@MainActivity, "keyboard", Color.parseColor(theme.accentText)))
                    fab.animate().scaleX(1f).scaleY(1f).setDuration(120L).setInterpolator(interp).start()
                }
                .start()

            mainScrollRef?.setPadding(dp(16), dp(20), dp(16), dp(156))
        }
    }
    private fun buildInlineTypingDock(theme: FluxTheme): LinearLayout {
        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, bgColor(), 0f)
            elevation = dp(10).toFloat()
            setPadding(dp(12), dp(10), dp(12), dp(12))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        }

        // Row 1: "Test Flux Board" | Standard | Chat
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(2), dp(8))
        }
        modeRow.addView(TextView(this).apply {
            text = "Try Flux Board"
            textSize = 12f
            setTextColor(Color.parseColor(txtMuted()))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        for ((isChat, lbl) in listOf(false to "Standard", true to "Chat")) {
            val sel = dockChatMode == isChat
            modeRow.addView(TextView(this).apply {
                text = lbl
                textSize = 12f
                paint.isFakeBoldText = sel
                setTextColor(Color.parseColor(if (sel) theme.accentText else txtMuted()))
                background = FluxPrefs.roundedBg(this@MainActivity, if (sel) theme.accent else cardColor(), 16f, if (sel) null else cardBorder())
                setPadding(dp(14), dp(6), dp(14), dp(6))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(6)
                }
                setOnClickListener {
                    dockChatMode = isChat
                    dockEditTextRef?.let { et ->
                        et.inputType = if (isChat) {
                            android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE
                        } else {
                            android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                        }
                        et.imeOptions = if (isChat) android.view.inputmethod.EditorInfo.IME_ACTION_SEND else android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                        imm.restartInput(et)
                        imm.showSoftInput(et, InputMethodManager.SHOW_IMPLICIT)
                    }
                    rebuildDockInner()
                }
            })
        }
        dock.addView(modeRow)

        // Row 2: REAL EditText so the REAL Flux Board keyboard pops up from the bottom!
        val inputCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, theme.accent, 1.4f)
            setPadding(dp(12), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val et = EditText(this).apply {
            hint = "Type a message..."
            setText(dockDraft)
            setSelection(text.length)
            textSize = 15f
            maxLines = 2
            background = null
            setTextColor(Color.parseColor(txtMain()))
            setHintTextColor(Color.parseColor(txtMuted()))
            setPadding(dp(4), dp(10), dp(4), dp(10))
            inputType = if (dockChatMode) {
                android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE
            } else {
                android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            }
            imeOptions = if (dockChatMode) android.view.inputmethod.EditorInfo.IME_ACTION_SEND else android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    dockDraft = s?.toString().orEmpty()
                    dockClearBtn?.alpha = if (dockDraft.isEmpty()) 0.4f else 1f
                }
            })
        }
        dockEditTextRef = et

        fun barIcon(kind: String, onClick: () -> Unit): ImageView {
            return ImageView(this).apply {
                setImageDrawable(FluxIcons.get(this@MainActivity, kind, Color.parseColor(txtMain())))
                setPadding(dp(7), dp(7), dp(7), dp(7))
                background = FluxPrefs.roundedBg(this@MainActivity, if (isUiDark()) "#1E1E1E" else "#F0F2F5", 10f)
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(6) }
                setOnClickListener { onClick() }
            }
        }
        inputCard.addView(et)
        inputCard.addView(barIcon("clipboard") {
            if (dockDraft.isNotEmpty()) {
                val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("Flux Board", dockDraft))
                FluxPrefs.pushClip(this, dockDraft)
                Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
            }
        })
        val clearBtn = barIcon("close") {
            dockDraft = ""
            et.setText("")
            dockClearBtn?.alpha = 0.4f
        }.apply {
            alpha = if (dockDraft.isEmpty()) 0.4f else 1f
        }
        dockClearBtn = clearBtn
        inputCard.addView(clearBtn)
        dock.addView(inputCard)
        return dock
    }
    private fun showTryKeyboardDialog() {
        val et = EditText(this).apply {
            hint = "Tap here to test Flux Board..."
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Test Flux Board")
            .setView(et)
            .setPositiveButton("Done", null)
            .show()
        et.requestFocus()
        handler.postDelayed({
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(et, InputMethodManager.SHOW_IMPLICIT)
        }, 160)
    }

    private fun getInstalledVersionName(): String {
        return try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0.0"
        } catch (_: Throwable) {
            "1.0.0"
        }
    }

    private fun isNewerVersion(remoteTag: String, installedVer: String): Boolean {
        val rParts = remoteTag.removePrefix("v").removePrefix("V").substringBefore("-").split(".").mapNotNull { it.toIntOrNull() }
        val iParts = installedVer.removePrefix("v").removePrefix("V").substringBefore("-").split(".").mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(rParts.size, iParts.size)
        for (idx in 0 until maxLen) {
            val r = rParts.getOrElse(idx) { 0 }
            val l = iParts.getOrElse(idx) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }

    private fun showUpdateNotification(tag: String, downloadUrl: String) {
        try {
            val nm = getSystemService(android.app.NotificationManager::class.java) ?: return
            val channelId = "flux_updates"
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                val ch = android.app.NotificationChannel(channelId, "Flux Board Updates", android.app.NotificationManager.IMPORTANCE_DEFAULT)
                nm.createNotificationChannel(ch)
            }
            val pi = android.app.PendingIntent.getActivity(
                this,
                404,
                Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            val nb = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                android.app.Notification.Builder(this, channelId)
            } else {
                @Suppress("DEPRECATION")
                android.app.Notification.Builder(this)
            }
            nb.setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Flux Board update available ($tag)")
                .setContentText("Tap to download the latest APK directly.")
                .setAutoCancel(true)
                .setContentIntent(pi)
            nm.notify(2026, nb.build())
        } catch (_: Throwable) {}
    }

    private fun launchApkInstaller(apkFile: java.io.File) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
                !packageManager.canRequestPackageInstalls()) {
                Toast.makeText(this, "Allow 'Install unknown apps' for Flux Board to finish updating", Toast.LENGTH_LONG).show()
                startActivity(
                    Intent(
                        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")
                    )
                )
                return
            }
            val apkUri = androidx.core.content.FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(installIntent)
        } catch (_: Throwable) {
            Toast.makeText(this, "Update downloaded to app files. Please allow unknown-app install.", Toast.LENGTH_LONG).show()
        }
    }

    private fun showProfessionalUpdateDialog(tag: String, installed: String, notes: String, apkUrl: String) {
        if (isFinishing || isDestroyed) return
        val theme = FluxPrefs.getTheme(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, if (isUiDark()) "#141416" else "#FFFFFF", 24f, cardBorder())
            setPadding(dp(22), dp(22), dp(22), dp(18))
        }

        // Top hero row: Logo + Title + New version pill
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14)
            }
        }
        head.addView(ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(12) }
        })
        head.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@MainActivity).apply {
                text = "Update Available"
                textSize = 18.5f
                paint.isFakeBoldText = true
                setTextColor(Color.parseColor(txtMain()))
            })
            addView(TextView(this@MainActivity).apply {
                text = "v$installed  →  $tag"
                textSize = 12.5f
                setTextColor(Color.parseColor(theme.accent))
                paint.isFakeBoldText = true
                setPadding(0, dp(2), 0, 0)
            })
        })
        root.addView(head)

        // Release notes card
        val notesCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 14f, cardBorder())
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14)
            }
        }
        notesCard.addView(TextView(this).apply {
            text = "WHAT'S NEW"
            textSize = 10.5f
            letterSpacing = 0.08f
            paint.isFakeBoldText = true
            setTextColor(Color.parseColor(txtMuted()))
            setPadding(0, 0, 0, dp(6))
        })
        val cleanLines = notes.lines()
            .map { it.trim().removePrefix("- ").removePrefix("* ").removePrefix("• ").replace("**", "").trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .take(12)
        val notesScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (cleanLines.size > 5) height = dp(156)
            }
        }
        val notesList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val items = if (cleanLines.isNotEmpty()) cleanLines else listOf("Bug fixes, smoother animations, and performance improvements.")
        for (line in items) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(2), 0, dp(4))
            }
            row.addView(TextView(this).apply {
                text = "•"
                textSize = 13f
                paint.isFakeBoldText = true
                setTextColor(Color.parseColor(theme.accent))
                setPadding(0, 0, dp(8), 0)
            })
            row.addView(TextView(this).apply {
                text = line
                textSize = 12.5f
                setTextColor(Color.parseColor(txtMain()))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            notesList.addView(row)
        }
        notesScroll.addView(notesList)
        notesCard.addView(notesScroll)
        root.addView(notesCard)

        // Progress bar + status (hidden until download starts)
        val progWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }
        }
        val statusTv = TextView(this).apply {
            text = "Preparing download..."
            textSize = 12f
            setTextColor(Color.parseColor(txtMuted()))
            setPadding(0, 0, 0, dp(6))
        }
        val pBar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(theme.accent))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8))
        }
        progWrap.addView(statusTv)
        progWrap.addView(pBar)
        root.addView(progWrap)

        // Action buttons
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val laterBtn = TextView(this).apply {
            text = "Later"
            textSize = 14f
            gravity = Gravity.CENTER
            paint.isFakeBoldText = true
            setTextColor(Color.parseColor(txtMuted()))
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 14f, cardBorder())
            setPadding(0, dp(12), 0, dp(12))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
        }
        val updateBtn = TextView(this).apply {
            text = "Update Now"
            textSize = 14f
            gravity = Gravity.CENTER
            paint.isFakeBoldText = true
            setTextColor(Color.parseColor(theme.accentText))
            background = FluxPrefs.roundedBg(this@MainActivity, theme.accent, 14f)
            setPadding(0, dp(12), 0, dp(12))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f).apply { marginStart = dp(6) }
        }
        btnRow.addView(laterBtn)
        btnRow.addView(updateBtn)
        root.addView(btnRow)

        val dlg = android.app.AlertDialog.Builder(this).setView(root).setCancelable(true).create()
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))

        var downloadedFile: java.io.File? = null
        var downloading = false

        laterBtn.setOnClickListener { dlg.dismiss() }
        updateBtn.setOnClickListener {
            val ready = downloadedFile
            if (ready != null && ready.exists()) {
                launchApkInstaller(ready)
                return@setOnClickListener
            }
            if (downloading) return@setOnClickListener
            downloading = true
            dlg.setCancelable(false)
            progWrap.visibility = View.VISIBLE
            updateBtn.text = "Downloading..."
            updateBtn.alpha = 0.72f
            laterBtn.isEnabled = false
            laterBtn.alpha = 0.45f

            netExec.execute {
                try {
                    val outDir = getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: cacheDir
                    if (!outDir.exists()) outDir.mkdirs()
                    val apkFile = java.io.File(outDir, "Flux-Board-$tag.apk")
                    if (apkFile.exists()) apkFile.delete()

                    if (!isTrustedGitHubUrl(apkUrl)) throw SecurityException("Untrusted update URL")
                    val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "FluxBoard-Updater")
                        connectTimeout = 10000
                        readTimeout = 25000
                    }
                    val finalHost = conn.url?.host?.lowercase().orEmpty()
                    if (conn.url?.protocol != "https" || !isTrustedGitHubHost(finalHost)) {
                        throw SecurityException("Untrusted update redirect")
                    }
                    val total = conn.contentLengthLong.coerceAtLeast(1L)
                    var readTotal = 0L
                    var lastPct = -1
                    conn.inputStream.use { input ->
                        java.io.FileOutputStream(apkFile).use { fos ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                fos.write(buf, 0, n)
                                readTotal += n
                                val pct = ((readTotal * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    handler.post {
                                        pBar.progress = pct
                                        statusTv.text = "Downloading update… $pct%"
                                    }
                                }
                            }
                        }
                    }
                    handler.post {
                        downloading = false
                        downloadedFile = apkFile
                        pBar.progress = 100
                        statusTv.text = "Download complete — launching installer..."
                        updateBtn.text = "Install Update"
                        updateBtn.alpha = 1f
                        laterBtn.isEnabled = true
                        laterBtn.alpha = 1f
                        dlg.setCancelable(true)
                        launchApkInstaller(apkFile)
                    }
                } catch (_: Throwable) {
                    handler.post {
                        downloading = false
                        dlg.setCancelable(true)
                        statusTv.text = "Download failed — check connection and retry"
                        updateBtn.text = "Retry"
                        updateBtn.alpha = 1f
                        laterBtn.isEnabled = true
                        laterBtn.alpha = 1f
                    }
                }
            }
        }
        dlg.show()
    }
    private fun playSoundPreview(style: String) {
        try {
            val am = getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return
            if (am.ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL) return
            val fx = when (style) {
                "pop" -> android.media.AudioManager.FX_KEYPRESS_SPACEBAR
                "typewriter" -> android.media.AudioManager.FX_KEYPRESS_RETURN
                "soft" -> android.media.AudioManager.FX_KEYPRESS_STANDARD
                else -> android.media.AudioManager.FX_KEY_CLICK
            }
            val vol = (FluxPrefs.getSoundVolPct(this) / 100f).coerceIn(0.05f, 1f)
            am.playSoundEffect(fx, vol)
        } catch (_: Throwable) {}
    }

    private fun isTrustedGitHubHost(host: String): Boolean {
        val h = host.lowercase()
        return h == "github.com" || h == "objects.githubusercontent.com" || h == "release-assets.githubusercontent.com"
    }

    private fun isTrustedGitHubUrl(urlStr: String): Boolean {
        return try {
            val u = URL(urlStr)
            if (u.protocol != "https") return false
            val h = u.host.lowercase()
            when {
                h == "github.com" -> u.path.startsWith("/saminmahmud05/Flux-Board/")
                h == "objects.githubusercontent.com" || h == "release-assets.githubusercontent.com" -> true
                else -> false
            }
        } catch (_: Throwable) { false }
    }

    private fun verifyDownloadedApk(apkFile: java.io.File): Boolean {
        return try {
            if (!apkFile.exists() || apkFile.length() <= 100_000L || apkFile.length() > 60_000_000L) return false
            val pm = packageManager
            @Suppress("DEPRECATION")
            val flags = if (android.os.Build.VERSION.SDK_INT >= 28) android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES else android.content.pm.PackageManager.GET_SIGNATURES
            @Suppress("DEPRECATION")
            val archInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return false
            if (archInfo.packageName != packageName) return false
            @Suppress("DEPRECATION")
            val installedInfo = pm.getPackageInfo(packageName, flags)
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                val aSig = archInfo.signingInfo?.apkContentsSigners?.firstOrNull() ?: return false
                val iSig = installedInfo.signingInfo?.apkContentsSigners?.firstOrNull() ?: return false
                aSig == iSig
            } else {
                @Suppress("DEPRECATION")
                val aSig = archInfo.signatures?.firstOrNull() ?: return false
                @Suppress("DEPRECATION")
                val iSig = installedInfo.signatures?.firstOrNull() ?: return false
                aSig == iSig
            }
        } catch (_: Throwable) { false }
    }

    private fun checkGitHubRelease(notify: Boolean) {
        netExec.execute {
            try {
                val conn = (URL("https://api.github.com/repos/saminmahmud05/Flux-Board/releases/latest").openConnection() as HttpURLConnection).apply {
                    setRequestProperty("Accept", "application/vnd.github+json")
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                val json = JSONObject(conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                val rawTag = json.optString("tag_name", "").trim()
                val notes = json.optString("body", "").trim()
                val htmlUrl = json.optString("html_url", "https://github.com/saminmahmud05/Flux-Board/releases/latest")
                var apkUrl = ""
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = a.optString("browser_download_url", "")
                            if (apkUrl.isNotEmpty()) break
                        }
                    }
                }
                val safeApkUrl = if (apkUrl.isNotEmpty() && isTrustedGitHubUrl(apkUrl)) apkUrl else ""
                val safeHtmlUrl = if (isTrustedGitHubUrl(htmlUrl)) htmlUrl else "https://github.com/saminmahmud05/Flux-Board/releases/latest"
                val finalUrl = if (safeApkUrl.isNotEmpty()) safeApkUrl else safeHtmlUrl
                if (rawTag.isNotEmpty()) {
                    val clean = if (rawTag.startsWith("v")) rawTag else "v$rawTag"
                    currentVersion = clean
                    FluxPrefs.prefs(this).edit().putString(FluxPrefs.KEY_VERSION, clean).apply()
                    val installed = getInstalledVersionName()
                    val hasUpdate = isNewerVersion(clean, installed)
                    handler.post {
                        if (hasUpdate) {
                            showUpdateNotification(clean, finalUrl)
                            showProfessionalUpdateDialog(clean, installed, notes, finalUrl)
                        } else if (notify) {
                            Toast.makeText(this, "You're up to date (v$installed)", Toast.LENGTH_SHORT).show()
                        }
                        if (activeTab == "settings") renderMainShell()
                    }
                }
            } catch (_: Throwable) {
                if (notify) handler.post { Toast.makeText(this, "Installed: v${getInstalledVersionName()} (offline)", Toast.LENGTH_SHORT).show() }
            }
        }
    }

    private fun menuCard(iconKind: String, title: String, sub: String, onClick: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(FluxIcons.get(this@MainActivity, iconKind, Color.parseColor(txtMain())))
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background = FluxPrefs.roundedBg(this@MainActivity, if (isUiDark()) "#222222" else "#F0F2F5", 12f)
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) }
            })
            val c = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            c.addView(TextView(this@MainActivity).apply { text = title; textSize = 15f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
            c.addView(TextView(this@MainActivity).apply { text = sub; textSize = 12f; setTextColor(Color.parseColor(txtMuted())) })
            addView(c)
            addView(TextView(this@MainActivity).apply { text = "›"; textSize = 20f; setTextColor(Color.parseColor(txtMuted())) })
            setOnClickListener { onClick() }
        }
    }

    private fun switchCard(title: String, sub: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
            setPadding(dp(16), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
            val c = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            c.addView(TextView(this@MainActivity).apply { text = title; textSize = 14f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())) })
            c.addView(TextView(this@MainActivity).apply { text = sub; textSize = 11f; setTextColor(Color.parseColor(txtMuted())) })
            addView(c)
            alpha = if (enabled) 1f else 0.45f
            addView(Switch(this@MainActivity).apply {
                isChecked = checked; isEnabled = enabled
                setOnCheckedChangeListener { sw, isOn ->
                    if (enabled) {
                        sw.animate().cancel()
                        sw.scaleX = 1.16f; sw.scaleY = 0.80f
                        sw.animate().scaleX(1f).scaleY(1f).setDuration(200L)
                            .setInterpolator(android.view.animation.OvershootInterpolator(2.4f)).start()
                        handler.postDelayed({ if (!isFinishing && !isDestroyed) onChange(isOn) }, 120L)
                    }
                }
            })
        }
    }

    private fun sliderCard(title: String, valLabel: String, maxVal: Int, curVal: Int, fmt: ((Int) -> String)? = null, enabled: Boolean = true, onChange: (Int) -> Unit): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = FluxPrefs.roundedBg(this@MainActivity, cardColor(), 16f, cardBorder())
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(TextView(this).apply { text = title; textSize = 14f; paint.isFakeBoldText = true; setTextColor(Color.parseColor(txtMain())); layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
        val vt = TextView(this).apply { text = valLabel; textSize = 12f; setTextColor(Color.parseColor(txtMuted())) }
        top.addView(vt)
        card.addView(top)
        card.alpha = if (enabled) 1f else 0.45f
        card.addView(SeekBar(this).apply {
            max = maxVal; progress = curVal.coerceIn(0, maxVal); isEnabled = enabled
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) { if (fmt != null) vt.text = fmt(p); onChange(p) } }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) { if (activeTab == "themes") renderMainShell() }
            })
        })
        return card
    }

    private fun sectionLabel(text: String): TextView = TextView(this).apply {
        this.text = text.uppercase()
        textSize = 11f
        paint.isFakeBoldText = true
        setTextColor(Color.parseColor(txtMuted()))
        setPadding(dp(4), dp(14), 0, dp(8))
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}

class ElasticScrollView(ctx: android.content.Context) : ScrollView(ctx) {
    private var lastRawY = 0f
    private var overOffset = 0f
    private val maxPullPx = 110f * ctx.resources.displayMetrics.density

    init {
        overScrollMode = View.OVER_SCROLL_NEVER
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        val child = getChildAt(0)
        if (child != null) {
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    child.animate().cancel()
                    lastRawY = ev.rawY
                    overOffset = child.translationY
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dy = ev.rawY - lastRawY
                    lastRawY = ev.rawY
                    val atTop = !canScrollVertically(-1)
                    val atBottom = !canScrollVertically(1)
                    when {
                        overOffset > 0f -> {
                            overOffset = (overOffset + dy * 0.42f).coerceIn(0f, maxPullPx)
                            child.translationY = overOffset
                        }
                        overOffset < 0f -> {
                            overOffset = (overOffset + dy * 0.42f).coerceIn(-maxPullPx, 0f)
                            child.translationY = overOffset
                        }
                        atTop && dy > 0f -> {
                            overOffset = (dy * 0.38f).coerceIn(0f, maxPullPx)
                            child.translationY = overOffset
                        }
                        atBottom && dy < 0f -> {
                            overOffset = (dy * 0.38f).coerceIn(-maxPullPx, 0f)
                            child.translationY = overOffset
                        }
                    }
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    if (child.translationY != 0f) {
                        overOffset = 0f
                        child.animate()
                            .translationY(0f)
                            .setDuration(320L)
                            .setInterpolator(android.view.animation.OvershootInterpolator(1.25f))
                            .start()
                    }
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}
