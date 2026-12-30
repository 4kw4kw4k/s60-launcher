package fr.brice.s60launcher.ui

import fr.brice.s60launcher.L
import fr.brice.s60launcher.R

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
        strokeCap = Paint.Cap.ROUND
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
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
    // Réutilisés à chaque dessin : aucune allocation dans onDraw.
    private val arcRect = RectF()
    private val sdPath = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat()
        val stroke = size * 0.11f
        val inset = stroke / 2f + 1f
        val rect = arcRect.apply {
            set(
                (width - size) / 2f + inset,
                (height - size) / 2f + inset,
                (width + size) / 2f - inset,
                (height + size) / 2f - inset
            )
        }
        trackPaint.strokeWidth = stroke
        arcPaint.strokeWidth = stroke
        trackPaint.color = (0x66 shl 24) or (SymbianUi.PANEL_TEXT and 0xFFFFFF)
        iconPaint.color = SymbianUi.PANEL_TEXT
        fillPaint.color = SymbianUi.PANEL_TEXT
        canvas.drawArc(rect, 0f, 360f, false, trackPaint)
        if (percent >= 0) {
            arcPaint.color = when {
                percent >= 90 -> 0xFFE5484D.toInt()
                percent >= 75 -> 0xFFF5A524.toInt()
                else -> when (SymbianUi.style) {
                    SymbianUi.Style.WIN95 -> 0xFF000080.toInt()
                    SymbianUi.Style.MAC -> 0xFF2E6FD8.toInt()
                    SymbianUi.Style.CYBER -> SymbianUi.CYBER_CYAN
                    SymbianUi.Style.NERV -> SymbianUi.NERV_GREEN
                    // Arc visible même si la palette dérivée du fond
                    // donne un panneau de même teinte claire.
                    else -> if (
                        SymbianUi.contrastRatio(
                            SymbianUi.BLUE_MID, SymbianUi.PANEL_TEXT
                        ) >= 2.5
                    ) SymbianUi.BLUE_MID else SymbianUi.PANEL_TEXT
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
                val path = sdPath.apply {
                    reset()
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
    private var prevIdleUsec = -1L
    private var prevIdleCores = 0
    private var prevIdleTimeNs = -1L
    private var prevSchedBusyNs = -1L
    private var prevSchedCores = 0
    private var prevSchedTimeNs = -1L
    private var lastCpuPercent = -1
    private var smoothedCpu = -1.0

    /** Source ayant fourni la dernière mesure CPU (diagnostic À propos). */
    var cpuSource: String = L.s(R.string.s_aucune_mesure_pour_l_instant)
        private set

    /**
     * Charge CPU globale, par ordre de précision. Android bloque souvent
     * /proc/stat et /proc/loadavg pour les applications. La fréquence
     * normalisée (v1.7.10) restait figée à 0 sur l'A207SH : au repos, la
     * fréquence courante égale le plancher du gouverneur, donc le rapport
     * (cur - min) / (max - min) vaut 0 presque tout le temps. On mesure
     * donc d'abord une vraie occupation : temps d'inactivité des cœurs
     * (cpuidle) et temps d'exécution de l'ordonnanceur (schedstat), qui
     * bougent sous charge comme à vide. La fréquence ne sert plus qu'en
     * dernier recours, avec lissage pour ne pas rater les pics brefs.
     */
    // Source qui a fonctionné la dernière fois : on la retente en
    // premier au lieu de réessayer à chaque mesure (toutes les 5 s)
    // les sources bloquées par Android, chacune avec ses lectures de
    // fichiers. Repli complet si elle échoue 3 fois de suite.
    private var preferredCpuSource: Int = -1
    private var preferredCpuFailures = 0
    private var cpuMeasureCalls = 0

    private fun cpuFromSource(index: Int): Pair<Int, String>? = when (index) {
        0 -> cpuFromProcStat()?.let { it to "/proc/stat" }
        1 -> cpuFromCpuIdle()?.let {
            it to L.s(R.string.s_cpuidle_temps_d_inactivite_des_curs)
        }
        2 -> cpuFromSchedStat()?.let { it to L.s(R.string.s_proc_schedstat_ordonnanceur) }
        3 -> cpuFromCgroup()?.let { it to "cgroup cpu.stat" }
        4 -> cpuFromLoadAverage()?.let { it to "/proc/loadavg" }
        else -> cpuFromFrequency()?.let {
            it to L.s(R.string.s_frequence_des_curs_approximation)
        }
    }

    fun cpuPercent(): Int {
        cpuMeasureCalls++
        var measured: Pair<Int, String>? = null
        if (preferredCpuSource >= 0) {
            measured = cpuFromSource(preferredCpuSource)
            if (measured != null) {
                preferredCpuFailures = 0
            } else if (++preferredCpuFailures >= 3) {
                preferredCpuSource = -1
                preferredCpuFailures = 0
            }
        }
        if (measured == null) {
            for (index in 0..5) {
                if (index == preferredCpuSource) continue
                measured = cpuFromSource(index)
                if (measured != null) {
                    // Ne verrouiller la source qu'à partir de la 2e
                    // mesure : à la 1re, les sources par delta
                    // (/proc/stat, cpuidle…) renvoient null faute
                    // d'échantillon précédent et on verrouillerait
                    // une source approximative (loadavg/fréquence).
                    if (preferredCpuSource < 0 && cpuMeasureCalls >= 2) {
                        preferredCpuSource = index
                    }
                    break
                }
            }
        }
        if (measured == null) return lastCpuPercent
        cpuSource = measured.second
        // Lissage léger : la jauge réagit vite à la hausse, redescend
        // en douceur, sans rester figée sur un échantillon isolé.
        val raw = measured.first.toDouble()
        smoothedCpu = if (smoothedCpu < 0 || raw > smoothedCpu) raw
        else smoothedCpu * 0.55 + raw * 0.45
        lastCpuPercent = smoothedCpu.toInt().coerceIn(0, 100)
        return lastCpuPercent
    }

    private fun cpuFromProcStat(): Int? {
        return try {
            val line = File("/proc/stat").bufferedReader().use { it.readLine() }
                ?: return null
            if (!line.startsWith("cpu ")) return null
            val parts = line.trim().split(WHITESPACE).drop(1).map { it.toLong() }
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

    /**
     * Occupation déduite du temps passé en états d'inactivité profonde
     * par chaque cœur (/sys/devices/system/cpu/cpuN/cpuidle/stateX/time,
     * en microsecondes). L'état POLL est exclu : le cœur y boucle en
     * attendant, ce n'est pas du repos. Ces fichiers sysfs restent
     * souvent lisibles là où /proc/stat est bloqué.
     */
    // Fichiers cpuidle/time des états non-POLL, découverts une fois :
    // avant, chaque mesure relistait les dossiers et relisait le nom
    // de chaque état de chaque cœur (dizaines d'ouvertures / 5 s).
    private var cpuIdleTimeFiles: List<File>? = null
    private var cpuIdleCoreCount = 0

    private fun discoverCpuIdleFiles(): List<File>? {
        cpuIdleTimeFiles?.let { return it }
        return try {
            val cpuDir = File("/sys/devices/system/cpu")
            val cores = cpuDir.listFiles { f -> f.name.matches(CPU_NAME) }
                ?: return null
            val files = mutableListOf<File>()
            var counted = 0
            for (core in cores) {
                val states = File(core, "cpuidle")
                    .listFiles { f -> f.name.startsWith("state") } ?: continue
                var coreSeen = false
                for (state in states) {
                    val name = try {
                        File(state, "name").readText().trim()
                    } catch (_: Exception) {
                        ""
                    }
                    if (name.equals("POLL", ignoreCase = true)) continue
                    val timeFile = File(state, "time")
                    if (readLong(timeFile) == null) continue
                    files.add(timeFile)
                    coreSeen = true
                }
                if (coreSeen) counted++
            }
            if (counted == 0 || files.isEmpty()) return null
            cpuIdleTimeFiles = files
            cpuIdleCoreCount = counted
            files
        } catch (_: Exception) {
            null
        }
    }

    private fun cpuFromCpuIdle(): Int? {
        return try {
            val files = discoverCpuIdleFiles() ?: return null
            var idleUsec = 0L
            for (file in files) {
                val time = readLong(file)
                if (time == null) {
                    // Arborescence changée : redécouvrir à la prochaine
                    // mesure plutôt que servir une valeur fausse.
                    cpuIdleTimeFiles = null
                    return null
                }
                idleUsec += time
            }
            val counted = cpuIdleCoreCount
            val now = System.nanoTime()
            val prevIdle = prevIdleUsec
            val prevCores = prevIdleCores
            val prevTime = prevIdleTimeNs
            prevIdleUsec = idleUsec
            prevIdleCores = counted
            prevIdleTimeNs = now
            if (prevIdle < 0 || prevTime < 0 || counted != prevCores ||
                now <= prevTime || idleUsec < prevIdle
            ) return null
            val elapsedUsec = (now - prevTime) / 1000L * counted
            if (elapsedUsec <= 0) return null
            val idleDelta = (idleUsec - prevIdle).coerceAtMost(elapsedUsec)
            ((elapsedUsec - idleDelta) * 100 / elapsedUsec)
                .toInt().coerceIn(0, 100)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Occupation déduite du temps d'exécution cumulé de l'ordonnanceur
     * (/proc/schedstat, champ rq_cpu_time en nanosecondes par cœur).
     */
    private fun cpuFromSchedStat(): Int? {
        return try {
            var busyNs = 0L
            var counted = 0
            File("/proc/schedstat").bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (!line.startsWith("cpu") || line.startsWith("cpu ")) continue
                    val parts = line.trim().split(WHITESPACE)
                    if (!parts[0].matches(CPU_NAME)) continue
                    val rq = parts.getOrNull(6)?.toLongOrNull() ?: continue
                    busyNs += rq
                    counted++
                }
            }
            if (counted == 0) return null
            val now = System.nanoTime()
            val prevBusy = prevSchedBusyNs
            val prevCores = prevSchedCores
            val prevTime = prevSchedTimeNs
            prevSchedBusyNs = busyNs
            prevSchedCores = counted
            prevSchedTimeNs = now
            if (prevBusy < 0 || prevTime < 0 || counted != prevCores ||
                now <= prevTime || busyNs < prevBusy
            ) return null
            val elapsedNs = (now - prevTime) * counted
            if (elapsedNs <= 0) return null
            val busyDelta = (busyNs - prevBusy).coerceAtMost(elapsedNs)
            (busyDelta * 100 / elapsedNs).toInt().coerceIn(0, 100)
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
                val usage = CGROUP_USAGE.find(text)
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

    /**
     * Dernier recours : position de la fréquence courante dans la liste
     * des fréquences disponibles du cœur. Plus fin que le rapport
     * normalisé min/max quand le plancher du gouverneur écrase l'échelle.
     * Garde-fous : min == max ou valeurs aberrantes écartés.
     */
    private class FreqCore(
        val currentFiles: List<File>,
        val max: Long,
        val min: Long,
        val available: List<Long>
    )

    private var freqCores: List<FreqCore>? = null

    private fun discoverFreqCores(): List<FreqCore>? {
        freqCores?.let { return it }
        return try {
            val cpuDir = File("/sys/devices/system/cpu")
            val cores = cpuDir.listFiles { f -> f.name.matches(CPU_NAME) }
                ?: return null
            val found = mutableListOf<FreqCore>()
            for (core in cores) {
                val freqDir = File(core, "cpufreq")
                val max = readLong(File(freqDir, "cpuinfo_max_freq"))
                    ?: readLong(File(freqDir, "scaling_max_freq")) ?: continue
                val min = readLong(File(freqDir, "cpuinfo_min_freq"))
                    ?: readLong(File(freqDir, "scaling_min_freq")) ?: continue
                if (max <= min) continue
                val available = try {
                    File(freqDir, "scaling_available_frequencies").readText()
                        .trim().split(WHITESPACE).mapNotNull { it.toLongOrNull() }
                        .filter { it in min..max }.sorted()
                } catch (_: Exception) {
                    emptyList()
                }
                found.add(
                    FreqCore(
                        listOf(
                            File(freqDir, "scaling_cur_freq"),
                            File(freqDir, "cpuinfo_cur_freq")
                        ),
                        max, min, available
                    )
                )
            }
            if (found.isEmpty()) return null
            freqCores = found
            found
        } catch (_: Exception) {
            null
        }
    }

    private fun cpuFromFrequency(): Int? {
        return try {
            val cores = discoverFreqCores() ?: return null
            var ratioSum = 0.0
            var counted = 0
            for (core in cores) {
                val current = core.currentFiles.firstNotNullOfOrNull {
                    readLong(it)
                } ?: continue
                if (current < core.min / 2 || current > core.max * 2) continue
                ratioSum += if (core.available.size >= 2) {
                    val index = core.available.indexOfLast { it <= current }
                        .coerceAtLeast(0)
                    index.toDouble() / (core.available.size - 1).toDouble()
                } else {
                    (current - core.min).toDouble() /
                        (core.max - core.min).toDouble()
                }
                counted++
            }
            if (counted == 0) null
            else (ratioSum * 100 / counted).toInt().coerceIn(0, 100)
        } catch (_: Exception) {
            null
        }
    }

    private fun readLong(file: File): Long? =
        try { file.readText().trim().toLong() } catch (_: Exception) { null }

    private fun cpuFromLoadAverage(): Int? {
        return try {
            val load1 = File("/proc/loadavg").readText()
                .trim().split(WHITESPACE).first().toDouble()
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            (load1 * 100 / cores).toInt().coerceIn(0, 100)
        } catch (_: Exception) {
            null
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

    // Expressions précompilées une fois, pas à chaque mesure.
    private val WHITESPACE = Regex("\\s+")
    private val CPU_NAME = Regex("cpu\\d+")
    private val CGROUP_USAGE = Regex("usage_usec\\s+(\\d+)")
}

