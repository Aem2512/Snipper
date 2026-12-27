package keeper.aem

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import java.io.File

/** Snipper's settings. Every switch reads its default from [DEFAULTS]. */
object Prefs {
    /** Snipper on or off (like Ambient's Enabled): off hides every snip and ignores every trigger. */
    const val ENABLED = "enabled"

    /** The first-run Setup Guide was finished (or skipped). */
    const val GUIDE_DONE = "guideDone"
    const val ICON = "appIcon"
    const val ANIM = "anim"
    const val GRID = "grid"
    const val ROUND = "round"
    const val SHADOW = "shadow"
    const val STYLE = "style"
    const val KEEP_OLD = "keepOld"
    const val KEEP_AREA = "keepArea"
    const val SNAP = "snap"
    const val COPY = "copy"
    const val DELAY = "delay"
    const val HISTORY = "history"
    const val HISTORY_LIMIT = "historyLimit"
    /** Recent snips as a live activity (see [LiveHistory]), and whether each new snip starts it. */
    const val LIVE = "liveHistory"
    const val LIVE_AUTO = "liveAuto"
    /** How a snip goes into the Save bubble: 0 a different way each time, else one of [SaveFx]'s. */
    const val SAVE_FX = "saveFx"
    /** Animation speeds in percent of normal: the fall into the bin, the way into the Save bubble, and Paper Fold's folding. */
    const val SPEED_THROW = "speedThrow"
    const val SPEED_MOVE = "speedMove"
    const val SPEED_FOLD = "speedFold"
    const val SPEED_MIN = 50
    const val SPEED_MAX = 200
    const val QR = "qr"
    const val QR_OPEN = "qrOpen"
    const val QR_REMOVE = "qrRemove"
    const val EDGE = "edge"
    const val EDGE_Y = "edgeY"
    const val EDGE_LEFT = "edgeLeft"
    const val LAST_AREA = "lastArea"

    /** Long-press menu buttons, in menu order. */
    const val BTN_QR = "btnQr"
    const val BTN_COPY = "btnCopy"
    const val BTN_SAVE = "btnSave"
    const val BTN_SHARE = "btnShare"
    const val BTN_FIT = "btnFit"
    const val BTN_OPACITY = "btnOpacity"
    const val BTN_LOCK = "btnLock"
    const val BTN_CLOSE = "btnClose"
    /** Save in the long-press menu (keeps the snip); Save the drop bubble is [BTN_SAVE]. */
    const val BTN_MENU_SAVE = "btnMenuSave"

    /** Offer test versions (GitHub pre-releases) in Updates. */
    const val BETA = "beta"
    val BUTTONS = listOf(BTN_COPY, BTN_MENU_SAVE, BTN_SHARE, BTN_FIT, BTN_OPACITY, BTN_LOCK, BTN_CLOSE, BTN_QR, BTN_SAVE)

    /** Selection styles: a thin white border, or the border with corner handles. */
    const val STYLE_THIN = 1
    const val STYLE_HANDLES = 2
    /** Thick corner brackets and mid-edge bars on a thin frame. */
    const val STYLE_BRACKETS = 3

    val DELAYS = listOf(0, 5, 10, 15, 25, 50, 75, 1000)
    val HISTORY_LIMITS = listOf(10, 25, 50, 100, 200)
    const val SNAP_MAX = 48

    private val DEFAULTS = mapOf(
        ENABLED to true,
        ANIM to true,
        GRID to false,
        ROUND to true,
        SHADOW to true,
        KEEP_OLD to true,
        KEEP_AREA to false,
        COPY to false,
        HISTORY to true,
        LIVE to true,
        LIVE_AUTO to true,
        QR to true,
        QR_OPEN to false,
        QR_REMOVE to false,
        EDGE to false,
        EDGE_LEFT to false,
        BTN_QR to true,
        BTN_COPY to true,
        BTN_SAVE to true,
        BTN_SHARE to true,
        BTN_FIT to true,
        BTN_OPACITY to true,
        BTN_LOCK to true,
        BTN_CLOSE to true,
        BTN_MENU_SAVE to false,
        BETA to false,
    )

    @JvmStatic
    fun sp(c: Context): SharedPreferences = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Keys that are not settings: never backed up, imported or reset. */
    val NOT_SETTINGS = setOf("updLatest", "updNotes", "updUrl", "updChecked", "updNotified", "updAuto", "updTaps", LAST_AREA, ICON)

    /** Every setting back to its default (update info and the last crop area stay). */
    fun resetAll(c: Context) {
        val e = sp(c).edit()
        for (k in sp(c).all.keys) if (k !in NOT_SETTINGS) e.remove(k)
        e.apply()
    }

    fun icon(c: Context): String = sp(c).getString(ICON, "fog") ?: "fog"
    fun icon(c: Context, v: String) = sp(c).edit().putString(ICON, v).apply()

    @JvmStatic
    fun on(c: Context, key: String) = sp(c).getBoolean(key, DEFAULTS[key] ?: false)
    fun set(c: Context, key: String, v: Boolean) = sp(c).edit().putBoolean(key, v).apply()

    fun style(c: Context) = sp(c).getInt(STYLE, STYLE_THIN)
    fun style(c: Context, v: Int) = sp(c).edit().putInt(STYLE, v).apply()

    fun saveFx(c: Context) = sp(c).getInt(SAVE_FX, 0)
    fun saveFx(c: Context, v: Int) = sp(c).edit().putInt(SAVE_FX, v).apply()

    fun percent(c: Context, key: String) = sp(c).getInt(key, if (key == SPEED_FOLD) 120 else 200).coerceIn(SPEED_MIN, SPEED_MAX)
    fun percent(c: Context, key: String, v: Int) = sp(c).edit().putInt(key, v).apply()
    fun speed(c: Context, key: String) = percent(c, key) / 100f

    /** Snap distance in dp; 0 is off. */
    fun snap(c: Context) = sp(c).getInt(SNAP, 12)
    fun snap(c: Context, v: Int) = sp(c).edit().putInt(SNAP, v).apply()

    /** Extra wait before the screenshot, in ms. */
    fun delay(c: Context) = sp(c).getInt(DELAY, 0)
    fun delay(c: Context, v: Int) = sp(c).edit().putInt(DELAY, v).apply()

    fun historyLimit(c: Context) = sp(c).getInt(HISTORY_LIMIT, 50)
    fun historyLimit(c: Context, v: Int) = sp(c).edit().putInt(HISTORY_LIMIT, v).apply()

    /** Edge handle centre as a fraction of the screen height. */
    fun edgeY(c: Context) = sp(c).getFloat(EDGE_Y, 0.4f)
    fun edgeY(c: Context, v: Float) = sp(c).edit().putFloat(EDGE_Y, v).apply()

    /** The last crop area as fractions of the screen, or null. */
    fun lastArea(c: Context): RectF? {
        val s = sp(c).getString(LAST_AREA, null) ?: return null
        val p = s.split(',').mapNotNull { it.toFloatOrNull() }
        if (p.size != 4) return null
        val r = RectF(p[0], p[1], p[2], p[3])
        return if (r.width() > 0f && r.height() > 0f) r else null
    }

    fun lastArea(c: Context, r: RectF) =
        sp(c).edit().putString(LAST_AREA, "${r.left},${r.top},${r.right},${r.bottom}").apply()
}

/** Past snips, newest first, as files/history/<time>.png. */
object History {
    private fun dir(c: Context) = File(c.filesDir, "history").apply { mkdirs() }

    private fun time(f: File) = f.nameWithoutExtension.toLongOrNull() ?: 0L

    fun list(c: Context): List<File> =
        dir(c).listFiles { f -> f.extension == "png" }?.sortedByDescending { time(it) } ?: emptyList()

    /** Copies a snip image into the history, then keeps only the newest [Prefs.historyLimit]. Background thread. */
    fun add(c: Context, src: File) {
        if (!src.exists()) return
        try {
            val out = File(dir(c), "${System.currentTimeMillis()}.png")
            src.copyTo(out, overwrite = true)
        } catch (_: Exception) {
        }
        trim(c)
    }

    fun trim(c: Context) {
        list(c).drop(Prefs.historyLimit(c)).forEach { it.delete() }
    }

    fun clear(c: Context) {
        dir(c).listFiles()?.forEach { it.delete() }
    }

    /** A small version that still fills [w] x [h] px sharply when cropped to it, however long or flat the snip. Background thread. */
    fun cover(f: File, w: Int, h: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var sample = 1
        while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2
        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (_: Throwable) {
        null
    }

    /** A small version for the History page. Background thread. */
    fun thumb(f: File, maxSide: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (_: Throwable) {
        null
    }
}
