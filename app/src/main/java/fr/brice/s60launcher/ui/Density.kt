package fr.brice.s60launcher.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import kotlin.math.roundToInt

/**
 * Densité d'interface stable, indépendante du DPI Override système.
 *
 * L'interface est dessinée pour environ [TARGET_WIDTH_DP] dp de large,
 * soit 160 dpi effectifs sur un écran de 540 px (demande du 28 décembre,
 * recadrage depuis 180 dpi / 480 dp). Sans bornage, un override à
 * 120 dpi sur cet écran donne 720 dp de large (tout minuscule) et le
 * retour à 240 dpi donne 360 dp (blocs fixes qui débordent en hauteur,
 * interface inutilisable). Ici la densité effective est recalculée
 * depuis la largeur réelle en pixels : même rendu physique à 120, 240
 * ou toute valeur intermédiaire. Bornes [MIN_DPI]..[MAX_DPI] pour les
 * écrans très petits ou très grands. Le fontScale utilisateur est
 * conservé (scaledDensity suit densityDpi).
 */
object UiDensity {
    private const val TARGET_WIDTH_DP = 540
    private const val MIN_DPI = 100
    private const val MAX_DPI = 360

    /** Densité effective pour une largeur d'écran en pixels. */
    fun effectiveDpi(widthPx: Int): Int {
        if (widthPx <= 0) return 160
        val dpi = (widthPx * 160f / TARGET_WIDTH_DP).roundToInt()
        return dpi.coerceIn(MIN_DPI, MAX_DPI)
    }

    /** Contexte à densité bornée, locale et fontScale inchangés. */
    fun wrap(base: Context): Context {
        val metrics = base.resources.displayMetrics
        val dpi = effectiveDpi(metrics.widthPixels)
        if (dpi == base.resources.configuration.densityDpi) return base
        val config = Configuration(base.resources.configuration)
        config.densityDpi = dpi
        val density = dpi / 160f
        config.screenWidthDp = (metrics.widthPixels / density).roundToInt()
        config.screenHeightDp = (metrics.heightPixels / density).roundToInt()
        config.smallestScreenWidthDp =
            minOf(config.screenWidthDp, config.screenHeightDp)
        return base.createConfigurationContext(config)
    }
}

/** Base de tous les écrans : applique la densité bornée une seule fois. */
abstract class S60Activity : Activity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(UiDensity.wrap(newBase))
    }
}
