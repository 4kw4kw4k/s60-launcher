package fr.brice.s60launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/**
 * Horloge LCD sectionnelle : grands chiffres fins à sept
 * segments dessinés maison (aucune police tierce), segments
 * verticaux dédoublés en deux traits parallèles, fantôme des
 * segments éteints bien visible comme un vrai afficheur LCD,
 * deux-points en carrés et secondes plus petites en bas à
 * droite, suffixe AM/PM au-dessus. La taille suit le réglage
 * de taille des textes via [scaleFactor].
 */
class SegmentedClockView(context: Context) : View(context) {

    var digitColor: Int = Color.WHITE
        set(value) {
            field = value
            invalidate()
        }

    /** Facteur du réglage taille des textes (0,85 à 1,30). */
    var scaleFactor: Float = 1f
        set(value) {
            field = value.coerceIn(0.7f, 1.6f)
            requestLayout()
            invalidate()
        }

    private var timeText: String = "--:--"
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setTime(value: String) {
        if (value == timeText) return
        timeText = value
        contentDescription = value
        requestLayout()
        invalidate()
    }

    // Segments allumés par chiffre, ordre a b c d e f g
    // (haut, haut-droit, bas-droit, bas, bas-gauche, haut-gauche, milieu).
    private val segments = arrayOf(
        booleanArrayOf(true, true, true, true, true, true, false),   // 0
        booleanArrayOf(false, true, true, false, false, false, false), // 1
        booleanArrayOf(true, true, false, true, true, false, true),  // 2
        booleanArrayOf(true, true, true, true, false, false, true),  // 3
        booleanArrayOf(false, true, true, false, false, true, true), // 4
        booleanArrayOf(true, false, true, true, false, true, true),  // 5
        booleanArrayOf(true, false, true, true, true, true, true),   // 6
        booleanArrayOf(true, true, true, false, false, false, false), // 7
        booleanArrayOf(true, true, true, true, true, true, true),    // 8
        booleanArrayOf(true, true, true, true, false, true, true)    // 9
    )

    private fun digitHeight(): Float = SymbianUi.dp(context, 46) * scaleFactor
    private fun digitWidth(): Float = digitHeight() * 0.50f
    private fun colonWidth(): Float = digitHeight() * 0.24f
    private fun gap(): Float = digitHeight() * 0.11f

    private fun suffix(): String =
        timeText.filter { it.isLetter() }.trim()

    private fun mainPart(): String {
        val clean = timeText.filter { it.isDigit() || it == ':' || it == '-' }
        // HH:mm:ss : les secondes sont dessinées plus petites.
        return if (clean.count { it == ':' } >= 2) {
            clean.substringBeforeLast(':')
        } else {
            clean
        }
    }

    private fun secondsPart(): String {
        val clean = timeText.filter { it.isDigit() || it == ':' }
        return if (clean.count { it == ':' } >= 2) {
            clean.substringAfterLast(':')
        } else {
            ""
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = digitHeight()
        var w = 0f
        for (c in mainPart()) {
            w += (if (c == ':') colonWidth() else digitWidth()) + gap()
        }
        if (secondsPart().isNotEmpty()) {
            w += gap() + digitWidth() * 0.46f * 2f + gap() * 0.6f
        } else if (suffix().isNotEmpty()) {
            w += h * 0.55f
        }
        val desiredW = (w + paddingLeft + paddingRight).toInt()
        val desiredH = (h + paddingTop + paddingBottom +
            SymbianUi.dp(context, 6)).toInt()
        setMeasuredDimension(
            resolveSize(desiredW, widthMeasureSpec),
            resolveSize(desiredH, heightMeasureSpec)
        )
    }

    /** Segment horizontal ou vertical en hexagone allongé. */
    private fun segmentPath(
        x: Float, y: Float, length: Float, thickness: Float,
        horizontal: Boolean
    ): Path {
        val t = thickness
        val half = t / 2f
        return Path().apply {
            if (horizontal) {
                moveTo(x, y)
                lineTo(x + half, y - half)
                lineTo(x + length - half, y - half)
                lineTo(x + length, y)
                lineTo(x + length - half, y + half)
                lineTo(x + half, y + half)
            } else {
                moveTo(x, y)
                lineTo(x + half, y + half)
                lineTo(x + half, y + length - half)
                lineTo(x, y + length)
                lineTo(x - half, y + length - half)
                lineTo(x - half, y + half)
            }
            close()
        }
    }

    private fun drawDigit(
        canvas: Canvas, digit: Int, left: Float, top: Float,
        w: Float = digitWidth(), h: Float = digitHeight()
    ) {
        // Segments fins : l'épaisseur reste faible devant la
        // hauteur, comme les afficheurs de montre LCD.
        val t = h * 0.075f
        val inset = t * 1.1f
        val horizLen = w - inset * 2f
        val vertLen = h / 2f - inset * 1.5f
        // Positions : a haut, b haut-droit, c bas-droit, d bas,
        // e bas-gauche, f haut-gauche, g milieu.
        val paths = arrayOf(
            segmentPath(left + inset, top + t / 2f, horizLen, t, true),
            segmentPath(left + w - t / 2f, top + inset, vertLen, t, false),
            segmentPath(left + w - t / 2f, top + h / 2f + inset * 0.4f, vertLen, t, false),
            segmentPath(left + inset, top + h - t / 2f, horizLen, t, true),
            segmentPath(left + t / 2f, top + h / 2f + inset * 0.4f, vertLen, t, false),
            segmentPath(left + t / 2f, top + inset, vertLen, t, false),
            segmentPath(left + inset, top + h / 2f, horizLen, t, true)
        )
        val lit = if (digit in 0..9) segments[digit] else BooleanArray(7)
        for (i in paths.indices) {
            paint.color = if (lit[i]) {
                digitColor
            } else {
                // Fantôme bien visible des segments éteints.
                (0x38 shl 24) or (digitColor and 0xFFFFFF)
            }
            if (i == 1 || i == 2 || i == 4 || i == 5) {
                // Segments verticaux dédoublés : deux traits
                // parallèles fins au lieu d'une barre pleine.
                val cx = if (i == 1 || i == 2) left + w - t / 2f else left + t / 2f
                val sy = if (i == 1 || i == 5) {
                    top + inset
                } else {
                    top + h / 2f + inset * 0.4f
                }
                val off = t * 0.85f
                canvas.drawPath(
                    segmentPath(cx - off, sy, vertLen, t * 0.72f, false), paint
                )
                canvas.drawPath(
                    segmentPath(cx + off, sy, vertLen, t * 0.72f, false), paint
                )
            } else {
                canvas.drawPath(paths[i], paint)
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val h = digitHeight()
        val top = paddingTop + SymbianUi.dp(context, 3)
        var x = paddingLeft.toFloat()
        paint.style = Paint.Style.FILL
        for (c in mainPart()) {
            when {
                c.isDigit() -> {
                    drawDigit(canvas, c - '0', x, top.toFloat())
                    x += digitWidth() + gap()
                }
                c == ':' -> {
                    paint.color = digitColor
                    val size = h * 0.09f
                    val cx = x + colonWidth() / 2f - size / 2f
                    canvas.drawRect(cx, top + h * 0.28f, cx + size, top + h * 0.28f + size, paint)
                    canvas.drawRect(cx, top + h * 0.62f, cx + size, top + h * 0.62f + size, paint)
                    x += colonWidth() + gap()
                }
                else -> {
                    // Tiret de l'état initial --:--
                    paint.color = digitColor
                    canvas.drawRect(
                        x + digitWidth() * 0.15f, top + h * 0.47f,
                        x + digitWidth() * 0.85f, top + h * 0.53f, paint
                    )
                    x += digitWidth() + gap()
                }
            }
        }
        val seconds = secondsPart()
        val suffix = suffix()
        if (seconds.isNotEmpty()) {
            // Secondes plus petites, alignées en bas à droite,
            // suffixe AM/PM au-dessus comme sur une montre LCD.
            val secH = h * 0.46f
            val secW = digitWidth() * 0.46f
            val secTop = top + h - secH
            var sx = x + gap() * 0.4f
            if (suffix.isNotEmpty()) {
                paint.color = digitColor
                paint.textSize = h * 0.24f
                paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
                paint.textAlign = Paint.Align.LEFT
                canvas.drawText(suffix, sx, top + h * 0.30f, paint)
            }
            for (c in seconds) {
                if (c.isDigit()) {
                    drawDigit(canvas, c - '0', sx, secTop, secW, secH)
                    sx += secW + gap() * 0.6f
                }
            }
        } else if (suffix.isNotEmpty()) {
            paint.color = digitColor
            paint.textSize = h * 0.34f
            paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
            paint.textAlign = Paint.Align.LEFT
            canvas.drawText(suffix, x, top + h * 0.92f, paint)
        }
    }
}
