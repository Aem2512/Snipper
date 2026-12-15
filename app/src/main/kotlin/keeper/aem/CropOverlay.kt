package keeper.aem

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Full-screen frozen screenshot. Drag to select. With a selection: drag its edges or corners to
 * resize, drag anywhere else (inside or outside) to move it, or use two fingers anywhere to
 * resize it (handy when its edges sit where Android's Back gesture takes over). Pin with the check button or a
 * double-tap anywhere (inside the area or on the dark part). Cancel with the X button, Back, a
 * long-press, or a tap when nothing is selected.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class CropOverlay(
    private val svc: KeeperService,
    private val shot: Bitmap,
    private val onClosed: () -> Unit
) {
    private val view = CropView()
    private var closing = false
    private var closed = false
    private var dimAnim: ValueAnimator? = null

    fun show() {
        val size = svc.screenSize()
        val lp = overlayParams(size.x, size.y, focusable = true)
        try {
            svc.wm.addView(view, lp)
        } catch (_: Exception) {
            finish()
            return
        }
        view.requestFocus()
        // The screen darkens softly (ease in and out) instead of jumping, but quickly enough
        // that it never feels like waiting.
        animateDim(1f, svc.dur(320), STANDARD) {}
    }

    /** Animated cancel. */
    fun cancel() = close()

    /** Immediate removal (rotation or service shutdown). */
    fun dismissNow() {
        dimAnim?.cancel()
        view.animate().cancel()
        finish()
    }

    private fun close() {
        if (closing || closed) return
        closing = true
        animateDim(0f, svc.dur(180), STANDARD) {
            view.animate().alpha(0f).setDuration(svc.dur(160)).setInterpolator(STANDARD)
                .withEndAction { finish() }.start()
        }
    }

    private fun finish() {
        if (closed) return
        closed = true
        svc.wm.removeQuietly(view)
        view.release()
        if (!shot.isRecycled) shot.recycle()
        onClosed()
    }

    private fun animateDim(to: Float, ms: Long, curve: TimeInterpolator, end: () -> Unit) {
        dimAnim?.cancel()
        dimAnim = ValueAnimator.ofFloat(view.dimT, to).apply {
            duration = ms
            interpolator = curve
            addUpdateListener {
                view.dimT = it.animatedValue as Float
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

    /** Copies the selected part, adds it as a pin at the same place, and closes. */
    private fun commit(sel: RectF) {
        if (closing || closed) return
        if (view.width == 0 || view.height == 0 || !svc.canAddPin()) {
            view.performHapticFeedback(HapticFeedbackConstants.REJECT)
            return
        }
        val vw = view.width.toFloat()
        val vh = view.height.toFloat()
        Prefs.lastArea(svc, RectF(sel.left / vw, sel.top / vh, sel.right / vw, sel.bottom / vh))
        val sx = shot.width / vw
        val sy = shot.height / vh
        val l = (sel.left * sx).roundToInt().coerceIn(0, shot.width - 1)
        val t = (sel.top * sy).roundToInt().coerceIn(0, shot.height - 1)
        val r = (sel.right * sx).roundToInt().coerceIn(l + 1, shot.width)
        val b = (sel.bottom * sy).roundToInt().coerceIn(t + 1, shot.height)
        // Always a separate copy, so recycling the screenshot can never touch the pin.
        val part = try {
            val cs = shot.colorSpace ?: ColorSpace.get(ColorSpace.Named.SRGB)
            Bitmap.createBitmap(r - l, b - t, Bitmap.Config.ARGB_8888, true, cs).also {
                Canvas(it).drawBitmap(shot, Rect(l, t, r, b), Rect(0, 0, r - l, b - t), null)
            }
        } catch (_: Throwable) {
            view.performHapticFeedback(HapticFeedbackConstants.REJECT)
            return
        }
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        svc.addPin(part, loc[0] + sel.left, loc[1] + sel.top, 1f / sx)
        close()
    }

    private inner class CropView : View(svc) {
        var dimT = 0f

        private val minSide = svc.dp(24f)
        private val slop = ViewConfiguration.get(svc).scaledTouchSlop.toFloat()
        private val doubleTap = ViewConfiguration.getDoubleTapTimeout().toLong()
        private val longPressMs = ViewConfiguration.getLongPressTimeout().toLong()
        private val longPress = Runnable {
            if (!dragged && pressed == 0 && !closing) {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                cancel()
            }
        }
        private val snapPx = svc.dp(Prefs.snap(svc).toFloat())
        private val selStyle = Prefs.style(svc)
        private val grid = Prefs.on(svc, Prefs.GRID)
        private var pendingArea: RectF? = if (Prefs.on(svc, Prefs.KEEP_AREA)) Prefs.lastArea(svc) else null

        private val full = RectF()
        private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val dimPaint = Paint().apply { color = Color.BLACK }
        private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.WHITE
        }
        private val gridLight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = svc.dp(0.6f)
            color = Color.WHITE
        }
        private val gridDark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = svc.dp(0.6f)
            color = Color.BLACK
        }
        private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        // ColorOS glass bar: a real blur of the frozen screenshot behind it, a tint and a hairline.
        private val glass = Glass(svc)
        private val small: Bitmap? = try {
            Bitmap.createScaledBitmap(shot, max(1, shot.width / 4), max(1, shot.height / 4), true)
        } catch (_: Throwable) {
            null
        }
        private val blurNode = RenderNode("barBlur")
        private var blurReady = false
        // Around the area: a lighter blur that fades in over a short distance from its edges.
        private val bgNode = RenderNode("areaBlur")
        private val fadeR = svc.dp(55f)
        private val fadeMask = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT)
            maskFilter = android.graphics.BlurMaskFilter(svc.dp(55f), android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        private val fadeRect = RectF()
        private val barPath = Path()
        private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = svc.dp(1f)
        }
        private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val iconClose = svc.getDrawable(R.drawable.ic_close)!!.mutate()
        private val iconPin = svc.getDrawable(R.drawable.ic_pin)!!.mutate()
        private var pressT = 0f
        private var pressAnim: ValueAnimator? = null

        private var sel: RectF? = null
        private var mode = 0
        private var edges = 0
        private val start = RectF()
        private var downX = 0f
        private var downY = 0f
        private var dragged = false
        private var pressed = 0
        private var lastTap = 0L
        private var snapped = 0
        // Two-finger resize: the fingers' spread and midpoint when the second one landed.
        private var spanX0 = 0f
        private var spanY0 = 0f
        private var midX0 = 0f
        private var midY0 = 0f

        private var barVisible = false
        private var barT = 0f
        private var barAnim: ValueAnimator? = null
        private val bar = RectF()
        private val btnClose = RectF()
        private val btnPin = RectF()

        init {
            isFocusable = true
            isFocusableInTouchMode = true
        }

        /** Records the blurred screenshot once; the bar shows it through its rounded shape. */
        private fun buildBlur(w: Int, h: Int) {
            val src = small ?: return
            if (w <= 0 || h <= 0) return
            try {
                blurNode.setPosition(0, 0, w, h)
                val r = svc.dp(26f)
                blurNode.setRenderEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP))
                val rc = blurNode.beginRecording(w, h)
                rc.drawBitmap(src, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                blurNode.endRecording()
                bgNode.setPosition(0, 0, w, h)
                val r2 = svc.dp(14f)
                bgNode.setRenderEffect(RenderEffect.createBlurEffect(r2, r2, Shader.TileMode.CLAMP))
                val rc2 = bgNode.beginRecording(w, h)
                rc2.drawBitmap(src, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                bgNode.endRecording()
                blurReady = true
            } catch (_: Throwable) {
                blurReady = false
            }
        }

        /** Recycles the small copy used for the blur. */
        fun release() {
            blurReady = false
            try {
                blurNode.discardDisplayList()
                bgNode.discardDisplayList()
            } catch (_: Throwable) {
            }
            small?.recycle()
        }

        /** The pressed button sinks a little and its circle darkens (ColorOS feedback). */
        private fun animatePress(down: Boolean) {
            pressAnim?.cancel()
            pressAnim = ValueAnimator.ofFloat(pressT, if (down) 1f else 0f).apply {
                duration = if (down) 110 else 300
                interpolator = EASE
                addUpdateListener {
                    pressT = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            buildBlur(w, h)
            val a = pendingArea ?: return
            pendingArea = null
            val r = RectF(a.left * w, a.top * h, a.right * w, a.bottom * h)
            if (r.intersect(0f, 0f, w.toFloat(), h.toFloat()) && r.width() >= minSide && r.height() >= minSide) {
                sel = r
                post { layoutBar() }
            }
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            // Let drags that start at the screen edges select instead of going back.
            systemGestureExclusionRects = listOf(Rect(0, 0, width, height))
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) cancel()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        override fun onDraw(c: Canvas) {
            if (shot.isRecycled) return
            full.set(0f, 0f, width.toFloat(), height.toFloat())
            c.drawBitmap(shot, null, full, bmpPaint)
            dimPaint.alpha = (dimT * 72).roundToInt()
            val s = sel
            if (s == null) {
                c.drawRect(full, dimPaint)
                return
            }
            // Around the area the screen softly blurs, starting sharp at its edges and fading in
            // over a short distance (and with the darkening), so the area stays the clear part.
            if (blurReady && (!blurNode.hasDisplayList() || !bgNode.hasDisplayList())) buildBlur(width, height)
            if (blurReady && c.isHardwareAccelerated && bgNode.hasDisplayList()) {
                c.save()
                c.clipOutRect(s)
                val layer = c.saveLayerAlpha(full, (dimT * 255).roundToInt())
                c.drawRenderNode(bgNode)
                fadeRect.set(s)
                fadeRect.inset(-fadeR, -fadeR)
                c.drawRect(fadeRect, fadeMask)
                c.restoreToCount(layer)
                c.restore()
            }
            c.save()
            c.clipOutRect(s)
            c.drawRect(full, dimPaint)
            c.restore()

            val a = (dimT * 255).roundToInt()
            if (grid) {
                // Faint in the handle and bracket styles, so the lines never hide what you snip.
                val (light, dark) = when (selStyle) {
                    Prefs.STYLE_HANDLES -> 0.18f to 0.05f
                    Prefs.STYLE_BRACKETS -> 0.22f to 0.06f
                    else -> 0.32f to 0.08f
                }
                gridLight.alpha = (a * light).roundToInt()
                gridDark.alpha = (a * dark).roundToInt()
                val o = svc.dp(0.6f)
                for (i in 1..2) {
                    val gx = s.left + s.width() * i / 3f
                    val gy = s.top + s.height() * i / 3f
                    c.drawLine(gx + o, s.top, gx + o, s.bottom, gridDark)
                    c.drawLine(s.left, gy + o, s.right, gy + o, gridDark)
                    c.drawLine(gx, s.top, gx, s.bottom, gridLight)
                    c.drawLine(s.left, gy, s.right, gy, gridLight)
                }
            }

            border.alpha = a
            if (selStyle == Prefs.STYLE_THIN) {
                border.strokeWidth = svc.dp(1f)
                c.drawRect(s, border)
            } else if (selStyle == Prefs.STYLE_BRACKETS) {
                drawBrackets(c, s, a)
            } else {
                border.strokeWidth = svc.dp(2f)
                c.drawRect(s, border)
                handlePaint.alpha = a
                val hr = svc.dp(5f)
                c.drawCircle(s.left, s.top, hr, handlePaint)
                c.drawCircle(s.right, s.top, hr, handlePaint)
                c.drawCircle(s.left, s.bottom, hr, handlePaint)
                c.drawCircle(s.right, s.bottom, hr, handlePaint)
            }

            if (barT > 0f) drawBar(c, (a * barT).roundToInt())
        }

        private val bracket = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.WHITE
            strokeCap = Paint.Cap.SQUARE
            strokeJoin = Paint.Join.MITER
        }
        private val bracketPath = Path()

        /** Style 3: a thin frame with thick L corners and short bars at the middle of each edge, centred on the frame line. */
        private fun drawBrackets(c: Canvas, s: RectF, a: Int) {
            border.strokeWidth = svc.dp(1.2f)
            c.drawRect(s, border)
            val t = svc.dp(3.5f)
            bracket.strokeWidth = t
            bracket.alpha = a
            val o = 0f
            val l = s.left - o
            val tp = s.top - o
            val r = s.right + o
            val b = s.bottom + o
            val len = min(svc.dp(22f), min(s.width(), s.height()) / 3f)
            val bar = min(svc.dp(20f), min(s.width(), s.height()) / 4f) / 2f
            with(bracketPath) {
                reset()
                moveTo(l, tp + len); lineTo(l, tp); lineTo(l + len, tp)
                moveTo(r - len, tp); lineTo(r, tp); lineTo(r, tp + len)
                moveTo(r, b - len); lineTo(r, b); lineTo(r - len, b)
                moveTo(l + len, b); lineTo(l, b); lineTo(l, b - len)
                moveTo(s.centerX() - bar, tp); lineTo(s.centerX() + bar, tp)
                moveTo(s.centerX() - bar, b); lineTo(s.centerX() + bar, b)
                moveTo(l, s.centerY() - bar); lineTo(l, s.centerY() + bar)
                moveTo(r, s.centerY() - bar); lineTo(r, s.centerY() + bar)
            }
            c.drawPath(bracketPath, bracket)
        }

        private fun drawBar(c: Canvas, alpha: Int) {
            val layer = c.saveLayerAlpha(bar.left - 4, bar.top - 4, bar.right + 4, bar.bottom + 4, alpha)
            val sc = 0.9f + 0.1f * barT
            c.scale(sc, sc, bar.centerX(), bar.centerY())
            val r = bar.height() / 2
            barPath.reset()
            barPath.addRoundRect(bar, r, r, Path.Direction.CW)
            // Android drops a recording that went undrawn for a frame (the bar hides while you
            // drag the area), so record the blur again before showing it.
            if (blurReady && !blurNode.hasDisplayList()) buildBlur(width, height)
            val blurred = blurReady && c.isHardwareAccelerated && blurNode.hasDisplayList()
            if (blurred) {
                c.save()
                c.clipPath(barPath)
                c.drawRenderNode(blurNode)
                c.restore()
            }
            tintPaint.color = if (blurred) glass.tint else glass.tintNoBlur
            c.drawPath(barPath, tintPaint)
            edgePaint.color = glass.edge
            c.drawPath(barPath, edgePaint)

            val cr = svc.dp(20f)
            // X: a plain round button; its circle shows while pressed.
            val pc = if (pressed == 1) pressT else 0f
            if (pc > 0f) {
                circlePaint.color = glass.press
                circlePaint.alpha = (Color.alpha(glass.press) * pc).roundToInt()
                c.drawCircle(btnClose.centerX(), btnClose.centerY(), cr * (1f - 0.1f * pc), circlePaint)
            }
            c.save()
            c.scale(1f - 0.12f * pc, 1f - 0.12f * pc, btnClose.centerX(), btnClose.centerY())
            iconClose.setTint(glass.ink)
            drawIcon(c, iconClose, btnClose, 255)
            c.restore()
            // Pin: filled with the phone's accent colour, the main action.
            val pp = if (pressed == 2) pressT else 0f
            c.save()
            c.scale(1f - 0.1f * pp, 1f - 0.1f * pp, btnPin.centerX(), btnPin.centerY())
            circlePaint.color = glass.accent
            c.drawCircle(btnPin.centerX(), btnPin.centerY(), cr, circlePaint)
            if (pp > 0f) {
                circlePaint.color = Color.BLACK
                circlePaint.alpha = (40 * pp).roundToInt()
                c.drawCircle(btnPin.centerX(), btnPin.centerY(), cr, circlePaint)
            }
            iconPin.setTint(Color.WHITE)
            drawIcon(c, iconPin, btnPin, 255)
            c.restore()
            c.restoreToCount(layer)
        }

        private fun drawIcon(c: Canvas, d: Drawable, r: RectF, a: Int) {
            val half = svc.dp(12f)
            d.setBounds(
                (r.centerX() - half).roundToInt(), (r.centerY() - half).roundToInt(),
                (r.centerX() + half).roundToInt(), (r.centerY() + half).roundToInt()
            )
            d.alpha = a
            d.draw(c)
        }

        /** Fades the X / pin bar in or out. */
        private fun setBar(show: Boolean) {
            if (show == barVisible) return
            barVisible = show
            barAnim?.cancel()
            barAnim = ValueAnimator.ofFloat(barT, if (show) 1f else 0f).apply {
                duration = svc.dur(if (show) 260 else 120)
                interpolator = if (show) EASE else STANDARD
                addUpdateListener {
                    barT = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        private fun layoutBar() {
            val s = sel
            if (s == null) {
                setBar(false)
                return
            }
            val bw = svc.dp(116f)
            val bh = svc.dp(56f)
            val m = svc.dp(14f)
            val edge = svc.dp(56f)
            var by = s.bottom + m
            if (by + bh > height - edge) by = s.top - m - bh
            if (by < edge) by = s.bottom - m - bh
            by = by.coerceIn(0f, max(0f, height - bh))
            val bx = (s.centerX() - bw / 2).coerceIn(m, max(m, width - m - bw))
            bar.set(bx, by, bx + bw, by + bh)
            val inset = svc.dp(6f)
            btnClose.set(bx + inset, by, bx + bw / 2, by + bh)
            btnPin.set(bx + bw / 2, by, bx + bw - inset, by + bh)
            setBar(true)
        }

        private fun hitEdges(s: RectF, x: Float, y: Float): Int {
            val tx = min(svc.dp(24f), s.width() / 4)
            val ty = min(svc.dp(24f), s.height() / 4)
            val inY = y > s.top - ty && y < s.bottom + ty
            val inX = x > s.left - tx && x < s.right + tx
            var f = 0
            if (inY && abs(x - s.left) < tx) f = f or E_L
            if (inY && abs(x - s.right) < tx) f = f or E_R
            if (inX && abs(y - s.top) < ty) f = f or E_T
            if (inX && abs(y - s.bottom) < ty) f = f or E_B
            return f
        }

        /** Sticks the given edges to the screen edges when they come within the snap distance. */
        private fun snapEdges(r: RectF, mask: Int): Int {
            if (snapPx <= 0f) return 0
            val w = width.toFloat()
            val h = height.toFloat()
            var hit = 0
            if (mask and E_L != 0 && r.left < snapPx && r.right >= minSide) {
                r.left = 0f
                hit = hit or E_L
            }
            if (mask and E_R != 0 && w - r.right < snapPx && w - r.left >= minSide) {
                r.right = w
                hit = hit or E_R
            }
            if (mask and E_T != 0 && r.top < snapPx && r.bottom >= minSide) {
                r.top = 0f
                hit = hit or E_T
            }
            if (mask and E_B != 0 && h - r.bottom < snapPx && h - r.top >= minSide) {
                r.bottom = h
                hit = hit or E_B
            }
            return hit
        }

        /** Moves the whole area against a screen edge when it comes within the snap distance. */
        private fun snapMove(r: RectF): Int {
            if (snapPx <= 0f) return 0
            val w = width.toFloat()
            val h = height.toFloat()
            var hit = 0
            if (r.left < snapPx) {
                r.offset(-r.left, 0f)
                hit = hit or E_L
            } else if (w - r.right < snapPx) {
                r.offset(w - r.right, 0f)
                hit = hit or E_R
            }
            if (r.top < snapPx) {
                r.offset(0f, -r.top)
                hit = hit or E_T
            } else if (h - r.bottom < snapPx) {
                r.offset(0f, h - r.bottom)
                hit = hit or E_B
            }
            return hit
        }

        /** A second finger landed: from here the two resize the area (with none yet, they draw it). */
        private fun startPinch(e: MotionEvent) {
            removeCallbacks(longPress)
            dragged = true   // letting go is never a tap
            lastTap = 0
            setBar(false)
            mode = PINCH
            val x0 = e.getX(0)
            val y0 = e.getY(0)
            val x1 = e.getX(1)
            val y1 = e.getY(1)
            spanX0 = abs(x1 - x0)
            spanY0 = abs(y1 - y0)
            midX0 = (x0 + x1) / 2
            midY0 = (y0 + y1) / 2
            start.set(sel ?: placed(midX0, midY0, spanX0, spanY0).also { sel = it })
            snapped = snapEdges(RectF(start), E_L or E_T or E_R or E_B)
            invalidate()
        }

        /**
         * Spreading the fingers sideways widens the area, spreading them up and down makes it
         * taller, and moving both together moves it.
         */
        private fun pinch(e: MotionEvent) {
            val x0 = e.getX(0)
            val y0 = e.getY(0)
            val x1 = e.getX(1)
            val y1 = e.getY(1)
            val r = placed(
                start.centerX() + (x0 + x1) / 2 - midX0,
                start.centerY() + (y0 + y1) / 2 - midY0,
                start.width() + abs(x1 - x0) - spanX0,
                start.height() + abs(y1 - y0) - spanY0
            )
            snapFeedback(snapEdges(r, E_L or E_T or E_R or E_B))
            sel = r
            invalidate()
        }

        /** An area of about [bw] x [bh] centred on ([cx], [cy]), kept big enough and on screen. */
        private fun placed(cx: Float, cy: Float, bw: Float, bh: Float): RectF {
            val w = width.toFloat()
            val h = height.toFloat()
            val rw = bw.coerceIn(minSide, w)
            val rh = bh.coerceIn(minSide, h)
            val l = (cx - rw / 2).coerceIn(0f, w - rw)
            val t = (cy - rh / 2).coerceIn(0f, h - rh)
            return RectF(l, t, l + rw, t + rh)
        }

        /** A light tick each time an edge newly sticks. */
        private fun snapFeedback(hit: Int) {
            if (hit and snapped.inv() != 0) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            snapped = hit
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (closing || closed) return true
            val x = e.x
            val y = e.y
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragged = false
                    downX = x
                    downY = y
                    pressed = 0
                    val s = sel
                    if (s != null && barVisible && bar.contains(x, y)) {
                        pressed = if (btnPin.contains(x, y)) 2 else 1
                        animatePress(true)
                        return true
                    }
                    // Holding still dismisses Snipper.
                    postDelayed(longPress, longPressMs)
                    if (s == null) {
                        mode = CREATE
                        snapped = 0
                    } else {
                        start.set(s)
                        edges = hitEdges(s, x, y)
                        // Edges resize; anywhere else (inside or outside) moves the area.
                        mode = if (edges != 0) RESIZE else MOVE
                        snapped = snapEdges(RectF(s), E_L or E_T or E_R or E_B)
                    }
                }

                MotionEvent.ACTION_POINTER_DOWN -> if (pressed == 0 && e.pointerCount == 2) startPinch(e)

                // One finger of the two lifted: the area stays put until all are up.
                MotionEvent.ACTION_POINTER_UP -> if (mode == PINCH) mode = PINCHED

                MotionEvent.ACTION_MOVE -> {
                    if (pressed != 0) return true
                    if (mode == PINCH && e.pointerCount >= 2) {
                        pinch(e)
                        return true
                    }
                    if (mode == PINCHED) return true
                    if (!dragged && hypot(x - downX, y - downY) > slop) {
                        dragged = true
                        removeCallbacks(longPress)
                        setBar(false)
                    }
                    if (!dragged) return true
                    val w = width.toFloat()
                    val h = height.toFloat()
                    val cx = x.coerceIn(0f, w)
                    val cy = y.coerceIn(0f, h)
                    when (mode) {
                        CREATE -> {
                            val r = RectF(min(downX, cx), min(downY, cy), max(downX, cx), max(downY, cy))
                            snapFeedback(snapEdges(r, E_L or E_T or E_R or E_B))
                            sel = r
                        }
                        MOVE -> {
                            val r = RectF(start)
                            r.offset(
                                (x - downX).coerceIn(-start.left, w - start.right),
                                (y - downY).coerceIn(-start.top, h - start.bottom)
                            )
                            snapFeedback(snapMove(r))
                            sel = r
                        }
                        RESIZE -> {
                            val r = RectF(start)
                            val dx = x - downX
                            val dy = y - downY
                            if (edges and E_L != 0) r.left = (start.left + dx).coerceIn(0f, r.right - minSide)
                            if (edges and E_R != 0) r.right = (start.right + dx).coerceIn(r.left + minSide, w)
                            if (edges and E_T != 0) r.top = (start.top + dy).coerceIn(0f, r.bottom - minSide)
                            if (edges and E_B != 0) r.bottom = (start.bottom + dy).coerceIn(r.top + minSide, h)
                            snapFeedback(snapEdges(r, edges))
                            sel = r
                        }
                    }
                    invalidate()
                }

                MotionEvent.ACTION_UP -> {
                    removeCallbacks(longPress)
                    if (pressed != 0) {
                        val p = pressed
                        animatePress(false)
                        val s = sel
                        if (p == 2 && btnPin.contains(x, y) && s != null) commit(RectF(s))
                        else if (p == 1 && btnClose.contains(x, y)) cancel()
                        postDelayed({ if (pressT == 0f) pressed = 0 }, 320)
                        return true
                    }
                    if (!dragged) {
                        tap(x, y)
                    } else {
                        val s = sel
                        if (s != null && mode == CREATE && (s.width() < minSide || s.height() < minSide)) sel = null
                        layoutBar()
                    }
                    invalidate()
                }

                MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(longPress)
                    if (pressed != 0) animatePress(false)
                    pressed = 0
                    layoutBar()
                    invalidate()
                }
            }
            return true
        }

        @Suppress("UNUSED_PARAMETER")
        private fun tap(x: Float, y: Float) {
            val s = sel
            val now = SystemClock.uptimeMillis()
            if (s == null) {
                cancel()
                return
            }
            // A double-tap inside the area or on the dark part pins it; a single tap does nothing.
            if (now - lastTap < doubleTap) {
                lastTap = 0
                commit(RectF(s))
            } else {
                lastTap = now
            }
        }
    }

    private companion object {
        const val CREATE = 1
        const val MOVE = 2
        const val RESIZE = 3
        const val PINCH = 4
        const val PINCHED = 5
        const val E_L = 1
        const val E_T = 2
        const val E_R = 4
        const val E_B = 8
    }
}
