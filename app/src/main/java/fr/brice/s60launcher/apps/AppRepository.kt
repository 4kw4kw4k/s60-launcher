package fr.brice.s60launcher.apps

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import fr.brice.s60launcher.prefs.Prefs
import java.io.File
import java.text.Collator
import java.util.Locale

data class AppEntry(
    val component: String, // "package/class"
    val label: String
) {
    val packageName: String get() = component.substringBefore('/')
    fun componentName(): ComponentName = ComponentName.unflattenFromString(component)
        ?: ComponentName(packageName, component.substringAfter('/'))
}

/** Détection des applications lançables, lancement et résolution des icônes. */
class AppRepository(private val context: Context) {
    private val appContext = context.applicationContext

    init {
        ensurePackageReceiver(appContext)
    }
    private val pm: PackageManager = appContext.packageManager
    private val prefs = Prefs(appContext)

    fun loadApps(): List<AppEntry> {
        val orderKey = prefs.appOrder().hashCode()
        val now = android.os.SystemClock.elapsedRealtime()
        synchronized(appsLock) {
            val cached = cachedApps
            if (cached != null && cachedAppsOrderKey == orderKey &&
                now - cachedAppsAt < 60_000L) return cached
        }
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            pm.queryIntentActivities(intent, 0)
        } catch (_: Exception) {
            emptyList()
        }
        val collator = Collator.getInstance(fr.brice.s60launcher.L.locale()).apply { strength = Collator.PRIMARY }
        val apps = resolved
            // On masque l'écran d'accueil lui-même, mais on garde l'entrée
            // « Réglages S60 » (activity-alias) visible dans le menu.
            .filter {
                !(it.activityInfo.packageName == appContext.packageName &&
                    it.activityInfo.name.endsWith(".HomeActivity"))
            }
            .map {
                val cn = ComponentName(it.activityInfo.packageName, it.activityInfo.name)
                AppEntry(cn.flattenToString(), it.loadLabel(pm).toString())
            }
            .distinctBy { it.component }
            .sortedWith(compareBy(collator) { it.label })

        val order = prefs.appOrder()
        val result = if (order.isEmpty()) apps else {
            val rank = order.withIndex().associate { it.value to it.index }
            apps.sortedWith(
                compareBy<AppEntry> { rank[it.component] ?: Int.MAX_VALUE }
                    .thenBy(collator) { it.label }
            )
        }
        synchronized(appsLock) {
            cachedApps = result
            cachedAppsAt = android.os.SystemClock.elapsedRealtime()
            cachedAppsOrderKey = orderKey
        }
        return result
    }

    fun launch(entry: AppEntry): Boolean = launchComponent(entry.component)

    fun launchComponent(component: String): Boolean {
        val cn = ComponentName.unflattenFromString(component) ?: return false
        // Nos propres écrans (Réglages S60, Notifications) doivent rester
        // dans la tâche de l'accueil : lancés en nouvelle tâche, le Keitai
        // les voit comme une autre application en arrière-plan et affiche
        // « Another App is running. Display? » à l'appui sur Home.
        if (cn.packageName == context.packageName) {
            val target = when {
                cn.className.endsWith("SettingsAlias") ->
                    "fr.brice.s60launcher.ui.SettingsActivity"
                cn.className.endsWith("NotificationsAlias") ->
                    "fr.brice.s60launcher.ui.NotificationsActivity"
                else -> cn.className
            }
            val internal = Intent().setComponent(
                ComponentName(context.packageName, target)
            ).addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            if (context !is android.app.Activity) {
                internal.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return try {
                context.startActivity(internal)
                true
            } catch (_: Exception) {
                false
            }
        }
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(cn)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun entryFor(component: String, all: List<AppEntry>): AppEntry? =
        all.firstOrNull { it.component == component }

    fun labelFor(component: String): String {
        val cn = ComponentName.unflattenFromString(component) ?: return component
        return try {
            pm.getActivityInfo(cn, 0).loadLabel(pm).toString()
        } catch (_: Exception) {
            cn.packageName
        }
    }

    fun iconFor(entry: AppEntry): Drawable? {
        val pack = prefs.iconPack
        val custom = prefs.customIcon(entry.component)
        val customStamp = if (custom != null) {
            File(File(appContext.filesDir, "custom_icons"), File(custom).name).lastModified()
        } else 0L
        val manual = prefs.packIconChoice(entry.component)
        val cacheKey = "$pack|${custom ?: ""}|$customStamp|${manual ?: ""}|${entry.component}"
        synchronized(iconLock) {
            if (iconCache.containsKey(cacheKey)) {
                val cached = iconCache[cacheKey]
                return cached?.constantState?.newDrawable()?.mutate() ?: cached
            }
        }

        var icon: Drawable? = null
        if (custom != null) {
            // Le nom vient des préférences : refuser toute traversée de
            // chemin hors du dossier des icônes personnalisées.
            val dir = File(appContext.filesDir, "custom_icons")
            val file = File(dir, File(custom).name)
            if (file.exists()) {
                decodeSampledIcon(file)?.let {
                    icon = BitmapDrawable(appContext.resources, it)
                }
            }
        }
        if (icon == null && manual != null) {
            val manualPack = manual.substringBefore('|')
            val manualDrawable = manual.substringAfter('|', "")
            if (manualPack.isNotEmpty() && manualDrawable.isNotEmpty()) {
                icon = IconPackManager.loadDrawable(appContext, manualPack, manualDrawable)
            }
        }
        if (icon == null && pack.isNotEmpty()) {
            icon = iconFromPack(pack, entry)
        }
        if (icon == null) {
            icon = try {
                pm.getActivityIcon(entry.componentName())
            } catch (_: Exception) {
                try { pm.getApplicationIcon(entry.packageName) } catch (_: Exception) { null }
            }
            // Icône non mappée : habillage fond/masque du pack s'il en
            // déclare un, sinon icône d'origine inchangée.
            val original = icon
            if (original != null && pack.isNotEmpty()) {
                val data = packData(pack)
                if (data.backs.isNotEmpty() || data.mask != null) {
                    icon = IconPackManager.applyMasking(
                        appContext, pack, data, original, entry.packageName
                    ) ?: original
                }
            }
        }
        icon = shrinkIcon(icon)
        synchronized(iconLock) {
            iconCache[cacheKey] = icon
            trimIconCache()
        }
        // Copie mutée : un même Drawable partagé entre plusieurs vues
        // peut voir ses bornes écrasées par l'une d'elles.
        return icon?.constantState?.newDrawable()?.mutate() ?: icon
    }

    private fun decodeSampledIcon(file: File): android.graphics.Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            // Pas de plafond bas sur sample : une image aux dimensions
            // démesurées (bombe de décompression) doit être réduite
            // jusqu'à la taille d'affichage, pas décodée presque entière.
            while ((bounds.outWidth / sample > 144 ||
                    bounds.outHeight / sample > 144) && sample < 1048576
            ) {
                sample *= 2
            }
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
        } catch (_: Exception) {
            null
        }
    }

    /** Données du pack, cache partagé entre accueil, menu et sélecteur. */
    private fun packData(pack: String): IconPackData {
        synchronized(iconLock) {
            if (cachedPackName == pack) cachedPackData?.let { return it }
        }
        val data = IconPackManager.loadPack(appContext, pack)
        synchronized(iconLock) {
            cachedPackName = pack
            cachedPackData = data
        }
        return data
    }

    private fun iconFromPack(pack: String, entry: AppEntry): Drawable? {
        // Correspondance exacte, sinon n'importe quelle activité du
        // même package (l'appfilter vise souvent une autre activité
        // que celle de lancement : alias, splash, ancienne principale).
        val drawableName = packData(pack).drawableFor(entry.component) ?: return null
        return IconPackManager.loadDrawable(appContext, pack, drawableName)
    }

    fun clearIconCache() {
        synchronized(iconLock) {
            iconCache.clear()
            cachedPackName = null
            cachedPackData = null
        }
    }

    /** Réduit les grosses icônes bitmap à la taille d'affichage réelle. */
    private fun shrinkIcon(icon: Drawable?): Drawable? {
        val bmp = (icon as? BitmapDrawable)?.bitmap ?: return icon
        val max = maxOf(bmp.width, bmp.height)
        if (max <= 144) return icon
        val scale = 144f / max
        val scaled = android.graphics.Bitmap.createScaledBitmap(
            bmp, (bmp.width * scale).toInt().coerceAtLeast(1),
            (bmp.height * scale).toInt().coerceAtLeast(1), true)
        return BitmapDrawable(appContext.resources, scaled)
    }

    companion object {
        // Cache partagé entre accueil, menu et sélecteur : LRU borné en
        // nombre d'entrées et en poids bitmap estimé (~3 Mo max).
        private val iconLock = Any()
        private var cachedPackName: String? = null
        private var cachedPackData: IconPackData? = null
        private val iconCache = LinkedHashMap<String, Drawable?>(64, 0.75f, true)
        private fun trimIconCache() {
            var bytes = 0L
            for (d in iconCache.values) {
                val b = (d as? BitmapDrawable)?.bitmap
                if (b != null) bytes += b.allocationByteCount.toLong()
            }
            val it = iconCache.entries.iterator()
            while ((iconCache.size > 96 || bytes > 3L * 1024 * 1024) && it.hasNext()) {
                val e = it.next()
                val b = (e.value as? BitmapDrawable)?.bitmap
                if (b != null) bytes -= b.allocationByteCount.toLong()
                it.remove()
            }
        }
        private val appsLock = Any()
        @Volatile private var cachedApps: List<AppEntry>? = null
        @Volatile private var cachedAppsAt = 0L
        @Volatile private var cachedAppsOrderKey = 0

        // Installation / désinstallation / mise à jour d'une app :
        // invalider les caches tout de suite au lieu de re-sonder
        // PackageManager toutes les 20 s à chaque retour accueil.
        // Récepteur dynamique pour la vie du processus (un launcher
        // vit longtemps, c'est voulu), aucun service ni wake lock.
        @Volatile private var packageReceiverRegistered = false

        private fun ensurePackageReceiver(appContext: Context) {
            if (packageReceiverRegistered) return
            synchronized(appsLock) {
                if (packageReceiverRegistered) return
                try {
                    val receiver = object : BroadcastReceiver() {
                        override fun onReceive(
                            context: Context?,
                            intent: Intent?
                        ) {
                            synchronized(appsLock) { cachedApps = null }
                            synchronized(iconLock) {
                                iconCache.clear()
                                cachedPackName = null
                                cachedPackData = null
                            }
                        }
                    }
                    val filter = IntentFilter().apply {
                        addAction(Intent.ACTION_PACKAGE_ADDED)
                        addAction(Intent.ACTION_PACKAGE_REMOVED)
                        addAction(Intent.ACTION_PACKAGE_REPLACED)
                        addDataScheme("package")
                    }
                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                        appContext.registerReceiver(
                            receiver, filter, Context.RECEIVER_EXPORTED
                        )
                    } else {
                        appContext.registerReceiver(receiver, filter)
                    }
                    packageReceiverRegistered = true
                } catch (_: Exception) {
                    // Sans récepteur, le TTL de 60 s reste le filet.
                }
            }
        }
    }

    /** Composant par défaut pour une intention système (téléphone, SMS, photo…). */
    fun resolveDefault(intent: Intent): String? {
        return try {
            val ri = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) ?: return null
            ComponentName(ri.activityInfo.packageName, ri.activityInfo.name).flattenToString()
        } catch (_: Exception) {
            null
        }
    }
}
