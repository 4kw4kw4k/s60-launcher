package fr.brice.s60launcher.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import fr.brice.s60launcher.prefs.Prefs
import kotlin.math.roundToInt

/**
 * Densité d'interface stable, indépendante du DPI Override système,
 * et taille de texte du launcher.
 *
 * L'interface est dessinée pour environ [TARGET_WIDTH_DP] dp de large,
 * soit 160 dpi effectifs sur un écran de 540 px (demande du 28 décembre,
 * recadrage depuis 180 dpi / 480 dp). Sans bornage, un override à
 * 120 dpi sur cet écran donne 720 dp de large (tout minuscule) et le
 * retour à 240 dpi donne 360 dp (blocs fixes qui débordent en hauteur,
 * interface inutilisable). Ici la densité effective est recalculée
 * depuis la largeur réelle en pixels : même rendu physique à 120, 240
 * ou toute valeur intermédiaire. Bornes [MIN_DPI]..[MAX_DPI] pour les
 * écrans très petits ou très grands.
 *
 * Taille de texte (1.7.50) : sur un écran 480 px type Kyocera KYY31,
 * la même cible donne 142 dpi effectifs, et avec un fontScale système
 * à 1,0 le texte paraît très petit à côté du Sharp 540 px en grande
 * police système. Plutôt qu'une cible dp adaptative selon le xdpi
 * physique — souvent un palier fictif (160/240) plutôt que la vraie
 * dalle, et qui changerait toute la mise en page — le réglage
 * Réglages > Taille des textes multiplie le fontScale du contexte
 * (0,85 / 1,0 / 1,15 / 1,30). Tous les textes en sp suivent, accueil,
 * grille, réglages, notifications et dialogues, sans rogner : les
 * hauteurs sont libres et les libellés mesurés. Défaut 1,0 : rendu
 * strictement inchangé sur le Sharp de référence.
 */
object UiDensity {
    const val TARGET_WIDTH_DP = 540
    private const val MIN_DPI = 100
    private const val MAX_DPI = 360

    /** Densité effective pour une largeur d'écran en pixels. */
    fun effectiveDpi(widthPx: Int): Int {
        if (widthPx <= 0) return 160
        val dpi = (widthPx * 160f / TARGET_WIDTH_DP).roundToInt()
        return dpi.coerceIn(MIN_DPI, MAX_DPI)
    }

    /** Niveau de taille de texte persisté (0..3, défaut 1). */
    fun textSizeLevel(base: Context): Int =
        base.applicationContext
            .getSharedPreferences("s60_launcher", Context.MODE_PRIVATE)
            .getInt("textSize", 1).coerceIn(0, 3)

    /** Facteur de police du réglage taille de texte. */
    fun textScaleFactor(base: Context): Float =
        Prefs.TEXT_SCALE_FACTORS[textSizeLevel(base)]

    /** Contexte à densité bornée et police réglée, locale inchangée. */
    fun wrap(base: Context): Context {
        val metrics = base.resources.displayMetrics
        val dpi = effectiveDpi(metrics.widthPixels)
        val factor = textScaleFactor(base)
        if (dpi == base.resources.configuration.densityDpi && factor == 1.0f) {
            return base
        }
        val config = Configuration(base.resources.configuration)
        config.densityDpi = dpi
        val systemFontScale = base.resources.configuration.fontScale
        config.fontScale =
            (if (systemFontScale > 0f) systemFontScale else 1.0f) * factor
        val density = dpi / 160f
        config.screenWidthDp = (metrics.widthPixels / density).roundToInt()
        config.screenHeightDp = (metrics.heightPixels / density).roundToInt()
        config.smallestScreenWidthDp =
            minOf(config.screenWidthDp, config.screenHeightDp)
        return base.createConfigurationContext(config)
    }
}

/**
 * Base de tous les écrans : applique densité et police une seule
 * fois, et surveille la bascule jour/nuit. Vérification à la
 * reprise (chaque écran compare [dayNightChanged] dans son
 * onResume) et toutes les 30 secondes tant que l'écran est au
 * premier plan : sobre, aucun service, aucun réveil en arrière-plan.
 */
abstract class S60Activity : Activity() {

    /** Niveau de taille de texte appliqué à la création de l'écran. */
    var appliedTextSize: Int = 1
        private set

    /** Mode nuit effectif appliqué à la création de l'écran. */
    var appliedNight: Boolean = false
        private set

    private val dayNightHandler = Handler(Looper.getMainLooper())
    private val dayNightChecker = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            if (dayNightChanged()) {
                onDayNightChanged()
                return
            }
            dayNightHandler.postDelayed(this, DAY_NIGHT_CHECK_MS)
        }
    }

    override fun attachBaseContext(newBase: Context) {
        appliedTextSize = UiDensity.textSizeLevel(newBase)
        appliedNight = DayNight.isNight(newBase)
        super.attachBaseContext(UiDensity.wrap(newBase))
    }

    override fun onResume() {
        super.onResume()
        dayNightHandler.removeCallbacks(dayNightChecker)
        dayNightHandler.postDelayed(dayNightChecker, DAY_NIGHT_CHECK_MS)
    }

    override fun onPause() {
        dayNightHandler.removeCallbacks(dayNightChecker)
        super.onPause()
    }

    /** Le réglage taille de texte a changé depuis la création. */
    fun textSizeChanged(): Boolean =
        appliedTextSize != UiDensity.textSizeLevel(this)

    /** Le mode jour/nuit effectif a changé depuis la création. */
    fun dayNightChanged(): Boolean = appliedNight != DayNight.isNight(this)

    /**
     * Bascule à l'heure pendant que l'écran est affiché : recréer
     * l'écran dans la nouvelle palette, sans redémarrage manuel.
     * Les réglages surchargent pour garder leur position.
     */
    open fun onDayNightChanged() {
        recreate()
    }

    companion object {
        private const val DAY_NIGHT_CHECK_MS = 30_000L
    }
}
