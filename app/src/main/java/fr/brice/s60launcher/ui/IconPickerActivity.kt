package fr.brice.s60launcher.ui

import fr.brice.s60launcher.L
import fr.brice.s60launcher.R

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import fr.brice.s60launcher.apps.AppRepository
import fr.brice.s60launcher.apps.IconPackManager
import fr.brice.s60launcher.prefs.Prefs
import java.io.File

/**
 * Choix manuel d'une icône du pack sélectionné pour une application.
 * Grille D-pad, recherche en tapant des lettres au clavier physique,
 * vignettes bornées à 96 px avec cache LRU (1 Go de RAM).
 */
class IconPickerActivity : S60Activity() {

    private lateinit var prefs: Prefs
    private lateinit var grid: GridView
    private lateinit var titleText: TextView
    private lateinit var emptyText: TextView
    private lateinit var adapter: PickerAdapter

    private var component: String = ""
    private var appLabel: String = ""
    private var pack: String = ""
    private var allNames: List<String> = emptyList()
    private var names: List<String> = emptyList()
    private var filter: String = ""
    private var selectedPos = 0

    // Vignettes bornées : jamais le pack entier en pleine taille.
    private val thumbCache = object : LinkedHashMap<String, Bitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>): Boolean =
            size > 48
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        SymbianUi.refreshTheme(this, prefs)
        component = intent.getStringExtra(EXTRA_COMPONENT) ?: ""
        appLabel = intent.getStringExtra(EXTRA_LABEL) ?: ""
        pack = prefs.iconPack
        buildUi()
        loadNames()
    }

    override fun onResume() {
        super.onResume()
        if (dayNightChanged()) {
            recreate()
            return
        }
        SymbianUi.applyBrightness(this, prefs)
        if (::grid.isInitialized) grid.post { grid.requestFocus() }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        SymbianUi.closeInternalScreens = true
        finish()
    }

    private fun loadNames() {
        if (pack.isEmpty()) {
            Toast.makeText(
                this,
                L.s(R.string.s_aucun_pack_selectionne_reglages_s60_pack),
                Toast.LENGTH_LONG
            ).show()
            finish()
            return
        }
        val data = IconPackManager.loadPack(this, pack)
        allNames = data.byComponent.values.toSortedSet().toList()
        if (allNames.isEmpty()) {
            Toast.makeText(
                this,
                L.s(R.string.s_pack_illisible_aucun_appfilter_exploitab),
                Toast.LENGTH_LONG
            ).show()
            finish()
            return
        }
        applyFilter()
    }

    private fun applyFilter() {
        // Première case toujours « Icône d'origine », hors filtre.
        val filtered = if (filter.isEmpty()) allNames
        else allNames.filter { it.contains(filter, ignoreCase = true) }
        names = listOf(ORIGINAL) + filtered
        selectedPos = 0
        titleText.text = if (filter.isEmpty()) {
            L.s(R.string.s_icone_pour, appLabel, allNames.size)
        } else {
            L.s(R.string.s_icone_pour_2, appLabel, filter, filtered.size)
        }
        SymbianUi.fitBarLabel(titleText)
        emptyText.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
        grid.post {
            grid.requestFocus()
            grid.setSelection(0)
            highlightSelection()
        }
    }

    private fun buildUi() {
        val root = FrameLayout(this)
        val wallpaper = ImageView(this).apply { layoutParams = FrameLayout.LayoutParams(-1, -1) }
        SymbianUi.applyWallpaper(this, prefs, wallpaper)
        root.addView(wallpaper)
        root.addView(View(this).apply {
            layoutParams = FrameLayout.LayoutParams(-1, -1)
            setBackgroundColor(SymbianUi.overlayColor())
        })

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }
        root.addView(column)

        val titleBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SymbianUi.barDrawable()
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        titleText = SymbianUi.barLabel(SymbianUi.text(this, L.s(R.string.s_icone_2), 16f, bold = true))
        titleBar.addView(titleText, LinearLayout.LayoutParams(0, -2, 1f))
        SymbianUi.applyBar(titleBar)
        column.addView(titleBar)

        val content = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        grid = GridView(this).apply {
            numColumns = 4
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            gravity = Gravity.CENTER
            horizontalSpacing = dp(4)
            verticalSpacing = dp(6)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            isFocusable = true
            isFocusableInTouchMode = true
            selector = android.graphics.drawable.ColorDrawable(
                android.graphics.Color.TRANSPARENT
            )
            setOnItemClickListener { _, _, position, _ -> choose(position) }
            setOnItemSelectedListener(object :
                android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?, view: View?,
                    position: Int, id: Long
                ) {
                    selectedPos = position
                    highlightSelection()
                }

                override fun onNothingSelected(
                    parent: android.widget.AdapterView<*>?
                ) {}
            })
        }
        adapter = PickerAdapter()
        grid.adapter = adapter
        content.addView(grid, FrameLayout.LayoutParams(-1, -1))
        emptyText = SymbianUi.text(
            this, L.s(R.string.s_aucune_icone_pour_ce_filtre), 15f, gravity = Gravity.CENTER
        ).apply { visibility = View.GONE }
        content.addView(emptyText, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        column.addView(content)

        val softBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SymbianUi.barDrawable()
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val left = SymbianUi.barLabel(SymbianUi.text(this, L.s(R.string.s_lettres_filtrer), 12f, SymbianUi.TEXT_DIM))
        val center = SymbianUi.barLabel(SymbianUi.text(
            this, L.s(R.string.s_ok_appliquer), 12f, SymbianUi.TEXT_DIM, gravity = Gravity.CENTER
        ))
        val back = SymbianUi.barLabel(SymbianUi.text(this, L.s(R.string.s_retour), 14f, bold = true, gravity = Gravity.END))
        back.setOnClickListener { finish() }
        softBar.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(center, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(back, LinearLayout.LayoutParams(0, -2, 1f))
        SymbianUi.applyBar(softBar)
        column.addView(softBar)

        setContentView(root)
    }

    private fun highlightSelection() {
        for (i in 0 until grid.childCount) {
            val position = grid.firstVisiblePosition + i
            SymbianUi.highlightRow(grid.getChildAt(i), position == selectedPos)
        }
    }

    private fun choose(position: Int) {
        val name = names.getOrNull(position) ?: return
        if (name == ORIGINAL) {
            prefs.customIcon(component)?.let { old ->
                File(File(filesDir, "custom_icons"), File(old).name).delete()
            }
            prefs.setCustomIcon(component, null)
            prefs.setPackIconChoice(component, null)
            Toast.makeText(this, L.s(R.string.s_icone_d_origine, appLabel), Toast.LENGTH_SHORT).show()
        } else {
            // Le choix manuel remplace une éventuelle image importée.
            prefs.customIcon(component)?.let { old ->
                File(File(filesDir, "custom_icons"), File(old).name).delete()
            }
            prefs.setCustomIcon(component, null)
            prefs.setPackIconChoice(component, "$pack|$name")
            Toast.makeText(this, L.s(R.string.s_icone, appLabel, name), Toast.LENGTH_SHORT).show()
        }
        AppRepository(this).clearIconCache()
        finish()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        Keys.record(event)
        Keys.canonical(event)?.let { return dispatchKeyEvent(it) }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_BACK -> {
                if (filter.isNotEmpty()) {
                    filter = ""
                    applyFilter()
                } else {
                    finish()
                }
                return true
            }
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL -> {
                if (filter.isNotEmpty()) {
                    filter = filter.dropLast(1)
                    applyFilter()
                    return true
                }
            }
            else -> {
                val ch = event?.unicodeChar?.toChar()
                if (ch != null && (ch.isLetterOrDigit() || ch == '_') &&
                    filter.length < 32
                ) {
                    filter += ch.lowercaseChar()
                    applyFilter()
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    /** Vignette 96 px rendue une fois, cache LRU de 48 entrées. */
    private fun thumbnail(name: String): Bitmap? {
        synchronized(thumbCache) { thumbCache[name]?.let { return it } }
        val drawable = IconPackManager.loadDrawable(this, pack, name) ?: return null
        val size = 96
        val bitmap = try {
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
                val canvas = Canvas(it)
                drawable.bounds = android.graphics.Rect(0, 0, size, size)
                drawable.draw(canvas)
            }
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
        if (bitmap != null) synchronized(thumbCache) { thumbCache[name] = bitmap }
        return bitmap
    }

    private inner class PickerAdapter : BaseAdapter() {
        override fun getCount(): Int = names.size
        override fun getItem(position: Int): String = names[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val cell = (convertView as? LinearLayout) ?: LinearLayout(this@IconPickerActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(2), dp(4), dp(2), dp(4))
                val icon = ImageView(this@IconPickerActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    SymbianUi.roundCorners(this, 8)
                    tag = "icon"
                }
                val label = SymbianUi.text(
                    this@IconPickerActivity, "", 10f, gravity = Gravity.CENTER
                ).apply {
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(-1, -2)
                    tag = "label"
                }
                addView(icon)
                addView(label)
            }
            val name = names[position]
            val icon = cell.findViewWithTag<ImageView>("icon")
            val label = cell.findViewWithTag<TextView>("label")
            if (name == ORIGINAL) {
                icon.setImageDrawable(null)
                label.text = L.s(R.string.s_icone_d_origine_2)
            } else {
                val thumb = thumbnail(name)
                if (thumb != null) {
                    icon.setImageDrawable(BitmapDrawable(resources, thumb))
                } else {
                    icon.setImageDrawable(null)
                }
                label.text = name
            }
            SymbianUi.highlightRow(cell, position == selectedPos)
            return cell
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)

    companion object {
        const val EXTRA_COMPONENT = "component"
        const val EXTRA_LABEL = "label"
        private const val ORIGINAL = ""
    }
}
