package keeper.aem

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A snip in History and its size in pixels. */
internal class PastSnip(val file: File, val w: Int, val h: Int)

/** The newest snips in History that can be read. Background thread. */
internal fun loadRecent(svc: KeeperService): List<PastSnip> = History.list(svc).take(HistoryTray.MOST).mapNotNull { f ->
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, o)
    if (o.outWidth > 0 && o.outHeight > 0) PastSnip(f, o.outWidth, o.outHeight) else null
}

/**
 * The live activity opened up: a glass tray under the status bar with the recent snips. Swipe
 * through them and tap one to put it in the middle of the screen. Hold one to pick several, one by
 * one: they are numbered, and Stack puts them on screen as one stack in that order. A touch
 * anywhere else closes the tray (and still reaches the app below), and so does leaving it alone.
 */
@SuppressLint("ClickableViewAccessibility")
internal class HistoryTray(
    private val svc: KeeperService,
    private val snips: List<PastSnip>,
    private val behind: Bitmap?,
    private val onGone: (HistoryTray) -> Unit,
) {
    private val g = Glass(svc)
    private val corner = svc.dp(30f)
    private var gone = false
    private val springs = mutableListOf<SpringAnimation>()
    private var sharpen: ValueAnimator? = null
    private val idle = Runnable { dismiss() }

    private val root = object : FrameLayout(svc) {
        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                dismiss()
                return true
            }
            if (gone) return true
            stayOpen()
            return super.dispatchTouchEvent(ev)
        }
    }.apply {
        outlineProvider = rounded(corner)
        clipToOutline = true
        foreground = GradientDrawable().apply {
            cornerRadius = corner
            setStroke(svc.dp(1f).roundToInt().coerceAtLeast(1), g.edge)
        }
    }

    private fun rounded(r: Float) = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, r)
    }

    private var toldAt = -20_001L

    private fun stayOpen() {
        // Looking through the snips keeps the live activity going (no need to say so at every touch).
        val now = SystemClock.uptimeMillis()
        if (now - toldAt > 20_000L) {
            toldAt = now
            svc.io.execute { LiveHistory.touch(svc) }
        }
        svc.main.removeCallbacks(idle)
        svc.main.postDelayed(idle, if (picked.isEmpty()) IDLE_MS else 3 * IDLE_MS)
    }

    fun show() {
        val s = svc.screenSize()
        val margin = svc.dp(12f)
        val w = min(s.x - 2 * margin, svc.dp(440f)).roundToInt()
        val h = (svc.dp(12f) + svc.dp(THUMB_H) + svc.dp(10f) + svc.dp(40f) + svc.dp(12f)).roundToInt()
        val bar = try {
            svc.wm.currentWindowMetrics.windowInsets
                .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top
        } catch (_: Throwable) {
            svc.dp(32f).roundToInt()
        }
        val lp = overlayParams(w, h).apply {
            flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            x = (s.x - w) / 2
            y = bar + svc.dp(8f).roundToInt()
        }
        fill(s.x, s.y, lp)

        val move = svc.animOn()
        root.pivotX = w / 2f
        root.pivotY = 0f
        if (move) {
            root.alpha = 0f
            root.scaleX = 0.6f
            root.scaleY = 0.6f
            blurBy(svc.dp(12f))
        }
        try {
            svc.wm.addView(root, lp)
        } catch (_: Exception) {
            finish()
            return
        }
        svc.stage.warm()   // picked snips fly from here to the middle of the screen
        stayOpen()
        if (!move) return
        // Grows out of the status bar, from a soft blur into sharp glass.
        root.animate().alpha(1f).setDuration(180).setInterpolator(EASE).start()
        for (p in listOf(DynamicAnimation.SCALE_X, DynamicAnimation.SCALE_Y)) {
            springs += SpringAnimation(root, p).apply {
                spring = SpringForce(1f).setStiffness(420f).setDampingRatio(1f)
                start()
            }
        }
        sharpen = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 300
            interpolator = EASE
            addUpdateListener { blurBy(svc.dp(12f) * (it.animatedValue as Float)) }
            start()
        }
    }

    private fun blurBy(r: Float) =
        root.setRenderEffect(if (r < 0.5f) null else RenderEffect.createBlurEffect(r, r, Shader.TileMode.DECAL))

    private fun fill(sw: Int, sh: Int, lp: WindowManager.LayoutParams) {
        val m = FrameLayout.LayoutParams.MATCH_PARENT
        if (behind != null) {
            root.addView(ImageView(svc).apply {
                scaleType = ImageView.ScaleType.FIT_XY
                setImageBitmap(behind)
                translationX = -lp.x.toFloat()
                translationY = -lp.y.toFloat()
            }, FrameLayout.LayoutParams(sw, sh))
        }
        root.addView(View(svc).apply { setBackgroundColor(if (behind != null) g.tint else g.tintNoBlur) }, FrameLayout.LayoutParams(m, m))

        val edge = svc.dp(12f).roundToInt()
        val gap = svc.dp(8f).roundToInt()
        val strip = LinearLayout(svc).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(edge, 0, edge, 0)
        }
        snips.forEachIndexed { i, p ->
            val cell = Cell(p)
            cells[p] = cell
            strip.addView(cell, LinearLayout.LayoutParams(widthOf(p), svc.dp(THUMB_H).roundToInt()).apply {
                if (i > 0) marginStart = gap
            })
        }
        val scroll = HorizontalScrollView(svc).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = false
            addView(strip)
        }
        root.addView(scroll, FrameLayout.LayoutParams(m, svc.dp(THUMB_H).roundToInt()).apply { topMargin = edge })

        val buttons = LinearLayout(svc).apply { orientation = LinearLayout.HORIZONTAL }
        fun add(b: View, share: Float, start: Int) =
            buttons.addView(b, LinearLayout.LayoutParams(0, m, share).apply { marginStart = start })
        add(copy, 0.85f, 0)
        add(middle, 1f, gap)
        add(last, 1.15f, gap)
        root.addView(buttons, FrameLayout.LayoutParams(m, svc.dp(40f).roundToInt(), Gravity.BOTTOM).apply {
            setMargins(edge, 0, edge, edge)
        })
    }

    /** As wide as the snip's shape asks for, within reason. */
    private fun widthOf(p: PastSnip) =
        (svc.dp(THUMB_H) * p.w / p.h).coerceIn(svc.dp(68f), svc.dp(190f)).roundToInt()

    // ---- picking several ----

    private val picked = mutableListOf<PastSnip>()
    private val cells = HashMap<PastSnip, Cell>()

    private val copy = pill("Copy", g.ink) { copyPicked() }
    private val middle = pill("New Snip", g.ink) {
        if (picked.isEmpty()) {
            dismiss()
            svc.capture(delayMs = 200, fromShade = false)
        } else {
            showPicked()
        }
    }
    private val last = pill("Close History", g.red) {
        if (picked.isEmpty()) {
            LiveHistory.cancel(svc)
            dismiss()
        } else {
            picked.clear()
            refresh()
        }
    }

    /** A picture in the strip with its number while it is picked. */
    private inner class Cell(val p: PastSnip) : FrameLayout(svc) {
        val picture = thumb(p)
        private val ring = View(svc).apply {
            background = GradientDrawable().apply {
                cornerRadius = svc.dp(14f)
                setStroke(svc.dp(3f).roundToInt(), g.accent)
            }
            alpha = 0f
        }
        private val number = TextView(svc).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(g.accent)
            }
            alpha = 0f
            scaleX = 0.5f
            scaleY = 0.5f
        }

        init {
            val m = LayoutParams.MATCH_PARENT
            addView(picture, LayoutParams(m, m))
            addView(ring, LayoutParams(m, m))
            val s = svc.dp(24f).roundToInt()
            addView(number, LayoutParams(s, s, Gravity.TOP or Gravity.END).apply {
                val e = svc.dp(6f).roundToInt()
                setMargins(e, e, e, e)
            })
        }

        /** [n]: its place among the picked ones (1 is the first), or 0. */
        fun mark(n: Int, picking: Boolean) {
            if (n > 0) number.text = "$n"
            val on = if (n > 0) 1f else 0f
            ring.animate().alpha(on).setDuration(svc.dur(180)).setInterpolator(EASE).start()
            number.animate().alpha(on).scaleX(0.5f + 0.5f * on).scaleY(0.5f + 0.5f * on)
                .setDuration(svc.dur(240)).setInterpolator(EASE).start()
            picture.animate().alpha(if (picking && n == 0) 0.6f else 1f).setDuration(svc.dur(180)).setInterpolator(EASE).start()
        }

        /** A short nod: this is the one that was copied. */
        fun nod() {
            animate().scaleX(1.06f).scaleY(1.06f).setDuration(svc.dur(120)).setInterpolator(EASE).withEndAction {
                animate().scaleX(1f).scaleY(1f).setDuration(svc.dur(300)).setInterpolator(EASE).start()
            }.start()
        }
    }

    private fun toggle(p: PastSnip) {
        if (!picked.remove(p)) picked += p
        refresh()
        stayOpen()
    }

    private fun refresh() {
        cells.forEach { (p, cell) -> cell.mark(picked.indexOf(p) + 1, picked.isNotEmpty()) }
        say(copy, "Copy")
        say(middle, when (picked.size) {
            0 -> "New Snip"
            1 -> "Show"
            else -> "Stack ${picked.size}"
        })
        say(last, if (picked.isEmpty()) "Close History" else "Cancel")
        last.setTextColor(if (picked.isEmpty()) g.red else g.ink)
    }

    /** Changes a button's label with a quick fade. */
    private fun say(b: TextView, label: String) {
        if (b.tag == label) return
        b.tag = label
        b.animate().cancel()
        b.animate().alpha(0f).setDuration(svc.dur(80)).withEndAction {
            b.text = label
            b.animate().alpha(1f).setDuration(svc.dur(160)).start()
        }.start()
    }

    /** Copies the picked snips, or the newest one when none is picked. */
    private fun copyPicked() {
        val list = picked.ifEmpty { snips.take(1) }.toList()
        if (!svc.copyHistory(list.map { it.file })) {
            copy.performHapticFeedback(HapticFeedbackConstants.REJECT)
            return
        }
        if (picked.isEmpty()) cells[list[0]]?.nod()
        say(copy, "Copied")
        copy.postDelayed({ if (!gone) say(copy, "Copy") }, 1400L)
    }

    /** One goes to the middle of the screen; several go there as one stack, the first in front. */
    private fun showPicked() {
        val list = picked.filter { it.file.exists() }
        if (list.isEmpty() || svc.pins.size + (if (Prefs.on(svc, Prefs.KEEP_OLD)) list.size else 0) > KeeperService.MAX_PINS) {
            middle.performHapticFeedback(HapticFeedbackConstants.REJECT)
            return
        }
        if (list.size == 1) {
            svc.pinFromHistory(list[0].file)
        } else {
            val at = IntArray(2)
            svc.pinStack(list.map { it.file }, list.map { p ->
                val v = cells.getValue(p)
                v.getLocationOnScreen(at)
                RectF(at[0].toFloat(), at[1].toFloat(), (at[0] + v.width).toFloat(), (at[1] + v.height).toFloat())
            })
        }
        svc.io.execute { LiveHistory.show(svc) }
        dismiss()
    }

    private fun thumb(p: PastSnip): ImageView {
        val r = svc.dp(14f)
        return ImageView(svc).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = "Snip, " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(Date(p.file.nameWithoutExtension.toLongOrNull() ?: 0L))
            outlineProvider = rounded(r)
            clipToOutline = true
            setBackgroundColor(g.press)
            foreground = GradientDrawable().apply {
                cornerRadius = r
                setStroke(svc.dp(1f).roundToInt().coerceAtLeast(1), g.edge)
            }
            sinks(this)
            setOnClickListener {
                if (gone) return@setOnClickListener
                if (picked.isEmpty()) pick(p, it) else {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    toggle(p)
                }
            }
            setOnLongClickListener {
                if (!gone && p !in picked) toggle(p)
                true   // gives the usual long-press buzz
            }
            // One small job each, so a snip being saved never waits behind the whole strip.
            svc.io.execute {
                if (gone) return@execute
                val b = History.cover(p.file, widthOf(p), svc.dp(THUMB_H).roundToInt()) ?: return@execute
                svc.main.post {
                    if (gone) return@post
                    imageAlpha = 0
                    setImageBitmap(b)
                    ValueAnimator.ofInt(0, 255).apply {
                        duration = svc.dur(220)
                        addUpdateListener { a -> imageAlpha = a.animatedValue as Int }
                        start()
                    }
                }
            }
        }
    }

    private fun pill(label: String, ink: Int, action: () -> Unit) = TextView(svc).apply {
        text = label
        setTextColor(ink)
        tag = label
        textSize = 13.5f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        maxLines = 1
        fun shape(c: Int) = GradientDrawable().apply {
            cornerRadius = svc.dp(20f)
            setColor(c)
        }
        background = RippleDrawable(ColorStateList.valueOf(g.press), shape(g.press), shape(Color.WHITE))
        sinks(this)
        setOnClickListener {
            if (gone) return@setOnClickListener
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            action()
        }
    }

    /** ColorOS press feedback: it sinks a little and springs back. */
    private fun sinks(v: View) = v.setOnTouchListener { t, ev ->
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN ->
                t.animate().scaleX(0.94f).scaleY(0.94f).setDuration(svc.dur(120)).setInterpolator(EASE).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                t.animate().scaleX(1f).scaleY(1f).setDuration(svc.dur(320)).setInterpolator(EASE).start()
        }
        false
    }

    private fun pick(p: PastSnip, v: View) {
        if (gone) return
        if (!svc.canAddPin() || !p.file.exists()) {
            v.performHapticFeedback(HapticFeedbackConstants.REJECT)
            return
        }
        v.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        svc.pinFromHistory(p.file)
        svc.io.execute { LiveHistory.show(svc) }   // in use: its time starts again
        dismiss()
    }

    /** Shrinks back into the status bar. */
    fun dismiss() {
        if (gone) return
        gone = true
        stopMoving()
        if (!root.isAttachedToWindow || !svc.animOn()) {
            finish()
            return
        }
        root.animate().alpha(0f).scaleX(0.8f).scaleY(0.8f).setDuration(LEAVE_MS).setInterpolator(STANDARD)
            .setUpdateListener { blurBy(svc.dp(8f) * it.animatedFraction) }
            .withEndAction { finish() }.start()
    }

    fun removeNow() {
        gone = true
        stopMoving()
        finish()
    }

    private fun stopMoving() {
        svc.main.removeCallbacks(idle)
        springs.forEach { it.cancel() }
        sharpen?.cancel()
        root.animate().cancel()
    }

    private fun finish() {
        gone = true
        svc.main.removeCallbacks(idle)
        svc.wm.removeQuietly(root)
        onGone(this)
    }

    companion object {
        /** How many snips the tray holds; older ones are on the History page. */
        const val MOST = 20
        const val LEAVE_MS = 160L
        private const val THUMB_H = 120f
        private const val IDLE_MS = 12_000L
    }
}
