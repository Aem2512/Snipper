package keeper.aem

import android.graphics.RectF
import java.util.UUID
import kotlin.math.min

/*
 * Stacks: drop a snip on another and they stack. The top snip keeps its own size and place; the
 * two snips behind it are fitted inside it (whatever their shape) and peek out above it, a little
 * smaller each, so every one stays visible. Older snips in the stack wait, hidden, behind those.
 * A sideways flick on the top snip brings the next one forward at its own size.
 */

/** Members of stack [id], top first. */
internal fun KeeperService.stackOf(id: String?): List<Pin> =
    if (id == null) emptyList() else pins.filter { it.state.stack == id }.sortedByDescending { it.state.stackAt }

/** The top (or single) snip under the finger at ([x], [y]), other than [dragged]'s own stack. */
internal fun KeeperService.stackTargetAt(x: Float, y: Float, dragged: Pin): Pin? =
    pins.asReversed().firstOrNull { p ->
        p !== dragged &&
            (dragged.state.stack == null || p.state.stack != dragged.state.stack) &&
            (p.role == Pin.Role.SOLO || p.role == Pin.Role.TOP) &&
            p.isShown() && p.targetRect().contains(x, y)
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
    moving.forEach {
        it.state.stack = id
        it.state.stackAt = next--
    }
    layoutStack(id, animate = true, anchor = onto.targetRect())
    fixZ(id)
    saveStates()
}

/**
 * Lays stack [id] out. The top gets its own size, centred on [anchor] when given; the next two are
 * fitted inside a box a step smaller than the top on every side and peek out above it by 12 dp
 * each (below it when the top is near the top of the screen); the rest wait hidden behind them.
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
    placeBehind(m, animate)
}

/** Fits and places the snips behind [m]'s top (also called while the top moves or resizes). */
private fun KeeperService.placeBehind(m: List<Pin>, animate: Boolean) {
    val r = m[0].targetRect()
    val peek = dp(12f)
    val inset = dp(10f)
    val up = r.top - 2 * peek >= dp(24f)
    for (k in 1 until m.size) {
        val p = m[k]
        val step = min(k, 2)
        val bw = (r.width() - 2 * inset * step).coerceAtLeast(dp(24f))
        val bh = (r.height() - 2 * inset * step).coerceAtLeast(dp(24f))
        val sc = min(bw / p.bmpW, bh / p.bmpH)
        val w = p.bmpW * sc
        val h = p.bmpH * sc
        val x = r.centerX() - w / 2f
        val y = if (up) r.top - peek * step else r.bottom + peek * step - h
        p.setRole(if (k > 2) Pin.Role.HIDDEN else Pin.Role.BEHIND)
        p.morphTo(sc, x, y, animate && k <= 2)
    }
}

/** The top moved or changed size: the snips behind it follow. */
internal fun KeeperService.followTop(top: Pin, animate: Boolean) {
    val m = stackOf(top.state.stack)
    if (m.size < 2 || m[0] !== top) return
    placeBehind(m, animate)
}

/** A sideways flick on the top: [toBack] sends it behind, otherwise the last one comes forward. */
internal fun KeeperService.cycle(top: Pin, toBack: Boolean) {
    val id = top.state.stack ?: return
    val m = stackOf(id)
    if (m.size < 2) return
    val anchor = top.targetRect()
    if (toBack) top.state.stackAt = m.minOf { it.state.stackAt } - 1
    else m.last().state.stackAt = m.first().state.stackAt + 1
    layoutStack(id, animate = true, anchor = anchor)
    fixZ(id)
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
    for (p in stackOf(id).take(3).asReversed()) {
        if (p.z < last) p.bringToFront()
        last = p.z
    }
}
