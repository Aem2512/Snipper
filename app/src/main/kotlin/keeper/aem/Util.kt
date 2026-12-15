package keeper.aem

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator

internal fun Context.dp(v: Float): Float = v * resources.displayMetrics.density

/** Full physical screen size in the current rotation (status and navigation bars included). */
internal fun Context.screenSize(): Point {
    val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    val p = Point()
    @Suppress("DEPRECATION")
    display.getRealSize(p)
    return p
}

/**
 * Window parameters for an accessibility overlay placed in raw screen coordinates.
 * Accessibility overlays need no overlay permission and are trusted, so touches pass
 * through click-through pins even when they are fully opaque.
 */
internal fun overlayParams(width: Int, height: Int, focusable: Boolean = false): WindowManager.LayoutParams {
    var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
    if (!focusable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
    return WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        flags,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        windowAnimations = 0
    }
}

/**
 * Removes an overlay window if it was added. No isAttachedToWindow check: a window added a moment
 * ago is not attached until its first frame, and skipping it then would leave it on screen for good.
 */
internal fun WindowManager.removeQuietly(view: View) {
    try {
        removeViewImmediate(view)
    } catch (_: Exception) {
    }
}

/** Ambient's curves: a long, soft ease-out for things arriving, the standard curve for leaving. */
internal val EASE = PathInterpolator(0.16f, 1f, 0.3f, 1f)
internal val STANDARD = PathInterpolator(0.4f, 0f, 0.2f, 1f)

/** Animation length, or 0 when Enable Animations is off (everything then jumps to its end). */
internal fun Context.dur(ms: Long): Long = if (Prefs.on(this, Prefs.ANIM)) ms else 0L

internal fun Context.animOn(): Boolean = Prefs.on(this, Prefs.ANIM)

/** ColorOS glass colours for Snipper's floating buttons, following the phone's light or dark mode. */
internal class Glass(c: Context) {
    val night = (c.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES

    /** Icon colour. */
    val ink: Int = if (night) 0xFFFFFFFF.toInt() else 0xFF1F1F1F.toInt()

    /** Tint laid over the blur, and the stronger one used when there is no blur. */
    val tint: Int = if (night) 0x8C1E1E20.toInt() else 0xB3F5F5F7.toInt()
    val tintNoBlur: Int = if (night) 0xEB1E1E20.toInt() else 0xF2F5F5F7.toInt()

    /** Hairline edge. */
    val edge: Int = if (night) 0x26FFFFFF else 0x1F000000

    /** Pressed-button circle. */
    val press: Int = if (night) 0x29FFFFFF else 0x1A000000

    /** ColorOS red for Close. */
    val red: Int = 0xFFFF453A.toInt()

    /** The phone's accent colour (ColorOS theme colour). */
    val accent: Int = try {
        c.getColor(android.R.color.system_accent1_500)
    } catch (_: Throwable) {
        0xFF0A84FF.toInt()
    }
}

/**
 * A small, blurred copy of [src] (1/[factor] of its size, three box-blur passes of [radius] px),
 * made on the CPU so the glass behind the drop buttons costs nothing per frame. Background thread.
 */
internal fun blurredSmall(src: Bitmap, factor: Int = 6, radius: Int = 5): Bitmap? = try {
    val w = maxOf(1, src.width / factor)
    val h = maxOf(1, src.height / factor)
    val small = Bitmap.createScaledBitmap(src, w, h, true)
    val px = IntArray(w * h)
    small.getPixels(px, 0, w, 0, 0, w, h)
    if (small !== src) small.recycle()
    val tmp = IntArray(maxOf(w, h))
    repeat(3) {
        for (y in 0 until h) boxLine(px, y * w, 1, w, radius, tmp)
        for (x in 0 until w) boxLine(px, x, w, h, radius, tmp)
    }
    Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
} catch (_: Throwable) {
    null
}

/** One running-average pass over [n] pixels starting at [start], [step] apart (edges clamp). */
private fun boxLine(px: IntArray, start: Int, step: Int, n: Int, r: Int, tmp: IntArray) {
    var a = 0; var rr = 0; var gg = 0; var bb = 0
    val span = 2 * r + 1
    for (i in -r..r) {
        val c = px[start + i.coerceIn(0, n - 1) * step]
        a += c ushr 24; rr += (c shr 16) and 255; gg += (c shr 8) and 255; bb += c and 255
    }
    for (i in 0 until n) {
        tmp[i] = ((a / span) shl 24) or ((rr / span) shl 16) or ((gg / span) shl 8) or (bb / span)
        val out = px[start + (i - r).coerceIn(0, n - 1) * step]
        val inn = px[start + (i + r + 1).coerceIn(0, n - 1) * step]
        a += (inn ushr 24) - (out ushr 24)
        rr += ((inn shr 16) and 255) - ((out shr 16) and 255)
        gg += ((inn shr 8) and 255) - ((out shr 8) and 255)
        bb += (inn and 255) - (out and 255)
    }
    for (i in 0 until n) px[start + i * step] = tmp[i]
}
