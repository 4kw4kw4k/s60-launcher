package fr.brice.s60launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * Horloge analogique de l'accueil, dessinée dans l'esthétique du
 * thème actif : cadran verre et reflet en Frutiger Aero, cadran
 * blanc glossy en Aqua, carré biseauté et chiffres pixel en Rétro
 * Bureau, disque plat en Flat Design, sombre et accents Holo en
 * Android natif. Aiguilles anti-aliasées à bouts ronds, graduations
 * et chiffres 12/3/6/9 pour rester lisible sur petit écran.
 *
 * Pas de trotteuse : l'accueil ne se réveille qu'au changement de
 * minute, l'aiguille des minutes avance donc par pas d'une minute,
 * ce qui épargne la batterie et le CPU du Keitai.
 */
class AnalogClockView(context: Context) : View(context) {

    private var hour = 0
    private var minute = 0

    // Peintures réutilisées : aucune allocation dans onDraw.
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val handPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val numeralPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glossRect = RectF()

    fun setTime(hourOfDay: Int, minuteOfHour: Int) {
        if (hourOfDay == hour && minuteOfHour == minute) return
        hour = hourOfDay
        minute = minuteOfHour
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val fallback = SymbianUi.dp(context, 96)
        setMeasuredDimension(
            resolveSize(fallback, widthMeasureSpec),
            resolveSize(fallback, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val style = SymbianUi.style
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(width, height) / 2f - SymbianUi.dp(context, 3)

        drawFace(canvas, style, cx, cy, radius)
        drawTicksAndNumerals(canvas, style, cx, cy, radius)

        // Aiguilles : l'heure glisse avec les minutes, comme une
        // vraie horloge mécanique.
        val minuteAngle = minute * 6f
        val hourAngle = (hour % 12) * 30f + minute * 0.5f
        val handColor = when {
            SymbianUi.nightMode -> 0xFFE9EFF4.toInt()
            style == SymbianUi.Style.WIN95 ||
                style == SymbianUi.Style.MAC -> Color.BLACK
            else -> Color.WHITE
        }
        val minuteColor = when (style) {
            SymbianUi.Style.NATIVE -> 0xFF00E5FF.toInt()
            SymbianUi.Style.CYBER -> SymbianUi.CYBER_CYAN
            SymbianUi.Style.NERV -> SymbianUi.NERV_GREEN
            SymbianUi.Style.FLAT -> SymbianUi.HIGHLIGHT_BORDER
            else -> handColor
        }
        if (style == SymbianUi.Style.AERO) {
            // Ombre douce sous les aiguilles, façon verre dépoli.
            handPaint.color = 0x55000000
            drawHand(canvas, cx, cy + 2f, hourAngle, radius * 0.48f, radius * 0.10f)
            drawHand(canvas, cx, cy + 2f, minuteAngle, radius * 0.72f, radius * 0.07f)
        }
        handPaint.color = handColor
        drawHand(canvas, cx, cy, hourAngle, radius * 0.48f, radius * 0.10f)
        handPaint.color = minuteColor
        drawHand(canvas, cx, cy, minuteAngle, radius * 0.72f, radius * 0.07f)

        // Moyeu central dans la couleur d'accent du thème.
        facePaint.shader = null
        facePaint.style = Paint.Style.FILL
        facePaint.color = when (style) {
            SymbianUi.Style.WIN95 -> 0xFF000080.toInt()
            SymbianUi.Style.MAC -> 0xFF2E6FD8.toInt()
            SymbianUi.Style.NATIVE -> 0xFF99CC00.toInt()
            SymbianUi.Style.CYBER -> SymbianUi.CYBER_YELLOW
            SymbianUi.Style.NERV -> SymbianUi.NERV_ORANGE
            SymbianUi.Style.FLAT -> SymbianUi.HIGHLIGHT_BORDER
            SymbianUi.Style.AERO -> Color.WHITE
            SymbianUi.Style.NOKIA -> 0xFFBFE2FF.toInt()
        }
        canvas.drawCircle(cx, cy, radius * 0.07f, facePaint)
    }

    private fun drawHand(
        canvas: Canvas, cx: Float, cy: Float,
        angleDegrees: Float, length: Float, strokeWidth: Float
    ) {
        val rad = Math.toRadians((angleDegrees - 90f).toDouble())
        handPaint.strokeWidth = strokeWidth
        canvas.drawLine(
            cx - (cos(rad) * length * 0.18f).toFloat(),
            cy - (sin(rad) * length * 0.18f).toFloat(),
            cx + (cos(rad) * length).toFloat(),
            cy + (sin(rad) * length).toFloat(),
            handPaint
        )
    }

    private fun drawFace(
        canvas: Canvas, style: SymbianUi.Style,
        cx: Float, cy: Float, radius: Float
    ) {
        facePaint.style = Paint.Style.FILL
        when (style) {
            SymbianUi.Style.WIN95 -> {
                // Carré biseauté Rétro Bureau : clair en haut/gauche,
                // sombre en bas/droite, comme les panneaux du thème.
                val left = cx - radius
                val top = cy - radius
                val right = cx + radius
                val bottom = cy + radius
                facePaint.shader = null
                facePaint.color = if (SymbianUi.nightMode) {
                    0xFF333D47.toInt()
                } else {
                    0xFFC0C0C0.toInt()
                }
                canvas.drawRect(left, top, right, bottom, facePaint)
                rimPaint.strokeWidth = SymbianUi.dp(context, 2).toFloat()
                rimPaint.color = if (SymbianUi.nightMode) {
                    0xFF6E7A86.toInt()
                } else {
                    Color.WHITE
                }
                canvas.drawLine(left, top, right, top, rimPaint)
                canvas.drawLine(left, top, left, bottom, rimPaint)
                rimPaint.color = 0xFF404040.toInt()
                canvas.drawLine(left, bottom, right, bottom, rimPaint)
                canvas.drawLine(right, top, right, bottom, rimPaint)
                rimPaint.color = 0xFF808080.toInt()
                rimPaint.strokeWidth = SymbianUi.dp(context, 1).toFloat()
                val inset = SymbianUi.dp(context, 3).toFloat()
                canvas.drawRect(
                    left + inset, top + inset, right - inset, bottom - inset,
                    rimPaint
                )
            }
            SymbianUi.Style.MAC -> {
                facePaint.shader = LinearGradient(
                    0f, cy - radius, 0f, cy + radius,
                    if (SymbianUi.nightMode) {
                        intArrayOf(0xFF24384C.toInt(), 0xFF16242F.toInt())
                    } else {
                        intArrayOf(Color.WHITE, 0xFFE8EDF2.toInt())
                    },
                    null, Shader.TileMode.CLAMP
                )
                canvas.drawCircle(cx, cy, radius, facePaint)
                facePaint.shader = null
                rimPaint.strokeWidth = SymbianUi.dp(context, 5).toFloat()
                rimPaint.color = 0xFFB9C2CB.toInt()
                canvas.drawCircle(cx, cy, radius - rimPaint.strokeWidth / 2f, rimPaint)
                rimPaint.strokeWidth = SymbianUi.dp(context, 2).toFloat()
                rimPaint.color = 0xFF9AA6B2.toInt()
                canvas.drawCircle(cx, cy, radius - rimPaint.strokeWidth / 2f, rimPaint)
                rimPaint.strokeWidth = SymbianUi.dp(context, 1).toFloat()
                rimPaint.color = 0xFF5B9BD5.toInt()
                canvas.drawCircle(
                    cx, cy, radius - SymbianUi.dp(context, 5).toFloat(), rimPaint
                )
                drawGloss(
                    canvas, cx, cy, radius,
                    if (SymbianUi.nightMode) 0x14FFFFFF else 0x40FFFFFF
                )
            }
            SymbianUi.Style.AERO -> {
                // Verre teinté par la palette du fond, liseré blanc et
                // reflet glossy sur le haut du cadran.
                facePaint.shader = LinearGradient(
                    0f, cy - radius, 0f, cy + radius,
                    intArrayOf(
                        SymbianUi.BLUE_LIGHT, SymbianUi.BLUE_MID,
                        SymbianUi.BLUE_DARK
                    ),
                    floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
                )
                canvas.drawCircle(cx, cy, radius, facePaint)
                facePaint.shader = null
                rimPaint.strokeWidth = SymbianUi.dp(context, 2).toFloat()
                rimPaint.color = 0xCCFFFFFF.toInt()
                canvas.drawCircle(cx, cy, radius - rimPaint.strokeWidth / 2f, rimPaint)
                drawGloss(
                    canvas, cx, cy, radius,
                    if (SymbianUi.nightMode) 0x1AFFFFFF else 0x59FFFFFF
                )
            }
            SymbianUi.Style.FLAT -> {
                facePaint.shader = null
                facePaint.color = SymbianUi.BLUE
                canvas.drawCircle(cx, cy, radius, facePaint)
                rimPaint.strokeWidth = SymbianUi.dp(context, 1).toFloat()
                rimPaint.color = SymbianUi.HIGHLIGHT_BORDER
                canvas.drawCircle(cx, cy, radius - rimPaint.strokeWidth / 2f, rimPaint)
            }
            SymbianUi.Style.CYBER -> {
                facePaint.shader = null
                facePaint.color = 0xFF05070A.toInt()
                canvas.drawCircle(cx, cy, radius, facePaint)
                rimPaint.strokeWidth = SymbianUi.dp(context, 2).toFloat()
                rimPaint.color = SymbianUi.CYBER_CYAN
                canvas.drawCircle(cx, cy, radius - rimPaint.strokeWidth / 2f, rimPaint)
                rimPaint.strokeWidth = SymbianUi.dp(context, 1).toFloat()
                rimPaint.color = SymbianUi.CYBER_RED
                canvas.drawCircle(cx, cy, radius - SymbianUi.dp(context, 5).toFloat(), rimPaint)
            }
            SymbianUi.Style.NERV -> {
                facePaint.shader = null
                facePaint.color = Color.BLACK
                canvas.drawCircle(cx, cy, radius, facePaint)
                rimPaint.strokeWidth = SymbianUi.dp(context, 2).toFloat()
                rimPaint.color = SymbianUi.NERV_ORANGE
                canvas.drawCircle(cx, cy, radius - rimPaint.strokeWidth / 2f, rimPaint)
                rimPaint.strokeWidth = SymbianUi.dp(context, 1).toFloat()
                rimPaint.color = SymbianUi.NERV_CYAN_DIM
                canvas.drawCircle(cx, cy, radius - SymbianUi.dp(context, 5).toFloat(), rimPaint)
            }
            SymbianUi.Style.NOKIA -> {
                facePaint.shader = LinearGradient(
                    0f, cy - radius, 0f, cy + radius,
                    intArrayOf(0xFF2E8FE0.toInt(), 0xFF062A5E.toInt()),
                    null, Shader.TileMode.CLAMP
                )
                canvas.drawCircle(cx, cy, radius, facePaint)
                facePaint.shader = null
                rimPaint.strokeWidth = SymbianUi.dp(context, 2).toFloat()
                rimPaint.color = 0xFFBFE2FF.toInt()
                canvas.drawCircle(cx, cy, radius - rimPaint.strokeWidth / 2f, rimPaint)
                drawGloss(canvas, cx, cy, radius, 0x40FFFFFF)
            }
            SymbianUi.Style.NATIVE -> {
                facePaint.shader = LinearGradient(
                    0f, cy - radius, 0f, cy + radius,
                    intArrayOf(0xFF2A2A2A.toInt(), 0xFF1E1E1E.toInt()),
                    null, Shader.TileMode.CLAMP
                )
                canvas.drawCircle(cx, cy, radius, facePaint)
                facePaint.shader = null
                rimPaint.strokeWidth = SymbianUi.dp(context, 1).toFloat()
                rimPaint.color = 0xFF424242.toInt()
                canvas.drawCircle(cx, cy, radius - rimPaint.strokeWidth / 2f, rimPaint)
            }
        }
    }

    /** Reflet ovale sur le haut du cadran (Aero et Aqua). */
    private fun drawGloss(
        canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int
    ) {
        glossPaint.style = Paint.Style.FILL
        glossPaint.color = color
        glossRect.set(
            cx - radius * 0.72f, cy - radius * 0.92f,
            cx + radius * 0.72f, cy - radius * 0.08f
        )
        canvas.drawOval(glossRect, glossPaint)
    }

    private fun drawTicksAndNumerals(
        canvas: Canvas, style: SymbianUi.Style,
        cx: Float, cy: Float, radius: Float
    ) {
        val tickColor = when {
            SymbianUi.nightMode -> 0xFFC9D6E2.toInt()
            style == SymbianUi.Style.WIN95 -> Color.BLACK
            style == SymbianUi.Style.MAC -> 0xFF555555.toInt()
            style == SymbianUi.Style.NATIVE -> 0xFFBDBDBD.toInt()
            else -> Color.WHITE
        }
        tickPaint.color = tickColor
        for (i in 0 until 12) {
            val quarter = i % 3 == 0
            val rad = Math.toRadians((i * 30f - 90f).toDouble())
            val outer = radius * 0.94f
            val inner = radius * if (quarter) 0.80f else 0.87f
            tickPaint.strokeWidth =
                radius * if (quarter) 0.045f else 0.028f
            canvas.drawLine(
                cx + (cos(rad) * inner).toFloat(),
                cy + (sin(rad) * inner).toFloat(),
                cx + (cos(rad) * outer).toFloat(),
                cy + (sin(rad) * outer).toFloat(),
                tickPaint
            )
        }
        // Chiffres des quarts : le repère qui rend le cadran lisible
        // d'un coup d'œil sur 3,4 pouces, dans la police du thème.
        numeralPaint.color = tickColor
        numeralPaint.typeface = if (style == SymbianUi.Style.WIN95) {
            SymbianUi.pixelTypeface(context)
        } else {
            android.graphics.Typeface.DEFAULT_BOLD
        }
        numeralPaint.isAntiAlias = style != SymbianUi.Style.WIN95
        numeralPaint.textSize = radius * 0.30f
        val fm = numeralPaint.fontMetrics
        val baselineOffset = -(fm.ascent + fm.descent) / 2f
        val labels = arrayOf("12", "3", "6", "9")
        for (i in labels.indices) {
            val rad = Math.toRadians((i * 90f - 90f).toDouble())
            val dist = radius * 0.62f
            canvas.drawText(
                labels[i],
                cx + (cos(rad) * dist).toFloat(),
                cy + (sin(rad) * dist).toFloat() + baselineOffset,
                numeralPaint
            )
        }
    }
}
