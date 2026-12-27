package keeper.aem

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Optional thin tab on the left or right screen edge (Settings > Edge Handle). Tap it to snip;
 * hold it for the recent snips; drag it up or down to move it.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class EdgeHandle(private val svc: KeeperService) {
    private val view = HandleView()
    private val w = svc.dp(22f).roundToInt()
    private val h = svc.dp(96f).roundToInt()
    private val lp = overlayParams(w, h)
    private var hidden = false
    private val leftSide = Prefs.on(svc, Prefs.EDGE_LEFT)

    /** The way it slides in from the edge. */
    private val slide get() = if (leftSide) -svc.dp(12f) else svc.dp(12f)

    fun show() {
        place()
        view.alpha = 0f
        view.translationX = slide
        try {
            svc.wm.addView(view, lp)
        } catch (_: Exception) {
            return
        }
        view.animate().alpha(1f).translationX(0f).setDuration(svc.dur(380)).setInterpolator(EASE).start()
    }

    /** Its edge, at the saved height. */
    fun place() {
        val s = svc.screenSize()
        lp.x = if (leftSide) 0 else s.x - w
        lp.y = (Prefs.edgeY(svc) * s.y - h / 2f).roundToInt().coerceIn(0, maxOf(0, s.y - h))
        if (view.isAttachedToWindow) {
            try {
                svc.wm.updateViewLayout(view, lp)
            } catch (_: Exception) {
            }
        }
    }

    /** Hidden while a screenshot is taken; [fadeMs] > 0 fades it out first. */
    fun setHidden(hide: Boolean, fadeMs: Long = 0) {
        if (hide == hidden || !view.isAttachedToWindow) return
        hidden = hide
        view.animate().cancel()
        if (hide) {
            if (fadeMs > 0) {
                view.animate().alpha(0f).setDuration(fadeMs).setInterpolator(STANDARD)
                    .withEndAction { view.visibility = View.INVISIBLE }.start()
            } else {
                view.visibility = View.INVISIBLE
            }
        } else {
            view.alpha = 0f
            view.visibility = View.VISIBLE
            view.animate().alpha(1f).setDuration(svc.dur(260)).setInterpolator(EASE).start()
        }
    }

    fun remove(animate: Boolean) {
        view.animate().cancel()
        if (!animate || !view.isAttachedToWindow) {
            svc.wm.removeQuietly(view)
            return
        }
        view.animate().alpha(0f).translationX(slide).setDuration(svc.dur(220)).setInterpolator(STANDARD)
            .withEndAction { svc.wm.removeQuietly(view) }.start()
    }

    private inner class HandleView : View(svc) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xD9FFFFFF.toInt() }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = svc.dp(1f)
            color = 0x4D000000
        }
        private val pill = RectF()
        private val slop = ViewConfiguration.get(svc).scaledTouchSlop.toFloat()
        private var downRaw = 0f
        private var startY = 0
        private var dragging = false
        private var held = false
        private val hold = Runnable {
            held = true
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            svc.recentSnips(fromShade = false)
        }

        override fun onDraw(c: Canvas) {
            val pw = svc.dp(4.5f)
            val ph = svc.dp(56f)
            val l = if (leftSide) svc.dp(5f) else width - svc.dp(5f) - pw
            pill.set(l, (height - ph) / 2f, l + pw, (height + ph) / 2f)
            c.drawRoundRect(pill, pw / 2, pw / 2, fill)
            c.drawRoundRect(pill, pw / 2, pw / 2, stroke)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRaw = e.rawY
                    startY = lp.y
                    dragging = false
                    held = false
                    postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                    animate().scaleX(1.15f).scaleY(1.04f).setDuration(svc.dur(160)).setInterpolator(EASE).start()
                }

                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - downRaw
                    if (!dragging && !held && abs(dy) > slop) {
                        dragging = true
                        removeCallbacks(hold)
                    }
                    if (dragging) {
                        val s = svc.screenSize()
                        lp.y = (startY + dy).roundToInt().coerceIn(0, maxOf(0, s.y - h))
                        try {
                            svc.wm.updateViewLayout(this, lp)
                        } catch (_: Exception) {
                        }
                    }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    animate().scaleX(1f).scaleY(1f).setDuration(svc.dur(260)).setInterpolator(EASE).start()
                    removeCallbacks(hold)
                    if (held) return true
                    if (dragging) {
                        Prefs.edgeY(svc, (lp.y + h / 2f) / svc.screenSize().y)
                    } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                        performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                        svc.capture(delayMs = 60, fromShade = false)
                    }
                }
            }
            return true
        }
    }
}
