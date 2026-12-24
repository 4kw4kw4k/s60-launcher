package fr.brice.s60launcher.music

import android.content.Context
import android.graphics.drawable.Drawable
import android.service.notification.StatusBarNotification

/**
 * Icône d'une notification via android.graphics.drawable.Icon.
 *
 * Notification.getSmallIcon() et la classe Icon datent d'Android 6
 * (API 23) : ce code est isolé ici et n'est appelé que derrière un
 * garde SDK >= 23. Sur Android 5.0/5.1, l'appelant retombe sur
 * l'icône de l'application émettrice, qui existe depuis toujours.
 */
object NotificationIconCompat {

    /** Clé de cache stable, ou null si l'icône n'est pas cachable. */
    fun cacheKey(sbn: StatusBarNotification): String? {
        val small = sbn.notification.smallIcon ?: return sbn.packageName + "|app"
        // getType()/getResPackage()/getResId() datent de l'API 28 :
        // entre 23 et 27, pas de clé stable, on ne met pas en cache.
        if (android.os.Build.VERSION.SDK_INT < 28) return null
        return if (small.type == android.graphics.drawable.Icon.TYPE_RESOURCE) {
            sbn.packageName + "|" + small.resPackage + "|" + small.resId
        } else {
            null
        }
    }

    fun load(context: Context, sbn: StatusBarNotification): Drawable? {
        val small = sbn.notification.smallIcon
        return small?.loadDrawable(context)
            ?: context.packageManager.getApplicationIcon(sbn.packageName)
    }
}
