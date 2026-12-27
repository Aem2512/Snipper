package keeper.aem

import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The drop targets shown at the bottom centre while a snip is dragged: separate round glass
 * buttons, Trash on the left, QR in the middle, Save on the right. They lean up towards the finger, the one under it lifts and
 * fills with its colour, and letting go there runs it. The window never takes touches; the
 * dragged snip reports the finger's position.
 */
internal class SnipDock(private val svc: KeeperService, hasQr: Boolean) {

    enum class Drop { SAVE, QR, CLOSE, CLOSE_ALL }

    private val g = Glass(svc)
    private val size = svc.dp(56f)
    private val gap = svc.dp(28f)
    // Tall and reaching the bottom of the screen, so buttons rising from below (and lifting,
    // growing, blurring) are never cut by the window's edge. They rest where they always did:
    // 56 dp above the bottom.
    private val height = svc.dp(240f).roundToInt()
    private val restTop = height - size - svc.dp(56f)

    private inner class Target(val drop: Drop, icon: Int, val idleInk: Int, val fill: Int) {
        val root = FrameLayout(svc)
        val blur = ImageView(svc).apply { scaleType = ImageView.ScaleType.FIT_XY }
        val tint = View(svc)
        val color = View(svc)
        val icon = ImageView(svc)
        /** Trash only: its lid, which hops up and tips open while a snip is over it. */
        val lid: ImageView? = if (drop == Drop.CLOSE) ImageView(svc) else null
        var left = 0f
        var on = false
        /** Blur while appearing (sharpens as it settles) plus motion blur along its vertical speed. */
        var revealBlur = 0f
        var motionBlur = 0f
        val lift = spring(DynamicAnimation.TRANSLATION_Y, 0f).apply {
            addUpdateListener { _, _, v ->
                motionBlur = kotlin.math.min(svc.dp(9f), kotlin.math.abs(v) * 0.012f)
                applyBlur()
            }
            addEndListener { _, _, _, _ ->
                motionBlur = 0f
                applyBlur()
            }
        }
        val sx = spring(DynamicAnimation.SCALE_X, 1f)
        val sy = spring(DynamicAnimation.SCALE_Y, 1f)

        init {
            val m = FrameLayout.LayoutParams.MATCH_PARENT
            root.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, view.height / 2f)
                }
            }
            root.clipToOutline = true
            root.foreground = GradientDrawable().apply {
                cornerRadius = size / 2
                setStroke(svc.dp(1f).roundToInt().coerceAtLeast(1), g.edge)
            }
            root.addView(blur, FrameLayout.LayoutParams(m, m))
            tint.setBackgroundColor(g.tintNoBlur)
            root.addView(tint, FrameLayout.LayoutParams(m, m))
            color.setBackgroundColor(fill)
            color.alpha = 0f
            root.addView(color, FrameLayout.LayoutParams(m, m))
            this.icon.setImageResource(icon)
            this.icon.imageTintList = ColorStateList.valueOf(idleInk)
            val s = svc.dp(24f).roundToInt()
            root.addView(this.icon, FrameLayout.LayoutParams(s, s, Gravity.CENTER))
            lid?.let {
                it.setImageResource(R.drawable.ic_trash_lid)
                it.imageTintList = ColorStateList.valueOf(idleInk)
                it.pivotX = s * 0.8f
                it.pivotY = s * 0.25f
                root.addView(it, FrameLayout.LayoutParams(s, s, Gravity.CENTER))
            }
        }

        /** Hops the lid up and tips it open, or drops it shut with a little bounce. */
        fun openLid(open: Boolean) {
            val l = lid ?: return
            l.animate().cancel()
            l.animate().translationY(if (open) -svc.dp(3.5f) else 0f).rotation(if (open) -22f else 0f)
                .setDuration(svc.dur(if (open) 300 else 260))
                .setInterpolator(if (open) android.view.animation.OvershootInterpolator(2.6f) else android.view.animation.BounceInterpolator())
                .start()
        }

        private fun spring(prop: DynamicAnimation.ViewProperty, at: Float) =
            SpringAnimation(root, prop).apply {
                spring = SpringForce(at).setStiffness(520f).setDampingRatio(0.66f)
            }

        fun moveTo(y: Float, scale: Float) {
            if (!svc.animOn()) {
                root.translationY = y
                root.scaleX = scale
                root.scaleY = scale
                return
            }
            lift.animateToFinalPosition(y)
            sx.animateToFinalPosition(scale)
            sy.animateToFinalPosition(scale)
        }

        fun highlight(value: Boolean) {
            if (on == value) return
            on = value
            color.animate().alpha(if (value) 1f else 0f).setDuration(svc.dur(160)).setInterpolator(EASE).start()
            icon.imageTintList = ColorStateList.valueOf(if (value) Color.WHITE else idleInk)
            lid?.imageTintList = ColorStateList.valueOf(if (value) Color.WHITE else idleInk)
            openLid(value)
        }

        fun applyBlur() {
            val ry = revealBlur + motionBlur
            root.setRenderEffect(
                if (ry < 0.5f) null
                else RenderEffect.createBlurEffect(max(revealBlur, 0.1f), ry, Shader.TileMode.DECAL)
            )
        }

        fun cancel() {
            lift.cancel()
            sx.cancel()
            sy.cancel()
        }
    }

    private val targets = buildList {
        if (Prefs.on(svc, Prefs.BTN_CLOSE)) add(Target(Drop.CLOSE, R.drawable.ic_trash_body, g.red, g.red))
        if (hasQr && Prefs.on(svc, Prefs.BTN_QR)) add(Target(Drop.QR, R.drawable.ic_link, g.accent, g.accent))
        if (Prefs.on(svc, Prefs.BTN_SAVE)) add(Target(Drop.SAVE, R.drawable.ic_save, g.ink, 0xFF34C759.toInt()))
    }

    val empty get() = targets.isEmpty()

    /** Still on screen (or about to be). */
    val live get() = !gone

    private val window = FrameLayout(svc).apply {
        clipChildren = false
    }
    private var screenW = 0
    private var top = 0
    private var current: Target? = null
    private var allPill: TextView? = null
    private var gone = false

    /** Holding the snip on Close with several on screen turns it into Close All. */
    private val armAll = Runnable { showCloseAll() }

    /**
     * Adds the buttons; [small] is the screen right before, already shrunk and blurred (see
     * [blurredSmall]), [snip] where the snip was in it.
     */
    fun show(small: Bitmap?, snip: RectF) {
        if (gone || empty) {
            small?.recycle()
            return
        }
        val s = svc.screenSize()
        screenW = s.x
        top = s.y - height
        val total = targets.size * size + (targets.size - 1) * gap
        var x = (s.x - total) / 2f
        val px = size.roundToInt()
        targets.forEach { t ->
            t.left = x
            window.addView(t.root, FrameLayout.LayoutParams(px, px).apply {
                leftMargin = x.roundToInt()
                topMargin = restTop.roundToInt()
            })
            val y = top + restTop
            // Where the snip itself covered a button's spot, its picture would show in the glass.
            if (small != null && !RectF.intersects(snip, RectF(x, y, x + size, y + size))) {
                t.blur.setImageBitmap(small)
                t.blur.layoutParams = FrameLayout.LayoutParams(s.x, s.y)
                t.blur.translationX = -x
                t.blur.translationY = -y
                t.tint.setBackgroundColor(g.tint)
            }
            x += size + gap
        }
        val lp = overlayParams(s.x, height).apply {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            this.x = 0
            y = top
        }
        try {
            svc.wm.addView(window, lp)
        } catch (_: Exception) {
            gone = true
            return
        }
        if (!svc.animOn()) return
        // SwiftUI-style entrance: each button rises out of a soft, see-through blur and sharpens
        // into glass as it settles, with motion blur while it moves.
        val maxBlur = svc.dp(10f)
        targets.forEachIndexed { i, t ->
            t.root.alpha = 0f
            t.root.translationY = svc.dp(40f)
            t.root.scaleX = 0.6f
            t.root.scaleY = 0.6f
            t.revealBlur = maxBlur
            t.applyBlur()
            val delay = i * 35L
            t.root.animate().alpha(1f).setStartDelay(delay).setDuration(220).setInterpolator(EASE).start()
            ValueAnimator.ofFloat(1f, 0f).apply {
                startDelay = delay
                duration = 300
                interpolator = EASE
                addUpdateListener {
                    t.revealBlur = maxBlur * (it.animatedValue as Float)
                    t.applyBlur()
                }
                start()
            }
            if (delay == 0L) t.moveTo(0f, 1f) else svc.main.postDelayed({ if (!gone) t.moveTo(0f, 1f) }, delay)
        }
    }

    /** The finger is at ([x], [y]) on screen. Returns true while it is over a button. */
    fun track(x: Float, y: Float): Boolean {
        if (gone || !window.isAttachedToWindow) return false
        val cy = top + restTop + size / 2
        fun dist(t: Target) = hypot(x - (t.left + size / 2), y - cy)
        val held = current
        // The button already chosen holds on a little longer, so it never flickers at its edge.
        val next = if (held != null && dist(held) < svc.dp(64f)) held
        else targets.minByOrNull { dist(it) }?.takeIf { dist(it) < svc.dp(52f) }
        if (next !== held) {
            svc.main.removeCallbacks(armAll)
            hideCloseAll()
            current = next
            if (next != null) {
                window.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                if (next.drop == Drop.CLOSE && svc.pins.size > 1) svc.main.postDelayed(armAll, 900L)
            }
        }
        targets.forEach { t ->
            t.highlight(t === next)
            if (t === next) {
                t.moveTo(-svc.dp(22f), 1.24f)
            } else {
                val near = (1f - dist(t) / svc.dp(200f)).coerceIn(0f, 1f)
                t.moveTo(-svc.dp(12f) * near, 1f + 0.06f * near)
            }
        }
        return next != null
    }

    /** What letting go here does, or null when the finger is not on a button. */
    fun chosen(): Drop? = when {
        allPill != null -> Drop.CLOSE_ALL
        else -> current?.drop
    }

    private fun showCloseAll() {
        val t = current ?: return
        if (gone || allPill != null) return
        window.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val w = svc.dp(140f)
        val h = svc.dp(48f)
        val pill = TextView(svc).apply {
            text = "Close All ${svc.pins.size}"
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = h / 2
                setColor(g.red)
            }
        }
        allPill = pill
        val x = (t.left + size / 2 - w / 2).coerceIn(svc.dp(10f), max(svc.dp(10f), screenW - w - svc.dp(10f)))
        window.addView(pill, FrameLayout.LayoutParams(w.roundToInt(), h.roundToInt()).apply {
            leftMargin = x.roundToInt()
            topMargin = (restTop + (size - h) / 2 - svc.dp(22f)).roundToInt()
        })
        t.root.visibility = View.INVISIBLE
        pill.alpha = 0f
        pill.scaleX = 0.6f
        pill.animate().alpha(1f).scaleX(1f).setDuration(svc.dur(260)).setInterpolator(EASE).start()
    }

    private fun hideCloseAll() {
        val pill = allPill ?: return
        allPill = null
        window.removeView(pill)
        targets.forEach { it.root.visibility = View.VISIBLE }
    }

    /** The middle of [d]'s button on screen (where it is lifted to now), or null when it isn't shown. */
    fun centerOf(d: Drop): PointF? {
        val t = targets.firstOrNull { it.drop == d } ?: return null
        if (gone || !window.isAttachedToWindow) return null
        return PointF(t.left + size / 2f, top + restTop + size / 2f + t.root.translationY)
    }

    /** The snips are in the bin: its lid drops shut. */
    fun closeLid() {
        targets.firstOrNull { it.drop == Drop.CLOSE }?.openLid(false)
    }

    /** A button's middle and radius on screen. */
    class Spot(val x: Float, val y: Float, val r: Float)

    /**
     * The Save button leaves its place to the one [SaveFx] draws there, which looks the same and
     * then takes the snip in. Null when it isn't on screen.
     */
    fun giveSave(): Spot? {
        val t = targets.firstOrNull { it.drop == Drop.SAVE } ?: return null
        val c = centerOf(Drop.SAVE) ?: return null
        t.cancel()
        t.root.animate().cancel()
        t.root.animate().alpha(0f).setStartDelay(40).setDuration(svc.dur(70)).start()
        return Spot(c.x, c.y, size / 2f * t.root.scaleX)
    }

    /** Stays up for [ms] (a drop's animation), then sinks away. */
    fun dismissAfter(ms: Long) {
        if (gone) return
        svc.main.removeCallbacks(armAll)
        svc.main.postDelayed({ dismiss() }, svc.dur(ms))
    }

    /** Sinks the buttons away and removes the window. */
    fun dismiss() {
        if (gone) return
        gone = true
        svc.main.removeCallbacks(armAll)
        targets.forEach { it.cancel() }
        // Let go before the first frame (a quick flick): nothing to animate, just take it away.
        if (!window.isAttachedToWindow) {
            svc.wm.removeQuietly(window)
            return
        }
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = svc.dur(220)
            interpolator = STANDARD
            addUpdateListener {
                val v = it.animatedValue as Float
                window.alpha = 1f - v
                window.translationY = svc.dp(24f) * v
                // Blurs as it sinks away, the entrance in reverse.
                val r = svc.dp(8f) * v
                window.setRenderEffect(if (r < 0.5f) null else RenderEffect.createBlurEffect(r, r, Shader.TileMode.DECAL))
            }
            start()
        }
        svc.main.postDelayed({ svc.wm.removeQuietly(window) }, svc.dur(230))
    }

    fun removeNow() {
        gone = true
        svc.main.removeCallbacks(armAll)
        targets.forEach { it.cancel() }
        svc.wm.removeQuietly(window)
    }
}
