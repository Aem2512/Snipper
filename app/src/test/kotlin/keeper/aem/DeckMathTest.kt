package keeper.aem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** A stack must never jump: every place follows smoothly from its position in the ring. */
class DeckMathTest {
    private val own = listOf(Box(300f, 900f, 480f, 300f), Box(420f, 700f, 240f, 700f), Box(140f, 960f, 800f, 180f), Box(440f, 950f, 200f, 200f), Box(290f, 850f, 500f, 400f), Box(390f, 900f, 300f, 300f))

    private fun front(p: Float, n: Int): Box {
        val lo = kotlin.math.floor(p)
        return DeckMath.lerp(own[DeckMath.mod(lo.toInt(), n)], own[DeckMath.mod(lo.toInt() + 1, n)], p - lo)
    }

    /** What is seen of card [i]: place and opacity of each of its drawings that can be seen. */
    private fun seen(i: Int, p: Float, n: Int) = DeckMath.depths(i, p, n).toList()
        .map { DeckMath.place(own[i], it, front(p, n), 3f) to DeckMath.alpha(it, n) }.filter { it.second > 0.03f }

    @Test fun nothingJumps() {
        for (n in 2..6) for (i in 0 until n) {
            var p = -1f
            while (p < n + 1f) {
                val a = seen(i, p, n)
                val b = seen(i, p + 0.005f, n)
                // Every clearly visible drawing has one right next to it a moment later.
                for ((box, al) in a) if (al > 0.06f) assertTrue(
                    "card $i of $n at $p",
                    b.any { (o, oa) -> abs(o.cx - box.cx) < 12 && abs(o.t - box.t) < 12 && abs(o.w - box.w) < 12 && abs(oa - al) < 0.06f }
                )
                p += 0.005f
            }
        }
    }

    @Test fun restsWithEachInFront() {
        for (n in 2..6) for (p in 0 until 2 * n) {
            val i = p % n
            val d = DeckMath.depths(i, p.toFloat(), n)
            assertEquals(1, d.size)
            assertEquals(0f, d[0], 0.0001f)
            val b = DeckMath.place(own[i], d[0], front(p.toFloat(), n), 3f)
            assertEquals(own[i].l, b.l, 0.01f)
            assertEquals(own[i].w, b.w, 0.01f)
            assertEquals(1f, DeckMath.lit(i, p.toFloat(), n), 0.0001f)
        }
    }

    @Test fun othersStayBehindAndPeekOut() {
        val f = own[0]
        for (c in own) {
            var top = f.t
            for (d in 1..DeckMath.BACK) {
                val b = DeckMath.place(c, d.toFloat(), f, 3f)
                assertTrue(b.w <= f.w && b.h <= f.h)
                assertTrue(b.t < top)
                top = b.t
            }
            assertTrue(f.t - top <= DeckMath.PEEK * 3f)
        }
    }

    @Test fun throwRisesALittleThenFallsFasterAndFaster() {
        for (y0 in listOf(1200f, 1900f, 2100f)) {
            val w = Throw(y0, 2000f, 190f, 66f)
            assertEquals(y0, w.y(0f), 0.5f)
            assertEquals(2000f, w.y(1f), 0.5f)
            assertEquals(w.top, w.y(w.peak), 0.5f)
            assertTrue(w.top <= y0 - 66f && w.top <= 2000f - 190f - 66f)
            var fell = 0f
            var t = w.peak
            while (t + 0.02f <= 1f) {
                val step = w.y(t + 0.02f) - w.y(t)
                assertTrue(step > fell)
                fell = step
                t += 0.02f
            }
        }
    }

    @Test fun paperIsFoldedBeforeItLandsAtAnySpeed() {
        for (move in 5..20) for (fold in 5..20) {
            val f = FoldTimes(move / 10f, fold / 10f)
            assertTrue(f.start >= f.first)
            assertTrue(f.first + f.second < f.lands)
        }
        // At normal speed the way down starts right with the second fold.
        assertEquals(FoldTimes(1f, 1f).first, FoldTimes(1f, 1f).start, 0.01f)
    }

    @Test fun foldShadowsFallUpAndLeft() {
        val lx = FoldLight.x(0f)
        val ly = FoldLight.y(0f)
        assertEquals(0.5774f, lx, 0.001f)
        assertEquals(0.4663f, ly, 0.001f)
        // Flat is normal light, a side turning away from the lamp darkens, and its back catches more than flat.
        assertEquals(1f, FoldLight.bright(FoldLight.facing(1f, 0f, lx)), 0.001f)
        assertTrue(FoldLight.bright(FoldLight.facing(0.7f, 0.7f, lx)) < 0.8f)
        assertTrue(FoldLight.bright(-FoldLight.facing(-0.87f, 0.5f, lx)) > 1f)
        // Standing upright, the far edge's shadow lands left of the crease and higher up.
        val m = FloatArray(9)
        FoldLight.cast(false, 0f, 1f, lx, ly, m)
        assertTrue(m[0] < 0f && m[3] < 0f)
        // Lying flat, either way, the shadow is right under it.
        FoldLight.cast(false, -1f, 0f, lx, ly, m)
        assertEquals(-1f, m[0], 0f)
        assertEquals(0f, m[3], 0f)
        // The sheet's turn does not move the lamp.
        val r = Math.toRadians(24.0)
        val x = FoldLight.x(24f)
        val y = FoldLight.y(24f)
        assertEquals(lx, (x * Math.cos(r) - y * Math.sin(r)).toFloat(), 0.001f)
        assertEquals(ly, (x * Math.sin(r) + y * Math.cos(r)).toFloat(), 0.001f)
    }

    @Test fun shadowGrainsAddUp() {
        for (dark in listOf(0.14f, 0.34f, 0.42f)) {
            var light = 1f
            for (i in 0 until FoldLight.N) light *= 1f - FoldLight.grain(dark, i) / 255f
            assertEquals(dark, 1f - light, 0.02f)
        }
    }

    @Test fun wavesStartAndArrive() {
        for (n in 1..20) for (i in 0 until n) {
            assertEquals(0f, DeckMath.wave(0f, i, n), 0f)
            assertEquals(1f, DeckMath.wave(1f, i, n), 0.0001f)
            var last = 0f
            for (k in 0..100) {
                val v = DeckMath.wave(k / 100f, i, n)
                assertTrue(v >= last)
                last = v
            }
        }
    }
}
