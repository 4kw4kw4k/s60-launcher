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
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = refresh()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = refresh()

    fun refresh() {
        val active = try {
            activeNotifications?.toList() ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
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
        badgeCounts = active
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
        val appLabel = try {
            packageManager.getApplicationLabel(
                packageManager.getApplicationInfo(sbn.packageName, 0)
            ).toString()
        } catch (_: Exception) {
            sbn.packageName
        }
        val icon = try {
            shrinkIcon(
                sbn.notification.smallIcon?.loadDrawable(this)
                    ?: packageManager.getApplicationIcon(sbn.packageName)
            )
        } catch (_: Exception) {
            null
        }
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
