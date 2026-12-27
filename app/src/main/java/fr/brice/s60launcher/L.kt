package fr.brice.s60launcher

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Langue de l'interface : français, anglais ou japonais, choisie
 * dans les réglages ou suivant le système. Toutes les chaînes
 * vivent dans res/values (français), res/values-en (anglais) et
 * res/values-ja (japonais) ; [s] les lit dans la locale choisie,
 * sans redémarrage ni réinstallation.
 */
object L {
    private var appContext: Context? = null
    private var localized: Context? = null
    private var localizedFor: String? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** Préférence brute : "system", "fr", "en" ou "ja". */
    fun pref(): String {
        val ctx = appContext ?: return "system"
        return ctx.getSharedPreferences("s60_launcher", Context.MODE_PRIVATE)
            .getString("language", "system") ?: "system"
    }

    fun setPref(value: String) {
        val ctx = appContext ?: return
        ctx.getSharedPreferences("s60_launcher", Context.MODE_PRIVATE)
            .edit().putString("language", value).apply()
        localized = null
        localizedFor = null
    }

    /** Locale effective : choix explicite, sinon système (fr/ja, sinon en). */
    fun locale(): Locale = when (pref()) {
        "fr" -> Locale.FRENCH
        "en" -> Locale.ENGLISH
        "ja" -> Locale.JAPANESE
        else -> when (Locale.getDefault().language) {
            "fr" -> Locale.FRENCH
            "ja" -> Locale.JAPANESE
            else -> Locale.ENGLISH
        }
    }

    fun isEnglish(): Boolean = locale().language == "en"

    private fun ctx(): Context? {
        val base = appContext ?: return null
        val key = locale().language
        localized?.let { if (localizedFor == key) return it }
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale())
        val wrapped = base.createConfigurationContext(config)
        localized = wrapped
        localizedFor = key
        return wrapped
    }

    fun s(resId: Int, vararg args: Any?): String {
        val c = ctx() ?: return ""
        return try {
            if (args.isEmpty()) c.getString(resId)
            else c.getString(resId, *args)
        } catch (_: Exception) {
            try {
                c.resources.getString(resId)
            } catch (_: Exception) {
                ""
            }
        }
    }
}

/** Point d'entrée : initialise la langue avant tout écran. */
class S60App : Application() {
    override fun onCreate() {
        super.onCreate()
        L.init(this)
    }
}
