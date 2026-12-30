package fr.brice.s60launcher.ui

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.media.ExifInterface
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import fr.brice.s60launcher.R
import fr.brice.s60launcher.prefs.Prefs
import java.io.File

/** Palette et fabriques de vues dans l'esprit Symbian S60 : angles droits, bleu profond, texte compact. */
object SymbianUi {

    enum class Style { AERO, WIN95, FLAT, MAC, NATIVE, CYBER, NERV, NOKIA }

    var style: Style = Style.AERO
        private set

    /**
     * Mode nuit effectif (1.7.51), recalculé par refreshTheme()
     * depuis le réglage jour/nuit et l'heure locale. En nuit, la
     * palette de chaque thème est assombrie de façon cohérente
     * (panneaux, barres, sélection, dialogues, fond), le texte
     * passe en blanc doux et la luminosité de fenêtre est plafonnée
     * quand elle suit le système. Le mode jour ne change rien.
     */
    var nightMode: Boolean = false
        private set

    // Fermeture en cascade des écrans internes (menu, réglages,
    // notifications, sélecteur) quand l'utilisateur quitte vers Home ou
    // une application externe : l'écran du dessus pose ce drapeau en se
    // fermant, chaque écran interne dessous se ferme à son tour en
    // reprenant, et l'accueil l'efface. Sans cela, l'écran resté sous
    // celui fermé (menu sous les réglages, par exemple) réapparaît plus
    // tard au-dessus de l'accueil et le Keitai affiche « Another App is
    // running. Display? » à l'appui sur Home.
    var closeInternalScreens = false
    // Palette dérivée de la couleur du fond d'écran par refreshTheme() :
    // fond vert -> barres, panneaux et surbrillances verts, etc.
    var BLUE_DARK = 0xFF071C33.toInt(); private set
    var BLUE = 0xFF0E3A66.toInt(); private set
    var BLUE_MID = 0xFF1B5FA8.toInt(); private set
    var BLUE_LIGHT = 0xFF7FB6E8.toInt(); private set
    var HIGHLIGHT = 0xFF2E7CC4.toInt(); private set
    var HIGHLIGHT_BORDER = 0xFFBFE0FF.toInt(); private set
    var TEXT = Color.WHITE; private set
    var TEXT_DIM = 0xFFC7DCEF.toInt(); private set
    var PANEL = 0xB30A2A4D.toInt(); private set

    // Texte des surfaces internes (sélection D-pad, panneaux, barres) :
    // noir ou blanc selon la luminance réelle des couleurs de surface
    // dérivées du fond, jamais blanc forcé. Un fond jaune donne une
    // surbrillance jaune pâle : le texte y passe en noir. Les couleurs
    // de surface sont en outre ajustées (assombries ou éclaircies)
    // jusqu'à un contraste WCAG d'au moins 4,5:1 sur tout le dégradé.
    var SELECTED_TEXT = Color.WHITE; private set
    var SELECTED_TEXT_DIM = 0xFFF2F2F2.toInt(); private set
    var PANEL_TEXT = Color.WHITE; private set
    var PANEL_TEXT_DIM = 0xFFF2F2F2.toInt(); private set
    var PANEL_FOCUSED_TEXT = Color.WHITE; private set
    var PANEL_FOCUSED_TEXT_DIM = 0xFFF2F2F2.toInt(); private set
    var BAR_TEXT = Color.WHITE; private set
    var BAR_TEXT_DIM = 0xFFF2F2F2.toInt(); private set
    private var selectionColors = intArrayOf(HIGHLIGHT, HIGHLIGHT)
    private var panelColors = intArrayOf(PANEL, PANEL)
    private var panelFocusedColors = intArrayOf(BLUE, BLUE)
    private var barColors = intArrayOf(BLUE_MID, BLUE)

    // Texte posé directement sur le fond d'écran (heure, date, météo,
    // libellés des favoris) : noir ou blanc selon la luminance réelle
    // du fond échantillonnée par refreshTheme(), jamais la couleur du
    // thème seule. HOME_SCRIM est la plaque semi-opaque posée derrière
    // ces zones quand le fond est trop hétérogène pour qu'une seule
    // couleur de texte reste lisible partout ; transparente sinon.
    var HOME_TEXT = Color.WHITE; private set
    var HOME_TEXT_DIM = 0xFFF2F2F2.toInt(); private set
    var HOME_SCRIM = Color.TRANSPARENT; private set
    // Fond globalement clair : les panneaux et voiles semi-transparents
    // sont renforcés pour que leur texte reste lisible dessus.
    var wallpaperIsLight = false; private set
    // Clé du dernier calcul de contraste : l'accueil se reconstruit
    // quand elle change, même si la couleur dominante du fond (donc
    // la palette) n'a pas bougé.
    var homeContrastKey: String? = null; private set

    private var themeBase: Int? = null
    private var pixelFont: Typeface? = null
    // Typeface.create() à chaque texte créé : deux instances suffisent.
    private val sansNormal: Typeface by lazy {
        Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val sansBold: Typeface by lazy {
        Typeface.create("sans-serif", Typeface.BOLD)
    }
    private val condensedNormal: Typeface by lazy {
        Typeface.create("sans-serif-condensed", Typeface.NORMAL)
    }
    private val condensedBold: Typeface by lazy {
        Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }
    // Thème NERV : titres serif gras comprimés mécaniquement
    // (scaleX 0,82 dans text()), données en monospace système.
    // Aucune police tierce embarquée.
    private val serifBold: Typeface by lazy {
        Typeface.create("serif", Typeface.BOLD)
    }
    private val monoNormal: Typeface by lazy {
        Typeface.create("monospace", Typeface.NORMAL)
    }
    private val monoBold: Typeface by lazy {
        Typeface.create("monospace", Typeface.BOLD)
    }

    // Valeurs factuelles du système de design public nerv-ui
    // (TheGreatGildo/nerv-ui, licence MIT) : noir vrai, orange
    // des libellés, vert des données nominales, cyan des
    // fils de fer, rouge réservé aux alertes, acier secondaire.
    // Aucun code, asset, logo, personnage ni texte repris.
    const val NERV_ORANGE = 0xFFFF9830.toInt()
    const val NERV_ORANGE_DIM = 0xFFC87020.toInt()
    const val NERV_ORANGE_HOT = 0xFFFFCC50.toInt()
    const val NERV_GREEN = 0xFF50FF50.toInt()
    const val NERV_GREEN_DIM = 0xFF30BB30.toInt()
    const val NERV_CYAN = 0xFF20F0FF.toInt()
    const val NERV_CYAN_DIM = 0xFF10A0B0.toInt()
    const val NERV_RED = 0xFFFF1E1E.toInt()
    const val NERV_RED_DIM = 0xFFB01212.toInt()
    const val NERV_MINT = 0xFF7DFFB0.toInt()
    const val NERV_STEEL = 0xFFD8D8D0.toInt()
    const val NERV_STEEL_DIM = 0xFF888880.toInt()

    // Thème Cyberpunk, esprit interface technique jaune/noir :
    // jaune vif de sélection, cyan et rouge en accents décalés,
    // cadres coupés. Dessin original, aucun asset, logo, police
    // ni capture d'un jeu.
    const val CYBER_YELLOW = 0xFFFCEE0A.toInt()
    const val CYBER_CYAN = 0xFF00F0FF.toInt()
    const val CYBER_RED = 0xFFFF003C.toInt()
    // État de surbrillance déjà appliqué par vue (évite de recréer les
    // drawables de fond à chaque touche). WeakHashMap : les vues
    // recyclées/détruites ne fuient pas. Thread UI uniquement.
    private val highlightState = java.util.WeakHashMap<View, Int>()
    // Dernier état de libellé d'application appliqué par vue : évite
    // de redémarrer le défilement (marquee) à chaque touche quand
    // ni le nom, ni la largeur, ni la sélection n'ont changé.
    private val appLabelState = java.util.WeakHashMap<TextView, String>()
    // Taille de texte d'origine par libellé ajusté : la réduction
    // mesurée (mot long, bouton étroit) repart toujours de cette
    // base, jamais de la taille déjà réduite au passage précédent.
    private val labelBaseSize = java.util.WeakHashMap<TextView, Float>()
    // Défilement différé par libellé : le texte statique centré
    // s'affiche d'abord, le marquee ne démarre qu'après un délai
    // curseur immobile. Poser le marquee dès la création rendait
    // le nom de la première cellule invisible sur l'appareil
    // (vue sélectionnée avant attachement/mesure, décalage de
    // défilement vide), deux correctifs n'y ont rien changé.
    private val marqueeJobs = java.util.WeakHashMap<TextView, Runnable>()
    private val marqueeHandler =
        android.os.Handler(android.os.Looper.getMainLooper())

    private fun cancelMarquee(label: TextView) {
        marqueeJobs.remove(label)?.let { marqueeHandler.removeCallbacks(it) }
    }

    /**
     * Programme le défilement du nom complet après 1,4 s, seulement
     * si le libellé est toujours attaché, toujours dans le même
     * état (curseur toujours dessus, même nom) ; sinon le texte
     * statique centré reste, toujours visible.
     */
    private fun scheduleMarquee(label: TextView, name: String, state: String) {
        cancelMarquee(label)
        val job = Runnable {
            marqueeJobs.remove(label)
            if (!label.isAttachedToWindow || appLabelState[label] != state) {
                return@Runnable
            }
            label.setSingleLine(true)
            label.ellipsize = android.text.TextUtils.TruncateAt.MARQUEE
            label.marqueeRepeatLimit = -1
            label.isHorizontalFadingEdgeEnabled = true
            label.gravity = Gravity.CENTER_VERTICAL or Gravity.START
            label.scrollX = 0
            label.text = name
            label.isSelected = true
        }
        marqueeJobs[label] = job
        marqueeHandler.postDelayed(job, 1400L)
    }

    /** Vraie police pixel 5x7 embarquée (assets/pixel.ttf). */
    fun pixelTypeface(context: Context): Typeface {
        pixelFont?.let { return it }
        val tf = try {
            Typeface.createFromAsset(context.assets, "pixel.ttf")
        } catch (_: Exception) {
            Typeface.MONOSPACE
        }
        pixelFont = tf
        return tf
    }
    private var retroCache: Bitmap? = null
    private var wallpaperCache: Bitmap? = null
    private var wallpaperCacheKey: String? = null
    private var imageColorCacheKey: String? = null
    private var imageColorCache: Int = 0xFF0E3A66.toInt()

    /**
     * Recalcule la palette depuis le fond choisi. Retourne true si la
     * couleur de base a changé (l'écran doit alors se reconstruire).
     */
    fun refreshTheme(context: Context, prefs: Prefs): Boolean {
        val baseColor = when (prefs.wallpaperMode) {
            "solid" -> prefs.wallpaperColor
            "image" -> dominantImageColor(context)
            "system" -> dominantSystemColor(context)
            else -> 0xFF0E3A66.toInt()
        }
        val newNight = DayNight.isNight(prefs)
        val newStyle = when (prefs.themeStyle) {
            1 -> Style.WIN95
            2 -> Style.FLAT
            3 -> Style.MAC
            4 -> Style.NATIVE
            5 -> Style.CYBER
            6 -> Style.NERV
            7 -> Style.NOKIA
            else -> Style.AERO
        }
        // La clé de contraste suit le fond réel (fichier image, couleur
        // unie, cadrage) : changer de photo pour une autre de même
        // teinte dominante mais claire au lieu de sombre doit quand
        // même recalculer la couleur du texte d'accueil. Pour le fond
        // système, seule la couleur dominante est stable entre deux
        // retours à l'accueil (pas d'identifiant avant l'API 24).
        val contrastKey = when (prefs.wallpaperMode) {
            "solid" -> "solid/${prefs.wallpaperColor}/$newStyle"
            "image" -> {
                val file = wallpaperFile(context)
                if (file.exists()) {
                    "image/${file.lastModified()}/${file.length()}/" +
                        "${prefs.wallpaperFit}/$newStyle"
                } else {
                    "retro/$newStyle"
                }
            }
            "system" -> "system/$baseColor/${prefs.wallpaperFit}/$newStyle"
            else -> "retro/$newStyle"
        } + if (newNight) "/night" else "/day"
        if (baseColor == themeBase && newStyle == style &&
            newNight == nightMode && contrastKey == homeContrastKey
        ) return false
        themeBase = baseColor
        style = newStyle
        nightMode = newNight
        homeContrastKey = contrastKey
        val hsv = FloatArray(3)
        Color.colorToHSV(baseColor, hsv)
        val hue = hsv[0]
        // Fond quasi neutre (noir, gris) : palette grise assortie.
        val sat = if (hsv[1] < 0.12f) 0.08f else hsv[1].coerceIn(0.35f, 0.85f)
        fun shade(saturation: Float, value: Float): Int =
            Color.HSVToColor(floatArrayOf(hue, saturation, value))
        when (style) {
            Style.WIN95 -> {
                // Palette Rétro Bureau authentique, indépendante du fond.
                BLUE_DARK = 0xFF000080.toInt()
                BLUE = 0xFF1084D0.toInt()
                BLUE_MID = 0xFF000080.toInt()
                BLUE_LIGHT = 0xFFC0C0C0.toInt()
                HIGHLIGHT = 0xFF000080.toInt()
                HIGHLIGHT_BORDER = Color.WHITE
                TEXT = Color.BLACK
                TEXT_DIM = 0xFF404040.toInt()
                PANEL = 0xFFC0C0C0.toInt()
            }
            Style.MAC -> {
                // Aqua : métal brossé, panneaux blancs, sélection
                // bleue gel, texte noir. Dessin original, aucun
                // asset ni logo d'un système tiers.
                BLUE_DARK = 0xFF4A5A68.toInt()
                BLUE = 0xFF2E6FD8.toInt()
                BLUE_MID = 0xFF5B9BD5.toInt()
                BLUE_LIGHT = 0xFFD6E4F0.toInt()
                HIGHLIGHT = 0xFF2E6FD8.toInt()
                HIGHLIGHT_BORDER = Color.WHITE
                TEXT = Color.BLACK
                TEXT_DIM = 0xFF555555.toInt()
                PANEL = 0xF2FFFFFF.toInt()
            }
            Style.NATIVE -> {
                // Android stock sobre : neutres sombres, bleu Holo et
                // vert classique en accents, aucun effet glossy. La
                // sélection clavier est quasi blanche (voir itemDrawable),
                // donc impossible à confondre avec un état actif coloré.
                BLUE_DARK = 0xFF121212.toInt()
                BLUE = 0xFF1C1C1C.toInt()
                BLUE_MID = 0xFF33B5E5.toInt()
                BLUE_LIGHT = 0xFF99CC00.toInt()
                HIGHLIGHT = 0xFFF5F5F5.toInt()
                HIGHLIGHT_BORDER = 0xFF33B5E5.toInt()
                TEXT = Color.WHITE
                TEXT_DIM = 0xFFBDBDBD.toInt()
                PANEL = 0xE61E1E1E.toInt()
            }
            Style.CYBER -> {
                // Néon futuriste original : noir bleuté, jaune de
                // sélection, cyan et rouge en accents. Aucun asset,
                // logo ou police d'un jeu ; palette fixe lisible
                // quel que soit le fond choisi par l'utilisateur.
                BLUE_DARK = 0xFF05070A.toInt()
                BLUE = 0xFF0B1118.toInt()
                BLUE_MID = CYBER_CYAN
                BLUE_LIGHT = CYBER_RED
                HIGHLIGHT = CYBER_YELLOW
                HIGHLIGHT_BORDER = CYBER_CYAN
                TEXT = 0xFFF4FBFF.toInt()
                TEXT_DIM = 0xFF8FEFFF.toInt()
                PANEL = 0xE6050A10.toInt()
            }
            Style.NERV -> {
                // Interface technique d'alerte, dessin original :
                // noir, orange de sélection, rouge d'alerte, vert
                // terminal, blanc. Aucun personnage, logo, texte ni
                // asset d'une franchise ; palette fixe lisible quel
                // que soit le fond choisi par l'utilisateur.
                BLUE_DARK = Color.BLACK
                // Rouge alerte dominant (images de référence) :
                // jauges, accents et panneaux teintés rouge,
                // cadres orange, sélection orange texte noir
                // gardée pour la lisibilité du curseur.
                BLUE = 0xFF140505.toInt()
                BLUE_MID = NERV_RED
                BLUE_LIGHT = NERV_ORANGE
                HIGHLIGHT = NERV_ORANGE
                HIGHLIGHT_BORDER = NERV_RED
                TEXT = NERV_STEEL
                TEXT_DIM = NERV_STEEL_DIM
                PANEL = 0xF2140505.toInt()
            }
            Style.NOKIA -> {
                // Classic Nokia, esprit S60 des captures : fond bleu
                // dégradé, panneaux sombres semi-transparents,
                // sélection claire, touches programmables bleues.
                // Dessin original, aucun asset ni icône copiés.
                BLUE_DARK = 0xFF062A5E.toInt()
                BLUE = 0xFF0B4A96.toInt()
                BLUE_MID = 0xFF1B74C9.toInt()
                BLUE_LIGHT = 0xFFBFE2FF.toInt()
                HIGHLIGHT = 0xFFD9EEFF.toInt()
                HIGHLIGHT_BORDER = Color.WHITE
                TEXT = Color.WHITE
                TEXT_DIM = 0xFFCFE6FA.toInt()
                PANEL = 0xB3062448.toInt()
            }
            Style.FLAT -> {
                BLUE_DARK = shade(sat * 0.85f, 0.20f)
                BLUE = shade(sat, 0.38f)
                BLUE_MID = shade(sat, 0.58f)
                BLUE_LIGHT = shade(sat * 0.45f, 0.92f)
                HIGHLIGHT = shade(sat, 0.62f)
                HIGHLIGHT_BORDER = shade(sat * 0.3f, 0.95f)
                TEXT = Color.WHITE
                TEXT_DIM = shade(sat * 0.25f, 0.90f)
                PANEL = (0xE6 shl 24) or (shade(sat, 0.28f) and 0xFFFFFF)
            }
            Style.AERO -> {
                // Verre dépoli sombre façon bureau Aero des
                // captures de référence : teinte du fond conservée,
                // panneaux translucides profonds, bordures lumineuses
                // et sélection brillante. Dessin original, aucun
                // asset ni fond d'écran d'un système tiers.
                BLUE_DARK = shade(sat * 0.95f, 0.17f)
                BLUE = shade(sat, 0.34f)
                BLUE_MID = shade(sat, 0.56f)
                BLUE_LIGHT = shade(sat * 0.45f, 0.94f)
                HIGHLIGHT = shade(sat, 0.62f)
                HIGHLIGHT_BORDER = shade(sat * 0.22f, 0.98f)
                TEXT = Color.WHITE
                TEXT_DIM = shade(sat * 0.28f, 0.94f)
                PANEL = (0x99 shl 24) or (shade(sat, 0.30f) and 0xFFFFFF)
            }
        }
        if (nightMode) applyNightPalette()
        computeHomeContrast(context, prefs)
        computeSurfaceContrast()
        // Ne jamais recycler ces bitmaps : des écrans en arrière-plan
        // (accueil sous les réglages) les affichent encore et Android
        // crashe au dessin d'un bitmap recyclé. On lâche les références,
        // le GC libérera la mémoire native.
        retroCache = null
        wallpaperCache = null; wallpaperCacheKey = null
        return true
    }

    /** Couleur assombrie vers le noir, alpha conservé. */
    private fun nightColor(color: Int, ratio: Float): Int =
        (Color.alpha(color) shl 24) or (mix(color, Color.BLACK, ratio) and 0xFFFFFF)

    /**
     * Palette de nuit, dérivée de celle du thème actif : mêmes
     * teintes, luminosité réduite, texte blanc doux partout (les
     * thèmes clairs Rétro Bureau et Aqua deviennent sombres sans
     * perdre leur identité). La sélection garde assez de couleur
     * pour rester évidente ; computeSurfaceContrast() ajuste
     * ensuite chaque surface jusqu'au contraste lisible.
     */
    private fun applyNightPalette() {
        if (style == Style.NERV) {
            // Nuit NERV : le noir vrai reste, les phosphores
            // baissent d'un cran sans changer de rôle ; le rouge
            // reste réservé aux alertes et pastilles.
            BLUE_MID = NERV_RED_DIM
            BLUE_LIGHT = NERV_ORANGE_DIM
            HIGHLIGHT = NERV_ORANGE_DIM
            HIGHLIGHT_BORDER = NERV_RED_DIM
            TEXT = NERV_STEEL
            TEXT_DIM = NERV_STEEL_DIM
            PANEL = 0xF2080807.toInt()
            return
        }
        BLUE_DARK = nightColor(BLUE_DARK, 0.62f)
        BLUE = nightColor(BLUE, 0.58f)
        BLUE_MID = nightColor(BLUE_MID, 0.45f)
        BLUE_LIGHT = nightColor(BLUE_LIGHT, 0.35f)
        HIGHLIGHT = nightColor(HIGHLIGHT, 0.30f)
        HIGHLIGHT_BORDER = nightColor(HIGHLIGHT_BORDER, 0.25f)
        TEXT = 0xFFE9EFF4.toInt()
        TEXT_DIM = 0xFFB9C6D2.toInt()
        PANEL = (0xF2 shl 24) or (mix(PANEL, Color.BLACK, 0.72f) and 0xFFFFFF)
    }

    /** Luminance relative WCAG d'une couleur (0 = noir, 1 = blanc). */
    private fun relativeLuminance(color: Int): Double {
        fun channel(value: Int): Double {
            val c = value / 255.0
            return if (c <= 0.03928) c / 12.92
            else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(Color.red(color)) +
            0.7152 * channel(Color.green(color)) +
            0.0722 * channel(Color.blue(color))
    }

    /** Contraste WCAG entre deux couleurs opaques (1 à 21). */
    fun contrastRatio(a: Int, b: Int): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun mixAlpha(color: Int, other: Int, ratio: Float): Int {
        fun channel(shift: Int): Int {
            val a = (color shr shift) and 0xFF
            val b = (other shr shift) and 0xFF
            return (a + (b - a) * ratio).toInt().coerceIn(0, 255)
        }
        return (Color.alpha(color) shl 24) or
            (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /** Couleur effective d'une surface semi-transparente sur un fond. */
    private fun composite(color: Int, backdrop: Int): Int {
        val alpha = Color.alpha(color) / 255f
        fun channel(shift: Int): Int {
            val fg = (color shr shift) and 0xFF
            val bg = (backdrop shr shift) and 0xFF
            return (fg * alpha + bg * (1f - alpha)).toInt().coerceIn(0, 255)
        }
        return Color.rgb(channel(16), channel(8), channel(0))
    }

    /**
     * Surface lisible : choisit noir ou blanc selon la luminance des
     * couleurs effectives (dégradé composé sur les fonds possibles),
     * puis assombrit ou éclaircit la surface par pas jusqu'à 4,6:1
     * partout. Retourne les couleurs ajustées et la couleur de texte.
     */
    private fun readableSurface(
        raw: IntArray, backdrops: List<Int>
    ): Pair<IntArray, Int> {
        fun minContrast(colors: IntArray, text: Int): Double =
            colors.flatMap { c -> backdrops.map { composite(c, it) } }
                .minOf { contrastRatio(it, text) }
        var colors = raw.copyOf()
        val blackScore = minContrast(colors, Color.BLACK)
        val whiteScore = minContrast(colors, Color.WHITE)
        val text = if (blackScore >= whiteScore) Color.BLACK else Color.WHITE
        val target = if (text == Color.BLACK) Color.WHITE else Color.BLACK
        var steps = 0
        while (minContrast(colors, text) < 4.6 && steps < 24) {
            colors = colors.map { mixAlpha(it, target, 0.10f) }.toIntArray()
            steps++
        }
        return colors to text
    }

    /** Variante atténuée gardant au moins 4,5:1 sur la surface. */
    private fun dimOnSurface(
        text: Int, colors: IntArray, backdrops: List<Int>
    ): Int {
        for (ratio in floatArrayOf(0.22f, 0.14f, 0.07f)) {
            val dim = mixAlpha(text, colors[0], ratio)
            val worst = colors.flatMap { c -> backdrops.map { composite(c, it) } }
                .minOf { contrastRatio(it, dim) }
            if (worst >= 4.5) return dim
        }
        return text
    }

    /**
     * Couleurs de texte des écrans internes, recalculées à chaque
     * changement de palette : sélection, panneaux (focus ou non) et
     * barres. C'est ce qui manquait à l'écran Notifications : la
     * surbrillance dérivée d'un fond jaune restait claire avec un
     * texte blanc forcé.
     */
    private fun computeSurfaceContrast() {
        // Fonds possibles sous les panneaux semi-transparents : écran
        // interne et, sur l'accueil, photo claire ou sombre.
        val backdrops = listOf(
            screenBackground(),
            if (wallpaperIsLight) Color.WHITE else Color.BLACK
        )
        val selectionRaw = if (nightMode) {
            // Sélection de nuit : couleur du thème assombrie, jamais
            // un aplat clair éblouissant ; readableSurface ajuste
            // jusqu'au contraste et choisit le texte.
            intArrayOf(mix(HIGHLIGHT, Color.WHITE, 0.10f), HIGHLIGHT)
        } else when (style) {
            Style.WIN95 -> intArrayOf(0xFF000080.toInt(), 0xFF000080.toInt())
            Style.MAC -> intArrayOf(
                0xFF9CC8F5.toInt(), 0xFF3A7BD5.toInt(), 0xFF1F5FC0.toInt()
            )
            Style.NATIVE, Style.CYBER, Style.NERV -> intArrayOf(HIGHLIGHT, HIGHLIGHT)
            Style.NOKIA -> intArrayOf(0xFFFFFFFF.toInt(), 0xFFBFE2FF.toInt(), 0xFF8FC8F5.toInt())
            Style.FLAT -> intArrayOf(mix(HIGHLIGHT, Color.WHITE, 0.12f), HIGHLIGHT)
            Style.AERO -> intArrayOf(
                mix(HIGHLIGHT, Color.WHITE, 0.42f),
                HIGHLIGHT,
                mix(HIGHLIGHT, Color.BLACK, 0.18f)
            )
        }
        // Le texte doit contraster avec le rendu réel, pas le seul
        // dégradé : le verre Aero/Aqua/Classic Nokia ajoute un voile
        // blanc (0x59 en haut, reflets diagonaux 0x2E) qui éclaircit
        // la sélection jusqu'au crème de la photo du 30 décembre,
        // où le nom blanc de la première application disparaissait
        // sur tous les thèmes. On soumet donc aussi les variantes
        // voilées au calcul ; readableSurface ajuste le dégradé
        // jusqu'à 4,6:1 sur la variante la plus défavorable.
        // Cyberpunk/NERV : scanlines blanches à 6 %, même principe.
        val selectionEffective = when (style) {
            Style.AERO, Style.MAC, Style.NOKIA ->
                selectionRaw + selectionRaw.map {
                    composite(if (nightMode) 0x2EFFFFFF else 0x59FFFFFF, it)
                }.toIntArray() + selectionRaw.map {
                    composite(if (nightMode) 0x14FFFFFF else 0x2EFFFFFF, it)
                }.toIntArray()
            Style.CYBER, Style.NERV ->
                selectionRaw + selectionRaw.map {
                    composite(0x0FFFFFFF, it)
                }.toIntArray()
            else -> selectionRaw
        }
        val (selAll, selText) =
            readableSurface(selectionEffective, listOf(Color.BLACK))
        // readableSurface a ajusté dégradé et variantes du même pas :
        // on ne garde que le dégradé, désormais assez contrasté
        // même sous le voile de verre.
        val sel = selAll.copyOf(selectionRaw.size)
        selectionColors = sel
        SELECTED_TEXT = selText
        SELECTED_TEXT_DIM =
            dimOnSurface(selText, selAll, listOf(Color.BLACK))

        val panelRaw = if (nightMode) {
            intArrayOf(
                withAlpha(mix(BLUE, Color.WHITE, 0.08f), 0xF2),
                withAlpha(BLUE_DARK, 0xF2)
            )
        } else when (style) {
            Style.MAC -> intArrayOf(
                withAlpha(Color.WHITE, 0xE8),
                withAlpha(0xFFDCE9F5.toInt(), 0xE8)
            )
            Style.WIN95 -> intArrayOf(0xFFC0C0C0.toInt(), 0xFFC0C0C0.toInt())
            Style.NATIVE -> intArrayOf(
                withAlpha(mix(PANEL, Color.WHITE, 0.07f), 0xF2),
                withAlpha(PANEL, 0xF2)
            )
            Style.CYBER -> intArrayOf(
                0xF20A0A0A.toInt(), 0xF2000000.toInt()
            )
            Style.NERV -> intArrayOf(
                0xF20C0C0A.toInt(), 0xF2000000.toInt()
            )
            Style.NOKIA -> intArrayOf(
                withAlpha(0xFF0A3568.toInt(), 0xD9),
                withAlpha(0xFF041E42.toInt(), 0xD9)
            )
            Style.FLAT -> intArrayOf(
                withAlpha(mix(PANEL, Color.WHITE, 0.10f), 0xF2),
                withAlpha(PANEL, 0xF2)
            )
            Style.AERO -> intArrayOf(
                withAlpha(mix(BLUE, Color.WHITE, 0.20f), 0xD9),
                withAlpha(BLUE_DARK, 0xD9)
            )
        }
        val (panel, panelText) = readableSurface(panelRaw, backdrops)
        panelColors = panel
        PANEL_TEXT = panelText
        PANEL_TEXT_DIM = dimOnSurface(panelText, panel, backdrops)

        val focusedRaw = if (nightMode) {
            intArrayOf(
                withAlpha(mix(BLUE_MID, Color.WHITE, 0.10f), 0xF2),
                withAlpha(BLUE, 0xF2)
            )
        } else when (style) {
            Style.MAC -> intArrayOf(
                withAlpha(0xFFEAF3FC.toInt(), 0xEE),
                withAlpha(0xFFB9D2EE.toInt(), 0xEE)
            )
            Style.WIN95 -> intArrayOf(0xFFC0C0C0.toInt(), 0xFFC0C0C0.toInt())
            Style.NATIVE -> intArrayOf(0xFF263238.toInt(), 0xFF263238.toInt())
            Style.CYBER -> intArrayOf(0xFF1A1A05.toInt(), 0xFF101005.toInt())
            Style.NERV -> intArrayOf(0xFF080807.toInt(), 0xFF080807.toInt())
            Style.NOKIA -> intArrayOf(withAlpha(0xFF145A9E.toInt(), 0xE6), withAlpha(0xFF0B4A96.toInt(), 0xE6))
            Style.FLAT -> intArrayOf(mix(BLUE, Color.WHITE, 0.12f), BLUE)
            Style.AERO -> intArrayOf(
                withAlpha(mix(BLUE_MID, Color.WHITE, 0.28f), 0xE6),
                withAlpha(BLUE, 0xE6)
            )
        }
        val (focused, focusedText) = readableSurface(focusedRaw, backdrops)
        panelFocusedColors = focused
        PANEL_FOCUSED_TEXT = focusedText
        PANEL_FOCUSED_TEXT_DIM = dimOnSurface(focusedText, focused, backdrops)

        val barRaw = if (nightMode) {
            intArrayOf(mix(BLUE_DARK, Color.WHITE, 0.12f), BLUE_DARK)
        } else when (style) {
            Style.MAC -> intArrayOf(
                0xFFF8FAFC.toInt(), 0xFFDCE6EF.toInt(), 0xFFAFC0D0.toInt()
            )
            Style.WIN95 -> intArrayOf(0xFFC0C0C0.toInt(), 0xFFC0C0C0.toInt())
            Style.NATIVE -> intArrayOf(
                mix(0xFF161616.toInt(), Color.WHITE, 0.07f), 0xFF161616.toInt()
            )
            Style.CYBER -> intArrayOf(CYBER_YELLOW, CYBER_YELLOW)
            Style.NERV -> intArrayOf(Color.BLACK, Color.BLACK)
            Style.NOKIA -> intArrayOf(0xFF2E8FE0.toInt(), 0xFF0B4A96.toInt(), 0xFF062A5E.toInt())
            Style.FLAT -> intArrayOf(mix(BLUE_DARK, Color.WHITE, 0.10f), BLUE_DARK)
            Style.AERO -> intArrayOf(
                mix(BLUE_DARK, Color.WHITE, 0.24f),
                BLUE_DARK,
                mix(BLUE_DARK, Color.BLACK, 0.38f)
            )
        }
        val (bar, barText) = readableSurface(barRaw, listOf(Color.BLACK))
        barColors = bar
        BAR_TEXT = barText
        BAR_TEXT_DIM = dimOnSurface(barText, bar, listOf(Color.BLACK))
    }

    /**
     * Choisit la couleur du texte d'accueil posé sur le fond.
     *
     * La zone échantillonnée est le haut de l'image (heure, météo,
     * favoris), sur une grille bornée : coût négligeable sur 1 Go.
     * Texte blanc si au moins 90 % des pixels échantillonnés lui
     * donnent un contraste WCAG d'au moins 4,5:1, texte noir dans le
     * cas symétrique. Entre les deux (photo multicolore, fond moyen),
     * aucune couleur seule ne suffit : plaque semi-opaque claire ou
     * sombre selon la luminance moyenne, assez dense pour que le
     * texte garde 4,5:1 même sur le pixel le plus défavorable.
     */
    private fun computeHomeContrast(context: Context, prefs: Prefs) {
        if (style == Style.NERV && prefs.wallpaperMode == "retro") {
            // Fond généré noir vrai : libellés orange, données
            // secondaires acier, aucune plaque nécessaire.
            wallpaperIsLight = false
            HOME_TEXT = if (nightMode) NERV_ORANGE_DIM else NERV_ORANGE
            HOME_TEXT_DIM = NERV_STEEL
            HOME_SCRIM = Color.TRANSPARENT
            return
        }
        if (nightMode) {
            // Le fond est assombri à l'affichage (applyWallpaper) ;
            // texte blanc doux sur plaque sombre semi-opaque, assez
            // dense pour rester lisible même sur une photo claire,
            // sans masquer le fond choisi.
            wallpaperIsLight = false
            HOME_TEXT = 0xFFE9EFF4.toInt()
            HOME_TEXT_DIM = 0xFFC9D6E2.toInt()
            HOME_SCRIM = 0x59000000
            return
        }
        var darkFrac = 1.0
        var lightFrac = 0.0
        var meanLum = 0.0
        fun fromBitmap(bmp: Bitmap) {
            if (bmp.width <= 0 || bmp.height <= 0) return
            // Haut de l'image : c'est là que vivent heure et favoris.
            // Le cadrage réel (crop/fit) déplace un peu la zone, la
            // plaque couvre les cas où l'échantillon serait optimiste.
            val zoneHeight = (bmp.height * 0.45f).toInt().coerceAtLeast(1)
            val stepX = (bmp.width / 48).coerceAtLeast(1)
            val stepY = (zoneHeight / 48).coerceAtLeast(1)
            var dark = 0; var light = 0; var total = 0; var sum = 0.0
            var y = 0
            while (y < zoneHeight) {
                var x = 0
                while (x < bmp.width) {
                    val lum = relativeLuminance(bmp.getPixel(x, y))
                    // Contraste 4,5:1 : blanc si L <= 0,183, noir si
                    // L >= 0,175 (formule WCAG des deux côtés).
                    if (lum <= 0.183) dark++
                    if (lum >= 0.175) light++
                    sum += lum
                    total++
                    x += stepX
                }
                y += stepY
            }
            if (total > 0) {
                darkFrac = dark.toDouble() / total
                lightFrac = light.toDouble() / total
                meanLum = sum / total
            }
        }
        when (prefs.wallpaperMode) {
            "solid" -> {
                val lum = relativeLuminance(prefs.wallpaperColor)
                darkFrac = if (lum <= 0.183) 1.0 else 0.0
                lightFrac = if (lum >= 0.175) 1.0 else 0.0
                meanLum = lum
            }
            "image" -> {
                val file = wallpaperFile(context)
                val bmp = if (file.exists()) decodeSampled(file, 64) else null
                if (bmp != null) {
                    fromBitmap(bmp)
                    bmp.recycle()
                } else {
                    fromBitmap(retroWallpaper(120, 200))
                }
            }
            "system" -> {
                val bmp = (systemWallpaperDrawable(context) as? BitmapDrawable)
                    ?.bitmap
                if (bmp != null) fromBitmap(bmp)
                else fromBitmap(retroWallpaper(120, 200))
            }
            else -> fromBitmap(retroWallpaper(120, 200))
        }
        wallpaperIsLight = lightFrac > 0.5 || meanLum > 0.25
        when {
            darkFrac >= 0.90 -> {
                HOME_TEXT = Color.WHITE
                HOME_TEXT_DIM = 0xFFF2F2F2.toInt()
                HOME_SCRIM = Color.TRANSPARENT
            }
            lightFrac >= 0.90 -> {
                HOME_TEXT = Color.BLACK
                HOME_TEXT_DIM = 0xFF262626.toInt()
                HOME_SCRIM = Color.TRANSPARENT
            }
            meanLum >= 0.20 -> {
                // Fond hétérogène plutôt clair : plaque blanche dense,
                // texte noir. Alpha 0xC2 : même sur un pixel noir, le
                // fond effectif reste assez clair pour 4,5:1.
                HOME_TEXT = Color.BLACK
                HOME_TEXT_DIM = 0xFF262626.toInt()
                HOME_SCRIM = 0xC2FFFFFF.toInt()
            }
            else -> {
                // Fond hétérogène plutôt sombre : plaque noire dense,
                // texte blanc, même garantie sur un pixel blanc.
                HOME_TEXT = Color.WHITE
                HOME_TEXT_DIM = 0xFFF2F2F2.toInt()
                HOME_SCRIM = 0xB8000000.toInt()
            }
        }
    }

    /**
     * Plaque derrière heure/favoris quand le fond est hétérogène.
     * Null quand une couleur de texte seule suffit : l'identité du
     * thème et la photo restent alors intactes.
     */
    fun homeScrimDrawable(): Drawable? {
        if (HOME_SCRIM == Color.TRANSPARENT) return null
        val radius = when (style) {
            Style.WIN95, Style.CYBER, Style.NERV -> 0f
            Style.NATIVE -> 6f
            Style.AERO -> 20f
            Style.NOKIA -> 8f
            else -> 16f
        }
        return if (style == Style.AERO || style == Style.NOKIA || style == Style.MAC) {
            GlassDrawable(
                intArrayOf(
                    withAlpha(mix(HOME_SCRIM, Color.WHITE, 0.18f), Color.alpha(HOME_SCRIM)),
                    HOME_SCRIM
                ),
                radius,
                if (HOME_TEXT == Color.BLACK) 0x66000000.toInt() else 0x99FFFFFF.toInt()
            )
        } else {
            flatDrawable(
                HOME_SCRIM, radius,
                if (HOME_TEXT == Color.BLACK) 0x33000000 else 0x33FFFFFF
            )
        }
    }

    /** Couleur dominante approximative de l'image de fond (moyenne pondérée). */
    private fun dominantImageColor(context: Context): Int {
        val file = wallpaperFile(context)
        if (!file.exists()) return 0xFF0E3A66.toInt()
        val key = "${file.lastModified()}/${file.length()}"
        if (key == imageColorCacheKey) return imageColorCache
        val bmp = decodeSampled(file, 64)
        if (bmp == null) return 0xFF0E3A66.toInt()
        var r = 0.0; var g = 0.0; var b = 0.0; var weight = 0.0
        val stepX = (bmp.width / 32).coerceAtLeast(1)
        val stepY = (bmp.height / 32).coerceAtLeast(1)
        val hsv = FloatArray(3)
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                val pixel = bmp.getPixel(x, y)
                Color.colorToHSV(pixel, hsv)
                // Les pixels colorés et ni trop sombres ni trop clairs
                // représentent mieux la teinte perçue de l'image.
                val w = 0.2 + hsv[1] * (1.0 - kotlin.math.abs(hsv[2] - 0.5f))
                r += Color.red(pixel) * w
                g += Color.green(pixel) * w
                b += Color.blue(pixel) * w
                weight += w
                x += stepX
            }
            y += stepY
        }
        bmp.recycle()
        val color = if (weight > 0) {
            Color.rgb((r / weight).toInt(), (g / weight).toInt(), (b / weight).toInt())
        } else {
            0xFF0E3A66.toInt()
        }
        imageColorCacheKey = key
        imageColorCache = color
        return color
    }

    /** Force le redécodage du fond personnalisé/systeme au prochain
     *  affichage, même si taille et horodatage n'ont pas changé. */
    fun invalidateWallpaperCache() {
        wallpaperCache = null
        wallpaperCacheKey = null
        imageColorCacheKey = null
        systemWallpaperCacheKey = null
    }

    private var systemWallpaperCacheKey: String? = null
    private var systemWallpaperCache: Drawable? = null

    /** Fond d'écran du système, tel que choisi par exemple dans
     *  Datafolder. Null si illisible ou permission absente. */
    fun systemWallpaperDrawable(context: Context): Drawable? {
        return try {
            val manager = WallpaperManager.getInstance(context)
            // getWallpaperId() date de l'API 24 : avant, clé par
            // tranche de 30 s pour ne pas servir un fond périmé
            // après un changement dans Datafolder.
            val id = if (android.os.Build.VERSION.SDK_INT >= 24) {
                try {
                    manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
                } catch (_: Exception) {
                    -1
                }
            } else {
                -1
            }
            val key = if (id >= 0) {
                "system/$id"
            } else {
                "system/legacy/" + (System.currentTimeMillis() / 30000L)
            }
            if (key == systemWallpaperCacheKey) {
                systemWallpaperCache
            } else {
                @Suppress("DEPRECATION")
                val drawable = manager.drawable
                systemWallpaperCache = drawable
                systemWallpaperCacheKey = key
                drawable
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun dominantSystemColor(context: Context): Int {
        val drawable = systemWallpaperDrawable(context) as? BitmapDrawable
            ?: return 0xFF0E3A66.toInt()
        val bmp = drawable.bitmap ?: return 0xFF0E3A66.toInt()
        if (bmp.width <= 0 || bmp.height <= 0) return 0xFF0E3A66.toInt()
        var r = 0.0; var g = 0.0; var b = 0.0; var weight = 0.0
        val stepX = (bmp.width / 32).coerceAtLeast(1)
        val stepY = (bmp.height / 32).coerceAtLeast(1)
        val hsv = FloatArray(3)
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                val pixel = bmp.getPixel(x, y)
                Color.colorToHSV(pixel, hsv)
                val w = 0.2 + hsv[1] * (1.0 - kotlin.math.abs(hsv[2] - 0.5f))
                r += Color.red(pixel) * w
                g += Color.green(pixel) * w
                b += Color.blue(pixel) * w
                weight += w
                x += stepX
            }
            y += stepY
        }
        return if (weight > 0) {
            Color.rgb((r / weight).toInt(), (g / weight).toInt(), (b / weight).toInt())
        } else {
            0xFF0E3A66.toInt()
        }
    }

    fun currentThemeBase(): Int? = themeBase

    /** Fond des écrans secondaires, assorti au thème. */
    fun screenBackground(): Int = if (nightMode) {
        mix(BLUE_DARK, Color.BLACK, 0.35f)
    } else when (style) {
        Style.WIN95 -> 0xFFC0C0C0.toInt()
        Style.MAC -> 0xFFE8EDF2.toInt()
        Style.NATIVE -> 0xFF121212.toInt()
        Style.CYBER -> 0xFF05070A.toInt()
        Style.NERV -> Color.BLACK
        Style.NOKIA -> 0xFF062A5E.toInt()
        else -> BLUE_DARK
    }

    fun overlayColor(): Int = if (nightMode) {
        // Voile du menu App renforcé : le fond assombri ne doit pas
        // concurrencer les libellés la nuit.
        (0xD9 shl 24) or (mix(BLUE_DARK, Color.BLACK, 0.30f) and 0xFFFFFF)
    } else when (style) {
        Style.WIN95 -> 0xE6C0C0C0.toInt()
        Style.MAC -> 0xE6E8EDF2.toInt()
        // Voile du menu App : renforcé sur fond clair, sinon le texte
        // blanc des libellés se perd dans la photo.
        Style.FLAT -> ((if (wallpaperIsLight) 0xB3 else 0x73) shl 24) or
            (BLUE_DARK and 0xFFFFFF)
        Style.NATIVE -> 0xD9121212.toInt()
        Style.CYBER -> 0xE605070A.toInt()
        Style.NERV -> 0xE6000000.toInt()
        Style.NOKIA -> 0xCC062A5E.toInt()
        Style.AERO -> ((if (wallpaperIsLight) 0xB3 else 0x4D) shl 24) or
            (BLUE_DARK and 0xFFFFFF)
    }

    /** Applique la luminosité choisie dans le launcher, sans permission. */
    fun applyBrightness(activity: android.app.Activity, prefs: Prefs) {
        // Toujours écrire la valeur, y compris « Auto » : sinon un écran
        // gardait l'ancienne luminosité forcée après un retour à Auto
        // fait depuis un autre écran.
        val attrs = activity.window.attributes
        attrs.screenBrightness = when {
            // Luminosité choisie dans le launcher : respectée, la
            // palette de nuit fait déjà le travail visuel.
            prefs.brightness >= 0 -> prefs.brightness / 255f
            // Suit le système : plafonnée la nuit, dans la fenêtre
            // du launcher seulement, sans permission.
            nightMode -> 0.40f
            else -> android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        activity.window.attributes = attrs
    }

    /**
     * Fenêtre d'options assortie au thème courant, fond toujours
     * opaque : sur Android 5.1 (SHF34), le windowBackground du thème
     * Dialog.Alert est ignoré et le dialogue devient semi-transparent,
     * illisible sur l'écran derrière. On force donc fond et couleurs
     * de texte à l'affichage, en un seul endroit pour tous les
     * dialogues (About, aide, licences, options, confirmations).
     */
    fun alert(context: Context): android.app.AlertDialog.Builder {
        // Styles jour et nuit séparés : le sélecteur de liste et la
        // couleur de texte des lignes (liste d'états dans
        // res/color) doivent contraster dans les deux modes. Un
        // sélecteur clair (jaune Cyberpunk, orange NERV, bleu pâle
        // Classic Nokia) impose un texte noir sous le curseur,
        // jamais le blanc des lignes au repos.
        val theme = if (nightMode) when (style) {
            Style.WIN95 -> R.style.DialogRetroNight
            Style.MAC -> R.style.DialogAquaNight
            Style.FLAT -> R.style.DialogFlatNight
            Style.NATIVE -> R.style.DialogNativeNight
            Style.CYBER -> R.style.DialogCyberpunkNight
            Style.NERV -> R.style.DialogNervNight
            Style.NOKIA -> R.style.DialogNokiaNight
            Style.AERO -> R.style.DialogAeroNight
        } else when (style) {
            Style.WIN95 -> R.style.DialogRetro
            Style.MAC -> R.style.DialogAqua
            Style.FLAT -> R.style.DialogFlat
            Style.NATIVE -> R.style.DialogNative
            Style.CYBER -> R.style.DialogCyberpunk
            Style.NERV -> R.style.DialogNerv
            Style.NOKIA -> R.style.DialogNokia
            Style.AERO -> R.style.DialogAero
        }
        val background = if (nightMode) {
            mix(BLUE_DARK, Color.BLACK, 0.25f)
        } else when (style) {
            Style.WIN95 -> 0xFFC0C0C0.toInt()
            Style.MAC -> 0xFFE8EDF2.toInt()
            Style.FLAT -> 0xFF1B2A38.toInt()
            Style.NATIVE -> 0xFF212121.toInt()
            Style.CYBER -> 0xFF05070A.toInt()
            Style.NERV -> Color.BLACK
            Style.NOKIA -> 0xFF0A3568.toInt()
            Style.AERO -> 0xFF123F66.toInt()
        }
        val foreground = if (nightMode) {
            0xFFE9EFF4.toInt()
        } else when (style) {
            Style.WIN95, Style.MAC -> Color.BLACK
            else -> Color.WHITE
        }
        return object : android.app.AlertDialog.Builder(context, theme) {
            override fun show(): android.app.AlertDialog {
                val dialog = super.show()
                // Fond opaque (voir ci-dessus) mais coins adoucis et
                // liseré, sauf Rétro Bureau qui garde son carré.
                dialog.window?.setBackgroundDrawable(
                    if (style == Style.AERO || style == Style.MAC || style == Style.NOKIA) {
                        GlassDrawable(
                            intArrayOf(
                                mix(background, Color.WHITE, 0.22f),
                                background,
                                mix(background, Color.BLACK, 0.16f)
                            ),
                            when (style) {
                                Style.AERO -> 20f
                                Style.NOKIA -> 8f
                                else -> 16f
                            },
                            if (foreground == Color.BLACK) {
                                0xFF8FA8BC.toInt()
                            } else {
                                0xCCFFFFFF.toInt()
                            }
                        )
                    } else GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(mix(background, Color.WHITE, 0.08f), background)
                    ).apply {
                        shape = GradientDrawable.RECTANGLE
                        setDither(true)
                        cornerRadius = when (style) {
                            Style.WIN95, Style.CYBER, Style.NERV -> 0f
                            Style.NATIVE -> 8f
                            Style.AERO -> 20f
                            else -> 16f
                        }
                        setStroke(
                            if (style == Style.CYBER || style == Style.NERV) 2 else 1,
                            when {
                                style == Style.CYBER -> CYBER_CYAN
                                style == Style.NERV -> NERV_ORANGE
                                nightMode -> 0xFF3D5266.toInt()
                                foreground == Color.BLACK -> 0xFF9AA6B2.toInt()
                                else -> 0x55FFFFFF
                            }
                        )
                    }
                )
                dialog.window?.decorView?.let { forceTextColor(it, foreground) }
                return dialog
            }
        }
    }

    private fun forceTextColor(view: View, color: Int) {
        // Les lignes de liste gardent leur liste d'états de couleur
        // (res/color) : forcer une couleur plate ici écraserait le
        // texte noir sous le curseur et rendrait la ligne
        // sélectionnée blanche sur sélecteur clair.
        if (view is android.widget.ListView) return
        if (view is TextView) view.setTextColor(color)
        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) forceTextColor(view.getChildAt(i), color)
        }
    }

    /**
     * Libellé d'application (grille, dossiers, favoris), seul point
     * de logique pour les trois surfaces.
     *
     * Au repos, noms d'applications : une seule ligne, rognée avec
     * « ... » si le nom ne tient pas, mesurée à la largeur réelle
     * de la cellule. Pas de deux lignes : le passage deux lignes
     * vers défilement donnait l'impression que l'icône chute.
     * Seul le corps de notification demande [maxLines] = 2.
     *
     * Sous le curseur D-pad ([selected]) : si le nom complet ne
     * tient pas, il défile en marquee sur la même ligne, hauteur
     * et icône immobiles ;
     * (vitesse et délai de départ standards Android, lisibles sur
     * petit écran) ; il revient au tronqué dès que le curseur part.
     * Aucune animation hors sélection : un seul libellé défile à la
     * fois, et seulement celui sous le curseur.
     */
    private fun baseSize(label: TextView): Float =
        labelBaseSize.getOrPut(label) { label.paint.textSize }

    private fun setSizePx(label: TextView, px: Float) {
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px)
    }

    /**
     * Réduit la police juste assez pour que le mot le plus long
     * tienne dans [widthPx] (plancher 72 % de la base, lisible).
     * Sans cela Android casse un mot long en plein milieu
     * (« Notification / s » sur les captures KYY31).
     */
    private fun fitLongestWord(label: TextView, text: String, widthPx: Int) {
        val base = baseSize(label)
        setSizePx(label, base)
        val longest = text.split(Regex("\\s+")).maxOfOrNull {
            label.paint.measureText(it)
        } ?: 0f
        if (longest > widthPx && longest > 0f) {
            val scale = (widthPx / longest).coerceAtLeast(0.72f)
            setSizePx(label, base * scale)
        }
    }

    fun appLabel(
        label: TextView,
        name: String,
        widthDp: Int,
        selected: Boolean = false,
        gravity: Int = Gravity.CENTER,
        // Nom d'application long rogné avec « ... » au repos
        // (demande du 28 décembre) ; le corps de notification
        // garde l'abréviation propre avec un seul point.
        trimSuffix: String = "...",
        maxLines: Int = 1,
        // Grille App : jamais de marquee. Trois correctifs n'ont pas
        // empêché le nom de la première cellule (sélectionnée à
        // l'ouverture, curseur immobile) de disparaître sur
        // l'appareil quand le défilement démarrait ; libellé
        // statique toujours, nom complet dans les options.
        scrolling: Boolean = true
    ) {
        val state = "A|$name|${widthDp}|$selected|${baseSize(label)}|$style|$gravity|$trimSuffix|$maxLines|$scrolling"
        // Cache seulement si le libellé affiche encore quelque
        // chose de statique : un marquee démarré entre-temps
        // (ellipsize MARQUEE) ou un texte vidé par un recyclage
        // doit repasser par la pose statique ci-dessous.
        if (appLabelState[label] == state && label.text.isNotEmpty() &&
            (scrolling || label.ellipsize !=
                android.text.TextUtils.TruncateAt.MARQUEE)
        ) return
        cancelMarquee(label)
        // État toujours en cache, attaché ou non : le texte posé
        // ci-dessous est statique et centré, visible dès la
        // première mesure, y compris première cellule sélectionnée
        // avant attachement. Le défilement différé vérifie
        // l'attachement et cet état avant de démarrer.
        appLabelState[label] = state
        // Marge de mesure : les paddings de cellule et le liseré de
        // sélection mangent quelques dp, le texte mesuré doit tenir
        // dans ce qui reste, pas dans la cellule théorique.
        val widthPx = dp(label.context, (widthDp - 4).coerceAtLeast(24))
        // Hauteur réservée identique au repos et en défilement,
        // pour que ni la cellule ni l'icône ne bougent.
        setSizePx(label, baseSize(label))
        val fm = label.paint.fontMetrics
        label.minHeight =
            ((fm.descent - fm.ascent) * 1.3f * maxLines).toInt() +
                label.paddingTop + label.paddingBottom
        if (maxLines > 1) fitLongestWord(label, name, widthPx)
        // Défilement dès que le nom serait rogné au repos, y compris
        // un mot unique plus large que la cellule malgré la police
        // réduite : tout nom affiché avec le suffixe défile sous le
        // curseur, en entier.
        // Toujours d'abord le texte statique centré, rogné si
        // besoin : visible au repos comme sous le curseur, dès la
        // première cellule. Si le nom complet ne tient pas et que
        // le curseur reste dessus, le défilement démarre après
        // 1,4 s (scheduleMarquee) ; il s'annule dès que le curseur
        // part ou que la cellule est recyclée pour un autre nom.
        label.isSelected = false
        label.isHorizontalFadingEdgeEnabled = false
        label.scrollX = 0
        label.setSingleLine(maxLines == 1)
        label.maxLines = maxLines
        label.ellipsize = null
        label.gravity = gravity
        label.text = abbreviateToFit(name, label.paint, widthPx, trimSuffix, maxLines)
        label.visibility = View.VISIBLE
        label.alpha = 1f
        if (scrolling && selected && maxLines == 1 &&
            !fitsLines(name, label.paint, widthPx, maxLines)
        ) {
            scheduleMarquee(label, name, state)
        }
    }

    private fun lineCount(
        text: String,
        paint: android.text.TextPaint,
        widthPx: Int
    ): Int = android.text.StaticLayout(
        text, paint, widthPx,
        android.text.Layout.Alignment.ALIGN_CENTER, 1f, 0f, false
    ).lineCount

    private fun fitsLines(
        text: String, paint: android.text.TextPaint, widthPx: Int, maxLines: Int
    ): Boolean =
        if (maxLines == 1) paint.measureText(text) <= widthPx
        else lineCount(text, paint, widthPx) <= maxLines &&
            text.split(Regex("\\s+")).all { paint.measureText(it) <= widthPx }

    private fun abbreviateToFit(
        name: String,
        paint: android.text.TextPaint,
        widthPx: Int,
        suffix: String,
        maxLines: Int
    ): String {
        if (fitsLines(name, paint, widthPx, maxLines)) return name
        var low = 1
        var high = name.length
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (fitsLines(name.take(mid).trimEnd() + suffix, paint, widthPx, maxLines)) {
                low = mid
            } else {
                high = mid - 1
            }
        }
        return name.take(low).trimEnd().trimEnd(',', ';', '-') + suffix
    }

    /**
     * Libellé une ligne (interrupteurs accueil, titre musique,
     * titre de notification), même règle que [appLabel] : jamais
     * de « ... ». Police réduite mesurée jusqu'à 70 % pour tenir
     * entier (grande police système comprise) ; au-delà, défilement
     * sous le curseur, sinon abréviation propre avec point.
     * Une éventuelle seconde ligne (« ON »/« OFF ») est conservée.
     */
    fun singleLineLabel(
        label: TextView,
        text: String,
        widthDp: Int,
        selected: Boolean = false,
        gravity: Int = Gravity.CENTER
    ) {
        val state = "S|$text|${widthDp}|$selected|${baseSize(label)}|$style|$gravity"
        if (appLabelState[label] == state) return
        cancelMarquee(label)
        appLabelState[label] = state
        val widthPx = dp(label.context, (widthDp - 4).coerceAtLeast(24))
        val base = baseSize(label)
        setSizePx(label, base)
        val fm = label.paint.fontMetrics
        val lines = text.split("\n")
        label.minHeight =
            ((fm.descent - fm.ascent) * 1.3f * lines.size).toInt() +
                label.paddingTop + label.paddingBottom
        val main = lines.first()
        val rest = lines.drop(1)
        val measured = label.paint.measureText(main)
        when {
            measured <= widthPx -> {
                label.setSingleLine(false)
                label.isSelected = false
                label.scrollX = 0
                label.isHorizontalFadingEdgeEnabled = false
                label.ellipsize = null
                label.maxLines = lines.size
                label.gravity = gravity
                label.text = text
            }
            widthPx / measured >= 0.70f -> {
                setSizePx(label, base * (widthPx / measured))
                label.setSingleLine(false)
                label.isSelected = false
                label.scrollX = 0
                label.isHorizontalFadingEdgeEnabled = false
                label.ellipsize = null
                label.maxLines = lines.size
                label.gravity = gravity
                label.text = text
            }
            else -> {
                // Jamais de marquee immédiat (il décalait le libellé
                // à gauche et pouvait rester vide) : abrégé centré
                // d'abord, défilement différé seulement si le
                // curseur reste sur une ligne unique trop longue.
                setSizePx(label, base * 0.70f)
                label.setSingleLine(false)
                label.isSelected = false
                label.scrollX = 0
                label.isHorizontalFadingEdgeEnabled = false
                label.scrollX = 0
                label.ellipsize = null
                label.maxLines = lines.size
                label.gravity = gravity
                var low = 1
                var high = main.length
                while (low < high) {
                    val mid = (low + high + 1) / 2
                    if (label.paint.measureText(main.take(mid).trimEnd() + ".") <= widthPx) {
                        low = mid
                    } else {
                        high = mid - 1
                    }
                }
                val short = main.take(low).trimEnd().trimEnd(',', ';', '-') + "."
                label.text = (listOf(short) + rest).joinToString("\n")
                if (selected && rest.isEmpty()) {
                    scheduleMarquee(label, main, state)
                }
            }
        }
    }

    /**
     * Libellé de barre (titre, touches programmables, indication
     * centrale) : une seule ligne toujours, hauteur contenue.
     * Sans cela « OK : ouvrir » / « Choisir » passaient sur deux
     * lignes à grande police ou taille de textes Très grande et
     * la barre du bas gonflait. Police réduite mesurée sur la
     * largeur réelle allouée (plancher 60 %, lisible), jamais de
     * troncature sauvage : les libellés de barre sont courts.
     */
    fun barLabel(label: TextView): TextView {
        label.setSingleLine(true)
        label.maxLines = 1
        label.ellipsize = null
        label.setLineSpacing(0f, 1.0f)
        label.setPadding(
            label.paddingLeft, dp(label.context, 1),
            label.paddingRight, dp(label.context, 1)
        )
        baseSize(label)
        label.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            if (right - left > 0) fitBarLabel(label)
        }
        return label
    }

    /** Réajuste un libellé de barre après changement de texte. */
    fun fitBarLabel(label: TextView) {
        val widthPx = label.width - label.paddingLeft - label.paddingRight
        if (widthPx <= 0) return
        val base = baseSize(label)
        setSizePx(label, base)
        val measured = label.paint.measureText(label.text.toString())
        if (measured > widthPx && measured > 0f) {
            val scale = (widthPx / measured).coerceAtLeast(0.60f)
            setSizePx(label, base * scale)
        }
    }

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    /**
     * Pastille de notification assortie au thème, à poser en haut à
     * droite d'une icône. Forme, remplissage, bordure, police et
     * couleur de texte suivent l'identité du thème (ovale verre
     * Aero, carré biseauté Rétro Bureau, cercle plat, gel Aqua,
     * cercle Holo Android natif, rectangle anguleux jaune
     * Cyberpunk, hexagone rouge NERV, rectangle arrondi bleu
     * Classic Nokia), en jour comme en nuit. Contraste du compteur
     * au moins 4,5:1 sur tout le remplissage, vérifié par calcul.
     */
    fun badgeView(context: Context, count: Int): TextView {
        val badge = TextView(context).apply {
            tag = "notification-badge"
            textSize = if (style == Style.WIN95) 9.2f else 10f
            gravity = Gravity.CENTER
            includeFontPadding = true
            typeface = when (style) {
                Style.WIN95 -> pixelTypeface(context)
                Style.NERV -> monoBold
                Style.CYBER -> condensedBold
                else -> sansBold
            }
            paint.isAntiAlias = style != Style.WIN95
            setTextColor(badgeTextColor())
            background = BadgeDrawable(context)
            layoutParams = android.widget.FrameLayout.LayoutParams(
                dp(context, 18), dp(context, 18)
            ).apply { gravity = Gravity.TOP or Gravity.END }
        }
        updateBadge(badge, count)
        return badge
    }

    /** Compteur et taille mesurée d'une pastille recyclée. */
    fun updateBadge(badge: TextView, count: Int) {
        badge.text = if (count > 99) "99+" else count.toString()
        badge.visibility = if (count > 0) View.VISIBLE else View.GONE
        // Mesurée sur son texte réel : à Très grande (ou grande
        // police système), un diamètre fixe rognerait « 99+ » ;
        // un compteur à un chiffre reste une pastille compacte.
        // Marge latérale élargie pour l'hexagone et les coins
        // coupés, dont les pointes mangent la largeur utile.
        val sidePad = when (style) {
            Style.NERV, Style.CYBER -> 12
            else -> 9
        }
        val context = badge.context
        val width = maxOf(
            dp(context, 18),
            badge.paint.measureText(badge.text.toString()).toInt() +
                dp(context, sidePad)
        )
        val fm = badge.paint.fontMetrics
        val height = maxOf(
            dp(context, 18),
            (fm.descent - fm.ascent).toInt() + dp(context, 4)
        )
        val params = badge.layoutParams
        if (params == null || params.width != width ||
            params.height != height
        ) {
            badge.layoutParams =
                android.widget.FrameLayout.LayoutParams(width, height)
                    .apply { gravity = Gravity.TOP or Gravity.END }
        }
    }

    private fun badgeTextColor(): Int = when {
        nightMode && style == Style.NERV -> Color.WHITE
        style == Style.NATIVE && !nightMode -> Color.BLACK
        style == Style.CYBER || style == Style.NERV -> Color.BLACK
        else -> Color.WHITE
    }

    /** Dessin de la pastille selon le thème courant, jour et nuit. */
    private class BadgeDrawable(context: Context) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        private val density = context.resources.displayMetrics.density

        private fun shapePath(b: Rect): Path {
            val left = b.left.toFloat(); val top = b.top.toFloat()
            val right = b.right.toFloat(); val bottom = b.bottom.toFloat()
            val w = b.width().toFloat(); val h = b.height().toFloat()
            return when (SymbianUi.style) {
                Style.WIN95 -> Path().apply {
                    addRect(left, top, right, bottom, Path.Direction.CW)
                }
                Style.NOKIA -> Path().apply {
                    addRoundRect(
                        android.graphics.RectF(left, top, right, bottom),
                        4f * density, 4f * density, Path.Direction.CW
                    )
                }
                Style.CYBER -> {
                    val cut = minOf(5f * density, w / 4f, h / 2f)
                    Path().apply {
                        moveTo(left + cut, top)
                        lineTo(right, top)
                        lineTo(right, bottom - cut)
                        lineTo(right - cut, bottom)
                        lineTo(left, bottom)
                        lineTo(left, top + cut)
                        close()
                    }
                }
                Style.NERV -> {
                    // Hexagone pointes latérales, esprit des
                    // panneaux d'alerte des images de référence.
                    val inset = minOf(w * 0.22f, h * 0.45f)
                    Path().apply {
                        moveTo(left + inset, top)
                        lineTo(right - inset, top)
                        lineTo(right, top + h / 2f)
                        lineTo(right - inset, bottom)
                        lineTo(left + inset, bottom)
                        lineTo(left, top + h / 2f)
                        close()
                    }
                }
                else -> Path().apply {
                    addOval(
                        android.graphics.RectF(left, top, right, bottom),
                        Path.Direction.CW
                    )
                }
            }
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.width() <= 0 || b.height() <= 0) return
            val night = SymbianUi.nightMode
            val fills = when {
                night -> when (SymbianUi.style) {
                    Style.WIN95 -> intArrayOf(0xFF101E42.toInt(), 0xFF101E42.toInt())
                    Style.FLAT -> intArrayOf(0xFFA51F24.toInt(), 0xFFA51F24.toInt())
                    Style.MAC -> intArrayOf(0xFF2E6FD8.toInt(), 0xFF174A8F.toInt())
                    Style.NATIVE -> intArrayOf(0xFF005B7A.toInt(), 0xFF005B7A.toInt())
                    Style.CYBER -> intArrayOf(0xFFD8C90A.toInt(), 0xFFD8C90A.toInt())
                    Style.NERV -> intArrayOf(0xFFB01212.toInt(), 0xFFB01212.toInt())
                    Style.NOKIA -> intArrayOf(0xFF145A9E.toInt(), 0xFF062A5E.toInt())
                    Style.AERO -> intArrayOf(0xFFA8343E.toInt(), 0xFF7A1420.toInt())
                }
                else -> when (SymbianUi.style) {
                    Style.WIN95 -> intArrayOf(0xFFC00000.toInt(), 0xFFC00000.toInt())
                    Style.FLAT -> intArrayOf(0xFFD32F2F.toInt(), 0xFFD32F2F.toInt())
                    Style.MAC -> intArrayOf(0xFFD63A30.toInt(), 0xFFA31515.toInt())
                    Style.NATIVE -> intArrayOf(0xFF33B5E5.toInt(), 0xFF33B5E5.toInt())
                    Style.CYBER -> intArrayOf(0xFFFCEE0A.toInt(), 0xFFFCEE0A.toInt())
                    Style.NERV -> intArrayOf(0xFFFF1E1E.toInt(), 0xFFFF1E1E.toInt())
                    Style.NOKIA -> intArrayOf(0xFF1B74C9.toInt(), 0xFF0B4A96.toInt())
                    Style.AERO -> intArrayOf(0xFFD32F2F.toInt(), 0xFFA31515.toInt())
                }
            }
            val border = when {
                night -> when (SymbianUi.style) {
                    Style.WIN95 -> 0xFF8A97A3.toInt()
                    Style.MAC -> 0xFFB9D2EE.toInt()
                    Style.NATIVE -> 0xFF33B5E5.toInt()
                    Style.CYBER -> 0xFF00A8B5.toInt()
                    Style.NERV -> NERV_ORANGE_DIM
                    Style.NOKIA -> 0xFFBFE2FF.toInt()
                    else -> 0xFFD8DEE4.toInt()
                }
                else -> when (SymbianUi.style) {
                    Style.WIN95 -> Color.WHITE
                    Style.FLAT -> Color.WHITE
                    Style.NATIVE -> 0xFF0B3D4F.toInt()
                    Style.CYBER -> CYBER_CYAN
                    Style.NERV -> NERV_ORANGE
                    else -> Color.WHITE
                }
            }
            val shape = shapePath(b)
            // Cyberpunk : décalage rouge derrière le jaune, comme
            // les cadres décalés du thème.
            if (SymbianUi.style == Style.CYBER) {
                canvas.save()
                canvas.translate(1.5f * density, 1.5f * density)
                paint.style = Paint.Style.FILL
                paint.shader = null
                paint.color = if (night) 0xFF8F0022.toInt() else CYBER_RED
                canvas.drawPath(shape, paint)
                canvas.restore()
            }
            paint.style = Paint.Style.FILL
            paint.shader = LinearGradient(
                0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
                fills, null, Shader.TileMode.CLAMP
            )
            canvas.drawPath(shape, paint)
            paint.shader = null
            // Reflet gel/verre sur la moitié haute, Aero et Aqua.
            if (SymbianUi.style == Style.AERO ||
                SymbianUi.style == Style.MAC
            ) {
                canvas.save()
                canvas.clipPath(shape)
                paint.shader = LinearGradient(
                    0f, b.top.toFloat(),
                    0f, b.top + b.height() * 0.55f,
                    intArrayOf(
                        if (night) 0x38FFFFFF else 0x59FFFFFF,
                        0x00FFFFFF
                    ),
                    null, Shader.TileMode.CLAMP
                )
                canvas.drawRect(
                    b.left.toFloat(), b.top.toFloat(),
                    b.right.toFloat(), b.top + b.height() * 0.55f, paint
                )
                paint.shader = null
                canvas.restore()
            }
            // Bordure rentrée de sa demi-épaisseur : jamais rognée
            // par les bornes de la vue.
            val strokeWidth = when (SymbianUi.style) {
                Style.WIN95 -> 2f * density
                Style.CYBER, Style.NERV -> 1.5f * density
                else -> 1.25f * density
            }
            canvas.save()
            canvas.translate(0f, 0f)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = strokeWidth
            paint.color = border
            val inset = strokeWidth / 2f
            val inner = Rect(
                (b.left + inset).toInt(), (b.top + inset).toInt(),
                (b.right - inset).toInt(), (b.bottom - inset).toInt()
            )
            canvas.drawPath(shapePath(inner), paint)
            // Rétro Bureau : liseré intérieur sombre, biseau.
            if (SymbianUi.style == Style.WIN95) {
                paint.strokeWidth = 1f * density
                paint.color = if (night) 0xFF050A18.toInt() else Color.BLACK
                val inner2 = Rect(
                    b.left + (2.5f * density).toInt(),
                    b.top + (2.5f * density).toInt(),
                    b.right - (2.5f * density).toInt(),
                    b.bottom - (2.5f * density).toInt()
                )
                canvas.drawPath(shapePath(inner2), paint)
            }
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            paint.colorFilter = colorFilter
        }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        override fun onBoundsChange(bounds: Rect) { invalidateSelf() }
    }

    fun text(
        context: Context,
        value: String,
        sizeSp: Float,
        color: Int = TEXT,
        bold: Boolean = false,
        gravity: Int = Gravity.START
    ): TextView = TextView(context).apply {
        text = value
        textSize = sizeSp
        setTextColor(color)
        // Marqueur lu par highlightRow/applyPanel/applyBar pour
        // appliquer la variante atténuée adaptée à la surface.
        if (color == TEXT_DIM || color == HOME_TEXT_DIM) tag = "dim-text"
        this.gravity = gravity
        typeface = when {
            style == Style.WIN95 -> pixelTypeface(context)
            style == Style.NERV && bold -> serifBold
            style == Style.NERV -> monoNormal
            style == Style.CYBER ->
                if (bold) condensedBold else condensedNormal
            bold -> sansBold
            else -> sansNormal
        }
        if (style == Style.NERV) {
            // Titres serif comprimés, données mono espacées :
            // signature typographique du repo de référence,
            // réalisée avec les polices système seulement.
            scaleX = if (bold) 0.82f else 1f
            letterSpacing = if (bold) 0.06f else 0.02f
        } else if (style == Style.CYBER) {
            scaleX = if (bold) 0.90f else 1f
            letterSpacing = if (bold) 0.08f else 0.03f
        }
        if (style == Style.WIN95) {
            paint.isAntiAlias = false
            textSize = sizeSp * 0.92f
        } else {
            // Lissage explicite : certaines polices Keitai le
            // désactivent par défaut aux petites tailles.
            paint.isAntiAlias = true
        }
        includeFontPadding = true
        // Certaines polices Keitai ont des métriques très hautes : interligne
        // généreux et marge verticale pour ne jamais rogner les glyphes.
        setLineSpacing(0f, 1.3f)
        setPadding(0, dp(context, 3), 0, dp(context, 3))
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (alpha shl 24) or (color and 0xFFFFFF)

    private fun mix(color: Int, other: Int, ratio: Float): Int {
        fun channel(shift: Int): Int {
            val a = (color shr shift) and 0xFF
            val b = (other shr shift) and 0xFF
            return (a + (b - a) * ratio).toInt().coerceIn(0, 255)
        }
        return Color.rgb(channel(16), channel(8), channel(0))
    }

    /** Biseau Rétro Bureau : clair en haut/gauche, sombre en bas/droite. */
    private class BevelDrawable(
        private val fill: Int,
        private val sunken: Boolean = false
    ) : Drawable() {
        private val paint = Paint()
        override fun draw(canvas: Canvas) {
            val b = bounds
            paint.style = Paint.Style.FILL
            paint.color = fill
            canvas.drawRect(b, paint)
            val night = SymbianUi.nightMode
            val light = when {
                night -> if (sunken) 0xFF1A1A1A.toInt() else 0xFF6E7A86.toInt()
                sunken -> 0xFF404040.toInt()
                else -> Color.WHITE
            }
            val mid = when {
                night -> if (sunken) 0xFF3A444E.toInt() else 0xFF55616C.toInt()
                sunken -> 0xFF808080.toInt()
                else -> 0xFFDFDFDF.toInt()
            }
            val dark = when {
                night -> if (sunken) 0xFF8A97A3.toInt() else 0xFF14181C.toInt()
                sunken -> Color.WHITE
                else -> 0xFF404040.toInt()
            }
            val shadow = when {
                night -> if (sunken) 0xFF6E7A86.toInt() else 0xFF2A323A.toInt()
                sunken -> 0xFFDFDFDF.toInt()
                else -> 0xFF808080.toInt()
            }
            paint.color = light
            canvas.drawRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.top + 2f, paint)
            canvas.drawRect(b.left.toFloat(), b.top.toFloat(), b.left + 2f, b.bottom.toFloat(), paint)
            paint.color = mid
            canvas.drawRect(b.left + 2f, b.top + 2f, b.right - 2f, b.top + 4f, paint)
            canvas.drawRect(b.left + 2f, b.top + 2f, b.left + 4f, b.bottom - 2f, paint)
            paint.color = shadow
            canvas.drawRect(b.left + 2f, b.bottom - 4f, b.right - 2f, b.bottom - 2f, paint)
            canvas.drawRect(b.right - 4f, b.top + 2f, b.right - 2f, b.bottom - 2f, paint)
            paint.color = dark
            canvas.drawRect(b.left.toFloat(), b.bottom - 2f, b.right.toFloat(), b.bottom.toFloat(), paint)
            canvas.drawRect(b.right - 2f, b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), paint)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            paint.colorFilter = colorFilter
        }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.OPAQUE
        override fun onBoundsChange(bounds: Rect) { invalidateSelf() }
    }

    /**
     * Panneau anguleux original : coins coupés en diagonale,
     * bordure fine et accent latéral. Utilisé par le thème
     * Cyberpunk sur panneaux, sélection et barres.
     */
    private class AngledDrawable(
        private val colors: IntArray,
        private val stroke: Int,
        private val accent: Int? = null,
        private val cut: Float = 14f,
        private val scanlines: Boolean = false
    ) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        private fun path(b: Rect): Path {
            val c = minOf(cut, b.width() / 4f, b.height() / 2f)
            return Path().apply {
                moveTo(b.left + c, b.top.toFloat())
                lineTo(b.right.toFloat(), b.top.toFloat())
                lineTo(b.right.toFloat(), b.bottom - c)
                lineTo(b.right - c, b.bottom.toFloat())
                lineTo(b.left.toFloat(), b.bottom.toFloat())
                lineTo(b.left.toFloat(), b.top + c)
                close()
            }
        }
        override fun draw(canvas: Canvas) {
            val b = bounds
            val shape = path(b)
            paint.style = Paint.Style.FILL
            paint.shader = LinearGradient(
                0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
                colors, null, Shader.TileMode.CLAMP
            )
            canvas.drawPath(shape, paint)
            paint.shader = null
            if (scanlines) {
                // Scanlines CRT plafonnées à environ 6 % :
                // atmosphère, jamais au prix de la lisibilité.
                canvas.save()
                canvas.clipPath(shape)
                paint.color = 0x0FFFFFFF
                var sy = b.top + 3f
                while (sy < b.bottom) {
                    canvas.drawRect(
                        b.left.toFloat(), sy, b.right.toFloat(), sy + 1f, paint
                    )
                    sy += 6f
                }
                // Repères d'angle techniques, haut-gauche et
                // bas-droite, dans la couleur de bordure.
                paint.color = stroke
                canvas.drawRect(b.left.toFloat(), b.top.toFloat(), b.left + 10f, b.top + 2f, paint)
                canvas.drawRect(b.left.toFloat(), b.top.toFloat(), b.left + 2f, b.top + 10f, paint)
                canvas.drawRect(b.right - 10f, b.bottom - 2f, b.right.toFloat(), b.bottom.toFloat(), paint)
                canvas.drawRect(b.right - 2f, b.bottom - 10f, b.right.toFloat(), b.bottom.toFloat(), paint)
                canvas.restore()
            }
            accent?.let {
                paint.color = it
                val c = minOf(cut, b.width() / 4f, b.height() / 2f)
                val bar = Path().apply {
                    moveTo(b.left.toFloat(), b.top + c)
                    lineTo(b.left + 5f, b.top + c)
                    lineTo(b.left + 5f, b.bottom.toFloat())
                    lineTo(b.left.toFloat(), b.bottom.toFloat())
                    close()
                }
                canvas.save()
                canvas.clipPath(shape)
                canvas.drawPath(bar, paint)
                canvas.restore()
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.color = stroke
            canvas.drawPath(shape, paint)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            paint.colorFilter = colorFilter
        }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        override fun onBoundsChange(bounds: Rect) { invalidateSelf() }
    }


    /**
     * Verre dépoli original façon bureau Aero : dégradé
     * translucide, reflet diagonal, voile brillant sur la moitié
     * haute, bordure lumineuse et liseré intérieur. Aucun asset,
     * logo ni fond d'écran d'un système tiers. La nuit, les
     * reflets baissent pour ne pas éblouir.
     */
    private class GlassDrawable(
        private val colors: IntArray,
        private val radius: Float,
        private val stroke: Int,
        private val strokeWidth: Float = 1.5f,
        private val pinstripe: Boolean = false
    ) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        override fun draw(canvas: Canvas) {
            val b = bounds
            val rect = android.graphics.RectF(
                b.left.toFloat(), b.top.toFloat(),
                b.right.toFloat(), b.bottom.toFloat()
            )
            val shape = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
            paint.style = Paint.Style.FILL
            paint.shader = LinearGradient(
                0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
                colors, null, Shader.TileMode.CLAMP
            )
            canvas.drawPath(shape, paint)
            paint.shader = null
            canvas.save()
            canvas.clipPath(shape)
            val night = SymbianUi.nightMode
            // Voile brillant supérieur, bord bas en courbe douce.
            paint.shader = LinearGradient(
                0f, b.top.toFloat(), 0f, b.top + b.height() * 0.58f,
                intArrayOf(
                    if (night) 0x2EFFFFFF else 0x59FFFFFF,
                    0x00FFFFFF
                ),
                null, Shader.TileMode.CLAMP
            )
            val gloss = Path().apply {
                moveTo(b.left.toFloat(), b.top.toFloat())
                lineTo(b.right.toFloat(), b.top.toFloat())
                lineTo(b.right.toFloat(), b.top + b.height() * 0.30f)
                cubicTo(
                    b.left + b.width() * 0.68f, b.top + b.height() * 0.52f,
                    b.left + b.width() * 0.34f, b.top + b.height() * 0.34f,
                    b.left.toFloat(), b.top + b.height() * 0.48f
                )
                close()
            }
            canvas.drawPath(gloss, paint)
            paint.shader = null
            // Reflets diagonaux, signature des fenêtres en verre.
            paint.color = if (night) 0x14FFFFFF else 0x2EFFFFFF
            for (offset in floatArrayOf(0.58f, 0.78f)) {
                val x = b.left + b.width() * offset
                val w = b.width() * 0.10f
                val streak = Path().apply {
                    moveTo(x, b.bottom.toFloat())
                    lineTo(x + w, b.bottom.toFloat())
                    lineTo(x + w + b.height() * 0.55f, b.top.toFloat())
                    lineTo(x + b.height() * 0.55f, b.top.toFloat())
                    close()
                }
                canvas.drawPath(streak, paint)
            }
            if (pinstripe) {
                // Métal brossé / rayures Aqua, très fines.
                paint.color = if (night) 0x14FFFFFF else 0x1A5A6B7A
                var py = b.top + 2f
                while (py < b.bottom) {
                    canvas.drawRect(b.left.toFloat(), py, b.right.toFloat(), py + 1f, paint)
                    py += 3f
                }
            }
            // Ombre interne basse, relief du verre.
            paint.shader = LinearGradient(
                0f, b.bottom - b.height() * 0.30f, 0f, b.bottom.toFloat(),
                intArrayOf(0x00000000, if (night) 0x33000000 else 0x26000000),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawRect(rect, paint)
            paint.shader = null
            canvas.restore()
            // Bordure lumineuse + liseré intérieur clair.
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = strokeWidth
            paint.color = stroke
            canvas.drawPath(shape, paint)
            if (b.width() > 8 && b.height() > 8) {
                val inner = android.graphics.RectF(
                    rect.left + 2f, rect.top + 2f, rect.right - 2f, rect.bottom - 2f
                )
                paint.strokeWidth = 1f
                paint.color = if (night) 0x33FFFFFF else 0x66FFFFFF
                canvas.drawRoundRect(
                    inner,
                    (radius - 2f).coerceAtLeast(0f),
                    (radius - 2f).coerceAtLeast(0f),
                    paint
                )
            }
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            paint.colorFilter = colorFilter
        }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        override fun onBoundsChange(bounds: Rect) { invalidateSelf() }
    }

    private fun flatDrawable(
        fill: Int,
        radius: Float,
        stroke: Int? = null,
        strokeWidth: Int = 1
    ): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setDither(true)
            setColor(fill)
            if (stroke != null) setStroke(strokeWidth, stroke)
        }

    /**
     * Dégradé vertical lissé, un seul point de fabrication : le
     * dithering évite les bandes visibles sur les écrans Keitai,
     * surtout par-dessus un fond en RGB_565.
     */
    private fun gradientDrawable(
        colors: IntArray,
        radius: Float,
        stroke: Int? = null,
        strokeWidth: Int = 1
    ): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setDither(true)
            if (stroke != null) setStroke(strokeWidth, stroke)
        }

    /**
     * Ombre douce sous un panneau ou une sélection : un calque
     * arrondi semi-transparent décalé vers le bas, dans les bornes
     * de la vue (aucun débordement, aucun clipping). Rétro Bureau
     * n'en reçoit pas : le biseau fait déjà le relief.
     */
    private fun withSoftShadow(drawable: Drawable, radius: Float): Drawable {
        if (style == Style.WIN95 || style == Style.CYBER ||
            style == Style.NERV) return drawable
        val shadow = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setDither(true)
            setColor(0x2E000000)
        }
        // Corps centré dans ses bornes (insets haut/bas égaux) :
        // l'ancien corps décalé de 3 px vers le haut donnait des
        // boutons et panneaux visuellement mal placés dans leur
        // cellule. Seule l'ombre descend, d'1 px.
        return LayerDrawable(arrayOf(shadow, drawable)).apply {
            setLayerInset(0, 2, 2, 2, 0)
            setLayerInset(1, 1, 1, 1, 1)
        }
    }

    /**
     * Coins arrondis d'une icône ou d'une pochette (découpe par
     * l'outline, API 21+). Rétro Bureau garde ses angles droits.
     */
    fun roundCorners(view: View, radiusDp: Int) {
        val radius = if (style == Style.WIN95 || style == Style.CYBER ||
            style == Style.NERV) 0f
        else dp(view.context, radiusDp).toFloat()
        view.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(
                v: View, outline: android.graphics.Outline
            ) {
                outline.setRoundRect(0, 0, v.width, v.height, radius)
            }
        }
        view.clipToOutline = true
    }

    fun barDrawable(): Drawable = when (style) {
        Style.WIN95 -> BevelDrawable(barColors[0])
        Style.NATIVE -> gradientDrawable(barColors, 0f, 0xFF2A2A2A.toInt())
        Style.CYBER -> AngledDrawable(barColors, Color.BLACK, CYBER_RED, 10f, scanlines = true)
        Style.NERV -> AngledDrawable(barColors, NERV_ORANGE, NERV_RED, 6f, scanlines = true)
        Style.FLAT -> gradientDrawable(barColors, 0f)
        Style.MAC -> GlassDrawable(barColors, 0f, 0xFF8A949E.toInt(), pinstripe = true)
        Style.AERO -> GlassDrawable(barColors, 0f, 0x99FFFFFF.toInt())
        Style.NOKIA -> GlassDrawable(barColors, 0f, 0xCCBFE2FF.toInt())
    }

    /** Texte d'une barre (titre, touches programmables) adapté à sa couleur. */
    fun applyBar(view: View) {
        fun apply(v: View) {
            if (v is TextView && v.tag != "notification-badge" && v.tag != "theme-keep") {
                v.setTextColor(if (v.tag == "dim-text") BAR_TEXT_DIM else BAR_TEXT)
            }
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) apply(v.getChildAt(i))
            }
        }
        apply(view)
    }

    fun panelDrawable(focused: Boolean): Drawable {
        val colors = if (focused) panelFocusedColors else panelColors
        val radius = when (style) {
            Style.WIN95 -> 0f
            Style.NATIVE -> 6f
            Style.CYBER, Style.NERV -> 0f
            Style.AERO -> 20f
            Style.NOKIA -> 8f
            else -> 16f
        }
        val body = when (style) {
            Style.WIN95 -> BevelDrawable(colors[0], sunken = focused)
            Style.NATIVE -> gradientDrawable(
                colors, radius,
                if (focused) BLUE_MID else 0xFF333333.toInt(),
                if (focused) 2 else 1
            )
            Style.CYBER -> AngledDrawable(
                colors,
                if (focused) CYBER_YELLOW else CYBER_CYAN,
                if (focused) CYBER_RED else CYBER_YELLOW,
                10f, scanlines = true
            )
            Style.NERV -> AngledDrawable(
                colors,
                if (focused) NERV_ORANGE else NERV_RED_DIM,
                if (focused) NERV_RED else NERV_ORANGE_DIM,
                6f, scanlines = true
            )
            Style.FLAT -> gradientDrawable(
                colors, radius,
                withAlpha(
                    if (focused) PANEL_FOCUSED_TEXT else PANEL_TEXT,
                    if (focused) 0x99 else 0x40
                )
            )
            Style.MAC -> GlassDrawable(
                colors, radius,
                if (focused) 0xFF6FA8DC.toInt() else 0xFF9AA6B2.toInt(),
                if (focused) 2f else 1.5f, pinstripe = true
            )
            Style.AERO -> GlassDrawable(
                colors, radius,
                withAlpha(
                    if (focused) PANEL_FOCUSED_TEXT else PANEL_TEXT,
                    if (focused) 0xE6 else 0x99
                ),
                if (focused) 2f else 1.5f
            )
            Style.NOKIA -> GlassDrawable(
                colors, radius,
                if (focused) Color.WHITE else 0xFF5B9BD5.toInt(),
                if (focused) 2f else 1.5f
            )
        }
        return withSoftShadow(body, radius)
    }

    /**
     * Fond de panneau + texte lisible dessus, focus ou non. À utiliser
     * partout où un panneau contient du texte : le texte suit la
     * luminance du panneau au lieu de rester blanc sur fond clair.
     */
    fun applyPanel(view: View, focused: Boolean) {
        view.background = panelDrawable(focused)
        val main = if (focused) PANEL_FOCUSED_TEXT else PANEL_TEXT
        val dim = if (focused) PANEL_FOCUSED_TEXT_DIM else PANEL_TEXT_DIM
        fun apply(v: View) {
            if (v is TextView && v.tag != "notification-badge" && v.tag != "theme-keep") {
                v.setTextColor(if (v.tag == "dim-text") dim else main)
            }
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) apply(v.getChildAt(i))
            }
        }
        apply(view)
    }

    fun itemDrawable(selected: Boolean): Drawable {
        if (!selected) return flatDrawable(
            Color.TRANSPARENT,
            if (style == Style.CYBER || style == Style.NERV) 0f else 14f
        )
        val radius = when (style) {
            Style.WIN95, Style.CYBER, Style.NERV -> 0f
            Style.NATIVE -> 6f
            Style.MAC -> 12f
            Style.AERO -> 16f
            Style.NOKIA -> 6f
            Style.FLAT -> 14f
        }
        val body = when (style) {
            Style.WIN95 -> flatDrawable(selectionColors[0], 0f)
            Style.NATIVE -> flatDrawable(
                selectionColors[0], radius, HIGHLIGHT_BORDER, 2
            )
            Style.CYBER -> AngledDrawable(
                selectionColors, CYBER_CYAN, CYBER_RED, 12f,
                scanlines = true
            )
            Style.NERV -> AngledDrawable(
                selectionColors, NERV_ORANGE_HOT, Color.BLACK, 6f,
                scanlines = true
            )
            // Bordure dans la couleur du texte de sélection : visible
            // aussi sur une surbrillance claire. Aero et Aqua :
            // sélection en verre brillant, reflet diagonal inclus.
            Style.AERO, Style.MAC, Style.NOKIA -> GlassDrawable(
                selectionColors, radius,
                withAlpha(SELECTED_TEXT, 0xD9), 2f
            )
            else -> gradientDrawable(
                selectionColors, radius,
                withAlpha(SELECTED_TEXT, 0x99),
                2
            )
        }
        return withSoftShadow(body, radius)
    }

    /**
     * Bouton d'activation : sélection au clavier toujours distincte de
     * l'état ON/OFF, dans les trois thèmes.
     */
    fun toggleDrawable(selected: Boolean, on: Boolean): Drawable = when (style) {
        Style.NOKIA -> when {
            selected -> GlassDrawable(selectionColors, 6f, Color.WHITE, 2f)
            on -> GlassDrawable(intArrayOf(0xFF2E8FE0.toInt(), 0xFF0B4A96.toInt()), 6f, 0xFFBFE2FF.toInt())
            else -> GlassDrawable(intArrayOf(0xCC0A3568.toInt(), 0xCC041E42.toInt()), 6f, 0xFF5B9BD5.toInt())
        }
        Style.AERO, Style.MAC -> SliderDrawable(on, selected, style == Style.MAC)
        Style.WIN95 -> when {
            selected -> BevelDrawable(
                if (nightMode) 0xFF101E42.toInt() else 0xFF000080.toInt(),
                sunken = true
            )
            on -> BevelDrawable(
                if (nightMode) 0xFF46525E.toInt() else 0xFFDFDFDF.toInt(),
                sunken = true
            )
            else -> BevelDrawable(
                if (nightMode) 0xFF333D47.toInt() else 0xFFC0C0C0.toInt()
            )
        }
        Style.FLAT -> when {
            selected -> withSoftShadow(
                flatDrawable(
                    if (nightMode) mix(HIGHLIGHT, Color.WHITE, 0.10f)
                    else Color.WHITE,
                    16f
                ),
                16f
            )
            on -> gradientDrawable(
                intArrayOf(mix(HIGHLIGHT, Color.WHITE, 0.15f), HIGHLIGHT), 16f
            )
            else -> flatDrawable(withAlpha(BLUE_DARK, 0xCC), 16f, withAlpha(Color.WHITE, 0x33))
        }
        Style.CYBER -> when {
            selected -> AngledDrawable(
                intArrayOf(HIGHLIGHT, HIGHLIGHT), CYBER_CYAN,
                CYBER_RED, 10f, scanlines = true
            )
            on -> AngledDrawable(
                intArrayOf(0xFF06333D.toInt(), 0xFF041A22.toInt()),
                CYBER_CYAN, CYBER_CYAN, 10f, scanlines = true
            )
            else -> AngledDrawable(
                intArrayOf(0xE60B1118.toInt(), 0xE605070A.toInt()),
                0xFF40515C.toInt(), CYBER_RED, 10f, scanlines = true
            )
        }
        Style.NERV -> when {
            selected -> AngledDrawable(
                intArrayOf(HIGHLIGHT, HIGHLIGHT), NERV_ORANGE_HOT,
                Color.BLACK, 6f, scanlines = true
            )
            on -> AngledDrawable(
                intArrayOf(0xFF2A0606.toInt(), 0xFF140505.toInt()),
                NERV_RED, NERV_ORANGE, 6f, scanlines = true
            )
            else -> AngledDrawable(
                intArrayOf(0xE60C0C0A.toInt(), 0xE6000000.toInt()),
                NERV_STEEL_DIM, NERV_ORANGE_DIM, 6f, scanlines = true
            )
        }
        Style.NATIVE -> when {
            // Sélection quasi blanche, état actif vert : les deux
            // informations restent lisibles séparément.
            selected -> withSoftShadow(
                flatDrawable(HIGHLIGHT, 6f, HIGHLIGHT_BORDER, 2), 6f
            )
            on -> gradientDrawable(
                intArrayOf(0xFF388E3C.toInt(), 0xFF2E7D32.toInt()), 6f, BLUE_LIGHT
            )
            else -> flatDrawable(0xE62A2A2A.toInt(), 6f, 0xFF555555.toInt())
        }
    }

    /**
     * Fond de sélection + texte lisible dessus, dans tous les thèmes.
     * [unselectedColor] : couleur hors sélection, TEXT par défaut ;
     * les favoris de l'accueil passent HOME_TEXT (adaptée au fond).
     */
    /**
     * Texte de sélection forcé depuis la luminance réelle des
     * couleurs de sélection, hors cache et hors palette stockée :
     * sélection claire (jaune Cyberpunk, crème Aero, orange
     * NERV) = texte noir, sélection sombre = texte blanc.
     * Photo SH-02K du 30 décembre : le nom de la première
     * application restait invisible sur le jaune malgré le
     * calcul de palette ; ce garde-fou tranche à chaque appel.
     */
    fun selectedTextForced(): Int {
        val worstBlack = selectionColors.minOf { contrastRatio(it, Color.BLACK) }
        val worstWhite = selectionColors.minOf { contrastRatio(it, Color.WHITE) }
        return if (worstBlack >= worstWhite) Color.BLACK else Color.WHITE
    }

    fun highlightRow(
        view: android.view.View,
        selected: Boolean,
        unselectedColor: Int = TEXT
    ) {
        // Navigation au clavier : seule la sélection change, pas le
        // thème. Ne recréer le drawable et ne retraverser l'arbre que
        // pour les vues dont l'état visuel change vraiment.
        var sig = if (selected) 1 else 0
        sig = sig * 31 + style.ordinal
        sig = sig * 31 + unselectedColor
        sig = sig * 31 + SELECTED_TEXT
        sig = sig * 31 + SELECTED_TEXT_DIM
        sig = sig * 31 + TEXT_DIM
        sig = sig * 31 + selectionColors[0]
        sig = sig * 31 + selectionColors[1]
        sig = sig * 31 + HIGHLIGHT_BORDER
        sig = sig * 31 + if (nightMode) 1 else 0
        // Le cache ne saute que la recréation du drawable, jamais la
        // couleur du texte : un libellé recyclé ou créé avant le
        // dernier calcul de palette gardait sinon son ancienne
        // couleur (blanc sur sélection crème, photo du 30 décembre,
        // première application invisible sur tous les thèmes).
        // L'arbre d'une cellule ou d'une ligne est petit, le
        // parcours à chaque touche reste négligeable.
        if (highlightState[view] != sig) {
            highlightState[view] = sig
            view.background = itemDrawable(selected)
        }
        fun apply(v: android.view.View) {
            if (v is TextView && v.tag != "notification-badge" && v.tag != "theme-keep") {
                val dim = v.tag == "dim-text"
                if (selected) v.setShadowLayer(0f, 0f, 0f, 0)
                v.setTextColor(
                    when {
                        selected && dim ->
                            if (contrastRatio(
                                    selectionColors[0], SELECTED_TEXT_DIM
                                ) >= 4.5
                            ) SELECTED_TEXT_DIM else selectedTextForced()
                        selected -> selectedTextForced()
                        dim && unselectedColor == HOME_TEXT -> HOME_TEXT_DIM
                        dim -> TEXT_DIM
                        else -> unselectedColor
                    }
                )
            }
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) apply(v.getChildAt(i))
            }
        }
        apply(view)
    }

    /** Interrupteur coulissant ON/OFF façon Aqua, pour Aero et Aqua. */
    private class SliderDrawable(
        private val on: Boolean,
        private val selected: Boolean,
        private val mac: Boolean
    ) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        override fun draw(canvas: Canvas) {
            val b = bounds
            val radius = b.height() / 2f
            // Piste
            paint.style = Paint.Style.FILL
            paint.shader = LinearGradient(
                0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
                when {
                    SymbianUi.nightMode && on ->
                        intArrayOf(0xFF2E6B3A.toInt(), 0xFF1E4A28.toInt())
                    SymbianUi.nightMode ->
                        intArrayOf(0xFF3A4A58.toInt(), 0xFF26323E.toInt())
                    on && mac -> intArrayOf(0xFF5AA5EC.toInt(), 0xFF1F5FC0.toInt())
                    on -> intArrayOf(0xFFB6F09C.toInt(), 0xFF37C93F.toInt(), 0xFF0E7A28.toInt())
                    mac -> intArrayOf(0xFF7E8FA0.toInt(), 0xFF54626F.toInt())
                    else -> intArrayOf(0xFF9FB6C9.toInt(), 0xFF3E5A73.toInt())
                },
                null, Shader.TileMode.CLAMP
            )
            // Pas de halo débordant : il décentrait visuellement
            // l'interrupteur dans sa cellule.
            canvas.drawRoundRect(
                b.left.toFloat(), b.top.toFloat(),
                b.right.toFloat(), b.bottom.toFloat(), radius, radius, paint
            )
            paint.shader = null
            // Reflet glossy sur la moitié haute
            paint.color = when {
                SymbianUi.nightMode -> 0x1AFFFFFF
                mac -> 0x33FFFFFF
                else -> 0x59FFFFFF
            }
            canvas.drawRoundRect(
                b.left.toFloat(), b.top.toFloat(),
                b.right.toFloat(), b.top + b.height() * 0.52f,
                radius, radius, paint
            )
            // Bouton coulissant
            val knobR = b.height() * 0.42f
            val knobInset = b.height() * 0.08f
            val knobX = if (on) b.right - knobR - knobInset else b.left + knobR + knobInset
            val knobY = b.centerY().toFloat()
            paint.color = 0x40000000
            canvas.drawCircle(knobX, knobY, knobR, paint)
            paint.shader = LinearGradient(
                0f, knobY - knobR, 0f, knobY + knobR,
                if (SymbianUi.nightMode) {
                    intArrayOf(0xFFB9C6D2.toInt(), 0xFF8A97A3.toInt())
                } else {
                    intArrayOf(Color.WHITE, 0xFFD9DEE2.toInt())
                },
                null, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(knobX, knobY, knobR, paint)
            paint.shader = null
            if (!mac) {
                // Point coloré au centre du bouton + libellé ON/OFF
                paint.color = when {
                    on -> 0xFF0E7A28.toInt()
                    else -> 0xFF3E5A73.toInt()
                }
                canvas.drawCircle(knobX, knobY, knobR * 0.38f, paint)
                paint.color = Color.WHITE
                paint.textSize = b.height() * 0.44f
                paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
                paint.textAlign = Paint.Align.CENTER
                // Texte centré dans la moitié libre, entre bord et bouton.
                val labelX = if (on) (b.left + knobX - knobR) / 2f else (knobX + knobR + b.right) / 2f
                val fm = paint.fontMetrics
                canvas.drawText(
                    if (on) "ON" else "OFF", labelX,
                    knobY - (fm.ascent + fm.descent) / 2f, paint
                )
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = if (selected) 4f else 2f
            paint.color = when {
                selected -> SymbianUi.PANEL_FOCUSED_TEXT
                else -> 0xAA10222E.toInt()
            }
            // Bordure rentrée exactement de sa demi-épaisseur :
            // symétrique sur les quatre côtés, jamais rognée d'un
            // côté plus que de l'autre.
            val inset = paint.strokeWidth / 2f
            canvas.drawRoundRect(
                b.left + inset, b.top + inset,
                b.right - inset, b.bottom - inset,
                radius - inset, radius - inset, paint
            )
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            paint.colorFilter = colorFilter
        }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        override fun onBoundsChange(bounds: Rect) { invalidateSelf() }
    }

    /**
     * Barre de progression musicale lissée : piste et remplissage
     * arrondis assortis au thème, au lieu du rectangle système.
     */
    fun progressDrawable(): Drawable {
        val radius = if (style == Style.WIN95 || style == Style.CYBER ||
            style == Style.NERV) 0f else 6f
        val track = flatDrawable(
            if (nightMode) 0xFF2A343E.toInt() else when (style) {
                Style.WIN95 -> 0xFF808080.toInt()
                Style.MAC -> 0xFFB8C4CC.toInt()
                Style.NATIVE -> 0xFF424242.toInt()
                Style.CYBER -> 0xFF26343E.toInt()
                Style.NERV -> 0xFF22221E.toInt()
                Style.NOKIA -> 0xFF0A3568.toInt()
                else -> 0x66000000
            },
            radius
        )
        val fill = gradientDrawable(
            when {
                nightMode -> intArrayOf(BLUE_MID, BLUE)
                style == Style.WIN95 -> intArrayOf(0xFF000080.toInt(), 0xFF000080.toInt())
                style == Style.MAC -> intArrayOf(0xFF9CC8F5.toInt(), 0xFF3A7BD5.toInt(), 0xFF1F5FC0.toInt())
                style == Style.AERO -> intArrayOf(0xFFD8FFB0.toInt(), 0xFF37C93F.toInt(), 0xFF0E7A28.toInt())
                style == Style.NATIVE -> intArrayOf(0xFF33B5E5.toInt(), 0xFF33B5E5.toInt())
                style == Style.CYBER -> intArrayOf(CYBER_YELLOW, CYBER_YELLOW)
                style == Style.NERV -> intArrayOf(NERV_RED, NERV_RED)
                style == Style.NOKIA -> intArrayOf(0xFFBFE2FF.toInt(), 0xFF2E8FE0.toInt(), 0xFF0B4A96.toInt())
                else -> intArrayOf(BLUE_MID, BLUE_MID)
            },
            radius
        )
        val clip = android.graphics.drawable.ClipDrawable(
            fill, android.view.Gravity.LEFT,
            android.graphics.drawable.ClipDrawable.HORIZONTAL
        )
        return LayerDrawable(arrayOf(track, clip)).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
    }

    fun wallpaperFile(context: Context): File = File(context.filesDir, "wallpaper.img")

    /**
     * Applique le fond choisi. L'image personnalisée, la couleur unie
     * et le fond du système sont toujours prioritaires sur le fond
     * rétro généré du thème : le thème ne fournit un
     * fond que dans le mode "retro".
     */
    fun applyWallpaper(context: Context, prefs: Prefs, imageView: ImageView) {
        // Même fond déjà appliqué à cette vue : ne pas reposer le
        // bitmap (invalidait tout l'écran à chaque retour accueil).
        val appliedKey = when (prefs.wallpaperMode) {
            "solid" -> "solid/${prefs.wallpaperColor}"
            "image" -> {
                val file = wallpaperFile(context)
                if (file.exists()) {
                    "image/${file.lastModified()}/${file.length()}/" +
                        prefs.wallpaperFit
                } else {
                    "retro/$style"
                }
            }
            "system" -> "system/${prefs.wallpaperFit}/" +
                (systemWallpaperDrawable(context)?.hashCode() ?: 0)
            else -> "retro/$style"
        } + if (nightMode) "/night" else "/day"
        if (imageView.tag == appliedKey) return
        imageView.tag = appliedKey
        // Fond respecté mais assombri la nuit : multiplication
        // douce de la luminosité, image et mascotte intactes.
        imageView.colorFilter = if (nightMode) {
            android.graphics.LightingColorFilter(0xFF8C8C8C.toInt(), 0)
        } else {
            null
        }
        when (prefs.wallpaperMode) {
            "system" -> {
                val drawable = systemWallpaperDrawable(context)
                if (drawable != null) {
                    imageView.setBackgroundColor(BLUE_DARK)
                    imageView.scaleType = when (prefs.wallpaperFit) {
                        "fit" -> ImageView.ScaleType.FIT_CENTER
                        "center" -> ImageView.ScaleType.CENTER
                        else -> ImageView.ScaleType.CENTER_CROP
                    }
                    imageView.setImageDrawable(drawable)
                } else {
                    imageView.scaleType = ImageView.ScaleType.CENTER_CROP
                    imageView.setImageBitmap(retroWallpaper(480, 800))
                }
            }
            "solid" -> {
                imageView.setImageDrawable(null)
                imageView.setBackgroundColor(
                    if (nightMode) {
                        mix(prefs.wallpaperColor, Color.BLACK, 0.55f)
                    } else {
                        prefs.wallpaperColor
                    }
                )
            }
            "image" -> {
                val file = wallpaperFile(context)
                val key = if (file.exists())
                    "${file.lastModified()}/${file.length()}" else null
                val bmp = when {
                    key == null -> null
                    key == wallpaperCacheKey -> wallpaperCache
                    // Pas de recycle() de l'ancien fond : un autre écran
                    // peut encore l'afficher (crash au dessin sinon).
                    // 720 : résultat <= 1440 px par dimension, largement
                    // assez pour l'écran 540x960, jusqu'à ~3 Mo de RAM
                    // en moins qu'avec 960 sur une photo 1080x1920.
                    else -> decodeSampled(file, 720).also {
                        // Ne pas mettre un échec en cache : si le
                        // fichier est réparé ou remplacé, le prochain
                        // affichage doit réessayer.
                        if (it != null) {
                            wallpaperCache = it
                            wallpaperCacheKey = key
                        }
                    }
                }
                if (bmp != null) {
                    imageView.setBackgroundColor(BLUE_DARK)
                    imageView.scaleType = when (prefs.wallpaperFit) {
                        "fit" -> ImageView.ScaleType.FIT_CENTER
                        "center" -> ImageView.ScaleType.CENTER
                        else -> ImageView.ScaleType.CENTER_CROP
                    }
                    imageView.setImageBitmap(bmp)
                } else {
                    imageView.scaleType = ImageView.ScaleType.CENTER_CROP
                    imageView.setImageBitmap(retroWallpaper(480, 800))
                }
            }
            else -> {
                imageView.setBackgroundColor(BLUE_DARK)
                imageView.scaleType = ImageView.ScaleType.CENTER_CROP
                imageView.setImageBitmap(retroWallpaper(480, 800))
            }
        }
    }

    fun decodeSampled(file: File, maxDim: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            // Réduction sans plafond bas : une image aux dimensions
            // démesurées doit finir à ~2× maxDim, pas être décodée
            // presque entière (bombe de décompression, OOM sur 1 Go).
            while ((bounds.outWidth / sample > maxDim * 2 ||
                    bounds.outHeight / sample > maxDim * 2) &&
                sample < 1048576
            ) {
                sample *= 2
            }
            val decoded = BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    // Fond d'écran : RGB_565 divise la RAM par deux,
                    // différence invisible sous les panneaux du launcher.
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
            ) ?: return null
            applyExifOrientation(file, decoded)
        } catch (_: Exception) {
            null
        }
    }

    /** Rotation/miroir EXIF des JPEG d'appareil photo, sinon l'image
     *  s'afficherait couchée alors que la galerie la montre droite. */
    private fun applyExifOrientation(file: File, bitmap: Bitmap): Bitmap {
        return try {
            val orientation = ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL ->
                    matrix.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 ->
                    matrix.postRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                    matrix.postScale(1f, -1f)
                }
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    matrix.postRotate(90f); matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_90 ->
                    matrix.postRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    matrix.postRotate(270f); matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_270 ->
                    matrix.postRotate(270f)
                else -> return bitmap
            }
            val rotated = Bitmap.createBitmap(
                bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true
            )
            if (rotated !== bitmap) bitmap.recycle()
            rotated
        } catch (_: Exception) {
            bitmap
        }
    }

    /** Fond rétro généré, décliné selon le thème choisi. */
    fun retroWallpaper(width: Int, height: Int): Bitmap {
        retroCache?.let { if (it.width == width && it.height == height) return it }
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

        when (style) {
            Style.WIN95 -> {
                // Fond Rétro Bureau : ciel sarcelle en bandes, nuages et
                // collines en gros pixels, soleil carré.
                val px = (width / 48f).coerceAtLeast(4f)
                val bands = intArrayOf(
                    0xFF7FC4C4.toInt(), 0xFF4FA8A8.toInt(),
                    0xFF008080.toInt(), 0xFF006666.toInt()
                )
                for (i in bands.indices) {
                    paint.color = bands[i]
                    canvas.drawRect(
                        0f, height * i / bands.size.toFloat(),
                        width.toFloat(), height * (i + 1) / bands.size.toFloat(), paint
                    )
                }
                // Soleil pixel
                paint.color = 0xFFFFE14D.toInt()
                canvas.drawRect(width * 0.72f, height * 0.08f, width * 0.72f + px * 6, height * 0.08f + px * 6, paint)
                paint.color = 0xFFFFF3A6.toInt()
                canvas.drawRect(width * 0.72f + px, height * 0.08f + px, width * 0.72f + px * 5, height * 0.08f + px * 5, paint)
                // Nuages en blocs
                paint.color = Color.WHITE
                fun cloud(cx: Float, cy: Float, scale: Float) {
                    canvas.drawRect(cx, cy, cx + px * 8 * scale, cy + px * 2 * scale, paint)
                    canvas.drawRect(cx + px * 2 * scale, cy - px * 1.5f * scale, cx + px * 6 * scale, cy, paint)
                }
                cloud(width * 0.08f, height * 0.14f, 1f)
                cloud(width * 0.45f, height * 0.24f, 0.75f)
                cloud(width * 0.15f, height * 0.34f, 0.6f)
                // Collines vertes en escalier pixel
                fun hill(baseY: Float, amp: Float, color: Int) {
                    paint.color = color
                    var x = 0f
                    while (x < width) {
                        val t = x / width
                        val y = baseY - kotlin.math.sin(t * Math.PI).toFloat() * amp
                        val snapped = (y / px).toInt() * px
                        canvas.drawRect(x, snapped, x + px, height.toFloat(), paint)
                        x += px
                    }
                }
                hill(height * 0.86f, height * 0.16f, 0xFF2E9E4F.toInt())
                hill(height * 1.02f, height * 0.14f, 0xFF57C93F.toInt())
            }
            Style.MAC -> {
                // Fond Aqua : aqua rayé, halo, gouttelettes.
                paint.shader = LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    intArrayOf(0xFFD8EBFA.toInt(), 0xFF8FC0E8.toInt(), 0xFF3E7CC2.toInt()),
                    floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                paint.shader = null
                paint.color = 0x12FFFFFF
                var y = 0f
                while (y < height) {
                    canvas.drawRect(0f, y, width.toFloat(), y + 2f, paint)
                    y += 6f
                }
                paint.color = 0x30FFFFFF
                canvas.drawCircle(width * 0.5f, height * 0.14f, width * 0.66f, paint)
                // Reflets diagonaux de verre sur le fond Aqua.
                paint.color = 0x1FFFFFFF
                for (offset in floatArrayOf(0.52f, 0.74f)) {
                    val x = width * offset
                    val streak = Path().apply {
                        moveTo(x, height.toFloat())
                        lineTo(x + width * 0.12f, height.toFloat())
                        lineTo(x + width * 0.12f + height * 0.42f, 0f)
                        lineTo(x + height * 0.42f, 0f)
                        close()
                    }
                    canvas.drawPath(streak, paint)
                }
                // Gouttelettes d'eau façon fond Aqua
                val drops = listOf(
                    Triple(0.2f, 0.3f, 0.035f), Triple(0.78f, 0.24f, 0.05f),
                    Triple(0.62f, 0.52f, 0.03f), Triple(0.28f, 0.66f, 0.045f),
                    Triple(0.85f, 0.74f, 0.032f), Triple(0.45f, 0.84f, 0.04f)
                )
                for ((fx, fy, fr) in drops) {
                    val cx = width * fx
                    val cy = height * fy
                    val r = width * fr
                    paint.style = Paint.Style.FILL
                    paint.color = 0x2EFFFFFF.toInt()
                    canvas.drawCircle(cx, cy, r, paint)
                    paint.color = 0x99FFFFFF.toInt()
                    canvas.drawCircle(cx - r * 0.35f, cy - r * 0.4f, r * 0.22f, paint)
                }
                paint.style = Paint.Style.FILL
            }
            Style.NATIVE -> {
                // Fond système sobre : gris très sombre, deux accents
                // discrets bleu/vert, aucun logo ni asset externe. Un
                // fond image ou couleur unie choisi par l'utilisateur
                // reste respecté par applyWallpaper().
                paint.shader = LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    intArrayOf(0xFF2A2A2A.toInt(), 0xFF121212.toInt(), 0xFF0D0D0D.toInt()),
                    floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                paint.shader = null
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2f
                paint.color = 0x2633B5E5
                canvas.drawCircle(width * 0.82f, height * 0.16f, width * 0.42f, paint)
                paint.color = 0x1F99CC00
                canvas.drawCircle(width * 0.12f, height * 0.88f, width * 0.36f, paint)
                paint.style = Paint.Style.FILL
            }
            Style.CYBER -> {
                // Ville néon abstraite et originale : ciel noir,
                // silhouettes géométriques, fenêtres cyan/rouge/jaune,
                // diagonales fines. Aucune capture ni asset de jeu.
                paint.shader = LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    intArrayOf(0xFF05070A.toInt(), 0xFF0A1420.toInt(), 0xFF16070D.toInt()),
                    floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                paint.shader = null
                val buildings = listOf(
                    Triple(0.00f, 0.34f, 0.58f), Triple(0.16f, 0.20f, 0.72f),
                    Triple(0.34f, 0.28f, 0.50f), Triple(0.55f, 0.18f, 0.78f),
                    Triple(0.72f, 0.30f, 0.56f), Triple(0.88f, 0.22f, 0.70f)
                )
                for ((index, b) in buildings.withIndex()) {
                    val left = width * b.first
                    val right = left + width * b.second
                    val top = height * (1f - b.third)
                    paint.color = if (index % 2 == 0) 0xFF081018.toInt() else 0xFF0D1620.toInt()
                    canvas.drawRect(left, top, right, height.toFloat(), paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 1.5f
                    paint.color = if (index % 3 == 0) 0x6600F0FF else 0x55FF003C
                    canvas.drawLine(left, top, right, top, paint)
                    paint.style = Paint.Style.FILL
                    var row = 0
                    while (row < 9) {
                        var col = 0
                        while (col < 4) {
                            if ((row * 7 + col * 3 + index) % 4 != 0) {
                                paint.color = when ((row + col + index) % 5) {
                                    0 -> 0xCCFCEE0A.toInt()
                                    1 -> 0xAAFF003C.toInt()
                                    else -> 0x9900F0FF.toInt()
                                }
                                val wx = left + width * 0.025f + col * width * 0.045f
                                val wy = top + height * 0.035f + row * height * 0.045f
                                if (wx < right - 8f && wy < height - 8f) {
                                    canvas.drawRect(wx, wy, wx + width * 0.018f, wy + 3f, paint)
                                }
                            }
                            col++
                        }
                        row++
                    }
                }
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2f
                paint.color = 0x99FCEE0A.toInt()
                canvas.drawLine(0f, height * 0.30f, width * 0.42f, height * 0.30f, paint)
                paint.color = 0x8800F0FF.toInt()
                canvas.drawLine(width * 0.58f, height * 0.22f, width.toFloat(), height * 0.22f, paint)
                paint.color = 0x66FF003C
                canvas.drawLine(0f, height * 0.92f, width.toFloat(), height * 0.84f, paint)
                // Décalages glitch cyan/rouge et scanlines.
                paint.color = 0x8800F0FF.toInt()
                canvas.drawLine(width * 0.08f, height * 0.46f, width * 0.52f, height * 0.46f, paint)
                paint.color = 0x88FF003C.toInt()
                canvas.drawLine(width * 0.10f, height * 0.475f, width * 0.54f, height * 0.475f, paint)
                paint.style = Paint.Style.FILL
                paint.color = 0x0FFFFFFF
                var scanY = 2f
                while (scanY < height) {
                    canvas.drawRect(0f, scanY, width.toFloat(), scanY + 1f, paint)
                    scanY += 6f
                }
                // Bande diagonale jaune/noir en bas à droite.
                canvas.save()
                canvas.clipRect(width * 0.55f, height * 0.93f, width.toFloat(), height.toFloat())
                var stripe = 0
                while (stripe < 8) {
                    paint.color = if (stripe % 2 == 0) {
                        0xCCFCEE0A.toInt()
                    } else {
                        0xCC000000.toInt()
                    }
                    val sx = width * 0.55f + stripe * width * 0.07f
                    val band = Path().apply {
                        moveTo(sx, height.toFloat())
                        lineTo(sx + width * 0.035f, height.toFloat())
                        lineTo(sx + width * 0.035f + height * 0.07f, height * 0.93f)
                        lineTo(sx + height * 0.07f, height * 0.93f)
                        close()
                    }
                    canvas.drawPath(band, paint)
                    stripe++
                }
                canvas.restore()
            }
            Style.NERV -> {
                // Fond technique original : noir, ondes
                // topographiques vert terminal, hexagones en
                // contour orange/rouge, bandes diagonales d'alerte
                // en bas, cadre fin. Aucun personnage, logo, texte
                // ni asset copié ; un fond choisi par l'utilisateur
                // reste prioritaire (applyWallpaper).
                paint.color = Color.BLACK
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                // Ondes topographiques cyan (fils de fer spatiaux) : courbes de niveau décalées.
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.5f
                for (ring in 0 until 7) {
                    paint.color = if (ring % 2 == 0) 0x447DFFB0 else 0x55FF1E1E
                    val wave = Path()
                    var x = 0f
                    while (x <= width) {
                        val t = x / width
                        val y = height * (0.52f + ring * 0.045f) +
                            kotlin.math.sin(t * 9.0 + ring * 1.3).toFloat() *
                            height * 0.018f
                        if (x == 0f) wave.moveTo(x, y) else wave.lineTo(x, y)
                        x += width / 40f
                    }
                    canvas.drawPath(wave, paint)
                }
                // Hexagones en contour, tailles variées.
                fun hexagon(cx: Float, cy: Float, r: Float, color: Int) {
                    paint.color = color
                    paint.strokeWidth = 2f
                    val hex = Path()
                    for (i in 0 until 6) {
                        val a = Math.toRadians(60.0 * i - 30.0)
                        val hx = cx + (kotlin.math.cos(a) * r).toFloat()
                        val hy = cy + (kotlin.math.sin(a) * r).toFloat()
                        if (i == 0) hex.moveTo(hx, hy) else hex.lineTo(hx, hy)
                    }
                    hex.close()
                    canvas.drawPath(hex, paint)
                }
                // Hexagones rouges pleins, esprit des écrans
                // d'alerte de référence, dessin original.
                fun filledHexagon(cx: Float, cy: Float, r: Float, fill: Int) {
                    paint.style = Paint.Style.FILL
                    paint.color = fill
                    val hex = Path()
                    for (i in 0 until 6) {
                        val a = Math.toRadians(60.0 * i)
                        val hx = cx + (kotlin.math.cos(a) * r).toFloat()
                        val hy = cy + (kotlin.math.sin(a) * r).toFloat()
                        if (i == 0) hex.moveTo(hx, hy) else hex.lineTo(hx, hy)
                    }
                    hex.close()
                    canvas.drawPath(hex, paint)
                    paint.style = Paint.Style.STROKE
                }
                filledHexagon(width * 0.80f, height * 0.18f, width * 0.19f, 0x66FF1E1E)
                filledHexagon(width * 0.14f, height * 0.40f, width * 0.11f, 0x4DFF1E1E)
                filledHexagon(width * 0.88f, height * 0.64f, width * 0.09f, 0x40FF1E1E)
                hexagon(width * 0.80f, height * 0.18f, width * 0.19f, 0xCCFF1E1E.toInt())
                hexagon(width * 0.80f, height * 0.18f, width * 0.12f, 0x99FF9830.toInt())
                hexagon(width * 0.14f, height * 0.40f, width * 0.11f, 0x99FF1E1E.toInt())
                hexagon(width * 0.88f, height * 0.64f, width * 0.09f, 0x80FF9830.toInt())
                // Cadre technique fin et repères d'angle.
                paint.color = 0x66FF9830
                paint.strokeWidth = 2f
                canvas.drawRect(
                    width * 0.04f, height * 0.05f,
                    width * 0.96f, height * 0.95f, paint
                )
                paint.color = 0xAA50FF50.toInt()
                canvas.drawLine(width * 0.04f, height * 0.12f, width * 0.20f, height * 0.12f, paint)
                canvas.drawLine(width * 0.80f, height * 0.88f, width * 0.96f, height * 0.88f, paint)
                // Bandes diagonales d'alerte en bas à gauche.
                paint.style = Paint.Style.FILL
                canvas.save()
                canvas.clipRect(0f, height * 0.90f, width * 0.55f, height.toFloat())
                var stripe = -2
                while (stripe < 8) {
                    paint.color = if (stripe % 2 == 0) {
                        0xCCFF1E1E.toInt()
                    } else {
                        0xCC7DFFB0.toInt()
                    }
                    val sx = stripe * width * 0.09f
                    val band = Path().apply {
                        moveTo(sx, height.toFloat())
                        lineTo(sx + width * 0.045f, height.toFloat())
                        lineTo(sx + width * 0.045f + height * 0.10f, height * 0.90f)
                        lineTo(sx + height * 0.10f, height * 0.90f)
                        close()
                    }
                    canvas.drawPath(band, paint)
                    stripe++
                }
                canvas.restore()
                // Croix de repérage cyan et barres métriques
                // orange/vert en escalier, densité technique.
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.5f
                paint.color = 0x6620F0FF
                for (i in 0 until 5) {
                    val cx = width * (0.14f + i * 0.18f)
                    val cy = height * (0.30f + (i % 2) * 0.22f)
                    canvas.drawLine(cx - 7f, cy, cx + 7f, cy, paint)
                    canvas.drawLine(cx, cy - 7f, cx, cy + 7f, paint)
                }
                paint.style = Paint.Style.FILL
                for (i in 0 until 6) {
                    paint.color = if (i % 2 == 0) {
                        0xAAFF9830.toInt()
                    } else {
                        0x8850FF50.toInt()
                    }
                    val bx = width * 0.86f
                    val by = height * (0.42f + i * 0.045f)
                    canvas.drawRect(bx, by, bx + width * (0.035f + i * 0.008f), by + height * 0.018f, paint)
                }
                // Scanlines CRT (environ 6 %) et vignette de bord.
                paint.color = 0x0FFFFFFF
                var scanY = 2f
                while (scanY < height) {
                    canvas.drawRect(0f, scanY, width.toFloat(), scanY + 1f, paint)
                    scanY += 6f
                }
                paint.color = 0x66000000
                canvas.drawRect(0f, 0f, width * 0.03f, height.toFloat(), paint)
                canvas.drawRect(width * 0.97f, 0f, width.toFloat(), height.toFloat(), paint)
                canvas.drawRect(0f, 0f, width.toFloat(), height * 0.02f, paint)
                canvas.drawRect(0f, height * 0.98f, width.toFloat(), height.toFloat(), paint)
            }
            Style.NOKIA -> {
                // Fond bleu S60 original : dégradé profond, rayons
                // lumineux diagonaux, halo haut et bande sombre bas.
                // Aucun fond, logo ni icône copiés.
                paint.shader = LinearGradient(
                    0f, 0f, width.toFloat(), height.toFloat(),
                    intArrayOf(
                        0xFF2E8FE0.toInt(), 0xFF0B4A96.toInt(),
                        0xFF062A5E.toInt(), 0xFF031A3D.toInt()
                    ),
                    floatArrayOf(0f, 0.42f, 0.78f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                paint.shader = null
                paint.color = 0x33FFFFFF
                canvas.drawCircle(width * 0.82f, height * 0.10f, width * 0.55f, paint)
                paint.color = 0x26FFFFFF
                for (offset in floatArrayOf(0.18f, 0.42f, 0.68f)) {
                    val x = width * offset
                    val ray = Path().apply {
                        moveTo(x, height.toFloat())
                        lineTo(x + width * 0.10f, height.toFloat())
                        lineTo(x + width * 0.10f + height * 0.34f, 0f)
                        lineTo(x + height * 0.34f, 0f)
                        close()
                    }
                    canvas.drawPath(ray, paint)
                }
                paint.color = 0x40031A3D
                canvas.drawRect(0f, height * 0.88f, width.toFloat(), height.toFloat(), paint)
            }
            Style.FLAT -> {
                // Dégradé vertical discret, une seule forme géométrique.
                paint.shader = LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    intArrayOf(BLUE, BLUE_DARK), null, Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                paint.shader = null
                paint.color = withAlpha(Color.WHITE, 0x14)
                canvas.drawCircle(width * 0.85f, height * 0.18f, width * 0.55f, paint)
            }
            Style.AERO -> {
                // Aurora originale : fond turquoise profond, voiles
                // lumineux verts et jaunes en diagonale, rubans
                // courbes translucides et bulles de verre. Esprit des
                // captures Aero, aucun fond ni asset copié.
                paint.shader = LinearGradient(
                    0f, 0f, width.toFloat(), height.toFloat(),
                    intArrayOf(
                        0xFF063A4A.toInt(), 0xFF087A8C.toInt(),
                        0xFF0FA3A3.toInt(), 0xFF37B06B.toInt()
                    ),
                    floatArrayOf(0f, 0.42f, 0.72f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                paint.shader = null
                // Grand voile lumineux diagonal haut-droite.
                paint.color = 0x2EFFFFFF
                val veil = Path().apply {
                    moveTo(width * 0.28f, 0f)
                    lineTo(width.toFloat(), 0f)
                    lineTo(width.toFloat(), height * 0.72f)
                    cubicTo(
                        width * 0.72f, height * 0.46f,
                        width * 0.48f, height * 0.30f,
                        width * 0.28f, 0f
                    )
                    close()
                }
                canvas.drawPath(veil, paint)
                // Rubans Aurora courbes, verts puis jaune-vert bas.
                fun ribbon(
                    y0: Float, amp: Float, thick: Float, color: Int
                ) {
                    paint.color = color
                    val path = Path().apply {
                        moveTo(-width * 0.1f, height * y0)
                        cubicTo(
                            width * 0.30f, height * (y0 - amp),
                            width * 0.58f, height * (y0 + amp),
                            width * 1.1f, height * (y0 - amp * 0.7f)
                        )
                        lineTo(width * 1.1f, height * (y0 - amp * 0.7f + thick))
                        cubicTo(
                            width * 0.58f, height * (y0 + amp + thick),
                            width * 0.30f, height * (y0 - amp + thick),
                            -width * 0.1f, height * (y0 + thick)
                        )
                        close()
                    }
                    canvas.drawPath(path, paint)
                }
                ribbon(0.62f, 0.10f, 0.10f, 0x3346E08A)
                ribbon(0.72f, 0.08f, 0.07f, 0x408FE34D)
                ribbon(0.84f, 0.06f, 0.12f, 0x4DC8E64D)
                ribbon(0.94f, 0.04f, 0.10f, 0x66E8F06B)
                // Reflets diagonaux fins.
                paint.color = 0x26FFFFFF
                for (offset in floatArrayOf(0.42f, 0.62f, 0.84f)) {
                    val x = width * offset
                    val streak = Path().apply {
                        moveTo(x, height.toFloat())
                        lineTo(x + width * 0.07f, height.toFloat())
                        lineTo(x + width * 0.07f + height * 0.38f, 0f)
                        lineTo(x + height * 0.38f, 0f)
                        close()
                    }
                    canvas.drawPath(streak, paint)
                }
                // Bulles de verre, héritage Frutiger.
                val bubbles = listOf(
                    Triple(0.18f, 0.24f, 0.065f),
                    Triple(0.76f, 0.38f, 0.048f),
                    Triple(0.30f, 0.54f, 0.038f),
                    Triple(0.86f, 0.68f, 0.034f)
                )
                for ((fx, fy, fr) in bubbles) {
                    val cx = width * fx
                    val cy = height * fy
                    val r = width * fr
                    paint.style = Paint.Style.FILL
                    paint.color = 0x1AFFFFFF
                    canvas.drawCircle(cx, cy, r, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 1.5f
                    paint.color = 0x66FFFFFF
                    canvas.drawCircle(cx, cy, r, paint)
                    paint.style = Paint.Style.FILL
                    paint.color = 0x99FFFFFF.toInt()
                    canvas.drawCircle(cx - r * 0.35f, cy - r * 0.4f, r * 0.16f, paint)
                }
            }
        }

        retroCache = bmp
        return bmp
    }
}

/**
 * Barres de signal dessinées (pas de glyphes Unicode, mal rendus par
 * certaines polices Keitai). Niveau 0 à 4.
 */
class SignalBarsView(context: Context) : android.view.View(context) {
    var level: Int = 0
        set(value) {
            val v = value.coerceIn(0, 4)
            if (v != field) { field = v; invalidate() }
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(SymbianUi.dp(context, 26), SymbianUi.dp(context, 16))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val barWidth = width / 6f
        for (i in 0 until 4) {
            val barHeight = height * (0.3f + 0.23f * i)
            paint.color = if (i < level && SymbianUi.style == SymbianUi.Style.NERV) SymbianUi.NERV_GREEN else if (i < level && SymbianUi.style == SymbianUi.Style.CYBER) SymbianUi.CYBER_CYAN else if (i < level) SymbianUi.BAR_TEXT else (0x66 shl 24) or (SymbianUi.BAR_TEXT and 0xFFFFFF)
            val left = i * barWidth * 1.5f
            val r = if (SymbianUi.style == SymbianUi.Style.NERV) 0f else barWidth / 2f
            canvas.drawRoundRect(
                left, height - barHeight, left + barWidth,
                height.toFloat(), r, r, paint
            )
        }
        if (level == 0) {
            paint.color = 0xFFFF6B6B.toInt()
            paint.strokeWidth = SymbianUi.dp(context, 2).toFloat()
            canvas.drawLine(0f, height.toFloat(), width.toFloat(), 0f, paint)
        }
    }
}

/** Batterie dessinée : contour, niveau de charge et éclair si en charge. */
class BatteryView(context: Context) : android.view.View(context) {
    var level: Int = -1
        set(value) {
            if (value != field) { field = value; invalidate() }
        }
    var charging: Boolean = false
        set(value) {
            if (value != field) { field = value; invalidate() }
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(SymbianUi.dp(context, 28), SymbianUi.dp(context, 14))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val tipWidth = SymbianUi.dp(context, 3).toFloat()
        val bodyRight = width - tipWidth
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = SymbianUi.dp(context, 1).toFloat()
        paint.color = SymbianUi.BAR_TEXT
        val corner = if (SymbianUi.style == SymbianUi.Style.NERV) 0f else SymbianUi.dp(context, 3).toFloat()
        canvas.drawRoundRect(
            1f, 1f, bodyRight - 1f, height - 1f, corner, corner, paint
        )
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(
            bodyRight, height * 0.3f, width.toFloat(), height * 0.7f,
            corner / 2f, corner / 2f, paint
        )
        if (level >= 0) {
            paint.color = when {
                charging -> 0xFF7FE08A.toInt()
                level <= 15 -> 0xFFFF2A3C.toInt()
                SymbianUi.style == SymbianUi.Style.CYBER -> SymbianUi.CYBER_YELLOW
            SymbianUi.style == SymbianUi.Style.NERV -> SymbianUi.NERV_ORANGE
                else -> SymbianUi.BAR_TEXT
            }
            val innerWidth = (bodyRight - SymbianUi.dp(context, 4)) * level / 100f
            canvas.drawRoundRect(
                SymbianUi.dp(context, 2).toFloat(), SymbianUi.dp(context, 2).toFloat(),
                SymbianUi.dp(context, 2) + innerWidth, height - SymbianUi.dp(context, 2).toFloat(),
                corner / 2f, corner / 2f, paint
            )
        }
        if (charging) {
            paint.color = 0xFF071C33.toInt()
            val cx = bodyRight / 2f
            val path = Path().apply {
                moveTo(cx + 2f, 1f)
                lineTo(cx - 3f, height / 2f)
                lineTo(cx, height / 2f)
                lineTo(cx - 2f, height - 1f)
                lineTo(cx + 3f, height / 2f)
                lineTo(cx, height / 2f)
                close()
            }
            canvas.drawPath(path, paint)
        }
    }
}


/** Barre de valeur (volume, luminosité) adaptée au thème. */
class ValueSliderView(context: android.content.Context) : android.view.View(context) {
    var fraction: Float = 0f
        set(value) {
            val v = if (value.isNaN()) 0f else value.coerceIn(0f, 1f)
            if (v != field) { field = v; invalidate() }
        }
    var highlighted: Boolean = false
        set(value) { if (value != field) { field = value; invalidate() } }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val h = height.toFloat()
        val radius = if (SymbianUi.style == SymbianUi.Style.CYBER ||
            SymbianUi.style == SymbianUi.Style.NERV) 0f else h / 2f
        val track = when {
            SymbianUi.nightMode -> 0xFF2A343E.toInt()
            SymbianUi.style == SymbianUi.Style.WIN95 -> 0xFF808080.toInt()
            SymbianUi.style == SymbianUi.Style.MAC -> 0xFFB8C4CC.toInt()
            SymbianUi.style == SymbianUi.Style.NATIVE -> 0xFF424242.toInt()
            SymbianUi.style == SymbianUi.Style.CYBER -> 0xFF26343E.toInt()
            SymbianUi.style == SymbianUi.Style.NERV -> 0xFF22221E.toInt()
            else -> 0x66000000
        }
        val fill = when {
            SymbianUi.nightMode -> SymbianUi.BLUE_MID
            SymbianUi.style == SymbianUi.Style.WIN95 -> 0xFF000080.toInt()
            SymbianUi.style == SymbianUi.Style.MAC -> 0xFF2E6FD8.toInt()
            SymbianUi.style == SymbianUi.Style.AERO -> 0xFF37C93F.toInt()
            SymbianUi.style == SymbianUi.Style.NATIVE -> 0xFF33B5E5.toInt()
            SymbianUi.style == SymbianUi.Style.CYBER -> SymbianUi.CYBER_YELLOW
            SymbianUi.style == SymbianUi.Style.NOKIA -> 0xFF2E8FE0.toInt()
            else -> SymbianUi.BLUE_MID
        }
        paint.style = Paint.Style.FILL
        paint.color = track
        canvas.drawRoundRect(0f, 0f, width.toFloat(), h, radius, radius, paint)
        if (fraction > 0f) {
            paint.color = fill
            val right = (width * fraction).coerceAtLeast(h)
            canvas.drawRoundRect(0f, 0f, right, h, radius, radius, paint)
            if (SymbianUi.style == SymbianUi.Style.AERO &&
                !SymbianUi.nightMode
            ) {
                paint.color = 0x59FFFFFF
                canvas.drawRoundRect(0f, 0f, right, h * 0.52f, radius, radius, paint)
            }
        }
        // Bouton coulissant
        val knobR = h * 0.42f
        val knobX = (width * fraction).coerceIn(knobR + 2f, maxOf(knobR + 2f, width - knobR - 2f))
        paint.color = 0x40000000
        canvas.drawCircle(knobX, h / 2f + 2f, knobR, paint)
        paint.shader = LinearGradient(
            0f, h / 2f - knobR, 0f, h / 2f + knobR,
            if (SymbianUi.nightMode) {
                intArrayOf(0xFFB9C6D2.toInt(), 0xFF8A97A3.toInt())
            } else {
                intArrayOf(Color.WHITE, 0xFFD9DEE2.toInt())
            },
            null, Shader.TileMode.CLAMP
        )
        canvas.drawCircle(knobX, h / 2f, knobR, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (highlighted) 5f else 2f
        paint.color = when {
            highlighted && SymbianUi.style == SymbianUi.Style.WIN95 -> 0xFF000080.toInt()
            highlighted -> SymbianUi.PANEL_FOCUSED_TEXT
            else -> 0xAA10222E.toInt()
        }
        canvas.drawRoundRect(2f, 2f, width - 2f, h - 2f, radius, radius, paint)
    }
}
