package fr.brice.s60launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import java.util.Random
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Mascotte chat originale, petit personnage anthropomorphe dessiné
 * maison : grandes oreilles pointues, pelage persan crème et gris,
 * yeux ambrés, nez rose, queue touffue, t-shirt punk noir à
 * éclair original et bracelet à clous.
 *
 * Elle vit sur l'accueil sans capter ni le focus ni les touches :
 * déplacement libre sur 8 axes (horizontales, verticales et
 * diagonales) dans la zone libre de l'accueil, orientation
 * cohérente avec la direction (trois quarts tête tournée en
 * latéral, trois quarts accentué en diagonale, de face en
 * descendant vers l'utilisateur, de dos en remontant), arrêts de face
 * face à l'utilisateur avec clignements, position assise, léchage de
 * patte, étirement, sommeil après inactivité et petit saut quand
 * l'utilisateur navigue. Les comportements s'enchaînent avec des
 * durées aléatoires. L'animation tourne à environ 8 images/s, ne
 * redessine que le rectangle du chat et doit être arrêtée par
 * l'activité dès que l'accueil n'est plus visible (pause, écran
 * éteint, veille DVD).
 */
class CatMascotView(context: Context) : View(context) {

    private enum class State { WALK, FACE, SIT, GROOM, STRETCH, SLEEP }

    private val handler = Handler(Looper.getMainLooper())
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val random = Random()
    private var running = false
    private var state = State.WALK
    private var stateTicks = 0
    private var stateDuration = 70
    private var frame = 0
    // Direction de marche sur 8 axes : composantes -1, 0 ou 1,
    // jamais toutes les deux nulles. dirY < 0 remonte (de dos),
    // dirY > 0 descend vers l'utilisateur (de face).
    private var dirX = 1
    private var dirY = 0
    private var pendingDirX = 0
    private var pendingDirY = 0
    private var turnAfterFace = false
    private var x = -1f
    private var y = -1f
    private var hopTicks = 0
    private var lastInteractionAt = SystemClock.uptimeMillis()

    private val animator = object : Runnable {
        override fun run() {
            if (!running) return
            step()
            handler.postDelayed(this, if (state == State.SLEEP) 500L else 125L)
        }
    }

    init {
        isClickable = false
        isFocusable = false
        isFocusableInTouchMode = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun start() {
        if (running) return
        running = true
        visibility = VISIBLE
        lastInteractionAt = SystemClock.uptimeMillis()
        if (state == State.SLEEP) enter(State.FACE)
        handler.removeCallbacks(animator)
        handler.post(animator)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(animator)
    }

    /** Réaction à une touche de navigation : réveil et petit saut. */
    fun react() {
        lastInteractionAt = SystemClock.uptimeMillis()
        if (!running) return
        if (state == State.SLEEP) enter(State.FACE)
        hopTicks = 5
        invalidateCat()
    }

    /** Entre dans un état avec une durée aléatoire raisonnable. */
    private fun enter(next: State) {
        state = next
        stateTicks = 0
        stateDuration = when (next) {
            State.WALK -> 48 + random.nextInt(56)      // 6 à 13 s
            State.FACE -> if (turnAfterFace) 9 else 18 + random.nextInt(22)
            State.SIT -> 26 + random.nextInt(28)       // 3 à 7 s
            State.GROOM -> 30 + random.nextInt(26)
            State.STRETCH -> 15 + random.nextInt(12)
            State.SLEEP -> Int.MAX_VALUE
        }
    }

    /** Comportement de pause tiré au sort après une marche. */
    private fun enterPause() {
        when (random.nextInt(10)) {
            0, 1, 2 -> enter(State.FACE)
            3, 4, 5 -> enter(State.SIT)
            6, 7, 8 -> enter(State.GROOM)
            else -> enter(State.STRETCH)
        }
    }

    /** Choisit une des 8 directions, différente de l'actuelle si demandé. */
    private fun chooseDirection(excludeCurrent: Boolean) {
        while (true) {
            val nx = random.nextInt(3) - 1
            val ny = random.nextInt(3) - 1
            if (nx == 0 && ny == 0) continue
            if (excludeCurrent && nx == dirX && ny == dirY) continue
            // Évite le demi-tour sec hors rebond aux bords.
            if (excludeCurrent && nx == -dirX && ny == -dirY) continue
            dirX = nx
            dirY = ny
            return
        }
    }

    // Personnage debout, plus haut que large, lisible sur petit écran.
    private fun catWidth(): Float = SymbianUi.dp(context, 54).toFloat()
    private fun catHeight(): Float = SymbianUi.dp(context, 72).toFloat()

    // Zone de promenade : espace libre de l'accueil, sous l'heure et
    // les favoris, au-dessus de la barre des touches programmables.
    // Le chat peut passer brièvement devant le bas de l'écran comme
    // un compagnon, sans jamais s'y installer durablement.
    private fun minFeetY(): Float =
        (height * 0.52f).coerceAtLeast(catHeight() + SymbianUi.dp(context, 18))
    private fun maxFeetY(): Float =
        (height - SymbianUi.dp(context, 54)).toFloat().coerceAtLeast(minFeetY())
    private fun minX(): Float = SymbianUi.dp(context, 4).toFloat()
    private fun maxX(): Float =
        (width - catWidth() - SymbianUi.dp(context, 4)).coerceAtLeast(minX())

    private fun baseline(): Float {
        if (y < 0f) return (height * 0.74f).coerceIn(minFeetY(), maxFeetY())
        return y.coerceIn(minFeetY(), maxFeetY())
    }

    private fun ensurePosition() {
        if (x < 0f) x = SymbianUi.dp(context, 18).toFloat()
        if (y < 0f) y = (height * 0.74f).coerceIn(minFeetY(), maxFeetY())
        x = x.coerceIn(minX(), maxX())
        y = y.coerceIn(minFeetY(), maxFeetY())
    }

    private fun catBounds(): Rect {
        val left = x.toInt() - SymbianUi.dp(context, 16)
        val top = (baseline() - catHeight()).toInt() - SymbianUi.dp(context, 18)
        val right = (x + catWidth()).toInt() + SymbianUi.dp(context, 16)
        val bottom = baseline().toInt() + SymbianUi.dp(context, 8)
        return Rect(left, top, right, bottom)
    }

    private fun invalidateCat() {
        if (width > 0 && height > 0 && x >= 0f) invalidate(catBounds())
        else invalidate()
    }

    private fun step() {
        if (width == 0 || height == 0) return
        val oldBounds = if (x >= 0f) catBounds() else null
        ensurePosition()
        frame++
        stateTicks++
        if (hopTicks > 0) hopTicks--

        val idleMs = SystemClock.uptimeMillis() - lastInteractionAt
        if (idleMs > 45_000L && state != State.SLEEP) {
            turnAfterFace = false
            enter(State.SLEEP)
        }

        when (state) {
            State.WALK -> {
                // Vitesse constante sur les 8 axes, diagonales
                // normalisées, verticale légèrement ralentie pour
                // l'effet de profondeur.
                val speed = SymbianUi.dp(context, 5).toFloat() / 2f
                val norm = if (dirX != 0 && dirY != 0) 0.7071f else 1f
                var nextX = x + dirX * speed * norm
                var nextY = y + dirY * speed * norm * 0.82f
                var bounced = false
                var reflectX = dirX
                var reflectY = dirY
                if (nextX <= minX() || nextX >= maxX()) {
                    nextX = nextX.coerceIn(minX(), maxX())
                    reflectX = -dirX
                    bounced = true
                }
                if (nextY <= minFeetY() || nextY >= maxFeetY()) {
                    nextY = nextY.coerceIn(minFeetY(), maxFeetY())
                    reflectY = -dirY
                    bounced = true
                }
                x = nextX
                y = nextY
                if (bounced) {
                    // Au bord : arrêt de face, puis repart dans la
                    // direction réfléchie (rebond doux, coin inclus).
                    pendingDirX = reflectX
                    pendingDirY = reflectY
                    turnAfterFace = true
                    enter(State.FACE)
                } else if (stateTicks >= stateDuration) {
                    // Parfois simple changement de direction en
                    // promenade, sinon pause comportementale.
                    if (random.nextInt(3) == 0) {
                        chooseDirection(excludeCurrent = true)
                        enter(State.WALK)
                    } else {
                        enterPause()
                    }
                }
            }
            State.FACE, State.SIT, State.GROOM, State.STRETCH -> {
                if (stateTicks >= stateDuration) {
                    when {
                        turnAfterFace -> {
                            turnAfterFace = false
                            dirX = pendingDirX
                            dirY = pendingDirY
                            enter(State.WALK)
                        }
                        // Parfois un second comportement s'enchaîne,
                        // sinon le chat repart en promenade, souvent
                        // dans une nouvelle des 8 directions.
                        random.nextInt(3) == 0 -> enterPause()
                        else -> {
                            if (random.nextBoolean()) {
                                chooseDirection(excludeCurrent = true)
                            }
                            enter(State.WALK)
                        }
                    }
                }
            }
            State.SLEEP -> Unit
        }

        val dirty = catBounds()
        if (oldBounds != null) dirty.union(oldBounds)
        invalidate(dirty)
    }

    // Palette persan crème et gris, yeux ambrés, nez rose.
    private val cream = 0xFFF3E5CF.toInt()
    private val creamLight = 0xFFFFF8EA.toInt()
    private val creamShadow = 0xFFD8C7AE.toInt()
    private val grey = 0xFF9AA3AD.toInt()
    private val greyDark = 0xFF6E7780.toInt()
    private val pink = 0xFFF2A7BB.toInt()
    private val tonguePink = 0xFFF28CA8.toInt()
    private val amber = 0xFFE8A33D.toInt()

    private fun fill(color: Int) {
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = color
    }

    private fun stroke(color: Int, widthUnits: Float, u: Float) {
        paint.style = Paint.Style.STROKE
        paint.shader = null
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = widthUnits * u
        paint.color = color
    }

    private fun oval(c: Canvas, u: Float, l: Float, t: Float, r: Float, b: Float) {
        c.drawOval(RectF(l * u, t * u, r * u, b * u), paint)
    }

    private fun circle(c: Canvas, u: Float, cx: Float, cy: Float, r: Float) {
        c.drawCircle(cx * u, cy * u, r * u, paint)
    }

    private fun limb(
        c: Canvas, u: Float, x1: Float, y1: Float, x2: Float, y2: Float,
        color: Int, widthUnits: Float
    ) {
        stroke(color, widthUnits, u)
        c.drawLine(x1 * u, y1 * u, x2 * u, y2 * u, paint)
    }

    /** Oreille pointue : base centrée sur (cx, baseY), pointe décalée. */
    private fun ear(
        c: Canvas, u: Float, cx: Float, baseY: Float, tipX: Float, tipY: Float,
        halfBase: Float, outerColor: Int, inner: Boolean = true
    ) {
        fill(outerColor)
        val path = Path().apply {
            moveTo((cx - halfBase) * u, baseY * u)
            lineTo(tipX * u, tipY * u)
            lineTo((cx + halfBase) * u, (baseY + 2f) * u)
            close()
        }
        c.drawPath(path, paint)
        if (!inner) return
        fill(pink)
        val inner = Path().apply {
            moveTo((cx - halfBase * 0.45f) * u, (baseY - 1f) * u)
            lineTo((tipX - (tipX - cx) * 0.25f) * u, (tipY + (baseY - tipY) * 0.32f) * u)
            lineTo((cx + halfBase * 0.5f) * u, (baseY + 0.5f) * u)
            close()
        }
        c.drawPath(inner, paint)
    }

    /** Œil ambré ouvert, ou fermé en arc si [closed]. */
    private fun eye(c: Canvas, u: Float, cx: Float, cy: Float, w: Float, h: Float, closed: Boolean) {
        if (closed) {
            stroke(greyDark, 1.7f, u)
            c.drawLine((cx - w / 2f) * u, cy * u, (cx + w / 2f) * u, cy * u, paint)
        } else {
            fill(amber)
            oval(c, u, cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
            fill(Color.BLACK)
            oval(c, u, cx - w * 0.16f, cy - h * 0.34f, cx + w * 0.16f, cy + h * 0.34f)
            fill(Color.WHITE)
            circle(c, u, cx - w * 0.18f, cy - h * 0.24f, w * 0.14f)
        }
    }

    // T-shirt punk noir, motif éclair original, bordures rouges.
    private val tee = 0xFF1E1E24.toInt()
    private val teeLight = 0xFF3A3A46.toInt()
    private val teeRed = 0xFFC62F3B.toInt()
    private val boltYellow = 0xFFFFCD28.toInt()
    private val studSilver = 0xFFDCE1E8.toInt()

    private fun polygon(c: Canvas, u: Float, color: Int, vararg pts: Float) {
        fill(color)
        val path = Path()
        path.moveTo(pts[0] * u, pts[1] * u)
        var i = 2
        while (i < pts.size) {
            path.lineTo(pts[i] * u, pts[i + 1] * u)
            i += 2
        }
        path.close()
        c.drawPath(path, paint)
    }

    /** Éclair jaune à ombre rouge, motif original du t-shirt. */
    private fun drawBolt(c: Canvas, u: Float, cx: Float, cy: Float, scale: Float, skew: Float) {
        val pts = floatArrayOf(
            2.6f, -6.5f, -2.8f, 0.8f, -0.4f, 0.8f,
            -2.6f, 6.5f, 3.0f, -1.2f, 0.5f, -1.2f
        )
        for ((dx, dy, color) in listOf(
            Triple(0.7f, 0.7f, teeRed), Triple(0f, 0f, boltYellow)
        )) {
            val moved = FloatArray(pts.size)
            var i = 0
            while (i < pts.size) {
                moved[i] = cx + dx + (pts[i] + skew * pts[i + 1]) * scale
                moved[i + 1] = cy + dy + pts[i + 1] * scale
                i += 2
            }
            polygon(c, u, color, *moved)
        }
    }

    /**
     * Manche courte trapézoïdale le long du bras, légèrement plus
     * claire que le t-shirt pour rester visible dessus, fin bord
     * rouge à l'extrémité.
     */
    private fun drawSleeve(
        c: Canvas, u: Float, x1: Float, y1: Float, x2: Float, y2: Float,
        widthUnits: Float = 8.2f
    ) {
        val dx = x2 - x1
        val dy = y2 - y1
        val len = hypot(dx, dy).coerceAtLeast(0.01f)
        val ux = dx / len
        val uy = dy / len
        val px = -uy
        val py = ux
        val ex = x1 + dx * 0.45f
        val ey = y1 + dy * 0.45f
        val w = widthUnits
        polygon(
            c, u, teeLight,
            x1 + px * w / 2f, y1 + py * w / 2f,
            ex + px * w * 0.42f, ey + py * w * 0.42f,
            ex - px * w * 0.42f, ey - py * w * 0.42f,
            x1 - px * w / 2f, y1 - py * w / 2f
        )
        val bx = ex - ux * 1.3f
        val by = ey - uy * 1.3f
        polygon(
            c, u, teeRed,
            bx + px * w * 0.44f, by + py * w * 0.44f,
            ex + px * w * 0.42f, ey + py * w * 0.42f,
            ex - px * w * 0.42f, ey - py * w * 0.42f,
            bx - px * w * 0.44f, by - py * w * 0.44f
        )
    }

    /** Bracelet noir à clous argentés autour du poignet. */
    private fun drawBracelet(c: Canvas, u: Float, x: Float, y: Float, angle: Float) {
        val dx = cos(angle)
        val dy = sin(angle)
        limb(c, u, x - dx * 2.6f, y - dy * 2.6f, x + dx * 2.6f, y + dy * 2.6f, tee, 3.4f)
        fill(studSilver)
        for (t in floatArrayOf(-1.7f, 0f, 1.7f)) {
            circle(c, u, x + dx * t, y + dy * t, 0.85f)
        }
    }

    /** T-shirt de trois quarts : col décalé, éclair, ourlet déchiré.
     *  [frontness] +1 en diagonale descendante (plus de face),
     *  -1 en diagonale montante (plus de dos), 0 en latéral pur. */
    private fun drawShirtWalk(c: Canvas, u: Float, frontness: Float = 0f) {
        fill(tee)
        oval(c, u, 15.5f, 33f, 42.5f, 57f)
        // Ventre crème sous l'ourlet, dessiné avant l'ourlet déchiré.
        fill(creamLight)
        oval(c, u, 23f, 53f, 38f, 62.5f)
        polygon(
            c, u, tee,
            17f, 52f, 21f, 56.5f, 25f, 53f, 29f, 57f, 33f, 53.5f,
            37f, 56.5f, 41f, 52f, 41f, 47f, 17f, 47f
        )
        // Col rouge décalé vers l'avant, fourrure claire dedans.
        fill(teeRed)
        oval(c, u, 27f - frontness * 2f, 32.5f, 41f - frontness * 1f, 39f)
        fill(creamLight)
        oval(c, u, 28.5f - frontness * 2f, 33.5f, 39.5f - frontness * 1f, 38.5f)
        drawBolt(c, u, 28.5f - frontness * 1.5f, 46.5f, 0.95f, -0.12f - frontness * 0.08f)
    }

    /** T-shirt de face, du haut du torse à l'ourlet déchiré. */
    private fun drawShirtFront(c: Canvas, u: Float, top: Float, hem: Float) {
        fill(tee)
        oval(c, u, 14.5f, top, 41.5f, hem + 3f)
        fill(creamLight)
        oval(c, u, 21.5f, hem - 2f, 34.5f, 64f)
        polygon(
            c, u, tee,
            16f, hem - 4f, 20f, hem + 0.5f, 24f, hem - 3f, 28f, hem + 1f,
            32f, hem - 3f, 36f, hem + 0.5f, 40f, hem - 4f,
            40f, hem - 8f, 16f, hem - 8f
        )
        fill(teeRed)
        oval(c, u, 21f, top - 0.5f, 35f, top + 6f)
        fill(creamLight)
        oval(c, u, 22.5f, top + 0.5f, 33.5f, top + 5.5f)
        drawBolt(c, u, 28f, (top + hem) / 2f + 1f, 1.05f, 0f)
    }

    /**
     * Marche de trois quarts, tourné vers la droite du repère local
     * (le canvas est retourné quand le chat marche vers la gauche).
     * La tête est vraiment tournée : crâne plus étroit décalé en
     * arrière, museau dépassant nettement du contour avec le nez en
     * avant, œil proche grand et œil éloigné petit près du museau,
     * oreille éloignée plus petite en arrière, moustaches côté
     * museau seulement. T-shirt punk, manches courtes, bracelet à
     * clous au poignet proche, queue derrière, pas et bras alternés.
     */
    private fun drawWalk(c: Canvas, u: Float, frontness: Float = 0f) {
        val phase = sin(frame * 0.9f)          // balancement des pas
        val sway = sin(frame / 3f) * 2.5f      // queue

        // Queue touffue derrière, pointe relevée.
        val tail = Path().apply {
            moveTo(21f * u, 56f * u)
            cubicTo(8f * u, (58f + sway) * u, 3f * u, (44f + sway) * u, 7f * u, (32f + sway) * u)
        }
        stroke(grey, 6.5f, u)
        c.drawPath(tail, paint)
        stroke(creamLight, 2.8f, u)
        c.drawPath(tail, paint)

        // Jambe éloignée, sombre, pas opposé.
        limb(c, u, 25f, 56f, 25f - phase * 5f, 66f, greyDark, 5.5f)
        fill(greyDark)
        oval(c, u, 19f - phase * 5f, 64f, 30f - phase * 5f, 70f)

        // Bras éloigné, derrière le torse, manche courte.
        limb(c, u, 24f, 42f, 20f + phase * 4f, 53f, creamShadow, 5.5f)
        drawSleeve(c, u, 24f, 42f, 20f + phase * 4f, 53f, 7.6f)
        fill(creamShadow)
        circle(c, u, 20f + phase * 4f, 54f, 3.3f)

        // Torse fourrure, puis t-shirt punk par-dessus.
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            0f, 34f * u, 0f, 64f * u,
            intArrayOf(creamLight, cream, grey),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        oval(c, u, 16f, 34f, 41f, 64f)
        paint.shader = null
        drawShirtWalk(c, u, frontness)

        // Jambe proche, claire, pas en avant.
        limb(c, u, 31f, 56f, 31f + phase * 6f, 66f, grey, 6f)
        fill(greyDark)
        oval(c, u, 25f + phase * 6f, 64f, 37f + phase * 6f, 70f)

        // Bras proche, balancement opposé, manche et bracelet à clous.
        val handX = 38f - phase * 5f
        limb(c, u, 35f, 42f, handX, 53f, creamShadow, 6f)
        drawSleeve(c, u, 35f, 42f, handX, 53f)
        drawBracelet(
            c, u,
            handX + (35f - handX) * 0.18f, 53f + (42f - 53f) * 0.18f,
            atan2(53f - 42f, handX - 35f) + (Math.PI / 2).toFloat()
        )
        fill(creamLight)
        circle(c, u, handX, 54f, 3.6f)

        // Oreille éloignée, plus petite, en arrière de la tête.
        ear(c, u, 22f, 13f, 18.5f, -1f, 4.5f, greyDark)

        // Crâne de trois quarts, plus étroit et décalé en arrière,
        // tache grise décalée, joue touffue arrière.
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            0f, 7f * u, 0f, 35f * u,
            intArrayOf(creamLight, cream, creamShadow), null, Shader.TileMode.CLAMP
        )
        oval(c, u, 15.5f, 7f, 42.5f, 35f)
        paint.shader = null
        fill(grey)
        oval(c, u, 18f, 7f, 26.5f, 11.5f)
        fill(cream)
        circle(c, u, 18.5f, 27f, 5.5f)

        // Oreille proche, grande, au-dessus de l'œil proche.
        ear(c, u, 34f, 12f, 38f, -3f, 6f, cream)
        fill(creamLight)
        val tuft = Path().apply {
            moveTo(25f * u, 9f * u)
            lineTo(29f * u, 3.5f * u)
            lineTo(33f * u, 9f * u)
            close()
        }
        c.drawPath(tuft, paint)

        // Museau dépassant nettement du crâne, nez rose en avant.
        // En diagonale descendante le museau rentre un peu (plus de
        // face), en diagonale montante il reste en profil (de dos
        // trois quarts, visage qui s'éloigne).
        val muzzleShift = -frontness * 2.5f
        fill(creamLight)
        oval(c, u, 35f, 22f, 54f + muzzleShift, 34.5f)
        fill(pink)
        val nose = Path().apply {
            moveTo((48.5f + muzzleShift) * u, 25.5f * u)
            lineTo((54f + muzzleShift) * u, 25.8f * u)
            lineTo((51.5f + muzzleShift) * u, 29.5f * u)
            close()
        }
        c.drawPath(nose, paint)
        stroke(greyDark, 1.3f, u)
        c.drawLine((51.5f + muzzleShift) * u, 29.5f * u, (51.5f + muzzleShift) * u, 31.5f * u, paint)
        c.drawLine((51.5f + muzzleShift) * u, 31.5f * u, (48.8f + muzzleShift) * u, 32.8f * u, paint)

        // Œil proche grand, œil éloigné petit et près du museau.
        // Diagonale descendante : les deux yeux grandissent (face).
        // Diagonale montante : l'œil éloigné rétrécit (dos 3/4).
        eye(c, u, 34f, 18.5f, 7.5f + frontness * 0.5f, 9f, closed = false)
        eye(c, u, 43.5f - frontness * 1.5f, 19f, 4f + frontness * 1.5f, 6f + frontness, closed = false)

        // Moustaches côté museau seulement, vers l'avant.
        stroke(0xAA6E7780.toInt(), 1.1f, u)
        c.drawLine((49f + muzzleShift) * u, 26.8f * u, (56.5f + muzzleShift) * u, 24.6f * u, paint)
        c.drawLine((49f + muzzleShift) * u, 30.2f * u, (56.5f + muzzleShift) * u, 31.2f * u, paint)
    }

    /**
     * Poses de face : arrêt qui regarde l'utilisateur, assis, léchage,
     * étirement et sommeil, selon l'état courant. La tête de face
     * n'apparaît que dans ces poses, où elle est voulue. T-shirt
     * punk cohérent : col, éclair, ourlet déchiré, manches courtes
     * et bracelet à clous.
     */
    private fun drawFront(c: Canvas, u: Float, walking: Boolean = false) {
        val sleeping = state == State.SLEEP
        val grooming = state == State.GROOM
        val stretching = state == State.STRETCH
        val sitting = state == State.SIT || grooming || sleeping
        val drop = if (sitting) 7f else 0f
        val breathe = if (sleeping) sin(frame / 3f) * 1f else 0f
        val headCy = (if (stretching) 19f else 23f) + drop +
            if (sleeping) 2f + breathe else 0f
        val headCx = 28f
        val blink = !walking && (state == State.FACE || state == State.SIT) && frame % 28 < 2
        val stepPhase = if (walking) sin(frame * 0.9f) else 0f
        val eyesClosed = sleeping || grooming || stretching || blink
        val sway = sin(frame / 3f) * 2.5f

        // Queue sur le côté, relevée pendant l'étirement.
        val tail = Path().apply {
            moveTo(38f * u, (58f + drop * 0.4f) * u)
            if (stretching) {
                cubicTo(50f * u, 52f * u, 52f * u, 34f * u, 47f * u, (24f + sway) * u)
            } else {
                cubicTo(49f * u, (58f + sway) * u, 51f * u, (44f + sway) * u, 46f * u, (36f + sway) * u)
            }
        }
        stroke(grey, 6.5f, u)
        c.drawPath(tail, paint)
        stroke(creamLight, 2.8f, u)
        c.drawPath(tail, paint)

        // Jambes : debout de face, ou pieds écartés devant assis.
        if (sitting) {
            fill(greyDark)
            oval(c, u, 11f, 63f, 25f, 70f)
            oval(c, u, 31f, 63f, 45f, 70f)
            fill(pink)
            circle(c, u, 18f, 66.5f, 2.2f)
            circle(c, u, 38f, 66.5f, 2.2f)
        } else {
            // Debout, ou pas alternés en marchant vers l'utilisateur :
            // un pied avance et grossit, l'autre recule.
            val liftL = if (stepPhase > 0f) stepPhase * 2.5f else 0f
            val liftR = if (stepPhase < 0f) -stepPhase * 2.5f else 0f
            limb(c, u, 23f, 58f, 22f - stepPhase * 1.5f, 66f - liftL, grey, 6f)
            limb(c, u, 33f, 58f, 34f + stepPhase * 1.5f, 66f - liftR, grey, 6f)
            fill(greyDark)
            oval(c, u, 16f - stepPhase * 1.5f, 64f - liftL, 27f - stepPhase * 1.5f, 70f - liftL)
            oval(c, u, 29f + stepPhase * 1.5f, 64f - liftR, 40f + stepPhase * 1.5f, 70f - liftR)
        }

        // Bras et manches courtes, avant le t-shirt pour que les
        // épaules passent dessous. En léchage, le bras droit est
        // dessiné après la tête, patte vers la bouche.
        val arms = ArrayList<FloatArray>()
        if (stretching) {
            val lift = abs(sin(frame / 2.5f)) * 2f
            arms.add(floatArrayOf(18f, 40f, 10f, 28f - lift))
            arms.add(floatArrayOf(38f, 40f, 46f, 28f - lift))
        } else {
            // Balancement des bras en opposition des pas en marche.
            arms.add(floatArrayOf(18f, 45f + drop, 13f - stepPhase * 2f, 56f + drop * 0.5f - abs(stepPhase) * 1.5f))
            if (!grooming) {
                arms.add(floatArrayOf(38f, 45f + drop, 43f + stepPhase * 2f, 56f + drop * 0.5f - abs(stepPhase) * 1.5f))
            }
        }
        for (arm in arms) {
            limb(c, u, arm[0], arm[1], arm[2], arm[3], cream, 6f)
            drawSleeve(c, u, arm[0], arm[1], arm[2], arm[3])
            fill(creamLight)
            circle(c, u, arm[2], arm[3] + 1f, 3.6f)
        }

        // Torse fourrure, allongé pendant l'étirement, puis t-shirt.
        val torsoTop = if (stretching) 30f else 36f + drop
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            0f, torsoTop * u, 0f, 66f * u,
            intArrayOf(creamLight, cream, grey),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        oval(c, u, 15f, torsoTop, 41f, 66f)
        paint.shader = null
        drawShirtFront(c, u, torsoTop, if (stretching) 52f else 56f + drop * 0.55f)

        // Pattes redessinées par-dessus l'ourlet, bracelet au poignet
        // droit (sauf en léchage, où il suit la patte levée).
        for (arm in arms) {
            fill(creamLight)
            circle(c, u, arm[2], arm[3] + 1f, 3.6f)
        }
        if (!grooming && arms.isNotEmpty()) {
            val arm = arms[arms.size - 1]
            drawBracelet(
                c, u,
                arm[2] + (arm[0] - arm[2]) * 0.10f,
                arm[3] + (arm[1] - arm[3]) * 0.10f,
                atan2(arm[3] - arm[1], arm[2] - arm[0]) + (Math.PI / 2).toFloat()
            )
            fill(creamLight)
            circle(c, u, arm[2], arm[3] + 1f, 3.6f)
        }

        // Grandes oreilles pointues.
        ear(c, u, headCx - 10f, headCy - 9f, headCx - 13f, headCy - 23f, 6f, grey)
        ear(c, u, headCx + 10f, headCy - 9f, headCx + 13f, headCy - 23f, 6f, cream)

        // Tête large de persan, de face dans ces poses.
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            0f, (headCy - 14f) * u, 0f, (headCy + 14f) * u,
            intArrayOf(creamLight, cream, creamShadow), null, Shader.TileMode.CLAMP
        )
        circle(c, u, headCx, headCy, 14.5f)
        paint.shader = null
        fill(grey)
        oval(c, u, headCx - 11.5f, headCy - 14.5f, headCx - 5f, headCy - 10f)
        fill(cream)
        circle(c, u, headCx - 12f, headCy + 6f, 5.5f)
        circle(c, u, headCx + 12f, headCy + 6f, 5.5f)
        fill(creamLight)
        val tuft = Path().apply {
            moveTo((headCx - 4f) * u, (headCy - 12f) * u)
            lineTo(headCx * u, (headCy - 17f) * u)
            lineTo((headCx + 4f) * u, (headCy - 12f) * u)
            close()
        }
        c.drawPath(tuft, paint)

        // Museau, nez rose, bouche ; bouche ouverte en étirement.
        fill(creamLight)
        oval(c, u, headCx - 7f, headCy + 3f, headCx + 7f, headCy + 12f)
        fill(pink)
        val nose = Path().apply {
            moveTo((headCx - 2.4f) * u, (headCy + 5f) * u)
            lineTo((headCx + 2.4f) * u, (headCy + 5f) * u)
            lineTo(headCx * u, (headCy + 8.2f) * u)
            close()
        }
        c.drawPath(nose, paint)
        if (stretching) {
            fill(tonguePink)
            oval(c, u, headCx - 2.6f, headCy + 8.6f, headCx + 2.6f, headCy + 12.4f)
        } else if (!grooming) {
            stroke(greyDark, 1.3f, u)
            c.drawLine(headCx * u, (headCy + 8.2f) * u, headCx * u, (headCy + 10f) * u, paint)
            c.drawLine(headCx * u, (headCy + 10f) * u, (headCx - 2.6f) * u, (headCy + 11.4f) * u, paint)
            c.drawLine(headCx * u, (headCy + 10f) * u, (headCx + 2.6f) * u, (headCy + 11.4f) * u, paint)
        }

        // Grands yeux ambrés, fermés selon l'état, clignement de face.
        eye(c, u, headCx - 6.5f, headCy - 1f, 7f, 8.5f, eyesClosed)
        eye(c, u, headCx + 6.5f, headCy - 1f, 7f, 8.5f, eyesClosed)

        // Moustaches.
        stroke(0xAA6E7780.toInt(), 1.1f, u)
        c.drawLine((headCx - 7f) * u, (headCy + 6f) * u, (headCx - 16f) * u, (headCy + 4f) * u, paint)
        c.drawLine((headCx - 7f) * u, (headCy + 8.5f) * u, (headCx - 16f) * u, (headCy + 9.5f) * u, paint)
        c.drawLine((headCx + 7f) * u, (headCy + 6f) * u, (headCx + 16f) * u, (headCy + 4f) * u, paint)
        c.drawLine((headCx + 7f) * u, (headCy + 8.5f) * u, (headCx + 16f) * u, (headCy + 9.5f) * u, paint)

        // Léchage : patte levée vers la bouche, manche et bracelet
        // suivent le bras, langue rose en va-et-vient vers la patte.
        if (grooming) {
            val lick = abs(sin(frame / 1.8f))
            val pawX = headCx + 9f
            val pawY = headCy + 9f - lick * 2f
            limb(c, u, 38f, 45f + drop, pawX, pawY + 3f, cream, 6f)
            drawSleeve(c, u, 38f, 45f + drop, pawX, pawY + 3f)
            drawBracelet(c, u, pawX + 1.5f, pawY + 4.5f, 0.6f)
            fill(creamLight)
            circle(c, u, pawX, pawY, 4.4f)
            fill(pink)
            circle(c, u, pawX, pawY, 2f)
            stroke(tonguePink, 3.2f, u)
            c.drawLine(
                headCx * u, (headCy + 9.5f) * u,
                (headCx + 3f + lick * 4.5f) * u, (headCy + 10.5f - lick * 1.5f) * u,
                paint
            )
        }
    }

    /**
     * Marche de dos, en remontant vers le haut de l'écran : dos du
     * t-shirt punk avec grand éclair, col rouge vu de dos, ourlet
     * déchiré, manches courtes, bracelet à clous, oreilles vues de
     * dos sans intérieur rose, tache grise, queue touffue au centre
     * qui balance, pas et bras alternés. Aucun visage, c'est voulu.
     */
    private fun drawBack(c: Canvas, u: Float) {
        val phase = sin(frame * 0.9f)
        val sway = sin(frame / 3f) * 3f

        // Jambes, pas alternés vus de dos, semelles grises.
        val liftL = if (phase > 0f) phase * 2.5f else 0f
        val liftR = if (phase < 0f) -phase * 2.5f else 0f
        limb(c, u, 23f, 56f, 22f - phase * 2f, 66f - liftL, grey, 6f)
        limb(c, u, 33f, 56f, 34f + phase * 2f, 66f - liftR, grey, 6f)
        fill(greyDark)
        oval(c, u, 16f - phase * 2f, 64f - liftL, 27f - phase * 2f, 70f - liftL)
        oval(c, u, 29f + phase * 2f, 64f - liftR, 40f + phase * 2f, 70f - liftR)

        // Bras balancés en opposition, manches courtes.
        val arms = arrayOf(
            floatArrayOf(18f, 43f, 12f - phase * 3f, 54f - abs(phase) * 1.5f),
            floatArrayOf(38f, 43f, 44f + phase * 3f, 54f - abs(phase) * 1.5f)
        )
        for (arm in arms) {
            limb(c, u, arm[0], arm[1], arm[2], arm[3], cream, 6f)
            drawSleeve(c, u, arm[0], arm[1], arm[2], arm[3])
            fill(creamLight)
            circle(c, u, arm[2], arm[3] + 1f, 3.6f)
        }

        // Torse fourrure puis dos du t-shirt punk, grand éclair.
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            0f, 34f * u, 0f, 66f * u,
            intArrayOf(creamLight, cream, grey),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        oval(c, u, 15f, 34f, 41f, 66f)
        paint.shader = null
        fill(tee)
        oval(c, u, 14.5f, 34f, 41.5f, 59f)
        fill(creamLight)
        oval(c, u, 21.5f, 54f, 34.5f, 64f)
        polygon(
            c, u, tee,
            16f, 52f, 20f, 56.5f, 24f, 53f, 28f, 57f,
            32f, 53f, 36f, 56.5f, 40f, 52f, 40f, 47f, 16f, 47f
        )
        drawBolt(c, u, 28f, 45f, 1.15f, 0f)
        // Col rouge vu de dos, bandeau sous la tête.
        fill(teeRed)
        oval(c, u, 20f, 32f, 36f, 37.5f)

        // Bracelet à clous au poignet droit, patte par-dessus.
        val arm = arms[1]
        drawBracelet(
            c, u,
            arm[2] + (arm[0] - arm[2]) * 0.10f,
            arm[3] + (arm[1] - arm[3]) * 0.10f,
            atan2(arm[3] - arm[1], arm[2] - arm[0]) + (Math.PI / 2).toFloat()
        )
        fill(creamLight)
        circle(c, u, arm[2], arm[3] + 1f, 3.6f)

        // Queue touffue décalée sur le côté du dos, par-dessus
        // l'ourlet, pointe relevée qui balance, éclair dégagé.
        val tail = Path().apply {
            moveTo(22f * u, 60f * u)
            cubicTo(
                (16f + sway) * u, 54f * u,
                (15f + sway) * u, 44f * u,
                (20f + sway) * u, 35f * u
            )
        }
        stroke(grey, 7f, u)
        c.drawPath(tail, paint)
        stroke(creamLight, 3f, u)
        c.drawPath(tail, paint)

        // Oreilles vues de dos : extérieur seulement, pas de rose.
        ear(c, u, 18f, 14f, 15f, 0f, 6f, grey, inner = false)
        ear(c, u, 38f, 14f, 41f, 0f, 6f, cream, inner = false)

        // Arrière de la tête, tache grise, joues touffues, toupet.
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            0f, 9f * u, 0f, 37f * u,
            intArrayOf(creamLight, cream, creamShadow), null, Shader.TileMode.CLAMP
        )
        circle(c, u, 28f, 23f, 14.5f)
        paint.shader = null
        fill(grey)
        oval(c, u, 16.5f, 9f, 27f, 15f)
        fill(cream)
        circle(c, u, 16f, 29f, 5.5f)
        circle(c, u, 40f, 29f, 5.5f)
        fill(creamLight)
        val tuft = Path().apply {
            moveTo(24f * u, 11f * u)
            lineTo(28f * u, 5.5f * u)
            lineTo(32f * u, 11f * u)
            close()
        }
        c.drawPath(tuft, paint)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return
        ensurePosition()

        val w = catWidth()
        val h = catHeight()
        val hop = if (hopTicks > 0) {
            -sin((5 - hopTicks) / 5f * Math.PI).toFloat() * SymbianUi.dp(context, 8)
        } else {
            0f
        }
        val bob = if (state == State.WALK && frame % 2 != 0) {
            -SymbianUi.dp(context, 1).toFloat()
        } else {
            0f
        }

        // Ombre douce au sol, resserrée pendant le saut.
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = 0x33000000
        val shadowInset = if (hopTicks > 0) w * 0.24f else w * 0.16f
        canvas.drawOval(
            RectF(
                x + shadowInset,
                baseline() - SymbianUi.dp(context, 3),
                x + w - shadowInset,
                baseline() + SymbianUi.dp(context, 3)
            ),
            paint
        )

        // Légère perspective : un peu plus petit en haut de la zone,
        // un peu plus grand en bas, comme un compagnon d'écran.
        val depth = if (maxFeetY() > minFeetY()) {
            (baseline() - minFeetY()) / (maxFeetY() - minFeetY())
        } else {
            0.5f
        }
        val scale = 0.92f + depth.coerceIn(0f, 1f) * 0.13f
        canvas.save()
        // Repère local 56 x 72, pieds à y = 70, échelle autour des
        // pieds. La marche latérale est dessinée tournée vers la
        // droite, le canvas est retourné vers la gauche.
        canvas.translate(x + w / 2f, baseline() + hop + bob)
        canvas.scale(scale, scale)
        if (state == State.WALK && dirX < 0) canvas.scale(-1f, 1f)
        canvas.translate(-w / 2f, -h)
        val u = w / 56f
        when {
            state != State.WALK -> drawFront(canvas, u)
            dirX != 0 -> drawWalk(canvas, u, frontness = dirY.toFloat())
            dirY > 0 -> drawFront(canvas, u, walking = true)
            else -> drawBack(canvas, u)
        }
        canvas.restore()

        // Petit « Z » dessiné en lignes pendant le sommeil.
        if (state == State.SLEEP) {
            val zx = x + w * 0.8f
            val zy = baseline() - h - SymbianUi.dp(context, 4) +
                sin(frame / 3f) * SymbianUi.dp(context, 2)
            paint.style = Paint.Style.STROKE
            paint.shader = null
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = SymbianUi.dp(context, 2).toFloat()
            paint.color = 0xCCFFFFFF.toInt()
            val s = SymbianUi.dp(context, 5).toFloat()
            canvas.drawLine(zx, zy, zx + s, zy, paint)
            canvas.drawLine(zx + s, zy, zx, zy + s, paint)
            canvas.drawLine(zx, zy + s, zx + s, zy + s, paint)
        }
    }
}
