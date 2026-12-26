package fr.brice.s60launcher.ui

import android.app.Activity
import android.app.Dialog
import android.os.Build
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.ScrollView
import android.widget.TextView
import fr.brice.s60launcher.L
import fr.brice.s60launcher.R

/**
 * Normalisation défensive des touches de navigation.
 *
 * Le D-pad standard envoie KEYCODE_DPAD_*, mais certains firmwares
 * Keitai envoient des variantes : KEYCODE_NAVIGATE_* (navigation
 * spatiale Android), TAB/Maj+TAB, PAGE_UP/DOWN, ou les boutons
 * manette. Et le Kyocera KYF42 possède un « pointeur十字キー » :
 * appui long sur F3, le D-pad déplace alors un curseur souris au
 * lieu d'envoyer des touches (événements MotionEvent hover). Le
 * diagnostic ci-dessous distingue ces cas sur l'appareil réel :
 * si les flèches n'y produisent que des lignes MOTION, c'est le
 * mode pointeur du firmware, pas un keyCode exotique.
 */
object Keys {

    /** Historique borné des derniers événements, pour le diagnostic. */
    private val history = ArrayDeque<String>()
    private var lastMotionAt = 0L

    /** Code canonique DPAD_* / CENTER, ou le code d'origine. */
    fun normalize(event: KeyEvent): Int = when (event.keyCode) {
        KeyEvent.KEYCODE_NAVIGATE_PREVIOUS -> KeyEvent.KEYCODE_DPAD_UP
        KeyEvent.KEYCODE_NAVIGATE_NEXT -> KeyEvent.KEYCODE_DPAD_DOWN
        KeyEvent.KEYCODE_NAVIGATE_IN -> KeyEvent.KEYCODE_DPAD_CENTER
        KeyEvent.KEYCODE_NAVIGATE_OUT -> KeyEvent.KEYCODE_BACK
        KeyEvent.KEYCODE_TAB ->
            if (event.isShiftPressed) KeyEvent.KEYCODE_DPAD_UP
            else KeyEvent.KEYCODE_DPAD_DOWN
        KeyEvent.KEYCODE_PAGE_DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
        KeyEvent.KEYCODE_PAGE_UP -> KeyEvent.KEYCODE_DPAD_UP
        // Boutons manette / télécommande rencontrés sur certains flips.
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_SELECT,
        KeyEvent.KEYCODE_BUTTON_START -> KeyEvent.KEYCODE_DPAD_CENTER
        KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_BACK
        else -> event.keyCode
    }

    /**
     * Événement canonique à re-dispatcher, ou null si le code est
     * déjà standard. Le scanCode et la source d'origine sont gardés,
     * donc l'apprentissage des touches programmables reste exact.
     */
    fun canonical(event: KeyEvent): KeyEvent? {
        val code = normalize(event)
        if (code == event.keyCode) return null
        return KeyEvent(
            event.downTime, event.eventTime, event.action, code,
            event.repeatCount, event.metaState, event.deviceId,
            event.scanCode, event.flags, event.source
        )
    }

    fun record(event: KeyEvent) {
        if (event.action != KeyEvent.ACTION_DOWN) return
        push(
            "KEY " + KeyEvent.keyCodeToString(event.keyCode) +
                " (" + event.keyCode + ", scan " + event.scanCode +
                ", src 0x" + Integer.toHexString(event.source) + ")" +
                if (normalize(event) != event.keyCode)
                    " -> " + KeyEvent.keyCodeToString(normalize(event))
                else ""
        )
    }

    fun recordMotion(event: MotionEvent) {
        // Le pointeur émulé émet en rafale : une ligne par seconde.
        val now = System.currentTimeMillis()
        if (now - lastMotionAt < 1000L) return
        lastMotionAt = now
        push(
            "MOTION action=" + event.actionMasked +
                " x=" + event.x.toInt() + " y=" + event.y.toInt() +
                " src 0x" + Integer.toHexString(event.source) +
                " tool=" + event.getToolType(0)
        )
    }

    private fun push(line: String) {
        history.addLast(line)
        while (history.size > 10) history.removeFirst()
    }

    fun historyText(): String =
        if (history.isEmpty()) L.s(R.string.s_diag_touches_vide)
        else history.joinToString("\n")

    /**
     * Diagnostic touches plein écran : chaque touche ou mouvement de
     * pointeur s'affiche en direct. Retour ferme. Accessible depuis
     * l'accueil par la touche 0, donc même D-pad inopérant.
     */
    fun showDiagnostic(activity: Activity) {
        val text = TextView(activity).apply {
            textSize = 13f
            setPadding(SymbianUi.dp(activity, 12), SymbianUi.dp(activity, 12),
                SymbianUi.dp(activity, 12), SymbianUi.dp(activity, 12))
        }
        fun refresh() {
            text.text =
                Build.MANUFACTURER + " " + Build.MODEL +
                    " / Android " + Build.VERSION.RELEASE +
                    " (API " + Build.VERSION.SDK_INT + ")\n\n" +
                    L.s(R.string.s_diag_touches_aide) + "\n\n" +
                    historyText()
        }
        refresh()
        val dialog = object : Dialog(activity) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                record(event)
                if (event.action == KeyEvent.ACTION_DOWN &&
                    event.keyCode == KeyEvent.KEYCODE_BACK
                ) {
                    dismiss()
                    return true
                }
                refresh()
                return true
            }

            override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
                recordMotion(event)
                refresh()
                return true
            }

            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                recordMotion(event)
                refresh()
                return true
            }
        }
        dialog.setTitle(L.s(R.string.s_diag_touches_titre))
        dialog.setContentView(ScrollView(activity).apply { addView(text) })
        dialog.show()
    }
}
