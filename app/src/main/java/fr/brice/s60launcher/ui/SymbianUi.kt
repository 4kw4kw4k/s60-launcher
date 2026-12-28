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

    enum class Style { AERO, WIN95, FLAT, MAC, NATIVE, CYBER }

    var style: Style = Style.AERO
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
        val newStyle = when (prefs.themeStyle) {
            1 -> Style.WIN95
            2 -> Style.FLAT
            3 -> Style.MAC
            4 -> Style.NATIVE
            5 -> Style.CYBER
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
        }
        if (baseColor == themeBase && newStyle == style &&
            contrastKey == homeContrastKey
        ) return false
        themeBase = baseColor
        style = newStyle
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
                // Aqua : aqua, panneaux blancs, texte noir.
                BLUE_DARK = 0xFF1C4E80.toInt()
                BLUE = 0xFF3A7BD5.toInt()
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
                BLUE_MID = 0xFF00E5FF.toInt()
                BLUE_LIGHT = 0xFFFF2A3C.toInt()
                HIGHLIGHT = 0xFFFCEE0A.toInt()
                HIGHLIGHT_BORDER = 0xFF00E5FF.toInt()
                TEXT = 0xFFF4FBFF.toInt()
                TEXT_DIM = 0xFF9BE8F2.toInt()
                PANEL = 0xE6050A10.toInt()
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
                BLUE_DARK = shade(sat * 0.9f, 0.26f)
                BLUE = shade(sat, 0.46f)
                BLUE_MID = shade(sat, 0.64f)
                BLUE_LIGHT = shade(sat * 0.5f, 0.93f)
                HIGHLIGHT = shade(sat, 0.68f)
                HIGHLIGHT_BORDER = shade(sat * 0.3f, 0.96f)
                TEXT = Color.WHITE
                TEXT_DIM = shade(sat * 0.3f, 0.93f)
                PANEL = (0x8C shl 24) or (shade(sat, 0.38f) and 0xFFFFFF)
            }
        }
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
        val selectionRaw = when (style) {
            Style.WIN95 -> intArrayOf(0xFF000080.toInt(), 0xFF000080.toInt())
            Style.MAC -> intArrayOf(0xFF3A7BD5.toInt(), 0xFF1F5FC0.toInt())
            Style.NATIVE, Style.CYBER -> intArrayOf(HIGHLIGHT, HIGHLIGHT)
            Style.FLAT -> intArrayOf(mix(HIGHLIGHT, Color.WHITE, 0.12f), HIGHLIGHT)
            Style.AERO -> intArrayOf(mix(HIGHLIGHT, Color.WHITE, 0.15f), HIGHLIGHT)
        }
        val (sel, selText) = readableSurface(selectionRaw, listOf(Color.BLACK))
        selectionColors = sel
        SELECTED_TEXT = selText
        SELECTED_TEXT_DIM = dimOnSurface(selText, sel, listOf(Color.BLACK))

        val panelRaw = when (style) {
            Style.MAC -> intArrayOf(Color.WHITE, 0xFFE8EDF2.toInt())
            Style.WIN95 -> intArrayOf(0xFFC0C0C0.toInt(), 0xFFC0C0C0.toInt())
            Style.NATIVE -> intArrayOf(
                withAlpha(mix(PANEL, Color.WHITE, 0.07f), 0xF2),
                withAlpha(PANEL, 0xF2)
            )
            Style.CYBER -> intArrayOf(
                0xF20B1118.toInt(), 0xF205070A.toInt()
            )
            Style.FLAT -> intArrayOf(
                withAlpha(mix(PANEL, Color.WHITE, 0.10f), 0xF2),
                withAlpha(PANEL, 0xF2)
            )
            Style.AERO -> intArrayOf(
                withAlpha(mix(BLUE, Color.WHITE, 0.22f), 0xF2),
                withAlpha(BLUE_DARK, 0xF2)
            )
        }
        val (panel, panelText) = readableSurface(panelRaw, backdrops)
        panelColors = panel
        PANEL_TEXT = panelText
        PANEL_TEXT_DIM = dimOnSurface(panelText, panel, backdrops)

        val focusedRaw = when (style) {
            Style.MAC -> intArrayOf(0xFFDCE9F7.toInt(), 0xFFB9D2EE.toInt())
            Style.WIN95 -> intArrayOf(0xFFC0C0C0.toInt(), 0xFFC0C0C0.toInt())
            Style.NATIVE -> intArrayOf(0xFF263238.toInt(), 0xFF263238.toInt())
            Style.CYBER -> intArrayOf(0xFF10202B.toInt(), 0xFF08131C.toInt())
            Style.FLAT -> intArrayOf(mix(BLUE, Color.WHITE, 0.12f), BLUE)
            Style.AERO -> intArrayOf(
                withAlpha(mix(BLUE_MID, Color.WHITE, 0.25f), 0xF2),
                withAlpha(BLUE, 0xF2)
            )
        }
        val (focused, focusedText) = readableSurface(focusedRaw, backdrops)
        panelFocusedColors = focused
        PANEL_FOCUSED_TEXT = focusedText
        PANEL_FOCUSED_TEXT_DIM = dimOnSurface(focusedText, focused, backdrops)

        val barRaw = when (style) {
            Style.MAC -> intArrayOf(
                0xFFF4F6F8.toInt(), 0xFFD8DEE4.toInt(), 0xFFB9C2CB.toInt()
            )
            Style.WIN95 -> intArrayOf(0xFFC0C0C0.toInt(), 0xFFC0C0C0.toInt())
            Style.NATIVE -> intArrayOf(
                mix(0xFF161616.toInt(), Color.WHITE, 0.07f), 0xFF161616.toInt()
            )
            Style.CYBER -> intArrayOf(0xFF0B1118.toInt(), 0xFF05070A.toInt())
            Style.FLAT -> intArrayOf(mix(BLUE_DARK, Color.WHITE, 0.10f), BLUE_DARK)
            Style.AERO -> intArrayOf(
                mix(BLUE_MID, Color.WHITE, 0.30f),
                mix(BLUE_MID, Color.WHITE, 0.10f),
                BLUE_MID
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
            Style.WIN95, Style.CYBER -> 0f
            Style.NATIVE -> 6f
            Style.CYBER -> 0f
            Style.AERO -> 20f
            else -> 16f
        }
        return flatDrawable(
            HOME_SCRIM, radius,
            if (HOME_TEXT == Color.BLACK) 0x33000000 else 0x33FFFFFF
        )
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
    fun screenBackground(): Int = when (style) {
        Style.WIN95 -> 0xFFC0C0C0.toInt()
        Style.MAC -> 0xFFE8EDF2.toInt()
        Style.NATIVE -> 0xFF121212.toInt()
        Style.CYBER -> 0xFF05070A.toInt()
        else -> BLUE_DARK
    }

    fun overlayColor(): Int = when (style) {
        Style.WIN95 -> 0xE6C0C0C0.toInt()
        Style.MAC -> 0xE6E8EDF2.toInt()
        // Voile du menu App : renforcé sur fond clair, sinon le texte
        // blanc des libellés se perd dans la photo.
        Style.FLAT -> ((if (wallpaperIsLight) 0xB3 else 0x73) shl 24) or
            (BLUE_DARK and 0xFFFFFF)
        Style.NATIVE -> 0xD9121212.toInt()
        Style.CYBER -> 0xE605070A.toInt()
        Style.AERO -> ((if (wallpaperIsLight) 0xB3 else 0x4D) shl 24) or
            (BLUE_DARK and 0xFFFFFF)
    }

    /** Applique la luminosité choisie dans le launcher, sans permission. */
    fun applyBrightness(activity: android.app.Activity, prefs: Prefs) {
        // Toujours écrire la valeur, y compris « Auto » : sinon un écran
        // gardait l'ancienne luminosité forcée après un retour à Auto
        // fait depuis un autre écran.
        val attrs = activity.window.attributes
        attrs.screenBrightness = if (prefs.brightness >= 0) {
            prefs.brightness / 255f
        } else {
            android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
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
        val theme = when (style) {
            Style.WIN95 -> R.style.DialogRetro
            Style.MAC -> R.style.DialogAqua
            Style.FLAT -> R.style.DialogFlat
            Style.NATIVE -> R.style.DialogNative
            Style.CYBER -> R.style.DialogCyberpunk
            Style.AERO -> R.style.DialogAero
        }
        val background = when (style) {
            Style.WIN95 -> 0xFFC0C0C0.toInt()
            Style.MAC -> 0xFFE8EDF2.toInt()
            Style.FLAT -> 0xFF1B2A38.toInt()
            Style.NATIVE -> 0xFF212121.toInt()
            Style.CYBER -> 0xFF05070A.toInt()
            Style.AERO -> 0xFF123F66.toInt()
        }
        val foreground = when (style) {
            Style.WIN95, Style.MAC -> Color.BLACK
            else -> Color.WHITE
        }
        return object : android.app.AlertDialog.Builder(context, theme) {
            override fun show(): android.app.AlertDialog {
                val dialog = super.show()
                // Fond opaque (voir ci-dessus) mais coins adoucis et
                // liseré, sauf Rétro Bureau qui garde son carré.
                dialog.window?.setBackgroundDrawable(
                    GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(mix(background, Color.WHITE, 0.08f), background)
                    ).apply {
                        shape = GradientDrawable.RECTANGLE
                        setDither(true)
                        cornerRadius = when (style) {
                            Style.WIN95, Style.CYBER -> 0f
                            Style.NATIVE -> 8f
                            Style.AERO -> 20f
                            else -> 16f
                        }
                        setStroke(
                            if (style == Style.CYBER) 2 else 1,
                            when {
                                style == Style.CYBER -> 0xFF00E5FF.toInt()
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
        maxLines: Int = 1
    ) {
        val state = "A|$name|${widthDp}|$selected|${baseSize(label)}|$style|$gravity|$trimSuffix|$maxLines"
        if (appLabelState[label] == state) return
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
        if (selected && !fitsLines(name, label.paint, widthPx, maxLines)) {
            label.setSingleLine(true)
            label.ellipsize = android.text.TextUtils.TruncateAt.MARQUEE
            label.marqueeRepeatLimit = -1
            label.isHorizontalFadingEdgeEnabled = true
            label.gravity = Gravity.CENTER_VERTICAL or Gravity.START
            label.text = name
            // Le marquee Android ne défile que sur une vue sélectionnée
            // ou focalisée ; isSelected ne touche ni au fond (géré par
            // highlightRow) ni au focus clavier de l'écran.
            label.isSelected = true
        } else {
            label.isSelected = false
            label.isHorizontalFadingEdgeEnabled = false
            label.setSingleLine(maxLines == 1)
            label.maxLines = maxLines
            label.ellipsize = null
            label.gravity = gravity
            label.text = abbreviateToFit(name, label.paint, widthPx, trimSuffix, maxLines)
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
                label.isHorizontalFadingEdgeEnabled = false
                label.ellipsize = null
                label.maxLines = lines.size
                label.gravity = gravity
                label.text = text
            }
            selected && rest.isEmpty() -> {
                setSizePx(label, base * 0.85f)
                label.setSingleLine(true)
                label.ellipsize = android.text.TextUtils.TruncateAt.MARQUEE
                label.marqueeRepeatLimit = -1
                label.isHorizontalFadingEdgeEnabled = true
                label.gravity = Gravity.CENTER_VERTICAL or Gravity.START
                label.text = main
                label.isSelected = true
            }
            else -> {
                setSizePx(label, base * 0.70f)
                label.setSingleLine(false)
                label.isSelected = false
                label.isHorizontalFadingEdgeEnabled = false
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
            }
        }
    }

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    /** Pastille rouge de notification, à poser en haut à droite d'une icône. */
    fun badgeView(context: Context, count: Int): TextView {
        return TextView(context).apply {
            tag = "notification-badge"
            text = if (count > 99) "99+" else count.toString()
            setTextColor(Color.WHITE)
            textSize = 10f
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                if (style == Style.CYBER) {
                    intArrayOf(0xFFFF2A3C.toInt(), 0xFFB80018.toInt())
                } else {
                    intArrayOf(Color.rgb(240, 80, 90), Color.rgb(205, 25, 38))
                }
            ).apply {
                shape = GradientDrawable.OVAL
                setDither(true)
                setStroke(
                    dp(context, 1),
                    if (style == Style.CYBER) 0xFFFCEE0A.toInt() else Color.WHITE
                )
            }
            val size = dp(context, 18)
            layoutParams = android.widget.FrameLayout.LayoutParams(size, size).apply {
                gravity = Gravity.TOP or Gravity.END
            }
            visibility = if (count > 0) View.VISIBLE else View.GONE
        }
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
            style == Style.CYBER -> if (bold) condensedBold else condensedNormal
            bold -> sansBold
            else -> sansNormal
        }
        if (style == Style.CYBER) letterSpacing = 0.035f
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
            val light = if (sunken) 0xFF404040.toInt() else Color.WHITE
            val mid = if (sunken) 0xFF808080.toInt() else 0xFFDFDFDF.toInt()
            val dark = if (sunken) Color.WHITE else 0xFF404040.toInt()
            val shadow = if (sunken) 0xFFDFDFDF.toInt() else 0xFF808080.toInt()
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
        private val cut: Float = 14f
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
        if (style == Style.WIN95 || style == Style.CYBER) return drawable
        val shadow = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setDither(true)
            setColor(0x2E000000)
        }
        return LayerDrawable(arrayOf(shadow, drawable)).apply {
            setLayerInset(0, 2, 3, 2, 0)
            setLayerInset(1, 0, 0, 0, 3)
        }
    }

    /**
     * Coins arrondis d'une icône ou d'une pochette (découpe par
     * l'outline, API 21+). Rétro Bureau garde ses angles droits.
     */
    fun roundCorners(view: View, radiusDp: Int) {
        val radius = if (style == Style.WIN95 || style == Style.CYBER) 0f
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
        Style.CYBER -> AngledDrawable(barColors, 0xFF00E5FF.toInt(), 0xFFFF2A3C.toInt(), 10f)
        Style.FLAT -> gradientDrawable(barColors, 0f)
        Style.MAC -> gradientDrawable(barColors, 0f, 0xFF8A949E.toInt())
        Style.AERO -> gradientDrawable(barColors, 0f)
    }

    /** Texte d'une barre (titre, touches programmables) adapté à sa couleur. */
    fun applyBar(view: View) {
        fun apply(v: View) {
            if (v is TextView && v.tag != "notification-badge") {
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
            Style.CYBER -> 0f
            Style.AERO -> 20f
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
                if (focused) 0xFFFCEE0A.toInt() else 0xFF00E5FF.toInt(),
                if (focused) 0xFFFCEE0A.toInt() else 0xFFFF2A3C.toInt()
            )
            Style.FLAT -> gradientDrawable(
                colors, radius,
                withAlpha(
                    if (focused) PANEL_FOCUSED_TEXT else PANEL_TEXT,
                    if (focused) 0x99 else 0x40
                )
            )
            Style.MAC -> gradientDrawable(colors, radius, 0xFF9AA6B2.toInt())
            Style.AERO -> gradientDrawable(
                colors, radius,
                withAlpha(
                    if (focused) PANEL_FOCUSED_TEXT else PANEL_TEXT,
                    if (focused) 0xCC else 0x55
                )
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
            if (v is TextView && v.tag != "notification-badge") {
                v.setTextColor(if (v.tag == "dim-text") dim else main)
            }
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) apply(v.getChildAt(i))
            }
        }
        apply(view)
    }

    fun itemDrawable(selected: Boolean): Drawable {
        if (!selected) return flatDrawable(Color.TRANSPARENT, if (style == Style.CYBER) 0f else 14f)
        val radius = when (style) {
            Style.WIN95, Style.CYBER -> 0f
            Style.NATIVE -> 6f
            Style.MAC -> 12f
            Style.AERO -> 16f
            Style.FLAT -> 14f
        }
        val body = when (style) {
            Style.WIN95 -> flatDrawable(selectionColors[0], 0f)
            Style.NATIVE -> flatDrawable(
                selectionColors[0], radius, HIGHLIGHT_BORDER, 2
            )
            Style.CYBER -> AngledDrawable(
                selectionColors, 0xFF00E5FF.toInt(), 0xFFFF2A3C.toInt(), 12f
            )
            // Bordure dans la couleur du texte de sélection : visible
            // aussi sur une surbrillance claire.
            else -> gradientDrawable(
                selectionColors, radius,
                withAlpha(SELECTED_TEXT, if (style == Style.FLAT) 0x99 else 0xB3),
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
        Style.AERO, Style.MAC -> SliderDrawable(on, selected, style == Style.MAC)
        Style.WIN95 -> when {
            selected -> BevelDrawable(0xFF000080.toInt(), sunken = true)
            on -> BevelDrawable(0xFFDFDFDF.toInt(), sunken = true)
            else -> BevelDrawable(0xFFC0C0C0.toInt())
        }
        Style.FLAT -> when {
            selected -> withSoftShadow(flatDrawable(Color.WHITE, 16f), 16f)
            on -> gradientDrawable(
                intArrayOf(mix(HIGHLIGHT, Color.WHITE, 0.15f), HIGHLIGHT), 16f
            )
            else -> flatDrawable(withAlpha(BLUE_DARK, 0xCC), 16f, withAlpha(Color.WHITE, 0x33))
        }
        Style.CYBER -> when {
            selected -> AngledDrawable(
                intArrayOf(HIGHLIGHT, HIGHLIGHT), 0xFF00E5FF.toInt(),
                0xFFFF2A3C.toInt(), 10f
            )
            on -> AngledDrawable(
                intArrayOf(0xFF06333D.toInt(), 0xFF041A22.toInt()),
                0xFF00E5FF.toInt(), 0xFF00E5FF.toInt(), 10f
            )
            else -> AngledDrawable(
                intArrayOf(0xE60B1118.toInt(), 0xE605070A.toInt()),
                0xFF40515C.toInt(), 0xFFFF2A3C.toInt(), 10f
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
        sig = sig * 31 + TEXT_DIM
        if (highlightState[view] == sig) return
        highlightState[view] = sig
        view.background = itemDrawable(selected)
        fun apply(v: android.view.View) {
            if (v is TextView && v.tag != "notification-badge") {
                val dim = v.tag == "dim-text"
                v.setTextColor(
                    when {
                        selected && dim -> SELECTED_TEXT_DIM
                        selected -> SELECTED_TEXT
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
                    on && mac -> intArrayOf(0xFF5AA5EC.toInt(), 0xFF1F5FC0.toInt())
                    on -> intArrayOf(0xFFB6F09C.toInt(), 0xFF37C93F.toInt(), 0xFF0E7A28.toInt())
                    mac -> intArrayOf(0xFF7E8FA0.toInt(), 0xFF54626F.toInt())
                    else -> intArrayOf(0xFF9FB6C9.toInt(), 0xFF3E5A73.toInt())
                },
                null, Shader.TileMode.CLAMP
            )
            if (on && !mac) {
                // Halo lumineux façon Frutiger Aero
                paint.shader = null
                paint.color = 0x5537C93F
                canvas.drawRoundRect(
                    b.left - 5f, b.top - 5f, b.right + 5f, b.bottom + 5f,
                    radius + 5f, radius + 5f, paint
                )
                paint.shader = LinearGradient(
                    0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
                    intArrayOf(0xFFB6F09C.toInt(), 0xFF37C93F.toInt(), 0xFF0E7A28.toInt()),
                    null, Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(
                b.left.toFloat(), b.top.toFloat(),
                b.right.toFloat(), b.bottom.toFloat(), radius, radius, paint
            )
            paint.shader = null
            // Reflet glossy sur la moitié haute
            paint.color = if (mac) 0x33FFFFFF else 0x59FFFFFF
            canvas.drawRoundRect(
                b.left.toFloat(), b.top.toFloat(),
                b.right.toFloat(), b.top + b.height() * 0.52f,
                radius, radius, paint
            )
            // Bouton coulissant
            val knobR = b.height() * 0.42f
            val knobX = if (on) b.right - knobR - 6f else b.left + knobR + 6f
            val knobY = b.centerY().toFloat()
            paint.color = 0x40000000
            canvas.drawCircle(knobX, knobY + 2f, knobR, paint)
            paint.shader = LinearGradient(
                0f, knobY - knobR, 0f, knobY + knobR,
                intArrayOf(Color.WHITE, 0xFFD9DEE2.toInt()),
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
                val labelX = if (on) b.left + b.width() * 0.30f else b.left + b.width() * 0.70f
                val fm = paint.fontMetrics
                canvas.drawText(
                    if (on) "ON" else "OFF", labelX,
                    knobY - (fm.ascent + fm.descent) / 2f, paint
                )
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = if (selected) 5f else 2.5f
            paint.color = when {
                selected -> SymbianUi.PANEL_FOCUSED_TEXT
                else -> 0xAA10222E.toInt()
            }
            canvas.drawRoundRect(
                b.left + 2f, b.top + 2f, b.right - 2f, b.bottom - 2f,
                radius, radius, paint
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
        val radius = if (style == Style.WIN95 || style == Style.CYBER) 0f else 6f
        val track = flatDrawable(
            when (style) {
                Style.WIN95 -> 0xFF808080.toInt()
                Style.MAC -> 0xFFB8C4CC.toInt()
                Style.NATIVE -> 0xFF424242.toInt()
                Style.CYBER -> 0xFF26343E.toInt()
                else -> 0x66000000
            },
            radius
        )
        val fill = gradientDrawable(
            when (style) {
                Style.WIN95 -> intArrayOf(0xFF000080.toInt(), 0xFF000080.toInt())
                Style.MAC -> intArrayOf(0xFF5AA5EC.toInt(), 0xFF1F5FC0.toInt())
                Style.AERO -> intArrayOf(0xFFB6F09C.toInt(), 0xFF37C93F.toInt())
                Style.NATIVE -> intArrayOf(0xFF33B5E5.toInt(), 0xFF33B5E5.toInt())
                Style.CYBER -> intArrayOf(0xFFFCEE0A.toInt(), 0xFFFF2A3C.toInt())
                Style.FLAT -> intArrayOf(BLUE_MID, BLUE_MID)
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
        }
        if (imageView.tag == appliedKey) return
        imageView.tag = appliedKey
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
                imageView.setBackgroundColor(prefs.wallpaperColor)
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
                    paint.color = if (index % 3 == 0) 0x6600E5FF else 0x55FF2A3C
                    canvas.drawLine(left, top, right, top, paint)
                    paint.style = Paint.Style.FILL
                    var row = 0
                    while (row < 9) {
                        var col = 0
                        while (col < 4) {
                            if ((row * 7 + col * 3 + index) % 4 != 0) {
                                paint.color = when ((row + col + index) % 5) {
                                    0 -> 0xCCFCEE0A.toInt()
                                    1 -> 0xAAFF2A3C.toInt()
                                    else -> 0x9900E5FF.toInt()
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
                paint.color = 0x8800E5FF.toInt()
                canvas.drawLine(width * 0.58f, height * 0.22f, width.toFloat(), height * 0.22f, paint)
                paint.color = 0x66FF2A3C
                canvas.drawLine(0f, height * 0.92f, width.toFloat(), height * 0.84f, paint)
                paint.style = Paint.Style.FILL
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
                // Ciel lumineux, halo doux, trois bulles, colline basse.
                paint.shader = LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    intArrayOf(
                        mix(BLUE_LIGHT, Color.WHITE, 0.25f),
                        BLUE_MID,
                        BLUE
                    ),
                    floatArrayOf(0f, 0.6f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                paint.shader = null
                paint.color = 0x1FFFFFFF
                canvas.drawCircle(width * 0.85f, height * 0.1f, width * 0.5f, paint)
                val bubbles = listOf(
                    Triple(0.18f, 0.26f, 0.07f),
                    Triple(0.74f, 0.42f, 0.05f),
                    Triple(0.3f, 0.58f, 0.04f)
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
                    paint.color = 0x4DFFFFFF
                    canvas.drawCircle(cx, cy, r, paint)
                    paint.style = Paint.Style.FILL
                    paint.color = 0x80FFFFFF.toInt()
                    canvas.drawCircle(cx - r * 0.35f, cy - r * 0.4f, r * 0.16f, paint)
                }
                val hill = Path().apply {
                    moveTo(0f, height * 0.84f)
                    cubicTo(
                        width * 0.32f, height * 0.76f,
                        width * 0.64f, height * 0.9f,
                        width.toFloat(), height * 0.8f
                    )
                    lineTo(width.toFloat(), height.toFloat())
                    lineTo(0f, height.toFloat())
                    close()
                }
                paint.shader = LinearGradient(
                    0f, height * 0.76f, 0f, height.toFloat(),
                    intArrayOf(0xFF7CBF5A.toInt(), 0xFF3E7C3A.toInt()),
                    null, Shader.TileMode.CLAMP
                )
                canvas.drawPath(hill, paint)
                paint.shader = null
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
            paint.color = if (i < level && SymbianUi.style == SymbianUi.Style.CYBER) 0xFF00E5FF.toInt() else if (i < level) SymbianUi.BAR_TEXT else (0x66 shl 24) or (SymbianUi.BAR_TEXT and 0xFFFFFF)
            val left = i * barWidth * 1.5f
            val r = barWidth / 2f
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
        val corner = SymbianUi.dp(context, 3).toFloat()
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
                SymbianUi.style == SymbianUi.Style.CYBER -> 0xFFFCEE0A.toInt()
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
        val radius = if (SymbianUi.style == SymbianUi.Style.CYBER) 0f else h / 2f
        val track = when (SymbianUi.style) {
            SymbianUi.Style.WIN95 -> 0xFF808080.toInt()
            SymbianUi.Style.MAC -> 0xFFB8C4CC.toInt()
            SymbianUi.Style.NATIVE -> 0xFF424242.toInt()
            SymbianUi.Style.CYBER -> 0xFF26343E.toInt()
            else -> 0x66000000
        }
        val fill = when (SymbianUi.style) {
            SymbianUi.Style.WIN95 -> 0xFF000080.toInt()
            SymbianUi.Style.MAC -> 0xFF2E6FD8.toInt()
            SymbianUi.Style.AERO -> 0xFF37C93F.toInt()
            SymbianUi.Style.NATIVE -> 0xFF33B5E5.toInt()
            SymbianUi.Style.CYBER -> 0xFFFCEE0A.toInt()
            SymbianUi.Style.FLAT -> SymbianUi.BLUE_MID
        }
        paint.style = Paint.Style.FILL
        paint.color = track
        canvas.drawRoundRect(0f, 0f, width.toFloat(), h, radius, radius, paint)
        if (fraction > 0f) {
            paint.color = fill
            val right = (width * fraction).coerceAtLeast(h)
            canvas.drawRoundRect(0f, 0f, right, h, radius, radius, paint)
            if (SymbianUi.style == SymbianUi.Style.AERO) {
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
            intArrayOf(Color.WHITE, 0xFFD9DEE2.toInt()),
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
