package keeper.aem

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.content.FileProvider
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.FlingAnimation
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A floating snip. Drag to move (it keeps gliding when flicked), pinch to resize, double-tap to go
 * back to the snipped size, long-press for the menu (copy, save, share, original size, opacity,
 * click-through). While it is dragged, Save, QR and Close wait at the bottom of the screen: drop
 * the snip on one to use it (see [SnipDock]). A click-through pin lets touches pass to the app below; its
 * small lock button turns that off again.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class Pin(private val svc: KeeperService, private val bmp: Bitmap, val state: PinState) {

    /** Text of a QR code found in this snip, if any. */
    var qr: String? = null

    enum class Role { SOLO, TOP, BEHIND, HIDDEN }

    /** Its place in a stack: on its own, on top, showing behind the top, or hidden further back. */
    var role = Role.SOLO
        private set

    /** The size it is shown at: its own [PinState.scale], or smaller while it sits behind a stack's top. */
    var curScale = state.scale
        private set

    /** Window order: a window added later is drawn above earlier ones. */
    var z = 0L
        private set

    val bmpW get() = bmp.width.toFloat()
    val bmpH get() = bmp.height.toFloat()

    /** Image top-left on screen (not View.x/y, which would move the picture inside its window); the window is larger by [pad] on every side for the shadow. */
    private var posX = 0f
    private var posY = 0f
    private var pad = 0
    private var radius = 0f
    private var shadowOn = false

    private val view = PinView()
    private val lp = overlayParams(1, 1)
    private var attached = false
    private var hidden = false
    private var closing = false
    private var menu: PinMenu? = null
    private var knob: View? = null
    private var knobLp: WindowManager.LayoutParams? = null

    private var anim: ValueAnimator? = null
    private var flingX: FlingAnimation? = null
    private var flingY: FlingAnimation? = null
    private var springX: SpringAnimation? = null
    private var springY: SpringAnimation? = null

    private val iw get() = (bmp.width * curScale).roundToInt().coerceAtLeast(1)
    private val ih get() = (bmp.height * curScale).roundToInt().coerceAtLeast(1)

    private val minScale get() = min(state.baseScale, svc.dp(48f) / max(bmp.width, bmp.height))
    private val maxScale: Float
        get() {
            val s = svc.screenSize()
            return max(state.baseScale, 1.5f * max(s.x, s.y) / max(bmp.width, bmp.height))
        }

    // ---- window ----

    /** Shadow (or reveal) margin; the glow and a tilted snip behind a stack need more, see [refreshPad]. */
    private var basePad = 0
    private var glowPad = 0
    /** The margin the window was last laid out with. */
    private var lpPad = 0

    private fun readStyle() {
        shadowOn = Prefs.on(svc, Prefs.SHADOW)
        basePad = when {
            shadowOn -> svc.dp(20f).roundToInt()
            svc.animOn() -> svc.dp(6f).roundToInt()   // room for the reveal's small overshoot
            else -> 0
        }
        // One fixed, rounded-square corner for every snip, whatever its size.
        radius = if (Prefs.on(svc, Prefs.ROUND)) svc.dp(12f) else 0f
        refreshPad()
    }

    private fun refreshPad() {
        val rot = if (role == Role.BEHIND || tiltNow != 0f) (max(iw, ih) * 0.09f + svc.dp(4f)).roundToInt() else 0
        pad = max(basePad + rot, glowPad)
    }

    private fun setLayout() {
        refreshPad()
        lpPad = pad
        lp.width = iw + 2 * pad
        lp.height = ih + 2 * pad
        lp.x = posX.roundToInt() - pad
        lp.y = posY.roundToInt() - pad
    }

    private fun update() {
        setLayout()
        if (!attached) return
        pushLayout()
        if (role == Role.TOP) svc.followTop(this, animate = false)
    }

    // ---- changing a stack's top snip with a tap: it floats away into a soft blur, the next rises ----

    /** Extra blur (px) and opacity while it floats on the stage. */
    private var floatBlur = 0f
    private var floatAlpha = 1f
    private var floatAnim: ValueAnimator? = null

    /** Eases its float blur and opacity to [blur] and [alpha] over [ms]; [end] runs when it gets there. */
    fun floatTo(blur: Float, alpha: Float, ms: Long, curve: android.animation.TimeInterpolator, end: () -> Unit = {}) {
        floatAnim?.cancel()
        if (!svc.animOn()) {
            floatBlur = 0f
            floatAlpha = 1f
            end()
            return
        }
        val b0 = floatBlur
        val a0 = floatAlpha
        floatAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            interpolator = curve
            addUpdateListener {
                val t = it.animatedValue as Float
                floatBlur = b0 + (blur - b0) * t
                floatAlpha = a0 + (alpha - a0) * t
                view.invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (floatAnim === animation) floatAnim = null
                    if (cancelled) return
                    end()
                    if (svc.stage.has(this@Pin)) svc.main.post { svc.stage.checkIdle() }
                }
            })
            start()
        }
    }


    /**
     * Sends [lp] to the window. While the snip is being handed over to the [MorphStage] (still
     * showing in its own window) the move waits, so the window never jumps with the picture in it.
     */
    private fun pushLayout() {
        if (!attached) return
        if (stageSt == StageSt.TAKING || stageSt == StageSt.HIDING) {
            layoutDirty = true
            view.invalidate()
            return
        }
        layoutDirty = false
        try {
            svc.wm.updateViewLayout(view, lp)
        } catch (_: Exception) {
        }
        placeKnob()
        if (stageSt == StageSt.ON) view.invalidate()
    }

    fun attachAt(x0: Float, y0: Float, animate: Boolean) {
        readStyle()
        posX = x0
        posY = y0
        clampNow()
        applyTouchable()
        setLayout()
        val fade = animate && svc.animOn()
        view.alpha = if (fade) 0f else state.alpha
        try {
            svc.wm.addView(view, lp)
        } catch (_: Exception) {
            svc.removePin(this)
            return
        }
        attached = true
        z = ++svc.zCounter
        updateFractions()
        if (fade) reveal()
        if (state.locked) showKnob()
    }

    fun attachFromState() {
        val s = svc.screenSize()
        attachAt(state.cx * s.x - iw / 2f, state.cy * s.y - ih / 2f, animate = true)
    }

    private var revealX: SpringAnimation? = null
    private var revealY: SpringAnimation? = null
    private var revealBlur: ValueAnimator? = null

    /**
     * The entrance, after the original 3D Touch peek: the snip comes into focus out of a blur while
     * it grows on an underdamped spring, so it overshoots a touch past full size and settles.
     */
    private fun reveal() {
        val from = 0.6f
        view.scaleX = from
        view.scaleY = from
        view.animate().alpha(state.alpha).setDuration(240).setInterpolator(EASE).start()
        fun grow(prop: DynamicAnimation.ViewProperty) = SpringAnimation(view, prop).apply {
            spring = SpringForce(1f).setStiffness(300f).setDampingRatio(0.64f)
            setStartValue(from)
            start()
        }
        revealX = grow(DynamicAnimation.SCALE_X)
        revealY = grow(DynamicAnimation.SCALE_Y)
        val maxBlur = svc.dp(14f)
        revealBlur = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 520
            interpolator = EASE
            addUpdateListener {
                val r = maxBlur * (it.animatedValue as Float)
                view.setRenderEffect(if (r < 0.5f) null else RenderEffect.createBlurEffect(r, r, Shader.TileMode.DECAL))
            }
            start()
        }
    }

    /** Stops the entrance where it is and makes the snip sharp. */
    private fun endReveal() {
        revealX?.cancel()
        revealY?.cancel()
        revealBlur?.cancel()
        revealX = null
        revealY = null
        revealBlur = null
        view.setRenderEffect(null)
    }

    /** Rounded corners or shadow changed in Settings. */
    fun restyle() {
        if (!attached || closing) return
        readStyle()
        update()
        view.invalidate()
    }

    /** Screen rotated or resized: keep the same relative place. */
    fun onScreenChanged() {
        if (!attached || closing || role == Role.BEHIND || role == Role.HIDDEN) return
        stopMotion()
        closeMenu()
        endDrag()
        val s = svc.screenSize()
        posX = state.cx * s.x - iw / 2f
        posY = state.cy * s.y - ih / 2f
        clampNow()
        update()
    }

    private fun updateFractions() {
        val s = svc.screenSize()
        state.cx = (posX + iw / 2f) / s.x
        state.cy = (posY + ih / 2f) / s.y
    }

    /** Allowed range for the image's top-left: at least 40 dp stays on screen. */
    private fun rangeX(): ClosedFloatingPointRange<Float> {
        val k = min(svc.dp(40f), iw.toFloat())
        return (k - iw)..(svc.screenSize().x - k)
    }

    private fun rangeY(): ClosedFloatingPointRange<Float> {
        val k = min(svc.dp(40f), ih.toFloat())
        return (k - ih)..(svc.screenSize().y - k)
    }

    private fun clampNow() {
        posX = posX.coerceIn(rangeX())
        posY = posY.coerceIn(rangeY())
    }

    private fun applyTouchable() {
        lp.flags = if (state.locked || role == Role.BEHIND || role == Role.HIDDEN) {
            lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
    }

    /**
     * Hides the snip while a screenshot is taken: a quick fade over [fadeMs] (0 = at once), then
     * invisible. It fades back in afterwards.
     */
    fun setHidden(hide: Boolean, fadeMs: Long = 0) {
        if (!attached || closing || hide == hidden) return
        hidden = hide
        if (hide) endDrag()
        view.animate().cancel()
        knob?.animate()?.cancel()
        endReveal()
        cancelPress()
        if (hide) {
            if (fadeMs > 0) {
                view.animate().alpha(0f).scaleX(0.96f).scaleY(0.96f).setDuration(fadeMs).setInterpolator(STANDARD)
                    .withEndAction { view.visibility = View.INVISIBLE }.start()
                knob?.let { k ->
                    k.animate().alpha(0f).setDuration(fadeMs).setInterpolator(STANDARD)
                        .withEndAction { k.visibility = View.INVISIBLE }.start()
                }
            } else {
                view.visibility = View.INVISIBLE
                knob?.visibility = View.INVISIBLE
            }
        } else {
            view.alpha = 0f
            view.scaleX = 1f
            view.scaleY = 1f
            view.visibility = View.VISIBLE
            view.animate().alpha(shownAlpha()).setDuration(svc.dur(260)).setInterpolator(EASE).start()
            knob?.let {
                it.alpha = 0f
                it.visibility = View.VISIBLE
                it.animate().alpha(KNOB_ALPHA).setDuration(svc.dur(260)).setInterpolator(EASE).start()
            }
        }
    }

    /** Animated close; removes the pin and its image. */
    fun close() {
        if (closing) return
        closing = true
        stopMotion()
        closeMenu()
        endDrag()
        hideKnob()
        svc.removePin(this)
        if (!attached) return
        endReveal()
        cancelPress()
        view.animate().cancel()
        view.animate().alpha(0f).scaleX(0.88f).scaleY(0.88f).setDuration(svc.dur(220))
            .setInterpolator(STANDARD).withEndAction { detach() }.start()
    }

    /** Snipper switched off: fades out and removes its windows, keeping the saved snip. */
    fun retire() {
        if (closing) return
        closing = true
        stopMotion()
        closeMenu()
        endDrag()
        hideKnob()
        endReveal()
        cancelPress()
        if (!attached) return
        view.animate().cancel()
        view.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(svc.dur(220))
            .setInterpolator(STANDARD).withEndAction { detach() }.start()
    }

    /** Removes the windows at once and keeps the saved pin (service stopping). */
    fun detach() {
        stopMotion()
        endReveal()
        cancelPress()
        dropShot()
        dragging = false
        dock?.removeNow()
        dock = null
        menu?.removeNow()
        menu = null
        knob?.let { svc.wm.removeQuietly(it) }
        knob = null
        if (attached) svc.wm.removeQuietly(view)
        attached = false
        svc.stage.forget(this)
        stageSt = StageSt.OFF
    }

    // ---- motion ----

    private fun stopMotion() {
        cancelFollow()
        finishMorph(runEnd = true)
        anim?.cancel()
        flingX?.cancel()
        flingY?.cancel()
        springX?.cancel()
        springY?.cancel()
    }

    private fun saveSpot() {
        updateFractions()
        svc.saveStates()
    }

    /** Springs back inside the screen if needed, then saves the position. */
    private fun settle() = glideTo(posX.coerceIn(rangeX()), posY.coerceIn(rangeY()))

    /** Springs to ([tx], [ty]), then saves the position. */
    private fun glideTo(tx: Float, ty: Float) {
        if (tx == posX && ty == posY) {
            saveSpot()
            return
        }
        if (!svc.animOn()) {
            posX = tx
            posY = ty
            update()
            saveSpot()
            return
        }
        stopMotion()
        var running = 2
        val end = {
            running--
            if (running == 0) saveSpot()
        }
        springX = SpringAnimation(FloatValueHolder(posX)).apply {
            spring = SpringForce(tx).setStiffness(420f).setDampingRatio(0.82f)
            addUpdateListener { _, v, _ -> posX = v; update() }
            addEndListener { _, canceled, _, _ -> if (!canceled) end() }
            start()
        }
        springY = SpringAnimation(FloatValueHolder(posY)).apply {
            spring = SpringForce(ty).setStiffness(420f).setDampingRatio(0.82f)
            addUpdateListener { _, v, _ -> posY = v; update() }
            addEndListener { _, canceled, _, _ -> if (!canceled) end() }
            start()
        }
    }

    /** Lets a flicked pin glide and slow down, stopping at the screen edges. */
    private fun fling(vx: Float, vy: Float) {
        val rx = rangeX()
        val ry = rangeY()
        if (!svc.animOn() || posX !in rx || posY !in ry) {
            settle()
            return
        }
        stopMotion()
        var running = 2
        val end = {
            running--
            if (running == 0) settle()
        }
        flingX = FlingAnimation(FloatValueHolder(posX)).apply {
            setStartVelocity(vx)
            setMinValue(rx.start)
            setMaxValue(rx.endInclusive)
            friction = 2.4f
            addUpdateListener { _, v, _ -> posX = v; update() }
            addEndListener { _, canceled, _, _ -> if (!canceled) end() }
            start()
        }
        flingY = FlingAnimation(FloatValueHolder(posY)).apply {
            setStartVelocity(vy)
            setMinValue(ry.start)
            setMaxValue(ry.endInclusive)
            friction = 2.4f
            addUpdateListener { _, v, _ -> posY = v; update() }
            addEndListener { _, canceled, _, _ -> if (!canceled) end() }
            start()
        }
    }

    /** Back to the size it was snipped at, around its centre (one smooth spring, see [morphTo]). */
    private fun resetScale() {
        val to = state.baseScale
        if (curScale == to && state.scale == to) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            return
        }
        stopMotion()
        state.scale = to
        val c = targetRect()
        centreOn(c.centerX(), c.centerY(), animate = true)
    }

    /**
     * The menu's size button: an easy size for this screen. A small snip grows and a big one
     * shrinks until it fits a box of 62% of the screen's width and 40% of its height (never more
     * than 3x its snipped size, so it stays sharp). Already there: back to its original size.
     */
    private fun comfortSize() {
        val sc = svc.screenSize()
        val comfy = min(0.62f * sc.x / bmpW, 0.40f * sc.y / bmpH).coerceAtMost(state.baseScale * 3f)
        val to = if (kotlin.math.abs(state.scale - comfy) / comfy < 0.08f) state.baseScale else comfy
        if (kotlin.math.abs(to - state.scale) < 0.0001f) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            return
        }
        stopMotion()
        state.scale = to
        val c = targetRect()
        centreOn(c.centerX(), c.centerY(), animate = true)
    }

    // ---- smooth resize and move ----
    //
    // The window is set once to cover both the old and the new place and only the drawing moves
    // inside it, on the GPU. The drawing is placed in screen coordinates, so it stays put even
    // when Android moves or resizes the window a frame late (that lag made the picture sway left
    // and right). The spring is calm: quick, with almost no overshoot, and motion blur while fast.

    private var morphAnim: SpringAnimation? = null
    private var morphEnd: (() -> Unit)? = null

    fun isShown() = attached && !hidden && !closing && role != Role.HIDDEN

    /** Where the snip is going (its place once any animation ends), on screen. */
    fun targetRect() = RectF(posX, posY, posX + iw, posY + ih)

    /** Where the snip is drawn right now, on screen. */
    fun shownRect(): RectF = morphRect?.let { RectF(it) } ?: targetRect()

    /** Shown at [scale] with its top-left at ([x], [y]), kept on screen. */
    fun moveResize(scale: Float, x: Float, y: Float, animate: Boolean, done: (() -> Unit)? = null) {
        val old = curScale
        curScale = scale
        val tx = x.coerceIn(rangeX())
        val ty = y.coerceIn(rangeY())
        curScale = old
        morphTo(scale, tx, ty, animate, done)
    }

    /** At its own size, centred on ([cx], [cy]). */
    fun centreOn(cx: Float, cy: Float, animate: Boolean) {
        val s = state.scale
        moveResize(s, cx - bmpW * s / 2f, cy - bmpH * s / 2f, animate) { saveSpot() }
    }

    // ---- the stage (see MorphStage) ----

    private enum class StageSt { OFF, TAKING, HIDING, ON }
    private var stageSt = StageSt.OFF
    private var layoutDirty = false
    /** Where it is drawn on the stage while it moves (screen); null: at its place. */
    private var morphRect: RectF? = null
    private var blurX = 0f
    private var blurY = 0f
    private var genieOn = false
    /** The move waits until the stage shows it (so it never runs ahead while still in its window). */
    private var pendingStart = false

    /** Still moving (the stage keeps drawing it until nothing in it moves). */
    val animating get() = morphAnim != null || following || genieOn || flying || glowStaged || floatAnim != null

    /** Glowing: drawn on the stage, so the window can grow for the glow without a jump. */
    private var glowStaged = false

    /** This snip and the rest of its stack: they go on the stage together, so their order stays right. */
    private fun stageGroup(): List<Pin> {
        val m = svc.stackOf(state.stack).filter { it.attached && !it.hidden && !it.closing }
        return if (this in m) m else m + this
    }

    private fun toStage(group: List<Pin> = stageGroup()): Boolean {
        if (!attached || hidden) return false
        group.forEach { if (it.stageSt == StageSt.OFF) it.stageSt = StageSt.TAKING }
        if (svc.stage.take(group)) return true
        group.forEach { if (it.stageSt == StageSt.TAKING) it.stageSt = StageSt.OFF }
        return false
    }

    /** The stage has shown it: its own window hides it, and once that is on screen, may move. */
    internal fun stageShown() {
        if (stageSt != StageSt.TAKING) return
        stageSt = StageSt.HIDING
        if (pendingStart) {
            pendingStart = false
            morphAnim?.start()
        }
        view.onStage = true
        onCommit {
            if (stageSt == StageSt.HIDING) {
                stageSt = StageSt.ON
                if (layoutDirty) pushLayout()
            }
        }
    }

    /** It never left its window after all. */
    internal fun stageCancelled() {
        if (stageSt == StageSt.TAKING) stageSt = StageSt.OFF
        if (layoutDirty) pushLayout()
    }

    /** The stage is going away at once (rotation): back to its window as it is. */
    internal fun stageForceOff() {
        stageSt = StageSt.OFF
        view.onStage = false
        morphRect = null
        if (layoutDirty) pushLayout()
        view.invalidate()
    }

    /** Back to its own window: it shows there (in place), then [done] lets the stage drop it. */
    internal fun stageRelease(done: () -> Unit) {
        if (stageSt == StageSt.OFF) {
            done()
            return
        }
        stageSt = StageSt.OFF
        if (layoutDirty) pushLayout()
        view.onStage = false
        awaitPlaced(0, done)
    }

    private fun awaitPlaced(tries: Int, done: () -> Unit) {
        onCommit {
            if (stageSt != StageSt.OFF) return@onCommit
            if (tries < 8 && attached && !view.placedAt(lp.x, lp.y)) awaitPlaced(tries + 1, done) else done()
        }
    }

    /** Runs [f] once the window's next frame is on screen. */
    private fun onCommit(f: () -> Unit) {
        if (!attached || !view.isAttachedToWindow) {
            f()
            return
        }
        // Once, on the frame, or shortly after if that frame never comes (window re-added).
        var ran = false
        val once = {
            if (!ran) {
                ran = true
                f()
            }
        }
        view.viewTreeObserver.registerFrameCommitCallback { once() }
        svc.main.postDelayed({ once() }, 150L)
        view.invalidate()
    }

    /** Draws it on the stage's canvas (screen coordinates). */
    internal fun drawOnStage(c: Canvas, node: RenderNode) {
        if (genieOn) {
            view.drawGenie(c)
            return
        }
        val r = morphRect ?: targetRect()
        val e = pad.toFloat() + 2f
        val l = kotlin.math.floor(r.left - e).toInt()
        val t = kotlin.math.floor(r.top - e).toInt()
        val rr = kotlin.math.ceil(r.right + e).toInt()
        val b = kotlin.math.ceil(r.bottom + e).toInt()
        node.setPosition(l, t, rr, b)
        val rc = node.beginRecording()
        rc.translate(-l.toFloat(), -t.toFloat())
        view.paint(rc, r)
        node.endRecording()
        node.setAlpha(view.alpha * floatAlpha)
        node.setPivotX(r.centerX() - l)
        node.setPivotY(r.centerY() - t)
        node.setScaleX(view.scaleX)
        node.setScaleY(view.scaleY)
        node.setRenderEffect(
            if (max(blurX, floatBlur) < 0.6f && max(blurY, floatBlur) < 0.6f) null
            else RenderEffect.createBlurEffect(max(max(blurX, floatBlur), 0.1f), max(max(blurY, floatBlur), 0.1f), Shader.TileMode.DECAL)
        )
        c.drawRenderNode(node)
    }

    /**
     * Springs from where it is drawn now to [scale] at ([x], [y]), drawn on the [MorphStage] (its
     * window moves there at once, hidden). [velocity] (screen px/s along the move) starts it
     * already moving, e.g. from a flick; [follow] = false keeps a stack's snips behind where they
     * are (while the top is thrown aside).
     */
    fun morphTo(
        scale: Float, x: Float, y: Float, animate: Boolean, done: (() -> Unit)? = null,
        stiffness: Float = 340f, damping: Float = 0.88f, velocity: Float = 0f, follow: Boolean = true,
    ) {
        val from = shownRect()
        finishMorph(runEnd = false)
        cancelFollow()
        curScale = scale
        posX = x
        posY = y
        val to = targetRect()
        if (role == Role.TOP && follow) svc.followTop(this, animate)
        val same = kotlin.math.abs(from.left - to.left) < 0.5f && kotlin.math.abs(from.top - to.top) < 0.5f &&
            kotlin.math.abs(from.width() - to.width()) < 0.5f && kotlin.math.abs(from.height() - to.height()) < 0.5f
        refreshPad()
        setLayout()
        if (!animate || !svc.animOn() || !attached || hidden || same || !toStage()) {
            pushLayout()
            view.invalidate()
            done?.invoke()
            if (svc.stage.has(this)) svc.main.post { svc.stage.checkIdle() }
            return
        }
        pushLayout()
        val r = RectF(from)
        morphRect = r
        val dist = hypot(to.centerX() - from.centerX(), to.centerY() - from.centerY())
        val maxBlur = svc.dp(9f)
        fun frame(t: Float, v: Float) {
            r.set(
                from.left + (to.left - from.left) * t, from.top + (to.top - from.top) * t,
                from.right + (to.right - from.right) * t, from.bottom + (to.bottom - from.bottom) * t
            )
            // Motion blur along the movement, from the spring's speed (px/s).
            blurX = min(kotlin.math.abs(v * (to.centerX() - from.centerX())) * 0.006f, maxBlur)
            blurY = min(kotlin.math.abs(v * (to.centerY() - from.centerY())) * 0.006f, maxBlur)
            view.invalidate()
        }
        frame(0f, 0f)
        morphEnd = done
        morphAnim = SpringAnimation(FloatValueHolder(0f)).apply {
            spring = SpringForce(1f).setStiffness(stiffness).setDampingRatio(damping)
            if (velocity != 0f && dist > 1f) setStartVelocity((velocity / dist).coerceIn(-40f, 40f))
            addUpdateListener { _, v, vel -> frame(v, vel) }
            addEndListener { _, canceled, _, _ -> if (!canceled) finishMorph(runEnd = true) }
        }
        if (stageSt == StageSt.TAKING) {
            pendingStart = true
            val a = morphAnim
            svc.main.postDelayed({
                if (pendingStart && morphAnim === a) {
                    pendingStart = false
                    a?.start()
                }
            }, 150L)
        } else {
            morphAnim?.start()
        }
    }

    /** Ends a running resize at its target. */
    private fun finishMorph(runEnd: Boolean) {
        val a = morphAnim ?: return
        morphAnim = null
        pendingStart = false
        a.cancel()
        morphRect = null
        blurX = 0f
        blurY = 0f
        view.invalidate()
        val e = morphEnd
        morphEnd = null
        if (runEnd) e?.invoke()
        // After the end action, which may start the next move.
        if (svc.stage.has(this)) svc.main.post { svc.stage.checkIdle() }
    }

    // ---- following the top of a stack while it is dragged ----

    private val followX: SpringAnimation by lazy { followSpring { posX = it } }
    private val followY: SpringAnimation by lazy { followSpring { posY = it } }
    private var following = false

    private fun followSpring(set: (Float) -> Unit): SpringAnimation = SpringAnimation(FloatValueHolder(0f)).apply {
        spring = SpringForce(0f).setDampingRatio(0.9f)
        addUpdateListener { _, v, _ ->
            set(v)
            update()
        }
        addEndListener { _, _, _, _ ->
            if (!followX.isRunning && !followY.isRunning) {
                following = false
                if (svc.stage.has(this@Pin)) svc.stage.checkIdle()
            }
        }
    }

    private fun cancelFollow() {
        if (!following) return
        following = false
        followX.cancel()
        followY.cancel()
    }

    /**
     * Behind a dragged stack: trails towards ([x], [y]) on a spring that is softer the further
     * back it sits ([depth] 1..4), like a dragged pile of photos. A size change is applied at once.
     */
    fun followTo(scale: Float, x: Float, y: Float, depth: Int) {
        if (kotlin.math.abs(scale - curScale) > 0.0001f || !attached || !svc.animOn() || morphAnim != null) {
            morphTo(scale, x, y, animate = false)
            return
        }
        val stiff = when (depth) {
            1 -> 900f
            2 -> 620f
            3 -> 450f
            else -> 340f
        }
        if (!following) {
            following = true
            followX.setStartValue(posX)
            followY.setStartValue(posY)
        }
        followX.spring.stiffness = stiff
        followY.spring.stiffness = stiff
        followX.animateToFinalPosition(x)
        followY.animateToFinalPosition(y)
    }

    // ---- tilt (snips behind a stack's top lie at an angle) ----

    private var tiltNow = 0f
    private var tiltAnim: ValueAnimator? = null

    private fun animateTilt(to: Float) {
        tiltAnim?.cancel()
        if (!svc.animOn() || !attached) {
            tiltNow = to
            view.invalidate()
            return
        }
        tiltAnim = ValueAnimator.ofFloat(tiltNow, to).apply {
            duration = 420
            interpolator = EASE
            addUpdateListener {
                tiltNow = it.animatedValue as Float
                view.invalidate()
            }
            start()
        }
    }

    // ---- glow (another snip held over this one) ----

    private var glowT = 0f
    private var glowFade: ValueAnimator? = null
    private var breathe: ValueAnimator? = null
    private var breath = 1f
    private var waveT = 0f
    private val accent = Glass(svc).accent

    private fun setGlowPad(on: Boolean) {
        val p = if (on) svc.dp(64f).roundToInt() else 0
        if (p == glowPad) return
        glowPad = p
        if (attached && morphAnim == null) update()
    }

    private fun startBreathing() {
        if (breathe != null) return
        // An uneven, half breath: two slow waves that never quite line up.
        breathe = ValueAnimator.ofFloat(0f, 1000f).apply {
            duration = 1_000_000L
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                val t = (it.animatedValue as Float) * 1.0f
                waveT = t
                breath = 0.72f + 0.17f * kotlin.math.sin(t * 1.75f) + 0.11f * kotlin.math.sin(t * 3.1f + 1.3f)
                if (glowT > 0f) view.invalidate()
            }
            start()
        }
    }

    private fun fadeGlow(to: Float, ms: Long, curve: android.animation.TimeInterpolator, end: () -> Unit = {}) {
        glowFade?.cancel()
        glowFade = ValueAnimator.ofFloat(glowT, to).apply {
            duration = svc.dur(ms)
            interpolator = curve
            addUpdateListener {
                glowT = it.animatedValue as Float
                view.invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) end()
                }
            })
            start()
        }
    }

    private fun stopGlow() {
        breathe?.cancel()
        breathe = null
        glowT = 0f
        setGlowPad(false)
        view.invalidate()
        if (glowStaged) {
            glowStaged = false
            svc.stage.checkIdle()
        }
    }

    /** While this snip is held over another: a soft accent glow with rippling dots breathes around it. */
    fun hintStack(on: Boolean) {
        if (!attached || closing) return
        if (on) {
            glowStaged = svc.animOn() && toStage()
            setGlowPad(true)
            startBreathing()
            fadeGlow(1f, 320, EASE)
        } else {
            fadeGlow(0f, 260, STANDARD) { stopGlow() }
        }
    }

    /** Dropped onto a stack: the glow flares up for a moment, then fades away. */
    fun shine() {
        if (!attached) return
        glowStaged = svc.animOn() && toStage()
        setGlowPad(true)
        startBreathing()
        fadeGlow(1.8f, 140, EASE) {
            fadeGlow(0f, 900, STANDARD) { stopGlow() }
        }
    }

    // ---- stacks: role, alpha, order ----

    /** Behind a see-through top the stack's other snips don't show at all. */
    private fun shownAlpha() = when {
        role == Role.HIDDEN -> 0f
        role == Role.BEHIND && svc.stackTopAlpha(state.stack) < 0.99f -> 0f
        else -> state.alpha
    }

    fun fadeToShownAlpha() {
        if (!attached || hidden || closing) return
        val a = shownAlpha()
        if (a > 0f) view.visibility = View.VISIBLE
        view.animate().cancel()
        view.animate().alpha(a).setDuration(svc.dur(240)).setInterpolator(EASE)
            .withEndAction { if (shownAlpha() == 0f && role == Role.HIDDEN) view.visibility = View.INVISIBLE }.start()
    }

    /** Changes its place in a stack: what it draws, whether it takes touches, whether it shows, its tilt. */
    fun setRole(r: Role) {
        if (role == r) return
        role = r
        if (r == Role.BEHIND || r == Role.HIDDEN) closeMenu()
        applyTouchable()
        if (attached && morphAnim == null) update() else refreshPad()
        animateTilt(if (r == Role.BEHIND) state.tilt else 0f)
        fadeToShownAlpha()
        view.invalidate()
    }

    /** Re-adds the window so it is drawn above the others (stack order). */
    fun bringToFront() {
        if (!attached) return
        try {
            svc.wm.removeViewImmediate(view)
            svc.wm.addView(view, lp)
            z = ++svc.zCounter
        } catch (_: Exception) {
        }
        knob?.let { k ->
            try {
                svc.wm.removeViewImmediate(k)
                svc.wm.addView(k, knobLp)
            } catch (_: Exception) {
            }
        }
    }

    /** Takes it off the screen's list of snips and stops everything it was doing (before a drop animation). */
    private fun leave() {
        closing = true
        stopMotion()
        closeMenu()
        hideKnob()
        endReveal()
        cancelPress()
        stopGlow()
        svc.removePin(this)
    }

    /**
     * Saved: the snip pours into the Save bubble at ([tx], [ty]) like the old Mac genie, its
     * bottom first, narrowing into the bubble. [done] runs when it is gone.
     */
    fun genieInto(tx: Float, ty: Float, done: () -> Unit) {
        val from = shownRect()
        leave()
        view.genieFrom = from
        view.genieTo.set(tx, ty)
        view.genieT = 0f
        genieOn = true
        if (!attached || !svc.animOn() || !toStage(listOf(this))) {
            genieOn = false
            detach()
            done()
            return
        }
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                view.genieT = it.animatedValue as Float
                view.invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    genieOn = false
                    detach()
                    done()
                }
            })
            start()
        }
    }

    /** Thrown away: a quick pop, then gone (the comic smoke is drawn by [TrashPoof]). */
    fun vanish() {
        leave()
        if (!attached || !svc.animOn()) {
            detach()
            return
        }
        view.animate().cancel()
        view.animate().scaleX(1.08f).scaleY(1.08f).setDuration(70).setInterpolator(EASE).withEndAction {
            view.animate().scaleX(0.2f).scaleY(0.2f).alpha(0f).setDuration(90).setInterpolator(STANDARD)
                .withEndAction { detach() }.start()
        }.start()
    }

    /** A short, soft pulse (a QR code was found). */
    fun pulse() {
        if (!attached || hidden || closing) return
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        if (!svc.animOn()) return
        view.animate().scaleX(1.04f).scaleY(1.04f).setDuration(140).setInterpolator(EASE).withEndAction {
            view.animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(EASE).start()
        }.start()
    }

    // ---- menu actions ----

    /** Takes a snapshot for the blur first, then shows the menu (no buttons on: just a buzz). */
    private fun openMenu() {
        if (menu != null || closing) return
        val m = PinMenu()
        if (m.count == 0) {
            view.performHapticFeedback(HapticFeedbackConstants.REJECT)
            return
        }
        menu = m
        val ready = shotReady
        when {
            ready != null -> {
                shotReady = null
                m.show(ready)
            }
            shotPending -> waitingMenu = m
            else -> svc.snapshot { shot -> m.show(shot) }
        }
    }

    // ---- hold to open the menu, after the original 3D Touch ----
    //
    // Measured from a screen recording of iOS 3D Touch: the image sinks about 2% as the finger
    // presses, swells slowly past its size while held, then blooms fast and settles with a hair
    // of overshoot. Here: the snip sinks fast, swells slowly until the long-press fires, then gets
    // a quick springy lift while the menu blooms out of it.

    private var pressAnim: ValueAnimator? = null
    private var pressSpringX: SpringAnimation? = null
    private var pressSpringY: SpringAnimation? = null
    private companion object {
        const val HOLD_LOOK_MS = 140L
    }

    private val slowSwell = android.view.animation.PathInterpolator(0.35f, 0f, 0.65f, 1f)

    /** The blur snapshot for the menu, taken during the hold so the menu never waits. */
    private var shotReady: Bitmap? = null
    private var shotPending = false
    private var waitingMenu: PinMenu? = null
    private var holding = false

    private fun cancelPress() {
        pressAnim?.cancel()
        pressAnim = null
        pressSpringX?.cancel()
        pressSpringY?.cancel()
    }

    /** Finger down: sink fast, then swell slowly while it is held. */
    private fun pressDown(holdMs: Long) {
        holding = true
        if (!svc.animOn()) return
        endReveal()
        cancelPress()
        val from = view.scaleX
        val sink = 0.955f
        val swell = 1.02f
        val sinkPart = (110f / holdMs).coerceIn(0.1f, 0.6f)
        pressAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = holdMs
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                val sc = if (t < sinkPart) {
                    from + (sink - from) * EASE.getInterpolation(t / sinkPart)
                } else {
                    sink + (swell - sink) * slowSwell.getInterpolation((t - sinkPart) / (1f - sinkPart))
                }
                view.scaleX = sc
                view.scaleY = sc
            }
            start()
        }
    }

    /** Springs the snip's scale to 1, optionally with a push ([velocity], scale per second). */
    private fun springHome(velocity: Float, stiffness: Float, damping: Float) {
        cancelPress()
        if (!svc.animOn()) {
            view.scaleX = 1f
            view.scaleY = 1f
            return
        }
        fun spring(prop: DynamicAnimation.ViewProperty) = SpringAnimation(view, prop).apply {
            spring = SpringForce(1f).setStiffness(stiffness).setDampingRatio(damping)
            setStartVelocity(velocity)
            start()
        }
        pressSpringX = spring(DynamicAnimation.SCALE_X)
        pressSpringY = spring(DynamicAnimation.SCALE_Y)
    }

    /** Let go, moved or pinched before the menu: back to normal with a small bounce. */
    private fun pressRelease() {
        holding = false
        if (waitingMenu == null) dropShot()
        if (pressAnim != null || view.scaleX != 1f) springHome(0f, 600f, 0.55f)
    }

    /** The long-press fired: a quick lift, then it settles while the menu blooms. */
    private fun pressPop() = springHome(1.6f, 420f, 0.5f)

    private fun prefetchShot() {
        if (shotPending || shotReady != null || menu != null) return
        shotPending = true
        svc.snapshot { b ->
            shotPending = false
            val m = waitingMenu
            when {
                m != null -> {
                    waitingMenu = null
                    m.show(b)
                }
                dockWaiting -> showDock(b)
                holding -> shotReady = b
                else -> b?.recycle()
            }
        }
    }

    private fun dropShot() {
        shotReady?.recycle()
        shotReady = null
    }

    fun closeMenu() {
        waitingMenu = null
        menu?.dismiss()
        menu = null
    }

    // ---- drag to a button ----

    private var dock: SnipDock? = null
    private var dragging = false

    /** Thrown aside by a flick, on its way to the back of its stack: the stack doesn't place it. */
    var flying = false
    private var dockWaiting = false
    private var overTarget = false
    private val dockSnip = RectF()

    /** The snip started moving: the buttons come up (after a snapshot for their glass). */
    private fun startDrag() {
        if (dragging || closing || hidden) return
        dragging = true
        // Another snip already has the bubbles up (two fingers, two snips): this one gets none.
        if (svc.activeDock?.live == true) return
        val d = SnipDock(svc, qr != null)
        if (d.empty) return
        dock = d
        svc.activeDock = d
        dockSnip.set(posX, posY, posX + iw, posY + ih)
        val ready = shotReady
        shotReady = null
        dockWaiting = true
        when {
            ready != null -> showDock(ready)
            !shotPending -> svc.snapshot { showDock(it) }
        }
    }

    private fun showDock(shot: Bitmap?) {
        val d = dock
        if (!dockWaiting || d == null) {
            shot?.recycle()
            return
        }
        dockWaiting = false
        if (shot == null) {
            d.show(null, dockSnip)
            return
        }
        // Shrinking and blurring the screen for the buttons' glass happens in the background.
        svc.io.execute {
            val small = blurredSmall(shot)
            shot.recycle()
            svc.main.post { if (dock === d) d.show(small, dockSnip) else small?.recycle() }
        }
    }

    /** Over a button the snip draws back a little, so the button under it reads as the target. */
    private fun trackDrag(x: Float, y: Float) {
        val over = dock?.track(x, y) ?: false
        if (over == overTarget) return
        overTarget = over
        cancelPress()
        val k = if (over) 0.9f else 1f
        view.animate().scaleX(k).scaleY(k).setDuration(svc.dur(180)).setInterpolator(EASE).start()
    }

    private fun endDrag() {
        dragging = false
        dockWaiting = false
        dock?.dismiss()
        dock = null
        if (overTarget) {
            overTarget = false
            view.animate().cancel()
            view.animate().scaleX(1f).scaleY(1f).alpha(state.alpha).setDuration(svc.dur(220))
                .setInterpolator(EASE).start()
        }
    }

    /**
     * Runs the bubble the snip was dropped on, with [d] still showing. Save and Trash take the
     * whole stack when this is a stack's top; the bubbles go away when their animation ends.
     */
    private fun drop(what: SnipDock.Drop, hx: Float, hy: Float, d: SnipDock?) {
        when (what) {
            SnipDock.Drop.CLOSE -> svc.throwAway(svc.dropGroup(this), d)
            SnipDock.Drop.CLOSE_ALL -> {
                d?.dismiss()
                svc.closeAll(first = this)
            }
            SnipDock.Drop.SAVE -> svc.saveAll(svc.dropGroup(this), d, hx, hy)
            SnipDock.Drop.QR -> {
                d?.dismiss()
                glideTo(hx, hy)
                useQr()
            }
        }
    }

    /** Back to ([hx], [hy]) after a failed save. */
    fun returnTo(hx: Float, hy: Float) = glideTo(hx, hy)

    private fun cycleOpacity() {
        state.alpha = when {
            state.alpha > 0.9f -> 0.75f
            state.alpha > 0.6f -> 0.5f
            state.alpha > 0.4f -> 0.25f
            else -> 1f
        }
        view.animate().cancel()
        view.animate().alpha(state.alpha).setDuration(svc.dur(220)).setInterpolator(EASE).start()
        // Behind a see-through top, the rest of its stack hides.
        if (role == Role.TOP) svc.stackOf(state.stack).drop(1).forEach { it.fadeToShownAlpha() }
        svc.saveStates()
    }

    private fun lock() {
        state.locked = true
        applyTouchable()
        update()
        showKnob()
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        svc.saveStates()
    }

    private fun unlock() {
        state.locked = false
        applyTouchable()
        update()
        hideKnob()
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        svc.saveStates()
    }

    /** Runs [block] with a content URI of the pin image, writing the file first if needed. */
    private fun withUri(block: (Uri) -> Unit) {
        val id = state.id
        svc.io.execute {
            val f = svc.store.file(id)
            val ok = f.exists() || svc.store.writeImage(id, bmp)
            svc.main.post {
                if (!ok) {
                    fail()
                    return@post
                }
                try {
                    block(FileProvider.getUriForFile(svc, "${svc.packageName}.files", f))
                } catch (_: Exception) {
                    fail()
                }
            }
        }
    }

    /** Copies the image to the clipboard. [quiet]: no haptic or flash (Copy to Clipboard setting). */
    fun copyImage(quiet: Boolean = false) = withUri { uri ->
        val cm = svc.getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newUri(svc.contentResolver, "Snipper", uri))
        if (!quiet) done()
    }

    private fun share() = withUri { uri ->
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        svc.startActivity(
            Intent.createChooser(send, null)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    }

    /** Opens the QR link in the browser, or copies the QR text when it is not a link. */
    private fun useQr() {
        val text = qr ?: return
        if (Qr.isUrl(text) && Qr.open(svc, text)) {
            done()
            return
        }
        svc.copyText(text)
        done()
    }

    /** Saves a copy to Pictures/Snipper. */
    fun save(flash: Boolean = true, after: (Boolean) -> Unit = {}) {
        val id = state.id
        svc.io.execute {
            val ok = try {
                val f = svc.store.file(id)
                if (!f.exists()) svc.store.writeImage(id, bmp)
                val cr = svc.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "Keeper_${System.currentTimeMillis()}.png")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Snipper")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("insert failed")
                try {
                    cr.openOutputStream(uri)!!.use { out -> f.inputStream().use { it.copyTo(out) } }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    cr.update(uri, values, null, null)
                } catch (e: Exception) {
                    cr.delete(uri, null, null)
                    throw e
                }
                true
            } catch (_: Exception) {
                false
            }
            svc.main.post {
                if (ok) done(flash) else fail()
                after(ok)
            }
        }
    }

    private fun done(flash: Boolean = true) {
        if (!attached) return
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        if (flash) view.flash()
    }

    private fun fail() {
        if (attached) view.performHapticFeedback(HapticFeedbackConstants.REJECT)
    }

    // ---- click-through lock button ----

    private fun showKnob() {
        if (knob != null || !attached) return
        val size = svc.dp(32f).roundToInt()
        val k = FrameLayout(svc).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xE6202124.toInt())
                setStroke(svc.dp(1f).roundToInt(), 0x40FFFFFF)
            }
            addView(ImageView(svc).apply {
                setImageResource(R.drawable.ic_lock)
                imageTintList = ColorStateList.valueOf(Color.WHITE)
            }, FrameLayout.LayoutParams(size / 2, size / 2, Gravity.CENTER))
            setOnClickListener { unlock() }
            alpha = 0f
            scaleX = 0.8f
            scaleY = 0.8f
            visibility = if (hidden) View.INVISIBLE else View.VISIBLE
        }
        knob = k
        knobLp = overlayParams(size, size)
        placeKnob(add = true)
        k.animate().alpha(KNOB_ALPHA).scaleX(1f).scaleY(1f).setDuration(svc.dur(300)).setInterpolator(EASE).start()
    }

    private fun placeKnob(add: Boolean = false) {
        val k = knob ?: return
        val klp = knobLp ?: return
        val s = svc.screenSize()
        val off = svc.dp(10f).roundToInt()
        klp.x = (posX.roundToInt() - off).coerceIn(0, max(0, s.x - klp.width))
        klp.y = (posY.roundToInt() - off).coerceIn(0, max(0, s.y - klp.height))
        try {
            if (add) svc.wm.addView(k, klp) else if (k.isAttachedToWindow) svc.wm.updateViewLayout(k, klp)
        } catch (_: Exception) {
        }
    }

    private fun hideKnob() {
        val k = knob ?: return
        knob = null
        knobLp = null
        k.animate().cancel()
        k.animate().alpha(0f).scaleX(0.8f).scaleY(0.8f).setDuration(svc.dur(180)).setInterpolator(STANDARD)
            .withEndAction { svc.wm.removeQuietly(k) }.start()
    }

    // ---- views ----

    private inner class PinView : View(svc) {
        private val shaderMatrix = Matrix()
        private val bitmapShader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        private val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = bitmapShader }
        private val ambientShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            setShadowLayer(svc.dp(15f), 0f, svc.dp(5f), 0x80000000.toInt())
        }
        private val keyShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            setShadowLayer(svc.dp(3f), 0f, svc.dp(1.5f), 0x59000000)
        }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        private val glowEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = svc.dp(1.5f)
        }
        private val loc = IntArray(2)
        /** The thin edge of a snip behind a stack's top: drawn exactly on the picture's edge. */
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = svc.dp(1f)
            color = 0x8CFFFFFF.toInt()
        }

        /** Drawn by the [MorphStage] instead: the window draws nothing. */
        var onStage = false
            set(v) {
                field = v
                invalidate()
            }

        override fun invalidate() {
            super.invalidate()
            if (stageSt != null && stageSt != StageSt.OFF || genieOn) svc.stage.redraw()
        }

        /** The genie into the Save bubble: from where, to where, how far (0..1). */
        var genieFrom: RectF? = null
        val genieTo = android.graphics.PointF()
        var genieT = 0f
        private val meshCols = 8
        private val meshRows = 24
        private val mesh = FloatArray((meshCols + 1) * (meshRows + 1) * 2)
        private val meshPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

        /** The window's top-left on screen (the view's own press scale taken out). */
        private fun windowOrigin(out: FloatArray) {
            getLocationOnScreen(loc)
            out[0] = loc[0] - (pivotX * (1f - scaleX) + translationX)
            out[1] = loc[1] - (pivotY * (1f - scaleY) + translationY)
        }
        private val origin = FloatArray(2)

        /** True once the window is really at ([x], [y]) on screen. */
        fun placedAt(x: Int, y: Int): Boolean {
            windowOrigin(origin)
            return kotlin.math.abs(origin[0] - x) < 1f && kotlin.math.abs(origin[1] - y) < 1f
        }

        private fun smooth(x: Float): Float {
            val k = x.coerceIn(0f, 1f)
            return k * k * (3f - 2f * k)
        }

        /**
         * Saved, on the stage (screen coordinates): sucked into the Save bubble like a vacuum
         * cleaner. The whole snip slides towards the nozzle, faster and faster, keeping its height;
         * each part narrows and swings in only as it nears the nozzle, then vanishes into it.
         */
        fun drawGenie(c: Canvas) {
            val from = genieFrom ?: return
            val t = genieT
            val tx = genieTo.x
            val ty = genieTo.y
            val w = from.width()
            val h = from.height()
            val far = max(kotlin.math.abs(ty - from.top), kotlin.math.abs(ty - from.bottom))
            // Pulled ever faster, like suction.
            val travel = (far + svc.dp(10f)) * (t * t * (0.35f + 0.65f * t))
            val funnel = max(svc.dp(110f), h * 0.45f)
            val cx0 = from.centerX()
            val tip = svc.dp(1.5f)
            var i = 0
            for (row in 0..meshRows) {
                val y0 = from.top + h * row / meshRows
                val side = if (y0 < ty) -1f else 1f
                val d = kotlin.math.abs(y0 - ty) - travel
                val y: Float
                val k: Float
                val pull: Float
                if (d <= 0f) {
                    y = ty
                    k = 0f
                    pull = 1f
                } else {
                    y = ty + side * d
                    k = smooth(d / funnel)
                    pull = 1f - smooth(d / (funnel * 1.8f))
                }
                val cx = cx0 + (tx - cx0) * pull
                val half = tip + (w / 2f - tip) * k
                for (col in 0..meshCols) {
                    val u = col.toFloat() / meshCols
                    mesh[i++] = cx + (u - 0.5f) * 2f * half
                    mesh[i++] = y
                }
            }
            meshPaint.alpha = (255 * alpha * (1f - ((t - 0.86f) / 0.14f).coerceIn(0f, 1f))).roundToInt()
            c.drawBitmapMesh(bmp, meshCols, meshRows, mesh, 0, null, 0, meshPaint)
        }

        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val dotColor by lazy {
            val a = accent
            val mix = { ch: Int -> ch + ((255 - ch) * 0.35f).roundToInt() }
            Color.rgb(mix(Color.red(a)), mix(Color.green(a)), mix(Color.blue(a)))
        }
        private val ringRect = RectF()

        /** Calls [f] at points [step] apart along a rounded rectangle's outline, starting [start] in. */
        private inline fun alongRoundRect(b: RectF, rad: Float, step: Float, start: Float, f: (Float, Float, Float) -> Unit) {
            val sw = b.width() - 2 * rad
            val sh = b.height() - 2 * rad
            val arc = (Math.PI / 2).toFloat() * rad
            var s = start
            var acc = 0f
            for (seg in 0 until 8) {
                val len = if (seg % 2 == 0) (if (seg % 4 == 0) sw else sh) else arc
                while (s < acc + len) {
                    val q = s - acc
                    when (seg) {
                        0 -> f(b.left + rad + q, b.top, s)
                        2 -> f(b.right, b.top + rad + q, s)
                        4 -> f(b.right - rad - q, b.bottom, s)
                        6 -> f(b.left, b.bottom - rad - q, s)
                        else -> {
                            val a0 = when (seg) {
                                1 -> -90f
                                3 -> 0f
                                5 -> 90f
                                else -> 180f
                            }
                            val ccx = if (seg == 1 || seg == 3) b.right - rad else b.left + rad
                            val ccy = if (seg == 1 || seg == 7) b.top + rad else b.bottom - rad
                            val ang = Math.toRadians((a0 + 90f * q / max(arc, 0.001f)).toDouble())
                            f(ccx + rad * kotlin.math.cos(ang).toFloat(), ccy + rad * kotlin.math.sin(ang).toFloat(), s)
                        }
                    }
                    s += step
                }
                acc += len
            }
        }

        /** The glow's halftone: rows of dots following the outline, fading outward, rippling slowly. */
        private fun drawDots(c: Canvas, rc: RectF, r: Float, a: Float) {
            val pitch = svc.dp(6.5f)
            val rings = 7
            val wl = svc.dp(30f)
            dotPaint.color = dotColor
            for (j in 0 until rings) {
                val d = svc.dp(7f) + j * pitch * 0.88f
                val fade = (1f - j.toFloat() / rings).let { it * it }
                ringRect.set(rc)
                ringRect.inset(-d, -d)
                dotPaint.alpha = (255 * a * (0.35f + 0.65f * fade)).roundToInt()
                val start = if (j % 2 == 0) 0f else pitch / 2f
                alongRoundRect(ringRect, r + d, pitch, start) { x, y, s ->
                    val wave = 0.5f + 0.5f * kotlin.math.sin(s / wl - waveT * 2.4f + j * 0.8f)
                    val dr = pitch * 0.36f * (0.3f + 0.7f * fade) * (0.25f + 0.75f * wave)
                    if (dr > 0.4f) c.drawCircle(x, y, dr, dotPaint)
                }
            }
        }

        private val flashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val rect = RectF()
        private val clip = Path()
        private var flashT = 0f

        private val slop = ViewConfiguration.get(svc).scaledTouchSlop.toFloat()
        private val longPressMs = ViewConfiguration.getLongPressTimeout().toLong()
        private val doubleTapMs = ViewConfiguration.getDoubleTapTimeout().toLong()
        private val minFling = svc.dp(500f)
        private var tracker: VelocityTracker? = null

        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0f
        private var startY = 0f
        /** Where the snip sat before this drag. */
        private var homeX = 0f
        private var homeY = 0f
        private var moved = false
        private var longPressed = false
        /** The snip this one would stack onto if let go now. */
        private var stackTarget: Pin? = null

        private fun setStackTarget(t: Pin?) {
            if (t === stackTarget) return
            if ((t != null) != (stackTarget != null)) hintStack(t != null)
            if (t != null) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            stackTarget = t
        }
        private var pinching = false
        private var pinchD0 = 1f
        private var pinchScale0 = 1f
        private var pinchFx = 0f
        private var pinchFy = 0f
        private var lastTap = 0L

        private val longPress = Runnable {
            longPressed = true
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            pressPop()
            openMenu()
        }
        private val preSnap = Runnable { prefetchShot() }

        private val holdLook = Runnable { if (holding && !moved) pressDown(longPressMs - HOLD_LOOK_MS) }

        private fun stopHold() {
            removeCallbacks(holdLook)
            removeCallbacks(longPress)
            removeCallbacks(preSnap)
            pressRelease()
        }

        fun flash() {
            ValueAnimator.ofFloat(0.5f, 0f).apply {
                duration = 360
                interpolator = EASE
                addUpdateListener {
                    flashT = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(c: Canvas) {
            if (onStage) return
            val p = lpPad.toFloat()
            paintRect.set(p, p, width - p, height - p)
            paint(c, paintRect)
        }
        private val paintRect = RectF()

        /** Draws the snip with its picture in [at] (shadow, glow, tilt and edge around it). */
        fun paint(c: Canvas, at: RectF) {
            rect.set(at)
            val w = rect.width()
            val h = rect.height()
            if (w <= 0f || h <= 0f) return
            // One fixed corner radius for every snip (only capped for very thin ones).
            val r = min(radius, min(w, h) / 2f)
            val tilted = tiltNow != 0f
            if (tilted) {
                c.save()
                c.rotate(tiltNow, rect.centerX(), rect.centerY())
            }
            if (glowT > 0f) {
                // The accent glow and its dots, outside the picture only.
                clip.reset()
                clip.addRoundRect(rect, r, r, Path.Direction.CW)
                c.save()
                c.clipOutPath(clip)
                val flare = max(0f, glowT - 1f)
                val g = min(1f, glowT) * breath
                val a = min(1f, g + flare * 0.6f)
                val ai = (a * 210).roundToInt()
                glowPaint.setShadowLayer(svc.dp(20f) + svc.dp(14f) * flare + svc.dp(5f) * breath, 0f, 0f,
                    (ai shl 24) or (accent and 0xFFFFFF))
                c.drawRoundRect(rect, r, r, glowPaint)
                drawDots(c, rect, r, min(1f, glowT) * (0.55f + 0.45f * breath))
                c.restore()
                glowEdge.color = ((min(255f, a * 230f).roundToInt()) shl 24) or (accent and 0xFFFFFF)
                c.drawRoundRect(rect, r, r, glowEdge)
            }
            // The shadow only when the setting is on, and never on a snip behind a stack's top.
            if (shadowOn && pad > 0 && role != Role.BEHIND) {
                clip.reset()
                clip.addRoundRect(rect, r, r, Path.Direction.CW)
                c.save()
                c.clipOutPath(clip)
                c.drawRoundRect(rect, r, r, ambientShadow)
                c.drawRoundRect(rect, r, r, keyShadow)
                c.restore()
            }
            shaderMatrix.setScale(w / bmp.width, h / bmp.height)
            shaderMatrix.postTranslate(rect.left, rect.top)
            bitmapShader.setLocalMatrix(shaderMatrix)
            c.drawRoundRect(rect, r, r, imgPaint)
            if (flashT > 0f) {
                flashPaint.alpha = (flashT * 255).roundToInt()
                c.drawRoundRect(rect, r, r, flashPaint)
            }
            if (role == Role.BEHIND) {
                val half = edge.strokeWidth / 2
                rect.inset(half, half)
                c.drawRoundRect(rect, max(0f, r - half), max(0f, r - half), edge)
            }
            if (tilted) c.restore()
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (closing) return true
            // Velocity in screen coordinates (the window moves under the finger).
            val raw = MotionEvent.obtain(e).apply { setLocation(e.rawX, e.rawY) }
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                tracker?.recycle()
                tracker = VelocityTracker.obtain()
            }
            tracker?.addMovement(raw)
            raw.recycle()
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    svc.stage.warm()
                    stopMotion()
                    downRawX = e.rawX
                    downRawY = e.rawY
                    startX = posX
                    startY = posY
                    homeX = posX
                    homeY = posY
                    moved = false
                    longPressed = false
                    pinching = false
                    postDelayed(longPress, longPressMs)
                    postDelayed(preSnap, max(0L, longPressMs - 180L))
                    // The hold animation starts only once it is clearly a hold, never on a quick tap.
                    holding = true
                    postDelayed(holdLook, HOLD_LOOK_MS)
                }

                MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2 && !longPressed) {
                    stopHold()
                    closeMenu()
                    endDrag()
                    setStackTarget(null)
                    val x0 = e.getRawX(0)
                    val y0 = e.getRawY(0)
                    val x1 = e.getRawX(1)
                    val y1 = e.getRawY(1)
                    pinchD0 = max(1f, hypot(x1 - x0, y1 - y0))
                    pinchScale0 = state.scale
                    pinchFx = ((x0 + x1) / 2 - posX) / iw
                    pinchFy = ((y0 + y1) / 2 - posY) / ih
                    pinching = true
                    moved = true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (pinching && e.pointerCount >= 2) {
                        val x0 = e.getRawX(0)
                        val y0 = e.getRawY(0)
                        val x1 = e.getRawX(1)
                        val y1 = e.getRawY(1)
                        val d = hypot(x1 - x0, y1 - y0)
                        state.scale = (pinchScale0 * d / pinchD0).coerceIn(minScale, maxScale)
                        curScale = state.scale
                        posX = (x0 + x1) / 2 - pinchFx * iw
                        posY = (y0 + y1) / 2 - pinchFy * ih
                        update()
                    } else if (!pinching && !longPressed) {
                        val dx = e.rawX - downRawX
                        val dy = e.rawY - downRawY
                        if (!moved && hypot(dx, dy) > slop) {
                            moved = true
                            startDrag()   // before stopHold, which drops the prefetched snapshot
                            stopHold()
                            closeMenu()
                        }
                        if (moved) {
                            startDrag()   // again after a pinch
                            posX = startX + dx
                            posY = startY + dy
                            update()
                            trackDrag(e.rawX, e.rawY)
                            setStackTarget(if (overTarget) null else svc.stackTargetAt(e.rawX, e.rawY, this@Pin))
                        }
                    }
                }

                MotionEvent.ACTION_POINTER_UP -> if (pinching) {
                    // Keep dragging with the finger that stays down.
                    pinching = false
                    val keep = if (e.actionIndex == 0) 1 else 0
                    downRawX = e.getRawX(keep)
                    downRawY = e.getRawY(keep)
                    startX = posX
                    startY = posY
                    homeX = posX.coerceIn(rangeX())
                    homeY = posY.coerceIn(rangeY())
                }

                MotionEvent.ACTION_UP -> {
                    removeCallbacks(longPress)
                    removeCallbacks(preSnap)
                    removeCallbacks(holdLook)
                    if (longPressed) holding = false else pressRelease()
                    val d = dock
                    val dropped = d?.chosen()
                    if (dropped != null) dock = null   // the bubbles stay until the drop's animation ends
                    val onto = stackTarget
                    setStackTarget(null)
                    endDrag()
                    if (dropped != null) {
                        drop(dropped, homeX, homeY, d)
                    } else if (onto != null) {
                        svc.stack(this@Pin, onto)
                        shine()
                    } else if (!moved && !longPressed && role == Role.TOP) {
                        // A tap on a stack brings the next snip up, at once.
                        lastTap = 0
                        svc.cycleNext(this@Pin)
                    } else if (!moved && !longPressed) {
                        val now = SystemClock.uptimeMillis()
                        if (now - lastTap < doubleTapMs) {
                            lastTap = 0
                            resetScale()
                        } else {
                            lastTap = now
                        }
                    } else if (moved) {
                        val t = tracker
                        t?.computeCurrentVelocity(1000)
                        val vx = t?.xVelocity ?: 0f
                        val vy = t?.yVelocity ?: 0f
                        // Moving a stack never turns into a swipe at the end.
                        if (hypot(vx, vy) > minFling) fling(vx, vy) else settle()
                    }
                    tracker?.recycle()
                    tracker = null
                }

                MotionEvent.ACTION_CANCEL -> {
                    stopHold()
                    setStackTarget(null)
                    endDrag()
                    tracker?.recycle()
                    tracker = null
                    settle()
                }
            }
            return true
        }
    }

    /**
     * The long-press menu in ColorOS style: a rounded glass panel over a real blur of what is
     * behind it (a snapshot taken just before it opens), with round icon buttons that shrink
     * under the finger. Which buttons show is set in Settings › Menu Buttons.
     */
    private inner class PinMenu {
        private var gone = false
        private val bloom = mutableListOf<DynamicAnimation<*>>()
        private var below = true
        private val g = Glass(svc)
        private val corner = svc.dp(26f)
        private val mlp = overlayParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT
        ).apply { flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH }

        private val root = object : FrameLayout(svc) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    closeMenu()
                    return true
                }
                return super.dispatchTouchEvent(ev)
            }
        }.apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, corner)
                }
            }
            clipToOutline = true
            foreground = GradientDrawable().apply {
                cornerRadius = corner
                setStroke(svc.dp(1f).roundToInt().coerceAtLeast(1), g.edge)
            }
        }
        /** The whole screen, small and blurred, shifted so the panel shows the part behind it. */
        private val blur = ImageView(svc).apply { scaleType = ImageView.ScaleType.FIT_XY }
        private val tint = View(svc)
        private val row = LinearLayout(svc).apply {
            orientation = LinearLayout.HORIZONTAL
            val p = svc.dp(6f).roundToInt()
            setPadding(p, p, p, p)
        }

        /** How many buttons are on. */
        val count get() = row.childCount

        init {
            val m = FrameLayout.LayoutParams.MATCH_PARENT
            root.addView(blur, FrameLayout.LayoutParams(m, m))
            root.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.invalidateOutline() }
            root.addView(tint, FrameLayout.LayoutParams(m, m))
            root.addView(row, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            fun on(key: String) = Prefs.on(svc, key)
            if (on(Prefs.BTN_COPY)) add(R.drawable.ic_copy) {
                closeMenu()
                copyImage()
            }
            if (on(Prefs.BTN_MENU_SAVE)) add(R.drawable.ic_save) {
                closeMenu()
                save()
            }
            if (on(Prefs.BTN_SHARE)) add(R.drawable.ic_share) {
                closeMenu()
                share()
            }
            if (on(Prefs.BTN_FIT)) add(R.drawable.ic_fit) {
                closeMenu()
                comfortSize()
            }
            if (on(Prefs.BTN_OPACITY)) add(R.drawable.ic_opacity) { cycleOpacity() }
            if (on(Prefs.BTN_LOCK)) add(R.drawable.ic_lock) {
                closeMenu()
                lock()
            }
            state.stack?.let { id ->
                add(R.drawable.ic_unstack) {
                    closeMenu()
                    svc.unstack(id)
                }
            }
        }

        private fun add(icon: Int, action: () -> Unit): ImageView {
            val size = svc.dp(44f).roundToInt()
            val b = button(icon, action)
            row.addView(b, LinearLayout.LayoutParams(size, size))
            return b
        }

        /** A round ColorOS icon button: a pressed circle, and it sinks under the finger. */
        private fun button(icon: Int, action: () -> Unit): ImageView {
            val p = svc.dp(11f).roundToInt()
            fun circle(c: Int) = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(c)
            }
            return ImageView(svc).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(g.ink)
                setPadding(p, p, p, p)
                background = StateListDrawable().apply {
                    setEnterFadeDuration(90)
                    setExitFadeDuration(240)
                    addState(intArrayOf(android.R.attr.state_pressed), circle(g.press))
                    addState(intArrayOf(), circle(Color.TRANSPARENT))
                }
                isClickable = true
                // ColorOS press feedback: the button sinks a little and springs back.
                setOnTouchListener { v, ev ->
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN ->
                            v.animate().scaleX(0.86f).scaleY(0.86f).setDuration(120).setInterpolator(EASE).start()
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                            v.animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(EASE).start()
                    }
                    false
                }
                setOnClickListener {
                    if (!gone) {
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        action()
                    }
                }
            }
        }

        /** Places the panel next to the snip; [shot] is the screen right before (null: no blur). */
        fun show(shot: Bitmap?) {
            if (gone) {
                shot?.recycle()
                return
            }
            root.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            val mw = root.measuredWidth
            val mh = root.measuredHeight
            val s = svc.screenSize()
            val m = svc.dp(10f).roundToInt()
            val edge = svc.dp(48f).roundToInt()
            val px = posX.roundToInt()
            val py = posY.roundToInt()
            mlp.x = (px + iw / 2 - mw / 2).coerceIn(m, max(m, s.x - mw - m))
            var my = py + ih + m
            below = true
            if (my + mh > s.y - edge) {
                my = py - mh - m
                below = false
            }
            if (my < edge) my = (py + ih / 2 - mh / 2).coerceIn(edge, max(edge, s.y - edge - mh))
            mlp.y = my
            // Exact size: with WRAP_CONTENT the blur and tint layers would stretch to the screen.
            mlp.width = mw
            mlp.height = mh

            val blurred = shot != null && setBlur(shot, s.x, s.y, mw, mh)
            tint.setBackgroundColor(if (blurred) g.tint else g.tintNoBlur)

            // Blooms out of the snip: from the point nearest to it, fast, out of a blur, settling
            // with a hair of overshoot (the 3D Touch peek's last phase).
            root.pivotX = (px + iw / 2f - mlp.x).coerceIn(0f, mw.toFloat())
            root.pivotY = if (below) 0f else mh.toFloat()
            val fade = svc.animOn()
            root.alpha = if (fade) 0f else 1f
            root.scaleX = if (fade) 0.5f else 1f
            root.scaleY = if (fade) 0.5f else 1f
            val maxBlur = svc.dp(12f)
            if (fade) root.setRenderEffect(RenderEffect.createBlurEffect(maxBlur, maxBlur, Shader.TileMode.DECAL))
            try {
                svc.wm.addView(root, mlp)
            } catch (_: Exception) {
                gone = true
                return
            }
            if (!fade) return
            root.animate().alpha(1f).setDuration(150).setInterpolator(EASE).start()
            for (prop in listOf(DynamicAnimation.SCALE_X, DynamicAnimation.SCALE_Y)) {
                bloom += SpringAnimation(root, prop).apply {
                    spring = SpringForce(1f).setStiffness(600f).setDampingRatio(0.8f)
                    start()
                }
            }
            ValueAnimator.ofFloat(1f, 0f).apply {
                duration = 240
                interpolator = EASE
                addUpdateListener {
                    val r = maxBlur * (it.animatedValue as Float)
                    root.setRenderEffect(if (r < 0.5f) null else RenderEffect.createBlurEffect(r, r, Shader.TileMode.DECAL))
                }
                start()
            }
        }

        /**
         * Shrinks [shot] to a third and lays it, blurred, under the whole screen; the panel shows
         * the part behind it, so the blur stays right when the panel moves or changes size.
         */
        @Suppress("UNUSED_PARAMETER")
        private fun setBlur(shot: Bitmap, sw: Int, sh: Int, mw: Int, mh: Int): Boolean = try {
            val small = Bitmap.createScaledBitmap(shot, max(1, shot.width / 3), max(1, shot.height / 3), true)
            blur.setImageBitmap(small)
            blur.layoutParams = FrameLayout.LayoutParams(sw, sh)
            alignBlur()
            val r = svc.dp(22f)
            blur.setRenderEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP))
            true
        } catch (_: Throwable) {
            false
        } finally {
            shot.recycle()
        }

        private fun alignBlur() {
            blur.translationX = -mlp.x.toFloat()
            blur.translationY = -mlp.y.toFloat()
        }

        fun dismiss() {
            if (gone) return
            gone = true
            bloom.forEach { it.cancel() }
            if (!root.isAttachedToWindow) {
                svc.wm.removeQuietly(root)
                return
            }
            root.animate().cancel()
            root.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(svc.dur(160)).setInterpolator(STANDARD)
                .withEndAction { svc.wm.removeQuietly(root) }.start()
        }

        fun removeNow() {
            gone = true
            bloom.forEach { it.cancel() }
            root.animate().cancel()
            svc.wm.removeQuietly(root)
        }
    }

    private companion object {
        const val KNOB_ALPHA = 0.9f
    }
}
