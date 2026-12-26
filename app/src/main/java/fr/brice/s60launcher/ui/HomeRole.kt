package fr.brice.s60launcher.ui

import fr.brice.s60launcher.L
import fr.brice.s60launcher.R

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast

/**
 * Choix du launcher par défaut.
 *
 * RoleManager n'existe qu'à partir d'Android 10 (API 29) : il est
 * isolé dans [requestApi29], appelée uniquement derrière le garde de
 * version, pour que la classe ne soit jamais chargée sur Android 5.
 * Avant, on ouvre l'écran système « Accueil » (API 21+) puis les
 * réglages généraux, avec l'explication du chemin manuel.
 */
object HomeRole {

    /** Retourne true si un écran système a été ouvert. */
    fun request(activity: Activity, onLeaving: () -> Unit): Boolean {
        if (Build.VERSION.SDK_INT >= 29) {
            return requestApi29(activity, onLeaving)
        }
        val actions = listOf(
            // Settings.ACTION_HOME_SETTINGS, présent depuis l'API 21.
            "android.settings.HOME_SETTINGS",
            Settings.ACTION_SETTINGS
        )
        for (action in actions) {
            try {
                onLeaving()
                activity.startActivity(
                    Intent(action).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_NO_HISTORY or
                            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                    )
                )
                Toast.makeText(
                    activity,
                    L.s(R.string.s_choisissez_s60_launcher_comme_applicatio),
                    Toast.LENGTH_LONG
                ).show()
                return true
            } catch (_: Exception) {
                // Écran suivant.
            }
        }
        Toast.makeText(
            activity,
            L.s(R.string.s_ouvrez_reglages_android_applications) +
                L.s(R.string.s_applications_par_defaut_accueil),
            Toast.LENGTH_LONG
        ).show()
        return false
    }

    private fun requestApi29(activity: Activity, onLeaving: () -> Unit): Boolean {
        try {
            val roleManager = activity.getSystemService(
                Context.ROLE_SERVICE
            ) as? RoleManager
            if (roleManager != null &&
                roleManager.isRoleAvailable(RoleManager.ROLE_HOME)
            ) {
                if (roleManager.isRoleHeld(RoleManager.ROLE_HOME)) {
                    Toast.makeText(
                        activity,
                        L.s(R.string.s_s60_launcher_est_deja_le_launcher_par_de),
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    onLeaving()
                    @Suppress("DEPRECATION")
                    activity.startActivityForResult(
                        roleManager.createRequestRoleIntent(
                            RoleManager.ROLE_HOME
                        ),
                        REQUEST_HOME_ROLE
                    )
                }
                return true
            }
        } catch (_: Exception) {
        }
        return try {
            onLeaving()
            activity.startActivity(
                Intent(Settings.ACTION_HOME_SETTINGS).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_NO_HISTORY or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
            )
            true
        } catch (_: Exception) {
            Toast.makeText(
                activity,
                L.s(R.string.s_ouvrez_reglages_android_applications) +
                    L.s(R.string.s_applications_par_defaut_accueil),
                Toast.LENGTH_LONG
            ).show()
            false
        }
    }

    const val REQUEST_HOME_ROLE = 43
}
