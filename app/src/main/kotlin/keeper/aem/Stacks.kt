package keeper.aem

import android.graphics.BitmapFactory
import android.graphics.RectF
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/*
 * Making stacks and what happens to them as a whole. A stack itself is a [Deck].
 *
 * Three ways to make one: hold a snip over another for a moment (the other steps back to make
 * room) and let go; Stack All in the long-press menu; or pick several in Live Activity's tray.
 */

/** The stacks on screen. */
internal fun KeeperService.decks(): List<Deck> = pins.mapNotNull { it.deck }.distinct()

/** What a drop on Save or Trash takes: a stack goes as a whole, front one first. */
internal fun KeeperService.dropGroup(p: Pin): List<Pin> {
    val d = p.deck ?: return listOf(p)
    return listOf(p) + (d.cards - p)
}

/** The snip or stack under the finger at ([x], [y]), other than [dragged]'s own. */
internal fun KeeperService.stackTargetAt(x: Float, y: Float, dragged: Pin): Pin? =
    pins.sortedByDescending { it.z }.firstOrNull { p ->
        p !== dragged && (dragged.deck == null || p.deck !== dragged.deck) && p.deck?.active != true &&
            p.isShown() && p.targetRect().contains(x, y)
    }

/** One stack out of [leads] (single snips or the front ones of stacks), first in front, at ([cx], [cy]). */
private fun KeeperService.join(leads: List<Pin>, cx: Float, cy: Float) {
    val now = leads.map { it.deck?.finishNow() ?: it }
    val from = LinkedHashMap<Pin, Deck.Spot>()
    now.forEach { l ->
        val first = Deck.Spot(l.seenRect(), l.state.alpha, l.roomDim)
        val d = l.deck
        if (d == null) from[l] = first else d.spots(first).forEach { (p, spot) -> from[p] = spot }
    }
    now.mapNotNull { it.deck }.forEach { it.letGo() }
    from.keys.forEach { it.freeForStack() }
    Deck(this, from.keys.toList()).gather(from, now, cx, cy)
}

/** [a] (or its stack) goes in front of [onto] (or its stack), where that is. */
internal fun KeeperService.stack(a: Pin, onto: Pin) {
    val r = onto.targetRect()
    join(listOf(a, onto), r.centerX(), r.centerY())
}

/** Snips and stacks [p] could take in with Stack All. */
internal fun KeeperService.others(p: Pin): List<Pin> =
    pins.filter { it !== p && it.isShown() && !it.state.locked && (p.deck == null || it.deck !== p.deck) }.sortedByDescending { it.z }

/** Everything on screen becomes one stack where [front] is, with [front] in front. */
internal fun KeeperService.stackAll(front: Pin) {
    val rest = others(front)
    if (rest.isEmpty()) return
    val r = front.targetRect()
    join(listOf(front) + rest, r.centerX(), r.centerY())
}

/**
 * Several snips from History as one stack in the middle of the screen, in the order they were
 * picked, the first in front. Each comes from its place in [from] (the tray).
 */
internal fun KeeperService.pinStack(files: List<File>, from: List<RectF>) {
    if (!enabled()) return
    io.execute {
        val s = screenSize()
        val loaded = files.zip(from).mapNotNull { (f, r) ->
            val b = try {
                BitmapFactory.decodeFile(f.path)
            } catch (_: Throwable) {
                null
            } ?: return@mapNotNull null
            val k = min(1f, min(0.8f * s.x / b.width, 0.55f * s.y / b.height))
            val st = PinState(UUID.randomUUID().toString(), 0.5f, 0.5f, k, 1f, 1f, false)
            store.writeImage(st.id, b)
            Triple(st, b, r)
        }
        main.post {
            if (KeeperService.instance !== this || !enabled()) return@post
            if (!Prefs.on(this, Prefs.KEEP_OLD)) closeAll()
            val new = loaded.take(max(0, KeeperService.MAX_PINS - pins.size)).map { (st, b, r) ->
                Pin(this, b, st).also {
                    pins += it
                    it.attachHidden()
                } to r
            }
            when (new.size) {
                0 -> return@post
                1 -> new[0].first.showAlone(s.x / 2f, s.y / 2f)
                else -> Deck(this, new.map { it.first }).gather(new.associate { (p, r) -> p to Deck.Spot(r, 1f) }, emptyList(), s.x / 2f, s.y / 2f)
            }
            saveStates()
        }
    }
}

// ---- drops on the bubbles ----

/**
 * Trash: the snip hops up and falls into the bin (a stack's snips one after another, see [TossFx]);
 * when the last one is in, the lid drops shut and a puff of comic smoke comes up round the bin, more
 * of it for bigger snips. The bubbles go once it has cleared.
 */
internal fun KeeperService.throwAway(lead: Pin, dock: SnipDock?) {
    val group = dropGroup(lead)
    val r = lead.seenRect()
    val first = Deck.Spot(r, lead.state.alpha)
    val cards = (lead.deck?.spots(first) ?: listOf(lead to first)).filter { it.second.alpha > 0f }
    val to = if (animOn()) dock?.give(SnipDock.Drop.CLOSE) else null
    lead.deck?.letGo()
    group.drop(1).forEach { it.vanish() }
    if (to == null) {
        lead.vanish()
        TrashPoof.sound(this)
        dock?.dismiss()
    } else {
        val size = (sqrt(r.width() * r.height()) * 0.42f).coerceIn(dp(56f), dp(120f)) / 2f
        val ms = lead.play(TossFx(this, cards, to.x, to.y, to.r)) {
            TrashPoof.sound(this)
            TrashPoof(this).play(listOf(RectF(to.x - size, to.y - size, to.x + size, to.y + size)))
        }
        dock?.dismissAfter(max(0L, ms - 170L))
    }
    saveStates()
}

/**
 * Save: all of [lead]'s stack is saved, then it goes into the Save bubble (see [SaveFx]) and the
 * bubbles follow. If anything couldn't be saved, nothing closes and it springs back to ([hx], [hy]).
 */
internal fun KeeperService.saveAll(lead: Pin, dock: SnipDock?, hx: Float, hy: Float) {
    val group = dropGroup(lead)
    var left = group.size
    var bad = false
    group.forEach { p ->
        p.save(show = false) { ok ->
            if (!ok) bad = true
            if (--left > 0) return@save
            if (bad) {
                dock?.dismiss()
                lead.buzz(false)
                lead.returnTo(hx, hy)
                return@save
            }
            val to = dock?.give(SnipDock.Drop.SAVE)
            lead.deck?.letGo()
            group.drop(1).forEach { it.vanish() }
            if (to == null) {
                lead.buzz(true)
                lead.close()
                dock?.dismiss()
            } else {
                dock.dismissAfter(lead.saveInto(to))
            }
            saveStates()
        }
    }
}
