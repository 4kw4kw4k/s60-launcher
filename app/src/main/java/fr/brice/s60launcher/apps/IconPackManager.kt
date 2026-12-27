package fr.brice.s60launcher.apps

import fr.brice.s60launcher.L
import fr.brice.s60launcher.R

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream

data class IconPack(val packageName: String, val label: String)

/** Contenu lu d'un pack : correspondances + habillage des icônes non mappées. */
data class IconPackData(
    val byComponent: Map<String, String> = emptyMap(),
    val byPackage: Map<String, String> = emptyMap(),
    val backs: List<String> = emptyList(),
    val mask: String? = null,
    val upon: String? = null,
    val scale: Float = 1f
) {
    val isEmpty: Boolean get() = byComponent.isEmpty() && backs.isEmpty() && mask == null
    /** Nom du drawable pour un composant, repli par package si l'activité diffère. */
    fun drawableFor(component: String): String? =
        byComponent[component] ?: byPackage[component.substringBefore('/')]
}

data class IconPackDiagnosis(
    val entries: Int,
    val coveredApps: Int,
    val totalApps: Int,
    val hasMasking: Boolean
)

/**
 * Compatibilité avec les packs d'icônes Android courants (conventions ADW / Nova / GO).
 * Un pack expose un fichier appfilter.xml qui associe chaque composant à un drawable,
 * plus éventuellement iconback/iconmask/iconupon/scale pour habiller les icônes
 * des applications non mappées.
 *
 * Point faible historique corrigé en 1.7.38 : l'appfilter vise souvent une
 * activité précise (splash, alias, ancienne activité principale) différente de
 * l'activité de lancement réelle sur l'appareil. La correspondance exacte seule
 * ne changeait alors qu'une icône sur dix. On retombe donc sur le package :
 * si le pack mappe n'importe quelle activité du package, son icône est utilisée.
 */
object IconPackManager {

    private val DISCOVERY_ACTIONS = listOf(
        "org.adw.launcher.THEMES",
        "com.gau.go.launcherex.theme",
        "com.teslacoilsw.launcher.THEME",
        "com.anddoes.launcher.THEME",
        "ginlemon.smartlauncher.THEME",
        "com.dlto.atom.launcher.THEME"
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
            .sortedWith(
                compareBy(
                    java.text.Collator.getInstance(
                        fr.brice.s60launcher.L.locale()
                    )
                ) { it.label }
            )
    }

    /** Lit l'appfilter du pack, où qu'il soit rangé. Jamais d'exception. */
    fun loadPack(context: Context, pack: String): IconPackData {
        val byComponent = HashMap<String, String>()
        var backs = listOf<String>()
        var mask: String? = null
        var upon: String? = null
        var scale = 1f

        fun absorb(parsed: ParsedFilter) {
            byComponent.putAll(parsed.items)
            if (parsed.backs.isNotEmpty()) backs = parsed.backs
            if (parsed.mask != null) mask = parsed.mask
            if (parsed.upon != null) upon = parsed.upon
            parsed.scale?.let { scale = it }
        }

        try {
            val res = context.packageManager.getResourcesForApplication(pack)
            // 1) res/xml/appfilter.xml (forme compilée, la plus courante)
            val xmlId = res.getIdentifier("appfilter", "xml", pack)
            if (xmlId != 0) {
                try { absorb(parse(res.getXml(xmlId))) } catch (_: Exception) { }
            }
            // 2) assets/appfilter.xml ou assets/xml/appfilter.xml
            if (byComponent.isEmpty()) {
                for (path in listOf("appfilter.xml", "xml/appfilter.xml")) {
                    try {
                        res.assets.open(path).use { absorb(parseStream(it)) }
                        if (byComponent.isNotEmpty()) break
                    } catch (_: Exception) { }
                }
            }
            // 3) res/raw/appfilter.xml
            if (byComponent.isEmpty()) {
                val rawId = res.getIdentifier("appfilter", "raw", pack)
                if (rawId != 0) {
                    try {
                        res.openRawResource(rawId).use { absorb(parseStream(it)) }
                    } catch (_: Exception) { }
                }
            }
        } catch (_: Exception) {
        }
        return IconPackData(
            byComponent = byComponent,
            byPackage = packageIndex(byComponent),
            backs = backs,
            mask = mask,
            upon = upon,
            scale = scale.coerceIn(0.3f, 1.5f)
        )
    }

    /** Ancienne API conservée : component -> drawable. */
    fun loadAppFilter(context: Context, pack: String): Map<String, String> =
        loadPack(context, pack).byComponent

    /**
     * Index package -> drawable. Quand un package a plusieurs entrées
     * (variantes d'activité), on préfère celle dont la classe évoque
     * l'activité principale, sinon la première rencontrée de façon stable.
     */
    fun packageIndex(byComponent: Map<String, String>): Map<String, String> {
        val best = HashMap<String, Pair<Int, String>>()
        for ((component, drawable) in byComponent) {
            val pkg = component.substringBefore('/')
            val cls = component.substringAfter('/', "").lowercase()
            val score = when {
                "launcher" in cls -> 4
                "main" in cls -> 3
                "home" in cls -> 2
                "splash" in cls -> 0
                else -> 1
            }
            val current = best[pkg]
            if (current == null || score > current.first) best[pkg] = score to drawable
        }
        return best.mapValues { it.value.second }
    }

    /** Combien d'applications installées le pack couvre réellement. */
    fun diagnose(
        context: Context,
        pack: String,
        installedComponents: List<String>
    ): IconPackDiagnosis {
        val data = loadPack(context, pack)
        val covered = installedComponents.count { data.drawableFor(it) != null }
        return IconPackDiagnosis(
            entries = data.byComponent.size,
            coveredApps = covered,
            totalApps = installedComponents.size,
            hasMasking = data.backs.isNotEmpty() || data.mask != null
        )
    }

    private class ParsedFilter {
        val items = HashMap<String, String>()
        var backs: List<String> = emptyList()
        var mask: String? = null
        var upon: String? = null
        var scale: Float? = null
    }

    private fun parseStream(input: InputStream): ParsedFilter {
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
        return parse(parser)
    }

    private fun parse(parser: XmlPullParser): ParsedFilter {
        val out = ParsedFilter()
        var event = parser.eventType
        var events = 0
        // Bornes anti-DoS : un appfilter hostile ou corrompu (entrées
        // dupliquées/invalides à l'infini) ne doit pas figer le menu.
        while (event != XmlPullParser.END_DOCUMENT && out.items.size < 30000 &&
            events < 300000
        ) {
            events++
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "item" -> {
                        val component = parser.getAttributeValue(null, "component")
                        val drawable = cleanDrawableName(
                            parser.getAttributeValue(null, "drawable")
                                ?: parser.getAttributeValue(null, "name")
                        )
                        if (!component.isNullOrEmpty() && component.length <= 512 &&
                            drawable != null
                        ) {
                            normalizeComponent(component)?.let { out.items[it] = drawable }
                        }
                    }
                    "iconback" -> out.backs = (1..5).mapNotNull {
                        cleanDrawableName(parser.getAttributeValue(null, "img$it"))
                    }
                    "iconmask" -> out.mask =
                        cleanDrawableName(parser.getAttributeValue(null, "img1"))
                    "iconupon" -> out.upon =
                        cleanDrawableName(parser.getAttributeValue(null, "img1"))
                    "scale" -> out.scale =
                        parser.getAttributeValue(null, "factor")?.toFloatOrNull()
                }
            }
            event = parser.next()
        }
        return out
    }

    /**
     * Nom de ressource simple uniquement : "@drawable/x", "x.png" et
     * "autre.package:drawable/x" sont ramenés à "x" ou rejetés, pour ne
     * jamais charger un drawable d'une autre application via getIdentifier.
     */
    fun cleanDrawableName(raw: String?): String? {
        if (raw.isNullOrEmpty() || raw.length > 256) return null
        var s = raw.trim()
        if (s.contains(':')) return null
        s = s.removePrefix("@drawable/").removePrefix("@mipmap/")
        for (ext in listOf(".png", ".webp", ".jpg", ".jpeg", ".xml")) {
            if (s.endsWith(ext)) { s = s.removeSuffix(ext); break }
        }
        if (s.isEmpty() || !s.all { it.isLetterOrDigit() || it == '_' }) return null
        return s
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
                throw java.io.IOException(L.s(R.string.s_appfilter_trop_volumineux))
            }
            return value
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val read = delegate.read(buffer, offset, length)
            if (read > 0) {
                total += read
                if (total > maxBytes) {
                    throw java.io.IOException(L.s(R.string.s_appfilter_trop_volumineux))
                }
            }
            return read
        }
        override fun close() = delegate.close()
    }

    /** "ComponentInfo{com.x/com.x.Main}" ou "com.x/com.x.Main" -> "com.x/.Main" (forme aplatie). */
    fun normalizeComponent(raw: String): String? {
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

    /**
     * Charge un drawable du pack, y compris adaptatif (XML anydpi-v26)
     * et vectoriel : on passe par le contexte du pack pour que son thème
     * et ses ressources internes (foreground/background) se résolvent.
     */
    fun loadDrawable(context: Context, pack: String, drawableName: String): Drawable? {
        return try {
            val packContext = try {
                context.createPackageContext(pack, 0)
            } catch (_: Exception) {
                context
            }
            val res = packContext.resources
            var id = res.getIdentifier(drawableName, "drawable", pack)
            if (id == 0) id = res.getIdentifier(drawableName, "mipmap", pack)
            if (id == 0) null
            else try {
                res.getDrawable(id, packContext.theme)
            } catch (_: Exception) {
                @Suppress("DEPRECATION") res.getDrawable(id)
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Habille une icône non mappée avec le fond/masque du pack, quand il
     * en déclare un (iconback/iconmask/iconupon/scale). Rendu borné à
     * 144 px, aucune allocation proportionnelle à la source.
     */
    fun applyMasking(
        context: Context,
        pack: String,
        data: IconPackData,
        original: Drawable,
        seed: String
    ): Drawable? {
        if (data.backs.isEmpty() && data.mask == null) return null
        return try {
            val size = 144
            val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(result)
            val full = Rect(0, 0, size, size)
            if (data.backs.isNotEmpty()) {
                // Fond stable par application, comme les lanceurs courants.
                val backName = data.backs[Math.abs(seed.hashCode()) % data.backs.size]
                loadDrawable(context, pack, backName)?.let {
                    it.bounds = full
                    it.draw(canvas)
                }
            }
            val iconLayer = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val iconCanvas = Canvas(iconLayer)
            val scaled = (size * data.scale).toInt().coerceIn(16, size)
            val offset = (size - scaled) / 2
            original.bounds = Rect(offset, offset, offset + scaled, offset + scaled)
            original.draw(iconCanvas)
            if (data.mask != null) {
                loadDrawable(context, pack, data.mask)?.let { maskDrawable ->
                    val maskBitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                    val maskCanvas = Canvas(maskBitmap)
                    maskDrawable.bounds = full
                    maskDrawable.draw(maskCanvas)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                    }
                    iconCanvas.drawBitmap(maskBitmap, 0f, 0f, paint)
                    maskBitmap.recycle()
                }
            }
            canvas.drawBitmap(iconLayer, 0f, 0f, null)
            iconLayer.recycle()
            if (data.upon != null) {
                loadDrawable(context, pack, data.upon)?.let {
                    it.bounds = full
                    it.draw(canvas)
                }
            }
            BitmapDrawable(context.resources, result)
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }
}
