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

    enum class Role { SOLO, TOP, HIDDEN }

    /** On its own, the front one of a stack (its window shows the whole stack), or one behind it (no window shown). */
    var role = Role.SOLO
        private set

    /** The stack it is in. */
    internal var deck: Deck? = null

    /** A finger is on it, or it still moves from one: its stack waits with taking over. */
    internal var restless = false
        private set

    /** The size it is shown at (its own [PinState.scale] once any resize ends). */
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

    /** The margins the window was last laid out with: all round, and above for a stack's others. */
    private var lpPad = 0
    private var lpPeek = 0
    private val peek get() = if (role == Role.TOP) svc.dp(DeckMath.PEEK + 2f).roundToInt() else 0

    private fun readStyle() {
        shadowOn = Prefs.on(svc, Prefs.SHADOW)
        pad = when {
            shadowOn -> svc.dp(20f).roundToInt()
            svc.animOn() -> svc.dp(6f).roundToInt()   // room for the reveal's small overshoot
            else -> 0
        }
        // One fixed, rounded-square corner for every snip, whatever its size.
        radius = if (Prefs.on(svc, Prefs.ROUND)) svc.dp(12f) else 0f
    }

    internal val corner get() = radius

    private fun setLayout() {
        lpPad = pad
        lpPeek = peek
        lp.width = iw + 2 * pad
        lp.height = ih + 2 * pad + lpPeek
        lp.x = posX.roundToInt() - pad
        lp.y = posY.roundToInt() - pad - lpPeek
    }

    private fun update() {
        setLayout()
        if (!attached) return
        pushLayout()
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
        if (!attached || closing || role == Role.HIDDEN) return
        stopMotion()
        closeMenu()
        endDrag()
        val s = svc.screenSize()
        posX = state.cx * s.x - iw / 2f
        posY = state.cy * s.y - ih / 2f
        clampNow()
        update()
        deck?.settled()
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
        lp.flags = if (state.locked || role == Role.HIDDEN) {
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
        if (role == Role.HIDDEN) return
        if (hide) {
            endDrag()
            deck?.away()
        } else {
            deck?.settled()
        }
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
            view.animate().alpha(state.alpha).setDuration(svc.dur(260)).setInterpolator(EASE).start()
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
        behindFade?.cancel()
        roomOff()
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
        restless = false
        deck?.settled()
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
    /** On its way into the Save or Trash bubble. */
    private var fx: PinFx? = null
    /** The move waits until the stage shows it (so it never runs ahead while still in its window). */
    private var pendingStart = false

    /** Still moving (the stage keeps drawing it until nothing in it moves). */
    val animating get() = morphAnim != null || fx != null || deck?.active == true

    private fun toStage(group: List<Pin> = listOf(this)): Boolean {
        if (!attached || hidden) return false
        group.forEach { if (it.stageSt == StageSt.OFF) it.stageSt = StageSt.TAKING }
        if (svc.stage.take(group)) return true
        group.forEach { if (it.stageSt == StageSt.TAKING) it.stageSt = StageSt.OFF }
        return false
    }

    private var onStaged: (() -> Unit)? = null

    /** Hands [group] over to the stage for this snip's stack; false: it can't. */
    internal fun enterStage(group: List<Pin>) = toStage(group)

    /** Runs [f] once the stage shows it (now, if it already does), so nothing moves in two places. */
    internal fun whenStaged(f: () -> Unit) {
        if (stageSt != StageSt.TAKING) {
            f()
            return
        }
        val before = onStaged
        onStaged = {
            before?.invoke()
            f()
        }
        val mine = onStaged
        svc.main.postDelayed({ if (mine != null && onStaged === mine) runStaged() }, 200L)
    }

    private fun runStaged() {
        val f = onStaged
        onStaged = null
        f?.invoke()
    }

    /** Its window shows nothing now, so it can be on the stage at once. */
    internal fun armOnStage() {
        stageSt = StageSt.ON
        view.onStage = true
    }

    /** The stage has shown it: its own window hides it, and once that is on screen, may move. */
    internal fun stageShown() {
        if (stageSt != StageSt.TAKING) return
        stageSt = StageSt.HIDING
        runStaged()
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
        deck?.stageDone()
        if (layoutDirty) pushLayout()
        view.invalidate()
    }

    /** Back to its own window: it shows there (in place), then [done] lets the stage drop it. */
    internal fun stageRelease(done: () -> Unit) {
        if (stageSt == StageSt.OFF) {
            done()
            deck?.stageDone()
            return
        }
        stageSt = StageSt.OFF
        if (layoutDirty) pushLayout()
        view.onStage = false
        awaitPlaced(0) {
            done()
            deck?.stageDone()
        }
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
        fx?.let {
            it.draw(c)
            return
        }
        val d = deck
        if (d != null && d.active) {
            if (d.host === this) d.draw(c)
            return
        }
        val r = morphRect ?: targetRect()
        val e = pad.toFloat() + 2f
        val l = kotlin.math.floor(r.left - e).toInt()
        val t = kotlin.math.floor(r.top - e - peek).toInt()
        val rr = kotlin.math.ceil(r.right + e).toInt()
        val b = kotlin.math.ceil(r.bottom + e).toInt()
        node.setPosition(l, t, rr, b)
        val rc = node.beginRecording()
        rc.translate(-l.toFloat(), -t.toFloat())
        view.paint(rc, r)
        node.endRecording()
        node.setAlpha(view.alpha)
        node.setPivotX(r.centerX() - l)
        node.setPivotY(r.centerY() - t)
        node.setScaleX(view.scaleX)
        node.setScaleY(view.scaleY)
        node.setRenderEffect(
            if (blurX < 0.6f && blurY < 0.6f) null
            else RenderEffect.createBlurEffect(max(blurX, 0.1f), max(blurY, 0.1f), Shader.TileMode.DECAL)
        )
        c.drawRenderNode(node)
        if (role == Role.TOP) d?.drawPillOver(c, r)
    }

    /**
     * Springs from where it is drawn now to [scale] at ([x], [y]), drawn on the [MorphStage] (its
     * window moves there at once, hidden).
     */
    fun morphTo(
        scale: Float, x: Float, y: Float, animate: Boolean, done: (() -> Unit)? = null,
        stiffness: Float = 230f, damping: Float = 0.9f,
    ) {
        val from = shownRect()
        finishMorph(runEnd = false)
        if (animate) deck?.away()
        curScale = scale
        posX = x
        posY = y
        val to = targetRect()
        val same = kotlin.math.abs(from.left - to.left) < 0.5f && kotlin.math.abs(from.top - to.top) < 0.5f &&
            kotlin.math.abs(from.width() - to.width()) < 0.5f && kotlin.math.abs(from.height() - to.height()) < 0.5f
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
            // It runs from 0 to 1. By default the library is content within 0.75 of the goal (its
            // unit is a pixel), so it jumped to the end after a quarter of the way.
            minimumVisibleChange = 0.001f
            spring = SpringForce(1f).setStiffness(stiffness).setDampingRatio(damping)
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

    // ---- its part in a stack (see Deck) ----

    /** Hidden while a screenshot is taken. */
    internal val isAway get() = hidden

    /** Its own size, centred on ([cx], [cy]), with some of it always on screen. */
    internal fun boxAt(cx: Float, cy: Float): Box {
        val w = (bmp.width * state.scale).roundToInt().coerceAtLeast(1).toFloat()
        val h = (bmp.height * state.scale).roundToInt().coerceAtLeast(1).toFloat()
        val s = svc.screenSize()
        val kx = min(svc.dp(40f), w)
        val ky = min(svc.dp(40f), h)
        return Box((cx - w / 2f).coerceIn(kx - w, s.x - kx), (cy - h / 2f).coerceIn(ky - h, s.y - ky), w, h)
    }

    /** Draws it as one card of a stack. */
    internal fun card(c: Canvas, r: RectF, shadow: Float, dim: Float, edge: Float, corner: Float = radius) =
        view.paintCard(c, r, shadow, dim, edge, corner)

    /** Draws just the picture, filling [r] (its middle, if the shape differs). */
    internal fun picture(c: Canvas, r: RectF, corner: Float, a: Float) = view.picture(c, r, corner, a)

    private var small: Bitmap? = null

    /** A small version for the strip. */
    internal fun mini(): Bitmap? = small ?: Deck.shrink(bmp, svc.dp(34f).roundToInt()).also { small = it }

    private fun place(b: Box) {
        posX = b.l
        posY = b.t
        curScale = state.scale
    }

    /**
     * Becomes the front one of its stack or a snip on its own, at [b] (null: where it is). [staged]:
     * the stage draws it now, and its window takes over later. [fade]: eases in.
     */
    internal fun showAs(r: Role, b: Box?, staged: Boolean, fade: Boolean = false) {
        role = r
        if (b != null) {
            stopMotion()
            place(b)
            view.scaleX = 1f
            view.scaleY = 1f
        }
        roomOff()
        behindA = if (state.alpha > 0.99f) 1f else 0f
        if (staged && stageSt == StageSt.OFF) armOnStage()
        applyTouchable()
        view.animate().cancel()
        val ease = fade && svc.animOn()
        view.alpha = if (ease) 0f else state.alpha
        if (!hidden) view.visibility = View.VISIBLE
        if (ease) view.animate().alpha(state.alpha).setDuration(260).setInterpolator(EASE).start()
        updateFractions()
        setLayout()
        pushLayout()
        view.invalidate()
    }

    /** Goes behind the front one of its stack: its window shows nothing. */
    internal fun goHidden() {
        role = Role.HIDDEN
        restless = false
        stopMotion()
        closeMenu()
        hideKnob()
        endReveal()
        cancelPress()
        roomOff()
        view.animate().cancel()
        view.scaleX = 1f
        view.scaleY = 1f
        view.alpha = 0f
        view.visibility = View.INVISIBLE
        svc.stage.forget(this)
        stageSt = StageSt.OFF
        layoutDirty = false
        view.onStage = false
        applyTouchable()
        setLayout()
        pushLayout()
    }

    /** Its place while the stage draws it on the way there. */
    internal fun moveBox(b: Box) {
        stopMotion()
        place(b)
        setLayout()
        pushLayout()
    }

    /** Back inside the screen if it ended outside, and its place is saved. */
    internal fun comeInside() {
        if (attached && !closing && role != Role.HIDDEN) settle()
    }

    /** Ready to join a stack: nothing of its own goes on, and it can be touched again. */
    internal fun freeForStack() {
        stopMotion()
        closeMenu()
        endReveal()
        restless = false
        if (state.locked) {
            state.locked = false
            hideKnob()
        }
    }

    /** Added from History as part of a stack: a window that shows nothing yet. */
    internal fun attachHidden() {
        readStyle()
        role = Role.HIDDEN
        val s = svc.screenSize()
        place(boxAt(s.x / 2f, s.y / 2f))
        applyTouchable()
        setLayout()
        view.alpha = 0f
        view.visibility = View.INVISIBLE
        try {
            svc.wm.addView(view, lp)
        } catch (_: Exception) {
            svc.removePin(this)
            return
        }
        attached = true
        z = ++svc.zCounter
    }

    internal fun showAlone(cx: Float, cy: Float) = showAs(Role.SOLO, boxAt(cx, cy), staged = false, fade = true)

    // ---- making room: another snip is held over this one ----

    private var roomT = 0f
    private val roomAt = FloatValueHolder(0f)
    private val roomSpring by lazy {
        SpringAnimation(roomAt).apply {
            minimumVisibleChange = 0.002f
            spring = SpringForce(0f).setStiffness(420f).setDampingRatio(0.78f)
            addUpdateListener { _, v, _ -> room(v) }
        }
    }

    internal val roomDim get() = 0.16f * roomT

    private fun room(v: Float) {
        roomT = v
        view.scaleX = 1f - 0.075f * v
        view.scaleY = 1f - 0.075f * v
        view.translationY = -svc.dp(12f) * v
        view.invalidate()
    }

    /** It steps back and up, darker, so the snip held over it has a place in front; or comes back. */
    internal fun makeRoom(on: Boolean) {
        if (!attached || closing) return
        if (!svc.animOn()) {
            room(if (on) 1f else 0f)
            return
        }
        cancelPress()
        roomAt.value = roomT
        roomSpring.animateToFinalPosition(if (on) 1f else 0f)
    }

    private fun roomOff() {
        if (roomT == 0f) return
        roomSpring.cancel()
        room(0f)
        roomAt.value = 0f
    }

    /** Where it is seen now, drawn back over a bubble or making room included. */
    internal fun seenRect(): RectF {
        val r = shownRect()
        val k = view.scaleX
        if (k == 1f && view.translationY == 0f) return r
        val px = lp.x + lp.width / 2f
        val py = lp.y + lp.height / 2f
        val y = view.translationY
        return RectF(px + (r.left - px) * k, py + (r.top - py) * k + y, px + (r.right - px) * k, py + (r.bottom - py) * k + y)
    }

    /** How much the others of its stack show behind it: not at all behind a see-through snip. */
    private var behindA = if (state.alpha > 0.99f) 1f else 0f
    private var behindFade: ValueAnimator? = null

    private fun fadeBehind() {
        behindFade?.cancel()
        behindFade = ValueAnimator.ofFloat(behindA, if (state.alpha > 0.99f) 1f else 0f).apply {
            duration = svc.dur(220)
            interpolator = EASE
            addUpdateListener {
                behindA = it.animatedValue as Float
                view.invalidate()
            }
            start()
        }
    }

    internal fun buzz(ok: Boolean) {
        view.performHapticFeedback(if (ok) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT)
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
        roomOff()
        svc.removePin(this)
    }

    /** Saved: goes into the Save bubble at [to] (see [SaveFx]). Returns how long that takes, in ms. */
    internal fun saveInto(to: SnipDock.Spot): Long =
        play(SaveFx(svc, this, seenRect(), to.x, to.y, to.r, SaveFx.pick(Prefs.saveFx(svc)))) {}

    /** Leaves the screen with [f], which the stage draws; [landed] when the last of it is in. Returns its length, in ms. */
    internal fun play(f: PinFx, landed: () -> Unit): Long {
        leave()
        if (!attached || !svc.animOn() || !toStage()) {
            buzz(true)
            landed()
            detach()
            return 0L
        }
        fx = f
        var beat = 0
        ValueAnimator.ofFloat(0f, f.total).apply {
            duration = f.total.toLong()
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                f.ms = it.animatedValue as Float
                while (beat < f.beats.size && f.ms >= f.beats[beat]) {
                    beat++
                    buzz(true)
                    if (beat == f.beats.size) landed()
                }
                svc.stage.redraw()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    fx = null
                    detach()
                }
            })
            start()
        }
        return f.total.toLong()
    }

    /** A quick pop, then gone (without the throw into the bin, see [TossFx]). */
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
            SnipDock.Drop.CLOSE -> svc.throwAway(deck?.finishNow() ?: this, d)
            SnipDock.Drop.CLOSE_ALL -> {
                d?.dismiss()
                svc.closeAll(first = this)
            }
            SnipDock.Drop.SAVE -> svc.saveAll(deck?.finishNow() ?: this, d, hx, hy)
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
        if (role == Role.TOP) fadeBehind()
        svc.saveStates()
    }

    private fun lock() {
        state.locked = true
        applyTouchable()
        update()
        deck?.away()
        showKnob()
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        svc.saveStates()
    }

    private fun unlock() {
        state.locked = false
        applyTouchable()
        update()
        deck?.settled()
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
    fun save(show: Boolean = true, after: (Boolean) -> Unit = {}) {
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
                if (show) if (ok) done() else fail()
                after(ok)
            }
        }
    }

    private fun done() {
        if (!attached) return
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        view.flash()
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
            if (stageSt != null && stageSt != StageSt.OFF || fx != null) svc.stage.redraw()
        }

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
        /** The snip this one would stack onto if let go now: it has been held over it for a moment. */
        private var stackTarget: Pin? = null
        private var hover: Pin? = null
        private val takeAim = Runnable {
            val t = hover ?: return@Runnable
            stackTarget = t
            t.makeRoom(true)
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }

        private fun setStackTarget(t: Pin?) {
            if (t === hover) return
            removeCallbacks(takeAim)
            stackTarget?.makeRoom(false)
            stackTarget = null
            hover = t
            // Just passing over another snip does nothing.
            if (t != null) postDelayed(takeAim, HOVER_MS)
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
            paintRect.set(p, p + lpPeek, width - p, height - p)
            paint(c, paintRect)
        }
        private val paintRect = RectF()

        /** Draws the snip with its picture in [at], and its stack's others behind it. */
        fun paint(c: Canvas, at: RectF) {
            val d = deck
            if (d != null && role == Role.TOP && !d.active && (!closing || d.leaving)) d.paintBehind(c, at, behindA)
            paintCard(c, at, 1f, roomDim, 0f)
            if (flashT > 0f) {
                flashPaint.alpha = (flashT * 255).roundToInt()
                c.drawRoundRect(at, radius, radius, flashPaint)
            }
        }

        private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }

        /** The picture in [at] with its shadow (0 to 1), darkened by [dim], and a thin light edge (0 to 1). */
        fun paintCard(c: Canvas, at: RectF, shadow: Float, dim: Float, line: Float, corner: Float = radius) {
            rect.set(at)
            val w = rect.width()
            val h = rect.height()
            if (w <= 0f || h <= 0f) return
            // One fixed corner radius for every snip (only capped for very thin ones).
            val r = min(corner, min(w, h) / 2f)
            if (shadowOn && shadow > 0.01f) {
                ambientShadow.setShadowLayer(svc.dp(15f), 0f, svc.dp(5f), (0x80 * shadow).roundToInt() shl 24)
                keyShadow.setShadowLayer(svc.dp(3f), 0f, svc.dp(1.5f), (0x59 * shadow).roundToInt() shl 24)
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
            if (dim > 0.004f) {
                dimPaint.alpha = (dim * 255).roundToInt()
                c.drawRoundRect(rect, r, r, dimPaint)
            }
            if (line > 0.01f) {
                val half = edge.strokeWidth / 2
                edge.alpha = (0x8C * line).roundToInt()
                rect.inset(half, half)
                c.drawRoundRect(rect, max(0f, r - half), max(0f, r - half), edge)
            }
        }

        fun picture(c: Canvas, at: RectF, corner: Float, a: Float) {
            val k = max(at.width() / bmp.width, at.height() / bmp.height)
            shaderMatrix.setScale(k, k)
            shaderMatrix.postTranslate(at.centerX() - bmp.width * k / 2f, at.centerY() - bmp.height * k / 2f)
            bitmapShader.setLocalMatrix(shaderMatrix)
            imgPaint.alpha = (a.coerceIn(0f, 1f) * 255).roundToInt()
            val r = min(corner, min(at.width(), at.height()) / 2f)
            c.drawRoundRect(at, r, r, imgPaint)
            imgPaint.alpha = 255
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (closing || deck?.busySpreading == true) return true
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
                    restless = true
                    downRawX = e.rawX
                    downRawY = e.rawY
                    startX = posX
                    startY = posY
                    homeX = posX
                    homeY = posY
                    moved = false
                    longPressed = false
                    pinching = false
                    // While its stack still moves, another snip may be in front: only taps and drags.
                    if (deck?.active != true) {
                        postDelayed(longPress, longPressMs)
                        postDelayed(preSnap, max(0L, longPressMs - 180L))
                    }
                    // The hold animation starts only once it is clearly a hold, never on a quick tap.
                    holding = true
                    postDelayed(holdLook, HOLD_LOOK_MS)
                }

                MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2 && !longPressed && deck?.active != true) {
                    deck?.away()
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
                            deck?.away()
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
                    val onto = stackTarget?.takeIf { dropped == null && it.isShown() }
                    if (onto != null) {
                        // It keeps standing back: from there it joins the stack.
                        stackTarget = null
                        hover = null
                    }
                    setStackTarget(null)
                    endDrag()
                    if (!moved || onto != null) restless = false
                    if (dropped != null) {
                        drop(dropped, homeX, homeY, d)
                    } else if (onto != null) {
                        performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                        svc.stack(this@Pin, onto)
                    } else if (!moved && !longPressed && deck != null) {
                        // A tap on a stack brings the next snip up, at once.
                        lastTap = 0
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        deck?.next()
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
                    // The menu opened: a stack caught while it glided is at rest here.
                    if (!moved && longPressed) saveSpot()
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
            if (svc.others(this@Pin).isNotEmpty()) add(R.drawable.ic_stack) {
                closeMenu()
                svc.stackAll(this@Pin)
            }
            deck?.let { d ->
                add(R.drawable.ic_unstack) {
                    closeMenu()
                    d.unstack()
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
        const val HOLD_LOOK_MS = 140L
        const val HOVER_MS = 130L
    }
}
