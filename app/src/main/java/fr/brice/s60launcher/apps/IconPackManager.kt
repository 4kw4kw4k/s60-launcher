package fr.brice.s60launcher.apps

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream

data class IconPack(val packageName: String, val label: String)

/**
 * Compatibilité avec les packs d'icônes Android courants (conventions ADW / Nova / GO).
 * Un pack expose un fichier appfilter.xml qui associe chaque composant à un drawable.
 */
object IconPackManager {

    private val DISCOVERY_ACTIONS = listOf(
        "org.adw.launcher.THEMES",
        "com.gau.go.launcherex.theme",
        "com.teslacoilsw.launcher.THEME"
    )

    fun discover(context: Context): List<IconPack> {
        val pm = context.packageManager
        val found = LinkedHashMap<String, String>()
        for (action in DISCOVERY_ACTIONS) {
            try {
                val list = pm.queryIntentActivities(Intent(action), 0)
                for (ri in list) {
                    val pkg = ri.activityInfo.packageName
                    if (pkg != context.packageName && !found.containsKey(pkg)) {
                        found[pkg] = ri.loadLabel(pm).toString()
                    }
                }
            } catch (_: Exception) {
                // Un pack illisible ne doit jamais bloquer les réglages.
            }
        }
        return found.entries
            .map { IconPack(it.key, it.value) }
            .sortedBy { it.label.lowercase() }
    }

    /** Retourne component ("package/class") -> nom du drawable dans le pack. */
    fun loadAppFilter(context: Context, pack: String): Map<String, String> {
        val result = HashMap<String, String>()
        try {
            val res = context.packageManager.getResourcesForApplication(pack)
            val xmlId = res.getIdentifier("appfilter", "xml", pack)
            if (xmlId != 0) {
                parse(res.getXml(xmlId), result)
                if (result.isNotEmpty()) return result
            }
            // Repli : assets/appfilter.xml
            try {
                res.assets.open("appfilter.xml").use { input ->
                    val factory = XmlPullParserFactory.newInstance()
                    // Le fichier vient d'une autre application : interdire
                    // les entités externes (XXE) quand le parseur le permet.
                    try {
                        factory.setFeature(
                            "http://xmlpull.org/v1/doc/features.html#process-namespaces", false
                        )
                    } catch (_: Exception) {
                    }
                    val parser = factory.newPullParser()
                    try {
                        parser.setFeature(
                            "http://xmlpull.org/v1/doc/features.html#process-docdecl", false
                        )
                    } catch (_: Exception) {
                    }
                    parser.setInput(BoundedInputStream(input, 8L * 1024 * 1024), "UTF-8")
                    parse(parser, result)
                }
            } catch (_: Exception) {
            }
        } catch (_: Exception) {
        }
        return result
    }

    private fun parse(parser: XmlPullParser, out: MutableMap<String, String>) {
        var event = parser.eventType
        var events = 0
        // Bornes anti-DoS : un appfilter hostile ou corrompu (entrées
        // dupliquées/invalides à l'infini) ne doit pas figer le menu.
        while (event != XmlPullParser.END_DOCUMENT && out.size < 20000 &&
            events < 200000
        ) {
            events++
            if (event == XmlPullParser.START_TAG && parser.name == "item") {
                val component = parser.getAttributeValue(null, "component")
                val drawable = parser.getAttributeValue(null, "drawable")
                if (!component.isNullOrEmpty() && component.length <= 512 &&
                    !drawable.isNullOrEmpty() && drawable.length <= 256 &&
                    // Nom de ressource simple uniquement : un nom du type
                    // "autre.package:drawable/x" chargerait un drawable
                    // d'une autre application via getIdentifier.
                    drawable.all { it.isLetterOrDigit() || it == '_' }
                ) {
                    normalizeComponent(component)?.let { out[it] = drawable }
                }
            }
            event = parser.next()
        }
    }

    /** Flux borné : au-delà de [maxBytes], la lecture échoue proprement. */
    private class BoundedInputStream(
        private val delegate: InputStream,
        private val maxBytes: Long
    ) : InputStream() {
        private var total = 0L
        override fun read(): Int {
            val value = delegate.read()
            if (value >= 0 && ++total > maxBytes) {
                throw java.io.IOException("appfilter trop volumineux")
            }
            return value
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val read = delegate.read(buffer, offset, length)
            if (read > 0) {
                total += read
                if (total > maxBytes) {
                    throw java.io.IOException("appfilter trop volumineux")
                }
            }
            return read
        }
        override fun close() = delegate.close()
    }

    /** "ComponentInfo{com.x/com.x.Main}" ou "com.x/com.x.Main" -> "com.x/com.x.Main" (forme aplatie). */
    private fun normalizeComponent(raw: String): String? {
        var s = raw.trim()
        if (s.startsWith("ComponentInfo{") && s.endsWith("}")) {
            s = s.removePrefix("ComponentInfo{").removeSuffix("}")
        }
        if (!s.contains('/')) return null
        val pkg = s.substringBefore('/')
        var cls = s.substringAfter('/')
        if (cls.startsWith(".")) cls = pkg + cls
        // Forme aplatie courte utilisée par ComponentName.flattenToString()
        return if (cls.startsWith("$pkg.")) "$pkg/${cls.removePrefix(pkg)}" else "$pkg/$cls"
    }

    fun loadDrawable(context: Context, pack: String, drawableName: String): Drawable? {
        return try {
            val res = context.packageManager.getResourcesForApplication(pack)
            var id = res.getIdentifier(drawableName, "drawable", pack)
            if (id == 0) id = res.getIdentifier(drawableName, "mipmap", pack)
            if (id == 0) null else res.getDrawable(id, null)
        } catch (_: Exception) {
            null
        }
    }
}
