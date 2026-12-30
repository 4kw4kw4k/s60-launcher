package fr.brice.s60launcher.ui

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Point
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Environment
import android.os.StatFs
import android.view.Gravity
import android.view.KeyEvent
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import fr.brice.s60launcher.L
import fr.brice.s60launcher.R
import fr.brice.s60launcher.prefs.Prefs
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Diagnostic téléphone pour retex et debug : modèle, Android, écran,
 * densités système et effective, fontScale, RAM, stockage et réglages
 * du launcher, en un rapport texte partageable ou copiable. Lecture
 * seule, aucune permission, entièrement au D-pad : haut/bas défiler,
 * 1 partager, 2 copier, 3 diagnostic touches, Retour fermer.
 */
class DiagnosticActivity : S60Activity() {

    private lateinit var prefs: Prefs
    private lateinit var scroll: ScrollView
    private var report: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        SymbianUi.refreshTheme(this, prefs)
        report = buildReport()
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
        if (::scroll.isInitialized) scroll.post { scroll.requestFocus() }
    }

    // Home ou écran externe : fermer pour ne laisser que l'accueil
    // dans la tâche (dialogue « Another App is running » sinon).
    // Le partage système passe par onUserLeaveHint aussi, mais le
    // rapport est déjà parti dans l'intent à ce moment-là.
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
        titleBar.addView(
            SymbianUi.barLabel(SymbianUi.text(this, L.s(R.string.diag_phone_title), 16f, bold = true)),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        SymbianUi.applyBar(titleBar)
        column.addView(titleBar)

        val body = TextView(this).apply {
            text = L.s(R.string.diag_phone_hint) + "\n\n" + report
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(SymbianUi.TEXT)
            includeFontPadding = true
            setPadding(dp(10), dp(10), dp(10), dp(16))
        }
        scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            isFocusable = true
            isFocusableInTouchMode = true
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(28))
            addView(body)
        }
        column.addView(scroll)

        val softBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = SymbianUi.barDrawable()
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val share = SymbianUi.barLabel(SymbianUi.text(this, "1 " + L.s(R.string.diag_share), 14f, bold = true))
        val keys = SymbianUi.barLabel(SymbianUi.text(
            this, "3 " + L.s(R.string.s_diag_touches_titre), 12f,
            SymbianUi.TEXT_DIM, gravity = Gravity.CENTER
        ))
        val back = SymbianUi.barLabel(SymbianUi.text(
            this, L.s(R.string.s_retour), 14f, bold = true, gravity = Gravity.END
        ))
        share.setOnClickListener { shareReport() }
        keys.setOnClickListener { Keys.showDiagnostic(this) }
        back.setOnClickListener { finish() }
        softBar.addView(share, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(keys, LinearLayout.LayoutParams(0, -2, 1f))
        softBar.addView(back, LinearLayout.LayoutParams(0, -2, 1f))
        SymbianUi.applyBar(softBar)
        column.addView(softBar)

        setContentView(column)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        Keys.record(event)
        Keys.canonical(event)?.let { return dispatchKeyEvent(it) }
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    scroll.smoothScrollBy(0, dp(90)); return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    scroll.smoothScrollBy(0, -dp(90)); return true
                }
                KeyEvent.KEYCODE_PAGE_DOWN -> {
                    scroll.smoothScrollBy(0, scroll.height); return true
                }
                KeyEvent.KEYCODE_PAGE_UP -> {
                    scroll.smoothScrollBy(0, -scroll.height); return true
                }
                KeyEvent.KEYCODE_1 -> { shareReport(); return true }
                KeyEvent.KEYCODE_2 -> { copyReport(); return true }
                KeyEvent.KEYCODE_3 -> { Keys.showDiagnostic(this); return true }
                else -> {
                    if (prefs.isLeftSoftKey(event)) { shareReport(); return true }
                    if (prefs.isRightSoftKey(event)) { finish(); return true }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun shareReport() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "S60 Launcher diagnostic")
            putExtra(Intent.EXTRA_TEXT, report)
        }
        try {
            startActivity(Intent.createChooser(intent, L.s(R.string.diag_share)))
        } catch (_: Exception) {
            copyReport()
        }
    }

    private fun copyReport() {
        try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE)
                as? ClipboardManager
            clipboard?.setPrimaryClip(
                ClipData.newPlainText("S60 Launcher diagnostic", report)
            )
            Toast.makeText(this, L.s(R.string.diag_copied), Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, L.s(R.string.s_reglages_introuvables), Toast.LENGTH_SHORT)
                .show()
        }
    }

    /** Rapport complet, valeurs lues sur l'appareil, rien inventé. */
    private fun buildReport(): String {
        val system = applicationContext.resources
        val systemMetrics = system.displayMetrics
        val effectiveMetrics = resources.displayMetrics
        val realSize = Point()
        try {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealSize(realSize)
        } catch (_: Exception) {
        }
        val widthPx = if (realSize.x > 0) realSize.x else systemMetrics.widthPixels
        val heightPx = if (realSize.y > 0) realSize.y else systemMetrics.heightPixels
        val effectiveDpi = resources.configuration.densityDpi
        val widthDp = (widthPx * 160f / effectiveDpi.coerceAtLeast(1)).roundToInt()
        val heightDp = (heightPx * 160f / effectiveDpi.coerceAtLeast(1)).roundToInt()

        val memory = ActivityManager.MemoryInfo()
        try {
            (getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
                ?.getMemoryInfo(memory)
        } catch (_: Exception) {
        }
        val pssMb = try {
            val info = Debug.MemoryInfo()
            Debug.getMemoryInfo(info)
            info.totalPss / 1024
        } catch (_: Exception) {
            -1
        }
        val internal = storageLine(Environment.getDataDirectory().path)
        val externalState = try {
            Environment.getExternalStorageState()
        } catch (_: Exception) {
            "?"
        }
        val external = if (externalState == Environment.MEDIA_MOUNTED) {
            storageLine(Environment.getExternalStorageDirectory().path)
        } else {
            externalState
        }
        val battery = batteryPercent()
        val version = try {
            val info = packageManager.getPackageInfo(packageName, 0)
            @Suppress("DEPRECATION")
            info.versionName + " (" + info.versionCode + ")"
        } catch (_: Exception) {
            "?"
        }
        val abis = try {
            @Suppress("DEPRECATION")
            Build.SUPPORTED_ABIS?.joinToString(", ") ?: ""
        } catch (_: Exception) {
            ""
        }
        val patch = if (Build.VERSION.SDK_INT >= 23) {
            Build.VERSION.SECURITY_PATCH ?: "-"
        } else {
            "-"
        }
        val textFactor = prefs.textScaleFactor()

        return buildString {
            append("S60 Launcher ").append(version).append('\n')
            append('[').append(L.s(R.string.diag_section_device)).append("]\n")
            append("Manufacturer: ").append(Build.MANUFACTURER).append('\n')
            append("Model: ").append(Build.MODEL).append('\n')
            append("Device: ").append(Build.DEVICE)
                .append(" / Brand: ").append(Build.BRAND).append('\n')
            append("Android: ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
            append("Security patch: ").append(patch).append('\n')
            append("ABI: ").append(abis.ifEmpty { "-" }).append('\n')
            append("CPU cores: ").append(Runtime.getRuntime().availableProcessors())
                .append('\n')
            if (battery >= 0) append("Battery: ").append(battery).append(" %\n")
            append('[').append(L.s(R.string.diag_section_screen)).append("]\n")
            append("Resolution: ").append(widthPx).append('x').append(heightPx)
                .append(" px\n")
            append("System density: ").append(system.configuration.densityDpi)
                .append(" dpi\n")
            append("Effective density: ").append(effectiveDpi).append(" dpi")
                .append(" (target ").append(UiDensity.TARGET_WIDTH_DP).append(" dp)\n")
            append("Effective size: ").append(widthDp).append('x').append(heightDp)
                .append(" dp\n")
            append("xdpi/ydpi: ").append(fmt(systemMetrics.xdpi))
                .append(" / ").append(fmt(systemMetrics.ydpi)).append('\n')
            append("fontScale system: ").append(fmt(system.configuration.fontScale))
                .append('\n')
            append("Text size setting: ").append(prefs.textSize)
                .append(" (x").append(fmt(textFactor)).append(")\n")
            append("Text manual percent: ")
                .append(prefs.textSizeManualPercent).append(" %")
                .append(if (prefs.textSize == Prefs.TEXT_SIZE_MANUAL) " (active)" else "")
                .append('\n')
            append("Text auto compensation: x")
                .append(fmt(UiDensity.autoTextCompensation(applicationContext)))
                .append('\n')
            append("fontScale effective: ")
                .append(fmt(resources.configuration.fontScale)).append('\n')
            append('[').append(L.s(R.string.diag_section_memory)).append("]\n")
            append("RAM total: ").append(bytes(memory.totalMem)).append('\n')
            append("RAM free: ").append(bytes(memory.availMem))
            if (memory.lowMemory) append(" (low)")
            append('\n')
            append("Launcher PSS: ")
                .append(if (pssMb >= 0) "$pssMb MB" else "-").append('\n')
            append("Storage internal: ").append(internal).append('\n')
            append("Storage external: ").append(external).append('\n')
            append('[').append(L.s(R.string.diag_section_launcher)).append("]\n")
            append("Theme: ").append(themeLabel()).append('\n')
            append("Day/night: ")
                .append(
                    when (prefs.dayNightMode) {
                        DayNight.MODE_DAY -> L.s(R.string.daynight_day)
                        DayNight.MODE_NIGHT -> L.s(R.string.daynight_night)
                        else -> L.s(R.string.daynight_auto)
                    }
                )
                .append(", effective ")
                .append(
                    if (DayNight.isNight(prefs)) {
                        L.s(R.string.daynight_night)
                    } else {
                        L.s(R.string.daynight_day)
                    }
                )
                .append(", night ").append(DayNight.format(prefs.nightStartMinutes))
                .append(", day ").append(DayNight.format(prefs.dayStartMinutes))
                .append('\n')
            append("Home calendar: ")
                .append(
                    when (prefs.homeCalendar) {
                        1 -> L.s(R.string.calendar_replace_shortcuts)
                        2 -> L.s(R.string.calendar_replace_gauges)
                        else -> L.s(R.string.calendar_off)
                    }
                )
                .append('\n')
            append("Language: ").append(prefs.language)
                .append(" (").append(L.locale().language).append(")\n")
            append("Mascot: ").append(prefs.mascotKind).append('\n')
            append("Columns: ").append(prefs.columns)
                .append(" / Icon size: ").append(prefs.iconSize).append('\n')
            append("Clock: ")
                .append(
                    when (prefs.clockStyle) {
                        1 -> "analog"
                        2 -> "segmented LCD"
                        else -> "digital"
                    }
                )
                .append(if (prefs.clock24) " 24h" else " 12h").append('\n')
            append("Wallpaper: ").append(prefs.wallpaperMode).append('\n')
            append("Icon pack: ").append(prefs.iconPack.ifEmpty { "-" })
        }
    }

    private fun themeLabel(): String = when (prefs.themeStyle) {
        1 -> L.s(R.string.s_retro_bureau)
        2 -> "Flat Design"
        3 -> "Aqua"
        4 -> L.s(R.string.s_android_natif)
        5 -> "Cyberpunk"
        6 -> "NERV"
        7 -> L.s(R.string.s_theme_classic_nokia)
        else -> "Frutiger Aero"
    }

    private fun batteryPercent(): Int = try {
        val intent = registerReceiver(
            null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        if (level >= 0 && scale > 0) level * 100 / scale else -1
    } catch (_: Exception) {
        -1
    }

    /** « libre / total » pour un chemin, ou « - » si illisible. */
    private fun storageLine(path: String): String = try {
        val stat = StatFs(path)
        bytes(stat.availableBytes) + " / " + bytes(stat.totalBytes)
    } catch (_: Exception) {
        "-"
    }

    private fun bytes(value: Long): String = when {
        value <= 0 -> "-"
        value >= 1_000_000_000L ->
            String.format(Locale.US, "%.1f GB", value / 1e9)
        value >= 1_000_000L ->
            String.format(Locale.US, "%.0f MB", value / 1e6)
        else -> "$value B"
    }

    private fun fmt(value: Float): String =
        String.format(Locale.US, "%.2f", value)

    private fun dp(value: Int): Int = SymbianUi.dp(this, value)
}
