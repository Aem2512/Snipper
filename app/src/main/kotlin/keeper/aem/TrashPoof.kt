package keeper.aem

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.media.AudioAttributes
import android.media.SoundPool
import android.view.View
import android.view.WindowManager
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The comic puff of smoke where snips were thrown in the bin: a few small clouds in three styles
 * (a puffy one with its flat side to the snip and curls outward, a slim one with swirls all
 * around, a round one made of curls), white with bold black outlines, a grey shade and a fading
 * halftone dot grid. Each unfolds out of nothing like folded paper (top flap, then side flap,
 * showing its grey back while it turns), hangs, then shrinks away; black action lines burst out
 * first. Drawn at 24 frames a second, about a second long. The amount and spread of the smoke
 * follow the snips' size and place on screen.
 */
internal class TrashPoof(private val svc: KeeperService) {

    private class Puff(
        val x: Float, val y: Float, val r: Float, val angle: Float, val delay: Int,
        val drift: Float, val style: Int, val bumps: FloatArray, val spin: Float,
    )

    private class Line(val angle: Float, val from: Float, val len: Float)

    companion object {
        private const val FRAME_MS = 42L
        private const val FRAMES = 24

        private var pool: SoundPool? = null
        private var soundId = 0
        private var loaded = false

        /** Plays the bin sound (assets/trash.ogg) when the app has one. */
        fun sound(c: Context) {
            if (!Prefs.on(c, Prefs.ANIM)) return
            val p = pool
            if (p != null) {
                if (loaded) p.play(soundId, 1f, 1f, 1, 0, 1f)
                return
            }
            val fd = try {
                c.assets.openFd("trash.ogg")
            } catch (_: Exception) {
                return
            }
            val sp = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            ).build()
            pool = sp
            sp.setOnLoadCompleteListener { s, id, status ->
                if (status == 0) {
                    loaded = true
                    s.play(id, 1f, 1f, 1, 0, 1f)
                }
            }
            soundId = sp.load(fd, 1)
            fd.close()
        }
    }

    /** Puffs smoke over [rects] (screen coordinates). Returns how long it lasts, in ms. */
    fun play(rects: List<RectF>): Long {
        val u = RectF(rects[0])
        rects.forEach { u.union(it) }
        val scr = svc.screenSize()
        val size = sqrt(u.width() * u.height())
        val base = (size * 0.16f).coerceIn(svc.dp(17f), svc.dp(46f))
        val reach = base * 2.8f
        val win = RectF(u)
        win.inset(-reach, -reach)
        win.intersect(0f, 0f, scr.x.toFloat(), scr.y.toFloat())
        if (win.width() < 2f || win.height() < 2f) return 0L

        // A few around the snips' outline and one over the middle, more for bigger snips; puffs
        // that would leave the screen are pulled back in, so smoke near an edge piles up inside.
        val perimeter = 2 * (u.width() + u.height())
        val n = (perimeter / (base * 2.9f)).roundToInt().coerceIn(4, 9)
        val rnd = java.util.Random()
        val firstStyle = rnd.nextInt(3)
        val puffs = ArrayList<Puff>()
        val cx = u.centerX()
        val cy = u.centerY()
        for (i in 0..n) {
            val px: Float
            val py: Float
            if (i < n) {
                var d = (i + 0.2f + rnd.nextFloat() * 0.6f) / n * perimeter
                val w = u.width()
                val h = u.height()
                val pt = when {
                    d < w -> floatArrayOf(u.left + d, u.top)
                    d < w + h -> { d -= w; floatArrayOf(u.right, u.top + d) }
                    d < 2 * w + h -> { d -= w + h; floatArrayOf(u.right - d, u.bottom) }
                    else -> { d -= 2 * w + h; floatArrayOf(u.left, u.bottom - d) }
                }
                px = pt[0]
                py = pt[1]
            } else {
                px = cx
                py = cy
            }
            val style = (firstStyle + i) % 3
            val r = base * (0.7f + rnd.nextFloat() * 0.4f) * (if (i == n) 1.2f else 1f) * (if (style == 1) 0.85f else 1f)
            val x = px.coerceIn(r * 1.5f, scr.x - r * 1.5f)
            val y = py.coerceIn(r * 1.5f, scr.y - r * 1.5f)
            // The flat side faces the snips' middle; the curls point away (up for the middle one).
            val ang = if (i == n) -90f else Math.toDegrees(atan2((y - cy).toDouble(), (x - cx).toDouble())).toFloat()
            val bumps = FloatArray(3 + rnd.nextInt(2)) { 0.42f + rnd.nextFloat() * 0.22f }
            puffs += Puff(x - win.left, y - win.top, r, ang + 90f, rnd.nextInt(4), base * (0.06f + rnd.nextFloat() * 0.07f),
                style, bumps, rnd.nextFloat() * 360f)
        }
        val lines = List(9) { i ->
            Line((i * 40f + rnd.nextFloat() * 20f), hypot(u.width(), u.height()) / 2f + base * 0.4f, base * (0.7f + rnd.nextFloat() * 0.5f))
        }
        val view = PoofView(puffs, lines, cx - win.left, cy - win.top)
        val lp = overlayParams(win.width().roundToInt(), win.height().roundToInt()).apply {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            x = win.left.roundToInt()
            y = win.top.roundToInt()
        }
        try {
            svc.wm.addView(view, lp)
        } catch (_: Exception) {
            return 0L
        }
        view.tick()
        return FRAMES * FRAME_MS
    }

    @SuppressLint("ViewConstructor")
    private inner class PoofView(
        private val puffs: List<Puff>, private val lines: List<Line>, private val cx: Float, private val cy: Float,
    ) : View(svc) {
        private var frame = 0
        private val outline = svc.dp(3f)
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD9DCE1.toInt() }
        private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF111111.toInt() }
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF111111.toInt()
            style = Paint.Style.STROKE
            strokeWidth = outline
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        private val path = Path()
        private val swirls = Path()
        private val inner = Path()
        private val tmp = Path()
        private var shapeTop = 0f
        private var foldY = 0f
        private var start = 0L

        fun tick() {
            if (start == 0L) start = android.os.SystemClock.uptimeMillis()
            invalidate()
            if (frame++ < FRAMES) {
                // Steady 24 fps from the start time, so a late frame doesn't slow the whole puff.
                val next = start + frame * FRAME_MS
                postDelayed({ tick() }, max(1L, next - android.os.SystemClock.uptimeMillis()))
            } else {
                svc.wm.removeQuietly(this)
            }
        }

        /** Overall size per frame of a puff's own life: pops up with a little overshoot, hangs, shrinks away. */
        private fun popFor(f: Int): Float? = when (f) {
            0 -> 0.62f
            1 -> 0.84f
            2 -> 1.0f
            3 -> 1.08f
            4 -> 1.05f
            5, 6, 7, 8, 9, 10 -> 1f
            11 -> 0.97f
            12 -> 0.92f
            13 -> 0.84f
            14 -> 0.72f
            15 -> 0.56f
            16 -> 0.38f
            17 -> 0.2f
            else -> null
        }

        /** How far each flap has unfolded (0 folded flat on the cloud, 1 open): the top first, then the side. */
        private fun vOpen(f: Int) = when (f) { 0 -> 0f; 1 -> 0.3f; 2 -> 0.68f; else -> 1f }
        private fun hOpen(f: Int) = when (f) { 0, 1 -> 0f; 2 -> 0.22f; 3 -> 0.58f; 4 -> 0.88f; else -> 1f }

        private fun spiral(into: Path, x: Float, y: Float, r0: Float, a0: Float, turns: Float, cw: Boolean) {
            val steps = (turns * 18).roundToInt().coerceAtLeast(6)
            for (i in 0..steps) {
                val t = i.toFloat() / steps
                val a = Math.toRadians((a0 + (if (cw) 1f else -1f) * 360f * turns * t).toDouble())
                val rr = r0 * (1f - 0.78f * t)
                val px = x + rr * cos(a).toFloat()
                val py = y + rr * sin(a).toFloat()
                if (i == 0) into.moveTo(px, py) else into.lineTo(px, py)
            }
        }

        private fun circle(x: Float, y: Float, r: Float) {
            tmp.reset()
            tmp.addCircle(x, y, r, Path.Direction.CW)
            path.op(tmp, Path.Op.UNION)
        }

        /** One small cloud in its own space: flat side on y = 0 (puff and slim), curls above. */
        private fun cloud(p: Puff) {
            path.reset()
            swirls.reset()
            inner.reset()
            val r = p.r
            when (p.style) {
                0 -> {
                    // Puffy: flat base towards the snip, curls on top and down the sides.
                    path.addRoundRect(RectF(-r, -r * 0.55f, r, 0f), r * 0.18f, r * 0.18f, Path.Direction.CW)
                    val k = p.bumps.size
                    for (i in 0 until k) {
                        val t = if (k == 1) 0.5f else i.toFloat() / (k - 1)
                        val bx = -r * 0.62f + t * r * 1.24f
                        val edge = i == 0 || i == k - 1
                        val br = r * p.bumps[i] * (if (edge) 0.85f else 1.15f)
                        val by = -r * 0.55f - br * 0.35f + (if (edge) br * 0.45f else 0f)
                        circle(bx, by, br)
                    }
                    shapeTop = -r * 1.35f
                    foldY = -r * 0.6f
                }
                1 -> {
                    // Slim: a long low cloud, swirls curling off both ends and over the top.
                    path.addRoundRect(RectF(-r * 1.25f, -r * 0.6f, r * 1.25f, 0f), r * 0.3f, r * 0.3f, Path.Direction.CW)
                    circle(-r * 0.45f, -r * 0.6f, r * 0.3f)
                    circle(r * 0.2f, -r * 0.66f, r * 0.34f)
                    circle(r * 0.78f, -r * 0.56f, r * 0.24f)
                    spiral(swirls, -r * 1.42f, -r * 0.42f, r * 0.34f, 20f, 1.25f, false)
                    spiral(swirls, r * 1.42f, -r * 0.42f, r * 0.34f, 160f, 1.25f, true)
                    spiral(swirls, -r * 0.15f, -r * 1.12f, r * 0.24f, 90f, 1.1f, true)
                    spiral(swirls, r * 0.85f, -r * 1.0f, r * 0.2f, 90f, 1.1f, false)
                    spiral(swirls, -r * 0.85f, r * 0.12f, r * 0.18f, -90f, 1.0f, true)
                    shapeTop = -r * 1.0f
                    foldY = -r * 0.32f
                }
                else -> {
                    // Round: made of curls all the way round, each with its own little swirl.
                    val c0 = -r * 0.62f
                    circle(0f, c0, r * 0.6f)
                    val k = 7
                    for (i in 0 until k) {
                        val a = Math.toRadians((p.spin + i * 360f / k).toDouble())
                        val bx = cos(a).toFloat() * r * 0.62f
                        val by = c0 + sin(a).toFloat() * r * 0.62f
                        circle(bx, by, r * 0.34f)
                        spiral(inner, bx, by, r * 0.2f, p.spin + i * 360f / k + 180f, 0.95f, true)
                    }
                    shapeTop = c0 - r * 1.0f
                    foldY = c0
                }
            }
        }

        private val big = 4000f

        /** The cloud's body: white (or the grey back of the paper), shade, halftone, outline, swirls. */
        private fun body(c: Canvas, p: Puff, backSide: Boolean, inkW: Float) {
            if (backSide) {
                c.drawPath(path, back)
            } else {
                c.drawPath(path, fill)
                // Grey shade fading in from the flat side over half of the cloud.
                shade.shader = LinearGradient(0f, 0f, 0f, shapeTop * 0.55f, 0xFFB9BEC6.toInt(), 0x00B9BEC6, Shader.TileMode.CLAMP)
                c.drawPath(path, shade)
                // Halftone: a grid of black dots, big at the base and fading out halfway up.
                c.save()
                c.clipPath(path)
                val step = max(svc.dp(4.5f), p.r * 0.2f)
                var yy = 0f
                var row = 0
                while (yy > shapeTop * 0.6f) {
                    val k = 1f - yy / (shapeTop * 0.6f)
                    val dr = step * 0.3f * k
                    if (dr > 0.35f) {
                        var xx = -p.r * 1.3f + (if (row % 2 == 0) 0f else step / 2f)
                        while (xx < p.r * 1.3f) {
                            c.drawCircle(xx, yy - step * 0.3f, dr, dot)
                            xx += step
                        }
                    }
                    yy -= step * 0.86f
                    row++
                }
                c.restore()
                ink.strokeWidth = inkW * 0.7f
                c.drawPath(inner, ink)
            }
            ink.strokeWidth = inkW
            c.drawPath(path, ink)
            c.drawPath(swirls, ink)
        }

        override fun onDraw(c: Canvas) {
            val f = frame - 1
            // Action lines: burst out over the first frames, racing outward and shortening.
            if (f in 0..5) {
                val grow = 1f + f * 0.22f
                val len = 1f - f * 0.15f
                for (l in lines) {
                    val a = Math.toRadians(l.angle.toDouble())
                    val ca = cos(a).toFloat()
                    val sa = sin(a).toFloat()
                    val d0 = l.from * grow
                    val d1 = d0 + l.len * len
                    ink.strokeWidth = outline * (1.1f - f * 0.14f)
                    c.drawLine(cx + ca * d0, cy + sa * d0, cx + ca * d1, cy + sa * d1, ink)
                }
            }
            for (p in puffs) {
                val local = f - p.delay
                if (local < 0) continue
                val s = popFor(local) ?: continue
                cloud(p)
                c.save()
                // Drifts outward, a step per frame.
                val a = Math.toRadians((p.angle - 90f).toDouble())
                val off = p.drift * min(local, 14)
                c.translate(p.x + cos(a).toFloat() * off, p.y + sin(a).toFloat() * off)
                c.rotate(p.angle)
                c.scale(s, s)
                val inkW = outline / max(0.2f, s)
                // Paper unfolding: the cloud is cut into four along its folds; the top flap turns
                // up around the middle line, the right flap turns out around the centre line.
                val vs = cos(Math.PI * (1f - vOpen(local))).toFloat()
                val hs = cos(Math.PI * (1f - hOpen(local))).toFloat()
                if (vs >= 0.999f && hs >= 0.999f) {
                    body(c, p, false, inkW)
                } else {
                    // Flat parts first, the turning flaps over them.
                    val quads = listOf(0 to 0, 1 to 1, 1 to 0, 0 to 1).sortedBy { (qx, qy) ->
                        val flips = (if (qx == 1 && hs < 0f) 1 else 0) + (if (qy == 1 && vs < 0f) 1 else 0)
                        if (flips == 1) 2 else flips / 2
                    }
                    for ((qx, qy) in quads) {
                        c.save()
                        if (qx == 1) c.scale(if (kotlin.math.abs(hs) < 0.04f) 0.04f else hs, 1f, 0f, 0f)
                        if (qy == 1) c.scale(1f, if (kotlin.math.abs(vs) < 0.04f) 0.04f else vs, 0f, foldY)
                        c.clipRect(if (qx == 1) 0f else -big, if (qy == 1) -big else foldY, if (qx == 1) big else 0f, if (qy == 1) foldY else big)
                        val flipped = (qx == 1 && hs < 0f) != (qy == 1 && vs < 0f)
                        body(c, p, flipped, inkW)
                        c.restore()
                    }
                    // The creases.
                    ink.strokeWidth = inkW * 0.55f
                    if (hs < 0.999f) c.drawLine(0f, shapeTop * 0.9f, 0f, -shapeTop * 0.05f, ink)
                    if (vs < 0.999f) c.drawLine(-p.r * 1.1f, foldY, p.r * 1.1f, foldY, ink)
                }
                c.restore()
            }
            ink.strokeWidth = outline
        }
    }
}
