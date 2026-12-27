package keeper.aem

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** An animation of a snip on its way into a bubble, drawn on the stage from the time alone. */
internal interface PinFx {
    /** Time since the drop, set for every frame. */
    var ms: Float
    val total: Float
    /** When something lands: each gives a buzz. */
    val beats: List<Float>
    fun draw(c: Canvas)
}

/**
 * The height of something thrown up a little and falling into the bin, by gravity alone: it slows
 * down going up, and from the top it falls faster and faster. [y0] is where it starts, [end] the
 * bin; it clears the bin by [clear] and rises at least [rise]. Time runs from 0 to 1. No Android in
 * here: tested in CI.
 */
internal class Throw(y0: Float, end: Float, clear: Float, rise: Float) {
    val top = min(y0, end - clear) - rise
    private val a = sqrt(y0 - top)
    private val b = sqrt(end - top)
    /** When it is at the top. */
    val peak = a / (a + b)
    private val g = (a + b) * (a + b)
    fun y(t: Float) = top + g * (t - peak) * (t - peak)
}

/**
 * Thrown away: the snip hops up a little, then drops into the open bin, faster and faster, getting
 * smaller like a ball on its way to the basket. A stack's snips follow one another. The bin takes
 * the knock and its lid falls shut; [TrashPoof] puffs up when the last one is in.
 */
internal class TossFx(
    private val svc: KeeperService, private val cards: List<Pair<Pin, Deck.Spot>>,
    private val bx: Float, private val by: Float, private val br: Float,
) : PinFx {
    override var ms = 0f
    private val flight = 640f / Prefs.speed(svc, Prefs.SPEED_THROW)
    private val gap = 85f / Prefs.speed(svc, Prefs.SPEED_THROW)
    override val beats = List(cards.size) { flight + it * gap }
    private val last = beats.last()
    override val total = last + AFTER

    private val u = svc.dp(1f)
    /** The bin is drawn as its icon is in the bubble: 24 units wide. */
    private val v = br / 28f
    private val end = by + 2f * v
    private val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Glass(svc).red }
    private val body = svc.getDrawable(R.drawable.ic_trash_body)!!.mutate().apply { setTint(Color.WHITE) }
    private val lid = svc.getDrawable(R.drawable.ic_trash_lid)!!.mutate().apply { setTint(Color.WHITE) }
    private val r = RectF()

    private class Way(val pin: Pin, val from: Deck.Spot, val path: Throw, val near: Float, val far: Float)

    private val ways = cards.map { (pin, s) ->
        val big = max(s.box.w, s.box.h)
        Way(
            pin, s, Throw(s.box.cy, end, 64f * u, 22f * u),
            // An easy size at the top, and one that fits through the bin's mouth at the end.
            min(0.86f, 100f * u / big), min(9.5f * v / s.box.w, 11f * v / s.box.h)
        )
    }

    override fun draw(c: Canvas) {
        val out = ((ms - (total - 170f)) / 170f).coerceIn(0f, 1f)
        if (out > 0f) c.saveLayerAlpha(bx - 60f * u, by - 60f * u, bx + 60f * u, by + 60f * u, ((1f - out) * 255).roundToInt())
        // Each landing knocks the bubble and the bin.
        var knock = 0f
        for (b in beats) if (ms > b) {
            val k = (ms - b) / 1000f
            knock += exp(-9f * k) * sin(k * 26f)
        }
        c.drawCircle(bx, by, br * (1f + 0.06f * knock), red)
        bin(c, lid, 0f)
        val t = ways.indices.map { (ms - it * gap) / flight }
        // Going up they are in front of the bin, coming down they go into it. The first is in front.
        val falling = ways.indices.reversed().filter { t[it] > ways[it].path.peak }
        falling.forEach { fly(c, ways[it], t[it]) }
        bin(c, body, knock)
        ways.indices.reversed().filter { it !in falling }.forEach { fly(c, ways[it], max(0f, t[it])) }
        if (out > 0f) c.restore()
    }

    private fun bin(c: Canvas, part: android.graphics.drawable.Drawable, knock: Float) {
        val h = 12f * v
        c.save()
        c.translate(bx, by)
        if (part === lid) {
            // Open while they fall, then shut with a small bounce.
            val k = ((ms - last - 60f) / 260f).coerceIn(0f, 1f)
            val open = if (k <= 0f) 1f else if (k >= 1f) 0f else kotlin.math.abs(exp(-3.2f * k) * kotlin.math.cos(k * 7.8f)) * (1f - k)
            c.translate(0f, -3.5f * v * open)
            c.rotate(-22f * open, 7.2f * v, -6f * v)
        } else {
            c.scale(1f + 0.12f * knock, 1f - 0.16f * knock, 0f, 9f * v)
        }
        part.setBounds(-h.roundToInt(), -h.roundToInt(), h.roundToInt(), h.roundToInt())
        part.draw(c)
        c.restore()
    }

    private fun fly(c: Canvas, w: Way, t: Float) {
        if (t >= 1f || w.from.alpha <= 0f) return
        val p = w.path.peak
        val k = if (t < p) 1f + (w.near - 1f) * (1f - (1f - t / p).pow(2))
        else w.near * (w.far / w.near).pow(((t - p) / (1f - p)).pow(1.35f))
        val b = w.from.box
        val x = b.cx + (bx - b.cx) * t
        val y = w.path.y(t)
        r.set(x - b.w * k / 2f, y - b.h * k / 2f, x + b.w * k / 2f, y + b.h * k / 2f)
        // A see-through snip turns solid on its way up.
        val a = min(1f, w.from.alpha + (1f - w.from.alpha) * t / p)
        val m = 30f * u
        if (a < 0.99f) c.saveLayerAlpha(r.left - m, r.top - m, r.right + m, r.bottom + m, (a * 255).roundToInt()) else c.save()
        c.rotate((if (b.cx <= bx) 17f else -17f) * t, x, y)
        w.pin.card(c, r, w.from.shadow * (1f - t), w.from.dim * (1f - t), 0f, w.pin.corner * min(1f, k * 1.2f))
        c.restore()
    }

    companion object {
        /** The smoke's time, then the bubble fades. */
        private const val AFTER = 1080f
    }
}
