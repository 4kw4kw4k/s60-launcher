package fr.brice.s60launcher.ui

import android.content.Context
import fr.brice.s60launcher.prefs.Prefs
import java.util.Calendar

/**
 * Mode jour/nuit (1.7.51) : Automatique selon l'heure locale,
 * ou Jour / Nuit forcés. En automatique, la nuit court de
 * [Prefs.nightStartMinutes] à [Prefs.dayStartMinutes] (défauts
 * 22 h à 7 h), en traversant minuit quand il le faut. Des heures
 * égales donnent un intervalle vide : jamais de nuit automatique,
 * plutôt qu'une nuit permanente surprise.
 *
 * Le mode effectif est relu à la reprise de chaque écran et
 * toutes les 30 secondes par [S60Activity] : la bascule à l'heure
 * se fait sans redémarrage manuel, pour un coût quasi nul.
 */
object DayNight {
    const val MODE_AUTO = 0
    const val MODE_DAY = 1
    const val MODE_NIGHT = 2

    /** Minutes depuis minuit, heure locale de l'appareil. */
    fun nowMinutes(): Int {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    /** Nuit effective pour un réglage et une heure donnés. */
    fun isNightAt(
        mode: Int, nightStart: Int, dayStart: Int, now: Int
    ): Boolean = when (mode) {
        MODE_DAY -> false
        MODE_NIGHT -> true
        else -> when {
            nightStart == dayStart -> false
            // Nuit qui traverse minuit, le cas normal (22 h -> 7 h).
            nightStart > dayStart -> now >= nightStart || now < dayStart
            // Nuit dans la même journée (ex. 1 h -> 7 h).
            else -> now in nightStart until dayStart
        }
    }

    fun isNight(prefs: Prefs): Boolean = isNightAt(
        prefs.dayNightMode, prefs.nightStartMinutes,
        prefs.dayStartMinutes, nowMinutes()
    )

    /** Lecture directe, avant même la création des préférences. */
    fun isNight(context: Context): Boolean {
        val sp = context.applicationContext
            .getSharedPreferences("s60_launcher", Context.MODE_PRIVATE)
        return isNightAt(
            sp.getInt("dayNightMode", MODE_AUTO).coerceIn(0, 2),
            sp.getInt("nightStartMinutes", 22 * 60).coerceIn(0, 1439),
            sp.getInt("dayStartMinutes", 7 * 60).coerceIn(0, 1439),
            nowMinutes()
        )
    }

    /** « 22:00 », format 24 h stable dans les trois langues. */
    fun format(minutes: Int): String {
        val m = minutes.coerceIn(0, 1439)
        val h = m / 60
        val min = m % 60
        return (if (h < 10) "0$h" else "$h") + ":" +
            (if (min < 10) "0$min" else "$min")
    }
}
