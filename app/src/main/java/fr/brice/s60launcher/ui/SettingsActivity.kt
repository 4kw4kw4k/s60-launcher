package fr.brice.s60launcher.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.WallpaperManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import fr.brice.s60launcher.L
import fr.brice.s60launcher.R
import fr.brice.s60launcher.apps.ActionExecutor
import fr.brice.s60launcher.apps.AppRepository
import fr.brice.s60launcher.apps.IconPackManager
import fr.brice.s60launcher.music.MusicController
import fr.brice.s60launcher.prefs.Prefs
import fr.brice.s60launcher.prefs.SettingsBackup

/** Réglages du launcher, entièrement navigables aux flèches et à la touche OK. */
class SettingsActivity : S60Activity() {

    private data class Item(val title: String, val value: String, val action: () -> Unit)

    private lateinit var prefs: Prefs
    private var appliedTheme: Int? = null
    private var appliedStyle: SymbianUi.Style? = null
    private lateinit var list: ListView
    private lateinit var adapter: SettingsAdapter
    private var items: List<Item> = emptyList()
    private var selectedPos = 0
    private var leavingForInternalScreen = false
    private var pendingSystemWallpaper = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        SymbianUi.refreshTheme(this, prefs)
        appliedTheme = SymbianUi.currentThemeBase()
        appliedStyle = SymbianUi.style
        selectedPos = intent.getIntExtra(EXTRA_SELECTED_POS, 0)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        leavingForInternalScreen = false
        if (SymbianUi.closeInternalScreens) {
            finish()
            return
        }
        SymbianUi.applyBrightness(this, prefs)
        SymbianUi.refreshTheme(this, prefs)
        if (appliedTheme != SymbianUi.currentThemeBase() || appliedStyle != SymbianUi.style ||
            textSizeChanged() || dayNightChanged()) {
            intent.putExtra(EXTRA_SELECTED_POS, selectedPos)
            recreate()
            return
        }
        rebuildItems()
        if (::list.isInitialized) list.post { list.requestFocus() }
    }

    /** Bascule jour/nuit à l'heure : garder la position dans la liste. */
    override fun onDayNightChanged() {
        intent.putExtra(EXTRA_SELECTED_POS, selectedPos)
        recreate()
    }

    // Touche Home ou écran système : fermer les réglages pour ne laisser
    // que l'accueil dans la tâche, sinon le Keitai affiche « Another App
    // is running. Display? » à l'appui sur Home. En revanche, un écran
    // dont on attend un résultat (sélecteur interne, Datafolder/galerie,
    // permission, rôle Home) doit garder les réglages dessous : Android
    // appelle aussi onUserLeaveHint() au lancement de ces écrans, et
    // finish() ici perdait définitivement l'image choisie dans
    // Datafolder avant même son retour.
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!leavingForInternalScreen) {
            SymbianUi.closeInternalScreens = true
            finish()
        }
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
        titleBar.addView(SymbianUi.barLabel(SymbianUi.text(this, L.s(R.string.s_reglages_s60), 16f, bold = true)), LinearLayout.LayoutParams(0, -2, 1f))
        SymbianUi.applyBar(titleBar)
        column.addView(titleBar)

        list = ListView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            divider = null
            selector = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            isFocusable = true
            isFocusableInTouchMode = true
            setOnItemClickListener { _, _, position, _ -> items.getOrNull(position)?.action?.invoke() }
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
        adapter = SettingsAdapter()
        list.adapter = adapter
        column.addView(list)

        val softBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SymbianUi.barDrawable()
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val select = SymbianUi.barLabel(SymbianUi.text(this, L.s(R.string.s_choisir), 14f, bold = true))
        val hint = SymbianUi.barLabel(SymbianUi.text(this, "OK", 12f, SymbianUi.TEXT_DIM, gravity = Gravity.CENTER))
        val back = SymbianUi.barLabel(SymbianUi.text(this, L.s(R.string.s_retour), 14f, bold = true, gravity = Gravity.END))
        select.setOnClickListener { items.getOrNull(selectedPos)?.action?.invoke() }
        back.setOnClickListener { finish() }
        softBar.addView(select, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(hint, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(back, LinearLayout.LayoutParams(0, -2, 1f))
        SymbianUi.applyBar(softBar)
        column.addView(softBar)

        setContentView(column)
    }

    private fun highlight() {
        for (i in 0 until list.childCount) {
            val position = list.firstVisiblePosition + i
            SymbianUi.highlightRow(list.getChildAt(i), position == selectedPos)
        }
    }

    private fun rebuildItems() {
        SymbianUi.refreshTheme(this, prefs)
        if (appliedTheme != SymbianUi.currentThemeBase() || appliedStyle != SymbianUi.style) {
            recreate()
            return
        }
        val musicAccess = MusicController(this).hasNotificationAccess()
        items = listOf(
            Item(L.s(R.string.language_title), languageLabel()) { chooseLanguage() },
            Item(L.s(R.string.s_theme), themeLabel()) { chooseTheme() },
            Item(L.s(R.string.daynight_title), dayNightLabel()) { chooseDayNight() },
            Item(L.s(R.string.daynight_night_start), DayNight.format(prefs.nightStartMinutes)) {
                chooseDayNightTime(night = true)
            },
            Item(L.s(R.string.daynight_day_start), DayNight.format(prefs.dayStartMinutes)) {
                chooseDayNightTime(night = false)
            },
            Item(L.s(R.string.s_fond_d_ecran), wallpaperModeLabel()) { chooseWallpaper() },
            Item(L.s(R.string.s_fond_depuis_la_galerie), L.s(R.string.s_choisir_une_image)) { pickWallpaperImage() },
            Item(L.s(R.string.s_cadrage_du_fond), wallpaperFitLabel()) { chooseWallpaperFit() },
            Item(L.s(R.string.s_pack_d_icones), iconPackLabel()) { chooseIconPack() },
            Item(L.s(R.string.s_touche_programmable_gauche), ActionExecutor.label(this, prefs.leftAction)) {
                chooseSoftkeyAction(left = true)
            },
            Item(L.s(R.string.s_touche_programmable_droite), ActionExecutor.label(this, prefs.rightAction)) {
                chooseSoftkeyAction(left = false)
            },
            Item(L.s(R.string.s_codes_des_touches_programmables), softKeyCodesLabel()) {
                chooseSoftKeyCodes()
            },
            Item(L.s(R.string.s_applications_favorites), "${prefs.favorites().size} / 5") {
                leavingForInternalScreen = true
                startActivity(
                    Intent(this, AppPickerActivity::class.java)
                        .putExtra(AppPickerActivity.EXTRA_MODE, AppPickerActivity.MODE_FAVORITES)
                )
            },
            Item(L.s(R.string.s_colonnes_du_menu), prefs.columns.toString()) {
                chooseFrom(L.s(R.string.s_colonnes_du_menu), listOf("3", "4", "5")) {
                    prefs.columns = it.toInt(); rebuildItems()
                }
            },
            Item(L.s(R.string.s_taille_des_icones), sizeLabel(prefs.iconSize)) {
                chooseFrom(L.s(R.string.s_taille_des_icones), listOf(L.s(R.string.s_petite), L.s(R.string.s_normale), L.s(R.string.s_grande))) {
                    prefs.iconSize = listOf(L.s(R.string.s_petite), L.s(R.string.s_normale), L.s(R.string.s_grande)).indexOf(it); rebuildItems()
                }
            },
            Item(L.s(R.string.s_taille_des_textes), textSizeLabel()) { chooseTextSize() },
            Item(L.s(R.string.s_format_de_l_heure), if (prefs.clock24) L.s(R.string.s_24_h) else "12 h") {
                chooseFrom(L.s(R.string.s_format_de_l_heure), listOf(L.s(R.string.s_24_h), "12 h")) {
                    prefs.clock24 = it == L.s(R.string.s_24_h); rebuildItems()
                }
            },
            Item(
                L.s(R.string.clock_style_title),
                when (prefs.clockStyle) {
                    1 -> L.s(R.string.clock_analog)
                    2 -> L.s(R.string.clock_lcd)
                    else -> L.s(R.string.clock_digital)
                }
            ) { chooseClockStyle() },
            Item(L.s(R.string.s_boutons_de_raccourcis), toggleShortcutsLabel()) {
                chooseToggleShortcuts()
            },
            Item(
                L.s(R.string.s_position_jauges_et_raccourcis),
                if (prefs.togglesAboveMusic) L.s(R.string.s_au_dessus_de_la_musique)
                else L.s(R.string.s_sous_les_favoris)
            ) {
                chooseFrom(
                    L.s(R.string.s_position_jauges_et_raccourcis),
                    listOf(L.s(R.string.s_sous_les_favoris), L.s(R.string.s_au_dessus_de_la_musique))
                ) {
                    prefs.togglesAboveMusic = it == L.s(R.string.s_au_dessus_de_la_musique)
                    rebuildItems()
                }
            },
            Item(L.s(R.string.calendar_title), calendarLabel()) {
                chooseHomeCalendar()
            },
            Item(L.s(R.string.s_afficher_la_meteo), yesNo(prefs.showWeather)) {
                prefs.showWeather = !prefs.showWeather; rebuildItems()
            },
            Item(
                L.s(R.string.s_ville_meteo_open_meteo),
                prefs.weatherCityDisplay().ifEmpty { L.s(R.string.s_choisir_2) }
            ) { chooseWeatherCity() },
            Item(L.s(R.string.s_afficher_la_date), yesNo(prefs.showDate)) {
                prefs.showDate = !prefs.showDate; rebuildItems()
            },
            Item(L.s(R.string.mascot_title), mascotLabel()) { chooseMascot() },
            Item(L.s(R.string.s_afficher_la_musique), yesNo(prefs.showMusic)) {
                prefs.showMusic = !prefs.showMusic; rebuildItems()
            },
            Item(L.s(R.string.s_indicateurs_ram_cpu_stockage), yesNo(prefs.showGauges)) {
                prefs.showGauges = !prefs.showGauges; rebuildItems()
            },
            Item(L.s(R.string.s_raccourcis_numeriques_1_9), yesNo(prefs.numericShortcuts)) {
                prefs.numericShortcuts = !prefs.numericShortcuts; rebuildItems()
            },
            Item(
                L.s(R.string.s_acces_musique_et_notifications),
                if (musicAccess) L.s(R.string.s_autorise) else L.s(R.string.s_a_autoriser)
            ) {
                try {
                    startActivity(Compat.notificationListenerSettingsIntent())
                } catch (_: Exception) {
                    Toast.makeText(this, L.s(R.string.s_reglages_introuvables), Toast.LENGTH_SHORT).show()
                }
            },
            Item(
                L.s(R.string.s_type_de_reseau_4g_3g),
                if (NetworkStatus.hasPhonePermission(this)) {
                    L.s(R.string.s_autorise)
                } else {
                    L.s(R.string.s_a_autoriser)
                }
            ) { requestPhonePermission() },
            Item(L.s(R.string.s_launcher_par_defaut), L.s(R.string.s_definir)) { requestHomeRole() },
            Item(L.s(R.string.s_aide_touches_physiques), "") { showHelp() },
            Item(L.s(R.string.s_diag_touches_titre), L.s(R.string.s_diag_touches_valeur)) {
                Keys.showDiagnostic(this)
            },
            Item(
                L.s(R.string.diag_phone_title),
                android.os.Build.MODEL
            ) {
                leavingForInternalScreen = true
                startActivity(Intent(this, DiagnosticActivity::class.java))
            },
            Item(L.s(R.string.backup_export_title), L.s(R.string.backup_value)) {
                launchSettingsExport()
            },
            Item(L.s(R.string.backup_import_title), L.s(R.string.backup_value)) {
                launchSettingsImport()
            },
            Item(L.s(R.string.s_a_propos), "S60 Launcher " + appVersion()) { showAbout() },
            Item(L.s(R.string.s_licences_open_source), "MIT") { showLicenses() }
        )
        adapter.notifyDataSetChanged()
        list.post {
            list.requestFocus()
            if (items.isNotEmpty()) list.setSelection(selectedPos.coerceAtMost(items.size - 1))
            highlight()
        }
    }

    private fun toggleShortcutsLabel(): String {
        val chosen = prefs.toggleShortcuts()
        return if (!prefs.showToggles || chosen.isEmpty()) L.s(R.string.s_masques)
        else chosen.joinToString(", ") { Prefs.toggleLabel(it) }
    }

    /**
     * Choix des boutons de raccourcis de l'accueil, cases à cocher
     * navigables aux flèches et OK. Cinq maximum pour tenir sur la
     * largeur du Keitai ; tout décocher masque la rangée.
     */
    private fun chooseToggleShortcuts() {
        val catalog = Prefs.TOGGLE_CATALOG
        val labels = catalog.map { L.s(it.second) }.toTypedArray()
        val checked = catalog.map { it.first in prefs.toggleShortcuts() }
            .toBooleanArray()
        var dialog: AlertDialog? = null
        dialog = SymbianUi.alert(this)
            .setTitle(L.s(R.string.s_boutons_de_raccourcis_max, Prefs.MAX_TOGGLES))
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
                if (isChecked && checked.count { it } > Prefs.MAX_TOGGLES) {
                    checked[which] = false
                    dialog?.listView?.setItemChecked(which, false)
                    Toast.makeText(
                        this,
                        L.s(R.string.s_boutons_maximum_decochez_en_un_d_abord, Prefs.MAX_TOGGLES),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setPositiveButton("OK") { _, _ ->
                prefs.setToggleShortcuts(
                    catalog.filterIndexed { i, _ -> checked[i] }.map { it.first }
                )
                rebuildItems()
            }
            .setNegativeButton(L.s(R.string.s_annuler), null)
            .show()
    }

    private fun chooseWeatherCity() {
        val input = android.widget.EditText(this).apply {
            hint = L.s(R.string.s_nom_de_la_ville)
            setSingleLine(true)
            setText(prefs.weatherCity)
            setSelection(text.length)
        }
        SymbianUi.alert(this)
            .setTitle(L.s(R.string.s_ville_meteo))
            .setMessage(L.s(R.string.s_meteo_fournie_par_open_meteo_source_libr))
            .setView(input)
            .setPositiveButton(L.s(R.string.s_rechercher)) { _, _ ->
                val query = input.text.toString().trim().take(80)
                if (query.isNotEmpty()) searchWeatherCity(query)
            }
            .setNeutralButton(L.s(R.string.s_ma_position)) { _, _ -> useCurrentPosition() }
            .setNegativeButton(L.s(R.string.s_annuler), null)
            .show()
        input.requestFocus()
    }

    private fun searchWeatherCity(query: String) {
        Toast.makeText(this, L.s(R.string.s_recherche_de, query), Toast.LENGTH_SHORT).show()
        Thread {
            val results = fr.brice.s60launcher.weather.Weather.searchCity(this@SettingsActivity, query)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (results.isEmpty()) {
                    Toast.makeText(
                        this, L.s(R.string.s_ville_introuvable_ou_pas_de_connexion),
                        Toast.LENGTH_LONG
                    ).show()
                    return@runOnUiThread
                }
                val labels = results.map {
                    if (it.detail.isEmpty()) it.name else "${it.name} (${it.detail})"
                }
                SymbianUi.alert(this)
                    .setTitle(L.s(R.string.s_choisir_la_ville))
                    .setItems(labels.toTypedArray()) { _, which ->
                        val city = results[which]
                        prefs.weatherCity = city.name
                        prefs.weatherLatitude = city.latitude
                        prefs.weatherLongitude = city.longitude
                        prefs.weatherUpdatedAt = 0L
                        prefs.showWeather = true
                        rebuildItems()
                        Toast.makeText(
                            this, L.s(R.string.s_meteo_2, city.name), Toast.LENGTH_SHORT
                        ).show()
                    }
                    .show()
            }
        }.start()
    }

    private fun useCurrentPosition() {
        if (!Compat.hasPermission(
                this, android.Manifest.permission.ACCESS_COARSE_LOCATION
            )
        ) {
            Compat.requestPermission(
                this,
                android.Manifest.permission.ACCESS_COARSE_LOCATION,
                REQUEST_LOCATION
            )
            return
        }
        try {
            val manager = Compat.service<android.location.LocationManager>(
                this, android.content.Context.LOCATION_SERVICE
            )
            val location = manager?.getProviders(true)?.firstNotNullOfOrNull { provider ->
                try {
                    @Suppress("MissingPermission")
                    manager.getLastKnownLocation(provider)
                } catch (_: Exception) {
                    null
                }
            }
            if (location == null) {
                Toast.makeText(
                    this,
                    L.s(R.string.s_position_introuvable_choisissez_une_vill),
                    Toast.LENGTH_LONG
                ).show()
                return
            }
            prefs.weatherCity = L.s(R.string.s_ma_position)
            // Arrondi à ~1 km dès le stockage : la météo n'a pas
            // besoin de la position exacte.
            prefs.weatherLatitude =
                Math.round(location.latitude * 100) / 100.0
            prefs.weatherLongitude =
                kotlin.math.round(location.longitude * 100) / 100.0
            prefs.weatherUpdatedAt = 0L
            prefs.showWeather = true
            rebuildItems()
        } catch (_: Exception) {
            Toast.makeText(this, L.s(R.string.s_position_introuvable), Toast.LENGTH_LONG).show()
        }
    }

    private fun languageLabel(): String = when (prefs.language) {
        "fr" -> "Français"
        "en" -> "English"
        "ja" -> "日本語"
        else -> L.s(R.string.language_system)
    }

    private fun chooseLanguage() {
        val labels = arrayOf(
            L.s(R.string.language_system), "Français", "English", "日本語"
        )
        val values = arrayOf("system", "fr", "en", "ja")
        SymbianUi.alert(this)
            .setTitle(L.s(R.string.language_title))
            .setSingleChoiceItems(labels, values.indexOf(prefs.language).coerceAtLeast(0)) { dialog, which ->
                prefs.language = values[which]
                dialog.dismiss()
                // Effet immédiat : tout l'écran des réglages est
                // reconstruit dans la nouvelle langue, sélection gardée.
                recreate()
            }
            .show()
    }

    /** Horloge digitale, analogique ou LCD sectionnel, effet au retour accueil. */
    private fun chooseClockStyle() {
        val labels = arrayOf(
            L.s(R.string.clock_digital), L.s(R.string.clock_analog),
            L.s(R.string.clock_lcd)
        )
        SymbianUi.alert(this)
            .setTitle(L.s(R.string.clock_style_title))
            .setSingleChoiceItems(labels, prefs.clockStyle) { dialog, which ->
                prefs.clockStyle = which
                dialog.dismiss()
                rebuildItems()
            }
            .show()
    }

    private fun mascotLabel(): String = when (prefs.mascotKind) {
        Prefs.MASCOT_DOG -> L.s(R.string.mascot_dog)
        Prefs.MASCOT_NONE -> L.s(R.string.mascot_none)
        else -> L.s(R.string.mascot_cat)
    }

    /** Mascotte chat, chien ou aucune, effet au retour accueil. */
    private fun chooseMascot() {
        val labels = arrayOf(
            L.s(R.string.mascot_cat), L.s(R.string.mascot_dog),
            L.s(R.string.mascot_none)
        )
        val current = Prefs.MASCOT_KINDS.indexOf(prefs.mascotKind).coerceAtLeast(0)
        SymbianUi.alert(this)
            .setTitle(L.s(R.string.mascot_title))
            .setSingleChoiceItems(labels, current) { dialog, which ->
                prefs.mascotKind = Prefs.MASCOT_KINDS[which]
                dialog.dismiss()
                rebuildItems()
            }
            .show()
    }

    private fun textSizeLabel(): String = when (prefs.textSize) {
        0 -> L.s(R.string.s_petite)
        2 -> L.s(R.string.s_grande)
        3 -> L.s(R.string.s_tres_grande)
        Prefs.TEXT_SIZE_MANUAL ->
            L.s(R.string.text_size_manual) + " " +
                prefs.textSizeManualPercent + " %"
        else -> L.s(R.string.s_normale)
    }

    /**
     * Taille des textes partout (fontScale du contexte, voir
     * UiDensity) : effet immédiat, écran reconstruit à la même
     * position. Normale = rendu historique inchangé ; Grande et
     * Très grande compensent un écran 480 px à fontScale système 1,0
     * type Kyocera, sans toucher à la mise en page.
     */
    private fun chooseTextSize() {
        val labels = arrayOf(
            L.s(R.string.s_petite), L.s(R.string.s_normale),
            L.s(R.string.s_grande), L.s(R.string.s_tres_grande),
            L.s(R.string.text_size_manual) + " " +
                prefs.textSizeManualPercent + " %"
        )
        SymbianUi.alert(this)
            .setTitle(L.s(R.string.s_taille_des_textes))
            .setSingleChoiceItems(labels, prefs.textSize) { dialog, which ->
                dialog.dismiss()
                if (which == Prefs.TEXT_SIZE_MANUAL) {
                    chooseManualTextSize()
                } else {
                    prefs.textSize = which
                    intent.putExtra(EXTRA_SELECTED_POS, selectedPos)
                    recreate()
                }
            }
            .show()
    }

    /**
     * Taille manuelle 80 a 160 %, pas de 5 %, fleches gauche et
     * droite sur le curseur, apercu immediat. Depuis un niveau
     * preset, le pourcentage de depart reprend le rendu actuel
     * (preset x compensation auto) pour ne pas sauter ; en
     * manuel, la compensation auto ne s'applique plus, le
     * pourcentage choisi est exact. Annuler ne change rien.
     */
    private fun chooseManualTextSize() {
        val startPercent = if (prefs.textSize == Prefs.TEXT_SIZE_MANUAL) {
            prefs.textSizeManualPercent
        } else {
            Prefs.normalizeManualPercent(
                Math.round(
                    prefs.textScaleFactor() *
                        UiDensity.autoTextCompensation(this) * 100f
                )
            )
        }
        // Facteur deja applique a cet ecran : l'apercu divise par
        // lui pour montrer la taille reelle du pourcentage vise.
        val appliedFactor = (prefs.textScaleFactor() *
            UiDensity.autoTextCompensation(this)).coerceAtLeast(0.5f)
        var percent = startPercent

        val percentView = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 24f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            includeFontPadding = true
        }
        val previewView = TextView(this).apply {
            gravity = Gravity.CENTER
            text = L.s(R.string.text_size_manual_preview)
            includeFontPadding = true
            setPadding(dp(8), dp(10), dp(8), dp(10))
        }
        val hintView = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 13f
            text = L.s(R.string.text_size_manual_hint)
            includeFontPadding = true
        }
        val seek = SeekBar(this).apply {
            max = (Prefs.TEXT_MANUAL_MAX - Prefs.TEXT_MANUAL_MIN) /
                Prefs.TEXT_MANUAL_STEP
            progress = (startPercent - Prefs.TEXT_MANUAL_MIN) /
                Prefs.TEXT_MANUAL_STEP
            isFocusable = true
            isFocusableInTouchMode = true
        }
        fun refresh() {
            percentView.text = percent.toString() + " %"
            previewView.textSize = 16f * (percent / 100f) / appliedFactor
        }
        seek.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    bar: SeekBar?, progress: Int, fromUser: Boolean
                ) {
                    percent = Prefs.TEXT_MANUAL_MIN +
                        progress * Prefs.TEXT_MANUAL_STEP
                    refresh()
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            }
        )
        refresh()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(6))
            addView(percentView)
            addView(previewView)
            addView(seek)
            addView(hintView)
        }
        val dialog = SymbianUi.alert(this)
            .setTitle(L.s(R.string.s_taille_des_textes) + " · " +
                L.s(R.string.text_size_manual))
            .setView(content)
            .setPositiveButton("OK") { _, _ ->
                prefs.textSizeManualPercent = percent
                prefs.textSize = Prefs.TEXT_SIZE_MANUAL
                intent.putExtra(EXTRA_SELECTED_POS, selectedPos)
                recreate()
            }
            .setNegativeButton(L.s(R.string.s_annuler), null)
            .show()
        // Curseur selectionne d'emblee : gauche/droite regle,
        // bas descend vers OK/Annuler, aucun tactile requis.
        seek.requestFocus()
        dialog.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) {
                false
            } else when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    // Curseur selectionne seulement : sur OK/Annuler,
                    // gauche/droite doit changer de bouton.
                    if (!seek.hasFocus()) false else {
                        seek.progress = (seek.progress - 1).coerceAtLeast(0)
                        true
                    }
                }
                KeyEvent.KEYCODE_MINUS,
                KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> {
                    seek.progress = (seek.progress - 1).coerceAtLeast(0)
                    true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!seek.hasFocus()) false else {
                        seek.progress = (seek.progress + 1).coerceAtMost(seek.max)
                        true
                    }
                }
                KeyEvent.KEYCODE_PLUS,
                KeyEvent.KEYCODE_EQUALS,
                KeyEvent.KEYCODE_NUMPAD_ADD -> {
                    seek.progress = (seek.progress + 1).coerceAtMost(seek.max)
                    true
                }
                else -> false
            }
        }
    }

    private fun themeLabel(): String = when (prefs.themeStyle) {
        1 -> L.s(R.string.s_retro_bureau)
        2 -> "Flat Design"
        3 -> "Aqua"
        4 -> L.s(R.string.s_android_natif)
        5 -> "Cyberpunk"
        6 -> "NERV"
        7 -> L.s(R.string.s_theme_classic_nokia)
        else -> "Frutiger Aero"
    }

    private fun chooseTheme() {
        val labels = arrayOf("Frutiger Aero", L.s(R.string.s_retro_bureau), "Flat Design", "Aqua", L.s(R.string.s_android_natif), "Cyberpunk", "NERV", L.s(R.string.s_theme_classic_nokia))
        SymbianUi.alert(this)
            .setTitle(L.s(R.string.s_theme))
            .setSingleChoiceItems(labels, prefs.themeStyle) { dialog, which ->
                prefs.themeStyle = which
                // Un thème ne remplace jamais le fond choisi par
                // l'utilisateur : image personnalisée, couleur unie ou
                // fond système restent prioritaires quel que soit le
                // thème.
                dialog.dismiss()
                SymbianUi.refreshTheme(this, prefs)
                recreate()
            }
            .show()
    }

    private fun dayNightLabel(): String {
        val mode = when (prefs.dayNightMode) {
            DayNight.MODE_DAY -> L.s(R.string.daynight_day)
            DayNight.MODE_NIGHT -> L.s(R.string.daynight_night)
            else -> L.s(R.string.daynight_auto)
        }
        if (prefs.dayNightMode != DayNight.MODE_AUTO) return mode
        val effective = if (DayNight.isNight(prefs)) {
            L.s(R.string.daynight_night)
        } else {
            L.s(R.string.daynight_day)
        }
        return mode + " · " + effective
    }

    /** Mode jour/nuit : automatique, jour ou nuit, effet immédiat. */
    private fun chooseDayNight() {
        val labels = arrayOf(
            L.s(R.string.daynight_auto), L.s(R.string.daynight_day),
            L.s(R.string.daynight_night)
        )
        SymbianUi.alert(this)
            .setTitle(L.s(R.string.daynight_title))
            .setSingleChoiceItems(labels, prefs.dayNightMode) { dialog, which ->
                prefs.dayNightMode = which
                dialog.dismiss()
                intent.putExtra(EXTRA_SELECTED_POS, selectedPos)
                recreate()
            }
            .show()
    }

    /**
     * Heure de début de nuit ou de jour, par pas de 30 minutes,
     * liste navigable aux flèches. Effet immédiat : si l'heure
     * choisie fait basculer le mode automatique, l'écran se
     * reconstruit dans la nouvelle palette.
     */
    private fun chooseDayNightTime(night: Boolean) {
        val current = if (night) prefs.nightStartMinutes else prefs.dayStartMinutes
        val labels = (0 until 48).map { DayNight.format(it * 30) }.toTypedArray()
        SymbianUi.alert(this)
            .setTitle(
                L.s(
                    if (night) R.string.daynight_night_start
                    else R.string.daynight_day_start
                )
            )
            .setSingleChoiceItems(labels, (current / 30).coerceIn(0, 47)) { dialog, which ->
                if (night) prefs.nightStartMinutes = which * 30
                else prefs.dayStartMinutes = which * 30
                dialog.dismiss()
                intent.putExtra(EXTRA_SELECTED_POS, selectedPos)
                recreate()
            }
            .show()
    }

    private fun calendarLabel(): String = when (prefs.homeCalendar) {
        1 -> L.s(R.string.calendar_replace_shortcuts)
        2 -> L.s(R.string.calendar_replace_gauges)
        else -> L.s(R.string.calendar_off)
    }

    /** Calendrier accueil : désactivé, ou à la place d'une zone. */
    private fun chooseHomeCalendar() {
        val labels = arrayOf(
            L.s(R.string.calendar_off),
            L.s(R.string.calendar_replace_shortcuts),
            L.s(R.string.calendar_replace_gauges)
        )
        SymbianUi.alert(this)
            .setTitle(L.s(R.string.calendar_title))
            .setSingleChoiceItems(labels, prefs.homeCalendar) { dialog, which ->
                prefs.homeCalendar = which
                dialog.dismiss()
                rebuildItems()
            }
            .show()
    }

    private fun wallpaperModeLabel(): String = when (prefs.wallpaperMode) {
        "solid" -> L.s(R.string.s_couleur_unie)
        "image" -> L.s(R.string.s_image_de_la_galerie)
        "system" -> L.s(R.string.s_fond_du_systeme)
        else -> L.s(R.string.s_retro_du_theme)
    }

    private fun wallpaperFitLabel(): String = when (prefs.wallpaperFit) {
        "fit" -> L.s(R.string.s_ajuster)
        "center" -> L.s(R.string.s_centrer)
        else -> L.s(R.string.s_remplir)
    }

    private fun iconPackLabel(): String {
        if (prefs.iconPack.isEmpty()) return L.s(R.string.s_icones_originales)
        return try {
            packageManager.getApplicationLabel(
                packageManager.getApplicationInfo(prefs.iconPack, 0)
            ).toString()
        } catch (_: Exception) {
            prefs.iconPack
        }
    }

    private fun sizeLabel(size: Int): String = when (size) {
        0 -> L.s(R.string.s_petite); 2 -> L.s(R.string.s_grande); else -> L.s(R.string.s_normale)
    }

    private fun yesNo(value: Boolean): String = if (value) L.s(R.string.s_oui) else L.s(R.string.s_non)

    private fun chooseFrom(title: String, options: List<String>, onChoose: (String) -> Unit) {
        SymbianUi.alert(this)
            .setTitle(title)
            .setItems(options.toTypedArray()) { _, which -> onChoose(options[which]) }
            .show()
    }

    private fun chooseWallpaper() {
        chooseFrom(
            L.s(R.string.s_fond_d_ecran),
            listOf(
                L.s(R.string.s_retro_du_theme), L.s(R.string.s_couleur_unie_2),
                L.s(R.string.s_image_de_la_galerie_2), L.s(R.string.s_fond_du_systeme)
            )
        ) { choice ->
            when (choice) {
                L.s(R.string.s_retro_du_theme) -> {
                    prefs.wallpaperMode = "retro"; rebuildItems()
                }
                L.s(R.string.s_couleur_unie_2) -> chooseWallpaperColor()
                L.s(R.string.s_fond_du_systeme) -> chooseSystemWallpaper()
                else -> pickWallpaperImage()
            }
        }
    }

    private fun chooseWallpaperColor() {
        val colors = listOf(
            L.s(R.string.s_bleu_nokia) to 0xFF0B2A4A.toInt(),
            L.s(R.string.s_noir) to 0xFF000000.toInt(),
            L.s(R.string.s_gris_fonce) to 0xFF222222.toInt(),
            L.s(R.string.s_vert_symbian) to 0xFF14401F.toInt(),
            "Bordeaux" to 0xFF40101E.toInt(),
            "Violet" to 0xFF2A1440.toInt()
        )
        chooseFrom(L.s(R.string.s_couleur_du_fond), colors.map { it.first }) { name ->
            prefs.wallpaperColor = colors.first { it.first == name }.second
            prefs.wallpaperMode = "solid"
            rebuildItems()
        }
    }

    private fun chooseWallpaperFit() {
        chooseFrom(L.s(R.string.s_cadrage_du_fond), listOf(L.s(R.string.s_remplir), L.s(R.string.s_ajuster), L.s(R.string.s_centrer))) { choice ->
            prefs.wallpaperFit = when (choice) {
                L.s(R.string.s_ajuster) -> "fit"
                L.s(R.string.s_centrer) -> "center"
                else -> "fill"
            }
            rebuildItems()
        }
    }

    private fun pickWallpaperImage() {
        // Garder les réglages en vie pendant Datafolder/la galerie,
        // sinon onUserLeaveHint() les ferme et le résultat est perdu.
        leavingForInternalScreen = true
        if (!ImagePicker.hasPermission(this)) {
            // Datafolder ne transmet pas de droit de lecture avec son
            // résultat : sans cette permission, Android refuse l'image.
            ImagePicker.requestPermission(this)
            return
        }
        if (!ImagePicker.launch(this, REQUEST_WALLPAPER)) {
            leavingForInternalScreen = false
            Toast.makeText(this, L.s(R.string.s_aucune_galerie_disponible), Toast.LENGTH_SHORT).show()
        }
    }

    private fun chooseSystemWallpaper() {
        if (!ImagePicker.hasPermission(this)) {
            // Sans lecture des images, Android ne donne que le fond
            // système par défaut, pas celui choisi dans Datafolder.
            pendingSystemWallpaper = true
            leavingForInternalScreen = true
            ImagePicker.requestPermission(this)
            return
        }
        applySystemWallpaperMode()
    }

    private fun applySystemWallpaperMode() {
        if (SymbianUi.systemWallpaperDrawable(this) == null) {
            Toast.makeText(
                this, L.s(R.string.s_fond_systeme_illisible_fond_precedent_co),
                Toast.LENGTH_LONG
            ).show()
            return
        }
        prefs.wallpaperMode = "system"
        SymbianUi.invalidateWallpaperCache()
        rebuildItems()
        Toast.makeText(this, L.s(R.string.s_fond_du_systeme_applique), Toast.LENGTH_SHORT).show()
    }

    private fun chooseIconPack() {
        val packs = IconPackManager.discover(this)
        val labels = listOf(L.s(R.string.s_icones_originales)) + packs.map { it.label }
        // Choix par index : deux packs peuvent porter le même nom.
        SymbianUi.alert(this)
            .setTitle(L.s(R.string.s_pack_d_icones))
            .setItems(labels.toTypedArray()) { _, which ->
                prefs.iconPack = if (which == 0) "" else packs[which - 1].packageName
                AppRepository(this).clearIconCache()
                rebuildItems()
                // Diagnostic immédiat : un pack sans appfilter lisible ou
                // ne couvrant aucune application installée ne doit pas
                // échouer en silence.
                val message = if (which == 0) {
                    L.s(R.string.s_icones_originales)
                } else {
                    val installed = AppRepository(this).loadApps().map { it.component }
                    val d = IconPackManager.diagnose(
                        this, packs[which - 1].packageName, installed
                    )
                    when {
                        d.entries == 0 && !d.hasMasking ->
                            L.s(R.string.s_aucun_appfilter_lisible_format_non_suppo, labels[which])
                        d.coveredApps == 0 && !d.hasMasking ->
                            L.s(R.string.s_icones_aucune_de_vos, labels[which], d.entries) +
                                L.s(R.string.s_applications_couverte, d.totalApps)
                        d.hasMasking ->
                            L.s(R.string.s_str, labels[which], d.coveredApps, d.totalApps) +
                                L.s(R.string.s_applications_couvertes_masque_applique_a)
                        else ->
                            L.s(R.string.s_str, labels[which], d.coveredApps, d.totalApps) +
                                L.s(R.string.s_applications_couvertes)
                    }
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
            .show()
        if (packs.isEmpty()) {
            Toast.makeText(
                this, L.s(R.string.s_aucun_pack_d_icones_detecte_sur_l_appare), Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun chooseSoftkeyAction(left: Boolean) {
        val actions = listOf(
            L.s(R.string.app_label) to Prefs.ACTION_MENU,
            "Contacts" to Prefs.ACTION_CONTACTS,
            L.s(R.string.s_reglages) to Prefs.ACTION_SETTINGS,
            L.s(R.string.s_telephone) to Prefs.ACTION_PHONE,
            "Messages" to Prefs.ACTION_MESSAGES,
            L.s(R.string.photo_label) to Prefs.ACTION_CAMERA,
            L.s(R.string.s_musique) to Prefs.ACTION_MUSIC,
            "Notifications" to Prefs.ACTION_NOTIFICATIONS,
            L.s(R.string.s_application) to "choose_app"
        )
        chooseFrom(
            if (left) L.s(R.string.s_touche_gauche) else L.s(R.string.s_touche_droite),
            actions.map { it.first }
        ) { name ->
            val action = actions.first { it.first == name }.second
            if (action == "choose_app") {
                leavingForInternalScreen = true
                startActivity(
                    Intent(this, AppPickerActivity::class.java).putExtra(
                        AppPickerActivity.EXTRA_MODE,
                        if (left) AppPickerActivity.MODE_SOFTKEY_LEFT
                        else AppPickerActivity.MODE_SOFTKEY_RIGHT
                    )
                )
            } else {
                if (left) prefs.leftAction = action else prefs.rightAction = action
                rebuildItems()
            }
        }
    }

    private fun softKeyCodesLabel(): String {
        fun code(keyCode: Int, scanCode: Int): String = when {
            keyCode != 0 && keyCode != KeyEvent.KEYCODE_UNKNOWN ->
                if (scanCode != 0) "$keyCode/scan $scanCode" else keyCode.toString()
            scanCode != 0 -> "scan $scanCode"
            else -> "auto"
        }
        val left = code(prefs.leftKeyCode, prefs.leftScanCode)
        val right = code(prefs.rightKeyCode, prefs.rightScanCode)
        return if (left == "auto" && right == "auto") "Auto" else "$left / $right"
    }

    private fun chooseSoftKeyCodes() {
        chooseFrom(
            L.s(R.string.s_codes_des_touches_programmables),
            listOf(L.s(R.string.s_apprendre_les_touches_2), L.s(R.string.s_reinitialiser_auto))
        ) { choice ->
            if (choice.startsWith(L.s(R.string.s_apprendre))) {
                learnSoftKeys()
            } else {
                prefs.clearLearnedSoftKeys()
                rebuildItems()
                Toast.makeText(
                    this, L.s(R.string.s_codes_reinitialises_soft_left_right_et_f),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    /**
     * Apprentissage des touches programmables sur l'appareil réel : leurs
     * codes varient selon les modèles de Keitai, on les capture donc ici
     * plutôt que de les deviner. OK central annule à tout moment.
     */
    private fun learnSoftKeys() {
        var step = 0 // 0 = touche gauche, 1 = touche droite
        var leftKeyCode = 0
        var leftScanCode = 0
        val dialog = SymbianUi.alert(this)
            .setTitle(L.s(R.string.s_apprendre_les_touches))
            .setMessage(
                L.s(R.string.s_appuyez_sur_la_touche_programmable_gauch) +
                    L.s(R.string.s_ok_central_pour_annuler)
            )
            .setCancelable(false)
            .create()
        dialog.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) {
                return@setOnKeyListener true
            }
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    dialog.dismiss()
                    Toast.makeText(this, L.s(R.string.s_apprentissage_annule), Toast.LENGTH_SHORT).show()
                }
                in Prefs.DANGEROUS_KEYS,
                in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                    // Flèches, volume et chiffres ne sont pas des touches
                    // programmables : on attend la vraie touche.
                }
                else -> {
                    if (step == 0) {
                        leftKeyCode = keyCode
                        leftScanCode = event.scanCode
                        step = 1
                        dialog.setMessage(
                            L.s(R.string.s_touche_gauche_n_n, keyLabel(keyCode, event.scanCode)) +
                                L.s(R.string.s_appuyez_maintenant_sur_la_touche_program) +
                                L.s(R.string.s_ok_central_pour_annuler)
                        )
                    } else if (keyCode == leftKeyCode && event.scanCode == leftScanCode) {
                        dialog.setMessage(
                            L.s(R.string.s_c_est_le_meme_code_que_la_touche_gauche) +
                                "(${keyLabel(keyCode, event.scanCode)}).\n\n" +
                                L.s(R.string.s_appuyez_sur_la_touche_programmable_droit) +
                                L.s(R.string.s_ou_ok_central_pour_annuler)
                        )
                    } else {
                        prefs.leftKeyCode = leftKeyCode
                        prefs.leftScanCode = leftScanCode
                        prefs.rightKeyCode = keyCode
                        prefs.rightScanCode = event.scanCode
                        dialog.dismiss()
                        rebuildItems()
                        Toast.makeText(
                            this,
                            L.s(R.string.s_touches_apprises_gauche) +
                                L.s(R.string.s_droite, keyLabel(leftKeyCode, leftScanCode)) +
                                keyLabel(keyCode, event.scanCode),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
            true
        }
        dialog.show()
    }

    private fun keyLabel(keyCode: Int, scanCode: Int): String =
        if (keyCode != 0 && keyCode != KeyEvent.KEYCODE_UNKNOWN) {
            if (scanCode != 0) {
                "${KeyEvent.keyCodeToString(keyCode)} ($keyCode, scan $scanCode)"
            } else {
                "${KeyEvent.keyCodeToString(keyCode)} ($keyCode)"
            }
        } else {
            L.s(R.string.s_code_inconnu_scan, scanCode)
        }

    private fun requestHomeRole() {
        // RoleManager (API 29+) isolé dans HomeRole ; avant, écran
        // système « Accueil ». leavingForInternalScreen évite que
        // onUserLeaveHint() ferme les réglages sous l'écran système.
        HomeRole.request(this) { leavingForInternalScreen = true }
    }

    private fun showHelp() {
        SymbianUi.alert(this)
            .setTitle(L.s(R.string.s_touches_physiques))
            .setMessage(L.s(R.string.help_text))
            .setPositiveButton("OK", null)
            .show()
    }

    private fun appVersion(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    /**
     * Autorisation du type de réseau : sans elle, Android renvoie un
     * type inconnu et le signe 4G/3G ne peut pas s'afficher à côté de
     * l'opérateur. Entrée manuelle au clavier, jamais de relance en
     * boucle depuis l'accueil.
     */
    private fun requestPhonePermission() {
        if (NetworkStatus.hasPhonePermission(this)) {
            showAbout()
            return
        }
        // Avant Android 6, déjà accordée à l'installation : le
        // hasPhonePermission() ci-dessus a déjà répondu oui.
        Compat.requestPermission(
            this, android.Manifest.permission.READ_PHONE_STATE, REQUEST_PHONE
        )
    }

    /**
     * Export des réglages vers un fichier JSON choisi par
     * l'utilisateur. Indispensable avant le passage de la clé de
     * test à la clé publique, qui impose une réinstallation.
     */
    private fun launchSettingsExport() {
        leavingForInternalScreen = true
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, SettingsBackup.FILE_NAME)
            addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        }
        try {
            startActivityForResult(intent, REQUEST_EXPORT_SETTINGS)
        } catch (_: Exception) {
            leavingForInternalScreen = false
            Toast.makeText(
                this, L.s(R.string.backup_picker_unavailable),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun launchSettingsImport() {
        leavingForInternalScreen = true
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf("application/json", "text/plain", "application/octet-stream")
            )
            addFlags(
                Intent.FLAG_ACTIVITY_NO_USER_ACTION or
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        try {
            startActivityForResult(intent, REQUEST_IMPORT_SETTINGS)
        } catch (_: Exception) {
            leavingForInternalScreen = false
            Toast.makeText(
                this, L.s(R.string.backup_picker_unavailable),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun exportSettingsTo(uri: Uri) {
        Thread {
            val error = try {
                val output = contentResolver.openOutputStream(uri, "wt")
                    ?: throw java.io.IOException("cannot open file")
                output.use { SettingsBackup.export(this, it) }
                null
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                Toast.makeText(
                    this,
                    if (error == null) {
                        L.s(R.string.backup_export_done)
                    } else {
                        L.s(R.string.backup_export_failed, error)
                    },
                    Toast.LENGTH_LONG
                ).show()
            }
        }.start()
    }

    private fun readSettingsFrom(uri: Uri) {
        Thread {
            val result = try {
                val input = contentResolver.openInputStream(uri)
                    ?: throw java.io.IOException("cannot open file")
                Result.success(input.use { SettingsBackup.read(it) })
            } catch (e: Exception) {
                Result.failure(e)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.fold(
                    onSuccess = { backup -> confirmSettingsImport(backup) },
                    onFailure = { e ->
                        Toast.makeText(
                            this,
                            L.s(
                                R.string.backup_import_failed,
                                e.message ?: e.javaClass.simpleName
                            ),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                )
            }
        }.start()
    }

    private fun confirmSettingsImport(backup: SettingsBackup.Backup) {
        val dialog = SymbianUi.alert(this)
            .setTitle(L.s(R.string.backup_import_confirm_title))
            .setMessage(
                L.s(
                    R.string.backup_import_confirm_message,
                    backup.preferenceCount, backup.fileCount
                )
            )
            .setPositiveButton(L.s(R.string.backup_import_replace)) { _, _ ->
                applySettingsImport(backup)
            }
            .setNegativeButton(L.s(R.string.s_annuler), null)
            .show()
        // Remplacement destructif : Annuler focalisé d'emblée,
        // jamais le bouton de confirmation sur une touche réflexe.
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.requestFocus()
    }

    private fun applySettingsImport(backup: SettingsBackup.Backup) {
        Thread {
            val error = try {
                SettingsBackup.apply(this, backup)
                null
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (error != null) {
                    Toast.makeText(
                        this,
                        L.s(R.string.backup_import_failed, error),
                        Toast.LENGTH_LONG
                    ).show()
                    return@runOnUiThread
                }
                SymbianUi.invalidateWallpaperCache()
                SymbianUi.refreshTheme(this, prefs)
                Toast.makeText(
                    this, L.s(R.string.backup_import_done),
                    Toast.LENGTH_LONG
                ).show()
                intent.putExtra(EXTRA_SELECTED_POS, selectedPos)
                recreate()
            }
        }.start()
    }

    private fun showAbout() {
        SymbianUi.alert(this)
            .setTitle("S60 Launcher " + appVersion())
            .setMessage(
                L.s(R.string.s_launcher_android_natif_inspire_des_nokia) +
                    L.s(R.string.s_pense_pour_les_keitai_a_clavier_physique) +
                    Compat.deviceDiagnostic() + "\n" +
                    L.s(R.string.s_ram_utilisee_par_le_launcher) + ramUsageMb() + L.s(R.string.s_mo_n) +
                    L.s(R.string.s_cpu_moyen_du_launcher_depuis_son_demarra) +
                    processCpuPercent() + L.s(R.string.s_d_un_cur_n) +
                    L.s(R.string.s_jauge_cpu) + cpuGaugeLabel() +
                    L.s(R.string.s_nsource_cpu) + SystemStats.cpuSource +
                    L.s(R.string.s_nmeteo) +
                    fr.brice.s60launcher.weather.Weather.lastError
                        .ifEmpty { L.s(R.string.s_aucune_erreur_recente) } +
                    L.s(R.string.s_npartage_de_connexion) +
                    prefs.hotspotRouteDiagnostic.ifEmpty {
                        L.s(R.string.s_bouton_partage_pas_encore_utilise)
                    } +
                    "\n\n" + NetworkStatus.diagnostic(this)
            )
            .setPositiveButton("OK", null)
            .show()
    }

    /** Dernière mesure de la jauge CPU, pour le diagnostic. */
    private fun cpuGaugeLabel(): String {
        val percent = SystemStats.cpuPercent()
        return if (percent >= 0) "$percent %" else "indisponible"
    }

    /** Temps CPU du processus rapporté à son temps de vie (1 cœur = 100 %). */
    private fun processCpuPercent(): Long = try {
        val stat = java.io.File("/proc/self/stat").readText()
        val fields = stat.substringAfterLast(')').trim().split(' ')
        // Après le nom entre parenthèses : utime = champ 14, stime = 15,
        // soit indices 11 et 12 dans la partie restante. Unité : 1/100 s.
        val cpuMs = (fields[11].toLong() + fields[12].toLong()) * 10L
        // getStartElapsedRealtime() date de l'API 24 : avant, champ
        // starttime de /proc/self/stat (champ 22, en 1/100 s depuis
        // le démarrage, soit l'indice 19 de la partie restante).
        val startMs = if (android.os.Build.VERSION.SDK_INT >= 24) {
            android.os.Process.getStartElapsedRealtime()
        } else {
            fields.getOrNull(19)?.toLongOrNull()?.times(10L) ?: -1L
        }
        val lifeMs = if (startMs >= 0) {
            android.os.SystemClock.elapsedRealtime() - startMs
        } else {
            -1L
        }
        if (lifeMs > 0) cpuMs * 100 / lifeMs else -1L
    } catch (_: Exception) {
        -1L
    }

    private fun ramUsageMb(): Long = try {
        val info = android.os.Debug.MemoryInfo()
        android.os.Debug.getMemoryInfo(info)
        (info.totalPss / 1024).toLong()
    } catch (_: Exception) {
        -1L
    }

    private fun showLicenses() {
        val text = android.widget.TextView(this).apply {
            text = L.s(R.string.licenses_text)
            textSize = 13f
            setTextColor(SymbianUi.TEXT)
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        val scroll = android.widget.ScrollView(this).apply { addView(text) }
        SymbianUi.alert(this)
            .setTitle(L.s(R.string.s_licences_open_source))
            .setView(scroll)
            .setPositiveButton("OK", null)
            .show()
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
        if (requestCode == REQUEST_PHONE) {
            prefs.phonePermissionAsked = true
            val granted = grantResults.firstOrNull() ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            Toast.makeText(
                this,
                if (granted) {
                    L.s(R.string.s_type_de_reseau_autorise_le_4g_3g_s_affic) +
                        L.s(R.string.s_a_cote_de_l_operateur)
                } else {
                    L.s(R.string.s_refuse_pas_de_signe_4g_3g_sans_cette_aut)
                },
                Toast.LENGTH_LONG
            ).show()
            rebuildItems()
        }
        if (requestCode == REQUEST_LOCATION) {
            if (grantResults.firstOrNull() ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                useCurrentPosition()
            } else {
                Toast.makeText(
                    this, L.s(R.string.s_position_refusee_choisissez_une_ville),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
        if (requestCode == ImagePicker.PERMISSION_REQUEST) {
            if (grantResults.firstOrNull() ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                if (pendingSystemWallpaper) {
                    pendingSystemWallpaper = false
                    applySystemWallpaperMode()
                } else {
                    pickWallpaperImage()
                }
            } else {
                pendingSystemWallpaper = false
                Toast.makeText(
                    this,
                    L.s(R.string.s_permission_refusee_impossible_de_lire_l),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    @Deprecated("startActivityForResult reste le plus simple sans AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_EXPORT_SETTINGS) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) {
                exportSettingsTo(uri)
            }
            return
        }
        if (requestCode == REQUEST_IMPORT_SETTINGS) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) {
                readSettingsFrom(uri)
            }
            return
        }
        if (requestCode == REQUEST_WALLPAPER) {
            // Certaines galeries Keitai renvoient l'URI avec un code
            // différent de RESULT_OK : si une image est bien présente,
            // on l'importe. Une annulation sans image reste silencieuse.
            val uri = ImageImport.extractUri(data)
            if (uri == null) {
                if (resultCode == RESULT_OK) {
                    Toast.makeText(
                        this, L.s(R.string.s_aucune_image_recue_de_la_galerie), Toast.LENGTH_LONG
                    ).show()
                }
                return
            }
            val file = SymbianUi.wallpaperFile(this)
            val error = ImageImport.copyToFile(this, uri, file, MAX_WALLPAPER_BYTES)
            if (error != null) {
                Toast.makeText(
                    this, L.s(R.string.s_impossible_de_lire_l_image, error), Toast.LENGTH_LONG
                ).show()
                return
            }
            if (SymbianUi.decodeSampled(file, 960) == null) {
                Toast.makeText(
                    this, L.s(R.string.s_image_illisible_fond_precedent_conserve),
                    Toast.LENGTH_LONG
                ).show()
                return
            }
            prefs.wallpaperMode = "image"
            SymbianUi.invalidateWallpaperCache()
            SymbianUi.refreshTheme(this, prefs)
            rebuildItems()
            Toast.makeText(this, L.s(R.string.s_fond_d_ecran_applique), Toast.LENGTH_SHORT).show()
            SymbianUi.alert(this)
                .setTitle(L.s(R.string.s_fond_d_ecran))
                .setMessage(L.s(R.string.s_appliquer_aussi_cette_image_comme_fond_d))
                .setPositiveButton(L.s(R.string.s_oui)) { _, _ -> applySystemWallpaper() }
                .setNegativeButton(L.s(R.string.s_non), null)
                .show()
        }
    }

    private fun applySystemWallpaper() {
        try {
            val bmp = SymbianUi.decodeSampled(SymbianUi.wallpaperFile(this), 1080)
            if (bmp != null) {
                WallpaperManager.getInstance(this).setBitmap(bmp)
                Toast.makeText(this, L.s(R.string.s_fond_systeme_mis_a_jour), Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, L.s(R.string.s_echec_de_la_mise_a_jour_du_fond_systeme), Toast.LENGTH_SHORT).show()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        Keys.record(event)
        Keys.canonical(event)?.let { return dispatchKeyEvent(it) }
        // Touche maintenue : ne pas invoquer l'action en rafale
        // (bascules qui s'annulent, dialogues empilés). Flèches libres.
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
                    items.getOrNull(selectedPos)?.action?.invoke(); return true
                }
                prefs.isRightSoftKey(event) -> {
                    finish(); return true
                }
            }
        }
        if (event.action == KeyEvent.ACTION_DOWN && items.size > 0 &&
            (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_UP)
        ) {
            selectedPos = (selectedPos +
                if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1)
                .coerceIn(0, items.size - 1)
            list.setSelection(selectedPos)
            highlight()
            list.post { highlight() }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private inner class SettingsAdapter : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Item = items[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val item = items[position]
            val row = (convertView as? LinearLayout) ?: LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(12), dp(10), dp(12))
                // Titre prioritaire, valeur bornée en proportion :
                // une valeur longue (fabricant + modèle,
                // « Technologies et attributions ») écrasait le
                // titre en colonne étroite, éclaté sur plusieurs
                // lignes et rogné haut/bas selon le thème.
                addView(SymbianUi.text(this@SettingsActivity, "", 15f).apply {
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1.55f)
                    maxLines = 2
                })
                addView(
                    SymbianUi.text(this@SettingsActivity, "", 13f, SymbianUi.TEXT_DIM, gravity = Gravity.END)
                        .apply {
                            maxLines = 2
                            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                                .apply { leftMargin = dp(8) }
                        }
                )
            }
            (row.getChildAt(0) as TextView).text = item.title
            (row.getChildAt(1) as TextView).text = item.value
            SymbianUi.highlightRow(row, position == selectedPos)
            return row
        }
    }

    private fun dp(value: Int): Int = SymbianUi.dp(this, value)

    companion object {
        private const val REQUEST_WALLPAPER = 41
        private const val REQUEST_PHONE = 45
        private const val REQUEST_LOCATION = 44
        private const val MAX_WALLPAPER_BYTES = 32L * 1024 * 1024
        private const val REQUEST_HOME_ROLE = 43
        private const val REQUEST_EXPORT_SETTINGS = 46
        private const val REQUEST_IMPORT_SETTINGS = 47
        private const val EXTRA_SELECTED_POS = "selectedPos"
    }
}


