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
 * The comic puff of smoke where snips were thrown in the bin: small white clouds with bold black
 * outlines, a grey shade and a fading halftone dot grid over half of each, their flat side facing
 * the snip and their curls outwards. They unfold out of nothing like folded paper, hang a moment,
 * then shrink away; a few black action lines burst out first. Drawn at 12 frames a second, like a
 * cartoon. The amount and spread of smoke follow the snips' size and place on screen.
 */
internal class TrashPoof(private val svc: KeeperService) {

    private class Puff(
        val x: Float, val y: Float, val r: Float, val angle: Float, val delay: Int,
        val drift: Float, val bumps: FloatArray,
    )

    private class Line(val angle: Float, val from: Float, val len: Float)

    companion object {
        private const val FRAME_MS = 83L
        private const val FRAMES = 12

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
        val base = (size * 0.15f).coerceIn(svc.dp(15f), svc.dp(44f))
        val reach = base * 2.6f
        val win = RectF(u)
        win.inset(-reach, -reach)
        win.intersect(0f, 0f, scr.x.toFloat(), scr.y.toFloat())
        if (win.width() < 2f || win.height() < 2f) return 0L

        // Around the snips' outline (and a couple over the middle), more for bigger snips; puffs
        // that would leave the screen are pulled back in, so smoke near an edge piles up inside.
        val perimeter = 2 * (u.width() + u.height())
        val n = (perimeter / (base * 1.9f)).roundToInt().coerceIn(6, 16)
        val rnd = java.util.Random()
        val puffs = ArrayList<Puff>()
        val cx = u.centerX()
        val cy = u.centerY()
        for (i in 0 until n + 2) {
            val px: Float
            val py: Float
            if (i < n) {
                var d = (i + rnd.nextFloat() * 0.6f) / n * perimeter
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
                px = cx + (rnd.nextFloat() - 0.5f) * u.width() * 0.4f
                py = cy + (rnd.nextFloat() - 0.5f) * u.height() * 0.4f
            }
            val r = base * (0.62f + rnd.nextFloat() * 0.5f) * (if (i >= n) 1.15f else 1f)
            val x = px.coerceIn(r * 1.3f, scr.x - r * 1.3f)
            val y = py.coerceIn(r * 1.3f, scr.y - r * 1.3f)
            // The cloud's flat side faces the snips' middle; its curls point away (upwards for the
            // ones over the middle).
            val ang = if (i >= n) -90f else Math.toDegrees(atan2((y - cy).toDouble(), (x - cx).toDouble())).toFloat()
            val bumps = FloatArray(3 + rnd.nextInt(2)) { 0.42f + rnd.nextFloat() * 0.22f }
            puffs += Puff(x - win.left, y - win.top, r, ang + 90f, rnd.nextInt(3), base * (0.12f + rnd.nextFloat() * 0.14f), bumps)
        }
        val lines = List(10) { i ->
            Line((i * 36f + rnd.nextFloat() * 18f), hypot(u.width(), u.height()) / 2f + base * 0.4f, base * (0.7f + rnd.nextFloat() * 0.5f))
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
        private val tmp = Path()

        fun tick() {
            invalidate()
            if (++frame <= FRAMES) postDelayed({ tick() }, FRAME_MS)
            else svc.wm.removeQuietly(this)
        }

        /** Unfold like paper (width first, then height, a little overshoot), hold, then shrink away. */
        private fun scaleFor(f: Int): Pair<Float, Float>? = when (f) {
            0 -> 0.55f to 0.14f
            1 -> 0.95f to 0.6f
            2 -> 1.1f to 1.12f
            3, 4, 5 -> 1f to 1f
            6 -> 0.96f to 0.96f
            7 -> 0.82f to 0.82f
            8 -> 0.6f to 0.6f
            9 -> 0.34f to 0.34f
            else -> null
        }

        /** One small cloud in its own space: flat base on y = 0, curls rising above it. */
        private fun cloud(p: Puff) {
            path.reset()
            val r = p.r
            path.addRoundRect(RectF(-r, -r * 0.55f, r, 0f), r * 0.18f, r * 0.18f, Path.Direction.CW)
            val k = p.bumps.size
            for (i in 0 until k) {
                val t = if (k == 1) 0.5f else i.toFloat() / (k - 1)
                val bx = -r * 0.62f + t * r * 1.24f
                val br = r * p.bumps[i] * (if (i == 0 || i == k - 1) 0.85f else 1.15f)
                // The middle curls sit higher, the outer ones drop down the sides.
                val by = -r * 0.55f - br * 0.35f + (if (i == 0 || i == k - 1) br * 0.45f else 0f)
                tmp.reset()
                tmp.addCircle(bx, by, br, Path.Direction.CW)
                path.op(tmp, Path.Op.UNION)
            }
        }

        override fun onDraw(c: Canvas) {
            val f = frame - 1
            // Action lines: burst out over the first frames, racing outward and shortening.
            if (f in 0..3) {
                val grow = 1f + f * 0.35f
                val len = 1f - f * 0.22f
                for (l in lines) {
                    val a = Math.toRadians(l.angle.toDouble())
                    val ca = cos(a).toFloat()
                    val sa = sin(a).toFloat()
                    val d0 = l.from * grow
                    val d1 = d0 + l.len * len
                    ink.strokeWidth = outline * (1.1f - f * 0.2f)
                    c.drawLine(cx + ca * d0, cy + sa * d0, cx + ca * d1, cy + sa * d1, ink)
                }
                ink.strokeWidth = outline
            }
            for (p in puffs) {
                val local = f - p.delay
                if (local < 0) continue
                val (sx, sy) = scaleFor(local) ?: continue
                cloud(p)
                c.save()
                // Drifts outward, a step per frame.
                val a = Math.toRadians((p.angle - 90f).toDouble())
                val off = p.drift * min(local, 7)
                c.translate(p.x + cos(a).toFloat() * off, p.y + sin(a).toFloat() * off)
                c.rotate(p.angle)
                c.scale(sx, sy)
                c.drawPath(path, fill)
                // Grey shade fading in from the flat side over half of the cloud.
                val top = -p.r * 1.3f
                shade.shader = LinearGradient(0f, 0f, 0f, top * 0.55f, 0xFFB9BEC6.toInt(), 0x00B9BEC6, Shader.TileMode.CLAMP)
                c.drawPath(path, shade)
                // Halftone: a grid of black dots, big at the base and fading out halfway up.
                c.save()
                c.clipPath(path)
                val step = max(svc.dp(4.5f), p.r * 0.2f)
                var yy = 0f
                var row = 0
                while (yy > top * 0.6f) {
                    val k = 1f - yy / (top * 0.6f)
                    val dr = step * 0.3f * k
                    if (dr > 0.35f) {
                        var xx = -p.r + (if (row % 2 == 0) 0f else step / 2f)
                        while (xx < p.r) {
                            c.drawCircle(xx, yy - step * 0.3f, dr, dot)
                            xx += step
                        }
                    }
                    yy -= step * 0.86f
                    row++
                }
                c.restore()
                // Bold outline, kept the same thickness however big the puff is drawn.
                ink.strokeWidth = outline / max(0.2f, (sx + sy) / 2f)
                c.drawPath(path, ink)
                ink.strokeWidth = outline
                c.restore()
            }
        }
    }
}
