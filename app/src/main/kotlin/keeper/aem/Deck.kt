package keeper.aem

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A stack of snips. It is one thing, not a pile of windows: the snip in front draws the others
 * behind it, lined up in depth, in its own window; theirs are hidden. While anything moves, the
 * whole stack is drawn on the [MorphStage] from one number, [p] (see [DeckMath]).
 *
 * Tap the snip: the next one. Slide along the dots under it: they open into a strip of small
 * pictures and the stack runs with the finger, to any snip, either way.
 */
internal class Deck(private val svc: KeeperService, cards: List<Pin>) {

    /** In ring order; [front] is the one in front. */
    var cards = cards
        private set
    private var front = 0
    private val n get() = cards.size
    val lead get() = cards[front]
    private val id = UUID.randomUUID().toString()

    /** Drawn on the stage now. */
    var active = false
        private set
    /** The snip whose window stands for the stack while it is drawn on the stage (it takes the touches). */
    var host: Pin? = null
        private set

    /** Being closed as a whole: the front one keeps drawing the others while it fades. */
    var leaving = false
        private set

    private var p = 0f
    private val at = FloatValueHolder(0f)
    private val flip = SpringAnimation(at).apply {
        // Without this the library calls a 0-to-1 move finished 0.75 early, and it jumps.
        minimumVisibleChange = 0.002f
        spring = SpringForce(0f).setStiffness(210f).setDampingRatio(0.95f)
        addUpdateListener { _, v, _ ->
            p = v
            redraw()
        }
        addEndListener { _, canceled, _, _ ->
            if (!canceled) {
                flipping = false
                rest()
            }
        }
    }
    private var goal = 0f
    private var flipping = false
    /** A wave is about to start, once the stage shows the stack. */
    private var waveComing = false

    private val g = Glass(svc)
    private val density = svc.dp(1f)
    private val pill = Pill()

    init {
        cards.forEach { it.deck = this }
    }

    // ---- where things are ----

    /** How one card looks: its place, opacity, darkness and shadow. */
    class Spot(val box: Box, val alpha: Float, val dim: Float, val shadow: Float) {
        constructor(r: RectF, alpha: Float, dim: Float = 0f) : this(Box(r.left, r.top, r.width(), r.height()), alpha, dim, 1f)
    }

    private fun boxOf(r: RectF) = Box(r.left, r.top, r.width(), r.height())

    /** How every card looks when the front one is [first] (for a stack that joins another), front one first. */
    fun spots(first: Spot): List<Pair<Pin, Spot>> = List(n) { j ->
        val c = cards[(front + j) % n]
        if (j == 0) c to first else {
            val d = min(j, DeckMath.BACK).toFloat()
            val b = DeckMath.place(c.boxAt(first.box.cx, first.box.cy), d, first.box, density)
            c to Spot(b, if (j > DeckMath.BACK) 0f else solid(lead), first.dim + DeckMath.dim(d), 0f)
        }
    }

    /** Behind a see-through snip the others don't show. */
    private fun solid(p: Pin) = if (p.state.alpha > 0.99f) 1f else 0f

    // ---- drawing ----

    /** At rest: the ones behind the front snip, which its window draws at [r]. */
    fun paintBehind(c: Canvas, r: RectF, a: Float = 1f) {
        if (a <= 0f || n < 2) return
        val f = boxOf(r)
        if (a < 1f) c.saveLayerAlpha(r.left, r.top - 40f * density, r.right, r.bottom, (a * 255).roundToInt())
        for (j in min(n - 1, DeckMath.BACK) downTo 1) {
            val card = cards[(front + j) % n]
            val b = DeckMath.place(card.boxAt(f.cx, f.cy), j.toFloat(), f, density)
            tmp.set(b.l, b.t, b.r, b.b)
            card.card(c, tmp, 0f, DeckMath.dim(j.toFloat()), 1f)
        }
        if (a < 1f) c.restore()
    }

    private val tmp = RectF()
    private val nodes = ArrayList<RenderNode>()
    private var used = 0

    /** Moving: the whole stack, on the stage (screen coordinates). */
    fun draw(c: Canvas) {
        val h = host ?: return
        used = 0
        val hr = h.targetRect()
        val lo = floor(p)
        val a = cards[DeckMath.mod(lo.toInt(), n)]
        val b = cards[DeckMath.mod(lo.toInt() + 1, n)]
        val fr = p - lo
        val f = DeckMath.lerp(a.boxAt(hr.centerX(), hr.centerY()), b.boxAt(hr.centerX(), hr.centerY()), fr)
        val behind = DeckMath.lerp(solid(a), solid(b), fr)

        val list = ArrayList<Pair<Int, Float>>()
        for (i in 0 until n) for (d in DeckMath.depths(i, p, n)) list += i to d
        list.sortByDescending { it.second }
        for ((i, d) in list) {
            val card = cards[i]
            val near = d.coerceIn(0f, 1f)
            val box = DeckMath.place(card.boxAt(hr.centerX(), hr.centerY()), d, f, density)
            var spot = Spot(
                box, DeckMath.alpha(d, n) * DeckMath.lerp(card.state.alpha, behind, near),
                DeckMath.dim(d), DeckMath.shadow(d)
            )
            val w = waveFrom[card]
            // Coming together or spreading out: a wave, front one first.
            if (w != null && waveT < 1f) {
                val u = DeckMath.wave(waveT, DeckMath.ring(i - p, n).toInt().coerceAtMost(n - 1), n)
                spot = Spot(
                    DeckMath.lerp(w.box, spot.box, if (spreading) 1f - u else u),
                    DeckMath.lerp(w.alpha, spot.alpha, if (spreading) 1f - u else u),
                    DeckMath.lerp(w.dim, spot.dim, if (spreading) 1f - u else u),
                    DeckMath.lerp(w.shadow, spot.shadow, if (spreading) 1f - u else u),
                )
            }
            if (spot.alpha > 0.004f) drawCard(c, card, spot, if (d < 0f) -d else 0f, near)
        }
        val k = if (waveFrom.isEmpty()) 1f else if (spreading) 1f - DeckMath.smooth(waveT * 3f) else DeckMath.smooth(waveT * 2f - 1f)
        pill.draw(c, f, k)
    }

    private fun drawCard(c: Canvas, card: Pin, s: Spot, gone: Float, edge: Float) {
        val r = RectF(s.box.l, s.box.t, s.box.r, s.box.b)
        val blur = 9f * density * gone
        if (s.alpha > 0.996f && blur < 0.6f) {
            card.card(c, r, s.shadow, s.dim, edge)
            return
        }
        if (used == nodes.size) nodes += RenderNode("card")
        val node = nodes[used++]
        val m = 42f * density
        val l = floor(r.left - m).toInt()
        val t = floor(r.top - m).toInt()
        node.setPosition(l, t, (r.right + m).roundToInt(), (r.bottom + m).roundToInt())
        val rc = node.beginRecording()
        rc.translate(-l.toFloat(), -t.toFloat())
        card.card(rc, r, s.shadow, s.dim, edge)
        node.endRecording()
        node.setAlpha(s.alpha)
        node.setRenderEffect(if (blur < 0.6f) null else RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL))
        c.drawRenderNode(node)
    }

    /** After a move, until the front snip's window is back: the stage still draws the dots with it. */
    fun drawPillOver(c: Canvas, r: RectF) {
        if (pill.over) pill.draw(c, boxOf(r), 1f)
    }

    private fun redraw() = svc.stage.redraw()

    // ---- starting and stopping ----

    /** Puts the stack on the stage; false: it can't (animations off), so changes happen at once. */
    private fun begin(): Boolean {
        if (active) return true
        val l = lead
        if (!svc.animOn()) return false
        host = l
        active = true
        p = front.toFloat()
        goal = p
        if (!l.enterStage(listOf(l))) {
            active = false
            host = null
            return false
        }
        l.whenStaged { pill.staged(true) }
        return true
    }

    /** Something came to rest: when all of it has, the front snip's own window takes over again. */
    fun rest() {
        val h = host ?: return
        if (!active || flipping || waveComing || waveAnim != null || pill.busy || h.restless) return
        land()
    }

    /** Ends every move now, wherever it is going. Returns the snip in front. */
    fun finishNow(): Pin {
        if (!active) return lead
        if (waveAnim != null) {
            waveAnim?.end()
            if (!active) return lead
        }
        waveComing = false
        flip.cancel()
        flipping = false
        pill.fold()
        p = goal
        land()
        return lead
    }

    private fun land() {
        val h = host ?: return
        front = DeckMath.mod(p.roundToInt(), n)
        p = front.toFloat()
        goal = p
        val l = lead
        val c = h.targetRect()
        if (l !== h) {
            l.showAs(Pin.Role.TOP, l.boxAt(c.centerX(), c.centerY()), staged = true)
            svc.stage.hold(l)
        } else {
            h.showAs(Pin.Role.TOP, null, staged = true)
        }
        active = false
        host = null
        cards.forEach { if (it !== l) it.goHidden() }
        waveFrom.clear()
        nodes.forEach { it.discardDisplayList() }
        pill.over = true
        pill.place()
        pill.staged(false)
        pill.show(true)
        save()
        svc.stage.checkIdle()
        l.comeInside()
    }

    /** Keeps the order for the next start of Snipper: the one in front has the highest number. */
    private fun save() {
        for (j in 0 until n) cards[(front + j) % n].state.let {
            it.stack = id
            it.stackAt = (n - j).toLong()
        }
        svc.saveStates()
    }

    // ---- the next one, or any one ----

    /** Brings the next snip to the front. Again while it moves: one further, without a break. */
    fun next() {
        if (waveAnim != null || n < 2) return
        if (!begin()) {
            jump(front + 1)
            return
        }
        run(goal + 1f, 0f)
    }

    private fun run(to: Float, speed: Float) {
        goal = to
        flipping = true
        host?.whenStaged {
            if (!active) return@whenStaged
            if (!flip.isRunning) {
                at.value = p
                flip.setStartVelocity(speed)
            }
            flip.animateToFinalPosition(goal)
        }
    }

    /** Without animation. */
    private fun jump(to: Int) {
        val old = lead
        val c = old.targetRect()
        front = DeckMath.mod(to, n)
        p = front.toFloat()
        if (lead !== old) {
            lead.showAs(Pin.Role.TOP, lead.boxAt(c.centerX(), c.centerY()), staged = false)
            old.goHidden()
            lead.comeInside()
        }
        pill.place()
        pill.show(true)
        save()
    }

    // ---- coming together ----

    private val waveFrom = HashMap<Pin, Spot>()
    private var waveAnim: ValueAnimator? = null
    private var waveT = 1f
    private var spreading = false

    /**
     * Snips become this stack, centred on ([cx], [cy]): each comes from its place in [from] to its
     * place in the line, the front one first. [seen] are the ones with a window of their own now.
     */
    fun gather(from: Map<Pin, Spot>, seen: List<Pin>, cx: Float, cy: Float) {
        front = 0
        p = 0f
        goal = 0f
        val h = cards[0]
        val home = h.boxAt(cx, cy)
        val go = svc.animOn() && if (seen.isEmpty()) {
            h.armOnStage()
            svc.stage.hold(h)
        } else {
            h.enterStage(if (h in seen) seen else seen + h)
        }
        if (!go) {
            h.showAs(Pin.Role.TOP, home, staged = false)
            cards.drop(1).forEach { it.goHidden() }
            h.comeInside()
            pill.place()
            pill.show(true)
            save()
            return
        }
        host = h
        active = true
        waveFrom.putAll(from)
        spreading = false
        waveT = 0f
        waveComing = true
        h.moveBox(home)
        pill.staged(true)
        h.whenStaged { wave(480L + 45L * min(n - 1, 6)) { rest() } }
    }

    private fun wave(ms: Long, end: () -> Unit) {
        if (!active || !waveComing) return
        waveComing = false
        waveAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            interpolator = LinearInterpolator()
            addUpdateListener {
                waveT = it.animatedValue as Float
                redraw()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    waveAnim = null
                    waveT = 1f
                    if (active) end()
                }
            })
            start()
        }
    }

    // ---- spreading out ----

    /** Every snip on its own again, at its own size, laid out from the front one towards the roomier side. */
    fun unstack() {
        if (active) finishNow()
        val s = svc.screenSize()
        val r = lead.targetRect()
        val dx = if (r.centerX() > s.x / 2f) -1f else 1f
        val dy = if (r.centerY() > s.y / 2f) -1f else 1f
        val m = svc.dp(10f)
        val order = List(n) { cards[(front + it) % n] }
        val to = order.mapIndexed { j, card ->
            val k = if (j == 0) 0f else 1f + (j - 1) % 7
            val b = card.boxAt(r.centerX() + dx * k * svc.dp(34f), r.centerY() + dy * k * svc.dp(44f))
            // On screen as a whole when it fits.
            fun fit(v: Float, size: Float, all: Int) = if (size + 2 * m <= all) v.coerceIn(m, all - size - m) else v
            card to (if (j == 0) b else Box(fit(b.l, b.w, s.x), fit(b.t, b.h, s.y), b.w, b.h))
        }
        if (!begin()) {
            split(to, staged = false)
            return
        }
        spreading = true
        waveT = 0f
        waveComing = true
        to.forEach { (card, b) -> waveFrom[card] = Spot(b, card.state.alpha, 0f, 1f) }
        host?.whenStaged { wave(440L + 45L * min(n - 1, 6)) { split(to, staged = true) } }
    }

    private fun split(to: List<Pair<Pin, Box>>, staged: Boolean) {
        active = false
        host = null
        pill.close()
        // From the back to the front, so their windows end up in the order they are seen in.
        var last = Long.MIN_VALUE
        for ((card, b) in to.asReversed()) {
            card.deck = null
            card.state.stack = null
            card.showAs(Pin.Role.SOLO, b, staged)
            if (staged) svc.stage.hold(card)
            if (card.z < last) card.bringToFront()
            last = card.z
        }
        waveFrom.clear()
        nodes.forEach { it.discardDisplayList() }
        to.forEach { it.first.comeInside() }
        svc.saveStates()
        svc.stage.checkIdle()
    }

    // ---- changes from outside ----

    /** After a start of Snipper: the front one stands for the stack from the beginning. */
    fun restore() {
        lead.showAs(Pin.Role.TOP, null, staged = false, fade = true)
        save()
        pill.place()
        pill.show(true)
    }

    /** [pin] was closed on its own: the rest closes up. */
    fun removed(pin: Pin) {
        if (pin !in cards || leaving) return
        val wasFront = finishNow() === pin
        val now = lead
        val c = pin.targetRect()
        pin.state.stack = null
        val rest = cards - pin
        front = if (wasFront) front % rest.size else rest.indexOf(now)
        cards = rest
        p = front.toFloat()
        goal = p
        val l = lead
        if (n == 1) {
            pill.close()
            l.deck = null
            l.state.stack = null
            l.showAs(Pin.Role.SOLO, if (wasFront) l.boxAt(c.centerX(), c.centerY()) else null, staged = false, fade = wasFront)
        } else {
            if (wasFront) l.showAs(Pin.Role.TOP, l.boxAt(c.centerX(), c.centerY()), staged = false, fade = true)
            pill.place()
            save()
        }
    }

    /** The whole stack goes (saved, thrown away, closed, or joins another): no more dots, no more order. */
    fun letGo(forget: Boolean = true) {
        if (active) finishNow()
        leaving = true
        pill.close()
        if (forget) cards.forEach { it.state.stack = null }
    }

    /** The front snip is dragged, resized or hidden: the dots step aside, and come back when it rests. */
    fun away() = pill.show(false)

    fun settled() {
        if (active) {
            pill.show(true)
            rest()
        } else {
            pill.place()
            pill.show(true)
        }
    }

    /** Its own taps and drags wait while it spreads out. */
    val busySpreading get() = spreading && (waveComing || waveAnim != null)

    /** The stage has let the front snip go: its own windows show everything again. */
    fun stageDone() {
        pill.over = false
    }

    // ---- the dots, and the strip they open into ----

    /**
     * A small glass pill under the stack with a dot for each snip. Its window only takes the
     * touches and shows the dots at rest; opened, the strip is drawn on the stage.
     */
    @SuppressLint("ViewConstructor", "ClickableViewAccessibility")
    private inner class Pill : View(svc) {
        private val lp = overlayParams((84f * density).roundToInt(), (38f * density).roundToInt())
        private var attached = false
        private var staged = false
        private var alphaNow = 0f
        private var fade: ValueAnimator? = null
        /** Drawn with the front snip on the stage until its window is back. */
        var over = false

        private var open = 0f
        private var opening: ValueAnimator? = null
        private var held = false
        private var lingering = false
        /** The strip is out, or a finger is on it. */
        val busy get() = held || lingering || open > 0f || opening != null

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, density)
        }
        private val pic = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val box = RectF()
        private val cell = RectF()
        private val clip = android.graphics.Path()

        /** Distance between two pictures of the strip, px. */
        private val step get() = min(31f * density, (min(svc.screenSize().x.toFloat(), 460f * density) - 56f * density) / n)

        fun draw(c: Canvas, f: Box, k: Float) {
            val a = alphaNow * k
            if (a <= 0.004f) return
            val s = svc.screenSize()
            val e = DeckMath.smooth(open)
            val dots = min(8f * density, 64f * density / n)
            val w = DeckMath.lerp(dots * n + 12f * density, step * n + 14f * density, e)
            val h = DeckMath.lerp(18f, 48f, e) * density
            val m = 10f * density
            val cx = if (w + 2 * m < s.x) f.cx.coerceIn(m + w / 2f, s.x - m - w / 2f) else s.x / 2f
            val top = min(f.b + 9f * density, s.y - h - m)
            paint(c, cx, top, w, h, e, a, dots)
        }

        private fun paint(c: Canvas, cx: Float, top: Float, w: Float, h: Float, e: Float, a: Float, dots: Float) {
            fun with(color: Int, k: Float) = (((color ushr 24) * k).roundToInt().coerceIn(0, 255) shl 24) or (color and 0xFFFFFF)
            box.set(cx - w / 2f, top, cx + w / 2f, top + h)
            val r = DeckMath.lerp(h / 2f, 15f * density, e)
            fill.color = with(g.tintNoBlur, a)
            c.drawRoundRect(box, r, r, fill)
            line.color = with(g.edge, a)
            c.drawRoundRect(box, r, r, line)
            for (i in 0 until n) {
                val on = DeckMath.lit(i, p, n)
                val off = i - (n - 1) / 2f
                val gap = DeckMath.lerp(dots, step, e)
                if (e < 1f) {
                    fill.color = with(g.ink, a * (1f - e) * (0.35f + 0.65f * on))
                    c.drawCircle(cx + off * gap, box.centerY(), min(dots * 0.27f, 2.1f * density) * (1f + 0.4f * on), fill)
                }
                if (e > 0f) {
                    val th = (30f + 7f * on) * density * (0.35f + 0.65f * e)
                    val tw = min(gap * 0.88f, 26f * density) * (1f + 0.12f * on)
                    val x = cx + off * gap
                    cell.set(x - tw / 2f, box.centerY() - th / 2f, x + tw / 2f, box.centerY() + th / 2f)
                    val cr = min(6f * density, tw / 2f)
                    pic.alpha = (255 * a * e * (0.55f + 0.45f * on)).roundToInt()
                    val b = cards[i].mini() ?: continue
                    clip.reset()
                    clip.addRoundRect(cell, cr, cr, android.graphics.Path.Direction.CW)
                    c.save()
                    c.clipPath(clip)
                    val z = max(cell.width() / b.width, cell.height() / b.height)
                    val bw = b.width * z
                    val bh = b.height * z
                    cell.set(x - bw / 2f, box.centerY() - bh / 2f, x + bw / 2f, box.centerY() + bh / 2f)
                    c.drawBitmap(b, null, cell, pic)
                    c.restore()
                    if (on > 0.02f) {
                        cell.set(x - tw / 2f, box.centerY() - th / 2f, x + tw / 2f, box.centerY() + th / 2f)
                        line.color = with(g.ink, a * e * on)
                        line.strokeWidth = 1.6f * density
                        c.drawRoundRect(cell, cr, cr, line)
                        line.strokeWidth = max(1f, density)
                    }
                }
            }
        }

        override fun onDraw(c: Canvas) {
            if (staged || alphaNow <= 0f) return
            val r = lead.targetRect()
            c.translate(-lp.x.toFloat(), -lp.y.toFloat())
            draw(c, boxOf(r), 1f)
        }

        /** Under the front snip (kept on screen). */
        fun place() {
            val s = svc.screenSize()
            val r = lead.targetRect()
            lp.x = (r.centerX() - lp.width / 2f).roundToInt().coerceIn(0, max(0, s.x - lp.width))
            lp.y = (min(r.bottom + 9f * density, s.y - 28f * density) - 6f * density).roundToInt()
            try {
                if (attached) svc.wm.updateViewLayout(this, lp)
                else {
                    svc.wm.addView(this, lp)
                    attached = true
                }
            } catch (_: Exception) {
            }
            invalidate()
        }

        fun staged(on: Boolean) {
            staged = on
            if (on) over = false
            invalidate()
        }

        fun show(on: Boolean) {
            val to = if (on && !lead.state.locked && !lead.isAway) 1f else 0f
            lp.flags = if (to == 0f) lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            else lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            try {
                if (attached) svc.wm.updateViewLayout(this, lp)
            } catch (_: Exception) {
            }
            fade?.cancel()
            if (alphaNow == to) return
            if (!svc.animOn()) {
                alphaNow = to
                invalidate()
                return
            }
            fade = ValueAnimator.ofFloat(alphaNow, to).apply {
                duration = if (to > alphaNow) 260 else 120
                interpolator = EASE
                addUpdateListener {
                    alphaNow = it.animatedValue as Float
                    invalidate()
                    if (staged || over) redraw()
                }
                start()
            }
        }

        fun close() {
            fade?.cancel()
            opening?.cancel()
            removeCallbacks(foldSoon)
            held = false
            lingering = false
            open = 0f
            alphaNow = 0f
            if (attached) svc.wm.removeQuietly(this)
            attached = false
        }

        /** Shut at once (everything ends now). */
        fun fold() {
            removeCallbacks(foldSoon)
            opening?.cancel()
            opening = null
            held = false
            lingering = false
            open = 0f
        }

        private val foldSoon = Runnable {
            lingering = false
            openTo(0f)
        }

        private fun openTo(v: Float) {
            opening?.cancel()
            opening = ValueAnimator.ofFloat(open, v).apply {
                duration = if (v > open) 300 else 240
                interpolator = EASE
                addUpdateListener {
                    open = it.animatedValue as Float
                    redraw()
                }
                addListener(object : AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(animation: Animator) {
                        cancelled = true
                    }

                    override fun onAnimationEnd(animation: Animator) {
                        if (cancelled) return
                        opening = null
                        rest()
                    }
                })
                start()
            }
        }

        private val slop = ViewConfiguration.get(svc).scaledTouchSlop.toFloat()
        private var tracker: VelocityTracker? = null
        private var downX = 0f
        private var p0 = 0f
        private var sliding = false

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (leaving || busySpreading) return true
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    svc.stage.warm()
                    cards.forEach { it.mini() }
                    downX = e.rawX
                    sliding = false
                    tracker = VelocityTracker.obtain()
                    if (begin()) {
                        held = true
                        removeCallbacks(foldSoon)
                        openTo(1f)
                    }
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    if (!sliding && abs(dx) > slop) {
                        sliding = true
                        downX = e.rawX
                        flip.cancel()
                        flipping = false
                        p = DeckMath.ring(p, n)
                        p0 = min(p, n - 1f)
                    }
                    if (sliding) {
                        val to = (p0 + (e.rawX - downX) / step).coerceIn(0f, n - 1f)
                        val tick = to.roundToInt() != p.roundToInt()
                        if (active) {
                            p = to
                            goal = p.roundToInt().toFloat()
                            redraw()
                        } else if (tick) {
                            jump(to.roundToInt())
                        }
                        if (tick) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    tracker?.addMovement(raw(e))
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    held = false
                    if (active) {
                        lingering = true
                        postDelayed(foldSoon, 700L)
                    }
                    if (sliding && active) {
                        tracker?.computeCurrentVelocity(1000)
                        val v = (tracker?.xVelocity ?: 0f) / step
                        run((p + (v * 0.07f).coerceIn(-1.5f, 1.5f)).coerceIn(0f, n - 1f).roundToInt().toFloat(), v.coerceIn(-12f, 12f))
                    } else if (!sliding && e.actionMasked == MotionEvent.ACTION_UP) {
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        next()
                    }
                    tracker?.recycle()
                    tracker = null
                }
            }
            return true
        }

        /** The movement in screen coordinates. */
        private fun raw(e: MotionEvent) = MotionEvent.obtain(e).apply { setLocation(e.rawX, e.rawY) }
    }

    companion object {
        /** A picture for the strip, small enough to draw many of. */
        fun shrink(b: Bitmap, side: Int): Bitmap? = try {
            var w = b.width
            var h = b.height
            var out = b
            // Halved step by step: one big step would leave a grainy picture.
            while (min(w, h) / 2 >= side) {
                w /= 2
                h /= 2
                val next = Bitmap.createScaledBitmap(out, w, h, true)
                if (out !== b) out.recycle()
                out = next
            }
            if (out === b) b.copy(Bitmap.Config.ARGB_8888, false) else out
        } catch (_: Throwable) {
            null
        }
    }
}
