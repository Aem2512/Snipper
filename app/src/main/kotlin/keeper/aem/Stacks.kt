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

/**
 * Places the snips behind [m]'s top. Each keeps its own size if it fits in a box a little smaller
 * than the top (5% a step, never under 80%), else it is fitted into that box; each peeks out above
 * the top (below it near the top of the screen) a little more than the one before.
 */
private fun KeeperService.placeBehind(m: List<Pin>, how: Place) {
    val r = m[0].targetRect()
    val peeks = floatArrayOf(0f, dp(16f), dp(28f), dp(38f), dp(46f))
    val deepest = min(m.size - 1, VISIBLE_BEHIND)
    val up = r.top - peeks[deepest] >= dp(28f)
    for (k in 1 until m.size) {
        val p = m[k]
        if (p.flying) continue
        val step = min(k, VISIBLE_BEHIND)
        val f = max(0.8f, 1f - 0.05f * step)
        val fit = min(r.width() * f / p.bmpW, r.height() * f / p.bmpH)
        val sc = min(p.state.scale, fit)
        val w = p.bmpW * sc
        val h = p.bmpH * sc
        val x = r.centerX() - w / 2f
        val y = if (up) r.top - peeks[step] else r.bottom + peeks[step] - h
        val shown = k <= VISIBLE_BEHIND
        p.setRole(if (shown) Pin.Role.BEHIND else Pin.Role.HIDDEN)
        when {
            !shown -> p.morphTo(sc, x, y, animate = false)
            how == Place.FOLLOW -> p.followTo(sc, x, y, step)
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
 * A swipe (or tap) on a stack's top at [vx] px/s, from [home] (where the top was before the swipe).
 * The top is thrown that way, further and faster the harder the flick and the wider the snip,
 * with motion blur; the next snip comes up at its own size where the stack was; the thrown one
 * then slides under the pile to the back.
 */
internal fun KeeperService.flickCycle(top: Pin, vx: Float, home: RectF) {
    val id = top.state.stack ?: return
    val m = stackOf(id)
    if (m.size < 2 || m[0] !== top) return
    top.state.stackAt = m.minOf { it.state.stackAt } - 1
    val next = m[1]
    if (!animOn()) {
        layoutStack(id, animate = false, anchor = home)
        fixZ(id)
        saveStates()
        return
    }
    // Thrown aside, staying on top while it flies.
    val from = top.shownRect()
    val w = from.width()
    // From where it is now (a swipe may already have carried it part of the way).
    val dist = sign(vx) * (abs(vx) * 0.12f).coerceIn(w * 0.4f, w * 0.95f)
    val tx = from.left + dist
    val ty = from.top + (home.top - from.top) * 0.6f
    top.flying = true
    top.morphTo(top.curScale, tx, ty, animate = true, stiffness = 210f, damping = 0.86f, velocity = abs(vx), follow = false, done = {
        top.flying = false
        top.setRole(if (stackOf(id).indexOf(top) <= VISIBLE_BEHIND) Pin.Role.BEHIND else Pin.Role.HIDDEN)
        fixZ(id)
        val now = stackOf(id)
        if (now.size >= 2) placeBehind(now, Place.ANIMATE) else layoutStack(id, animate = true)
    })
    // The next one rises into the top's place with a soft pop.
    next.setRole(Pin.Role.TOP)
    next.morphTo(next.state.scale, home.centerX() - next.bmpW * next.state.scale / 2f,
        home.centerY() - next.bmpH * next.state.scale / 2f, animate = true, stiffness = 300f, damping = 0.74f)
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
