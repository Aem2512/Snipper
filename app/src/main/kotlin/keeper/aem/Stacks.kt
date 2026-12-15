package keeper.aem

import android.graphics.RectF
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/*
 * Stacks: drop a snip on another and they stack. The top snip keeps its own size and place; up to
 * four snips behind it peek out above it, each at its own angle, at their own size when that fits
 * (only a little smaller than the top at most), so all five stay readable. Older snips wait,
 * hidden, behind those. Dragging the top, the pile trails behind it; a sideways flick throws the
 * top aside and it slides to the back while the next one comes up.
 */

private const val VISIBLE_BEHIND = 4

/** Members of stack [id], top first. */
internal fun KeeperService.stackOf(id: String?): List<Pin> =
    if (id == null) emptyList() else pins.filter { it.state.stack == id }.sortedByDescending { it.state.stackAt }

/** The top's opacity: behind a see-through top the rest of the stack doesn't show. */
internal fun KeeperService.stackTopAlpha(id: String?): Float = stackOf(id).firstOrNull()?.state?.alpha ?: 1f

/** What a drop on Save or Trash takes: a stack's top takes its whole stack. */
internal fun KeeperService.dropGroup(p: Pin): List<Pin> =
    if (p.role == Pin.Role.TOP) stackOf(p.state.stack) else listOf(p)

/** The top (or single) snip under the finger at ([x], [y]), other than [dragged]'s own stack. */
internal fun KeeperService.stackTargetAt(x: Float, y: Float, dragged: Pin): Pin? =
    pins.asReversed().firstOrNull { p ->
        p !== dragged &&
            (dragged.state.stack == null || p.state.stack != dragged.state.stack) &&
            (p.role == Pin.Role.SOLO || p.role == Pin.Role.TOP) &&
            p.isShown() && p.targetRect().contains(x, y)
    }

/**
 * Gives [p] its angle the first time it joins a stack: between 3° and 7.5° either way, at least 3°
 * from every other snip's in the stack (and leaning the other way from the one it lands on), so
 * no two ever lie exactly on top of each other.
 */
private fun pickTilt(p: Pin, others: List<Pin>) {
    if (p.state.tilt != 0f) return
    val taken = others.map { it.state.tilt }.filter { it != 0f }
    val lean = -(taken.lastOrNull()?.sign ?: if (Math.random() < 0.5) 1f else -1f)
    var best = 0f
    var bestGap = -1f
    repeat(40) { i ->
        val side = if (i % 3 == 2) -lean else lean
        val t = side * (3f + (Math.random() * 4.5).toFloat())
        val gap = taken.minOfOrNull { abs(it - t) } ?: 99f
        if (gap >= 3f) {
            p.state.tilt = t
            return
        }
        if (gap > bestGap) {
            bestGap = gap
            best = t
        }
    }
    p.state.tilt = best
}

/** Puts [a] (and its stack, if it is a stack's top) on top of [onto]'s snip or stack. */
internal fun KeeperService.stack(a: Pin, onto: Pin) {
    val id = onto.state.stack ?: UUID.randomUUID().toString()
    if (onto.state.stack == null) {
        onto.state.stack = id
        onto.state.stackAt = 1L
    }
    val below = stackOf(id)
    val moving = if (a.state.stack == null) listOf(a) else stackOf(a.state.stack)
    var next = below.maxOf { it.state.stackAt } + moving.size
    val all = below.toMutableList()
    for (p in below.asReversed()) pickTilt(p, all - p)
    moving.forEach {
        it.state.stack = id
        it.state.stackAt = next--
        pickTilt(it, all)
        all += it
    }
    layoutStack(id, animate = true, anchor = onto.targetRect())
    fixZ(id)
    saveStates()
}

/**
 * Lays stack [id] out. The top gets its own size, centred on [anchor] when given; the snips behind
 * are placed by [placeBehind].
 */
internal fun KeeperService.layoutStack(id: String, animate: Boolean, anchor: RectF? = null) {
    val m = stackOf(id)
    if (m.isEmpty()) return
    if (m.size == 1) {
        val p = m[0]
        p.state.stack = null
        p.setRole(Pin.Role.SOLO)
        val c = anchor ?: p.targetRect()
        p.centreOn(c.centerX(), c.centerY(), animate)
        return
    }
    val top = m[0]
    top.setRole(Pin.Role.TOP)
    if (anchor != null || top.curScale != top.state.scale) {
        val c = anchor ?: top.targetRect()
        top.centreOn(c.centerX(), c.centerY(), animate)
    }
    placeBehind(m, if (animate) Place.ANIMATE else Place.JUMP)
}

private enum class Place { ANIMATE, JUMP, FOLLOW }

/** Where the snip [k] places behind [m]'s top goes: its scale and top-left. */
private fun KeeperService.slotOf(m: List<Pin>, k: Int): Triple<Float, Float, Float> {
    val r = m[0].targetRect()
    val peeks = floatArrayOf(0f, dp(16f), dp(28f), dp(38f), dp(46f))
    val deepest = min(m.size - 1, VISIBLE_BEHIND)
    val up = r.top - peeks[deepest] >= dp(28f)
    val p = m[k]
    val step = min(k, VISIBLE_BEHIND)
    val f = max(0.8f, 1f - 0.05f * step)
    val fit = min(r.width() * f / p.bmpW, r.height() * f / p.bmpH)
    val sc = min(p.state.scale, fit)
    val w = p.bmpW * sc
    val h = p.bmpH * sc
    return Triple(sc, r.centerX() - w / 2f, if (up) r.top - peeks[step] else r.bottom + peeks[step] - h)
}

/** iOS-style curves and a smooth (no bounce) spring. */
internal val IOS_EASE_IN = android.view.animation.PathInterpolator(0.42f, 0f, 1f, 1f)
internal val IOS_EASE_OUT = android.view.animation.PathInterpolator(0f, 0f, 0.58f, 1f)
private const val SMOOTH_STIFF = 160f
private const val SMOOTH_DAMP = 1f

/**
 * Places the snips behind [m]'s top. Each keeps its own size if it fits in a box a little smaller
 * than the top (5% a step, never under 80%), else it is fitted into that box; each peeks out above
 * the top (below it near the top of the screen) a little more than the one before. With [wave],
 * each one starts that many ms after the one in front of it, on a smooth spring.
 */
private fun KeeperService.placeBehind(m: List<Pin>, how: Place, wave: Long = 0L) {
    val id = m[0].state.stack
    for (k in 1 until m.size) {
        val p = m[k]
        if (p.flying) continue
        val (sc, x, y) = slotOf(m, k)
        val step = min(k, VISIBLE_BEHIND)
        val shown = k <= VISIBLE_BEHIND
        p.setRole(if (shown) Pin.Role.BEHIND else Pin.Role.HIDDEN)
        when {
            !shown -> p.morphTo(sc, x, y, animate = false)
            how == Place.FOLLOW -> p.followTo(sc, x, y, step)
            how == Place.ANIMATE && wave > 0L -> {
                val go = { if (p.state.stack == id && !p.flying) p.morphTo(sc, x, y, true, stiffness = SMOOTH_STIFF, damping = SMOOTH_DAMP) }
                if (k == 1) go() else main.postDelayed(go, (k - 1) * wave)
            }
            else -> p.morphTo(sc, x, y, how == Place.ANIMATE)
        }
    }
}

/** The top moved or changed size: the snips behind it trail after it (or move with it at once). */
internal fun KeeperService.followTop(top: Pin, animate: Boolean) {
    val m = stackOf(top.state.stack)
    if (m.size < 2 || m[0] !== top) return
    placeBehind(m, if (animate) Place.ANIMATE else Place.FOLLOW)
}

/**
 * A tap on a stack's top: the top floats off a little, easing into a soft blur until it is gone;
 * the next snip rises into its place out of a soft blur, and the rest each move up one place a
 * beat after the one in front of them, like a wave. Unseen, the old top goes to the back, then
 * eases in there, sharpening as it settles.
 */
internal fun KeeperService.cycleNext(top: Pin) {
    val id = top.state.stack ?: return
    val m = stackOf(id)
    if (m.size < 2 || m[0] !== top) return
    val home = top.targetRect()
    top.state.stackAt = m.minOf { it.state.stackAt } - 1
    if (!animOn()) {
        layoutStack(id, animate = false, anchor = home)
        fixZ(id)
        saveStates()
        return
    }
    val now = stackOf(id)
    val next = now[0]
    val from = top.shownRect()
    top.flying = true
    // The old top drifts a little aside and down as it fades into a blur.
    top.floatTo(dp(12f), 0f, 300L, IOS_EASE_IN) {
        top.flying = false
        val again = stackOf(id)
        val k = again.indexOf(top)
        if (k < 1) return@floatTo
        top.setRole(if (k <= VISIBLE_BEHIND) Pin.Role.BEHIND else Pin.Role.HIDDEN)
        fixZ(id)   // to the back while it can't be seen
        val (sc, x, y) = slotOf(again, k)
        top.morphTo(sc, x, y, animate = true, stiffness = SMOOTH_STIFF, damping = SMOOTH_DAMP)
        top.floatTo(0f, 1f, 420L, IOS_EASE_OUT)
    }
    top.morphTo(top.curScale * 0.94f, from.left + from.width() * 0.06f + dp(18f), from.top + from.height() * 0.03f + dp(10f),
        animate = true, stiffness = SMOOTH_STIFF, damping = SMOOTH_DAMP, follow = false)
    // The next one rises to the top out of a soft blur.
    next.setRole(Pin.Role.TOP)
    next.floatTo(dp(8f), 1f, 1L, IOS_EASE_OUT) {
        next.floatTo(0f, 1f, 460L, IOS_EASE_OUT)
    }
    next.morphTo(next.state.scale, home.centerX() - next.bmpW * next.state.scale / 2f,
        home.centerY() - next.bmpH * next.state.scale / 2f, animate = true, stiffness = 190f, damping = 0.92f, follow = false)
    // The rest follow, one after another.
    placeBehind(now, Place.ANIMATE, wave = 70L)
    saveStates()
}

/** Spreads stack [id] out into separate snips at their own sizes, in a short cascade. */
internal fun KeeperService.unstack(id: String) {
    val m = stackOf(id)
    if (m.size < 2) return
    val r = m[0].targetRect()
    val step = dp(28f)
    m.forEachIndexed { i, p ->
        p.state.stack = null
        p.setRole(Pin.Role.SOLO)
        val w = p.bmpW * p.state.scale
        val h = p.bmpH * p.state.scale
        p.moveResize(p.state.scale, r.centerX() - w / 2f + i * step, r.centerY() - h / 2f + i * step, true)
    }
    saveStates()
}

/** Makes sure the visible snips of stack [id] are drawn top over the ones behind (re-adds a window only when needed). */
internal fun KeeperService.fixZ(id: String) {
    var last = Long.MIN_VALUE
    for (p in stackOf(id).take(VISIBLE_BEHIND + 1).asReversed()) {
        if (p.flying) continue
        if (p.z < last) p.bringToFront()
        last = p.z
    }
}

// ---- drops on the bubbles ----

/** Takes [group] off its stack first, so leaving one by one doesn't re-lay the others out. */
private fun loosen(group: List<Pin>) = group.forEach { it.state.stack = null }

/**
 * Trash: the snips pop and a puff of comic smoke takes their place, sized to them; the bin's lid
 * drops shut and the bubbles go once the smoke has cleared.
 */
internal fun KeeperService.throwAway(group: List<Pin>, dock: SnipDock?) {
    val shown = group.filter { it.isShown() }.map { it.shownRect() }
    loosen(group)
    group.forEach { it.vanish() }
    TrashPoof.sound(this)
    val ms = if (animOn() && shown.isNotEmpty()) TrashPoof(this).play(shown) else 0L
    if (dock != null) {
        main.postDelayed({ dock.closeLid() }, 140L)
        dock.dismissAfter(max(ms, 420L))
    }
    saveStates()
}

/**
 * Save: every snip in [group] is saved; each one that saved pours into the Save bubble (the top
 * last); one that failed stays (the top springs back to ([hx], [hy])). The bubbles go after.
 */
internal fun KeeperService.saveAll(group: List<Pin>, dock: SnipDock?, hx: Float, hy: Float) {
    val target = dock?.centerOf(SnipDock.Drop.SAVE)
    val results = HashMap<Pin, Boolean>()
    group.forEach { p ->
        p.save(flash = false) { ok ->
            results[p] = ok
            if (results.size < group.size) return@save
            val saved = group.filter { results[it] == true }
            val failed = group.filter { results[it] != true }
            val stackId = group.first().state.stack
            loosen(saved)
            if (failed.isNotEmpty()) {
                if (failed.first() === group.first()) group.first().returnTo(hx, hy)
                stackId?.let { layoutStack(it, animate = true) }
            }
            if (target == null) {
                saved.forEach { it.close() }
                dock?.dismiss()
                return@save
            }
            // Back ones first, the top last, a beat apart.
            val order = saved.asReversed()
            order.forEachIndexed { i, s ->
                main.postDelayed({
                    s.genieInto(target.x, target.y) { if (i == order.lastIndex) dock.gulp(SnipDock.Drop.SAVE) }
                }, i * 70L)
            }
            dock.dismissAfter(560L + order.size * 70L + 260L)
            saveStates()
        }
    }
}
