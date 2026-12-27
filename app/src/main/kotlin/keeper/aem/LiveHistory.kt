package keeper.aem

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import kotlin.math.max

/**
 * Recent snips as a live activity (Android's Live Updates, 16 and later; an ordinary silent
 * notification before that). Android allows no custom layout or scrolling in one, so it shows the
 * newest snip and its buttons, and a tap opens [HistoryTray], where the snips can be swiped.
 */
object LiveHistory {
    private const val CHANNEL = "liveHistory"
    private const val TAG = "liveHistory"
    private const val ID = 8

    /** Goes away by itself this long after the last new snip or the last touch in its tray. */
    private const val LASTS_MS = 2 * 60_000L

    /** Shown, and not closed since. */
    @Volatile
    private var on = false

    private fun nm(c: Context) = c.getSystemService(NotificationManager::class.java)

    fun wanted(c: Context) =
        Prefs.on(c, Prefs.LIVE) && Prefs.on(c, Prefs.HISTORY) && Prefs.on(c, Prefs.ENABLED)

    fun canNotify(c: Context) = Build.VERSION.SDK_INT < 33 ||
        c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** This phone has live activities, but they are switched off for Snipper. */
    fun promotionOff(c: Context): Boolean = try {
        Build.VERSION.SDK_INT >= 36 && !nm(c).canPostPromotedNotifications()
    } catch (_: Throwable) {
        false
    }

    /** Starts or refreshes it with the snips there are now. Background thread. */
    fun show(c: Context) {
        val files = if (wanted(c) && canNotify(c)) History.list(c) else emptyList()
        if (files.isEmpty()) {
            cancel(c)
            return
        }
        try {
            nm(c).createNotificationChannel(
                NotificationChannel(CHANNEL, "Live Activity", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Your recent snips in the status bar after you take one. Silent."
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                }
            )
            val text = if (files.size == 1) "1 snip. Tap to see it." else "${files.size} snips. Tap to swipe through them."
            fun base() = NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_pin)
                .setColor(c.getColor(android.R.color.system_accent1_600))
                .setContentTitle("Recent Snips")
            val b = base()
                .setContentText(text)
                .setContentIntent(button(c, OPEN))
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                // A locked screen that hides private content never shows the picture.
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(base().build())
                .setOngoing(true).setOnlyAlertOnce(true).setAutoCancel(false).setShowWhen(false)
                .setRequestPromotedOngoing(true)
                .setShortCriticalText("${files.size}")
                .setGroup(TAG)
                .setTimeoutAfter(LASTS_MS)
                .addAction(action(c, "Browse", OPEN, unlock = true))
                .addAction(action(c, "New Snip", SNIP, unlock = true))
                .addAction(action(c, "Close History", CLOSE, unlock = false))
            History.cover(files[0], 256, 256)?.let { b.setLargeIcon(square(it, 256)) }
            nm(c).notify(TAG, ID, b.build())
            on = true
        } catch (_: Exception) {
        }
    }

    /** In use: its two minutes start again. Does nothing once it was closed. Background thread. */
    fun touch(c: Context) {
        if (on) show(c)
    }

    fun cancel(c: Context) {
        on = false
        try {
            nm(c).cancel(TAG, ID)
        } catch (_: Exception) {
        }
    }

    internal const val OPEN = "keeper.aem.history.OPEN"
    internal const val SNIP = "keeper.aem.history.SNIP"
    internal const val CLOSE = "keeper.aem.history.CLOSE"

    private fun button(c: Context, what: String) = PendingIntent.getBroadcast(
        c, 0,
        Intent(c, HistoryReceiver::class.java).setAction(what).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun action(c: Context, title: String, what: String, unlock: Boolean) =
        NotificationCompat.Action.Builder(0, title, button(c, what)).setAuthenticationRequired(unlock).build()

    /** The middle of [src] as a square, [side] px. */
    private fun square(src: Bitmap, side: Int): Bitmap {
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val k = max(side / src.width.toFloat(), side / src.height.toFloat())
        val m = Matrix().apply {
            setScale(k, k)
            postTranslate((side - src.width * k) / 2f, (side - src.height * k) / 2f)
        }
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }
}

/** The live activity's buttons. */
class HistoryReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val what = i.action
        if (what == LiveHistory.CLOSE) {
            LiveHistory.cancel(c)
            KeeperService.instance?.closeTray()
            return
        }
        // Snips are private: nothing happens over a locked screen.
        if (c.getSystemService(KeyguardManager::class.java).isDeviceLocked) return
        if (run(what)) return
        // Android may just have restarted Snipper for this tap: its service connects in a moment.
        val app = c.applicationContext
        val wait = goAsync()
        Handler(Looper.getMainLooper()).postDelayed({
            if (!run(what)) LiveHistory.cancel(app)
            wait.finish()
        }, 1500L)
    }

    private fun run(what: String?): Boolean {
        val s = KeeperService.instance ?: return false
        when (what) {
            LiveHistory.OPEN -> s.openTray()
            // Long enough for the shade (or the live activity's card) to be gone from the picture.
            LiveHistory.SNIP -> s.capture(delayMs = 550, fromShade = true)
        }
        return true
    }
}
