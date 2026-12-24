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
import android.widget.TextView
import android.widget.Toast
import fr.brice.s60launcher.apps.ActionExecutor
import fr.brice.s60launcher.apps.AppRepository
import fr.brice.s60launcher.apps.IconPackManager
import fr.brice.s60launcher.music.MusicController
import fr.brice.s60launcher.prefs.Prefs

/** Réglages du launcher, entièrement navigables aux flèches et à la touche OK. */
class SettingsActivity : Activity() {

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
        if (appliedTheme != SymbianUi.currentThemeBase() || appliedStyle != SymbianUi.style) {
            recreate()
            return
        }
        rebuildItems()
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
            setPadding(dp(8), dp(7), dp(8), dp(7))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        titleBar.addView(SymbianUi.text(this, "Réglages S60", 16f, bold = true))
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
            setPadding(dp(8), dp(7), dp(8), dp(7))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val select = SymbianUi.text(this, "Choisir", 14f, bold = true)
        val hint = SymbianUi.text(this, "OK", 12f, SymbianUi.TEXT_DIM, gravity = Gravity.CENTER)
        val back = SymbianUi.text(this, "Retour", 14f, bold = true, gravity = Gravity.END)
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
            Item("Thème", themeLabel()) { chooseTheme() },
            Item("Fond d'écran", wallpaperModeLabel()) { chooseWallpaper() },
            Item("Fond depuis la galerie", "Choisir une image…") { pickWallpaperImage() },
            Item("Cadrage du fond", wallpaperFitLabel()) { chooseWallpaperFit() },
            Item("Pack d'icônes", iconPackLabel()) { chooseIconPack() },
            Item("Touche programmable gauche", ActionExecutor.label(this, prefs.leftAction)) {
                chooseSoftkeyAction(left = true)
            },
            Item("Touche programmable droite", ActionExecutor.label(this, prefs.rightAction)) {
                chooseSoftkeyAction(left = false)
            },
            Item("Codes des touches programmables", softKeyCodesLabel()) {
                chooseSoftKeyCodes()
            },
            Item("Applications favorites", "${prefs.favorites().size} / 5") {
                leavingForInternalScreen = true
                startActivity(
                    Intent(this, AppPickerActivity::class.java)
                        .putExtra(AppPickerActivity.EXTRA_MODE, AppPickerActivity.MODE_FAVORITES)
                )
            },
            Item("Colonnes du menu", prefs.columns.toString()) {
                chooseFrom("Colonnes du menu", listOf("3", "4", "5")) {
                    prefs.columns = it.toInt(); rebuildItems()
                }
            },
            Item("Taille des icônes", sizeLabel(prefs.iconSize)) {
                chooseFrom("Taille des icônes", listOf("Petite", "Normale", "Grande")) {
                    prefs.iconSize = listOf("Petite", "Normale", "Grande").indexOf(it); rebuildItems()
                }
            },
            Item("Taille des textes", sizeLabel(prefs.textSize)) {
                chooseFrom("Taille des textes", listOf("Petite", "Normale", "Grande")) {
                    prefs.textSize = listOf("Petite", "Normale", "Grande").indexOf(it); rebuildItems()
                }
            },
            Item("Format de l'heure", if (prefs.clock24) "24 h" else "12 h") {
                chooseFrom("Format de l'heure", listOf("24 h", "12 h")) {
                    prefs.clock24 = it == "24 h"; rebuildItems()
                }
            },
            Item("Boutons de raccourcis", toggleShortcutsLabel()) {
                chooseToggleShortcuts()
            },
            Item(
                "Position jauges et raccourcis",
                if (prefs.togglesAboveMusic) "Au-dessus de la musique"
                else "Sous les favoris"
            ) {
                chooseFrom(
                    "Position jauges et raccourcis",
                    listOf("Sous les favoris", "Au-dessus de la musique")
                ) {
                    prefs.togglesAboveMusic = it == "Au-dessus de la musique"
                    rebuildItems()
                }
            },
            Item("Afficher la météo", yesNo(prefs.showWeather)) {
                prefs.showWeather = !prefs.showWeather; rebuildItems()
            },
            Item(
                "Ville météo (Open-Meteo)",
                prefs.weatherCity.ifEmpty { "Choisir…" }
            ) { chooseWeatherCity() },
            Item("Afficher la date", yesNo(prefs.showDate)) {
                prefs.showDate = !prefs.showDate; rebuildItems()
            },
            Item("Mascotte chat", yesNo(prefs.showMascot)) {
                prefs.showMascot = !prefs.showMascot; rebuildItems()
            },
            Item("Afficher la musique", yesNo(prefs.showMusic)) {
                prefs.showMusic = !prefs.showMusic; rebuildItems()
            },
            Item("Indicateurs RAM / CPU / stockage", yesNo(prefs.showGauges)) {
                prefs.showGauges = !prefs.showGauges; rebuildItems()
            },
            Item("Raccourcis numériques 1-9", yesNo(prefs.numericShortcuts)) {
                prefs.numericShortcuts = !prefs.numericShortcuts; rebuildItems()
            },
            Item(
                "Accès musique et notifications",
                if (musicAccess) "Autorisé" else "À autoriser"
            ) {
                try {
                    startActivity(Compat.notificationListenerSettingsIntent())
                } catch (_: Exception) {
                    Toast.makeText(this, "Réglages introuvables", Toast.LENGTH_SHORT).show()
                }
            },
            Item(
                "Type de réseau (4G/3G)",
                if (NetworkStatus.hasPhonePermission(this)) {
                    "Autorisé"
                } else {
                    "À autoriser"
                }
            ) { requestPhonePermission() },
            Item("Launcher par défaut", "Définir…") { requestHomeRole() },
            Item("Aide : touches physiques", "") { showHelp() },
            Item("À propos", "S60 Launcher " + appVersion()) { showAbout() },
            Item("Licences open source", "Technologies et attributions") { showLicenses() }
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
        return if (!prefs.showToggles || chosen.isEmpty()) "Masqués"
        else chosen.joinToString(", ") { Prefs.toggleLabel(it) }
    }

    /**
     * Choix des boutons de raccourcis de l'accueil, cases à cocher
     * navigables aux flèches et OK. Cinq maximum pour tenir sur la
     * largeur du Keitai ; tout décocher masque la rangée.
     */
    private fun chooseToggleShortcuts() {
        val catalog = Prefs.TOGGLE_CATALOG
        val labels = catalog.map { it.second }.toTypedArray()
        val checked = catalog.map { it.first in prefs.toggleShortcuts() }
            .toBooleanArray()
        var dialog: AlertDialog? = null
        dialog = SymbianUi.alert(this)
            .setTitle("Boutons de raccourcis (${Prefs.MAX_TOGGLES} max)")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
                if (isChecked && checked.count { it } > Prefs.MAX_TOGGLES) {
                    checked[which] = false
                    dialog?.listView?.setItemChecked(which, false)
                    Toast.makeText(
                        this,
                        "${Prefs.MAX_TOGGLES} boutons maximum, décochez-en un d'abord",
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
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun chooseWeatherCity() {
        val input = android.widget.EditText(this).apply {
            hint = "Nom de la ville"
            setSingleLine(true)
            setText(prefs.weatherCity)
            setSelection(text.length)
        }
        SymbianUi.alert(this)
            .setTitle("Ville météo")
            .setMessage("Météo fournie par Open-Meteo, source libre sans compte.")
            .setView(input)
            .setPositiveButton("Rechercher") { _, _ ->
                val query = input.text.toString().trim().take(80)
                if (query.isNotEmpty()) searchWeatherCity(query)
            }
            .setNeutralButton("Ma position") { _, _ -> useCurrentPosition() }
            .setNegativeButton("Annuler", null)
            .show()
        input.requestFocus()
    }

    private fun searchWeatherCity(query: String) {
        Toast.makeText(this, "Recherche de $query…", Toast.LENGTH_SHORT).show()
        Thread {
            val results = fr.brice.s60launcher.weather.Weather.searchCity(this@SettingsActivity, query)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (results.isEmpty()) {
                    Toast.makeText(
                        this, "Ville introuvable ou pas de connexion",
                        Toast.LENGTH_LONG
                    ).show()
                    return@runOnUiThread
                }
                val labels = results.map {
                    if (it.detail.isEmpty()) it.name else "${it.name} (${it.detail})"
                }
                SymbianUi.alert(this)
                    .setTitle("Choisir la ville")
                    .setItems(labels.toTypedArray()) { _, which ->
                        val city = results[which]
                        prefs.weatherCity = city.name
                        prefs.weatherLatitude = city.latitude
                        prefs.weatherLongitude = city.longitude
                        prefs.weatherUpdatedAt = 0L
                        prefs.showWeather = true
                        rebuildItems()
                        Toast.makeText(
                            this, "Météo : ${city.name}", Toast.LENGTH_SHORT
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
                    "Position introuvable, choisissez une ville",
                    Toast.LENGTH_LONG
                ).show()
                return
            }
            prefs.weatherCity = "Ma position"
            // Arrondi à ~1 km dès le stockage : la météo n'a pas
            // besoin de la position exacte.
            prefs.weatherLatitude =
                kotlin.math.round(location.latitude * 100) / 100.0
            prefs.weatherLongitude =
                kotlin.math.round(location.longitude * 100) / 100.0
            prefs.weatherUpdatedAt = 0L
            prefs.showWeather = true
            rebuildItems()
        } catch (_: Exception) {
            Toast.makeText(this, "Position introuvable", Toast.LENGTH_LONG).show()
        }
    }

    private fun themeLabel(): String = when (prefs.themeStyle) {
        1 -> "Rétro Bureau"
        2 -> "Flat Design"
        3 -> "Aqua"
        4 -> "Android natif"
        else -> "Frutiger Aero"
    }

    private fun chooseTheme() {
        val labels = arrayOf("Frutiger Aero", "Rétro Bureau", "Flat Design", "Aqua", "Android natif")
        SymbianUi.alert(this)
            .setTitle("Thème")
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

    private fun wallpaperModeLabel(): String = when (prefs.wallpaperMode) {
        "solid" -> "Couleur unie"
        "image" -> "Image de la galerie"
        "system" -> "Fond du système"
        else -> "Rétro du thème"
    }

    private fun wallpaperFitLabel(): String = when (prefs.wallpaperFit) {
        "fit" -> "Ajuster"
        "center" -> "Centrer"
        else -> "Remplir"
    }

    private fun iconPackLabel(): String {
        if (prefs.iconPack.isEmpty()) return "Icônes originales"
        return try {
            packageManager.getApplicationLabel(
                packageManager.getApplicationInfo(prefs.iconPack, 0)
            ).toString()
        } catch (_: Exception) {
            prefs.iconPack
        }
    }

    private fun sizeLabel(size: Int): String = when (size) {
        0 -> "Petite"; 2 -> "Grande"; else -> "Normale"
    }

    private fun yesNo(value: Boolean): String = if (value) "Oui" else "Non"

    private fun chooseFrom(title: String, options: List<String>, onChoose: (String) -> Unit) {
        SymbianUi.alert(this)
            .setTitle(title)
            .setItems(options.toTypedArray()) { _, which -> onChoose(options[which]) }
            .show()
    }

    private fun chooseWallpaper() {
        chooseFrom(
            "Fond d'écran",
            listOf(
                "Rétro du thème", "Couleur unie…",
                "Image de la galerie…", "Fond du système"
            )
        ) { choice ->
            when (choice) {
                "Rétro du thème" -> {
                    prefs.wallpaperMode = "retro"; rebuildItems()
                }
                "Couleur unie…" -> chooseWallpaperColor()
                "Fond du système" -> chooseSystemWallpaper()
                else -> pickWallpaperImage()
            }
        }
    }

    private fun chooseWallpaperColor() {
        val colors = listOf(
            "Bleu Nokia" to 0xFF0B2A4A.toInt(),
            "Noir" to 0xFF000000.toInt(),
            "Gris foncé" to 0xFF222222.toInt(),
            "Vert Symbian" to 0xFF14401F.toInt(),
            "Bordeaux" to 0xFF40101E.toInt(),
            "Violet" to 0xFF2A1440.toInt()
        )
        chooseFrom("Couleur du fond", colors.map { it.first }) { name ->
            prefs.wallpaperColor = colors.first { it.first == name }.second
            prefs.wallpaperMode = "solid"
            rebuildItems()
        }
    }

    private fun chooseWallpaperFit() {
        chooseFrom("Cadrage du fond", listOf("Remplir", "Ajuster", "Centrer")) { choice ->
            prefs.wallpaperFit = when (choice) {
                "Ajuster" -> "fit"
                "Centrer" -> "center"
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
            Toast.makeText(this, "Aucune galerie disponible", Toast.LENGTH_SHORT).show()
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
                this, "Fond système illisible, fond précédent conservé",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        prefs.wallpaperMode = "system"
        SymbianUi.invalidateWallpaperCache()
        rebuildItems()
        Toast.makeText(this, "Fond du système appliqué", Toast.LENGTH_SHORT).show()
    }

    private fun chooseIconPack() {
        val packs = IconPackManager.discover(this)
        val labels = listOf("Icônes originales") + packs.map { it.label }
        // Choix par index : deux packs peuvent porter le même nom.
        SymbianUi.alert(this)
            .setTitle("Pack d'icônes")
            .setItems(labels.toTypedArray()) { _, which ->
                prefs.iconPack = if (which == 0) "" else packs[which - 1].packageName
                AppRepository(this).clearIconCache()
                rebuildItems()
                // Diagnostic immédiat : un pack sans appfilter lisible ou
                // ne couvrant aucune application installée ne doit pas
                // échouer en silence.
                val message = if (which == 0) {
                    "Icônes originales"
                } else {
                    val installed = AppRepository(this).loadApps().map { it.component }
                    val d = IconPackManager.diagnose(
                        this, packs[which - 1].packageName, installed
                    )
                    when {
                        d.entries == 0 && !d.hasMasking ->
                            "${labels[which]} : aucun appfilter lisible, format non supporté"
                        d.coveredApps == 0 && !d.hasMasking ->
                            "${labels[which]} : ${d.entries} icônes, aucune de vos " +
                                "${d.totalApps} applications couverte"
                        d.hasMasking ->
                            "${labels[which]} : ${d.coveredApps}/${d.totalApps} " +
                                "applications couvertes, masque appliqué aux autres"
                        else ->
                            "${labels[which]} : ${d.coveredApps}/${d.totalApps} " +
                                "applications couvertes"
                    }
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
            .show()
        if (packs.isEmpty()) {
            Toast.makeText(
                this, "Aucun pack d'icônes détecté sur l'appareil", Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun chooseSoftkeyAction(left: Boolean) {
        val actions = listOf(
            "App" to Prefs.ACTION_MENU,
            "Contacts" to Prefs.ACTION_CONTACTS,
            "Réglages" to Prefs.ACTION_SETTINGS,
            "Téléphone" to Prefs.ACTION_PHONE,
            "Messages" to Prefs.ACTION_MESSAGES,
            "Photo" to Prefs.ACTION_CAMERA,
            "Musique" to Prefs.ACTION_MUSIC,
            "Notifications" to Prefs.ACTION_NOTIFICATIONS,
            "Application…" to "choose_app"
        )
        chooseFrom(
            if (left) "Touche gauche" else "Touche droite",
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
            "Codes des touches programmables",
            listOf("Apprendre les touches…", "Réinitialiser (auto)")
        ) { choice ->
            if (choice.startsWith("Apprendre")) {
                learnSoftKeys()
            } else {
                prefs.clearLearnedSoftKeys()
                rebuildItems()
                Toast.makeText(
                    this, "Codes réinitialisés : SOFT_LEFT/RIGHT et F1/F2",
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
            .setTitle("Apprendre les touches")
            .setMessage(
                "Appuyez sur la touche programmable GAUCHE.\n\n" +
                    "OK central pour annuler."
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
                    Toast.makeText(this, "Apprentissage annulé", Toast.LENGTH_SHORT).show()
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
                            "Touche gauche : ${keyLabel(keyCode, event.scanCode)}\n\n" +
                                "Appuyez maintenant sur la touche programmable DROITE.\n\n" +
                                "OK central pour annuler."
                        )
                    } else if (keyCode == leftKeyCode && event.scanCode == leftScanCode) {
                        dialog.setMessage(
                            "C'est le même code que la touche gauche " +
                                "(${keyLabel(keyCode, event.scanCode)}).\n\n" +
                                "Appuyez sur la touche programmable DROITE, " +
                                "ou OK central pour annuler."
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
                            "Touches apprises : gauche " +
                                "${keyLabel(leftKeyCode, leftScanCode)}, droite " +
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
            "code inconnu, scan $scanCode"
        }

    private fun requestHomeRole() {
        // RoleManager (API 29+) isolé dans HomeRole ; avant, écran
        // système « Accueil ». leavingForInternalScreen évite que
        // onUserLeaveHint() ferme les réglages sous l'écran système.
        HomeRole.request(this) { leavingForInternalScreen = true }
    }

    private fun showHelp() {
        SymbianUi.alert(this)
            .setTitle("Touches physiques")
            .setMessage(
                """
                Accueil
                • Flèches gauche/droite : favoris
                • Flèche bas : panneau musical, puis gauche/droite = piste précédente/suivante, OK = lecture/pause
                • Touches programmables (ou F1/F2) : actions configurées
                • Touche Menu : App
                • 1 à 5 : lancer un favori

                App
                • Flèches : naviguer, OK : ouvrir
                • OK maintenu ou touche Menu : options (favoris, dossiers, ordre, icône)
                • 1 à 9 : lancer directement
                • Retour : écran précédent
                """.trimIndent()
            )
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

    private fun showAbout() {
        SymbianUi.alert(this)
            .setTitle("S60 Launcher " + appVersion())
            .setMessage(
                "Launcher Android natif inspiré des Nokia N95/N70 sous Symbian S60, " +
                    "pensé pour les Keitai à clavier physique, Android 5.0 et plus, sans écran tactile.\n\n" +
                    Compat.deviceDiagnostic() + "\n" +
                    "RAM utilisée par le launcher : " + ramUsageMb() + " Mo\n" +
                    "CPU moyen du launcher depuis son démarrage : " +
                    processCpuPercent() + " % d'un cœur\n" +
                    "Jauge CPU : " + cpuGaugeLabel() +
                    "\nSource CPU : " + SystemStats.cpuSource +
                    "\nMétéo : " +
                    fr.brice.s60launcher.weather.Weather.lastError
                        .ifEmpty { "aucune erreur récente" } +
                    "\nPartage de connexion : " +
                    prefs.hotspotRouteDiagnostic.ifEmpty {
                        "bouton Partage pas encore utilisé"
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
            text = LICENSES_TEXT
            textSize = 13f
            setTextColor(SymbianUi.TEXT)
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        val scroll = android.widget.ScrollView(this).apply { addView(text) }
        SymbianUi.alert(this)
            .setTitle("Licences open source")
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
                    "Type de réseau autorisé : le 4G/3G s'affichera " +
                        "à côté de l'opérateur"
                } else {
                    "Refusé : pas de signe 4G/3G sans cette autorisation"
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
                    this, "Position refusée, choisissez une ville",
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
                    "Permission refusée : impossible de lire l'image choisie",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    @Deprecated("startActivityForResult reste le plus simple sans AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_WALLPAPER) {
            // Certaines galeries Keitai renvoient l'URI avec un code
            // différent de RESULT_OK : si une image est bien présente,
            // on l'importe. Une annulation sans image reste silencieuse.
            val uri = ImageImport.extractUri(data)
            if (uri == null) {
                if (resultCode == RESULT_OK) {
                    Toast.makeText(
                        this, "Aucune image reçue de la galerie", Toast.LENGTH_LONG
                    ).show()
                }
                return
            }
            val file = SymbianUi.wallpaperFile(this)
            val error = ImageImport.copyToFile(this, uri, file, MAX_WALLPAPER_BYTES)
            if (error != null) {
                Toast.makeText(
                    this, "Impossible de lire l'image : $error", Toast.LENGTH_LONG
                ).show()
                return
            }
            if (SymbianUi.decodeSampled(file, 960) == null) {
                Toast.makeText(
                    this, "Image illisible, fond précédent conservé",
                    Toast.LENGTH_LONG
                ).show()
                return
            }
            prefs.wallpaperMode = "image"
            SymbianUi.invalidateWallpaperCache()
            SymbianUi.refreshTheme(this, prefs)
            rebuildItems()
            Toast.makeText(this, "Fond d'écran appliqué", Toast.LENGTH_SHORT).show()
            SymbianUi.alert(this)
                .setTitle("Fond d'écran")
                .setMessage("Appliquer aussi cette image comme fond d'écran du système ?")
                .setPositiveButton("Oui") { _, _ -> applySystemWallpaper() }
                .setNegativeButton("Non", null)
                .show()
        }
    }

    private fun applySystemWallpaper() {
        try {
            val bmp = SymbianUi.decodeSampled(SymbianUi.wallpaperFile(this), 1080)
            if (bmp != null) {
                WallpaperManager.getInstance(this).setBitmap(bmp)
                Toast.makeText(this, "Fond système mis à jour", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Échec de la mise à jour du fond système", Toast.LENGTH_SHORT).show()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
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
                setPadding(dp(10), dp(11), dp(10), dp(11))
                addView(SymbianUi.text(this@SettingsActivity, "", 15f).apply {
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    maxLines = 1
                })
                addView(
                    SymbianUi.text(this@SettingsActivity, "", 13f, SymbianUi.TEXT_DIM, gravity = Gravity.END)
                        .apply { maxLines = 1 }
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
    }
}


private const val LICENSES_TEXT = """Technologies utilisées

• Kotlin et sa bibliothèque standard
  Copyright JetBrains s.r.o. et contributeurs Kotlin
  Licence Apache 2.0
  https://www.apache.org/licenses/LICENSE-2.0

• Android SDK et API Android
  Copyright The Android Open Source Project
  Licence Apache 2.0 (sauf mention contraire)

• Données météo : Open-Meteo
  https://open-meteo.com
  Données sous licence Creative Commons Attribution 4.0
  International (CC BY 4.0)
  https://creativecommons.org/licenses/by/4.0/

• Sprites de la mascotte chat (marche, course,
  saut, repos, glissade) : fournis par Brice
  pour ce projet.

• Police pixel embarquée : création originale pour
  S60 Launcher, librement réutilisable avec le projet.

• Aucune bibliothèque tierce n'est embarquée dans
  l'application : pas d'AndroidX, pas de WebView,
  uniquement les vues Android classiques.

• Les packs d'icônes installés par l'utilisateur
  restent la propriété de leurs auteurs respectifs
  et sous leurs propres licences.

• S60 Launcher lui-même est publié sous licence MIT
  (Copyright © 2026 Brice).

• Les noms de marques éventuellement cités appartiennent
  à leurs propriétaires. S60 Launcher est un projet
  indépendant, sans affiliation avec Nokia, Microsoft,
  Apple ou Google."""
