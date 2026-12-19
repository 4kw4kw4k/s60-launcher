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
    private lateinit var networkTypeText: TextView
    private lateinit var notifButton: TextView
    private lateinit var batteryView: BatteryView
    private lateinit var batteryText: TextView
    private lateinit var clockText: TextView
    private lateinit var dateText: TextView
    private lateinit var weatherBlock: LinearLayout
    private lateinit var weatherTempText: TextView
    private lateinit var weatherLabelText: TextView
    private var weatherFetching = false
    private var weatherLastAttemptAt = 0L
    private var lastFavoritesSignature: String? = null
    private var hotspotCachedAt = -10000L
    private var hotspotCachedValue = false
    private var phoneListener: NetworkPhoneListener? = null
    private lateinit var favoritesRow: LinearLayout
    private lateinit var gaugesRow: LinearLayout
    private lateinit var togglesRow: LinearLayout
    private val toggleViews = mutableListOf<LinearLayout>()
    private val toggleLabels = mutableListOf<TextView>()
    private val toggleSliders = mutableListOf<View>()
    private var toggleIndex = 0
    private var currentToggleIds: List<String> = emptyList()
    private var torchOn = false
    private var torchCallbackRegistered = false
    private val gaugeViews = mutableMapOf<GaugeKind, GaugeView>()
    private val gaugeLabels = mutableMapOf<GaugeKind, TextView>()
    private val gaugeItems = mutableMapOf<GaugeKind, LinearLayout>()
    private lateinit var catMascot: CatMascotView
    private lateinit var softBar: LinearLayout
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
    private var cachedNetwork: NetworkStatus.Status? = null
    private var cachedNetworkAt = 0L
    private val clockFormat24 = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val clockFormat12 = SimpleDateFormat("h:mm a", Locale.getDefault())
    private val dateFormat = SimpleDateFormat("EEEE d MMMM", Locale.FRENCH)
    private var lastBadgeCounts: Map<String, Int> = emptyMap()
    private var cachedAllApps: List<AppEntry> = emptyList()
    private val ticker = object : Runnable {
        override fun run() {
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
            // Musique : 2 s en lecture (progression), 20 s sinon
            // (le retour sur l'accueil rafraîchit de toute façon).
            val musicEvery = if (currentMusic?.playing == true) 2 else 20
            if (prefs.showMusic && tickCount % musicEvery == 0) refreshMusic()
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
        // Type de réseau (4G/3G) : sans READ_PHONE_STATE, Android
        // renvoie UNKNOWN en silence. On demande une fois, et une
        // seconde fois seulement si Android autorise de réexpliquer
        // (rationale) après un premier refus. Le drapeau n'est posé
        // qu'à la réponse : avant la 1.7.31 il était posé avant, donc
        // un dialogue manqué ou refusé bloquait le 4G pour toujours.
        if (!NetworkStatus.hasPhonePermission(this) &&
            (!prefs.phonePermissionAsked ||
                shouldShowRequestPermissionRationale(
                    android.Manifest.permission.READ_PHONE_STATE
                ))
        ) {
            requestPermissions(
                arrayOf(android.Manifest.permission.READ_PHONE_STATE), 92
            )
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        zone = Zone.FAVORITES
        favIndex = 0
        refreshAll()
    }

    override fun onResume() {
        super.onResume()
        SymbianUi.closeInternalScreens = false
        SymbianUi.applyBrightness(this, prefs)
        SymbianUi.refreshTheme(this, prefs)
        if (appliedTheme != SymbianUi.currentThemeBase() || appliedStyle != SymbianUi.style) {
            recreate()
            return
        }
        hideSystemBars()
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        registerPhoneListener()
        refreshAll()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
        unregisterPhoneListener()
        if (::catMascot.isInitialized) catMascot.stop()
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
        // Opérateur tronquable, type réseau dans un slot fixe réservé
        // juste après : avant, le libellé unique « Opérateur · 4G »
        // était tronqué par la fin et c'est le 4G qui disparaissait.
        networkText = SymbianUi.text(this, "", 11f, bold = true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxWidth = dp(66)
        }
        networkTypeText = SymbianUi.text(this, "", 11f, bold = true).apply {
            maxLines = 1
            // 32 dp réservés : assez pour « · 4G », « · EDGE »
            // déborde le slot sans jamais être tronqué, et le bouton
            // Notif. ne saute pas quand le type change.
            minWidth = dp(32)
        }
        notifButton = SymbianUi.text(this, "Notif.", 12f, bold = true, gravity = Gravity.CENTER).apply {
            setPadding(dp(7), dp(6), dp(7), dp(6))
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
        statusBar.addView(networkTypeText, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(2) })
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

        // Boutons de raccourcis choisis dans les réglages (Wi-Fi,
        // Bluetooth, partage de connexion, torche…) : reconstruits
        // à chaque retour sur l'accueil si la sélection a changé.
        togglesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(3), dp(3), dp(3))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                leftMargin = dp(6); rightMargin = dp(6); topMargin = dp(5)
            }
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
        softBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SymbianUi.barDrawable()
            setPadding(dp(8), dp(7), dp(8), dp(7))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        leftSoftText = SymbianUi.text(this, "App", 14f, bold = true)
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

        // Mascotte chat (sprites fournis par Brice) : superposition
        // transparente, aucun focus ni touche captés.
        catMascot = CatMascotView(this).apply {
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }
        root.addView(catMascot)


        setContentView(root)
    }

    private fun refreshAll() {
        SymbianUi.applyWallpaper(this, prefs, wallpaper)
        dateText.visibility = if (prefs.showDate) View.VISIBLE else View.GONE
        musicPanel.visibility = if (prefs.showMusic) View.VISIBLE else View.GONE
        catMascot.visibility = if (prefs.showMascot) View.VISIBLE else View.GONE
        if (prefs.showMascot) catMascot.start() else catMascot.stop()
        // Zone libre du chat : sous les raccourcis, au-dessus du
        // lecteur de musique (ou de la barre des touches s'il est masqué).
        catMascot.post {
            val top = togglesRow.bottom
            val bottom = if (prefs.showMusic && musicPanel.top > top) musicPanel.top
                else softBar.top
            catMascot.setFreeZone(top, bottom)
        }
        gaugesRow.visibility = if (prefs.showGauges) View.VISIBLE else View.GONE
        if (currentToggleIds != prefs.toggleShortcuts()) rebuildToggles()
        togglesRow.visibility =
            if (prefs.showToggles && currentToggleIds.isNotEmpty()) View.VISIBLE
            else View.GONE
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
        // Reconstruction seulement si l'affichage change vraiment :
        // avant, chaque retour accueil et chaque pastille (même d'une
        // app non favorite) recréait les 5 vues et relisait les icônes.
        val signature = buildString {
            append(prefs.iconSize).append('/').append(prefs.textSize)
                .append('/').append(SymbianUi.style).append('/')
                .append(prefs.iconPack)
            for (entry in favorites) {
                append('|').append(entry.component).append('=')
                    .append(entry.label).append('#')
                    .append(MediaNotificationListener.badgeCounts[entry.packageName] ?: 0)
                    .append('#').append(prefs.customIcon(entry.component) ?: "")
            }
        }
        if (signature == lastFavoritesSignature &&
            favoritesRow.childCount == favorites.size
        ) return
        lastFavoritesSignature = signature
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
        if (prefs.showToggles && currentToggleIds.isNotEmpty()) zones.add(Zone.TOGGLES)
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

    /** Reconstruit les boutons selon la sélection des réglages. */
    private fun rebuildToggles() {
        currentToggleIds = prefs.toggleShortcuts()
        if (toggleIndex >= currentToggleIds.size) {
            toggleIndex = (currentToggleIds.size - 1).coerceAtLeast(0)
        }
        toggleViews.clear()
        toggleLabels.clear()
        toggleSliders.clear()
        togglesRow.removeAllViews()
        val count = currentToggleIds.size
        currentToggleIds.forEachIndexed { index, id ->
            val label = SymbianUi.text(
                this, Prefs.toggleLabel(id),
                if (count >= 5) 10f else 11f,
                bold = true, gravity = Gravity.CENTER
            ).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val slider = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    dp(if (count >= 5) 48 else 68), dp(26)
                ).apply { topMargin = dp(4) }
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
    }

    /** État réel du raccourci quand Android permet de le lire. */
    private fun toggleState(id: String): Boolean = try {
        when (id) {
            "wifi" -> (applicationContext.getSystemService(
                android.net.wifi.WifiManager::class.java
            ))?.isWifiEnabled == true
            "bluetooth" ->
                android.bluetooth.BluetoothAdapter.getDefaultAdapter()?.isEnabled == true
            "airplane" -> android.provider.Settings.Global.getInt(
                contentResolver,
                android.provider.Settings.Global.AIRPLANE_MODE_ON, 0
            ) == 1
            "data" -> getSystemService(android.telephony.TelephonyManager::class.java)
                ?.isDataEnabled == true
            "hotspot" -> hotspotOn()
            "torch" -> torchOn
            "gps" -> android.provider.Settings.Secure.getInt(
                contentResolver,
                android.provider.Settings.Secure.LOCATION_MODE,
                android.provider.Settings.Secure.LOCATION_MODE_OFF
            ) != android.provider.Settings.Secure.LOCATION_MODE_OFF
            "dnd" -> {
                val nm = getSystemService(
                    android.app.NotificationManager::class.java
                )
                nm != null && nm.currentInterruptionFilter !=
                    android.app.NotificationManager.INTERRUPTION_FILTER_ALL &&
                    nm.currentInterruptionFilter !=
                    android.app.NotificationManager.INTERRUPTION_FILTER_UNKNOWN
            }
            "rotation" -> android.provider.Settings.System.getInt(
                contentResolver,
                android.provider.Settings.System.ACCELEROMETER_ROTATION, 0
            ) == 1
            "brightness" -> prefs.brightness >= 0
            else -> false
        }
    } catch (_: Exception) {
        false
    }

    /**
     * Point d'accès Wi-Fi actif ? L'API publique n'expose pas l'état :
     * on tente la méthode cachée du WifiManager, puis la présence d'une
     * interface réseau de partage active (ap0, swlan0…).
     */
    private fun hotspotOn(): Boolean {
        // Réflexion + énumération des interfaces réseau : trop cher
        // pour être refait à chaque touche de navigation (updateFocusUi
        // relit l'état de chaque raccourci). Cache de 5 s, invalidé à
        // l'activation d'un raccourci.
        val nowMs = android.os.SystemClock.elapsedRealtime()
        if (nowMs - hotspotCachedAt < 5000L) return hotspotCachedValue
        val value = hotspotOnUncached()
        hotspotCachedAt = nowMs
        hotspotCachedValue = value
        return value
    }

    private fun hotspotOnUncached(): Boolean {
        try {
            val wm = applicationContext.getSystemService(
                android.net.wifi.WifiManager::class.java
            )
            if (wm != null) {
                val method = wm.javaClass.getMethod("isWifiApEnabled")
                return method.invoke(wm) as? Boolean == true
            }
        } catch (_: Exception) {
            // Méthode cachée bloquée : repli sur les interfaces.
        }
        return try {
            val interfaces = java.net.NetworkInterface.getNetworkInterfaces()
            var found = false
            while (!found && interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                val name = iface.name.lowercase(java.util.Locale.ROOT)
                if ((name.startsWith("ap") || name.startsWith("swlan") ||
                        name.contains("tether")) && iface.isUp
                ) found = true
            }
            found
        } catch (_: Exception) {
            false
        }
    }

    private fun refreshToggles() {
        val sliderStyle = SymbianUi.style == SymbianUi.Style.AERO ||
            SymbianUi.style == SymbianUi.Style.MAC
        toggleLabels.forEachIndexed { i, label ->
            val id = currentToggleIds.getOrNull(i) ?: return@forEachIndexed
            val name = Prefs.toggleLabel(id)
            val text = if (sliderStyle) {
                name
            } else {
                name + "\n" + if (toggleState(id)) "ON" else "OFF"
            }
            if (label.text != text) label.text = text
        }
        val sliderVisibility = if (sliderStyle) View.VISIBLE else View.GONE
        toggleSliders.forEach {
            if (it.visibility != sliderVisibility) it.visibility = sliderVisibility
        }
    }

    private fun activateToggle(index: Int) {
        val id = currentToggleIds.getOrNull(index) ?: return
        val on = toggleState(id)
        when (id) {
            "wifi" -> {
                // Depuis Android 10, une application ne peut plus basculer
                // le Wi-Fi elle-même : Android impose son panneau système.
                try {
                    startActivity(Intent(android.provider.Settings.Panel.ACTION_WIFI).addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
                } catch (_: Exception) {
                    openSettings(android.provider.Settings.ACTION_WIFI_SETTINGS)
                }
            }
            "bluetooth" -> toggleBluetooth(on)
            "airplane" ->
                openSettings(android.provider.Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            "data" -> openSettings(android.provider.Settings.ACTION_DATA_ROAMING_SETTINGS)
            "hotspot" -> openSettings(
                "android.settings.WIFI_AP_SETTINGS",
                "android.settings.TETHER_SETTINGS"
            )
            "torch" -> toggleTorch(on)
            "gps" -> openSettings(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            "dnd" -> openSettings(
                "android.settings.ZEN_MODE_SETTINGS",
                android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS
            )
            "rotation" -> openSettings(android.provider.Settings.ACTION_DISPLAY_SETTINGS)
            "brightness" -> cycleBrightness()
        }
        hotspotCachedAt = -10000L
        handler.postDelayed({
            hotspotCachedAt = -10000L
            refreshToggles(); updateFocusUi()
        }, 800)
    }

    /** Lampe torche via CameraManager, sans permission caméra. */
    private fun toggleTorch(currentlyOn: Boolean) {
        try {
            val cm = getSystemService(android.hardware.camera2.CameraManager::class.java)
            val cameraId = cm?.cameraIdList?.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(
                    android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE
                ) == true
            }
            if (cm == null || cameraId == null) {
                Toast.makeText(
                    this, "Pas de flash sur cet appareil", Toast.LENGTH_SHORT
                ).show()
                return
            }
            if (!torchCallbackRegistered) {
                torchCallbackRegistered = true
                cm.registerTorchCallback(
                    object : android.hardware.camera2.CameraManager.TorchCallback() {
                        override fun onTorchModeChanged(id: String, enabled: Boolean) {
                            torchOn = enabled
                            handler.post { refreshToggles(); updateFocusUi() }
                        }
                    },
                    handler
                )
            }
            cm.setTorchMode(cameraId, !currentlyOn)
            torchOn = !currentlyOn
        } catch (_: Exception) {
            Toast.makeText(this, "Torche indisponible", Toast.LENGTH_SHORT).show()
        }
    }

    /** Luminosité du launcher : cycle 25/50/75/100 % puis Auto. */
    private fun cycleBrightness() {
        val steps = intArrayOf(64, 128, 191, 255, -1)
        val current = prefs.brightness
        val next = when {
            current < 0 -> steps[0]
            current < 96 -> steps[1]
            current < 160 -> steps[2]
            current < 224 -> steps[3]
            else -> steps[4]
        }
        prefs.brightness = next
        SymbianUi.applyBrightness(this, prefs)
        Toast.makeText(
            this,
            if (next < 0) "Luminosité : Auto"
            else "Luminosité : ${next * 100 / 255} %",
            Toast.LENGTH_SHORT
        ).show()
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

    private fun openSettings(action: String, vararg fallbacks: String) {
        for (candidate in listOf(action) + fallbacks +
            android.provider.Settings.ACTION_SETTINGS) {
            try {
                startActivity(
                    Intent(candidate).addFlags(
                        Intent.FLAG_ACTIVITY_NO_HISTORY or
                            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                    )
                )
                return
            } catch (_: Exception) {
                // Écran suivant.
            }
        }
        Toast.makeText(this, "Réglages introuvables", Toast.LENGTH_SHORT).show()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 92) {
            // Réponse reçue (accord ou refus) : ne plus redemander en
            // boucle, sauf rationale Android après un premier refus.
            prefs.phonePermissionAsked = true
            cachedNetwork = null
            registerPhoneListener()
            refreshStatus()
        }
        if (requestCode == 91 &&
            grantResults.firstOrNull() ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            toggleBluetooth(toggleState("bluetooth"))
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
        // Échec précédent (hors ligne…) : ne pas relancer une requête
        // réseau à chaque retour sur l'accueil, attendre 10 minutes.
        val nowMs = System.currentTimeMillis()
        if (weatherLastAttemptAt > 0 &&
            nowMs - weatherLastAttemptAt < 10 * 60 * 1000L &&
            prefs.weatherUpdatedAt < weatherLastAttemptAt
        ) return
        weatherLastAttemptAt = nowMs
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
        val status = networkState()
        signalView.level = status.bars
        if (networkText.text != status.carrier) networkText.text = status.carrier
        val typeText = when {
            status.typeLabel.isEmpty() -> ""
            status.carrier.isNotEmpty() -> "· " + status.typeLabel
            else -> status.typeLabel
        }
        if (networkTypeText.text != typeText) networkTypeText.text = typeText
        val count = MediaNotificationListener.notificationCount
        val notifLabel = if (count > 0) "Notif. ($count)" else "Notif."
        if (notifButton.text != notifLabel) notifButton.text = notifLabel
        batteryView.level = batteryLevel
        batteryView.charging = batteryCharging
        val battLabel = if (batteryLevel >= 0) "$batteryLevel%" else "--%"
        if (batteryText.text != battLabel) batteryText.text = battLabel
    }

    /** Opérateur + type réseau, en cache 30 s, invalidé par le listener. */
    private fun networkState(): NetworkStatus.Status {
        val nowMs = System.currentTimeMillis()
        cachedNetwork?.let { if (nowMs - cachedNetworkAt < 30000L) return it }
        val result = NetworkStatus.read(this)
        cachedNetwork = result
        cachedNetworkAt = nowMs
        return result
    }

    /**
     * Écoute téléphonie au premier plan seulement : un changement
     * d'enregistrement ou de type de données invalide le cache réseau
     * tout de suite, sans sondage. Sans permission, pas d'écoute.
     */
    private fun registerPhoneListener() {
        if (phoneListener != null || !NetworkStatus.hasPhonePermission(this)) return
        try {
            val tm = getSystemService(android.telephony.TelephonyManager::class.java)
                ?: return
            val listener: NetworkPhoneListener =
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    DisplayInfoPhoneListener { onPhoneStateChanged() }
                } else {
                    NetworkPhoneListener { onPhoneStateChanged() }
                }
            var events = android.telephony.PhoneStateListener
                .LISTEN_DATA_CONNECTION_STATE or
                android.telephony.PhoneStateListener.LISTEN_SERVICE_STATE
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                events = events or android.telephony.PhoneStateListener
                    .LISTEN_DISPLAY_INFO_CHANGED
            }
            @Suppress("DEPRECATION")
            tm.listen(listener, events)
            phoneListener = listener
        } catch (_: Exception) {
            phoneListener = null
        }
    }

    private fun unregisterPhoneListener() {
        val listener = phoneListener ?: return
        phoneListener = null
        try {
            val tm = getSystemService(android.telephony.TelephonyManager::class.java)
            @Suppress("DEPRECATION")
            tm?.listen(
                listener,
                android.telephony.PhoneStateListener.LISTEN_NONE
            )
        } catch (_: Exception) {
        }
    }

    private fun onPhoneStateChanged() {
        handler.post {
            cachedNetwork = null
            if (!isFinishing && !isDestroyed) refreshStatus()
        }
    }

    private fun refreshMusic() {
        currentMusic = music.refresh()
        val info = currentMusic
        when {
            !music.hasNotificationAccess() -> {
                if (lastMusicKey != "no-access") {
                    lastMusicKey = "no-access"
                    musicArt.setImageDrawable(null)
                    musicTitle.text = "Musique"
                    musicArtist.text = "OK : autoriser l'accès aux notifications"
                    musicProgress.visibility = View.GONE
                    musicTime.text = ""
                }
            }
            info == null -> {
                if (lastMusicKey != "no-music") {
                    lastMusicKey = "no-music"
                    musicArt.setImageDrawable(null)
                    musicTitle.text = "Aucune lecture en cours"
                    musicArtist.text = "Lancez Spotify, YouTube Music, VLC…"
                    musicProgress.visibility = View.GONE
                    musicTime.text = ""
                }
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
                val timeText = if (info.durationMs > 0) {
                    if (musicProgress.visibility != View.VISIBLE) {
                        musicProgress.visibility = View.VISIBLE
                    }
                    val progress = (info.positionMs * 1000 / info.durationMs)
                        .toInt().coerceIn(0, 1000)
                    if (musicProgress.progress != progress) {
                        musicProgress.progress = progress
                    }
                    "${formatTime(info.positionMs)} / ${formatTime(info.durationMs)}"
                } else {
                    if (musicProgress.visibility != View.GONE) {
                        musicProgress.visibility = View.GONE
                    }
                    formatTime(info.positionMs)
                }
                if (musicTime.text != timeText) musicTime.text = timeText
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
            val on = toggleState(currentToggleIds.getOrNull(i) ?: "")
            val selected = zone == Zone.TOGGLES && i == toggleIndex
            // Chaque touche recréait tous les drawables de fond : ne
            // redessiner que les vues dont l'état visuel a changé.
            val visualSig = (if (selected) 2 else 0) or (if (on) 1 else 0)
            if (view.tag == visualSig) return@forEachIndexed
            view.tag = visualSig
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
                SymbianUi.Style.FLAT, SymbianUi.Style.NATIVE -> {
                    view.background = SymbianUi.toggleDrawable(selected, on)
                    toggleLabels[i].setTextColor(
                        if (selected) {
                            if (SymbianUi.style == SymbianUi.Style.NATIVE) {
                                0xFF111111.toInt()
                            } else {
                                SymbianUi.BLUE_DARK
                            }
                        } else {
                            Color.WHITE
                        }
                    )
                }
            }
            view.alpha = if (on || selected) 1f else 0.8f
        }
        val musicSig = if (zone == Zone.MUSIC) 1 else 0
        if (musicPanel.tag != musicSig) {
            musicPanel.tag = musicSig
            musicPanel.background = SymbianUi.panelDrawable(zone == Zone.MUSIC)
        }
        val notifSig = if (zone == Zone.NOTIFICATIONS) 1 else 0
        if (notifButton.tag != notifSig) {
            notifButton.tag = notifSig
            notifButton.background =
                SymbianUi.panelDrawable(zone == Zone.NOTIFICATIONS)
        }
        val hint = when (zone) {
            Zone.NOTIFICATIONS -> "OK : notifications"
            Zone.FAVORITES -> "OK : ouvrir"
            Zone.TOGGLES -> "OK : activer"
            Zone.MUSIC -> "< OK : lecture/pause >"
        }
        if (centerHintText.text != hint) centerHintText.text = hint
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
        if (::catMascot.isInitialized && prefs.showMascot) catMascot.onNavigate()
        // Touche maintenue : ne pas relancer l'action en rafale
        // (touches programmables, Menu, Appel, chiffres, média).
        // Les flèches et le volume gardent leur répétition.
        if (event.repeatCount > 0 && event.keyCode !in REPEAT_KEYS) return true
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

    companion object {
        // Touches dont la répétition par maintien reste active.
        private val REPEAT_KEYS = intArrayOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE
        )
    }
}
