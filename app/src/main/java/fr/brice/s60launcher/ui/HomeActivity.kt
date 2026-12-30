package fr.brice.s60launcher.ui

import fr.brice.s60launcher.L
import fr.brice.s60launcher.R

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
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
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Écran d'accueil façon Symbian S60 (N95/N70), entièrement pilotable au clavier physique.
 * Zones de focus : rangée de favoris (Active Standby) puis panneau musical.
 */
class HomeActivity : S60Activity() {

    private enum class Zone { NOTIFICATIONS, FAVORITES, CALENDAR, TOGGLES, MUSIC }

    private lateinit var prefs: Prefs
    private var appliedTheme: Int? = null
    private var appliedLanguage: String? = null
    private var appliedStyle: SymbianUi.Style? = null
    private var appliedContrast: String? = null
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
    private lateinit var analogClock: AnalogClockView
    private lateinit var segmentedClock: SegmentedClockView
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
    private lateinit var homeColumn: LinearLayout
    private lateinit var favoritesRow: LinearLayout
    private lateinit var gaugesRow: LinearLayout
    private lateinit var togglesRow: LinearLayout
    private lateinit var calendarRow: LinearLayout
    private lateinit var calendarTitle: TextView
    private lateinit var calendarGrid: LinearLayout
    // Mois affiché par le calendrier accueil, en décalage par
    // rapport au mois courant (flèches gauche/droite, OK = retour
    // au mois courant). Remis à zéro à chaque retour Home.
    private var calendarMonthOffset = 0
    private var calendarSignature = ""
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
    private lateinit var mascot: MascotView
    private lateinit var softBar: LinearLayout
    private lateinit var musicPanel: LinearLayout
    private lateinit var musicArt: ImageView
    private lateinit var musicTitle: TextView
    private lateinit var musicArtist: TextView
    // Textes complets du panneau musique : le libellé affiché est
    // ajusté/défilant selon le curseur, la source reste entière.
    private var musicTitleFull = ""
    private var musicArtistFull = ""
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
    private val clockFormat24Sec = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val clockFormat12Sec = SimpleDateFormat("h:mm:ss a", Locale.getDefault())
    private fun dateFormat() = SimpleDateFormat(
        when (fr.brice.s60launcher.L.locale().language) {
            "en" -> "EEEE, d MMMM"
            // Ordre japonais : mois, jour, jour de semaine.
            "ja" -> "M月d日 EEEE"
            else -> "EEEE d MMMM"
        },
        fr.brice.s60launcher.L.locale()
    )
    private var lastBadgeCounts: Map<String, Int> = emptyMap()
    private var cachedAllApps: List<AppEntry> = emptyList()
    private val ticker = object : Runnable {
        override fun run() {
            tickCount++
            // Horloge LCD sectionnelle : secondes affichées,
            // rafraîchissement chaque seconde quand elle est
            // visible ; sinon seulement au changement de minute.
            val minute = (System.currentTimeMillis() / 60000L).toInt()
            if (::segmentedClock.isInitialized &&
                segmentedClock.visibility == View.VISIBLE
            ) {
                refreshClock()
            }
            if (minute != lastClockMinute) {
                lastClockMinute = minute
                refreshClock()
                refreshStatus()
                // Passage de minuit : aujourd'hui et le mois suivent.
                if (prefs.homeCalendar != 0) refreshCalendar()
            }
            // Pastilles : comparaison de map, quasi gratuite, chaque seconde
            // pour rester réactif à l'arrivée d'un SMS.
            if (MediaNotificationListener.badgeCounts != lastBadgeCounts) {
                lastBadgeCounts = MediaNotificationListener.badgeCounts
                loadFavorites(cachedAllApps.ifEmpty { repo.loadApps() })
                updateFocusUi()
                refreshStatus()
            }
            if (prefs.showGauges && prefs.homeCalendar != 2 && tickCount % 5 == 0) refreshGauges()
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
        appliedLanguage = fr.brice.s60launcher.L.locale().language
        appliedStyle = SymbianUi.style
        appliedContrast = SymbianUi.homeContrastKey
        repo = AppRepository(this)
        music = MusicController(this)
        buildUi()
        // Type de réseau (4G/3G) : sans READ_PHONE_STATE, Android
        // renvoie UNKNOWN en silence. On demande une fois, et une
        // seconde fois seulement si Android autorise de réexpliquer
        // (rationale) après un premier refus. Le drapeau n'est posé
        // qu'à la réponse : avant la 1.7.31 il était posé avant, donc
        // un dialogue manqué ou refusé bloquait le 4G pour toujours.
        // Avant Android 6, permission accordée à l'installation :
        // hasPhonePermission() répond oui et rien n'est demandé.
        if (!NetworkStatus.hasPhonePermission(this) &&
            (!prefs.phonePermissionAsked ||
                Compat.shouldShowRationale(
                    this, android.Manifest.permission.READ_PHONE_STATE
                ))
        ) {
            Compat.requestPermission(
                this, android.Manifest.permission.READ_PHONE_STATE, 92
            )
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        zone = Zone.FAVORITES
        favIndex = 0
        calendarMonthOffset = 0
        refreshAll()
    }

    override fun onResume() {
        super.onResume()
        SymbianUi.closeInternalScreens = false
        SymbianUi.applyBrightness(this, prefs)
        SymbianUi.refreshTheme(this, prefs)
        if (appliedTheme != SymbianUi.currentThemeBase() ||
            appliedLanguage != fr.brice.s60launcher.L.locale().language ||
            appliedStyle != SymbianUi.style ||
            appliedContrast != SymbianUi.homeContrastKey ||
            textSizeChanged() || dayNightChanged()
        ) {
            recreate()
            return
        }
        hideSystemBars()
        // Focus clavier garanti dès l'ouverture, même si le firmware
        // démarre en mode tactile/pointeur (Kyocera KYF42).
        window.decorView.isFocusable = true
        window.decorView.isFocusableInTouchMode = true
        window.decorView.requestFocus()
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
        if (::mascot.isInitialized) mascot.stop()
        // Torche ancienne génération : ne pas garder la caméra
        // ouverte quand l'accueil passe en arrière-plan.
        if (legacyTorchCamera != null) toggleTorchLegacy(true)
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

    /**
     * Ombre franche du texte posé sur le fond, dans la couleur
     * opposée au texte adapté. Aucune ombre sur plaque (le contraste
     * y est déjà garanti) ni hors thème Aero, pour garder
     * l'identité des autres thèmes.
     */
    private fun applyHomeShadow(view: android.widget.TextView) {
        if (SymbianUi.style != SymbianUi.Style.AERO) return
        if (SymbianUi.HOME_SCRIM != Color.TRANSPARENT) return
        view.setShadowLayer(
            3f, 0f, 1f,
            if (SymbianUi.HOME_TEXT == Color.BLACK) 0x99FFFFFF.toInt()
            else 0xB3000000.toInt()
        )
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
        homeColumn = column
        root.addView(column)

        // Barre d'état Symbian : indicateurs dessinés (pas de glyphes
        // Unicode, mal rendus par certaines polices Keitai) et bouton
        // Notifications toujours visible, accessible avec la flèche haut.
        // FrameLayout et non LinearLayout à espaces flexibles : les blocs
        // gauche (signal/opérateur) et droite (batterie) n'ont pas la même
        // largeur, deux espaces égaux décalaient donc Notif. du centre.
        // Ici Notif. est centré sur la barre elle-même, voisins aux bords.
        val statusBar = FrameLayout(this).apply {
            background = SymbianUi.barDrawable()
            setPadding(dp(6), dp(3), dp(6), dp(3))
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
            setPadding(dp(7), dp(4), dp(7), dp(4))
            background = SymbianUi.panelDrawable(false)
            setOnClickListener {
                zone = Zone.NOTIFICATIONS
                updateFocusUi()
                startActivity(Intent(this@HomeActivity, NotificationsActivity::class.java))
            }
        }
        batteryView = BatteryView(this)
        batteryText = SymbianUi.text(this, "", 12f, bold = true, gravity = Gravity.END)
        val statusLeft = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.CENTER_VERTICAL)
        }
        statusLeft.addView(signalView)
        statusLeft.addView(networkText, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(4) })
        statusLeft.addView(networkTypeText, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(2) })
        val statusRight = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.CENTER_VERTICAL)
        }
        statusRight.addView(batteryView)
        statusRight.addView(batteryText, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(4) })
        statusBar.addView(statusLeft)
        statusBar.addView(statusRight)
        statusBar.addView(notifButton,
            FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        SymbianUi.applyBar(statusBar)
        SymbianUi.applyPanel(notifButton, false)
        column.addView(statusBar)

        // Heure et date à gauche, météo à droite (Open-Meteo)
        val clockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(5), dp(10), dp(1))
            // Plaque seulement si le fond est hétérogène (voir
            // SymbianUi.computeHomeContrast) ; marges constantes
            // pour ne pas déplacer l'heure quand elle apparaît.
            background = SymbianUi.homeScrimDrawable()
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                leftMargin = dp(6); rightMargin = dp(6); topMargin = dp(3)
            }
        }
        val clockBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        clockText = SymbianUi.text(this, "--:--", 32f, SymbianUi.HOME_TEXT, bold = true).apply {
            if (SymbianUi.style == SymbianUi.Style.WIN95) {
                typeface = SymbianUi.pixelTypeface(this@HomeActivity)
                paint.isAntiAlias = false
                textSize = 36f
            }
        }
        applyHomeShadow(clockText)
        // Horloge analogique (réglage) : même bloc, date conservée
        // dessous, météo à droite inchangée. La mascotte ne monte
        // jamais au-dessus des favoris, donc jamais sur le cadran.
        analogClock = AnalogClockView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(80), dp(80))
            visibility = View.GONE
        }
        // Horloge LCD sectionnelle (segments dessinés maison) :
        // choix Réglages > Horloge, et rendu de la digitale en
        // thème NERV. Taille suivant le réglage taille des textes.
        segmentedClock = SegmentedClockView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2)
            scaleFactor =
                prefs.textScaleFactor()
            visibility = View.GONE
        }
        dateText = SymbianUi.text(this, "", 13f, SymbianUi.HOME_TEXT_DIM)
        applyHomeShadow(dateText)
        clockBlock.addView(clockText)
        clockBlock.addView(segmentedClock)
        clockBlock.addView(analogClock)
        clockBlock.addView(dateText)
        clockRow.addView(clockBlock)

        weatherBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(-2, -2)
        }
        weatherTempText = SymbianUi.text(this, "", 25f, SymbianUi.HOME_TEXT, bold = true, gravity = Gravity.END).apply {
            if (SymbianUi.style == SymbianUi.Style.WIN95) {
                typeface = SymbianUi.pixelTypeface(this@HomeActivity)
                paint.isAntiAlias = false
                textSize = 29f
            }
        }
        applyHomeShadow(weatherTempText)
        weatherLabelText = SymbianUi.text(
            this, "", 12f, SymbianUi.HOME_TEXT_DIM, gravity = Gravity.END
        )
        applyHomeShadow(weatherLabelText)
        weatherBlock.addView(weatherTempText)
        weatherBlock.addView(weatherLabelText)
        clockRow.addView(weatherBlock)
        column.addView(clockRow)

        // Rangée Active Standby (favoris)
        favoritesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = SymbianUi.homeScrimDrawable()
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                leftMargin = dp(6); rightMargin = dp(6); topMargin = dp(3)
            }
        }
        column.addView(favoritesRow)

        // Indicateurs système : RAM, CPU, stockage interne et carte SD
        gaugesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SymbianUi.panelDrawable(false)
            setPadding(dp(4), dp(3), dp(4), dp(3))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                leftMargin = dp(6); rightMargin = dp(6); topMargin = dp(2)
            }
        }
        listOf(
            GaugeKind.RAM to "RAM",
            GaugeKind.CPU to "CPU",
            GaugeKind.INTERNAL to L.s(R.string.s_interne),
            GaugeKind.SD to "SD"
        ).forEach { (kind, name) ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            val gauge = GaugeView(this, kind).apply {
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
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
        SymbianUi.applyPanel(gaugesRow, false)
        column.addView(gaugesRow)

        // Boutons de raccourcis choisis dans les réglages (Wi-Fi,
        // Bluetooth, partage de connexion, torche…) : reconstruits
        // à chaque retour sur l'accueil si la sélection a changé.
        togglesRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(2))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                leftMargin = dp(6); rightMargin = dp(6); topMargin = dp(2)
            }
        }
        column.addView(togglesRow)

        // Calendrier compact du mois (réglage Calendrier accueil) :
        // prend la place des raccourcis ou des jauges selon le
        // réglage, masqué par défaut. Simple calendrier de dates,
        // aucune permission calendrier système.
        calendarRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(3), dp(6), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                leftMargin = dp(6); rightMargin = dp(6); topMargin = dp(2)
            }
            visibility = View.GONE
            setOnClickListener { onCalendarActivate() }
        }
        calendarTitle = SymbianUi.text(
            this, "", 13f, bold = true, gravity = Gravity.CENTER
        ).apply {
            tag = "theme-keep"
            maxLines = 1
            setPadding(0, 0, 0, dp(1))
            setLineSpacing(0f, 1.1f)
        }
        calendarGrid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        calendarRow.addView(calendarTitle)
        calendarRow.addView(calendarGrid)
        SymbianUi.applyPanel(calendarRow, false)
        column.addView(calendarRow)

        column.addView(Space(this), LinearLayout.LayoutParams(-1, 0, 1f))

        // Panneau musical, resserré à la demande de Brice (v1.7.48,
        // version inchangée) : pochette et textes réduits d'un cran,
        // hauteur toujours libre pour ne rien rogner à grande police.
        musicPanel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(7), dp(3), dp(7), dp(3))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                leftMargin = dp(6); rightMargin = dp(6); bottomMargin = dp(3)
            }
            setOnClickListener { onMusicActivate() }
        }
        musicArt = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(SymbianUi.BLUE)
            SymbianUi.roundCorners(this, 8)
        }
        val musicTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) }
        }
        musicTitle = SymbianUi.text(this, "", 13f, bold = true).apply {
            maxLines = 1
        }
        musicArtist = SymbianUi.text(this, "", 11f, SymbianUi.TEXT_DIM).apply {
            maxLines = 1
        }
        musicProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressDrawable = SymbianUi.progressDrawable()
            layoutParams = LinearLayout.LayoutParams(-1, dp(3)).apply { topMargin = dp(3) }
        }
        musicTime = SymbianUi.text(this, "", 10f, SymbianUi.TEXT_DIM)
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
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        leftSoftText = SymbianUi.barLabel(SymbianUi.text(this, L.s(R.string.app_label), 13f, bold = true))
centerHintText = SymbianUi.barLabel(SymbianUi.text(this, "OK", 11f, SymbianUi.TEXT_DIM, gravity = Gravity.CENTER))
        rightSoftText = SymbianUi.barLabel(SymbianUi.text(this, "Contacts", 13f, bold = true, gravity = Gravity.END))
        leftSoftText.setOnClickListener { ActionExecutor.execute(this, prefs.leftAction) }
        rightSoftText.setOnClickListener { ActionExecutor.execute(this, prefs.rightAction) }
        softBar.addView(leftSoftText, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(centerHintText, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(rightSoftText, LinearLayout.LayoutParams(0, -2, 1f))
        SymbianUi.applyBar(softBar)
        column.addView(softBar)

        // Mascotte chat ou chien (sprites fournis par Brice) :
        // superposition transparente, aucun focus ni touche captés.
        mascot = MascotView(this).apply {
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }
        root.addView(mascot)


        setContentView(root)
    }

    /**
     * Place le bloc complet jauges + raccourcis/interrupteurs selon le
     * réglage : sous les favoris (défaut historique) ou descendu en bas,
     * juste au-dessus du panneau musical. L'ordre des zones D-pad
     * (favoris, raccourcis, musique) reste le même dans les deux positions.
     */
    private fun placeHomeBlock() {
        val aboveMusic = prefs.togglesAboveMusic
        // Le calendrier remplace une des deux zones du bloc, jamais
        // les deux : l'autre zone garde sa place et son ordre.
        val block = when (prefs.homeCalendar) {
            1 -> listOf(gaugesRow, calendarRow)
            2 -> listOf(calendarRow, togglesRow)
            else -> listOf(gaugesRow, togglesRow)
        }
        homeColumn.removeView(gaugesRow)
        homeColumn.removeView(togglesRow)
        homeColumn.removeView(calendarRow)
        val anchor = if (aboveMusic) {
            homeColumn.indexOfChild(musicPanel)
        } else {
            homeColumn.indexOfChild(favoritesRow) + 1
        }
        block.forEachIndexed { i, row -> homeColumn.addView(row, anchor + i) }
        block.forEachIndexed { i, row ->
            (row.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.topMargin = if (i == 0) dp(2) else dp(3)
                lp.bottomMargin =
                    if (aboveMusic && i == block.size - 1) dp(4) else 0
                row.layoutParams = lp
            }
        }
    }

    private fun refreshAll() {
        SymbianUi.applyWallpaper(this, prefs, wallpaper)
        dateText.visibility = if (prefs.showDate) View.VISIBLE else View.GONE
        musicPanel.visibility = if (prefs.showMusic) View.VISIBLE else View.GONE
        placeHomeBlock()
        mascot.kind = prefs.mascotKind
        mascot.visibility = if (prefs.showMascot) View.VISIBLE else View.GONE
        if (prefs.showMascot) mascot.start() else mascot.stop()
        // Zone libre de la mascotte : l'espace vide central, jamais sur le
        // lecteur de musique ni sur la rangée de raccourcis, quelle
        // que soit la position choisie pour celle-ci.
        mascot.post {
            // Zone libre : l'espace vide central, jamais sur la
            // musique ni sur le bloc jauges/raccourcis/calendrier,
            // quelle que soit sa position.
            val blockRows = listOf(gaugesRow, togglesRow, calendarRow)
                .filter { it.visibility == View.VISIBLE && it.height > 0 }
            val top: Int
            val bottom: Int
            if (prefs.togglesAboveMusic) {
                top = favoritesRow.bottom
                bottom = blockRows.minOfOrNull { it.top }
                    ?.takeIf { it > top }
                    ?: if (prefs.showMusic && musicPanel.top > top) {
                        musicPanel.top
                    } else {
                        softBar.top
                    }
            } else {
                top = blockRows.maxOfOrNull { it.bottom }
                    ?: favoritesRow.bottom
                bottom = if (prefs.showMusic && musicPanel.top > top) {
                    musicPanel.top
                } else {
                    softBar.top
                }
            }
            mascot.setFreeZone(top, bottom)
        }
        gaugesRow.visibility =
            if (prefs.showGauges && prefs.homeCalendar != 2) View.VISIBLE
            else View.GONE
        if (currentToggleIds != prefs.toggleShortcuts()) rebuildToggles()
        togglesRow.visibility =
            if (prefs.showToggles && currentToggleIds.isNotEmpty() &&
                prefs.homeCalendar != 1
            ) View.VISIBLE else View.GONE
        calendarRow.visibility =
            if (prefs.homeCalendar != 0) View.VISIBLE else View.GONE
        if (prefs.homeCalendar != 0) refreshCalendar()
        refreshToggles()
        if (zone !in availableZones()) zone = Zone.FAVORITES
        leftSoftText.text = ActionExecutor.label(this, prefs.leftAction)
        rightSoftText.text = ActionExecutor.label(this, prefs.rightAction)
        SymbianUi.fitBarLabel(leftSoftText)
        SymbianUi.fitBarLabel(rightSoftText)
        val allApps = repo.loadApps()
        cachedAllApps = allApps
        loadFavorites(allApps)
        refreshClock()
        refreshStatus()
        if (prefs.showGauges && prefs.homeCalendar != 2) refreshGauges()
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
                .append('/').append(prefs.textSizeManualPercent)
                .append('/').append(SymbianUi.style)
                .append('/').append(SymbianUi.nightMode).append('/')
                .append(prefs.iconPack).append('/').append(SymbianUi.HOME_TEXT)
            for (entry in favorites) {
                append('|').append(entry.component).append('=')
                    .append(entry.label).append('#')
                    .append(MediaNotificationListener.badgeCounts[entry.packageName] ?: 0)
                    .append('#').append(prefs.customIcon(entry.component) ?: "").append('#').append(prefs.packIconChoice(entry.component) ?: "")
            }
        }
        if (signature == lastFavoritesSignature &&
            favoritesRow.childCount == favorites.size
        ) return
        lastFavoritesSignature = signature
        favoritesRow.removeAllViews()
        val iconDp = when (prefs.iconSize) { 0 -> 30; 2 -> 44; else -> 37 }
        // Base fixe : le réglage taille de texte agit via le
        // fontScale du contexte (UiDensity), partout à la fois.
        val labelSp = 11f
        favorites.forEachIndexed { index, entry ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(2), dp(3), dp(2), dp(3))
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
                SymbianUi.roundCorners(this, 8)
                setImageDrawable(repo.iconFor(entry))
            }
            val iconWrap = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(iconDp + 6), dp(iconDp + 2))
                addView(icon, FrameLayout.LayoutParams(dp(iconDp), dp(iconDp)).apply {
                    gravity = Gravity.CENTER
                })
                addView(SymbianUi.badgeView(
                    this@HomeActivity,
                    MediaNotificationListener.badgeCounts[entry.packageName] ?: 0
                ))
            }
            val label = SymbianUi.text(this, entry.label, labelSp, SymbianUi.HOME_TEXT, gravity = Gravity.CENTER).apply {
                applyHomeShadow(this)
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            }
            // Tronqué proprement au repos, défilant sous le curseur :
            // voir SymbianUi.appLabel.
            SymbianUi.appLabel(
                label, entry.label, favoriteCellDp(),
                zone == Zone.FAVORITES && index == favIndex
            )
            item.addView(iconWrap)
            item.addView(label)
            favoritesRow.addView(item)
        }
    }

    private fun availableZones(): List<Zone> {
        val zones = mutableListOf(Zone.NOTIFICATIONS, Zone.FAVORITES)
        // Ordre D-pad = ordre visuel du bloc : le calendrier prend
        // la place de la zone qu'il remplace.
        if (prefs.homeCalendar == 2) zones.add(Zone.CALENDAR)
        if (prefs.showToggles && currentToggleIds.isNotEmpty() &&
            prefs.homeCalendar != 1
        ) zones.add(Zone.TOGGLES)
        if (prefs.homeCalendar == 1) zones.add(Zone.CALENDAR)
        if (prefs.showMusic) zones.add(Zone.MUSIC)
        return zones
    }

    /**
     * Calendrier compact du mois affiché : semaine commençant le
     * lundi, aujourd'hui surligné, en-têtes et titre dans la langue
     * du launcher. Reconstruit seulement si le mois, le jour, la
     * langue ou le thème ont changé. Hauteur libre : à très grande
     * taille de texte, les lignes grandissent sans rogner.
     */
    private fun refreshCalendar() {
        if (!::calendarRow.isInitialized) return
        val today = Calendar.getInstance()
        val shown = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, calendarMonthOffset)
        }
        val signature = calendarMonthOffset.toString() + "/" +
            today.get(Calendar.YEAR) + "-" + today.get(Calendar.DAY_OF_YEAR) +
            "/" + L.locale().language + "/" + SymbianUi.style +
            "/" + SymbianUi.nightMode + "/" + prefs.textSize
        if (signature == calendarSignature && calendarGrid.childCount > 0) return
        calendarSignature = signature
        val locale = L.locale()
        val title = SimpleDateFormat("MMMM yyyy", locale).format(shown.time)
        calendarTitle.text =
            title.replaceFirstChar { it.titlecase(locale) }
        calendarTitle.setTextColor(
            when (SymbianUi.style) {
                SymbianUi.Style.NERV -> SymbianUi.NERV_ORANGE
                SymbianUi.Style.CYBER -> SymbianUi.CYBER_YELLOW
                else -> SymbianUi.PANEL_TEXT
            }
        )

        calendarGrid.removeAllViews()
        // En-têtes lundi..dimanche, formes courtes de la locale.
        val symbols = DateFormatSymbols(locale).shortWeekdays
        val order = intArrayOf(
            Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY,
            Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY,
            Calendar.SUNDAY
        )
        fun cell(value: String, bold: Boolean, dim: Boolean, isToday: Boolean): TextView =
            SymbianUi.text(
                this, value, 11f,
                when {
                    isToday -> SymbianUi.SELECTED_TEXT
                    SymbianUi.style == SymbianUi.Style.CYBER && bold ->
                        SymbianUi.CYBER_CYAN
                    SymbianUi.style == SymbianUi.Style.NERV && bold ->
                        SymbianUi.NERV_GREEN
                    SymbianUi.style == SymbianUi.Style.NERV && dim ->
                        SymbianUi.NERV_STEEL_DIM
                    SymbianUi.style == SymbianUi.Style.NERV ->
                        SymbianUi.NERV_STEEL
                    dim -> SymbianUi.TEXT_DIM
                    else -> SymbianUi.TEXT
                },
                bold = bold || isToday, gravity = Gravity.CENTER
            ).apply {
                if (SymbianUi.style == SymbianUi.Style.NERV ||
                    SymbianUi.style == SymbianUi.Style.CYBER) {
                    tag = "theme-keep"
                }
                maxLines = 1
                setPadding(0, dp(1), 0, dp(1))
                setLineSpacing(0f, 1.1f)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                if (isToday) {
                    // Même fond que la sélection D-pad : le texte
                    // SELECTED_TEXT est calculé pour ce rendu exact
                    // (dégradé ajusté, voile de verre compris), pas
                    // pour la couleur HIGHLIGHT brute.
                    background = SymbianUi.itemDrawable(true)
                }
            }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        order.forEachIndexed { i, day ->
            header.addView(cell(symbols[day], bold = true, dim = i >= 5, isToday = false))
        }
        calendarGrid.addView(header)
        val firstOffset =
            (shown.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 7) % 7
        val daysInMonth = shown.getActualMaximum(Calendar.DAY_OF_MONTH)
        val weeks = (firstOffset + daysInMonth + 6) / 7
        val isCurrentMonth = calendarMonthOffset == 0
        val todayDay = today.get(Calendar.DAY_OF_MONTH)
        for (week in 0 until weeks) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for (col in 0 until 7) {
                val day = week * 7 + col - firstOffset + 1
                if (day in 1..daysInMonth) {
                    row.addView(
                        cell(
                            day.toString(), bold = false, dim = col >= 5,
                            isToday = isCurrentMonth && day == todayDay
                        )
                    )
                } else {
                    row.addView(cell("", bold = false, dim = false, isToday = false))
                }
            }
            calendarGrid.addView(row)
        }
    }

    /** OK ou tap sur le calendrier : retour au mois courant. */
    private fun onCalendarActivate() {
        if (zone == Zone.CALENDAR && calendarMonthOffset != 0) {
            calendarMonthOffset = 0
            refreshCalendar()
        }
        zone = Zone.CALENDAR
        updateFocusUi()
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
                GaugeKind.INTERNAL, L.s(R.string.s_interne),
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
                maxLines = 2
                layoutParams = LinearLayout.LayoutParams(-1, -2)
            }
            // Boutons de contrôle resserrés (v1.7.48, version
            // inchangée) : interrupteur plus bas, libellé inchangé
            // pour rester lisible et entier.
            val slider = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    dp(if (count >= 5) 40 else 52), dp(18)
                ).apply {
                    topMargin = dp(2)
                    gravity = Gravity.CENTER_HORIZONTAL
                }
            }
            val button = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                // Centré dans les deux axes : libellé pleine largeur
                // centré, interrupteur centré sous lui, cellule
                // centrée verticalement dans la rangée.
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(2), dp(2), dp(2))
                // Pleine hauteur de rangée : tous les fonds de
                // bouton alignés haut et bas, contenu centré.
                layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply {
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
            "wifi" -> Compat.service<android.net.wifi.WifiManager>(
                applicationContext, Context.WIFI_SERVICE
            )?.isWifiEnabled == true
            "bluetooth" ->
                android.bluetooth.BluetoothAdapter.getDefaultAdapter()?.isEnabled == true
            "airplane" -> android.provider.Settings.Global.getInt(
                contentResolver,
                android.provider.Settings.Global.AIRPLANE_MODE_ON, 0
            ) == 1
            "data" -> dataEnabled()
            "hotspot" -> hotspotOn()
            "torch" -> torchOn
            "gps" -> android.provider.Settings.Secure.getInt(
                contentResolver,
                android.provider.Settings.Secure.LOCATION_MODE,
                android.provider.Settings.Secure.LOCATION_MODE_OFF
            ) != android.provider.Settings.Secure.LOCATION_MODE_OFF
            "dnd" -> dndEnabled()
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
            val wm = Compat.service<android.net.wifi.WifiManager>(
                applicationContext, Context.WIFI_SERVICE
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
            // Jamais de « Wi-Fi... » : police réduite mesurée pour
            // tenir entier, défilement sous le curseur si besoin.
            val count = currentToggleIds.size.coerceAtLeast(1)
            val metrics = resources.displayMetrics
            // Largeur réelle du libellé : écran moins marges de
            // rangée (6+6), padding de rangée (2+2), puis par
            // cellule marges (2+2) et padding (2+2). L'ancien
            // calcul surestimait la place et le texte mesuré
            // débordait de sa cellule.
            val screenDp = (metrics.widthPixels / metrics.density).toInt()
            val cellDp = (screenDp - 16) / count - 8
            SymbianUi.singleLineLabel(
                label, text, cellDp,
                selected = zone == Zone.TOGGLES && i == toggleIndex
            )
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
                // Panneau Wi-Fi système : Android 10+ seulement.
                // Avant, bascule directe possible (voir plus bas) ou
                // écran Wi-Fi des réglages.
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    try {
                        startActivity(Intent("android.settings.panel.action.WIFI").addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
                    } catch (_: Exception) {
                        openSettings(android.provider.Settings.ACTION_WIFI_SETTINGS)
                    }
                } else {
                    toggleWifiLegacy(on)
                }
            }
            "bluetooth" -> toggleBluetooth(on)
            "airplane" ->
                openSettings(android.provider.Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            "data" -> openSettings(android.provider.Settings.ACTION_DATA_ROAMING_SETTINGS)
            "hotspot" -> openHotspotSettings()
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

    /** Lampe torche : CameraManager (API 23+) ou ancienne Camera. */
    private fun toggleTorch(currentlyOn: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            toggleTorchModern(currentlyOn)
        } else {
            toggleTorchLegacy(currentlyOn)
        }
    }

    private fun toggleTorchModern(currentlyOn: Boolean) {
        try {
            val cm = Compat.service<android.hardware.camera2.CameraManager>(
                this, Context.CAMERA_SERVICE
            )
            val cameraId = cm?.cameraIdList?.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(
                    android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE
                ) == true
            }
            if (cm == null || cameraId == null) {
                Toast.makeText(
                    this, L.s(R.string.s_pas_de_flash_sur_cet_appareil), Toast.LENGTH_SHORT
                ).show()
                return
            }
            if (!torchCallbackRegistered) {
                torchCallbackRegistered = true
                registerTorchCallbackCompat(cm)
            }
            cm.setTorchMode(cameraId, !currentlyOn)
            torchOn = !currentlyOn
        } catch (_: Exception) {
            Toast.makeText(this, L.s(R.string.s_torche_indisponible), Toast.LENGTH_SHORT).show()
        }
    }

    // TorchCallback date de l'API 23, comme setTorchMode : isolé ici
    // et appelé uniquement derrière le garde de toggleTorch().
    private fun registerTorchCallbackCompat(
        cm: android.hardware.camera2.CameraManager
    ) {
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

    // Android 5.0/5.1 : pas de setTorchMode, on garde l'ancienne
    // Camera ouverte avec le flash en mode torche, relâchée à
    // l'extinction. Permission CAMERA déclarée jusqu'à l'API 22.
    private var legacyTorchCamera: android.hardware.Camera? = null

    @Suppress("DEPRECATION")
    private fun toggleTorchLegacy(currentlyOn: Boolean) {
        try {
            if (currentlyOn) {
                legacyTorchCamera?.let { cam ->
                    try {
                        val params = cam.parameters
                        params.flashMode =
                            android.hardware.Camera.Parameters.FLASH_MODE_OFF
                        cam.parameters = params
                        cam.stopPreview()
                    } catch (_: Exception) {
                    }
                    cam.release()
                }
                legacyTorchCamera = null
                torchOn = false
                return
            }
            val cam = android.hardware.Camera.open()
            val params = cam.parameters
            val modes = params.supportedFlashModes
            if (modes == null || android.hardware.Camera.Parameters
                    .FLASH_MODE_TORCH !in modes
            ) {
                cam.release()
                Toast.makeText(
                    this, L.s(R.string.s_pas_de_flash_sur_cet_appareil), Toast.LENGTH_SHORT
                ).show()
                return
            }
            params.flashMode =
                android.hardware.Camera.Parameters.FLASH_MODE_TORCH
            cam.parameters = params
            cam.startPreview()
            legacyTorchCamera = cam
            torchOn = true
        } catch (_: Exception) {
            try { legacyTorchCamera?.release() } catch (_: Exception) {}
            legacyTorchCamera = null
            torchOn = false
            Toast.makeText(this, L.s(R.string.s_torche_indisponible), Toast.LENGTH_SHORT).show()
        }
    }

    /** Données mobiles actives, avec repli avant l'API 26. */
    private fun dataEnabled(): Boolean {
        return try {
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                Compat.service<android.telephony.TelephonyManager>(
                    this, Context.TELEPHONY_SERVICE
                )?.isDataEnabled == true
            } else {
                // Réglage global historique, lu par les anciens Keitai.
                android.provider.Settings.Global.getInt(
                    contentResolver, "mobile_data", 0
                ) == 1
            }
        } catch (_: Exception) {
            false
        }
    }

    /** Ne pas déranger actif, avec repli avant l'API 23. */
    private fun dndEnabled(): Boolean {
        return try {
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                val nm = Compat.service<android.app.NotificationManager>(
                    this, Context.NOTIFICATION_SERVICE
                )
                // INTERRUPTION_FILTER_ALL = 1, UNKNOWN = 0 (API 23).
                nm != null && nm.currentInterruptionFilter != 1 &&
                    nm.currentInterruptionFilter != 0
            } else {
                android.provider.Settings.Global.getInt(
                    contentResolver, "zen_mode", 0
                ) != 0
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Bascule Wi-Fi directe, possible avant Android 10 avec la
     * permission CHANGE_WIFI_STATE. Repli sur l'écran système.
     */
    private fun toggleWifiLegacy(currentlyOn: Boolean) {
        val wm = Compat.service<android.net.wifi.WifiManager>(
            applicationContext, Context.WIFI_SERVICE
        )
        val done = try {
            @Suppress("DEPRECATION")
            wm?.setWifiEnabled(!currentlyOn) == true
        } catch (_: Exception) {
            false
        }
        if (!done) openSettings(android.provider.Settings.ACTION_WIFI_SETTINGS)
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
        var systemApplied = false
        if (next >= 0 && Compat.canWriteSettings(this)) {
            systemApplied = try {
                android.provider.Settings.System.putInt(
                    contentResolver,
                    android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE,
                    android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                ) && android.provider.Settings.System.putInt(
                    contentResolver,
                    android.provider.Settings.System.SCREEN_BRIGHTNESS, next
                )
            } catch (_: Exception) { false }
        }
        Toast.makeText(
            this,
            when {
                next < 0 -> L.s(R.string.s_luminosite_auto)
                systemApplied -> L.s(R.string.s_luminosite, next * 100 / 255)
                else -> L.s(R.string.s_luminosite_du_launcher_seul, next * 100 / 255)
            },
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun toggleBluetooth(currentlyOn: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= 31 &&
            !Compat.hasPermission(
                this, android.Manifest.permission.BLUETOOTH_CONNECT
            )
        ) {
            Compat.requestPermission(
                this, android.Manifest.permission.BLUETOOTH_CONNECT, 91
            )
            return
        }
        try {
            val adapter = android.bluetooth.BluetoothAdapter.getDefaultAdapter()
            if (adapter == null) {
                Toast.makeText(this, L.s(R.string.s_pas_de_bluetooth_sur_cet_appareil), Toast.LENGTH_SHORT).show()
                return
            }
            @Suppress("DEPRECATION", "MissingPermission")
            val done = if (currentlyOn) adapter.disable() else adapter.enable()
            if (!done) openSettings(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
        } catch (_: Exception) {
            openSettings(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
        }
    }

    /**
     * Écran Partage de connexion / point d'accès.
     *
     * Bug A207SH : lancer l'action WIFI_AP_SETTINGS « réussissait »
     * mais les Réglages Sharp affichaient leur accueil général, donc
     * aucun repli ne se déclenchait. On ne lance donc plus une action
     * à l'aveugle : composants hotspot explicites vérifiés exportés,
     * découverte des activités exportées des Réglages constructeur,
     * actions résolues seulement si le composant parle bien de
     * tether/hotspot, puis SubSettings + fragment AOSP. Sans root,
     * Android réserve l'activation elle-même aux applications
     * système : ce bouton ouvre l'écran, le statut ON/OFF lu par
     * hotspotOn() est inchangé. Repli réseau puis général seulement
     * en dernier recours, avec diagnostic dans Réglages > À propos.
     */
    private fun openHotspotSettings() {
        val pm = packageManager
        val rejected = mutableListOf<String>()
        val candidates = mutableListOf<Pair<String, Intent>>()
        val seen = mutableSetOf<String>()

        fun addCandidate(label: String, intent: Intent) {
            val key = intent.component?.flattenToString().orEmpty() +
                "|" + intent.getStringExtra(":settings:show_fragment").orEmpty()
            if (seen.add(key)) candidates.add(label to intent)
        }

        fun explicitIntent(packageName: String, className: String): Intent? {
            val component = android.content.ComponentName(packageName, className)
            val info = try {
                pm.getActivityInfo(component, 0)
            } catch (_: Exception) {
                null
            }
            if (info == null || !info.exported) return null
            return Intent(Intent.ACTION_MAIN).setComponent(component)
        }

        // 1. Composants AOSP connus, Android 5.1 à 10 et alias gardés
        //    pour compatibilité des raccourcis par les constructeurs.
        val knownClasses = listOf(
            "com.android.settings.Settings\$WifiTetherSettingsActivity",
            "com.android.settings.TetherSettings",
            "com.android.settings.Settings\$TetherSettingsActivity",
            "com.android.settings.Settings\$WifiApSettingsActivity",
            "com.android.settings.WifiApSettings",
            "com.android.settings.wifi.tether.WifiTetherSettings"
        )
        for (className in knownClasses) {
            explicitIntent("com.android.settings", className)?.let {
                addCandidate(L.s(R.string.s_composant, className), it)
            }
        }

        // 2. Découverte constructeur : activités exportées des Réglages
        //    dont le nom parle de partage. Couvre les renommages Sharp
        //    et autres sans deviner un package propriétaire.
        try {
            @Suppress("DEPRECATION")
            val activities = pm.getPackageInfo(
                "com.android.settings",
                android.content.pm.PackageManager.GET_ACTIVITIES
            ).activities.orEmpty()
            fun score(name: String): Int {
                val n = name.lowercase(java.util.Locale.ROOT)
                return when {
                    "wifitether" in n -> 0
                    "tether" in n -> 1
                    "hotspot" in n -> 2
                    "wifiap" in n -> 3
                    else -> 9
                }
            }
            activities
                .filter { it.exported && score(it.name) < 9 }
                .sortedBy { score(it.name) }
                .forEach { info ->
                    addCandidate(
                        L.s(R.string.s_decouverte, info.name),
                        Intent(Intent.ACTION_MAIN).setComponent(
                            android.content.ComponentName(info.packageName, info.name)
                        )
                    )
                }
        } catch (e: Exception) {
            rejected.add(L.s(R.string.s_decouverte_reglages, e.javaClass.simpleName))
        }

        // 3. Actions connues, seulement si la résolution tombe sur un
        //    composant hotspot. Une résolution vers l'accueil général
        //    des Réglages est rejetée et notée, pas lancée.
        val actions = listOf(
            "com.android.settings.WIFI_TETHER_SETTINGS",
            "android.settings.TETHER_SETTINGS",
            "android.settings.WIFI_AP_SETTINGS",
            "android.settings.WIFI_TETHER_SETTINGS",
            "com.android.settings.TETHER_SETTINGS"
        )
        for (action in actions) {
            val resolved = try {
                pm.resolveActivity(Intent(action), 0)?.activityInfo
            } catch (_: Exception) {
                null
            }
            if (resolved == null) {
                rejected.add(L.s(R.string.s_aucune_resolution, action))
                continue
            }
            val name = resolved.name.lowercase(java.util.Locale.ROOT)
            if ("tether" in name || "hotspot" in name || "wifiap" in name) {
                addCandidate(
                    "action $action → ${resolved.name}",
                    Intent(action).setComponent(
                        android.content.ComponentName(
                            resolved.packageName, resolved.name
                        )
                    )
                )
            } else {
                rejected.add(L.s(R.string.s_general_rejete, action, resolved.name))
            }
        }

        // 4. Conteneur SubSettings + fragment AOSP, si exporté.
        for (fragment in listOf(
            "com.android.settings.wifi.tether.WifiTetherSettings",
            "com.android.settings.TetherSettings"
        )) {
            for (host in listOf(
                "com.android.settings.SubSettings",
                "com.android.settings.Settings\$SubSettingsActivity"
            )) {
                explicitIntent("com.android.settings", host)?.let { intent ->
                    intent.putExtra(":settings:show_fragment", fragment)
                    addCandidate("SubSettings $fragment", intent)
                }
            }
        }

        for ((label, intent) in candidates) {
            try {
                startActivity(
                    intent.addFlags(
                        Intent.FLAG_ACTIVITY_NO_HISTORY or
                            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                    )
                )
                prefs.hotspotRouteDiagnostic = L.s(R.string.s_ecran_hotspot_ouvert_via, label)
                return
            } catch (e: Exception) {
                rejected.add("$label: ${e.javaClass.simpleName}")
            }
        }

        // Dernier recours seulement : réglages réseau, puis généraux.
        // Le diagnostic dit pourquoi, pour trancher par une photo de
        // Réglages > À propos si un constructeur cache son écran.
        val detail = rejected.distinct().take(6).joinToString(" ; ")
            .ifEmpty { L.s(R.string.s_aucun_composant_hotspot_exporte_trouve) }
        for ((label, action) in listOf(
            L.s(R.string.s_reglages_reseau) to android.provider.Settings.ACTION_WIRELESS_SETTINGS,
            L.s(R.string.s_reglages_generaux) to android.provider.Settings.ACTION_SETTINGS
        )) {
            try {
                startActivity(
                    Intent(action).addFlags(
                        Intent.FLAG_ACTIVITY_NO_HISTORY or
                            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                    )
                )
                prefs.hotspotRouteDiagnostic =
                    L.s(R.string.s_repli_ecran_hotspot_introuvable, label, detail)
                Toast.makeText(
                    this,
                    L.s(R.string.s_ecran_partage_introuvable_repli, label) +
                        L.s(R.string.s_diagnostic_dans_reglages_s60_a_propos),
                    Toast.LENGTH_LONG
                ).show()
                return
            } catch (e: Exception) {
                rejected.add("$label: ${e.javaClass.simpleName}")
            }
        }
        prefs.hotspotRouteDiagnostic =
            L.s(R.string.s_aucun_ecran_de_reglages_ouvert) +
                rejected.distinct().take(6).joinToString(" ; ")
        Toast.makeText(this, L.s(R.string.s_reglages_introuvables), Toast.LENGTH_SHORT).show()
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
        Toast.makeText(this, L.s(R.string.s_reglages_introuvables), Toast.LENGTH_SHORT).show()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        // Méthode Activity API 23 : jamais appelée sur Android 5,
        // et l'appel super reste gardé par précaution.
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            super.onRequestPermissionsResult(
                requestCode, permissions, grantResults
            )
        }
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
            weatherLabelText.text = L.s(R.string.s_meteo_choisir_une_ville_ndans_les_reglag)
            return
        }
        if (prefs.weatherTemperature != Int.MIN_VALUE) {
            weatherTempText.text = "${prefs.weatherTemperature}°"
            weatherLabelText.text =
                fr.brice.s60launcher.weather.Weather.label(prefs.weatherCode) +
                    if (prefs.weatherCity.isNotEmpty()) "\n${prefs.weatherCityDisplay()}" else ""
        } else {
            weatherTempText.text = "--°"
            weatherLabelText.text = prefs.weatherCityDisplay()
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
            val now = fr.brice.s60launcher.weather.Weather.fetch(this@HomeActivity, lat, lon)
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
        // Digitale ou analogique selon le réglage, bascule immédiate
        // au retour des réglages sans reconstruire l'accueil.
        val analog = prefs.clockStyle == 1
        val lcd = prefs.clockStyle == 2 ||
            (prefs.clockStyle == 0 &&
                SymbianUi.style == SymbianUi.Style.NERV)
        clockText.visibility =
            if (analog || lcd) View.GONE else View.VISIBLE
        segmentedClock.visibility = if (lcd) View.VISIBLE else View.GONE
        if (lcd) {
            segmentedClock.digitColor = when {
                SymbianUi.style == SymbianUi.Style.NERV &&
                    SymbianUi.nightMode -> SymbianUi.NERV_ORANGE_DIM
                SymbianUi.style == SymbianUi.Style.NERV ->
                    SymbianUi.NERV_ORANGE
                else -> SymbianUi.HOME_TEXT
            }
            segmentedClock.setTime(
                (if (prefs.clock24) clockFormat24Sec else clockFormat12Sec)
                    .format(now)
            )
        }
        analogClock.visibility = if (analog) View.VISIBLE else View.GONE
        if (analog) {
            val cal = java.util.Calendar.getInstance()
            analogClock.setTime(
                cal.get(java.util.Calendar.HOUR_OF_DAY),
                cal.get(java.util.Calendar.MINUTE)
            )
            analogClock.contentDescription = time
        }
        val date = dateFormat().format(now)
            .replaceFirstChar { it.uppercase(fr.brice.s60launcher.L.locale()) }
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
            val tm = Compat.service<android.telephony.TelephonyManager>(
                this, Context.TELEPHONY_SERVICE
            ) ?: return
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
            val tm = Compat.service<android.telephony.TelephonyManager>(
                this, Context.TELEPHONY_SERVICE
            )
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

    /** Titre/artiste musique ajustés, titre défilant zone sélectionnée. */
    private fun applyMusicLabels() {
        if (!::musicTitle.isInitialized) return
        val metrics = resources.displayMetrics
        // Marges du panneau (12) + paddings (14) + pochette (36)
        // + écart textes (6) : le titre gagne la place libérée.
        val widthDp = (metrics.widthPixels / metrics.density).toInt() - 68
        SymbianUi.singleLineLabel(
            musicTitle, musicTitleFull, widthDp,
            selected = zone == Zone.MUSIC,
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        )
        SymbianUi.singleLineLabel(
            musicArtist, musicArtistFull, widthDp,
            selected = false,
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        )
    }

    private fun refreshMusic() {
        currentMusic = music.refresh()
        val info = currentMusic
        when {
            !music.hasNotificationAccess() -> {
                if (lastMusicKey != "no-access") {
                    lastMusicKey = "no-access"
                    musicArt.setImageDrawable(null)
                    musicTitleFull = L.s(R.string.s_musique)
                    musicArtistFull = L.s(R.string.s_ok_autoriser_l_acces_aux_notifications)
                    applyMusicLabels()
                    musicProgress.visibility = View.GONE
                    musicTime.text = ""
                }
            }
            info == null -> {
                if (lastMusicKey != "no-music") {
                    lastMusicKey = "no-music"
                    musicArt.setImageDrawable(null)
                    musicTitleFull = L.s(R.string.s_aucune_lecture_en_cours)
                    musicArtistFull = L.s(R.string.s_lancez_spotify_youtube_music_vlc)
                    applyMusicLabels()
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
                    musicTitleFull =
                        (if (info.playing) L.s(R.string.s_lecture) else L.s(R.string.s_pause)) + info.title
                    musicArtistFull = listOf(info.artist, info.album)
                        .filter { it.isNotEmpty() }.joinToString(" — ")
                    applyMusicLabels()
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

    /** Largeur utile d'une cellule favori, pour mesurer les libellés. */
    private fun favoriteCellDp(): Int {
        val metrics = resources.displayMetrics
        return (metrics.widthPixels / metrics.density).toInt() / 5 - 8
    }

    private fun updateFocusUi() {
        for (i in 0 until favoritesRow.childCount) {
            val selected = zone == Zone.FAVORITES && i == favIndex
            val item = favoritesRow.getChildAt(i)
            // Nom long : tronqué au repos, défilant sous le curseur.
            val label = (item as? android.view.ViewGroup)
                ?.getChildAt(1) as? TextView
            val entry = favorites.getOrNull(i)
            if (label != null && entry != null) {
                SymbianUi.appLabel(label, entry.label, favoriteCellDp(), selected)
            }
            SymbianUi.highlightRow(item, selected, SymbianUi.HOME_TEXT)
        }
        // Libellés interrupteurs ajustés/défilants selon le curseur.
        if (toggleLabels.isNotEmpty()) refreshToggles()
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
                    SymbianUi.applyPanel(view, selected)
                    toggleSliders[i].background = SymbianUi.toggleDrawable(selected, on)
                }
                SymbianUi.Style.WIN95 -> {
                    view.background = SymbianUi.toggleDrawable(selected, on)
                    toggleLabels[i].setTextColor(
                        when {
                            SymbianUi.nightMode && selected ->
                                SymbianUi.SELECTED_TEXT
                            SymbianUi.nightMode -> SymbianUi.TEXT
                            selected -> Color.WHITE
                            else -> Color.BLACK
                        }
                    )
                }
                SymbianUi.Style.FLAT, SymbianUi.Style.NATIVE, SymbianUi.Style.CYBER, SymbianUi.Style.NERV, SymbianUi.Style.NOKIA -> {
                    view.background = SymbianUi.toggleDrawable(selected, on)
                    toggleLabels[i].setTextColor(
                        when {
                            selected &&
                                (SymbianUi.style == SymbianUi.Style.NATIVE ||
                                    SymbianUi.style == SymbianUi.Style.CYBER ||
                                    SymbianUi.style == SymbianUi.Style.NOKIA ||
                                    SymbianUi.style == SymbianUi.Style.NERV) ->
                                0xFF111111.toInt()
                            selected && SymbianUi.nightMode ->
                                SymbianUi.SELECTED_TEXT
                            selected -> SymbianUi.BLUE_DARK
                            // État ON sur fond HIGHLIGHT clair (jaune) :
                            // même texte adapté que la sélection.
                            on && SymbianUi.style == SymbianUi.Style.CYBER ->
                                SymbianUi.CYBER_CYAN
                            on && SymbianUi.style == SymbianUi.Style.NERV ->
                                SymbianUi.NERV_GREEN
                            on && SymbianUi.style == SymbianUi.Style.FLAT ->
                                SymbianUi.SELECTED_TEXT
                            else -> SymbianUi.TEXT
                        }
                    )
                }
            }
            view.alpha = if (on || selected) 1f else 0.8f
        }
        applyMusicLabels()
        val musicSig = if (zone == Zone.MUSIC) 1 else 0
        if (musicPanel.tag != musicSig) {
            musicPanel.tag = musicSig
            SymbianUi.applyPanel(musicPanel, zone == Zone.MUSIC)
        }
        val calendarSig = if (zone == Zone.CALENDAR) 1 else 0
        if (calendarRow.tag != calendarSig) {
            calendarRow.tag = calendarSig
            SymbianUi.applyPanel(calendarRow, zone == Zone.CALENDAR)
        }
        val notifSig = if (zone == Zone.NOTIFICATIONS) 1 else 0
        if (notifButton.tag != notifSig) {
            notifButton.tag = notifSig
            SymbianUi.applyPanel(notifButton, zone == Zone.NOTIFICATIONS)
        }
        val hint = when (zone) {
            Zone.NOTIFICATIONS -> L.s(R.string.s_ok_notifications)
            Zone.FAVORITES -> L.s(R.string.s_ok_ouvrir)
            Zone.CALENDAR -> L.s(R.string.s_ok_calendar)
            Zone.TOGGLES -> L.s(R.string.s_ok_activer)
            Zone.MUSIC -> L.s(R.string.s_ok_lecture_pause)
        }
        if (centerHintText.text != hint) {
            centerHintText.text = hint
            SymbianUi.fitBarLabel(centerHintText)
        }
    }

    private fun onMusicActivate() {
        zone = Zone.MUSIC
        updateFocusUi()
        when {
            !music.hasNotificationAccess() -> {
                try {
                    startActivity(Compat.notificationListenerSettingsIntent())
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

    /**
     * Pointeur émulé (Kyocera « pointeur十字キー », Touch Cruiser
     * Sharp) : le D-pad déplace un curseur au lieu d'envoyer des
     * touches. La sélection suit alors le curseur, et OK clique la
     * vue sous le pointeur (favoris et interrupteurs sont cliquables).
     */
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        Keys.recordMotion(event)
        if (event.actionMasked == MotionEvent.ACTION_HOVER_MOVE ||
            event.actionMasked == MotionEvent.ACTION_HOVER_ENTER
        ) {
            pointerSelect(event.rawX, event.rawY)
        }
        return super.dispatchGenericMotionEvent(event)
    }

    private fun pointerSelect(rawX: Float, rawY: Float) {
        fun hit(view: View): Boolean {
            if (view.visibility != View.VISIBLE || view.width == 0) return false
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            return rawX >= loc[0] && rawX < loc[0] + view.width &&
                rawY >= loc[1] && rawY < loc[1] + view.height
        }
        for (i in 0 until favoritesRow.childCount) {
            if (hit(favoritesRow.getChildAt(i))) {
                if (zone != Zone.FAVORITES || favIndex != i) {
                    zone = Zone.FAVORITES; favIndex = i; updateFocusUi()
                }
                return
            }
        }
        toggleViews.forEachIndexed { i, view ->
            if (hit(view)) {
                if (zone != Zone.TOGGLES || toggleIndex != i) {
                    zone = Zone.TOGGLES; toggleIndex = i; updateFocusUi()
                }
                return
            }
        }
        if (::calendarRow.isInitialized && hit(calendarRow)) {
            if (zone != Zone.CALENDAR) { zone = Zone.CALENDAR; updateFocusUi() }
            return
        }
        if (::musicPanel.isInitialized && hit(musicPanel)) {
            if (zone != Zone.MUSIC) { zone = Zone.MUSIC; updateFocusUi() }
            return
        }
        if (::notifButton.isInitialized && hit(notifButton)) {
            if (zone != Zone.NOTIFICATIONS) {
                zone = Zone.NOTIFICATIONS; updateFocusUi()
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        Keys.record(event)
        Keys.canonical(event)?.let { return dispatchKeyEvent(it) }
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        if (::mascot.isInitialized && prefs.showMascot) mascot.onNavigate()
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
                    Zone.CALENDAR -> {
                        calendarMonthOffset--; refreshCalendar()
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
                    Zone.CALENDAR -> {
                        calendarMonthOffset++; refreshCalendar()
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
                    Zone.CALENDAR -> onCalendarActivate()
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
            event.keyCode == KeyEvent.KEYCODE_0 -> {
                // Diagnostic touches, accessible même D-pad inopérant.
                Keys.showDiagnostic(this); return true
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
