package fr.brice.s60launcher.ui

import android.app.ActivityManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Environment
import android.os.StatFs
import android.view.View
import java.io.File

/** Types de jauges système affichées sur l'accueil. */
enum class GaugeKind { RAM, CPU, INTERNAL, SD }

/**
 * Jauge circulaire façon Symbian : anneau de progression, petite icône
 * dessinée au centre (aucun glyphe Unicode, mal rendu par certaines
 * polices Keitai). [percent] < 0 = valeur inconnue.
 */
class GaugeView(context: Context, private val kind: GaugeKind) : View(context) {

    var percent: Int = -1
        set(value) {
            val v = value.coerceIn(-1, 100)
            if (v != field) {
                field = v
                invalidate()
            }
        }

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x55FFFFFF
        strokeCap = Paint.Cap.BUTT
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeCap = Paint.Cap.SQUARE
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat()
        val stroke = size * 0.11f
        val inset = stroke / 2f + 1f
        val rect = RectF(
            (width - size) / 2f + inset,
            (height - size) / 2f + inset,
            (width + size) / 2f - inset,
            (height + size) / 2f - inset
        )
        trackPaint.strokeWidth = stroke
        arcPaint.strokeWidth = stroke
        val lightTheme = SymbianUi.style == SymbianUi.Style.WIN95 ||
            SymbianUi.style == SymbianUi.Style.MAC
        trackPaint.color = if (lightTheme) 0xFF8A8A8A.toInt() else 0x66FFFFFF
        iconPaint.color = SymbianUi.TEXT
        fillPaint.color = SymbianUi.TEXT
        canvas.drawArc(rect, 0f, 360f, false, trackPaint)
        if (percent >= 0) {
            arcPaint.color = when {
                percent >= 90 -> 0xFFE5484D.toInt()
                percent >= 75 -> 0xFFF5A524.toInt()
                else -> when (SymbianUi.style) {
                    SymbianUi.Style.WIN95 -> 0xFF000080.toInt()
                    SymbianUi.Style.MAC -> 0xFF2E6FD8.toInt()
                    else -> SymbianUi.BLUE_MID
                }
            }
            canvas.drawArc(rect, -90f, percent * 3.6f, false, arcPaint)
        }
        drawIcon(canvas, width / 2f, height / 2f, size * 0.20f)
    }

    /** Icône dessinée au centre, [r] = demi-taille approximative. */
    private fun drawIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        iconPaint.strokeWidth = (r * 0.22f).coerceAtLeast(1.5f)
        when (kind) {
            GaugeKind.RAM -> {
                // Barrette mémoire : rectangle horizontal et broches dessous
                canvas.drawRect(cx - r, cy - r * 0.55f, cx + r, cy + r * 0.35f, iconPaint)
                canvas.drawRect(cx - r * 0.55f, cy - r * 0.3f, cx - r * 0.15f, cy + r * 0.1f, fillPaint)
                canvas.drawRect(cx + r * 0.15f, cy - r * 0.3f, cx + r * 0.55f, cy + r * 0.1f, fillPaint)
                for (i in -2..2) {
                    val x = cx + i * r * 0.4f
                    canvas.drawLine(x, cy + r * 0.35f, x, cy + r * 0.75f, iconPaint)
                }
            }
            GaugeKind.CPU -> {
                // Processeur : carré, cœur central et broches sur 4 côtés
                canvas.drawRect(cx - r * 0.7f, cy - r * 0.7f, cx + r * 0.7f, cy + r * 0.7f, iconPaint)
                canvas.drawRect(cx - r * 0.3f, cy - r * 0.3f, cx + r * 0.3f, cy + r * 0.3f, fillPaint)
                for (i in -1..1) {
                    val o = i * r * 0.45f
                    canvas.drawLine(cx + o, cy - r * 0.7f, cx + o, cy - r, iconPaint)
                    canvas.drawLine(cx + o, cy + r * 0.7f, cx + o, cy + r, iconPaint)
                    canvas.drawLine(cx - r * 0.7f, cy + o, cx - r, cy + o, iconPaint)
                    canvas.drawLine(cx + r * 0.7f, cy + o, cx + r, cy + o, iconPaint)
                }
            }
            GaugeKind.INTERNAL -> {
                // Stockage interne : disque dur
                canvas.drawRect(cx - r, cy - r * 0.65f, cx + r, cy + r * 0.65f, iconPaint)
                canvas.drawCircle(cx - r * 0.35f, cy, r * 0.32f, iconPaint)
                canvas.drawCircle(cx + r * 0.55f, cy + r * 0.3f, r * 0.12f, fillPaint)
            }
            GaugeKind.SD -> {
                // Carte SD : rectangle au coin coupé et contacts
                val path = Path().apply {
                    moveTo(cx - r * 0.7f, cy - r)
                    lineTo(cx + r * 0.25f, cy - r)
                    lineTo(cx + r * 0.7f, cy - r * 0.55f)
                    lineTo(cx + r * 0.7f, cy + r)
                    lineTo(cx - r * 0.7f, cy + r)
                    close()
                }
                canvas.drawPath(path, iconPaint)
                for (i in 0..2) {
                    val x = cx - r * 0.4f + i * r * 0.35f
                    canvas.drawLine(x, cy - r * 0.75f, x, cy - r * 0.35f, iconPaint)
                }
            }
        }
    }
}

/** Lecture des statistiques système, sans permission supplémentaire. */
object SystemStats {

    fun ramPercent(context: Context): Int {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            if (info.totalMem <= 0) -1
            else ((info.totalMem - info.availMem) * 100 / info.totalMem)
                .toInt().coerceIn(0, 100)
        } catch (_: Exception) {
            -1
        }
    }

    private var prevCpuTotal = -1L
    private var prevCpuIdle = -1L
    private var prevCgroupUsageUsec = -1L
    private var prevCgroupTimeMs = -1L

    /**
     * Charge CPU globale, par ordre de précision. Android bloque souvent
     * /proc/stat et /proc/loadavg pour les applications : on essaie alors
     * le compteur cgroup du système, puis le rapport fréquence actuelle /
     * fréquence maximale des cœurs, qui reflète bien la demande en calcul.
     */
    fun cpuPercent(): Int {
        cpuFromProcStat()?.let { return it }
        cpuFromCgroup()?.let { return it }
        cpuFromFrequency()?.let { return it }
        return cpuFromLoadAverage()
    }

    private fun cpuFromProcStat(): Int? {
        return try {
            val line = File("/proc/stat").bufferedReader().use { it.readLine() }
                ?: return null
            if (!line.startsWith("cpu ")) return null
            val parts = line.trim().split(Regex("\\s+")).drop(1).map { it.toLong() }
            val idle = parts[3] + parts.getOrElse(4) { 0L }
            val total = parts.sum()
            val prevTotal = prevCpuTotal
            val prevIdle = prevCpuIdle
            prevCpuTotal = total
            prevCpuIdle = idle
            if (prevTotal < 0 || total <= prevTotal) null
            else {
                val busy = (total - prevTotal) - (idle - prevIdle)
                (busy * 100 / (total - prevTotal)).toInt().coerceIn(0, 100)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun cpuFromCgroup(): Int? {
        val paths = listOf(
            "/sys/fs/cgroup/cpu.stat",
            "/sys/fs/cgroup/system/cpu.stat",
            "/dev/cpuctl/cpu.stat"
        )
        for (path in paths) {
            try {
                val text = File(path).readText()
                val usage = Regex("usage_usec\\s+(\\d+)").find(text)
                    ?.groupValues?.get(1)?.toLong() ?: continue
                val now = System.currentTimeMillis()
                val prevUsage = prevCgroupUsageUsec
                val prevTime = prevCgroupTimeMs
                prevCgroupUsageUsec = usage
                prevCgroupTimeMs = now
                if (prevUsage < 0 || now <= prevTime) return null
                val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
                val elapsedUsec = (now - prevTime) * 1000L * cores
                return ((usage - prevUsage) * 100 / elapsedUsec)
                    .toInt().coerceIn(0, 100)
            } catch (_: Exception) {
                // Source suivante.
            }
        }
        return null
    }

    private fun cpuFromFrequency(): Int? {
        return try {
            val cpuDir = File("/sys/devices/system/cpu")
            val cores = cpuDir.listFiles { f -> f.name.matches(Regex("cpu\\d+")) }
                ?: return null
            var ratioSum = 0.0
            var counted = 0
            for (core in cores) {
                val freqDir = File(core, "cpufreq")
                val current = readLong(File(freqDir, "scaling_cur_freq"))
                    ?: readLong(File(freqDir, "cpuinfo_cur_freq")) ?: continue
                val max = readLong(File(freqDir, "cpuinfo_max_freq"))
                    ?: readLong(File(freqDir, "scaling_max_freq")) ?: continue
                val min = readLong(File(freqDir, "scaling_min_freq"))
                    ?: readLong(File(freqDir, "cpuinfo_min_freq")) ?: 0L
                if (max > min) {
                    // Normalisé entre fréquence min et max : le rapport brut
                    // cur/max affichait ~79 % à vide, car le gouverneur
                    // maintient une fréquence plancher élevée. Ce n'est
                    // toujours qu'une approximation de la demande, pas une
                    // mesure d'occupation, mais elle retombe près de 0 à vide.
                    ratioSum += (current - min).toDouble() / (max - min).toDouble()
                    counted++
                }
            }
            if (counted == 0) null
            else (ratioSum * 100 / counted).toInt().coerceIn(0, 100)
        } catch (_: Exception) {
            null
        }
    }

    private fun readLong(file: File): Long? =
        try { file.readText().trim().toLong() } catch (_: Exception) { null }

    private fun cpuFromLoadAverage(): Int {
        return try {
            val load1 = File("/proc/loadavg").readText()
                .trim().split(Regex("\\s+")).first().toDouble()
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            (load1 * 100 / cores).toInt().coerceIn(0, 100)
        } catch (_: Exception) {
            -1
        }
    }

    fun storagePercent(path: File): Int {
        return try {
            val stat = StatFs(path.absolutePath)
            val total = stat.totalBytes
            if (total <= 0) -1
            else ((total - stat.availableBytes) * 100 / total).toInt().coerceIn(0, 100)
        } catch (_: Exception) {
            -1
        }
    }

    fun internalPath(): File = Environment.getDataDirectory()

    /** Racine de la carte SD amovible, ou null si aucune carte n'est insérée. */
    fun sdPath(context: Context): File? {
        return try {
            val dirs = context.getExternalFilesDirs(null).filterNotNull()
            for (dir in dirs.drop(1)) {
                if (Environment.isExternalStorageRemovable(dir)) {
                    val root = dir.absolutePath.substringBefore("/Android/")
                    if (root.isNotEmpty()) return File(root)
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }
}
