package fr.brice.s60launcher.music

import android.app.Notification
import android.app.PendingIntent
import android.graphics.drawable.Drawable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Instantané d'une notification active, pour l'écran Notifications. */
data class NotifItem(
    val key: String,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val postTime: Long,
    val clearable: Boolean,
    val contentIntent: PendingIntent?,
    val icon: Drawable?
)

/**
 * Service d'écoute des notifications.
 * Il est indispensable pour qu'Android autorise MediaSessionManager.getActiveSessions()
 * et alimente le bouton et l'écran Notifications de l'accueil.
 */
class MediaNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        instance = this
        refresh()
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        notificationCount = 0
        items = emptyList()
        badgeCounts = emptyMap()
        lastSignature = null
        labelCache.clear()
        iconCache.clear()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = refresh()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = refresh()

    // Signature du dernier instantané : le sondage de l'écran
    // Notifications (3 s) et chaque publication reconstruisaient
    // toutes les icônes et libellés même sans aucun changement.
    private var lastSignature: Long? = null
    private val labelCache = mutableMapOf<String, String>()
    private val iconCache = LinkedHashMap<String, Drawable?>(16, 0.75f, true)

    fun refresh() {
        val active = try {
            activeNotifications?.toList() ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        // Signature sur tout ce qui s'affiche ou se compte : clé,
        // horodatage, titre/texte (une notification de progression se
        // met à jour sans changer d'horodatage), effaçable, ongoing.
        var signature = active.size.toLong()
        for (sbn in active) {
            val extras = sbn.notification.extras
            signature = signature * 31 + sbn.key.hashCode()
            signature = signature * 31 + sbn.postTime
            signature = signature * 31 +
                (extras.getCharSequence(Notification.EXTRA_TITLE)
                    ?.hashCode() ?: 0)
            signature = signature * 31 +
                (extras.getCharSequence(Notification.EXTRA_TEXT)
                    ?.hashCode() ?: 0)
            signature = signature * 31 +
                (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                    ?.hashCode() ?: 0)
            signature = signature * 31 + sbn.notification.flags
            signature = signature * 31 + if (sbn.isClearable) 1 else 0
            signature = signature * 31 + if (sbn.isOngoing) 1 else 0
        }
        if (signature == lastSignature) return
        lastSignature = signature
        val sorted = active
            .filter { (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 }
            .sortedByDescending { it.postTime }
        notificationCount = sorted.count { it.isClearable }
        // Plafond d'affichage : une application qui inonde de
        // notifications ne doit pas faire charger des centaines
        // d'icônes et de libellés à chaque publication.
        items = sorted.take(100).map { sbn -> toItem(sbn) }
        // Pastilles par application : on compte aussi les notifications
        // non effaçables (cas de DPAD SMS), on exclut les services
        // persistants (ongoing, musique), et un résumé de groupe ne
        // compte que si ses enfants sont absents (pas de doublon).
        val badges = active
            .filter { !it.isOngoing && it.packageName != packageName &&
                it.notification.category != Notification.CATEGORY_TRANSPORT &&
                it.notification.category != Notification.CATEGORY_SERVICE }
            .groupBy { it.packageName }
            .mapValues { (_, list) ->
                val children = list.count {
                    (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0
                }
                if (children > 0) children else list.size
            }
            .filterValues { it > 0 }
        // Référence stable si le contenu ne change pas : l'accueil
        // compare les pastilles chaque seconde.
        if (badges != badgeCounts) badgeCounts = badges
    }

    private fun toItem(sbn: StatusBarNotification): NotifItem {
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()
            ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
            ?: ""
        val appLabel = labelCache.getOrPut(sbn.packageName) {
            try {
                packageManager.getApplicationLabel(
                    packageManager.getApplicationInfo(sbn.packageName, 0)
                ).toString()
            } catch (_: Exception) {
                sbn.packageName
            }
        }
        val icon = cachedIcon(sbn)
        return NotifItem(
            key = sbn.key,
            packageName = sbn.packageName,
            appLabel = appLabel.take(100),
            title = title.ifEmpty { appLabel }.take(200),
            text = text.take(1000),
            postTime = sbn.postTime,
            clearable = sbn.isClearable,
            contentIntent = sbn.notification.contentIntent,
            icon = icon
        )
    }

    /**
     * Icône en cache par package + ressource : loadDrawable() et
     * getApplicationIcon() sont des IPC coûteux refaits à chaque
     * publication. Copie mutée à chaque usage, un Drawable partagé
     * entre lignes verrait ses bornes écrasées. Cache borné à 32.
     */
    private fun cachedIcon(sbn: StatusBarNotification): Drawable? {
        // getSmallIcon()/Icon datent de l'API 23 : avant, icône de
        // l'application émettrice, mise en cache par package.
        val key = if (android.os.Build.VERSION.SDK_INT >= 23) {
            NotificationIconCompat.cacheKey(sbn)
        } else {
            sbn.packageName + "|app"
        }
        if (key == null) {
            // Icône bitmap/URI propre à cette notification : pas de cache.
            return try {
                shrinkIcon(NotificationIconCompat.load(this, sbn))
            } catch (_: Exception) {
                null
            }
        }
        if (!iconCache.containsKey(key)) {
            iconCache[key] = try {
                shrinkIcon(
                    if (android.os.Build.VERSION.SDK_INT >= 23) {
                        NotificationIconCompat.load(this, sbn)
                    } else {
                        packageManager.getApplicationIcon(sbn.packageName)
                    }
                )
            } catch (_: Exception) {
                null
            }
            while (iconCache.size > 32) {
                val eldest = iconCache.keys.firstOrNull() ?: break
                iconCache.remove(eldest)
            }
        }
        val cached = iconCache[key]
        return cached?.constantState?.newDrawable()?.mutate() ?: cached
    }

    /** Réduit une icône bitmap démesurée fournie par une autre app. */
    private fun shrinkIcon(icon: Drawable?): Drawable? {
        val bmp = (icon as? android.graphics.drawable.BitmapDrawable)?.bitmap
            ?: return icon
        val max = maxOf(bmp.width, bmp.height)
        if (max <= 144) return icon
        val scale = 144f / max
        val scaled = android.graphics.Bitmap.createScaledBitmap(
            bmp, (bmp.width * scale).toInt().coerceAtLeast(1),
            (bmp.height * scale).toInt().coerceAtLeast(1), true
        )
        return android.graphics.drawable.BitmapDrawable(resources, scaled)
    }

    companion object {
        @Volatile var instance: MediaNotificationListener? = null
        @Volatile var notificationCount: Int = 0
        @Volatile var items: List<NotifItem> = emptyList()
        @Volatile var badgeCounts: Map<String, Int> = emptyMap()
    }
}
