package keeper.aem

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** A rectangle on screen, in px. */
internal class Box(val l: Float, val t: Float, val w: Float, val h: Float) {
    val r get() = l + w
    val b get() = t + h
    val cx get() = l + w / 2f
    val cy get() = t + h / 2f
}

/**
 * Where the snips of a stack are. They stand in a line going away from you, in a ring: depth 0 is
 * the one in front, 1 to [BACK] are seen behind it, smaller and higher, and a depth between -1 and
 * 0 is one on its way out, coming at you and fading. Everything follows from one number, the
 * position p in the ring, so it can stop, turn round or be dragged at any point without a jump.
 * No Android in here: tested in CI.
 */
internal object DeckMath {
    /** How many are seen behind the front one. */
    const val BACK = 3
    /** How far (dp) the last of them stands out above the front one. */
    const val PEEK = 33f

    fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    fun lerp(a: Box, b: Box, t: Float) = Box(lerp(a.l, b.l, t), lerp(a.t, b.t, t), lerp(a.w, b.w, t), lerp(a.h, b.h, t))

    fun smooth(x: Float): Float {
        val k = x.coerceIn(0f, 1f)
        return k * k * (3f - 2f * k)
    }

    /** A spring with no bounce as a curve: quick to go, long to settle; 0 to 1 for [u] 0 to 1. */
    fun settle(u: Float): Float {
        if (u <= 0f) return 0f
        if (u >= 1f) return 1f
        val a = 7.5f
        return (1f - (1f + a * u) * exp(-a * u)) / (1f - (1f + a) * exp(-a))
    }

    fun mod(i: Int, n: Int) = ((i % n) + n) % n

    fun ring(x: Float, n: Int): Float {
        val m = x - floor(x / n) * n
        return if (m >= n) 0f else m
    }

    /** The depths card [i] of [n] is drawn at: one, or two while it leaves in front and comes in at the back. */
    fun depths(i: Int, p: Float, n: Int): FloatArray {
        val m = ring(i - p, n)
        return if (m > n - 1) floatArrayOf(m, m - n) else floatArrayOf(m)
    }

    fun alpha(d: Float, n: Int): Float {
        if (d < 0f) return 1f - smooth(-d * 1.15f)
        val back = min(n - 1, BACK)
        return if (d <= back) 1f else max(0f, 1f - (d - back))
    }

    fun size(d: Float) = 1f / (1f + 0.075f * d)
    fun up(d: Float) = 14.5f * d - 1.17f * d * d
    fun dim(d: Float) = if (d <= 0f) 0f else min(0.08f * d, 0.3f)
    fun shadow(d: Float) = if (d <= 0f) 1f else max(0f, 1f - d)

    /**
     * The place of a card whose own place in front is [own], at depth [d], with the front one
     * filling [f]; [dp] is px per dp. Behind, it keeps its own size unless it would stick out.
     */
    fun place(own: Box, d: Float, f: Box, dp: Float): Box {
        if (d <= 0f) {
            val u = -d
            val k = 1f + 0.22f * u
            return Box(own.cx - own.w * k / 2f, own.cy - own.h * k / 2f + 12f * dp * u, own.w * k, own.h * k)
        }
        val at = max(d, 1f)
        val s = size(at)
        val k = min(1f, min(f.w * s / own.w, f.h * s / own.h))
        val w = own.w * k
        val h = own.h * k
        val slot = Box(f.cx - w / 2f, f.t - up(at) * dp, w, h)
        return if (d >= 1f) slot else lerp(own, slot, d)
    }

    /** How much card [i] is the one in front, 0 to 1 (the dots and the strip). */
    fun lit(i: Int, p: Float, n: Int): Float {
        val m = ring(i - p, n)
        return max(0f, 1f - min(m, n - m))
    }

    /** Progress of the [i]th of [n] in a wave: each starts a beat after the one before. [t] is 0 to 1 over the whole wave. */
    fun wave(t: Float, i: Int, n: Int): Float {
        val late = min(0.07f * (n - 1), 0.4f)
        val start = if (n < 2) 0f else late * i / (n - 1)
        return settle((t - start) / (1f - late))
    }

    fun near(a: Float, b: Float) = abs(a - b) < 0.001f
}

/**
 * When things happen in Paper Fold, in ms, with its moving and its folding each at a speed of
 * their own (1 is normal). The way down starts with the second fold; if folding is so slow that
 * the sheet would land half folded, it starts later. No Android in here: tested in CI.
 */
internal class FoldTimes(move: Float, fold: Float) {
    val first = 324f / fold
    val second = 378f / fold
    val fall = 576f / move
    val start = first + max(0f, second - 0.66f * fall)
    val lands = start + fall
}

/**
 * The lamp over Paper Fold: straight above the screen, then moved 25 degrees down and 30 degrees
 * to the right, so shadows fall up and to the left. It stays there while the sheet turns. It has
 * a size, seen here as [N] points, which makes far shadows soft. No Android in here: tested in CI.
 */
internal object FoldLight {
    private val RIGHT = tan(Math.toRadians(30.0)).toFloat()
    private val DOWN = tan(Math.toRadians(25.0)).toFloat()
    /** What is left of the light in full shadow. */
    const val AMBIENT = 0.58f
    const val N = 24
    private const val SIZE = 0.2f
    val dx = FloatArray(N) { (SIZE * sqrt((it + 0.5f) / N) * cos(it * 2.39996f)) }
    val dy = FloatArray(N) { (SIZE * sqrt((it + 0.5f) / N) * sin(it * 2.39996f)) }

    /** How far right and down the lamp is per unit of height, seen from a sheet turned clockwise by [turned] degrees. */
    fun x(turned: Float): Float {
        val r = Math.toRadians(turned.toDouble()).toFloat()
        return RIGHT * cos(r) + DOWN * sin(r)
    }

    fun y(turned: Float): Float {
        val r = Math.toRadians(turned.toDouble()).toFloat()
        return DOWN * cos(r) - RIGHT * sin(r)
    }

    /**
     * How much the picture side of a flap faces the lamp, 1 lying flat: [co] and [si] are the
     * cosine and sine of how far it is turned, [l] the lamp's place across the crease. Below 0
     * the lamp is on its back.
     */
    fun facing(co: Float, si: Float, l: Float) = co - si * l

    fun bright(face: Float) = AMBIENT + (1f - AMBIENT) * max(0f, face)

    /** Where a flap's shadow lies, as the 3x3 matrix of a Canvas. [low]: it turns about the x axis, else about the y axis. */
    fun cast(low: Boolean, co: Float, si: Float, x: Float, y: Float, m: FloatArray) {
        m.fill(0f)
        m[0] = if (low) 1f else co - si * x
        m[1] = if (low) -si * x else 0f
        m[3] = if (low) 0f else -si * y
        m[4] = if (low) co - si * y else 1f
        m[8] = 1f
    }

    /** The alpha (0 to 255) of grain [i], so that all [N] on top of each other are [dark]. */
    fun grain(dark: Float, i: Int): Int {
        val each = (1f - (1f - dark).pow(1f / N)) * 255f
        return (each + (i * 7 % N + 0.5f) / N).toInt()
    }
}
