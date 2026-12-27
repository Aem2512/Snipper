package keeper.aem

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A snip going into the Save bubble, on the stage. It first lifts off above the bubble at an easy
 * size, then goes in one of six ways, and the bubble ends as a green check. [ms] is the time since
 * the drop; the drawing follows from it alone.
 */
internal class SaveFx(
    private val svc: KeeperService, private val pin: Pin, private val from: RectF,
    private val bx: Float, private val by: Float, private val br: Float, private val style: Int,
) : PinFx {
    override var ms = 0f
    private val u = svc.dp(1f)
    /** Moving and folding each have a speed of their own (Settings). */
    private val move = Prefs.speed(svc, Prefs.SPEED_MOVE)
    private val times = FoldTimes(move, Prefs.speed(svc, Prefs.SPEED_FOLD))
    private val lift = LIFT / move
    private val fly = when (style) {
        HUG -> 760f / move
        POCKET -> 780f / move
        DROP -> 680f / move
        ROLL -> 640f / move
        FOLD -> times.lands
        else -> 900f / move
    }
    /** When it is in, and when all is over. */
    private val landsAt = lift + fly
    override val beats = listOf(landsAt)
    override val total = landsAt + CHECK

    private val k0 = min(1f, min(150f * u / from.width(), 120f * u / from.height()))
    private val w0 = from.width() * k0
    private val h0 = from.height() * k0
    /** Where it hangs above the bubble before it goes in. */
    private val sx = bx
    private val sy = by - br - 20f * u - h0 / 2f
    private val rad = min(pin.corner, min(w0, h0) / 2f)

    private val green = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GREEN }
    private val paper = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val box = RectF()

    private fun seg(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun io(t: Float) = DeckMath.smooth(t)
    private fun out(t: Float) = 1f - (1f - t.coerceIn(0f, 1f)).pow(3)
    private fun into(t: Float) = t.coerceIn(0f, 1f).pow(2.2f)

    override fun draw(c: Canvas) {
        val end = seg(ms, total - 170f, total)
        if (end > 0f) c.saveLayerAlpha(bx - 80f * u, by - 80f * u, bx + 80f * u, by + 80f * u, ((1f - end) * 255).roundToInt())
        if (ms < lift) {
            bubble(c, 0f, 1f)
            val e = out(ms / lift)
            val w = mix(from.width(), w0, e)
            val h = mix(from.height(), h0, e)
            val x = mix(from.centerX(), sx, e)
            val y = mix(from.centerY(), sy, e)
            box.set(x - w / 2f, y - h / 2f, x + w / 2f, y + h / 2f)
            // A stack closes up into its front snip first.
            pin.deck?.paintBehind(c, box, 1f - seg(ms, 0f, lift * 0.7f))
            pic(c, x, y, w, h, mix(pin.corner, rad, e), mix(pin.state.alpha, 1f, e))
        } else {
            val t = seg(ms, lift, landsAt)
            val k = max(0f, ms - landsAt) / 1000f
            when (style) {
                HUG -> hug(c, t, k)
                POCKET -> pocket(c, t, k)
                DROP -> droplet(c, t, k)
                ROLL -> roll(c, t, k)
                FOLD -> fold(c, t, k)
                else -> dots(c, t, k)
            }
        }
        if (end > 0f) c.restore()
    }

    // ---- parts ----

    private fun pic(c: Canvas, x: Float, y: Float, w: Float, h: Float, r: Float, a: Float = 1f) {
        if (a <= 0f || w < 1f || h < 1f) return
        pin.picture(c, RectF(x - w / 2f, y - h / 2f, x + w / 2f, y + h / 2f), r, a)
    }

    private fun round(c: Canvas, x: Float, y: Float, w: Float, h: Float, r: Float, p: Paint) {
        c.drawRoundRect(x - w / 2f, y - h / 2f, x + w / 2f, y + h / 2f, min(r, min(w, h) / 2f), min(r, min(w, h) / 2f), p)
    }

    /** A small bounce that dies out. */
    private fun pop(k: Float) = if (k <= 0f) 1f else 1f + 0.15f * exp(-6f * k) * sin(k * 14f)

    /** The bubble with its arrow, or ([ok] 0 to 1) the check being drawn. */
    private fun bubble(c: Canvas, ok: Float, s: Float) {
        c.drawCircle(bx, by, br * s, green)
        icon(c, ok, s, 1f)
    }

    private fun icon(c: Canvas, ok: Float, s: Float, a: Float) {
        if (a <= 0f) return
        val z = br / 24f * s
        mark.strokeWidth = 2.5f * z
        mark.alpha = (a * 255).roundToInt()
        path.reset()
        fun at(x: Float, y: Float, first: Boolean) = if (first) path.moveTo(bx + x * z, by + y * z) else path.lineTo(bx + x * z, by + y * z)
        if (ok > 0f) {
            val d = ok * 2f
            at(-7.5f, 0.5f, true)
            at(mix(-7.5f, -2f, min(d, 1f)), mix(0.5f, 6f, min(d, 1f)), false)
            if (d > 1f) at(mix(-2f, 8.5f, d - 1f), mix(6f, -6f, d - 1f), false)
        } else {
            at(0f, -8f, true); at(0f, 4f, false)
            at(-5f, -1f, true); at(0f, 4f, false); at(5f, -1f, false)
            at(-7f, 9f, true); at(7f, 9f, false)
        }
        c.drawPath(path, mark)
    }

    // ---- 1: the bubble grows up round the snip, holds it, and shrinks back with it ----

    private fun hug(c: Canvas, t: Float, k: Float) {
        if (t >= 1f) {
            bubble(c, seg(k, 0f, 0.26f), pop(k))
            return
        }
        val up = out(seg(t, 0f, 0.44f))
        val down = io(seg(t, 0.44f, 1f))
        val m = up * (1f - down)
        val y = mix(mix(by, sy, up), by, down)
        round(c, bx, y, mix(2 * br, w0 + 16f * u, m), mix(2 * br, h0 + 16f * u, m), mix(br, rad + 8f * u, m), green)
        if (t < 0.12f) icon(c, 0f, 1f, 1f - t / 0.12f)
        val q = if (t < 0.44f) 0f else down
        pic(c, sx, if (t < 0.44f) sy else y, mix(w0, 2 * br - 9f * u, q), mix(h0, 2 * br - 9f * u, q), mix(rad, br, q), 1f - seg(t, 0.86f, 1f))
    }

    // ---- 2: the bubble opens a slot, the snip slides in behind its lip ----

    private fun pocket(c: Canvas, t: Float, k: Float) {
        val open = io(seg(t, 0f, 0.26f)) * (1f - io(seg(t, 0.8f, 1f)))
        val sh = io(seg(t, 0.04f, 0.34f))
        val pw = mix(w0, min(w0, 104f * u), sh)
        val ph = pw * h0 / w0
        val lip = by - br + 8f * u
        val y = mix(mix(sy, lip - ph / 2f - 6f * u, sh), lip + ph / 2f + 4f * u, into(seg(t, 0.3f, 0.8f)))
        if (t < 0.82f) {
            c.save()
            c.clipRect(0f, 0f, c.width.toFloat(), lip)
            pic(c, sx, y, pw, ph, rad)
            c.restore()
        }
        val s = if (t >= 1f) pop(k) else 1f
        round(c, bx, by, mix(2 * br, min(w0, 104f * u) + 34f * u, open) * s, 2 * br * s, br, green)
        if (open > 0.04f) {
            shade.alpha = (90 * open).roundToInt()
            round(c, bx, lip, (min(w0, 104f * u) + 10f * u) * open, 3f * u, 1.5f * u, shade)
        }
        icon(c, if (t >= 1f) seg(k, 0f, 0.26f) else 0f, s, 1f)
    }

    // ---- 3: it rounds into a drop, falls in, and the bubble rings ----

    private fun droplet(c: Canvas, t: Float, k: Float) {
        if (t >= 1f && k < 0.42f) {
            val q = k / 0.42f
            mark.color = GREEN
            mark.alpha = ((1f - q) * 255).roundToInt()
            mark.strokeWidth = 3f * u * (1f - q)
            c.drawCircle(bx, by, br + 40f * u * out(q), mark)
            mark.color = Color.WHITE
        }
        bubble(c, if (t >= 1f) seg(k, 0.05f, 0.3f) else 0f, if (t >= 1f) pop(k) else 1f)
        if (t >= 1f) return
        val a = io(seg(t, 0f, 0.52f))
        val d = into(seg(t, 0.44f, 1f))
        val size = br * 1.3f
        val long = sin(d * PI.toFloat())
        pic(c, sx, mix(mix(sy, sy - 10f * u, a), by, d), mix(w0, size, a) * (1f - 0.12f * long), mix(h0, size, a) * (1f + 0.2f * long), mix(rad, size / 2f, a))
    }

    // ---- 4: it curves down into the bubble, is its picture for a moment, then the check ----

    private fun roll(c: Canvas, t: Float, k: Float) {
        if (t < 1f) {
            bubble(c, 0f, 1f)
            val e = io(t)
            val turn = sin(e * PI.toFloat())
            val shut = seg(t, 0.74f, 1f)
            c.save()
            if (shut > 0f) {
                path.reset()
                path.addCircle(bx, by, mix(max(w0, h0) * 1.2f, br, out(shut)), Path.Direction.CW)
                c.clipPath(path)
            }
            c.rotate(12f * turn, sx + 46f * u * turn, mix(sy, by, e))
            pic(c, sx + 46f * u * turn, mix(sy, by, e), mix(w0, 2 * br, e), mix(h0, 2 * br, e), mix(rad, 4f * u, e))
            c.restore()
            return
        }
        val s = pop(k)
        val seen = 1f - seg(k, 0.2f, 0.3f)
        bubble(c, seg(k, 0.24f, 0.46f), s)
        if (seen > 0f) pic(c, bx, by, 2 * br * s, 2 * br * s, br * s, seen)
    }

    // ---- 5: folded in half twice like paper; the second fold happens on the way down ----

    private val under = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF9A9A9A.toInt() }

    /** Darkness from [a0] at (x0, y0) to [a1] at (x1, y1), over the current clip's part of the sheet. */
    private fun dark(x0: Float, y0: Float, x1: Float, y1: Float, a0: Float, a1: Float) {
        paper.shader = LinearGradient(x0, y0, x1, y1, (a0 * 255).roundToInt() shl 24, (a1 * 255).roundToInt() shl 24, Shader.TileMode.CLAMP)
    }

    private fun fold(c: Canvas, t: Float, k: Float) {
        bubble(c, if (t >= 1f) seg(k, 0f, 0.26f) else 0f, if (t >= 1f) pop(k) else 1f)
        if (t >= 1f) return
        val at = ms - lift
        val a = io(at / times.first)
        val b = io((at - times.first) / times.second)
        val d = into((at - times.start) / times.fall)
        val hw = w0 / 2f
        val hh = h0 / 2f
        val z = mix(1f, min(1f, 1.05f * br / max(hw, hh)), d)
        val f = cos(a * PI.toFloat())
        val g = cos(b * PI.toFloat())
        c.save()
        c.translate(sx, mix(sy, by, d))
        c.rotate(24f * d)
        c.scale(z, z)
        c.translate(hw / 2f * a, hh / 2f * b)
        // The whole sheet's shadow on the screen, a little deeper with every fold.
        val right = max(0f, f) * hw
        val low = max(0f, g) * hh
        under.setShadowLayer((13f + 7f * max(a, b)) * u, 0f, (5f + 4f * b) * u, 0x6B000000)
        c.drawRoundRect(-hw, -hh, right, low, rad, rad, under)
        half(c, true, f, hw, hh)
        if (b > 0f) {
            // The lower half's shadow runs up over the upper one as it comes over.
            dark(0f, 0f, 0f, -hh * (0.3f + 0.35f * (1f - g)), 0.5f * turn(g) + 0.12f, 0f)
            c.drawRoundRect(-hw, -hh, right, 0f, rad, rad, paper)
        }
        c.save()
        c.scale(1f, if (abs(g) < 0.03f) 0.03f else g)
        if (g > 0f) {
            half(c, false, f, hw, hh)
            // Darker the more it turns away.
            dark(0f, 0f, 0f, hh, 0.5f * (1f - g), 0.22f * (1f - g))
            c.save()
            c.clipRect(-hw, 0f, right, hh)
            c.drawRoundRect(-hw, -hh, right, hh, rad, rad, paper)
            c.restore()
        } else {
            back(c, 0f, 0f, 0f, hh, g) { c.drawRoundRect(-hw, 0f, 0f, hh, rad, rad, paper) }
        }
        c.restore()
        paper.shader = null
        c.restore()
    }

    /** How far a flap stands up: 0 lying flat either way, 1 upright. */
    private fun turn(f: Float) = kotlin.math.sqrt(max(0f, 1f - f * f))

    /** The paper's grey back, darkest at the crease, and darker while it stands up ([f] 0 upright, -1 flat). */
    private fun back(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, f: Float, shape: () -> Unit) {
        paper.shader = LinearGradient(x0, y0, x1, y1, 0xFFB4B9C3.toInt(), 0xFFECEEF1.toInt(), Shader.TileMode.CLAMP)
        shape()
        dark(x0, y0, x1, y1, 0.3f * (1f + f), 0.3f * (1f + f))
        shape()
    }

    /**
     * The upper or lower half of the sheet, with its right side turned over by [f] (1 flat, -1
     * over): that side darkens as it turns, and its shadow runs over the left side before it lies
     * on it. Its back lets the picture shine through a little.
     */
    private fun half(c: Canvas, upper: Boolean, f: Float, hw: Float, hh: Float) {
        val t = if (upper) -hh else 0f
        val b = if (upper) 0f else hh
        c.save()
        c.clipRect(-hw, t, 0f, b)
        pic(c, 0f, 0f, 2 * hw, 2 * hh, rad)
        if (f < 1f) {
            dark(0f, 0f, -hw * (0.3f + 0.35f * (1f - f)), 0f, 0.5f * turn(f) + 0.12f, 0f)
            c.drawRoundRect(-hw, -hh, hw, hh, rad, rad, paper)
        }
        c.restore()
        c.save()
        c.scale(if (abs(f) < 0.03f) 0.03f else f, 1f)
        c.clipRect(0f, t, hw, b)
        if (f > 0f) {
            pic(c, 0f, 0f, 2 * hw, 2 * hh, rad)
            dark(0f, 0f, hw, 0f, 0.5f * (1f - f), 0.22f * (1f - f))
            c.drawRoundRect(-hw, -hh, hw, hh, rad, rad, paper)
        } else {
            back(c, 0f, 0f, hw, 0f, f) { c.drawRoundRect(-hw, -hh, hw, hh, rad, rad, paper) }
            pic(c, 0f, 0f, 2 * hw, 2 * hh, rad, 0.13f)
        }
        c.restore()
        paper.shader = null
    }

    // ---- 6: it falls apart into dots that stream in ----

    private val nx = 14
    private val ny = (nx * h0 / w0).roundToInt().coerceIn(5, 18)
    private val tint by lazy {
        val px = IntArray(nx * ny)
        val m = pin.mini()
        if (m != null) {
            val s = Bitmap.createScaledBitmap(m, nx, ny, true)
            s.getPixels(px, 0, nx, 0, 0, nx, ny)
        }
        px
    }

    private fun dots(c: Canvas, t: Float, k: Float) {
        bubble(c, if (t >= 1f) seg(k, 0f, 0.26f) else 0f, if (t >= 1f) pop(k) else 1f + 0.08f * seg(t, 0.4f, 1f))
        if (t >= 1f) return
        val q = seg(t, 0f, 0.2f)
        if (q < 1f) pic(c, sx, sy, w0, h0, rad, 1f - q)
        val size = min(w0 / nx, h0 / ny) * 0.46f
        for (j in 0 until ny) for (i in 0 until nx) {
            val late = 0.1f + (1f - (j + 0.5f) / ny) * 0.32f + 0.04f * sin(i * 1.7f)
            val e = into(seg(t, late, late + 0.52f))
            if (e >= 1f) continue
            val x = mix(sx + ((i + 0.5f) / nx - 0.5f) * w0, bx, io(e)) + sin(e * 6f + j) * 18f * u * e * (1f - e)
            val y = mix(sy + ((j + 0.5f) / ny - 0.5f) * h0, by, e)
            paper.color = tint[j * nx + i] or (0xFF shl 24)
            paper.alpha = (255 * q).roundToInt()
            c.drawCircle(x, y, size * (1f - 0.5f * e), paper)
        }
        paper.alpha = 255
    }

    companion object {
        const val SHUFFLE = 0
        const val HUG = 1
        const val POCKET = 2
        const val DROP = 3
        const val ROLL = 4
        const val FOLD = 5
        const val DOTS = 6
        const val GREEN = 0xFF34C759.toInt()
        private const val LIFT = 230f
        private const val CHECK = 640f

        private var last = 0

        /** The style to play now: the chosen one, or with Shuffle any but the last one played. */
        fun pick(chosen: Int): Int {
            if (chosen in HUG..DOTS) return chosen
            last = (HUG..DOTS).filter { it != last }.random()
            return last
        }
    }
}
