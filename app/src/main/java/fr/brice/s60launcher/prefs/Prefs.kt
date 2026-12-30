package fr.brice.s60launcher.prefs

import fr.brice.s60launcher.L
import fr.brice.s60launcher.R

import android.content.Context
import android.content.SharedPreferences
import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject

/** Tous les réglages persistants du launcher (SharedPreferences, léger et fiable). */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("s60_launcher", Context.MODE_PRIVATE)

    /** Langue de l'interface : "system", "fr", "en" ou "ja". */
    var language: String
        get() = sp.getString("language", "system") ?: "system"
        set(v) = fr.brice.s60launcher.L.setPref(v)

    var clock24: Boolean
        get() = sp.getBoolean("clock24", true)
        set(v) = sp.edit().putBoolean("clock24", v).apply()

    /** Horloge analogique sur l'accueil ; digitale (historique) par défaut. */
    var clockAnalog: Boolean
        get() = sp.getBoolean("clockAnalog", false)
        set(v) = sp.edit().putBoolean("clockAnalog", v).apply()

    /**
     * Style d'horloge accueil : 0 = digitale, 1 = analogique,
     * 2 = LCD sectionnel (segments dessinés maison). Migration
     * depuis l'ancien booléen clockAnalog. En thème NERV, la
     * digitale s'affiche en LCD sectionnel, identité du thème.
     */
    var clockStyle: Int
        get() = sp.getInt("clockStyle", if (clockAnalog) 1 else 0)
            .coerceIn(0, 2)
        set(v) = sp.edit().putInt("clockStyle", v.coerceIn(0, 2)).apply()

    var showDate: Boolean
        get() = sp.getBoolean("showDate", true)
        set(v) = sp.edit().putBoolean("showDate", v).apply()

    var showMascot: Boolean
        get() = sp.getBoolean("showMascot", true)
        set(v) = sp.edit().putBoolean("showMascot", v).apply()

    /**
     * Mascotte de l'accueil : "cat" (défaut historique), "dog" ou
     * "none". Sans clé dédiée, on hérite de l'ancien réglage booléen
     * showMascot : chat si activé, aucune si désactivé.
     */
    var mascotKind: String
        get() = sp.getString("mascotKind", null)
            ?: if (showMascot) MASCOT_CAT else MASCOT_NONE
        set(v) {
            val kind = if (v in MASCOT_KINDS) v else MASCOT_CAT
            sp.edit().putString("mascotKind", kind)
                .putBoolean("showMascot", kind != MASCOT_NONE).apply()
        }

    var showMusic: Boolean
        get() = sp.getBoolean("showMusic", true)
        set(v) = sp.edit().putBoolean("showMusic", v).apply()


    var showGauges: Boolean
        get() = sp.getBoolean("showGauges", true)
        set(v) = sp.edit().putBoolean("showGauges", v).apply()


    /**
     * Permission READ_PHONE_STATE déjà demandée (type de réseau 4G/3G).
     * Nouvelle clé en 1.7.31 : l'ancienne était posée avant la réponse
     * de l'utilisateur, un dialogue manqué ou refusé bloquait donc le
     * signe 4G définitivement. On redemande une fois proprement.
     */
    var phonePermissionAsked: Boolean
        get() = sp.getBoolean("phonePermissionAskedV2", false)
        set(v) = sp.edit().putBoolean("phonePermissionAskedV2", v).apply()

    /**
     * Dernière route utilisée par le bouton Partage de connexion :
     * composant hotspot ouvert, ou repli réseau/général avec les
     * candidats rejetés. Affiché dans Réglages > À propos pour
     * diagnostiquer les Réglages constructeur sans ADB.
     */
    var hotspotRouteDiagnostic: String
        get() = sp.getString("hotspotRouteDiagnostic", "") ?: ""
        set(v) = sp.edit().putString("hotspotRouteDiagnostic", v).apply()

    /** 0 = Frutiger Aero, 1 = Rétro Bureau, 2 = Flat Design, 3 = Aqua, 4 = Android natif, 5 = Cyberpunk, 6 = NERV. */
    /** Luminosité du launcher 10-255, -1 = suivre le système. */
    var brightness: Int
        get() = sp.getInt("brightness", -1).let {
            if (it < 0) -1 else it.coerceIn(10, 255)
        }
        set(v) = sp.edit()
            .putInt("brightness", if (v < 0) -1 else v.coerceIn(10, 255)).apply()

    var themeStyle: Int
        get() {
            val stored = sp.getInt("themeStyle", 0)
            // Migration v1.7.23 : l'ancien thème retiré (5) a été
            // retiré ; basculer proprement sur Frutiger Aero (0) en
            // conservant tous les autres réglages et le fond image.
            if (stored !in 0..7) {
                sp.edit().putInt("themeStyle", 0).apply()
                return 0
            }
            return stored
        }
        set(v) = sp.edit().putInt("themeStyle", v.coerceIn(0, 7)).apply()

    var showToggles: Boolean
        get() = sp.getBoolean("showToggles", true)
        set(v) = sp.edit().putBoolean("showToggles", v).apply()

    /**
     * Position de la rangée de raccourcis/interrupteurs sur l'accueil :
     * false = sous les jauges (défaut historique, inchangé après mise
     * à jour), true = en bas, juste au-dessus du panneau musical
     * (ou de la barre des touches si la musique est masquée).
     */
    var togglesAboveMusic: Boolean
        get() = sp.getBoolean("togglesAboveMusic", false)
        set(v) = sp.edit().putBoolean("togglesAboveMusic", v).apply()

    /**
     * Boutons de raccourcis affichés sur l'accueil, dans l'ordre du
     * catalogue. Par défaut les quatre historiques, pour ne rien changer
     * après une mise à jour. Liste vide = rangée masquée.
     */
    private var toggleShortcutsCache: Pair<String?, List<String>>? = null

    fun toggleShortcuts(): List<String> {
        // Relu à chaque retour accueil et chaque navigation de zone :
        // cache invalidé dès que la valeur brute change.
        val raw = sp.getString("toggleShortcuts", null)
        toggleShortcutsCache?.let { if (it.first == raw) return it.second }
        val result = if (raw == null) {
            DEFAULT_TOGGLES
        } else {
            val chosen = raw.split(',').map { it.trim() }.toSet()
            TOGGLE_CATALOG.map { it.first }.filter { it in chosen }
                .take(MAX_TOGGLES)
        }
        toggleShortcutsCache = raw to result
        return result
    }

    fun setToggleShortcuts(list: List<String>) {
        val valid = TOGGLE_CATALOG.map { it.first }
            .filter { it in list.toSet() }.take(MAX_TOGGLES)
        sp.edit().putString("toggleShortcuts", valid.joinToString(","))
            .putBoolean("showToggles", valid.isNotEmpty()).apply()
    }

    var showWeather: Boolean
        get() = sp.getBoolean("showWeather", true)
        set(v) = sp.edit().putBoolean("showWeather", v).apply()

    var weatherCity: String
        get() = sp.getString("weatherCity", "") ?: ""
        set(v) = sp.edit().putString("weatherCity", v).apply()

    /**
     * Nom de ville affichable : « Ma position » / « My location » a pu
     * être stocké dans l'autre langue, on le réaffiche dans la langue
     * courante sans toucher à la valeur persistée.
     */
    fun weatherCityDisplay(): String =
        if (weatherCity == "Ma position" || weatherCity == "My location")
            fr.brice.s60launcher.L.s(fr.brice.s60launcher.R.string.s_ma_position)
        else weatherCity

    var weatherLatitude: Double
        get() = sp.getFloat("weatherLatitude", Float.NaN).toDouble().let {
            if (it.isFinite() && it in -90.0..90.0) it else Double.NaN
        }
        set(v) = sp.edit().putFloat("weatherLatitude", v.toFloat()).apply()

    var weatherLongitude: Double
        get() = sp.getFloat("weatherLongitude", Float.NaN).toDouble().let {
            if (it.isFinite() && it in -180.0..180.0) it else Double.NaN
        }
        set(v) = sp.edit().putFloat("weatherLongitude", v.toFloat()).apply()

    var weatherTemperature: Int
        get() = sp.getInt("weatherTemperature", Int.MIN_VALUE)
        set(v) = sp.edit().putInt("weatherTemperature", v).apply()

    var weatherCode: Int
        get() = sp.getInt("weatherCode", -1)
        set(v) = sp.edit().putInt("weatherCode", v).apply()

    var weatherUpdatedAt: Long
        get() = sp.getLong("weatherUpdatedAt", 0L)
        set(v) = sp.edit().putLong("weatherUpdatedAt", v).apply()

    var numericShortcuts: Boolean
        get() = sp.getBoolean("numericShortcuts", true)
        set(v) = sp.edit().putBoolean("numericShortcuts", v).apply()

    var columns: Int
        get() = sp.getInt("columns", 3).coerceIn(3, 5)
        set(v) = sp.edit().putInt("columns", v.coerceIn(3, 5)).apply()

    /** 0 = petit, 1 = normal, 2 = grand */
    var iconSize: Int
        get() = sp.getInt("iconSize", 1).coerceIn(0, 2)
        set(v) = sp.edit().putInt("iconSize", v.coerceIn(0, 2)).apply()

    /**
     * Taille des textes : 0 = petite, 1 = normale (défaut historique,
     * rendu inchangé), 2 = grande, 3 = très grande. Appliquée partout
     * via le fontScale du contexte (voir UiDensity), pas seulement aux
     * libellés de favoris et de grille comme avant la 1.7.50 : sur un
     * écran 480 px type Kyocera KYY31, la cible de 540 dp donne une
     * densité effective de 142 dpi et un fontScale système à 1,0, là
     * où le Sharp de référence combine 160 dpi et une grande police
     * système. Le réglage compense sans toucher à la mise en page.
     */
    var textSize: Int
        get() = sp.getInt("textSize", 1).coerceIn(0, TEXT_SIZE_MANUAL)
        set(v) = sp.edit().putInt("textSize", v.coerceIn(0, TEXT_SIZE_MANUAL)).apply()

    /**
     * Taille manuelle des textes, en pourcentage (80 a 160 %,
     * pas de 5 %). N'agit que si [textSize] vaut
     * [TEXT_SIZE_MANUAL] ; tant qu'elle n'est pas choisie, le
     * comportement historique (niveaux + compensation auto)
     * est strictement inchange.
     */
    var textSizeManualPercent: Int
        get() = normalizeManualPercent(sp.getInt("textSizeManualPercent", 100))
        set(v) = sp.edit()
            .putInt("textSizeManualPercent", normalizeManualPercent(v)).apply()

    /** Facteur de police effectif du reglage, manuel compris. */
    fun textScaleFactor(): Float =
        textScaleFactor(textSize, textSizeManualPercent)

    /**
     * Mode jour/nuit : 0 = automatique selon l'heure (défaut),
     * 1 = jour forcé, 2 = nuit forcée. Voir DayNight.
     */
    var dayNightMode: Int
        get() = sp.getInt("dayNightMode", 0).coerceIn(0, 2)
        set(v) = sp.edit().putInt("dayNightMode", v.coerceIn(0, 2)).apply()

    /** Début de la nuit automatique, minutes depuis minuit (22 h). */
    var nightStartMinutes: Int
        get() = sp.getInt("nightStartMinutes", 22 * 60).coerceIn(0, 1439)
        set(v) = sp.edit()
            .putInt("nightStartMinutes", v.coerceIn(0, 1439)).apply()

    /** Début du jour automatique, minutes depuis minuit (7 h). */
    var dayStartMinutes: Int
        get() = sp.getInt("dayStartMinutes", 7 * 60).coerceIn(0, 1439)
        set(v) = sp.edit()
            .putInt("dayStartMinutes", v.coerceIn(0, 1439)).apply()

    /**
     * Calendrier sur l'accueil : 0 = désactivé (défaut, rendu
     * historique inchangé), 1 = à la place des boutons de
     * raccourcis, 2 = à la place des jauges de ressources.
     * Simple calendrier de dates, aucune permission calendrier
     * système ni événement personnel.
     */
    var homeCalendar: Int
        get() = sp.getInt("homeCalendar", 0).coerceIn(0, 2)
        set(v) = sp.edit().putInt("homeCalendar", v.coerceIn(0, 2)).apply()

    var leftAction: String
        get() = sp.getString("leftAction", ACTION_MENU) ?: ACTION_MENU
        set(v) = sp.edit().putString("leftAction", v).apply()

    var rightAction: String
        get() = sp.getString("rightAction", ACTION_CONTACTS) ?: ACTION_CONTACTS
        set(v) = sp.edit().putString("rightAction", v).apply()

    /**
     * Codes physiques des touches programmables appris sur l'appareil
     * (0 = non appris). Les codes varient selon les modèles de Keitai :
     * certains envoient SOFT_LEFT/RIGHT ou F1/F2, d'autres des codes
     * constructeur, parfois KEYCODE_UNKNOWN avec seulement un scanCode.
     */
    var leftKeyCode: Int
        get() = sp.getInt("leftKeyCode", 0)
        set(v) = sp.edit().putInt("leftKeyCode", v).apply()

    var leftScanCode: Int
        get() = sp.getInt("leftScanCode", 0)
        set(v) = sp.edit().putInt("leftScanCode", v).apply()

    var rightKeyCode: Int
        get() = sp.getInt("rightKeyCode", 0)
        set(v) = sp.edit().putInt("rightKeyCode", v).apply()

    var rightScanCode: Int
        get() = sp.getInt("rightScanCode", 0)
        set(v) = sp.edit().putInt("rightScanCode", v).apply()

    fun clearLearnedSoftKeys() {
        sp.edit()
            .putInt("leftKeyCode", 0).putInt("leftScanCode", 0)
            .putInt("rightKeyCode", 0).putInt("rightScanCode", 0)
            .apply()
    }

    /**
     * Une fois apprises, les touches réelles font foi : les codes standards
     * ne sont plus consultés, sinon un code standard d'un côté (par exemple
     * F1 appris comme touche droite) serait capté par l'autre côté, vérifié
     * en premier dans les écrans.
     */
    fun isLeftSoftKey(event: KeyEvent): Boolean =
        if (leftKeyCode != 0 || leftScanCode != 0) {
            matchesLearned(event, leftKeyCode, leftScanCode)
        } else {
            event.keyCode == KeyEvent.KEYCODE_SOFT_LEFT ||
                event.keyCode == KeyEvent.KEYCODE_F1
        }

    fun isRightSoftKey(event: KeyEvent): Boolean =
        if (rightKeyCode != 0 || rightScanCode != 0) {
            matchesLearned(event, rightKeyCode, rightScanCode)
        } else {
            event.keyCode == KeyEvent.KEYCODE_SOFT_RIGHT ||
                event.keyCode == KeyEvent.KEYCODE_F2
        }

    private fun matchesLearned(event: KeyEvent, keyCode: Int, scanCode: Int): Boolean {
        // Une touche de navigation apprise par erreur bloquerait
        // l'interface : on l'ignore et on retombe sur le comportement sûr.
        if (keyCode in DANGEROUS_KEYS) return false
        if (keyCode == 0 || keyCode == KeyEvent.KEYCODE_UNKNOWN) {
            return scanCode != 0 && event.scanCode == scanCode
        }
        if (event.keyCode != keyCode) return false
        // Deux touches physiques peuvent partager le même keyCode et ne se
        // distinguer que par leur scanCode : quand il a été appris, il doit
        // aussi correspondre, sinon la touche droite déclencherait
        // l'action de la gauche (vérifiée en premier).
        return scanCode == 0 || event.scanCode == 0 || event.scanCode == scanCode
    }

    /** "retro", "solid", "image" ou "system". Écriture synchrone :
     *  le choix doit survivre à un redémarrage immédiat du launcher. */
    var wallpaperMode: String
        get() = sp.getString("wallpaperMode", "retro") ?: "retro"
        set(v) { sp.edit().putString("wallpaperMode", v).commit() }

    /** "fill", "fit" ou "center" */
    var wallpaperFit: String
        get() = sp.getString("wallpaperFit", "fill") ?: "fill"
        set(v) = sp.edit().putString("wallpaperFit", v).apply()

    var wallpaperColor: Int
        get() = sp.getInt("wallpaperColor", 0xFF0B2A4A.toInt())
        set(v) = sp.edit().putInt("wallpaperColor", v).apply()

    /** Package du pack d'icônes, "" = icônes originales. */
    var iconPack: String
        get() = sp.getString("iconPack", "") ?: ""
        set(v) = sp.edit().putString("iconPack", v).apply()

    fun favorites(): List<String> = readList("favorites")
    fun setFavorites(list: List<String>) = writeList("favorites", list)


    fun appOrder(): List<String> = readList("appOrder")
    fun setAppOrder(list: List<String>) = writeList("appOrder", list)

    // Caches de lecture : iconFor() et les adaptateurs relisent ces
    // réglages à chaque icône/ligne ; sans cache, le JSON entier était
    // re-parsé à chaque affichage. Invalidés dès que la valeur brute
    // change (écriture par cette instance ou une autre).
    private val listCache = mutableMapOf<String, Pair<String, List<String>>>()
    private var customIconsCache: Pair<String, Map<String, String>>? = null
    private var folderMapCache: Pair<String, Map<String, String>>? = null

    /** component -> nom de fichier d'icône personnalisée (dans filesDir/custom_icons). */
    fun customIcon(component: String): String? {
        val raw = sp.getString("customIcons", "{}") ?: "{}"
        val cached = customIconsCache
        val map = if (cached != null && cached.first == raw) {
            cached.second
        } else {
            val obj = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
            val parsed = mutableMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                obj.optString(k).ifEmpty { null }?.let { parsed[k] = it }
            }
            customIconsCache = raw to parsed
            parsed
        }
        return map[component]
    }

    fun setCustomIcon(component: String, fileName: String?) {
        val obj = readObject("customIcons")
        if (fileName == null) obj.remove(component) else obj.put(component, fileName)
        sp.edit().putString("customIcons", obj.toString()).apply()
    }

    /**
     * Icône choisie manuellement dans un pack, par composant :
     * "packageDuPack|nomDuDrawable". Persistée avec le pack d'origine
     * pour rester stable si le pack sélectionné change ensuite.
     */
    fun packIconChoice(component: String): String? {
        val obj = readObject("packIconChoices")
        return if (obj.has(component)) obj.optString(component).ifEmpty { null } else null
    }

    fun setPackIconChoice(component: String, choice: String?) {
        val obj = readObject("packIconChoices")
        if (choice == null) obj.remove(component) else obj.put(component, choice)
        sp.edit().putString("packIconChoices", obj.toString()).apply()
    }

    data class Folder(val id: String, var name: String)

    fun folders(): MutableList<Folder> {
        val arr = readArray("folders")
        val out = mutableListOf<Folder>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isEmpty() || out.any { it.id == id }) continue
            out.add(Folder(id, o.optString("name", L.s(R.string.s_dossier)).take(60)))
        }
        return out
    }

    fun setFolders(folders: List<Folder>) {
        val arr = JSONArray()
        folders.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name)) }
        sp.edit().putString("folders", arr.toString()).apply()
    }

    /** component -> folderId */
    fun folderOf(component: String): String? {
        val obj = readObject("folderMap")
        return if (obj.has(component)) obj.optString(component).ifEmpty { null } else null
    }

    fun setFolderOf(component: String, folderId: String?) {
        val obj = readObject("folderMap")
        if (folderId == null) obj.remove(component) else obj.put(component, folderId)
        sp.edit().putString("folderMap", obj.toString()).apply()
    }

    /**
     * Oublie toutes les références à un package désinstallé : favoris,
     * ordre, dossier, icône personnalisée et touches programmables.
     * Retourne les fichiers d'icônes à supprimer par l'appelant.
     */
    fun forgetPackage(packageName: String): List<String> {
        val prefix = "$packageName/"
        setFavorites(favorites().filterNot { it.startsWith(prefix) })
        setAppOrder(appOrder().filterNot { it.startsWith(prefix) })

        val foldersObj = readObject("folderMap")
        val folderKeys = mutableListOf<String>()
        val folderIterator = foldersObj.keys()
        while (folderIterator.hasNext()) {
            val key = folderIterator.next()
            if (key.startsWith(prefix)) folderKeys.add(key)
        }
        folderKeys.forEach { foldersObj.remove(it) }
        sp.edit().putString("folderMap", foldersObj.toString()).apply()

        val iconsObj = readObject("customIcons")
        val iconFiles = mutableListOf<String>()
        val iconKeys = mutableListOf<String>()
        val iconIterator = iconsObj.keys()
        while (iconIterator.hasNext()) {
            val key = iconIterator.next()
            if (key.startsWith(prefix)) {
                iconKeys.add(key)
                iconsObj.optString(key).ifEmpty { null }?.let { iconFiles.add(it) }
            }
        }
        iconKeys.forEach { iconsObj.remove(it) }
        sp.edit().putString("customIcons", iconsObj.toString()).apply()

        val choicesObj = readObject("packIconChoices")
        val choiceKeys = mutableListOf<String>()
        val choiceIterator = choicesObj.keys()
        while (choiceIterator.hasNext()) {
            val key = choiceIterator.next()
            if (key.startsWith(prefix)) choiceKeys.add(key)
        }
        choiceKeys.forEach { choicesObj.remove(it) }
        sp.edit().putString("packIconChoices", choicesObj.toString()).apply()

        if (leftAction.startsWith(ACTION_APP_PREFIX + prefix)) {
            leftAction = ACTION_MENU
        }
        if (rightAction.startsWith(ACTION_APP_PREFIX + prefix)) {
            rightAction = ACTION_CONTACTS
        }
        return iconFiles
    }

    fun folderMap(): Map<String, String> {
        val raw = sp.getString("folderMap", "{}") ?: "{}"
        val cached = folderMapCache
        if (cached != null && cached.first == raw) return HashMap(cached.second)
        val obj = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
        val out = mutableMapOf<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            out[k] = obj.optString(k)
        }
        folderMapCache = raw to out
        return HashMap(out)
    }

    private fun readList(key: String): List<String> {
        val raw = sp.getString(key, "[]") ?: "[]"
        val cached = listCache[key]
        if (cached != null && cached.first == raw) return cached.second
        val arr = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        val parsed = (0 until arr.length())
            .mapNotNull { arr.optString(it).ifEmpty { null } }
        listCache[key] = raw to parsed
        return parsed
    }

    private fun writeList(key: String, list: List<String>) {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        sp.edit().putString(key, arr.toString()).apply()
    }

    private fun readArray(key: String): JSONArray =
        try { JSONArray(sp.getString(key, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }

    private fun readObject(key: String): JSONObject =
        try { JSONObject(sp.getString(key, "{}") ?: "{}") } catch (_: Exception) { JSONObject() }

    companion object {
        const val ACTION_MENU = "menu"
        const val ACTION_CONTACTS = "contacts"
        const val ACTION_SETTINGS = "settings"
        const val ACTION_PHONE = "phone"
        const val ACTION_MESSAGES = "messages"
        const val ACTION_CAMERA = "camera"
        const val ACTION_MUSIC = "music"
        const val MASCOT_CAT = "cat"
        const val MASCOT_DOG = "dog"
        const val MASCOT_NONE = "none"
        val MASCOT_KINDS = listOf(MASCOT_CAT, MASCOT_DOG, MASCOT_NONE)

        const val ACTION_NOTIFICATIONS = "notifications"
        const val ACTION_APP_PREFIX = "app:"

        const val MAX_TOGGLES = 5

        /** Facteur de police par niveau preset de [textSize]. */
        val TEXT_SCALE_FACTORS = floatArrayOf(0.85f, 1.0f, 1.20f, 1.45f)

        /** Niveau [textSize] de la taille manuelle en pourcentage. */
        const val TEXT_SIZE_MANUAL = 4
        const val TEXT_MANUAL_MIN = 80
        const val TEXT_MANUAL_MAX = 160
        const val TEXT_MANUAL_STEP = 5

        /** Pourcentage manuel borne et aligne sur le pas de 5 %. */
        fun normalizeManualPercent(percent: Int): Int {
            val stepped = ((percent + TEXT_MANUAL_STEP / 2) /
                TEXT_MANUAL_STEP) * TEXT_MANUAL_STEP
            return stepped.coerceIn(TEXT_MANUAL_MIN, TEXT_MANUAL_MAX)
        }

        /** Facteur de police pour un niveau et un pourcentage manuel. */
        fun textScaleFactor(level: Int, manualPercent: Int): Float =
            if (level == TEXT_SIZE_MANUAL) {
                normalizeManualPercent(manualPercent) / 100f
            } else {
                TEXT_SCALE_FACTORS[level.coerceIn(0, 3)]
            }

        /** Catalogue des raccourcis : identifiant -> ressource du libellé. */
        val TOGGLE_CATALOG: List<Pair<String, Int>> = listOf(
            "wifi" to fr.brice.s60launcher.R.string.toggle_wifi,
            "bluetooth" to fr.brice.s60launcher.R.string.toggle_bluetooth,
            "airplane" to fr.brice.s60launcher.R.string.toggle_airplane,
            "data" to fr.brice.s60launcher.R.string.toggle_data,
            "hotspot" to fr.brice.s60launcher.R.string.toggle_hotspot,
            "torch" to fr.brice.s60launcher.R.string.toggle_torch,
            "gps" to fr.brice.s60launcher.R.string.toggle_gps,
            "dnd" to fr.brice.s60launcher.R.string.toggle_dnd,
            "rotation" to fr.brice.s60launcher.R.string.toggle_rotation,
            "brightness" to fr.brice.s60launcher.R.string.toggle_brightness
        )

        val DEFAULT_TOGGLES: List<String> =
            listOf("wifi", "bluetooth", "airplane", "data")

        fun toggleLabel(id: String): String =
            TOGGLE_CATALOG.firstOrNull { it.first == id }
                ?.let { fr.brice.s60launcher.L.s(it.second) } ?: id

        /** Touches qui ne doivent jamais devenir des touches programmables. */
        val DANGEROUS_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_CALL, KeyEvent.KEYCODE_ENDCALL,
            KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_APP_SWITCH,
            KeyEvent.KEYCODE_CAMERA, KeyEvent.KEYCODE_SEARCH
        )

        fun actionLabel(action: String): String = when {
            action == ACTION_MENU -> L.s(R.string.app_label)
            action == ACTION_CONTACTS -> "Contacts"
            action == ACTION_SETTINGS -> L.s(R.string.s_reglages)
            action == ACTION_PHONE -> L.s(R.string.s_telephone)
            action == ACTION_MESSAGES -> "Messages"
            action == ACTION_CAMERA -> L.s(R.string.photo_label)
            action == ACTION_MUSIC -> L.s(R.string.s_musique)
            action == ACTION_NOTIFICATIONS -> "Notifications"
            action.startsWith(ACTION_APP_PREFIX) -> "Application"
            else -> L.s(R.string.app_label)
        }
    }
}
