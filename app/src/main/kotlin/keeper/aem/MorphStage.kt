package keeper.aem

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.RenderNode
import android.view.View
import android.view.WindowManager

/**
 * One still, full-screen layer that snips are drawn on while they animate (resize, stacking,
 * flicks, the genie). Moving or resizing a snip's own window is applied by Android a frame apart
 * from its picture, which made the picture jump and sway; on this layer nothing moves but the
 * drawing. Hand-over is frame-exact both ways: the layer shows a snip first, then the snip's own
 * window hides it (and only then moves); at the end the snip's window shows it in place first,
 * then the layer lets it go.
 */
internal class MorphStage(private val svc: KeeperService) {

    private val items = LinkedHashMap<Pin, RenderNode>()
    private val view = StageView()
    private var attached = false
    private val IDLE_MS = 15_000L
    private val waiting = LinkedHashSet<Pin>()
    private var waitPosted = false
    /** Being handed back to their own windows. */
    private val handing = LinkedHashSet<Pin>()

    private val idle = Runnable {
        if (items.isEmpty() && attached) {
            svc.wm.removeQuietly(view)
            attached = false
        }
    }

    fun has(p: Pin) = items.containsKey(p)

    /** Starts drawing [pins] here; each one's window hides once this layer has shown it. Returns false when the layer can't be used. */
    fun take(pins: Collection<Pin>): Boolean {
        // One being handed back that has to move again stays here and hides again.
        pins.filter { it in handing }.forEach {
            handing.remove(it)
            waiting += it
        }
        val fresh = pins.filter { it !in items }
        if (fresh.isEmpty()) {
            postWait()
            return true
        }
        svc.main.removeCallbacks(idle)
        // Added once and kept (re-adding a full-screen window costs a slow first frame).
        if (!attach()) return false
        fresh.forEach {
            items[it] = RenderNode("snip")
            waiting += it
        }
        postWait()
        return true
    }

    private fun postWait() {
        view.invalidate()
        if (waiting.isNotEmpty() && !waitPosted) {
            waitPosted = true
            // Once a frame that shows them is on screen, their own windows may hide them (or a
            // moment later, should that frame never come).
            view.post {
                var ran = false
                val go = {
                    if (!ran) {
                        ran = true
                        waitPosted = false
                        val ready = waiting.toList()
                        waiting.clear()
                        ready.forEach { if (it in items) it.stageShown() }
                    }
                }
                view.viewTreeObserver.registerFrameCommitCallback { go() }
                svc.main.postDelayed({ go() }, 150L)
                view.invalidate()
            }
        }
    }

    /** Draws [p] here without waiting: its window already shows nothing. */
    fun hold(p: Pin): Boolean {
        svc.main.removeCallbacks(idle)
        if (!attach()) return false
        waiting.remove(p)
        handing.remove(p)
        items.getOrPut(p) { RenderNode("snip") }
        view.invalidate()
        return true
    }

    /** A finger is on a snip: get the layer ready now, so the first animation frame isn't late. */
    fun warm() {
        attach()
        if (items.isEmpty()) {
            svc.main.removeCallbacks(idle)
            svc.main.postDelayed(idle, IDLE_MS)
        }
    }

    private fun attach(): Boolean {
        if (attached) return true
        val s = svc.screenSize()
        val lp = overlayParams(s.x, s.y).apply {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            x = 0
            y = 0
        }
        return try {
            svc.wm.addView(view, lp)
            attached = true
            true
        } catch (_: Exception) {
            false
        }
    }

    fun redraw() {
        if (attached) view.invalidate()
    }

    /** When nothing on the layer is moving any more, every snip goes back to its own window. */
    fun checkIdle() {
        if (items.isEmpty() || items.keys.any { it.animating }) return
        items.keys.filter { it !in handing }.forEach { p ->
            if (waiting.remove(p)) {
                // Its window never hid it: nothing to hand back.
                p.stageCancelled()
                drop(p)
            } else {
                handing += p
                p.stageRelease { if (handing.remove(p)) drop(p) }
            }
        }
    }

    /** [p] is gone (closed, saved, thrown away): stop drawing it at once. */
    fun forget(p: Pin) {
        waiting.remove(p)
        handing.remove(p)
        drop(p)
    }

    private fun drop(p: Pin) {
        items.remove(p)?.discardDisplayList()
        view.invalidate()
        if (items.isEmpty()) {
            svc.main.removeCallbacks(idle)
            svc.main.postDelayed(idle, IDLE_MS)
        }
    }

    fun removeNow() {
        items.keys.toList().forEach { it.stageForceOff() }
        items.clear()
        waiting.clear()
        handing.clear()
        svc.main.removeCallbacks(idle)
        if (attached) svc.wm.removeQuietly(view)
        attached = false
    }

    @SuppressLint("ViewConstructor")
    private inner class StageView : View(svc) {
        override fun onDraw(c: Canvas) {
            if (items.isEmpty()) return
            for ((p, node) in items.entries.sortedBy { it.key.z }) p.drawOnStage(c, node)
        }
    }
}
