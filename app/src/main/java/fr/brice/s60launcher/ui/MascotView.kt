package fr.brice.s60launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.View
import kotlin.random.Random

/**
 * Mascotte de l'accueil (chat ou chien), à partir des sprites fournis
 * par Brice (Walk/Run/Jump/Idle/Slide) regroupés en un atlas unique par
 * animal : `assets/cat_atlas.png` (46 images de 128x134) ou
 * `assets/dog_atlas.png` (46 images de 128x139), grille de 6 colonnes,
 * ordre Walk(10), Run(8), Jump(8), Idle(10), Slide(10), recadrage
 * commun à ancre stable pour le chien.
 *
 * Format 78 dp de haut et promenade libre en 8 directions dans
 * la zone libre de l'accueil, donc jamais sur le lecteur de musique
 * ni sur l'horloge. Un seul décodage d'atlas, rectangles réutilisés
 * et redessin limité à l'union de l'ancien et du nouveau rectangle :
 * aucun redessin plein écran, aucun focus ni touche captés.
 */
class MascotView(context: Context) : View(context) {

    private enum class Anim(val first: Int, val count: Int, val frameMs: Long) {
        WALK(0, 10, 110), RUN(10, 8, 80), JUMP(18, 8, 90),
        IDLE(26, 10, 140), SLIDE(36, 10, 90)
    }

    /** Animal affiché : "cat" ou "dog" (voir Prefs.mascotKind). */
    var kind: String = "cat"
        set(value) {
            if (value == field) return
            field = value
            atlas = null // re-décodé au prochain start()
            placed = false
        }

    private val atlasFile: String get() = if (kind == "dog") "dog_atlas.png" else "cat_atlas.png"
    private val cellH: Int get() = if (kind == "dog") DOG_CELL_H else CAT_CELL_H

    private val handler = Handler(Looper.getMainLooper())
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private var atlas: Bitmap? = null

    private var running = false
    private var anim = Anim.WALK
    private var frame = 0

    // Direction de promenade : composantes -1, 0 ou 1, jamais (0, 0).
    // facing garde le dernier sens horizontal pour le miroir, y compris
    // pendant un déplacement purement vertical.
    private var dirX = 1
    private var dirY = 1
    private var facing = 1
    private var x = 0f // coin gauche de la mascotte, en px de la vue
    private var y = 0f // coin haut de la mascotte, en px de la vue
    private var zoneTop = 0
    private var zoneBottom = 0
    private var stateUntil = 0L
    private var placed = false
    // Décalage vertical du saut (négatif = vers le haut), recalculé à
    // chaque image du Jump : vrai petit arc, pas un simple changement
    // de sprite sur place qui ressemblait à un « hit ».
    private var jumpOffset = 0f
    // Anti-rafale : pas de nouveau saut de navigation avant la fin du
    // saut en cours plus un court délai, même si les touches défilent.
    private var nextNavJumpAt = 0L

    // Rectangles réutilisés : aucune allocation dans la boucle.
    private val oldRect = Rect()
    private val newRect = Rect()
    private val srcRect = Rect()
    private val dstRect = RectF()

    // 78 dp de haut : un peu plus gros que les 64 dp de la 1.7.27-1.7.29
    // (Brice le trouvait petit), sans retrouver les ~92 dp de la 1.7.26.
    private val mascotH: Float get() = dp(78f)
    private val mascotW: Float get() = mascotH * CELL_W / cellH

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            step()
            handler.postDelayed(this, anim.frameMs)
        }
    }

    init {
        isFocusable = false
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    /** Zone libre de l'accueil (au-dessus du lecteur de musique). */
    fun setFreeZone(top: Int, bottom: Int) {
        if (top == zoneTop && bottom == zoneBottom) return
        rectAround(x, y, oldRect)
        zoneTop = top
        zoneBottom = bottom
        if (placed) clampToZone()
        rectAround(x, y, newRect)
        newRect.union(oldRect)
        invalidate(newRect)
    }

    fun start() {
        if (running) return
        if (atlas == null) {
            atlas = try {
                context.assets.open(atlasFile).use { BitmapFactory.decodeStream(it) }
            } catch (_: Exception) { null }
        }
        if (atlas == null) return
        running = true
        stateUntil = System.currentTimeMillis() + 4000
        handler.removeCallbacks(loop)
        handler.post(loop)
        if (placed) {
            rectAround(x, y, newRect)
            invalidate(newRect)
        }
    }

    fun stop() {
        running = false
        handler.removeCallbacks(loop)
    }

    /**
     * Saut complet quand Brice navigue au clavier : animation Jump
     * entière avec arc vertical, aucun effet de coup, recul ou
     * clignotement. Un seul saut à la fois : les appuis pendant le
     * saut sont ignorés, et le suivant n'est relancé qu'après la fin
     * plus un court délai, pour ne pas boucler si les touches
     * défilent vite.
     */
    fun onNavigate() {
        if (!running || anim == Anim.JUMP) return
        if (System.currentTimeMillis() < nextNavJumpAt) return
        switchTo(Anim.JUMP, Anim.JUMP.count * Anim.JUMP.frameMs)
        if (placed) {
            rectAround(x, y, newRect)
            invalidate(newRect)
        }
    }

    private fun switchTo(next: Anim, durationMs: Long) {
        anim = next
        frame = 0
        jumpOffset = 0f
        val now = System.currentTimeMillis()
        stateUntil = now + durationMs
        if (next == Anim.JUMP) {
            nextNavJumpAt = now + durationMs + NAV_JUMP_COOLDOWN_MS
        }
    }

    /** Arc du saut : 0 au départ et à l'atterrissage, sommet au milieu. */
    private fun updateJumpOffset() {
        jumpOffset = if (anim == Anim.JUMP && Anim.JUMP.count > 1) {
            val t = frame.toFloat() / (Anim.JUMP.count - 1)
            -dp(JUMP_HEIGHT_DP) * 4f * t * (1f - t)
        } else 0f
    }

    /**
     * Bord haut de promenade : on réserve la hauteur du saut sous le
     * haut de la zone libre, pour que l'arc complet tienne toujours
     * dans la zone sans déborder au-dessus. Si la zone est trop basse,
     * la réserve se réduit à ce qui tient.
     */
    private fun topBound(): Float {
        val slack = (zoneBottom - zoneTop - mascotH).coerceAtLeast(0f)
        return zoneTop + minOf(dp(JUMP_HEIGHT_DP), slack)
    }

    /** Nouvelle direction parmi les 8, verticale et diagonales comprises. */
    private fun pickDirection() {
        // Index 0..7 sur le cercle, en sautant le centre (0, 0).
        val i = Random.nextInt(8) * 2
        dirX = DIRS[i]
        dirY = DIRS[i + 1]
        if (dirX != 0) facing = dirX
    }

    private fun pickNext() {
        when (Random.nextInt(100)) {
            in 0..44 -> switchTo(Anim.WALK, Random.nextLong(3000, 7000))
            in 45..64 -> switchTo(Anim.IDLE, Random.nextLong(2000, 4500))
            in 65..79 -> switchTo(Anim.RUN, Random.nextLong(1500, 3000))
            in 80..89 -> switchTo(Anim.SLIDE, 10 * Anim.SLIDE.frameMs)
            else -> switchTo(Anim.JUMP, 8 * Anim.JUMP.frameMs)
        }
        // Chaque reprise de promenade peut repartir dans une autre des
        // 8 directions, y compris de haut en bas.
        if (anim == Anim.WALK || anim == Anim.RUN || anim == Anim.SLIDE) {
            if (Random.nextInt(4) != 0) pickDirection()
        }
    }

    private fun rectAround(px: Float, py: Float, out: Rect) {
        // Inclut le sommet de l'arc de saut pour ne laisser aucune
        // traînée, tout en gardant le bas au sol pour effacer l'ancien.
        val top = minOf(py, py + jumpOffset)
        out.set(
            px.toInt() - 2, top.toInt() - 2,
            (px + mascotW).toInt() + 2, (py + mascotH).toInt() + 2
        )
    }

    /** Ramène la mascotte dans la zone libre sans jamais le bloquer. */
    private fun clampToZone() {
        val maxX = width - mascotW
        x = if (maxX <= 0f) maxX / 2f else x.coerceIn(0f, maxX)
        val maxY = zoneBottom - mascotH
        val minY = topBound()
        y = if (maxY <= minY) minY else y.coerceIn(minY, maxY)
    }

    private fun step() {
        // Zone plus basse que la mascotte : on ne dessine rien plutôt que
        // de déborder sur le lecteur de musique.
        if (width == 0 || zoneBottom - zoneTop < mascotH) return
        if (!placed) {
            x = (width - mascotW) / 2f
            y = topBound() + (zoneBottom - mascotH - topBound()) / 2f
            placed = true
            clampToZone()
        }
        rectAround(x, y, oldRect)

        // Vitesses par image, adaptées au petit format : marche ~16 dp/s,
        // glissade ~36 dp/s, course ~48 dp/s. En diagonale, chaque
        // composante est réduite pour garder la même vitesse totale.
        val speed = when (anim) {
            Anim.WALK -> dp(1.8f)
            Anim.RUN -> dp(3.8f)
            Anim.SLIDE -> dp(3.2f)
            else -> 0f
        }
        if (speed > 0f) {
            val diag = if (dirX != 0 && dirY != 0) DIAG else 1f
            x += dirX * speed * diag
            y += dirY * speed * diag

            // Rebond sur les bords de la zone libre : la composante qui
            // touche un bord s'inverse, l'autre continue. La mascotte ne
            // reste donc jamais coincé dans un coin ni contre un bord.
            val maxX = width - mascotW
            if (maxX <= 0f) {
                x = maxX / 2f
                if (dirX != 0) { dirY = if (dirY == 0) 1 else dirY; dirX = 0 }
            } else if (x <= 0f) {
                x = 0f; dirX = 1; facing = 1
            } else if (x >= maxX) {
                x = maxX; dirX = -1; facing = -1
            }
            val maxY = zoneBottom - mascotH
            val minY = topBound()
            if (maxY - minY < dp(4f)) {
                // Zone trop basse pour bouger verticalement : on glisse
                // horizontalement plutôt que de vibrer sur place.
                y = minY
                if (dirY != 0) {
                    if (dirX == 0) { dirX = facing }
                    dirY = 0
                }
            } else if (y <= minY) {
                y = minY; dirY = 1
            } else if (y >= maxY) {
                y = maxY; dirY = -1
            }
            if (dirX != 0) facing = dirX
        }

        frame++
        if (frame >= anim.count) {
            frame = 0
            if (anim == Anim.JUMP || anim == Anim.SLIDE) pickNext()
        }
        if (System.currentTimeMillis() >= stateUntil &&
            anim != Anim.JUMP && anim != Anim.SLIDE
        ) pickNext()
        updateJumpOffset()

        rectAround(x, y, newRect)
        newRect.union(oldRect)
        invalidate(newRect)
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = atlas ?: return
        if (!running || width == 0 || zoneBottom - zoneTop < mascotH || !placed) return
        val idx = anim.first + frame.coerceIn(0, anim.count - 1)
        srcRect.set(
            (idx % COLS) * CELL_W, (idx / COLS) * cellH,
            (idx % COLS + 1) * CELL_W, (idx / COLS + 1) * cellH
        )
        // Le saut déplace tout le sprite vers le haut selon l'arc,
        // sans jamais sortir de la zone libre.
        val drawY = maxOf(zoneTop.toFloat(), y + jumpOffset)
        dstRect.set(x, drawY, x + mascotW, drawY + mascotH)
        if (facing > 0) {
            canvas.drawBitmap(bmp, srcRect, dstRect, paint)
        } else {
            // Miroir horizontal : les sprites regardent vers la droite.
            canvas.save()
            canvas.scale(-1f, 1f, x + mascotW / 2f, 0f)
            canvas.drawBitmap(bmp, srcRect, dstRect, paint)
            canvas.restore()
        }
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val COLS = 6
        private const val CELL_W = 128
        private const val CAT_CELL_H = 134
        private const val DOG_CELL_H = 139
        private const val DIAG = 0.7071f // 1 / racine de 2
        // Hauteur du saut de navigation, en dp : bien visible à côté
        // de la mascotte de 78 dp, sans traverser la zone libre.
        private const val JUMP_HEIGHT_DP = 18f
        // Délai après la fin d'un saut avant le prochain saut de
        // navigation, pour ne pas enchaîner en boucle.
        private const val NAV_JUMP_COOLDOWN_MS = 350L
        // Les 8 directions (dx, dy), allouées une seule fois.
        private val DIRS = intArrayOf(
            1, 0, 1, 1, 0, 1, -1, 1,
            -1, 0, -1, -1, 0, -1, 1, -1
        )
    }
}
