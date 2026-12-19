package fr.brice.s60launcher.ui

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
class NotificationsActivity : Activity() {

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
        SymbianUi.refreshTheme(this, prefs)
        if (appliedTheme != SymbianUi.currentThemeBase() || appliedStyle != SymbianUi.style) {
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
            setPadding(dp(8), dp(7), dp(8), dp(7))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        titleBar.addView(SymbianUi.text(this, "Notifications", 16f, bold = true))
        column.addView(titleBar)

        // Volume et luminosité, adaptés au thème, flèches gauche/droite
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(2))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        volumeSlider = ValueSliderView(this)
        volumeValue = SymbianUi.text(this, "", 13f, bold = true, gravity = Gravity.END)
        volumeRow = controlRow("Volume", volumeSlider, volumeValue)
        brightnessSlider = ValueSliderView(this)
        brightnessValue = SymbianUi.text(this, "", 13f, bold = true, gravity = Gravity.END)
        brightnessRow = controlRow("Luminosité", brightnessSlider, brightnessValue)
        controls.addView(volumeRow)
        controls.addView(brightnessRow)
        column.addView(controls)

        val content = android.widget.FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        list = ListView(this).apply {
            divider = null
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
        deleteAllButton = actionButton("Tout effacer") { deleteAll() }
        buttonRow.addView(deleteAllButton, LinearLayout.LayoutParams(0, -2, 1f))
        column.addView(buttonRow)

        val softBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SymbianUi.barDrawable()
            setPadding(dp(8), dp(7), dp(8), dp(7))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        leftSoftText = SymbianUi.text(this, "Ouvrir", 14f, bold = true)
        val hint = SymbianUi.text(this, "OK", 12f, SymbianUi.TEXT_DIM, gravity = Gravity.CENTER)
        val back = SymbianUi.text(this, "Retour", 14f, bold = true, gravity = Gravity.END)
        leftSoftText.setOnClickListener { onLeftSoft() }
        back.setOnClickListener { finish() }
        softBar.addView(leftSoftText, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(hint, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(back, LinearLayout.LayoutParams(0, -2, 1f))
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
        addView(
            SymbianUi.text(this@NotificationsActivity, label, 13f, bold = true).apply {
                maxLines = 1
            },
            LinearLayout.LayoutParams(dp(104), -2)
        )
        slider.layoutParams = LinearLayout.LayoutParams(0, dp(24), 1f)
        addView(slider)
        value.maxLines = 1
        value.layoutParams = LinearLayout.LayoutParams(dp(56), -2)
        addView(value)
        setOnFocusChangeListener { view, hasFocus ->
            view.background = SymbianUi.panelDrawable(hasFocus)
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
            // Cran sous le minimum : retour au réglage système
            prefs.brightness = -1
            val attrs = window.attributes
            attrs.screenBrightness =
                android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = attrs
            brightnessSlider.fraction = 0f
            brightnessValue.text = "Auto"
            return
        }
        val next = (current + delta * 13).coerceIn(10, 255)
        prefs.brightness = next
        // Effet immédiat dans le launcher, et système si autorisé
        val attrs = window.attributes
        attrs.screenBrightness = next / 255f
        window.attributes = attrs
        if (Settings.System.canWrite(this)) {
            try {
                Settings.System.putInt(
                    contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                )
                Settings.System.putInt(
                    contentResolver, Settings.System.SCREEN_BRIGHTNESS, next
                )
            } catch (_: Exception) {}
        }
        brightnessSlider.fraction = next / 255f
        brightnessValue.text = "${next * 100 / 255} %"
    }

    private fun actionButton(label: String, action: () -> Unit): TextView =
        SymbianUi.text(this, label, 14f, bold = true, gravity = Gravity.CENTER).apply {
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = SymbianUi.panelDrawable(false)
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener { action() }
            setOnFocusChangeListener { view, hasFocus ->
                view.background = SymbianUi.panelDrawable(hasFocus)
            }
        }

    private fun deleteSelected() {
        val item = items.getOrNull(selectedPos) ?: return
        deleteItem(item)
    }

    private fun deleteItem(item: fr.brice.s60launcher.music.NotifItem) {
        if (!item.clearable) {
            Toast.makeText(this, "Cette notification ne peut pas être effacée", Toast.LENGTH_SHORT).show()
            return
        }
        MediaNotificationListener.instance?.cancelNotification(item.key)
        handler.postDelayed({ reload() }, 400L)
    }

    private fun deleteAll() {
        MediaNotificationListener.instance?.cancelAllNotifications()
        handler.postDelayed({ reload() }, 400L)
    }

    private fun reload() {
        val focusedRow = when (currentFocus) {
            volumeRow -> volumeRow
            brightnessRow -> brightnessRow
            else -> null
        }
        refreshControls()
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
                "Accès aux notifications non autorisé.\n\n" +
                    "Appuyez sur la touche programmable gauche pour l'autoriser " +
                    "(indispensable aussi pour le panneau musical)."
            MediaNotificationListener.instance == null ->
                "Service de notifications en cours de démarrage…"
            else -> "Aucune notification"
        }
        leftSoftText.text = if (hasAccess) "Ouvrir" else "Autoriser"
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
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
            } catch (_: Exception) {
                Toast.makeText(this, "Réglages introuvables", Toast.LENGTH_SHORT).show()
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
            Toast.makeText(this, "Cette notification ne s'ouvre pas", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            intent.send()
            finish()
        } catch (_: Exception) {
            Toast.makeText(this, "Impossible d'ouvrir cette notification", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showOptions() {
        val item = items.getOrNull(selectedPos) ?: return
        val labels = mutableListOf("Ouvrir")
        if (item.clearable) labels.add("Effacer")
        labels.add("Tout effacer")
        SymbianUi.alert(this)
            .setTitle(item.title)
            .setItems(labels.toTypedArray()) { _, which ->
                when (labels[which]) {
                    // L'élément capturé à l'ouverture du menu, pas la
                    // position courante (la liste se rafraîchit toutes
                    // les 3 s, menu ouvert ou non).
                    "Ouvrir" -> openItem(item)
                    "Effacer" -> deleteItem(item)
                    "Tout effacer" -> deleteAll()
                }
            }
            .show()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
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
                    !Settings.System.canWrite(this) -> {
                    Toast.makeText(
                        this,
                        "Autorise la modification des réglages système pour la luminosité partout",
                        Toast.LENGTH_LONG
                    ).show()
                    try {
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                android.net.Uri.parse("package:$packageName")
                            ).addFlags(
                                Intent.FLAG_ACTIVITY_NO_HISTORY or
                                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                            )
                        )
                    } catch (_: Exception) {}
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
                })
                val texts = LinearLayout(this@NotificationsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(10) }
                }
                texts.addView(SymbianUi.text(this@NotificationsActivity, "", 15f, bold = true).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                texts.addView(
                    SymbianUi.text(this@NotificationsActivity, "", 12f, SymbianUi.TEXT_DIM).apply {
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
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
            (texts.getChildAt(0) as TextView).text = item.title
            (texts.getChildAt(1) as TextView).text = item.text
            (texts.getChildAt(2) as TextView).text =
                "${item.appLabel} — ${formatTime(item.postTime)}"
            SymbianUi.highlightRow(row, position == selectedPos)
            return row
        }
    }

    private fun formatTime(postTime: Long): String {
        val now = System.currentTimeMillis()
        val pattern = if (now - postTime < 24 * 60 * 60 * 1000L) "HH:mm" else "dd/MM HH:mm"
        return SimpleDateFormat(pattern, Locale.FRENCH).format(Date(postTime))
    }

    private fun dp(value: Int): Int = SymbianUi.dp(this, value)
}
