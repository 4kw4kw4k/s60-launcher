package fr.brice.s60launcher.apps

import fr.brice.s60launcher.L
import fr.brice.s60launcher.R

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.provider.MediaStore
import android.widget.Toast
import fr.brice.s60launcher.music.MusicController
import fr.brice.s60launcher.prefs.Prefs
import fr.brice.s60launcher.ui.DrawerActivity
import fr.brice.s60launcher.ui.NotificationsActivity
import fr.brice.s60launcher.ui.SettingsActivity

/** Exécution des actions des touches programmables et des raccourcis système. */
object ActionExecutor {

    fun label(context: Context, action: String): String {
        if (action.startsWith(Prefs.ACTION_APP_PREFIX)) {
            val component = action.removePrefix(Prefs.ACTION_APP_PREFIX)
            return AppRepository(context).labelFor(component)
        }
        return Prefs.actionLabel(action)
    }

    fun execute(context: Context, action: String) {
        val ok = when {
            action == Prefs.ACTION_MENU -> start(context, Intent(context, DrawerActivity::class.java))
            action == Prefs.ACTION_SETTINGS -> start(context, Intent(context, SettingsActivity::class.java))
            action == Prefs.ACTION_NOTIFICATIONS -> start(context, Intent(context, NotificationsActivity::class.java))
            action == Prefs.ACTION_CONTACTS -> start(
                context,
                Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI)
            )
            action == Prefs.ACTION_PHONE -> start(context, Intent(Intent.ACTION_DIAL))
            action == Prefs.ACTION_MESSAGES -> start(
                context,
                Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))
            )
            action == Prefs.ACTION_CAMERA -> start(
                context,
                Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            ) || start(context, Intent(MediaStore.ACTION_IMAGE_CAPTURE))
            action == Prefs.ACTION_MUSIC -> {
                val music = MusicController(context)
                music.refresh()
                music.openPlayer() || start(
                    context,
                    Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                ) || start(context, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC))
            }
            action.startsWith(Prefs.ACTION_APP_PREFIX) ->
                AppRepository(context).launchComponent(action.removePrefix(Prefs.ACTION_APP_PREFIX))
            else -> start(context, Intent(context, DrawerActivity::class.java))
        }
        if (!ok) {
            Toast.makeText(context, L.s(R.string.s_aucune_application_pour_cette_action), Toast.LENGTH_SHORT).show()
        }
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        // Nos écrans restent dans la tâche de l'accueil ; les applications
        // externes partent dans leur propre tâche, sinon le Keitai affiche
        // « Another App is running. Display? » sur Home.
        val internal = intent.component?.packageName == context.packageName
        if (internal) {
            // Réutiliser l'écran interne déjà ouvert au lieu d'en empiler
            // un second au-dessus de l'accueil.
            intent.addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        if (!internal || context !is android.app.Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    } catch (_: Exception) {
        false
    }
}
