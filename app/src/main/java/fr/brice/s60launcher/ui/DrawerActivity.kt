package fr.brice.s60launcher.ui

import fr.brice.s60launcher.L
import fr.brice.s60launcher.R

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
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
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import fr.brice.s60launcher.apps.AppEntry
import fr.brice.s60launcher.apps.AppRepository
import fr.brice.s60launcher.music.MediaNotificationListener
import fr.brice.s60launcher.prefs.Prefs
import java.io.File

/**
 * Menu principal façon Symbian S60 : grille d'applications, dossiers, ordre personnalisable,
 * options par appui long sur OK ou touche Menu. Entièrement navigable aux flèches.
 */
class DrawerActivity : S60Activity() {

    private sealed class Entry {
        data class App(val app: AppEntry) : Entry()
        data class FolderEntry(val folder: Prefs.Folder, val count: Int) : Entry()
    }

    private lateinit var prefs: Prefs
    private var appliedTheme: Int? = null
    private var appliedStyle: SymbianUi.Style? = null
    private lateinit var repo: AppRepository
    private lateinit var grid: GridView
    private lateinit var titleText: TextView
    private lateinit var emptyText: TextView
    private lateinit var adapter: DrawerAdapter

    private var folderId: String? = null
    private var allApps: List<AppEntry> = emptyList()
    private var entries: List<Entry> = emptyList()
    private var selectedPos = 0
    private var pendingIconComponent: String? = null
    private var pendingUninstallPackage: String? = null
    private var pendingUninstallLabel: String? = null
    private var pendingUninstallComponent: String? = null
    private var leavingForInternalScreen = false

    private val handler = Handler(Looper.getMainLooper())
    private var longPressFired = false
    private val longPressRunnable = Runnable {
        longPressFired = true
        showOptionsForSelected()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        SymbianUi.refreshTheme(this, prefs)
        appliedTheme = SymbianUi.currentThemeBase()
        appliedStyle = SymbianUi.style
        repo = AppRepository(this)
        folderId = intent.getStringExtra(EXTRA_FOLDER_ID)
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
        if (::grid.isInitialized) grid.post { grid.requestFocus() }
        SymbianUi.refreshTheme(this, prefs)
        if (appliedTheme != SymbianUi.currentThemeBase() || appliedStyle != SymbianUi.style ||
            textSizeChanged() || dayNightChanged()) {
            recreate()
            return
        }
        reload()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(longPressRunnable)
    }

    // Touche Home ou lancement d'une application externe : fermer le menu
    // pour ne laisser que l'accueil dans la tâche. Un écran interne empilé
    // au-dessus de l'accueil fait afficher au Keitai le dialogue système
    // « Another App is running. Display? » à l'appui sur Home.
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!leavingForInternalScreen) {
            SymbianUi.closeInternalScreens = true
            finish()
        }
    }

    private fun goBack() {
        if (folderId != null) {
            folderId = null
            selectedPos = 0
            reload()
        } else {
            finish()
        }
    }

    @Deprecated("Retour système : dossier vers racine du menu, sinon accueil")
    override fun onBackPressed() {
        goBack()
    }

    private fun buildUi() {
        val root = FrameLayout(this)
        val wallpaper = ImageView(this).apply { layoutParams = FrameLayout.LayoutParams(-1, -1) }
        SymbianUi.applyWallpaper(this, prefs, wallpaper)
        root.addView(wallpaper)
        root.addView(View(this).apply {
            layoutParams = FrameLayout.LayoutParams(-1, -1)
            setBackgroundColor(SymbianUi.overlayColor())
        })

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }
        root.addView(column)

        val titleBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SymbianUi.barDrawable()
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        titleText = SymbianUi.barLabel(SymbianUi.text(this, L.s(R.string.app_label), 16f, bold = true))
        titleBar.addView(titleText, LinearLayout.LayoutParams(0, -2, 1f))
        SymbianUi.applyBar(titleBar)
        column.addView(titleBar)

        val content = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        grid = GridView(this).apply {
            numColumns = prefs.columns
            // Colonnes de largeur égale et espacements suffisants : aucun
            // chevauchement d'icônes, même sur les petits écrans Keitai.
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            gravity = Gravity.CENTER
            horizontalSpacing = dp(4)
            verticalSpacing = dp(6)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            isFocusable = true
            isFocusableInTouchMode = true
            selector = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            setOnItemClickListener { _, _, position, _ -> openEntry(position) }
            setOnItemSelectedListener(object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long
                ) {
                    selectedPos = position
                    highlightSelection()
                }

                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            })
        }
        adapter = DrawerAdapter()
        grid.adapter = adapter
        content.addView(grid, FrameLayout.LayoutParams(-1, -1))
        emptyText = SymbianUi.text(this, L.s(R.string.s_aucune_application), 15f, gravity = Gravity.CENTER).apply {
            visibility = View.GONE
        }
        content.addView(
            emptyText,
            FrameLayout.LayoutParams(-1, -2, Gravity.CENTER)
        )
        column.addView(content)

        val softBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SymbianUi.barDrawable()
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val options = SymbianUi.barLabel(SymbianUi.text(this, "Options", 14f, bold = true))
        val hint = SymbianUi.barLabel(SymbianUi.text(this, L.s(R.string.s_ok_ouvrir), 12f, SymbianUi.TEXT_DIM, gravity = Gravity.CENTER))
        val back = SymbianUi.barLabel(SymbianUi.text(this, L.s(R.string.s_retour), 14f, bold = true, gravity = Gravity.END))
        options.setOnClickListener { showOptionsForSelected() }
        back.setOnClickListener { goBack() }
        softBar.addView(options, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(hint, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(back, LinearLayout.LayoutParams(0, -2, 1f))
        SymbianUi.applyBar(softBar)
        column.addView(softBar)

        setContentView(root)
    }

    private fun reload() {
        allApps = repo.loadApps()
        val folderMap = prefs.folderMap()
        val folders = prefs.folders()
        entries = if (folderId == null) {
            titleText.text = L.s(R.string.app_label)
            SymbianUi.fitBarLabel(titleText)
            val folderEntries = folders.map { folder ->
                Entry.FolderEntry(folder, allApps.count { folderMap[it.component] == folder.id })
            }
            val rootApps = allApps.filter { folderMap[it.component] == null }
                .map { Entry.App(it) }
            folderEntries + rootApps
        } else {
            val folder = folders.firstOrNull { it.id == folderId }
            titleText.text = folder?.name ?: L.s(R.string.s_dossier)
            SymbianUi.fitBarLabel(titleText)
            allApps.filter { folderMap[it.component] == folderId }.map { Entry.App(it) }
        }
        emptyText.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        if (selectedPos >= entries.size) selectedPos = (entries.size - 1).coerceAtLeast(0)
        adapter.notifyDataSetChanged()
        grid.post {
            grid.requestFocus()
            if (entries.isNotEmpty()) grid.setSelection(selectedPos)
            highlightSelection()
        }
    }

    private fun highlightSelection() {
        for (i in 0 until grid.childCount) {
            val position = grid.firstVisiblePosition + i
            val child = grid.getChildAt(i)
            val selected = position == selectedPos
            // Nom long : tronqué au repos, défilant sous le curseur
            // (SymbianUi.appLabel, gardé contre les redémarrages).
            (child.tag as? Holder)?.let { holder ->
                if (holder.name.isNotEmpty()) {
                    SymbianUi.appLabel(holder.label, holder.name, cellWidthDp(), selected, scrolling = false)
                }
            }
            SymbianUi.highlightRow(child, selected)
        }
    }

    private fun openEntry(position: Int) {
        when (val entry = entries.getOrNull(position) ?: return) {
            is Entry.App -> {
                // Nos écrans (Réglages, Notifications) restent au-dessus du
                // menu ; une application externe ferme le menu derrière elle.
                if (entry.app.packageName == packageName) leavingForInternalScreen = true
                if (!repo.launch(entry.app)) {
                    leavingForInternalScreen = false
                    Toast.makeText(this, L.s(R.string.s_impossible_d_ouvrir, entry.app.label), Toast.LENGTH_SHORT).show()
                }
            }
            is Entry.FolderEntry -> {
                // Dossier dans la même activité : empiler un second menu
                // laisserait un écran interne au-dessus de l'accueil.
                folderId = entry.folder.id
                selectedPos = 0
                reload()
            }
        }
    }

    private fun showOptionsForSelected() {
        when (val entry = entries.getOrNull(selectedPos) ?: return) {
            is Entry.App -> showAppOptions(entry.app)
            is Entry.FolderEntry -> showFolderOptions(entry.folder)
        }
    }

    private fun showAppOptions(app: AppEntry) {
        val isFavorite = prefs.favorites().contains(app.component)
        val inFolder = prefs.folderOf(app.component) != null
        val hasCustomIcon = prefs.customIcon(app.component) != null ||
            prefs.packIconChoice(app.component) != null
        val labels = mutableListOf(
            L.s(R.string.s_ouvrir),
            if (isFavorite) L.s(R.string.s_retirer_des_favoris) else L.s(R.string.s_ajouter_aux_favoris),
            L.s(R.string.s_deplacer_avant),
            L.s(R.string.s_deplacer_apres),
            L.s(R.string.s_mettre_dans_un_dossier)
        )
        if (inFolder) labels.add(L.s(R.string.s_retirer_du_dossier))
        labels.add(L.s(R.string.s_changer_l_icone_pack))
        labels.add(L.s(R.string.s_icone_depuis_une_image))
        if (hasCustomIcon) labels.add(L.s(R.string.s_icone_d_origine_2))
        labels.add(L.s(R.string.s_informations_sur_l_application))
        labels.add(L.s(R.string.s_desinstaller_3))
        labels.add(L.s(R.string.s_reglages_du_launcher))

        SymbianUi.alert(this)
            .setTitle(app.label)
            .setItems(labels.toTypedArray()) { _, which ->
                when (labels[which]) {
                    L.s(R.string.s_ouvrir) -> repo.launch(app)
                    L.s(R.string.s_ajouter_aux_favoris) -> toggleFavorite(app, true)
                    L.s(R.string.s_retirer_des_favoris) -> toggleFavorite(app, false)
                    L.s(R.string.s_deplacer_avant) -> moveApp(app, -1)
                    L.s(R.string.s_deplacer_apres) -> moveApp(app, +1)
                    L.s(R.string.s_mettre_dans_un_dossier) -> chooseFolder(app)
                    L.s(R.string.s_retirer_du_dossier) -> {
                        prefs.setFolderOf(app.component, null)
                        reload()
                    }
                    L.s(R.string.s_changer_l_icone_pack) -> pickPackIcon(app)
                    L.s(R.string.s_icone_depuis_une_image) -> pickCustomIcon(app)
                    L.s(R.string.s_icone_d_origine_2) -> {
                        // Supprimer aussi le fichier : l'image importée
                        // ne doit pas rester dans le stockage privé.
                        prefs.customIcon(app.component)?.let { old ->
                            File(
                                File(filesDir, "custom_icons"), File(old).name
                            ).delete()
                        }
                        prefs.setCustomIcon(app.component, null)
                        prefs.setPackIconChoice(app.component, null)
                        repo.clearIconCache()
                        reload()
                    }
                    L.s(R.string.s_informations_sur_l_application) -> openAppInfo(app)
                    L.s(R.string.s_desinstaller_3) -> requestUninstall(app)
                    L.s(R.string.s_reglages_du_launcher) -> {
                        leavingForInternalScreen = true
                        startActivity(Intent(this, SettingsActivity::class.java))
                    }
                }
            }
            .show()
    }

    private fun showFolderOptions(folder: Prefs.Folder) {
        val labels = arrayOf(L.s(R.string.s_ouvrir), L.s(R.string.s_renommer), L.s(R.string.s_supprimer_le_dossier))
        SymbianUi.alert(this)
            .setTitle(folder.name)
            .setItems(labels) { _, which ->
                when (labels[which]) {
                    L.s(R.string.s_ouvrir) -> openEntry(selectedPos)
                    L.s(R.string.s_renommer) -> promptFolderName(folder.name) { name ->
                        val folders = prefs.folders()
                        folders.firstOrNull { it.id == folder.id }?.name = name
                        prefs.setFolders(folders)
                        reload()
                    }
                    L.s(R.string.s_supprimer_le_dossier) -> {
                        prefs.folderMap()
                            .filterValues { it == folder.id }
                            .keys.forEach { prefs.setFolderOf(it, null) }
                        prefs.setFolders(prefs.folders().filter { it.id != folder.id })
                        reload()
                    }
                }
            }
            .show()
    }

    private fun toggleFavorite(app: AppEntry, add: Boolean) {
        val favorites = prefs.favorites().toMutableList()
        if (add) {
            if (favorites.size >= 5) {
                Toast.makeText(this, L.s(R.string.s_5_favoris_maximum_sur_l_accueil), Toast.LENGTH_SHORT).show()
                return
            }
            if (!favorites.contains(app.component)) favorites.add(app.component)
        } else {
            favorites.remove(app.component)
        }
        prefs.setFavorites(favorites)
        Toast.makeText(
            this,
            if (add) L.s(R.string.s_ajoute_aux_favoris, app.label) else L.s(R.string.s_retire_des_favoris, app.label),
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun moveApp(app: AppEntry, delta: Int) {
        // Échanger avec le voisin *visible* dans la grille : l'ordre
        // global contient aussi les applications rangées en dossier,
        // et échanger avec l'une d'elles donnait l'impression que
        // « Déplacer » ne faisait rien.
        val entryPos = entries.indexOfFirst {
            it is Entry.App && it.app.component == app.component
        }
        val neighbor = entries.getOrNull(entryPos + delta) as? Entry.App
            ?: return
        val order = allApps.map { it.component }.toMutableList()
        val index = order.indexOf(app.component)
        val target = order.indexOf(neighbor.app.component)
        if (index < 0 || target < 0) return
        order[index] = neighbor.app.component
        order[target] = app.component
        prefs.setAppOrder(order)
        reload()
        // Suit l'application déplacée dans la grille.
        val newPos = entries.indexOfFirst { it is Entry.App && it.app.component == app.component }
        if (newPos >= 0) {
            selectedPos = newPos
            grid.setSelection(newPos)
        }
    }

    private fun chooseFolder(app: AppEntry) {
        val folders = prefs.folders()
        val labels = (folders.map { it.name } + L.s(R.string.s_nouveau_dossier)).toTypedArray()
        SymbianUi.alert(this)
            .setTitle(L.s(R.string.s_dossier_pour, app.label))
            .setItems(labels) { _, which ->
                if (which < folders.size) {
                    prefs.setFolderOf(app.component, folders[which].id)
                    reload()
                } else {
                    promptFolderName("") { name ->
                        val folder = Prefs.Folder(
                            "f" + java.util.UUID.randomUUID().toString(), name
                        )
                        prefs.setFolders(prefs.folders() + folder)
                        prefs.setFolderOf(app.component, folder.id)
                        reload()
                    }
                }
            }
            .show()
    }

    private fun promptFolderName(initial: String, onOk: (String) -> Unit) {
        val input = EditText(this).apply {
            setText(initial)
            setSelection(text.length)
            hint = L.s(R.string.s_nom_du_dossier)
            setSingleLine(true)
        }
        SymbianUi.alert(this)
            .setTitle(L.s(R.string.s_nom_du_dossier))
            .setView(input)
            .setPositiveButton("OK") { _, _ ->
                val name = input.text.toString().trim().take(60)
                if (name.isNotEmpty()) onOk(name)
            }
            .setNegativeButton(L.s(R.string.s_annuler), null)
            .show()
        input.requestFocus()
    }

    private fun pickPackIcon(app: AppEntry) {
        if (prefs.iconPack.isEmpty()) {
            Toast.makeText(
                this,
                L.s(R.string.s_aucun_pack_selectionne_reglages_s60_pack),
                Toast.LENGTH_LONG
            ).show()
            return
        }
        leavingForInternalScreen = true
        startActivity(
            Intent(this, IconPickerActivity::class.java)
                .putExtra(IconPickerActivity.EXTRA_COMPONENT, app.component)
                .putExtra(IconPickerActivity.EXTRA_LABEL, app.label)
        )
    }

    private fun pickCustomIcon(app: AppEntry) {
        pendingIconComponent = app.component
        // Même piège que le fond d'écran : sans ce drapeau,
        // onUserLeaveHint() ferme le menu au lancement de Datafolder
        // et l'icône choisie n'est jamais reçue.
        leavingForInternalScreen = true
        if (!ImagePicker.hasPermission(this)) {
            ImagePicker.requestPermission(this)
            return
        }
        if (!ImagePicker.launch(this, REQUEST_CUSTOM_ICON)) {
            leavingForInternalScreen = false
            Toast.makeText(this, L.s(R.string.s_aucune_galerie_disponible), Toast.LENGTH_SHORT).show()
        }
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
        if (requestCode == ImagePicker.PERMISSION_REQUEST) {
            val component = pendingIconComponent
            val app = allApps.firstOrNull { it.component == component }
            if (grantResults.firstOrNull() ==
                android.content.pm.PackageManager.PERMISSION_GRANTED && app != null
            ) {
                pickCustomIcon(app)
            } else {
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
        if (requestCode == REQUEST_UNINSTALL) {
            handleUninstallResult()
            return
        }
        if (requestCode != REQUEST_CUSTOM_ICON) return
        val uri = ImageImport.extractUri(data) ?: return
        val component = pendingIconComponent ?: return
        val dir = File(filesDir, "custom_icons").apply { mkdirs() }
        // Suffixe de hachage : deux composants ne différant que par la
        // ponctuation (ex. classe interne $) donnaient le même fichier
        // et partageaient donc la même icône personnalisée.
        val fileName = component.replace(Regex("[^A-Za-z0-9]"), "_").take(80) +
            "_" + Integer.toHexString(component.hashCode()) + ".img"
        val error = ImageImport.copyToFile(
            this, uri, File(dir, fileName), MAX_ICON_BYTES
        )
        if (error != null) {
            Toast.makeText(
                this, L.s(R.string.s_impossible_de_lire_l_image, error), Toast.LENGTH_LONG
            ).show()
            return
        }
        prefs.setCustomIcon(component, fileName)
        repo.clearIconCache()
        reload()
    }

    private fun requestUninstall(app: AppEntry) {
        if (app.packageName == packageName) {
            showProtectedAppMessage(
                app,
                L.s(R.string.s_s60_launcher_ne_peut_pas_se_desinstaller) +
                    L.s(R.string.s_son_propre_menu_passe_par_les_reglages_a) +
                    L.s(R.string.s_veux_vraiment_le_retirer)
            )
            return
        }
        val flags = try {
            packageManager.getApplicationInfo(app.packageName, 0).flags
        } catch (_: Exception) {
            Toast.makeText(
                this, L.s(R.string.s_est_deja_introuvable, app.label), Toast.LENGTH_LONG
            ).show()
            reload()
            return
        }
        if (flags and (ApplicationInfo.FLAG_SYSTEM or
                ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        ) {
            showProtectedAppMessage(
                app,
                L.s(R.string.s_application_systeme_protegee_android_ne) +
                    L.s(R.string.s_la_desinstaller_depuis_le_launcher_les_i) +
                    L.s(R.string.s_systeme_peuvent_parfois_proposer_de_desa) +
                    L.s(R.string.s_l_application_ou_de_retirer_ses_mises_a)
            )
            return
        }

        val dialog = SymbianUi.alert(this)
            .setTitle(L.s(R.string.s_desinstaller_2, app.label))
            .setMessage(
                L.s(R.string.s_android_affichera_ensuite_sa_propre_conf) +
                    L.s(R.string.s_si_la_desinstallation_reussit_l_applicat) +
                    L.s(R.string.s_aussi_retiree_des_favoris_et_de_son_doss)
            )
            .setNegativeButton(L.s(R.string.s_annuler), null)
            .setPositiveButton(L.s(R.string.s_desinstaller)) { _, _ ->
                launchSystemUninstaller(app)
            }
            .create()
        dialog.setOnShowListener {
            // Action destructrice : jamais le bouton par défaut sous OK.
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.requestFocus()
        }
        dialog.show()
    }

    private fun showProtectedAppMessage(app: AppEntry, message: String) {
        SymbianUi.alert(this)
            .setTitle(app.label)
            .setMessage(message)
            .setNegativeButton(L.s(R.string.s_fermer), null)
            .setPositiveButton(L.s(R.string.s_informations)) { _, _ -> openAppInfo(app) }
            .show()
    }

    private fun launchSystemUninstaller(app: AppEntry) {
        pendingUninstallPackage = app.packageName
        pendingUninstallLabel = app.label
        pendingUninstallComponent = app.component
        // Même exemption que Datafolder : garder l'écran App vivant
        // pendant la confirmation système pour revenir au même menu.
        leavingForInternalScreen = true
        try {
            val intent = Intent(Intent.ACTION_DELETE)
                .setData(Uri.parse("package:${app.packageName}"))
                .putExtra(Intent.EXTRA_RETURN_RESULT, true)
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_UNINSTALL)
        } catch (e: Exception) {
            leavingForInternalScreen = false
            pendingUninstallPackage = null
            pendingUninstallLabel = null
            pendingUninstallComponent = null
            Toast.makeText(
                this,
                L.s(R.string.s_desinstallateur_android_indisponible) +
                    (e.javaClass.simpleName),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun handleUninstallResult() {
        val packageName = pendingUninstallPackage ?: return
        val label = pendingUninstallLabel ?: packageName
        val component = pendingUninstallComponent
        pendingUninstallPackage = null
        pendingUninstallLabel = null
        pendingUninstallComponent = null
        leavingForInternalScreen = false

        val stillInstalled = try {
            packageManager.getPackageInfo(packageName, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Exception) {
            // En cas de doute, ne rien nettoyer : l'application peut
            // simplement avoir refusé la désinstallation.
            true
        }
        if (stillInstalled) {
            Toast.makeText(
                this, L.s(R.string.s_desinstallation_annulee), Toast.LENGTH_SHORT
            ).show()
            reload()
            val restored = entries.indexOfFirst {
                it is Entry.App && it.app.component == component
            }
            if (restored >= 0) {
                selectedPos = restored
                grid.setSelection(restored)
                highlightSelection()
            }
            return
        }

        val iconFiles = prefs.forgetPackage(packageName)
        iconFiles.forEach { old ->
            File(File(filesDir, "custom_icons"), File(old).name).delete()
        }
        repo.clearIconCache()
        Toast.makeText(
            this, L.s(R.string.s_desinstallee, label), Toast.LENGTH_SHORT
        ).show()
        // selectedPos garde le même index : reload() le borne si
        // l'application supprimée était la dernière de la grille.
        reload()
    }

    private fun openAppInfo(app: AppEntry) {
        try {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            )
        } catch (_: Exception) {
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        Keys.record(event)
        Keys.canonical(event)?.let { return dispatchKeyEvent(it) }
        // Touche maintenue : pas de rafale d'options/ouvertures.
        // Les flèches gardent leur répétition (navigation).
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0 &&
            event.keyCode !in intArrayOf(
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.KEYCODE_VOLUME_MUTE
            )
        ) return true
        when {
            prefs.isLeftSoftKey(event) -> {
                if (event.action == KeyEvent.ACTION_DOWN) showOptionsForSelected()
                return true
            }
            prefs.isRightSoftKey(event) -> {
                if (event.action == KeyEvent.ACTION_DOWN) goBack()
                return true
            }
            event.keyCode == KeyEvent.KEYCODE_MENU -> {
                if (event.action == KeyEvent.ACTION_DOWN) showOptionsForSelected()
                return true
            }
            event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER || event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    longPressFired = false
                    handler.postDelayed(longPressRunnable, 650L)
                } else if (event.action == KeyEvent.ACTION_UP) {
                    handler.removeCallbacks(longPressRunnable)
                    if (!longPressFired) openEntry(selectedPos)
                }
                return true
            }
            event.keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 -> {
                if (event.action == KeyEvent.ACTION_DOWN && prefs.numericShortcuts) {
                    val index = event.keyCode - KeyEvent.KEYCODE_1
                    if (index < entries.size) {
                        selectedPos = index
                        grid.setSelection(index)
                        openEntry(index)
                        return true
                    }
                }
            }
        }
        // Navigation manuelle dans la grille : au premier déplacement après
        // l'ouverture, la sélection Android ne se déclenchait pas et la
        // première icône restait surlignée en plus de la nouvelle.
        if (event.action == KeyEvent.ACTION_DOWN && entries.isNotEmpty()) {
            val columns = prefs.columns.coerceAtLeast(1)
            val col = selectedPos % columns
            val target = when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_RIGHT ->
                    if (col < columns - 1) selectedPos + 1 else selectedPos
                KeyEvent.KEYCODE_DPAD_LEFT ->
                    if (col > 0) selectedPos - 1 else selectedPos
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    // Dernière rangée incomplète : descendre sur la
                    // dernière icône plutôt que rester bloqué au-dessus.
                    val lastRowStart =
                        ((entries.size - 1) / columns) * columns
                    if (selectedPos < lastRowStart) {
                        minOf(selectedPos + columns, entries.size - 1)
                    } else selectedPos
                }
                KeyEvent.KEYCODE_DPAD_UP ->
                    if (selectedPos - columns >= 0) selectedPos - columns
                    else selectedPos
                else -> -1
            }
            if (target >= 0) {
                selectedPos = target.coerceAtMost(entries.size - 1)
                grid.setSelection(selectedPos)
                highlightSelection()
                grid.post { highlightSelection() }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** Largeur utile d'une cellule de la grille, pour mesurer les libellés. */
    private fun cellWidthDp(): Int {
        val metrics = resources.displayMetrics
        val screenDp = (metrics.widthPixels / metrics.density).toInt()
        return screenDp / prefs.columns.coerceAtLeast(1) - 8
    }

    private inner class DrawerAdapter : BaseAdapter() {
        override fun getCount(): Int = entries.size
        override fun getItem(position: Int): Entry = entries[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val holder: Holder
            val view: LinearLayout
            if (convertView is LinearLayout && convertView.tag is Holder) {
                view = convertView
                holder = convertView.tag as Holder
            } else {
                view = LinearLayout(this@DrawerActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(3), dp(6), dp(3), dp(6))
                }
                val iconDp = when (prefs.iconSize) { 0 -> 36; 2 -> 56; else -> 46 }
                val icon = ImageView(this@DrawerActivity).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(iconDp), dp(iconDp))
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    SymbianUi.roundCorners(this, 8)
                }
                val badge = SymbianUi.badgeView(this@DrawerActivity, 0)
                val iconWrap = FrameLayout(this@DrawerActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(iconDp + 8), dp(iconDp + 4))
                    addView(icon, FrameLayout.LayoutParams(dp(iconDp), dp(iconDp)).apply {
                        gravity = Gravity.CENTER
                    })
                    addView(badge)
                }
                val labelSp = 13f // base fixe, voir UiDensity
                val label = SymbianUi.text(
                    this@DrawerActivity, "", labelSp, gravity = Gravity.CENTER
                ).apply {
                    // Une ligne rognée, défilante sous le curseur.
                    maxLines = 1
                    if (SymbianUi.style == SymbianUi.Style.AERO) setShadowLayer(3f, 0f, 1f, 0x99000000.toInt())
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) }
                }
                view.addView(iconWrap)
                view.addView(label)
                holder = Holder(icon, iconWrap, label, badge)
                view.tag = holder
            }

            // Taille d'icône et hauteur de cellule réappliquées à chaque
            // recyclage, pour suivre les réglages sans vue périmée.
            val iconDp = when (prefs.iconSize) { 0 -> 36; 2 -> 56; else -> 46 }
            holder.icon.layoutParams = FrameLayout.LayoutParams(dp(iconDp), dp(iconDp))
            holder.iconWrap.layoutParams =
                LinearLayout.LayoutParams(dp(iconDp + 8), dp(iconDp + 4))
            holder.label.textSize = 13f
            holder.label.visibility = View.VISIBLE
            holder.label.alpha = 1f

            when (val entry = entries[position]) {
                is Entry.App -> {
                    holder.icon.setImageDrawable(repo.iconFor(entry.app))
                    holder.name = entry.app.label
                    SymbianUi.appLabel(
                        holder.label, holder.name, cellWidthDp(),
                        position == selectedPos, scrolling = false
                    )
                    val n = MediaNotificationListener.badgeCounts[entry.app.packageName] ?: 0
                    SymbianUi.updateBadge(holder.badge, n)
                }
                is Entry.FolderEntry -> {
                    holder.icon.setImageDrawable(folderDrawable())
                    holder.name = "${entry.folder.name} (${entry.count})"
                    SymbianUi.appLabel(
                        holder.label, holder.name, cellWidthDp(),
                        position == selectedPos, scrolling = false
                    )
                    holder.badge.visibility = View.GONE
                }
            }
            // Hauteur de cellule depuis la vraie hauteur du libellé :
            // à grande police / Très grande, l'ancien fixe
            // (icône + 58 dp) rognait le nom en bas de cellule.
            val cellHeight = maxOf(
                dp(iconDp + 58),
                dp(12 + iconDp + 4 + 3) + holder.label.minHeight
            )
            view.layoutParams = AbsListView.LayoutParams(-1, cellHeight)
            SymbianUi.highlightRow(view, position == selectedPos)
            // Garde-fou première cellule : couleur posée directement
            // sur le libellé, hors cache de surbrillance. Sélection
            // claire = noir forcé, jamais blanc sur jaune/crème.
            holder.label.setShadowLayer(0f, 0f, 0f, 0)
            holder.label.setTextColor(
                if (position == selectedPos) SymbianUi.selectedTextForced()
                else SymbianUi.TEXT
            )
            holder.label.invalidate()
            return view
        }
    }

    private class Holder(
        val icon: ImageView, val iconWrap: FrameLayout,
        val label: TextView, val badge: TextView
    ) {
        /** Nom complet, pour tronquer/défiler sans relire l'entrée. */
        var name: String = ""
    }

    private fun folderDrawable(): android.graphics.drawable.Drawable {
        // Dégradé doux assorti à la palette, coins arrondis sauf en
        // Rétro Bureau où le carré fait partie de l'identité.
        return android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(SymbianUi.BLUE_LIGHT, SymbianUi.BLUE_MID)
        ).apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            setDither(true)
            setStroke(dp(2), SymbianUi.BLUE_LIGHT)
            cornerRadius =
                if (SymbianUi.style == SymbianUi.Style.WIN95) 0f
                else dp(12).toFloat()
        }
    }

    private fun dp(value: Int): Int = SymbianUi.dp(this, value)

    companion object {
        const val EXTRA_FOLDER_ID = "folder_id"
        private const val REQUEST_CUSTOM_ICON = 42
        private const val REQUEST_UNINSTALL = 43
        private const val MAX_ICON_BYTES = 5L * 1024 * 1024
    }
}
