package fr.brice.s60launcher.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import fr.brice.s60launcher.apps.ActionExecutor
import fr.brice.s60launcher.apps.AppEntry
import fr.brice.s60launcher.apps.AppRepository
import fr.brice.s60launcher.music.MediaNotificationListener
import fr.brice.s60launcher.music.MusicController
import fr.brice.s60launcher.music.MusicInfo
import fr.brice.s60launcher.prefs.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Écran d'accueil façon Symbian S60 (N95/N70), entièrement pilotable au clavier physique.
 * Zones de focus : rangée de favoris (Active Standby) puis panneau musical.
 */
class HomeActivity : Activity() {

    private enum class Zone { NOTIFICATIONS, FAVORITES, TOGGLES, MUSIC }

    private lateinit var prefs: Prefs
    private var appliedTheme: Int? = null
    private var appliedStyle: SymbianUi.Style? = null
    private lateinit var repo: AppRepository
    private lateinit var music: MusicController

    private lateinit var wallpaper: ImageView
    private lateinit var signalView: SignalBarsView
    private lateinit var networkText: TextView
    private lateinit var notifButton: TextView
    private lateinit var batteryView: BatteryView
    private lateinit var batteryText: TextView
    private lateinit var clockText: TextView
    private lateinit var dateText: TextView
    private lateinit var weatherBlock: LinearLayout
    private lateinit var weatherTempText: TextView
    private lateinit var weatherLabelText: TextView
    private var weatherFetching = false
    private lateinit var favoritesRow: LinearLayout
    private lateinit var gaugesRow: LinearLayout
    private lateinit var togglesRow: LinearLayout
    private val toggleViews = mutableListOf<LinearLayout>()
    private val toggleLabels = mutableListOf<TextView>()
    private val toggleSliders = mutableListOf<View>()
    private var toggleIndex = 0
    private val gaugeViews = mutableMapOf<GaugeKind, GaugeView>()
    private val gaugeLabels = mutableMapOf<GaugeKind, TextView>()
    private val gaugeItems = mutableMapOf<GaugeKind, LinearLayout>()
    private lateinit var musicPanel: LinearLayout
    private lateinit var musicArt: ImageView
    private lateinit var musicTitle: TextView
    private lateinit var musicArtist: TextView
    private lateinit var musicProgress: ProgressBar
    private lateinit var musicTime: TextView
    private lateinit var leftSoftText: TextView
    private lateinit var rightSoftText: TextView
    private lateinit var centerHintText: TextView

    private var favorites: List<AppEntry> = emptyList()
    private var zone = Zone.FAVORITES
    private var favIndex = 0
    private var currentMusic: MusicInfo? = null
    private var batteryLevel = -1
    private var batteryCharging = false

    private val handler = Handler(Looper.getMainLooper())
    private var tickCount = 0
    private var lastClockMinute = -1
    private var lastMusicKey = ""
    private var cachedNetwork: Pair<Int, String>? = null
    private var cachedNetworkAt = 0L
    private val clockFormat24 = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val clockFormat12 = SimpleDateFormat("h:mm a", Locale.getDefault())
    private val dateFormat = SimpleDateFormat("EEEE d MMMM", Locale.FRENCH)
    private var lastBadgeCounts: Map<String, Int> = emptyMap()
    private var cachedAllApps: List<AppEntry> = emptyList()
    private var idleSeconds = 0
    private lateinit var screensaver: BouncingClockView
    private val ticker = object : Runnable {
        override fun run() {
            // Veille DVD affichée : rien à rafraîchir derrière.
            if (screensaver.visibility == View.VISIBLE) {
                handler.postDelayed(this, 1000L)
                return
            }
            tickCount++
            // Horloge sans secondes : seulement au changement de minute.
            val minute = (System.currentTimeMillis() / 60000L).toInt()
            if (minute != lastClockMinute) {
                lastClockMinute = minute
                refreshClock()
                refreshStatus()
            }
            // Pastilles : comparaison de map, quasi gratuite, chaque seconde
            // pour rester réactif à l'arrivée d'un SMS.
            if (MediaNotificationListener.badgeCounts != lastBadgeCounts) {
                lastBadgeCounts = MediaNotificationListener.badgeCounts
                loadFavorites(cachedAllApps.ifEmpty { repo.loadApps() })
                updateFocusUi()
                refreshStatus()
            }
            if (prefs.showGauges && tickCount % 5 == 0) refreshGauges()
            // Musique : 2 s en lecture (progression), 10 s sinon.
            val musicEvery = if (currentMusic?.playing == true) 2 else 10
            if (prefs.showMusic && tickCount % musicEvery == 0) refreshMusic()
            idleSeconds++
            val delay = prefs.screensaverDelay
            if (delay > 0 && idleSeconds >= delay &&
                screensaver.visibility != View.VISIBLE
            ) {
                screensaver.visibility = View.VISIBLE
                screensaver.start()
            }
            handler.postDelayed(this, 1000L)
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            batteryLevel = if (level >= 0 && scale > 0) level * 100 / scale else -1
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            batteryCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            refreshStatus()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        SymbianUi.refreshTheme(this, prefs)
        appliedTheme = SymbianUi.currentThemeBase()
        appliedStyle = SymbianUi.style
        repo = AppRepository(this)
        music = MusicController(this)
        buildUi()
        if (!prefs.phonePermissionAsked &&
            checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            prefs.phonePermissionAsked = true
            requestPermissions(
                arrayOf(android.Manifest.permission.READ_PHONE_STATE), 92
            )
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        zone = Zone.FAVORITES
        favIndex = 0
        idleSeconds = 0
        // Touche Accueil pendant la veille DVD : revenir à l'accueil,
        // pas rester sur l'horloge rebondissante.
        if (::screensaver.isInitialized &&
            screensaver.visibility == View.VISIBLE
        ) {
            screensaver.stop()
            screensaver.visibility = View.GONE
        }
        refreshAll()
    }

    override fun onResume() {
        super.onResume()
        SymbianUi.applyBrightness(this, prefs)
        SymbianUi.refreshTheme(this, prefs)
        if (appliedTheme != SymbianUi.currentThemeBase() || appliedStyle != SymbianUi.style) {
            recreate()
            return
        }
        hideSystemBars()
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        refreshAll()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
        if (::screensaver.isInitialized) {
            screensaver.stop()
            screensaver.visibility = View.GONE
        }
        idleSeconds = 0
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    private fun buildUi() {
        val root = FrameLayout(this)
        wallpaper = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }
        root.addView(wallpaper)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }
        root.addView(column)

        // Barre d'état Symbian : indicateurs dessinés (pas de glyphes
        // Unicode, mal rendus par certaines polices Keitai) et bouton
        // Notifications toujours visible, accessible avec la flèche haut.
        val statusBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SymbianUi.barDrawable()
            setPadding(dp(6), dp(5), dp(6), dp(5))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        signalView = SignalBarsView(this)
        networkText = SymbianUi.text(this, "", 11f, bold = true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxWidth = dp(105)
        }
        notifButton = SymbianUi.text(this, "Notif.", 12f, bold = true, gravity = Gravity.CENTER).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = SymbianUi.panelDrawable(false)
            setOnClickListener {
                zone = Zone.NOTIFICATIONS
                updateFocusUi()
                startActivity(Intent(this@HomeActivity, NotificationsActivity::class.java))
            }
        }
        batteryView = BatteryView(this)
        batteryText = SymbianUi.text(this, "", 12f, bold = true, gravity = Gravity.END)
        statusBar.addView(signalView)
        statusBar.addView(networkText, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(4) })
        statusBar.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
        statusBar.addView(notifButton)
        statusBar.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
        statusBar.addView(batteryView)
        statusBar.addView(batteryText, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(4) })
        column.addView(statusBar)

        // Heure et date à gauche, météo à droite (Open-Meteo)
        val clockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(2))
        }
        val clockBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        clockText = SymbianUi.text(this, "--:--", 36f, bold = true).apply {
            if (SymbianUi.style == SymbianUi.Style.WIN95) {
                typeface = SymbianUi.pixelTypeface(this@HomeActivity)
                paint.isAntiAlias = false
                textSize = 40f
            }
        }
        if (SymbianUi.style == SymbianUi.Style.AERO) clockText.setShadowLayer(3f, 1f, 1f, Color.BLACK)
        dateText = SymbianUi.text(this, "", 14f, SymbianUi.TEXT_DIM)
        if (SymbianUi.style == SymbianUi.Style.AERO) dateText.setShadowLayer(2f, 1f, 1f, Color.BLACK)
        clockBlock.addView(clockText)
        clockBlock.addView(dateText)
        clockRow.addView(clockBlock)

        weatherBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        }
        weatherTempText = SymbianUi.text(this, "", 28f, bold = true, gravity = Gravity.END).apply {
            if (SymbianUi.style == SymbianUi.Style.WIN95) {
                typeface = SymbianUi.pixelTypeface(this@HomeActivity)
                paint.isAntiAlias = false
                textSize = 32f
            }
        }
        if (SymbianUi.style == SymbianUi.Style.AERO) weatherTempText.setShadowLayer(3f, 1f, 1f, Color.BLACK)
        weatherLabelText = SymbianUi.text(
            this, "", 12f, SymbianUi.TEXT_DIM, gravity = Gravity.END
        )
        if (SymbianUi.style == SymbianUi.Style.AERO) weatherLabelText.setShadowLayer(2f, 1f, 1f, Color.BLACK)
        weatherBlock.addView(weatherTempText)
        weatherBlock.addView(weatherLabelText)
        clockRow.addView(weatherBlock)
        column.addView(clockRow)

        // Rangée Active Standby (favoris)
        favoritesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        column.addView(favoritesRow)

        // Indicateurs système : RAM, CPU, stockage interne et carte SD
        gaugesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SymbianUi.panelDrawable(false)
            setPadding(dp(4), dp(5), dp(4), dp(5))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                leftMargin = dp(6); rightMargin = dp(6); topMargin = dp(2)
            }
        }
        listOf(
            GaugeKind.RAM to "RAM",
            GaugeKind.CPU to "CPU",
            GaugeKind.INTERNAL to "Interne",
            GaugeKind.SD to "SD"
        ).forEach { (kind, name) ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            val gauge = GaugeView(this, kind).apply {
                layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
            }
            val label = SymbianUi.text(this, name, 10f, bold = true, gravity = Gravity.CENTER).apply {
                maxLines = 1
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            }
            item.addView(gauge)
            item.addView(label)
            gaugesRow.addView(item)
            gaugeViews[kind] = gauge
            gaugeLabels[kind] = label
            gaugeItems[kind] = item
        }
        column.addView(gaugesRow)

        // Boutons d'activation : Wi-Fi, Bluetooth, mode avion, data mobile
        togglesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(3), dp(3), dp(3))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                leftMargin = dp(6); rightMargin = dp(6); topMargin = dp(5)
            }
        }
        listOf("Wi-Fi", "Bluetooth", "Avion", "Data").forEachIndexed { index, name ->
            val label = SymbianUi.text(
                this, name, 11f, bold = true, gravity = Gravity.CENTER
            ).apply { maxLines = 1 }
            val slider = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(68), dp(26)).apply {
                    topMargin = dp(4)
                }
            }
            val button = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(2), dp(6), dp(2), dp(6))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                    leftMargin = dp(2); rightMargin = dp(2)
                }
                addView(label)
                addView(slider)
                setOnClickListener {
                    zone = Zone.TOGGLES
                    toggleIndex = index
                    updateFocusUi()
                    activateToggle(index)
                }
            }
            toggleViews.add(button)
            toggleLabels.add(label)
            toggleSliders.add(slider)
            togglesRow.addView(button)
        }
        column.addView(togglesRow)

        column.addView(Space(this), LinearLayout.LayoutParams(-1, 0, 1f))

        // Panneau musical
        musicPanel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(7), dp(8), dp(7))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                leftMargin = dp(6); rightMargin = dp(6); bottomMargin = dp(6)
            }
            setOnClickListener { onMusicActivate() }
        }
        musicArt = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(SymbianUi.BLUE)
        }
        val musicTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) }
        }
        musicTitle = SymbianUi.text(this, "", 15f, bold = true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        musicArtist = SymbianUi.text(this, "", 12f, SymbianUi.TEXT_DIM).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        musicProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            layoutParams = LinearLayout.LayoutParams(-1, dp(5)).apply { topMargin = dp(5) }
        }
        musicTime = SymbianUi.text(this, "", 11f, SymbianUi.TEXT_DIM)
        musicTexts.addView(musicTitle)
        musicTexts.addView(musicArtist)
        musicTexts.addView(musicProgress)
        musicTexts.addView(musicTime)
        musicPanel.addView(musicArt)
        musicPanel.addView(musicTexts)
        column.addView(musicPanel)


        // Barre des touches programmables
        val softBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SymbianUi.barDrawable()
            setPadding(dp(8), dp(7), dp(8), dp(7))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        leftSoftText = SymbianUi.text(this, "Menu", 14f, bold = true)
        centerHintText = SymbianUi.text(this, "OK", 11f, SymbianUi.TEXT_DIM, gravity = Gravity.CENTER).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        rightSoftText = SymbianUi.text(this, "Contacts", 14f, bold = true, gravity = Gravity.END)
        leftSoftText.setOnClickListener { ActionExecutor.execute(this, prefs.leftAction) }
        rightSoftText.setOnClickListener { ActionExecutor.execute(this, prefs.rightAction) }
        softBar.addView(leftSoftText, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(centerHintText, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(rightSoftText, LinearLayout.LayoutParams(0, -2, 1f))
        column.addView(softBar)

        screensaver = BouncingClockView(this).apply {
            visibility = View.GONE
            layoutParams = android.widget.FrameLayout.LayoutParams(-1, -1)
        }
        root.addView(screensaver)

        setContentView(root)
    }

    private fun refreshAll() {
        SymbianUi.applyWallpaper(this, prefs, wallpaper)
        dateText.visibility = if (prefs.showDate) View.VISIBLE else View.GONE
        musicPanel.visibility = if (prefs.showMusic) View.VISIBLE else View.GONE
        gaugesRow.visibility = if (prefs.showGauges) View.VISIBLE else View.GONE
        togglesRow.visibility = if (prefs.showToggles) View.VISIBLE else View.GONE
        refreshToggles()
        if (zone !in availableZones()) zone = Zone.FAVORITES
        leftSoftText.text = ActionExecutor.label(this, prefs.leftAction)
        rightSoftText.text = ActionExecutor.label(this, prefs.rightAction)
        val allApps = repo.loadApps()
        cachedAllApps = allApps
        loadFavorites(allApps)
        refreshClock()
        refreshStatus()
        if (prefs.showGauges) refreshGauges()
        if (prefs.showToggles) refreshToggles()
        refreshWeather()
        if (prefs.showMusic) refreshMusic()
        updateFocusUi()
    }

    private fun loadFavorites(all: List<AppEntry>) {
        val chosen = prefs.favorites().mapNotNull { repo.entryFor(it, all) }
        favorites = if (chosen.isNotEmpty()) {
            chosen.take(5)
        } else {
            defaultFavoriteComponents().mapNotNull { repo.entryFor(it, all) }.take(5)
        }
        if (favIndex >= favorites.size) favIndex = (favorites.size - 1).coerceAtLeast(0)
        favoritesRow.removeAllViews()
        val iconDp = when (prefs.iconSize) { 0 -> 32; 2 -> 48; else -> 40 }
        val labelSp = when (prefs.textSize) { 0 -> 10f; 2 -> 13f; else -> 11f }
        favorites.forEachIndexed { index, entry ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(2), dp(4), dp(2), dp(4))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                setOnClickListener {
                    zone = Zone.FAVORITES
                    favIndex = index
                    updateFocusUi()
                    repo.launch(entry)
                }
            }
            val icon = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(iconDp), dp(iconDp))
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(repo.iconFor(entry))
            }
            val iconWrap = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(iconDp + 8), dp(iconDp + 4))
                addView(icon, FrameLayout.LayoutParams(dp(iconDp), dp(iconDp)).apply {
                    gravity = Gravity.CENTER
                })
                addView(SymbianUi.badgeView(
                    this@HomeActivity,
                    MediaNotificationListener.badgeCounts[entry.packageName] ?: 0
                ))
            }
            val label = SymbianUi.text(this, entry.label, labelSp, gravity = Gravity.CENTER).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                if (SymbianUi.style == SymbianUi.Style.AERO) setShadowLayer(2f, 1f, 1f, Color.BLACK)
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            }
            item.addView(iconWrap)
            item.addView(label)
            favoritesRow.addView(item)
        }
    }

    private fun availableZones(): List<Zone> {
        val zones = mutableListOf(Zone.NOTIFICATIONS, Zone.FAVORITES)
        if (prefs.showToggles) zones.add(Zone.TOGGLES)
        if (prefs.showMusic) zones.add(Zone.MUSIC)
        return zones
    }

    private fun defaultFavoriteComponents(): List<String> {
        val intents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://")),
            Intent(Intent.ACTION_VIEW, android.provider.ContactsContract.Contacts.CONTENT_URI)
        )
        return intents.mapNotNull { repo.resolveDefault(it) }.distinct()
    }

    private var gaugeCalls = 0
    private fun refreshGauges() {
        fun update(kind: GaugeKind, name: String, percent: Int) {
            gaugeViews[kind]?.percent = percent
            val label = if (percent >= 0) "$name $percent%" else "$name --%"
            gaugeLabels[kind]?.let { if (it.text != label) it.text = label }
        }
        update(GaugeKind.RAM, "RAM", SystemStats.ramPercent(this))
        update(GaugeKind.CPU, "CPU", SystemStats.cpuPercent())
        // Le stockage bouge lentement : StatFs toutes les 60 s seulement.
        gaugeCalls++
        if (gaugeCalls % 12 == 1) {
            update(
                GaugeKind.INTERNAL, "Interne",
                SystemStats.storagePercent(SystemStats.internalPath())
            )
            val sd = SystemStats.sdPath(this)
            gaugeItems[GaugeKind.SD]?.visibility =
                if (sd != null) View.VISIBLE else View.GONE
            if (sd != null) update(GaugeKind.SD, "SD", SystemStats.storagePercent(sd))
        }
    }

    private fun toggleState(index: Int): Boolean = try {
        when (index) {
            0 -> (applicationContext.getSystemService(android.net.wifi.WifiManager::class.java))
                ?.isWifiEnabled == true
            1 -> android.bluetooth.BluetoothAdapter.getDefaultAdapter()?.isEnabled == true
            2 -> android.provider.Settings.Global.getInt(
                contentResolver,
                android.provider.Settings.Global.AIRPLANE_MODE_ON, 0
            ) == 1
            else -> {
                val tm = getSystemService(android.telephony.TelephonyManager::class.java)
                tm?.isDataEnabled == true
            }
        }
    } catch (_: Exception) {
        false
    }

    private fun refreshToggles() {
        val names = listOf("Wi-Fi", "Bluetooth", "Avion", "Data")
        val sliderStyle = SymbianUi.style == SymbianUi.Style.AERO ||
            SymbianUi.style == SymbianUi.Style.MAC
        toggleLabels.forEachIndexed { i, label ->
            label.text = if (sliderStyle) {
                names[i]
            } else {
                names[i] + "\n" + if (toggleState(i)) "ON" else "OFF"
            }
        }
        toggleSliders.forEach { it.visibility = if (sliderStyle) View.VISIBLE else View.GONE }
    }

    private fun activateToggle(index: Int) {
        val on = toggleState(index)
        when (index) {
            0 -> {
                // Depuis Android 10, une application ne peut plus basculer
                // le Wi-Fi elle-même : Android impose son panneau système.
                try {
                    startActivity(Intent(android.provider.Settings.Panel.ACTION_WIFI).addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
                } catch (_: Exception) {
                    openSettings(android.provider.Settings.ACTION_WIFI_SETTINGS)
                }
            }
            1 -> toggleBluetooth(on)
            2 -> openSettings(android.provider.Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            else -> openSettings(android.provider.Settings.ACTION_DATA_ROAMING_SETTINGS)
        }
        handler.postDelayed({ refreshToggles(); updateFocusUi() }, 800)
    }

    private fun toggleBluetooth(currentlyOn: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT), 91
            )
            return
        }
        try {
            val adapter = android.bluetooth.BluetoothAdapter.getDefaultAdapter()
            if (adapter == null) {
                Toast.makeText(this, "Pas de Bluetooth sur cet appareil", Toast.LENGTH_SHORT).show()
                return
            }
            @Suppress("DEPRECATION", "MissingPermission")
            val done = if (currentlyOn) adapter.disable() else adapter.enable()
            if (!done) openSettings(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
        } catch (_: Exception) {
            openSettings(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
        }
    }

    private fun openSettings(action: String) {
        try {
            startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
        } catch (_: Exception) {
            try {
                startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
            } catch (_: Exception) {
                Toast.makeText(this, "Réglages introuvables", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 91 &&
            grantResults.firstOrNull() ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            toggleBluetooth(toggleState(1))
        }
    }

    private fun refreshWeather() {
        weatherBlock.visibility = if (prefs.showWeather) View.VISIBLE else View.GONE
        if (!prefs.showWeather) return
        val hasPlace = !prefs.weatherLatitude.isNaN() && !prefs.weatherLongitude.isNaN()
        if (!hasPlace) {
            weatherTempText.text = "--°"
            weatherLabelText.text = "Météo : choisir une ville\ndans les réglages"
            return
        }
        if (prefs.weatherTemperature != Int.MIN_VALUE) {
            weatherTempText.text = "${prefs.weatherTemperature}°"
            weatherLabelText.text =
                fr.brice.s60launcher.weather.Weather.label(prefs.weatherCode) +
                    if (prefs.weatherCity.isNotEmpty()) "\n${prefs.weatherCity}" else ""
        } else {
            weatherTempText.text = "--°"
            weatherLabelText.text = prefs.weatherCity
        }
        val age = System.currentTimeMillis() - prefs.weatherUpdatedAt
        // age < 0 : horloge reculée, la valeur en cache ne doit pas
        // bloquer toute mise à jour jusqu'à rattraper l'ancien horaire.
        val stale = age < 0 || age > 30 * 60 * 1000L
        if (!stale || weatherFetching) return
        weatherFetching = true
        val lat = prefs.weatherLatitude
        val lon = prefs.weatherLongitude
        Thread {
            val now = fr.brice.s60launcher.weather.Weather.fetch(lat, lon)
            handler.post {
                weatherFetching = false
                if (isFinishing || isDestroyed) return@post
                // Ville changée pendant la requête : ne pas écraser
                // avec la météo de l'ancienne ville.
                if (prefs.weatherLatitude != lat ||
                    prefs.weatherLongitude != lon
                ) {
                    refreshWeather()
                    return@post
                }
                if (now != null) {
                    prefs.weatherTemperature = now.temperatureC
                    prefs.weatherCode = now.code
                    prefs.weatherUpdatedAt = System.currentTimeMillis()
                    refreshWeather()
                }
            }
        }.start()
    }

    private fun refreshClock() {
        val now = Date()
        val time = (if (prefs.clock24) clockFormat24 else clockFormat12).format(now)
        if (clockText.text != time) clockText.text = time
        val date = dateFormat.format(now)
            .replaceFirstChar { it.uppercase(Locale.FRENCH) }
        if (dateText.text != date) dateText.text = date
    }

    private fun refreshStatus() {
        val (level, label) = networkState()
        signalView.level = level
        if (networkText.text != label) networkText.text = label
        val count = MediaNotificationListener.notificationCount
        val notifLabel = if (count > 0) "Notif. ($count)" else "Notif."
        if (notifButton.text != notifLabel) notifButton.text = notifLabel
        batteryView.level = batteryLevel
        batteryView.charging = batteryCharging
        val battLabel = if (batteryLevel >= 0) "$batteryLevel%" else "--%"
        if (batteryText.text != battLabel) batteryText.text = battLabel
    }

    /** Nom de l'opérateur (FAI mobile), tronqué pour la barre d'état. */
    private fun carrierName(): String = try {
        val tm = getSystemService(android.telephony.TelephonyManager::class.java)
        val raw = tm?.networkOperatorName?.takeIf { it.isNotBlank() }
            ?: tm?.simOperatorName?.takeIf { it.isNotBlank() }
            ?: ""
        // Noms courts des opérateurs français, pour ne pas déplacer Notif.
        val name = when {
            raw.contains("Bouygues", ignoreCase = true) -> "Bouygues"
            raw.contains("Orange", ignoreCase = true) -> "Orange"
            raw.contains("SFR", ignoreCase = true) -> "SFR"
            raw.contains("Free", ignoreCase = true) -> "Free"
            raw.contains("La Poste", ignoreCase = true) -> "La Poste"
            raw.contains("NRJ", ignoreCase = true) -> "NRJ"
            raw.contains("Coriolis", ignoreCase = true) -> "Coriolis"
            raw.contains("Prixtel", ignoreCase = true) -> "Prixtel"
            raw.contains("Lebara", ignoreCase = true) -> "Lebara"
            raw.contains("Lycamobile", ignoreCase = true) -> "Lyca"
            else -> raw.substringBefore(' ').substringBefore('-')
        }
        if (name.length > 9) name.take(9).trimEnd() else name
    } catch (_: Exception) {
        ""
    }

    /** Type de réseau mobile : 5G, 4G, 3G, EDGE, GPRS… */
    private fun mobileNetworkType(): String = try {
        val tm = getSystemService(android.telephony.TelephonyManager::class.java)
        @Suppress("MissingPermission", "DEPRECATION")
        when (tm?.dataNetworkType) {
            android.telephony.TelephonyManager.NETWORK_TYPE_NR -> "5G"
            android.telephony.TelephonyManager.NETWORK_TYPE_LTE -> "4G"
            android.telephony.TelephonyManager.NETWORK_TYPE_HSPAP,
            android.telephony.TelephonyManager.NETWORK_TYPE_HSPA,
            android.telephony.TelephonyManager.NETWORK_TYPE_HSDPA,
            android.telephony.TelephonyManager.NETWORK_TYPE_HSUPA,
            android.telephony.TelephonyManager.NETWORK_TYPE_UMTS,
            android.telephony.TelephonyManager.NETWORK_TYPE_EVDO_0,
            android.telephony.TelephonyManager.NETWORK_TYPE_EVDO_A,
            android.telephony.TelephonyManager.NETWORK_TYPE_EVDO_B,
            android.telephony.TelephonyManager.NETWORK_TYPE_EHRPD,
            android.telephony.TelephonyManager.NETWORK_TYPE_TD_SCDMA -> "3G"
            android.telephony.TelephonyManager.NETWORK_TYPE_EDGE -> "EDGE"
            android.telephony.TelephonyManager.NETWORK_TYPE_GPRS -> "GPRS"
            android.telephony.TelephonyManager.NETWORK_TYPE_CDMA,
            android.telephony.TelephonyManager.NETWORK_TYPE_1xRTT,
            android.telephony.TelephonyManager.NETWORK_TYPE_IDEN -> "2G"
            else -> ""
        }
    } catch (_: Exception) {
        ""
    }

    /** Niveau de barres (0 à 4) et libellé opérateur + réseau actif. */
    private fun networkState(): Pair<Int, String> {
        val nowMs = System.currentTimeMillis()
        cachedNetwork?.let { if (nowMs - cachedNetworkAt < 30000L) return it }
        val result = computeNetworkState()
        cachedNetwork = result
        cachedNetworkAt = nowMs
        return result
    }

    private fun computeNetworkState(): Pair<Int, String> {
        val carrier = carrierName()
        fun label(kind: String): String = when {
            carrier.isNotEmpty() && kind.isNotEmpty() -> "$carrier · $kind"
            carrier.isNotEmpty() -> carrier
            else -> kind
        }
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
                ?: return 0 to label(mobileNetworkType()).ifEmpty { "Hors ligne" }
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ->
                    4 to label("Wi-Fi")
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ->
                    3 to label(mobileNetworkType()).ifEmpty { "Mobile" }
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ->
                    4 to label("LAN")
                else -> 2 to label(mobileNetworkType())
            }
        } catch (_: Exception) {
            3 to label(mobileNetworkType())
        }
    }

    private fun refreshMusic() {
        currentMusic = music.refresh()
        val info = currentMusic
        when {
            !music.hasNotificationAccess() -> {
                musicArt.setImageDrawable(null)
                musicTitle.text = "Musique"
                musicArtist.text = "OK : autoriser l'accès aux notifications"
                musicProgress.visibility = View.GONE
                musicTime.text = ""
            }
            info == null -> {
                musicArt.setImageDrawable(null)
                musicTitle.text = "Aucune lecture en cours"
                musicArtist.text = "Lancez Spotify, YouTube Music, VLC…"
                musicProgress.visibility = View.GONE
                musicTime.text = ""
            }
            else -> {
                val key = info.title + "|" + info.artist + "|" + info.playing
                if (key != lastMusicKey) {
                    lastMusicKey = key
                    if (info.art != null) musicArt.setImageBitmap(info.art)
                    else musicArt.setImageDrawable(null)
                    musicTitle.text =
                        (if (info.playing) "Lecture : " else "Pause : ") + info.title
                    musicArtist.text = listOf(info.artist, info.album)
                        .filter { it.isNotEmpty() }.joinToString(" — ")
                }
                if (info.durationMs > 0) {
                    musicProgress.visibility = View.VISIBLE
                    musicProgress.progress =
                        (info.positionMs * 1000 / info.durationMs).toInt().coerceIn(0, 1000)
                    musicTime.text = "${formatTime(info.positionMs)} / ${formatTime(info.durationMs)}"
                } else {
                    musicProgress.visibility = View.GONE
                    musicTime.text = formatTime(info.positionMs)
                }
            }
        }
    }

    private fun formatTime(ms: Long): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        return "%d:%02d".format(totalSec / 60, totalSec % 60)
    }

    private fun updateFocusUi() {
        for (i in 0 until favoritesRow.childCount) {
            val selected = zone == Zone.FAVORITES && i == favIndex
            SymbianUi.highlightRow(favoritesRow.getChildAt(i), selected)
        }
        toggleViews.forEachIndexed { i, view ->
            val on = toggleState(i)
            val selected = zone == Zone.TOGGLES && i == toggleIndex
            when (SymbianUi.style) {
                SymbianUi.Style.AERO, SymbianUi.Style.MAC -> {
                    // La case porte la sélection, le slider reste petit dedans.
                    view.background = SymbianUi.panelDrawable(selected)
                    toggleSliders[i].background = SymbianUi.toggleDrawable(selected, on)
                    toggleLabels[i].setTextColor(SymbianUi.TEXT)
                }
                SymbianUi.Style.WIN95 -> {
                    view.background = SymbianUi.toggleDrawable(selected, on)
                    toggleLabels[i].setTextColor(
                        if (selected) Color.WHITE else Color.BLACK
                    )
                }
                SymbianUi.Style.FLAT -> {
                    view.background = SymbianUi.toggleDrawable(selected, on)
                    toggleLabels[i].setTextColor(
                        if (selected) SymbianUi.BLUE_DARK else Color.WHITE
                    )
                }
            }
            view.alpha = if (on || selected) 1f else 0.8f
        }
        musicPanel.background = SymbianUi.panelDrawable(zone == Zone.MUSIC)
        notifButton.background = SymbianUi.panelDrawable(zone == Zone.NOTIFICATIONS)
        centerHintText.text = when (zone) {
            Zone.NOTIFICATIONS -> "OK : notifications"
            Zone.FAVORITES -> "OK : ouvrir"
            Zone.TOGGLES -> "OK : activer"
            Zone.MUSIC -> "< OK : lecture/pause >"
        }
    }

    private fun onMusicActivate() {
        zone = Zone.MUSIC
        updateFocusUi()
        when {
            !music.hasNotificationAccess() -> {
                try {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
                } catch (_: Exception) {
                }
            }
            currentMusic != null -> {
                music.playPause()
                handler.postDelayed({ refreshMusic() }, 350L)
            }
            else -> ActionExecutor.execute(this, Prefs.ACTION_MUSIC)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        idleSeconds = 0
        if (::screensaver.isInitialized && screensaver.visibility == View.VISIBLE) {
            screensaver.stop()
            screensaver.visibility = View.GONE
            return true
        }
        // Touche maintenue : ne pas relancer l'action en rafale
        // (touches programmables, Menu, Appel, chiffres, média).
        // Les flèches et le volume gardent leur répétition.
        if (event.repeatCount > 0 &&
            event.keyCode !in intArrayOf(
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.KEYCODE_VOLUME_MUTE
            )
        ) return true
        when {
            prefs.isLeftSoftKey(event) -> {
                ActionExecutor.execute(this, prefs.leftAction); return true
            }
            prefs.isRightSoftKey(event) -> {
                ActionExecutor.execute(this, prefs.rightAction); return true
            }
            event.keyCode == KeyEvent.KEYCODE_MENU -> {
                startActivity(Intent(this, DrawerActivity::class.java)); return true
            }
            event.keyCode == KeyEvent.KEYCODE_CALL -> {
                ActionExecutor.execute(this, Prefs.ACTION_PHONE); return true
            }
            event.keyCode == KeyEvent.KEYCODE_BACK -> return true // Un launcher ne se ferme pas avec Retour.
            event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> {
                when (zone) {
                    Zone.MUSIC -> {
                        music.previous()
                        handler.postDelayed({ refreshMusic() }, 350L)
                    }
                    Zone.TOGGLES -> if (toggleIndex > 0) {
                        toggleIndex--; updateFocusUi()
                    }
                    Zone.FAVORITES -> if (favIndex > 0) {
                        favIndex--; updateFocusUi()
                    }
                    Zone.NOTIFICATIONS -> Unit
                }
                return true
            }
            event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> {
                when (zone) {
                    Zone.MUSIC -> {
                        music.next()
                        handler.postDelayed({ refreshMusic() }, 350L)
                    }
                    Zone.TOGGLES -> if (toggleIndex < toggleViews.size - 1) {
                        toggleIndex++; updateFocusUi()
                    }
                    Zone.FAVORITES -> if (favIndex < favorites.size - 1) {
                        favIndex++; updateFocusUi()
                    }
                    Zone.NOTIFICATIONS -> Unit
                }
                return true
            }
            event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> {
                val zones = availableZones()
                val next = zones.getOrNull(zones.indexOf(zone) + 1)
                if (next != null) {
                    zone = next; updateFocusUi()
                }
                return true
            }
            event.keyCode == KeyEvent.KEYCODE_DPAD_UP -> {
                val zones = availableZones()
                val previous = zones.getOrNull(zones.indexOf(zone) - 1)
                if (previous != null) {
                    zone = previous; updateFocusUi()
                }
                return true
            }
            event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER || event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (event.repeatCount > 0) return true
                when (zone) {
                    Zone.NOTIFICATIONS ->
                        startActivity(Intent(this, NotificationsActivity::class.java))
                    Zone.TOGGLES -> activateToggle(toggleIndex)
                    Zone.MUSIC -> onMusicActivate()
                    Zone.FAVORITES -> favorites.getOrNull(favIndex)?.let { repo.launch(it) }
                }
                return true
            }
            event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || event.keyCode == KeyEvent.KEYCODE_HEADSETHOOK -> {
                music.playPause()
                handler.postDelayed({ refreshMusic() }, 350L)
                return true
            }
            event.keyCode == KeyEvent.KEYCODE_MEDIA_NEXT -> {
                music.next(); handler.postDelayed({ refreshMusic() }, 350L); return true
            }
            event.keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                music.previous(); handler.postDelayed({ refreshMusic() }, 350L); return true
            }
            event.keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 -> {
                if (prefs.numericShortcuts) {
                    val index = event.keyCode - KeyEvent.KEYCODE_1
                    favorites.getOrNull(index)?.let { repo.launch(it); return true }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun dp(value: Int): Int = SymbianUi.dp(this, value)
}
