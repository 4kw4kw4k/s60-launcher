package fr.brice.s60launcher.ui

import fr.brice.s60launcher.L
import fr.brice.s60launcher.R

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import fr.brice.s60launcher.music.MediaNotificationListener
import fr.brice.s60launcher.music.MusicController
import fr.brice.s60launcher.music.NotifItem
import fr.brice.s60launcher.prefs.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Écran Notifications façon Symbian : liste navigable aux flèches,
 * OK ouvre la notification, touche Menu pour effacer.
 */
class NotificationsActivity : S60Activity() {

    private lateinit var prefs: Prefs
    private var appliedTheme: Int? = null
    private var appliedStyle: SymbianUi.Style? = null
    private lateinit var list: ListView
    private lateinit var adapter: NotifAdapter
    private lateinit var emptyText: TextView
    private lateinit var leftSoftText: TextView
    private lateinit var buttonRow: LinearLayout
    private lateinit var deleteAllButton: TextView
    private var items: List<NotifItem> = emptyList()
    private lateinit var volumeRow: LinearLayout
    private lateinit var brightnessRow: LinearLayout
    private lateinit var volumeSlider: ValueSliderView
    private lateinit var brightnessSlider: ValueSliderView
    private lateinit var volumeValue: TextView
    private lateinit var brightnessValue: TextView
    private lateinit var brightnessNote: TextView
    private var brightnessWarned = false
    private lateinit var carrierText: TextView
    private lateinit var connectionText: TextView
    private var lastNetworkAt = 0L
    private var selectedPos = 0
    private var hasAccess = false
    private var loadedOnce = false
    private val musicController by lazy { MusicController(this) }

    private val handler = Handler(Looper.getMainLooper())
    private val refresher = object : Runnable {
        override fun run() {
            reload()
            handler.postDelayed(this, 3000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        SymbianUi.refreshTheme(this, prefs)
        appliedTheme = SymbianUi.currentThemeBase()
        appliedStyle = SymbianUi.style
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        if (SymbianUi.closeInternalScreens) {
            finish()
            return
        }
        SymbianUi.applyBrightness(this, prefs)
        if (::list.isInitialized && currentFocus == null) list.post { list.requestFocus() }
        SymbianUi.refreshTheme(this, prefs)
        if (appliedTheme != SymbianUi.currentThemeBase() || appliedStyle != SymbianUi.style ||
            textSizeChanged() || dayNightChanged()) {
            recreate()
            return
        }
        reload()
        handler.removeCallbacks(refresher)
        handler.postDelayed(refresher, 3000L)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refresher)
    }

    // Touche Home ou ouverture d'une notification : fermer l'écran pour
    // ne laisser que l'accueil dans la tâche (dialogue Keitai sinon).
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        SymbianUi.closeInternalScreens = true
        finish()
    }

    private fun buildUi() {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(SymbianUi.screenBackground())
        }

        val titleBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SymbianUi.barDrawable()
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        titleBar.addView(SymbianUi.barLabel(SymbianUi.text(this, "Notifications", 16f, bold = true)), LinearLayout.LayoutParams(0, -2, 1f))
        SymbianUi.applyBar(titleBar)
        column.addView(titleBar)

        // Opérateur et mode de connexion, en plus de l'accueil qui les
        // conserve dans sa barre d'état. Ligne informative non focusable :
        // elle ne s'interpose pas dans la navigation D-pad (volume,
        // luminosité, liste). Opérateur tronquable, mode dans un slot
        // fixe à droite, jamais tronqué (« Wi-Fi · 4G » entier).
        val networkRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            background = SymbianUi.panelDrawable(false)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                setMargins(dp(6), dp(6), dp(6), 0)
            }
        }
        // Libellé à largeur libre : une largeur fixe de 64 dp le
        // faisait déborder sur l'opérateur avec la grande police du
        // Keitai (« RéseBouygues »). Seul l'opérateur, en poids 1,
        // se tronque proprement.
        networkRow.addView(
            SymbianUi.text(this, L.s(R.string.s_reseau), 13f, SymbianUi.TEXT_DIM, bold = true).apply {
                maxLines = 1
            },
            LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) }
        )
        carrierText = SymbianUi.text(this, "", 13f, bold = true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        networkRow.addView(
            carrierText,
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) }
        )
        connectionText = SymbianUi.text(
            this, "", 13f, bold = true, gravity = Gravity.END
        ).apply {
            maxLines = 1
            // Slot fixe réservé : le mode ne bouge pas et n'est jamais
            // tronqué, seul l'opérateur cède la place.
            minWidth = dp(96)
        }
        networkRow.addView(connectionText, LinearLayout.LayoutParams(-2, -2))
        SymbianUi.applyPanel(networkRow, false)
        column.addView(networkRow)

        // Volume et luminosité, adaptés au thème, flèches gauche/droite
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(2))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        volumeSlider = ValueSliderView(this)
        volumeValue = SymbianUi.text(this, "", 13f, bold = true, gravity = Gravity.END)
        volumeRow = controlRow("Vol.", volumeSlider, volumeValue)
        brightnessSlider = ValueSliderView(this)
        brightnessValue = SymbianUi.text(this, "", 13f, bold = true, gravity = Gravity.END)
        brightnessRow = controlRow("Lumi.", brightnessSlider, brightnessValue)
        SymbianUi.applyPanel(volumeRow, false)
        SymbianUi.applyPanel(brightnessRow, false)
        controls.addView(volumeRow)
        controls.addView(brightnessRow)
        // Portée réelle du curseur luminosité, dite dans l'écran :
        // sans autorisation d'écriture système, seule la fenêtre du
        // launcher change, pas l'appareil entier.
        brightnessNote = SymbianUi.text(
            this, "", 11f, SymbianUi.TEXT_DIM
        ).apply {
            setPadding(dp(8), dp(2), dp(8), dp(4))
            visibility = View.GONE
        }
        controls.addView(brightnessNote)
        column.addView(controls)

        val content = android.widget.FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        list = ListView(this).apply {
            divider = null
            // L'élément suivant partiellement visible fond vers le
            // bas au lieu d'être coupé net par le bouton Clear all,
            // et le dernier élément garde une marge au-dessus de lui.
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(28))
            setPadding(0, 0, 0, dp(8))
            clipToPadding = false
            selector = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            isFocusable = true
            isFocusableInTouchMode = true
            setOnItemClickListener { _, _, position, _ -> openItem(position) }
            setOnItemSelectedListener(object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long
                ) {
                    selectedPos = position
                    highlight()
                }

                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            })
        }
        adapter = NotifAdapter()
        list.adapter = adapter
        content.addView(list, android.widget.FrameLayout.LayoutParams(-1, -1))
        emptyText = SymbianUi.text(this, "", 15f, gravity = Gravity.CENTER).apply {
            setPadding(dp(16), dp(16), dp(16), dp(16))
            visibility = View.GONE
        }
        content.addView(
            emptyText,
            android.widget.FrameLayout.LayoutParams(-1, -2, Gravity.CENTER)
        )
        column.addView(content)

        // Boutons de suppression, atteignables avec la flèche bas
        // depuis la dernière notification.
        buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(4), dp(6), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        deleteAllButton = actionButton(L.s(R.string.s_tout_effacer)) { deleteAll() }
        SymbianUi.applyPanel(deleteAllButton, false)
        buttonRow.addView(deleteAllButton, LinearLayout.LayoutParams(0, -2, 1f))
        column.addView(buttonRow)

        val softBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SymbianUi.barDrawable()
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        leftSoftText = SymbianUi.barLabel(SymbianUi.text(this, L.s(R.string.s_ouvrir), 14f, bold = true))
        val hint = SymbianUi.barLabel(SymbianUi.text(this, "OK", 12f, SymbianUi.TEXT_DIM, gravity = Gravity.CENTER))
        val back = SymbianUi.barLabel(SymbianUi.text(this, L.s(R.string.s_retour), 14f, bold = true, gravity = Gravity.END))
        leftSoftText.setOnClickListener { onLeftSoft() }
        back.setOnClickListener { finish() }
        softBar.addView(leftSoftText, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(hint, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(back, LinearLayout.LayoutParams(0, -2, 1f))
        SymbianUi.applyBar(softBar)
        column.addView(softBar)

        setContentView(column)
    }

    private fun controlRow(
        label: String, slider: ValueSliderView, value: TextView
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isFocusable = true
        isFocusableInTouchMode = true
        background = SymbianUi.panelDrawable(false)
        setPadding(dp(8), dp(6), dp(8), dp(6))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(4)
        }
        // Libellés courts intentionnels (« Vol. », « Lumi. ») en
        // largeur libre : jamais de troncature sauvage type
        // « Lumino », le curseur (poids 1) absorbe la différence.
        addView(
            SymbianUi.text(this@NotificationsActivity, label, 13f, bold = true).apply {
                maxLines = 1
            },
            LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) }
        )
        slider.layoutParams = LinearLayout.LayoutParams(0, dp(24), 1f)
        addView(slider)
        value.maxLines = 1
        value.layoutParams = LinearLayout.LayoutParams(dp(64), -2)
        addView(value)
        setOnFocusChangeListener { view, hasFocus ->
            SymbianUi.applyPanel(view, hasFocus)
            slider.highlighted = hasFocus
        }
    }

    private fun audioManager() =
        getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager

    private fun refreshControls() {
        if (!::volumeSlider.isInitialized) return
        val am = audioManager()
        val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
        val vol = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        volumeSlider.fraction = if (max > 0) vol.toFloat() / max else 0f
        val volText = "${if (max > 0) vol * 100 / max else 0} %"
        if (volumeValue.text != volText) volumeValue.text = volText
        val brightness = if (prefs.brightness >= 0) prefs.brightness else try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        } catch (_: Exception) { 128 }
        brightnessSlider.fraction = brightness / 255f
        // Le cran « Auto » doit rester affiché, pas être écrasé par le
        // pourcentage système au rafraîchissement suivant.
        val brightText = if (prefs.brightness < 0) {
            "Auto"
        } else {
            "${brightness * 100 / 255} %"
        }
        if (brightnessValue.text != brightText) {
            brightnessValue.text = brightText
        }
        if (::brightnessNote.isInitialized) {
            val systemAllowed = Compat.canWriteSettings(this)
            brightnessNote.visibility =
                if (systemAllowed) View.GONE else View.VISIBLE
            if (!systemAllowed) {
                brightnessNote.text =
                    L.s(R.string.s_luminosite_du_launcher_seul_l_ecriture_d) +
                        L.s(R.string.s_systeme_n_est_pas_autorisee_ok_sur_la_li) +
                        L.s(R.string.s_lumi_pour_ouvrir_l_autorisation)
            }
        }
    }

    private fun adjustVolume(delta: Int) {
        try {
            val am = audioManager()
            val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
            val vol = (am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) + delta)
                .coerceIn(0, max)
            // Peut lever SecurityException (Ne pas déranger) : ne pas crasher.
            am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, vol, 0)
        } catch (_: Exception) {
        }
        refreshControls()
    }

    private fun adjustBrightness(delta: Int) {
        val current = if (prefs.brightness >= 0) prefs.brightness else try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        } catch (_: Exception) { 128 }
        if (delta < 0 && current <= 23) {
            // Cran sous le minimum : retour au réglage système.
            prefs.brightness = -1
            val attrs = window.attributes
            attrs.screenBrightness =
                android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = attrs
            // Curseur sur la valeur système réelle, pas à zéro :
            // « Auto » ne doit pas afficher une position fausse.
            val system = try {
                Settings.System.getInt(
                    contentResolver, Settings.System.SCREEN_BRIGHTNESS
                )
            } catch (_: Exception) { 128 }
            brightnessSlider.fraction = system / 255f
            brightnessValue.text = "Auto"
            refreshControls()
            return
        }
        val next = (current + delta * 13).coerceIn(10, 255)
        prefs.brightness = next
        // Effet immédiat et certain : la fenêtre du launcher. C'est
        // le repli quand l'écriture système est refusée, et il est
        // étiqueté comme tel (note sous le curseur + message).
        val attrs = window.attributes
        attrs.screenBrightness = next / 255f
        window.attributes = attrs
        var systemApplied = false
        if (Compat.canWriteSettings(this)) {
            systemApplied = try {
                Settings.System.putInt(
                    contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                ) && Settings.System.putInt(
                    contentResolver, Settings.System.SCREEN_BRIGHTNESS, next
                )
            } catch (_: Exception) { false }
        }
        if (!systemApplied && !brightnessWarned) {
            brightnessWarned = true
            Toast.makeText(
                this,
                L.s(R.string.s_luminosite_du_launcher_seul_reglage_syst),
                Toast.LENGTH_LONG
            ).show()
        }
        brightnessSlider.fraction = next / 255f
        brightnessValue.text = "${next * 100 / 255} %"
        refreshControls()
    }

    private fun actionButton(label: String, action: () -> Unit): TextView =
        SymbianUi.text(this, label, 14f, bold = true, gravity = Gravity.CENTER).apply {
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = SymbianUi.panelDrawable(false)
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener { action() }
            setOnFocusChangeListener { view, hasFocus ->
                SymbianUi.applyPanel(view, hasFocus)
            }
        }

    private fun deleteSelected() {
        val item = items.getOrNull(selectedPos) ?: return
        deleteItem(item)
    }

    private fun deleteItem(item: fr.brice.s60launcher.music.NotifItem) {
        if (!item.clearable) {
            Toast.makeText(this, L.s(R.string.s_cette_notification_ne_peut_pas_etre_effa), Toast.LENGTH_SHORT).show()
            return
        }
        MediaNotificationListener.instance?.cancelNotification(item.key)
        handler.postDelayed({ reload() }, 400L)
    }

    private fun deleteAll() {
        MediaNotificationListener.instance?.cancelAllNotifications()
        handler.postDelayed({ reload() }, 400L)
    }

    /**
     * Opérateur + mode de connexion, relus au plus toutes les 10 s
     * (le sondage notifications tourne toutes les 3 s). Même source
     * que l'accueil, permission et diagnostic inchangés.
     */
    private fun refreshNetwork() {
        if (!::carrierText.isInitialized) return
        val nowMs = System.currentTimeMillis()
        if (lastNetworkAt != 0L && nowMs - lastNetworkAt < 10000L) return
        lastNetworkAt = nowMs
        val status = NetworkStatus.read(this)
        val carrier = status.carrier.ifEmpty { L.s(R.string.s_aucun_operateur) }
        if (carrierText.text != carrier) carrierText.text = carrier
        val connection = status.connectionLabel.ifEmpty { L.s(R.string.s_hors_ligne) }
        if (connectionText.text != connection) connectionText.text = connection
    }

    private fun reload() {
        val focusedRow = when (currentFocus) {
            volumeRow -> volumeRow
            brightnessRow -> brightnessRow
            else -> null
        }
        refreshControls()
        refreshNetwork()
        val accessNow = musicController.hasNotificationAccess()
        MediaNotificationListener.instance?.refresh()
        // Sondage de 3 s : si ni l'accès ni la liste (même référence,
        // le service ne la remplace qu'en cas de vrai changement) n'ont
        // bougé, ne pas reconstruire l'adaptateur ni voler le focus.
        if (loadedOnce && accessNow == hasAccess &&
            MediaNotificationListener.items === items
        ) return
        hasAccess = accessNow
        loadedOnce = true
        // Suivre la notification sélectionnée par sa clé : une arrivée
        // en tête de liste ne doit pas déplacer la sélection sur une
        // autre notification (risque d'ouvrir/effacer la mauvaise).
        val selectedKey = items.getOrNull(selectedPos)?.key
        items = if (hasAccess) MediaNotificationListener.items else emptyList()
        val followed = if (selectedKey != null) {
            items.indexOfFirst { it.key == selectedKey }
        } else -1
        if (followed >= 0) selectedPos = followed
        if (selectedPos >= items.size) selectedPos = (items.size - 1).coerceAtLeast(0)
        adapter.notifyDataSetChanged()
        if (focusedRow != null && currentFocus != focusedRow) {
            focusedRow.requestFocus()
        }
        emptyText.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        emptyText.text = when {
            !hasAccess ->
                L.s(R.string.s_acces_aux_notifications_non_autorise_n_n) +
                    L.s(R.string.s_appuyez_sur_la_touche_programmable_gauch_2) +
                    L.s(R.string.s_indispensable_aussi_pour_le_panneau_musi)
            MediaNotificationListener.instance == null ->
                L.s(R.string.s_service_de_notifications_en_cours_de_dem)
            else -> L.s(R.string.s_aucune_notification)
        }
        leftSoftText.text = if (hasAccess) L.s(R.string.s_ouvrir) else L.s(R.string.s_autoriser)
        SymbianUi.fitBarLabel(leftSoftText)
        buttonRow.visibility =
            if (hasAccess && items.isNotEmpty()) View.VISIBLE else View.GONE
        val buttonFocused = currentFocus == deleteAllButton
        list.post {
            if (focusedRow == null && (!buttonFocused || items.isEmpty())) {
                list.requestFocus()
            }
            if (items.isNotEmpty()) list.setSelection(selectedPos)
            highlight()
        }
    }

    private fun highlight() {
        for (i in 0 until list.childCount) {
            val position = list.firstVisiblePosition + i
            SymbianUi.highlightRow(list.getChildAt(i), position == selectedPos)
        }
    }

    private fun onLeftSoft() {
        if (!hasAccess) {
            try {
                startActivity(Compat.notificationListenerSettingsIntent())
            } catch (_: Exception) {
                Toast.makeText(this, L.s(R.string.s_reglages_introuvables), Toast.LENGTH_SHORT).show()
            }
        } else {
            openItem(selectedPos)
        }
    }

    private fun openItem(position: Int) {
        val item = items.getOrNull(position) ?: return
        openItem(item)
    }

    private fun openItem(item: NotifItem) {
        val intent = item.contentIntent
        if (intent == null) {
            Toast.makeText(this, L.s(R.string.s_cette_notification_ne_s_ouvre_pas), Toast.LENGTH_SHORT).show()
            return
        }
        try {
            intent.send()
            finish()
        } catch (_: Exception) {
            Toast.makeText(this, L.s(R.string.s_impossible_d_ouvrir_cette_notification), Toast.LENGTH_SHORT).show()
        }
    }

    private fun showOptions() {
        val item = items.getOrNull(selectedPos) ?: return
        val labels = mutableListOf(L.s(R.string.s_ouvrir))
        if (item.clearable) labels.add(L.s(R.string.s_effacer))
        labels.add(L.s(R.string.s_tout_effacer))
        SymbianUi.alert(this)
            .setTitle(item.title)
            .setItems(labels.toTypedArray()) { _, which ->
                when (labels[which]) {
                    // L'élément capturé à l'ouverture du menu, pas la
                    // position courante (la liste se rafraîchit toutes
                    // les 3 s, menu ouvert ou non).
                    L.s(R.string.s_ouvrir) -> openItem(item)
                    L.s(R.string.s_effacer) -> deleteItem(item)
                    L.s(R.string.s_tout_effacer) -> deleteAll()
                }
            }
            .show()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        Keys.record(event)
        Keys.canonical(event)?.let { return dispatchKeyEvent(it) }
        // Touche maintenue : pas de rafale (ouvrir, effacer, options).
        // Les flèches gardent leur répétition (liste et sliders).
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0 &&
            event.keyCode !in intArrayOf(
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.KEYCODE_VOLUME_MUTE
            )
        ) return true
        if (event.action == KeyEvent.ACTION_DOWN) {
            when {
                prefs.isLeftSoftKey(event) -> {
                    onLeftSoft(); return true
                }
                prefs.isRightSoftKey(event) -> {
                    finish(); return true
                }
                event.keyCode == KeyEvent.KEYCODE_MENU -> {
                    showOptions(); return true
                }
                event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN &&
                    currentFocus == list && items.isNotEmpty() &&
                    selectedPos >= items.size - 1 -> {
                    deleteAllButton.requestFocus(); return true
                }
                event.keyCode == KeyEvent.KEYCODE_DPAD_UP &&
                    currentFocus == deleteAllButton -> {
                    list.requestFocus()
                    if (items.isNotEmpty()) list.setSelection(selectedPos)
                    return true
                }
                (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                    event.keyCode == KeyEvent.KEYCODE_ENTER) &&
                    currentFocus == deleteAllButton -> {
                    currentFocus?.performClick(); return true
                }
                (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                    event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) &&
                    (currentFocus == volumeRow || currentFocus == brightnessRow) -> {
                    val delta = if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
                    if (currentFocus == volumeRow) adjustVolume(delta)
                    else adjustBrightness(delta)
                    return true
                }
                event.keyCode == KeyEvent.KEYCODE_DPAD_UP &&
                    currentFocus == list && selectedPos <= 0 -> {
                    brightnessRow.requestFocus(); return true
                }
                event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN &&
                    currentFocus == brightnessRow -> {
                    list.requestFocus()
                    if (items.isNotEmpty()) list.setSelection(selectedPos)
                    return true
                }
                (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                    event.keyCode == KeyEvent.KEYCODE_ENTER) &&
                    currentFocus == brightnessRow &&
                    !Compat.canWriteSettings(this) -> {
                    Toast.makeText(
                        this,
                        L.s(R.string.s_autorisez_la_modification_des_reglages_s) +
                            L.s(R.string.s_pour_la_luminosite_de_tout_l_appareil),
                        Toast.LENGTH_LONG
                    ).show()
                    // Écran d'autorisation API 23+ seulement ; avant,
                    // WRITE_SETTINGS du manifeste suffit déjà. Si
                    // l'écran n'existe pas sur cet appareil, le dire
                    // au lieu d'échouer en silence.
                    if (!Compat.openWriteSettings(this)) {
                        Toast.makeText(
                            this,
                            L.s(R.string.s_ecran_d_autorisation_introuvable_sur_cet) +
                                L.s(R.string.s_appareil_luminosite_du_launcher_seul),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    return true
                }
                event.keyCode == KeyEvent.KEYCODE_DEL -> {
                    deleteSelected(); return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private inner class NotifAdapter : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): NotifItem = items[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val item = items[position]
            val row = (convertView as? LinearLayout) ?: LinearLayout(this@NotificationsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(6), dp(8), dp(6))
                addView(ImageView(this@NotificationsActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    SymbianUi.roundCorners(this, 7)
                })
                val texts = LinearLayout(this@NotificationsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(10) }
                }
                texts.addView(SymbianUi.text(this@NotificationsActivity, "", 15f, bold = true).apply {
                    maxLines = 1
                })
                texts.addView(
                    SymbianUi.text(this@NotificationsActivity, "", 12f, SymbianUi.TEXT_DIM).apply {
                        maxLines = 2
                    }
                )
                texts.addView(
                    SymbianUi.text(this@NotificationsActivity, "", 11f, SymbianUi.TEXT_DIM).apply {
                        maxLines = 1
                    }
                )
                addView(texts)
            }
            // Hauteur libre (minimum 80 dp) : avec l'interligne 1.3 et les
            // marges verticales, titre + texte sur 2 lignes + ligne
            // application/heure dépassent 80 dp et seraient rognés.
            row.minimumHeight = dp(80)
            row.layoutParams = AbsListView.LayoutParams(-1, -2)
            (row.getChildAt(0) as ImageView).setImageDrawable(item.icon)
            val texts = row.getChildAt(1) as LinearLayout
            // Jamais de « ... » : titre ajusté puis défilant sous le
            // curseur, corps abrégé proprement sur deux lignes.
            val metrics = resources.displayMetrics
            val widthDp = (metrics.widthPixels / metrics.density).toInt() - 72
            SymbianUi.singleLineLabel(
                texts.getChildAt(0) as TextView, item.title, widthDp,
                selected = position == selectedPos,
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
            )
            SymbianUi.appLabel(
                texts.getChildAt(1) as TextView, item.text, widthDp,
                selected = false,
                gravity = Gravity.START or Gravity.CENTER_VERTICAL,
                trimSuffix = ".",
                maxLines = 2
            )
            (texts.getChildAt(2) as TextView).text =
                "${item.appLabel} — ${formatTime(item.postTime)}"
            SymbianUi.highlightRow(row, position == selectedPos)
            return row
        }
    }

    private fun formatTime(postTime: Long): String {
        val now = System.currentTimeMillis()
        val pattern = if (now - postTime < 24 * 60 * 60 * 1000L) "HH:mm" else "dd/MM HH:mm"
        return SimpleDateFormat(pattern, fr.brice.s60launcher.L.locale()).format(Date(postTime))
    }

    private fun dp(value: Int): Int = SymbianUi.dp(this, value)
}
