package fr.brice.s60launcher.ui

import fr.brice.s60launcher.L
import fr.brice.s60launcher.R

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import fr.brice.s60launcher.apps.AppEntry
import fr.brice.s60launcher.apps.AppRepository
import fr.brice.s60launcher.prefs.Prefs

/**
 * Sélecteur d'applications au clavier :
 * - mode "favorites" : cocher jusqu'à 5 favoris pour l'accueil ;
 * - mode "softkey_left" / "softkey_right" : choisir l'application d'une touche programmable.
 */
class AppPickerActivity : S60Activity() {

    private lateinit var prefs: Prefs
    private lateinit var repo: AppRepository
    private lateinit var list: ListView
    private lateinit var adapter: PickerAdapter
    private var apps: List<AppEntry> = emptyList()
    private var mode: String = MODE_FAVORITES
    private var selectedPos = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        SymbianUi.refreshTheme(this, prefs)
        repo = AppRepository(this)
        mode = intent.getStringExtra(EXTRA_MODE)
            ?.takeIf { it in setOf(MODE_FAVORITES, MODE_SOFTKEY_LEFT, MODE_SOFTKEY_RIGHT) }
            ?: MODE_FAVORITES
        apps = repo.loadApps()
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        if (SymbianUi.closeInternalScreens) {
            finish()
            return
        }
        if (dayNightChanged()) {
            recreate()
            return
        }
        SymbianUi.applyBrightness(this, prefs)
        if (::list.isInitialized) list.post { list.requestFocus() }
    }

    // Touche Home : fermer le sélecteur et, en cascade, les réglages
    // dessous (drapeau closeInternalScreens), retour direct à l'accueil.
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        SymbianUi.closeInternalScreens = true
        finish()
    }

    private fun buildUi() {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(SymbianUi.screenBackground())
        }

        val titleBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SymbianUi.barDrawable()
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val title = when (mode) {
            MODE_SOFTKEY_LEFT -> L.s(R.string.s_touche_gauche_application)
            MODE_SOFTKEY_RIGHT -> L.s(R.string.s_touche_droite_application)
            else -> L.s(R.string.s_applications_favorites_5_max)
        }
        titleBar.addView(SymbianUi.barLabel(SymbianUi.text(this, title, 16f, bold = true)), LinearLayout.LayoutParams(0, -2, 1f))
        SymbianUi.applyBar(titleBar)
        column.addView(titleBar)

        list = ListView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            divider = null
            selector = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            isFocusable = true
            isFocusableInTouchMode = true
            setOnItemClickListener { _, _, position, _ -> choose(position) }
            setOnItemSelectedListener(object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long
                ) {
                    selectedPos = position
                    highlight()
                }

                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            })
        }
        adapter = PickerAdapter()
        list.adapter = adapter
        column.addView(list)

        val softBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SymbianUi.barDrawable()
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val select = SymbianUi.barLabel(SymbianUi.text(
            this, if (mode == MODE_FAVORITES) L.s(R.string.s_cocher) else L.s(R.string.s_choisir), 14f, bold = true
        ))
        val hint = SymbianUi.barLabel(SymbianUi.text(this, "OK", 12f, SymbianUi.TEXT_DIM, gravity = Gravity.CENTER))
        val back = SymbianUi.barLabel(SymbianUi.text(this, L.s(R.string.s_retour), 14f, bold = true, gravity = Gravity.END))
        select.setOnClickListener { choose(selectedPos) }
        back.setOnClickListener { finish() }
        softBar.addView(select, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(hint, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(back, LinearLayout.LayoutParams(0, -2, 1f))
        SymbianUi.applyBar(softBar)
        column.addView(softBar)

        setContentView(column)
        list.post {
            list.requestFocus()
            if (apps.isNotEmpty()) list.setSelection(0)
        }
    }

    private fun highlight() {
        for (i in 0 until list.childCount) {
            val position = list.firstVisiblePosition + i
            SymbianUi.highlightRow(list.getChildAt(i), position == selectedPos)
        }
    }

    private fun choose(position: Int) {
        val app = apps.getOrNull(position) ?: return
        when (mode) {
            MODE_SOFTKEY_LEFT -> {
                prefs.leftAction = Prefs.ACTION_APP_PREFIX + app.component
                finish()
            }
            MODE_SOFTKEY_RIGHT -> {
                prefs.rightAction = Prefs.ACTION_APP_PREFIX + app.component
                finish()
            }
            else -> {
                val current = prefs.favorites()
                val favorites = current.toMutableList()
                if (favorites.contains(app.component)) {
                    favorites.remove(app.component)
                } else {
                    if (favorites.size >= 5) {
                        Toast.makeText(this, L.s(R.string.s_5_maximum), Toast.LENGTH_SHORT).show()
                        return
                    }
                    favorites.add(app.component)
                }
                prefs.setFavorites(favorites)
                adapter.notifyDataSetChanged()
                list.post { highlight() }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        Keys.record(event)
        Keys.canonical(event)?.let { return dispatchKeyEvent(it) }
        // Touche maintenue : ne pas cocher/décocher en rafale.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0 &&
            event.keyCode !in intArrayOf(
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.KEYCODE_VOLUME_MUTE
            )
        ) return true
        if (event.action == KeyEvent.ACTION_DOWN) {
            when {
                prefs.isLeftSoftKey(event) -> {
                    choose(selectedPos); return true
                }
                prefs.isRightSoftKey(event) -> {
                    finish(); return true
                }
            }
        }
        if (event.action == KeyEvent.ACTION_DOWN && apps.size > 0 &&
            (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_UP)
        ) {
            selectedPos = (selectedPos +
                if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1)
                .coerceIn(0, apps.size - 1)
            list.setSelection(selectedPos)
            highlight()
            list.post { highlight() }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private inner class PickerAdapter : BaseAdapter() {
        override fun getCount(): Int = apps.size
        override fun getItem(position: Int): AppEntry = apps[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val app = apps[position]
            val row = (convertView as? LinearLayout) ?: LinearLayout(this@AppPickerActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(5), dp(8), dp(5))
                addView(ImageView(this@AppPickerActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    SymbianUi.roundCorners(this, 7)
                })
                addView(SymbianUi.text(this@AppPickerActivity, "", 15f).apply {
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(10) }
                    maxLines = 1
                })
                addView(SymbianUi.text(this@AppPickerActivity, "", 16f, bold = true))
            }
            (row.getChildAt(0) as ImageView).setImageDrawable(repo.iconFor(app))
            (row.getChildAt(1) as TextView).text = app.label
            (row.getChildAt(2) as TextView).text =
                if (mode == MODE_FAVORITES && prefs.favorites().contains(app.component)) "✓" else ""
            SymbianUi.highlightRow(row, position == selectedPos)
            return row
        }
    }

    private fun dp(value: Int): Int = SymbianUi.dp(this, value)

    companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_FAVORITES = "favorites"
        const val MODE_SOFTKEY_LEFT = "softkey_left"
        const val MODE_SOFTKEY_RIGHT = "softkey_right"
    }
}
