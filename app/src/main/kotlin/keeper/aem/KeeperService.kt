package keeper.aem

import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.TileService
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.min

/**
 * Captures the screen when the tile, the accessibility shortcut, the Snip entry or the edge handle
 * is used, shows the crop screen, and owns the floating pins. Reads no screen content.
 */
class KeeperService : AccessibilityService() {

    internal val main = Handler(Looper.getMainLooper())

    /** One background thread, so image writes, reads and deletes run in order. */
    internal val io: ExecutorService = Executors.newSingleThreadExecutor()

    internal lateinit var wm: WindowManager
    internal lateinit var store: PinStore
    internal val pins = mutableListOf<Pin>()

    /** Where snips are drawn while they animate. */
    internal val stage by lazy { MorphStage(this) }

    /** The bubbles of the snip being dragged; a second dragged snip gets none. */
    internal var activeDock: SnipDock? = null

    private var crop: CropOverlay? = null
    private var edge: EdgeHandle? = null
    private var capturing = false

    /** The recent snips, opened from [LiveHistory]. */
    private var tray: HistoryTray? = null
    private var trayComing = false

    private val buttonCallback = object : AccessibilityButtonController.AccessibilityButtonCallback() {
        override fun onClicked(controller: AccessibilityButtonController) {
            if (enabled()) {
                capture(delayMs = 150, fromShade = false)
            } else {
                // Switched off: the shortcut opens Snipper so it can be switched back on.
                try {
                    startActivity(Intent(this@KeeperService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {
                }
            }
        }
    }

    // Kept in a field: SharedPreferences only holds listeners weakly.
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            Prefs.ROUND, Prefs.SHADOW, Prefs.ANIM -> pins.forEach { it.restyle() }
            Prefs.ENABLED -> applyEnabled()
            Prefs.EDGE -> updateEdge()
            Prefs.EDGE_LEFT -> {
                // Move it to the other side: out on the old edge, in on the new one.
                edge?.remove(animate = true)
                edge = null
                updateEdge()
            }
            Prefs.HISTORY_LIMIT -> io.execute { History.trim(this) }
            Prefs.HISTORY, Prefs.LIVE -> io.execute { LiveHistory.show(this) }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        store = PinStore(this)
        instance = this
        try {
            accessibilityButtonController.registerAccessibilityButtonCallback(buttonCallback)
        } catch (_: Exception) {
        }
        Prefs.sp(this).registerOnSharedPreferenceChangeListener(prefListener)
        if (enabled()) restorePins()
        updateEdge()
        refreshTile()
        Updater.schedule(this, false)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (instance !== this) return
        // The frozen screenshot no longer matches the screen after a rotation.
        crop?.dismissNow()
        tray?.removeNow()
        decks().forEach { it.finishNow() }
        stage.removeNow()
        pins.forEach { it.onScreenChanged() }
        edge?.place()
    }

    private fun shutdown() {
        if (instance !== this) return
        instance = null
        main.removeCallbacksAndMessages(null)
        Prefs.sp(this).unregisterOnSharedPreferenceChangeListener(prefListener)
        crop?.dismissNow()
        crop = null
        tray?.removeNow()
        trayComing = false
        LiveHistory.cancel(this)
        edge?.remove(animate = false)
        edge = null
        capturing = false
        decks().forEach { it.letGo(forget = false) }
        pins.forEach { it.detach() }
        pins.clear()
        stage.removeNow()
        try {
            accessibilityButtonController.unregisterAccessibilityButtonCallback(buttonCallback)
        } catch (_: Exception) {
        }
        refreshTile()
    }

    private fun refreshTile() {
        try {
            TileService.requestListeningState(this, ComponentName(this, CaptureTile::class.java))
        } catch (_: Exception) {
        }
    }

    fun enabled() = Prefs.on(this, Prefs.ENABLED)

    /** Enabled switched: bring the snips and the edge handle back, or fade them away (kept). */
    private fun applyEnabled() {
        if (instance !== this) return
        if (enabled()) {
            restorePins()
        } else {
            crop?.dismissNow()
            closeTray()
            LiveHistory.cancel(this)
            store.saveStates(pins.map { it.state })
            decks().forEach { it.letGo(forget = false) }
            pins.toList().forEach { it.retire() }
            pins.clear()
        }
        updateEdge()
        refreshTile()
    }

    private fun updateEdge() {
        if (instance !== this) return
        val want = Prefs.on(this, Prefs.EDGE) && enabled()
        if (want && edge == null) {
            edge = EdgeHandle(this).also { it.show() }
        } else if (!want) {
            edge?.remove(animate = true)
            edge = null
        }
    }

    // ---- capture ----

    /**
     * Hides the pins, waits for the shade (or the button ripple) to go away plus the Screenshot
     * Delay setting, then takes the screenshot. Ignored while a capture or the crop screen runs.
     */
    fun capture(delayMs: Long, fromShade: Boolean) {
        if (instance !== this || capturing || crop != null || !enabled()) return
        capturing = true
        closeTray()
        val wait = delayMs + 60 + Prefs.delay(this)
        // Snips and the edge handle fade out during the wait that is needed anyway, and are fully
        // gone a few frames before the screenshot, so it never shows them.
        val fade = dur((wait - 40).coerceIn(0, 200))
        decks().forEach { it.finishNow() }
        pins.forEach {
            it.closeMenu()
            it.setHidden(true, fade)
        }
        edge?.setHidden(true, fade)
        if (fromShade) performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        main.postDelayed({ shoot(retry = true) }, wait)
    }

    private fun shoot(retry: Boolean) {
        if (instance !== this) return
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            mainExecutor,
            object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    val shot = toBitmap(result)
                    capturing = false
                    if (instance !== this@KeeperService || shot == null) {
                        showOverlays()
                        return
                    }
                    val overlay = CropOverlay(this@KeeperService, shot) {
                        crop = null
                        showOverlays()
                    }
                    crop = overlay
                    overlay.show()
                }

                override fun onFailure(errorCode: Int) {
                    // Android allows about three screenshots a second; retry once if we were too quick.
                    if (retry && errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                        main.postDelayed({ shoot(retry = false) }, 400)
                        return
                    }
                    capturing = false
                    showOverlays()
                }
            }
        )
    }

    private fun toBitmap(result: AccessibilityService.ScreenshotResult): Bitmap? {
        val buffer = result.hardwareBuffer
        return try {
            val hw = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
            val copy = hw?.copy(Bitmap.Config.ARGB_8888, false)
            hw?.recycle()
            copy
        } catch (_: Throwable) {
            null
        } finally {
            buffer.close()
        }
    }

    /**
     * A quick screenshot of what is on screen now, for blurring behind a snip's menu. Gives null
     * when Android refuses (for example right after another screenshot).
     */
    fun snapshot(done: (Bitmap?) -> Unit) {
        if (instance !== this || capturing || crop != null) {
            done(null)
            return
        }
        try {
            // The copy out of the screenshot buffer is big: it runs in the background, so a snip
            // being dragged never waits for it.
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                io,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        val b = toBitmap(result)
                        main.post { done(b) }
                    }

                    override fun onFailure(errorCode: Int) {
                        main.post { done(null) }
                    }
                }
            )
        } catch (_: Exception) {
            done(null)
        }
    }

    private fun showOverlays() {
        pins.forEach { it.setHidden(false) }
        edge?.setHidden(false)
    }

    // ---- recent snips ----

    /** One of the triggers (tile, edge handle, icon shortcut): the live activity starts and the tray opens. */
    fun recentSnips(fromShade: Boolean) {
        io.execute { LiveHistory.show(this) }
        openTray(fromShade)
    }

    /** Copies snips from History, all of them as one clip. */
    fun copyHistory(files: List<File>): Boolean = try {
        val uris = files.map { FileProvider.getUriForFile(this, "$packageName.files", it) }
        val clip = ClipData.newUri(contentResolver, "Snipper", uris[0])
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        true
    } catch (_: Exception) {
        false
    }

    fun closeTray() {
        trayComing = false
        tray?.dismiss()
    }

    /**
     * Opens the recent snips under the status bar, or closes them if they are open. Waits for the
     * shade to close first, so the glass shows the app behind it.
     */
    fun openTray(fromShade: Boolean = true) {
        if (instance !== this || !enabled() || capturing || crop != null) return
        // Snips are private: nothing opens over a locked screen.
        if (getSystemService(KeyguardManager::class.java).isDeviceLocked) return
        if (tray != null) {
            closeTray()
            return
        }
        if (trayComing) return
        trayComing = true
        if (fromShade) performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        main.postDelayed({
            snapshot { shot ->
                if (instance !== this) {
                    shot?.recycle()
                    return@snapshot
                }
                io.execute {
                    val snips = loadRecent(this)
                    val small = shot?.let { blurredSmall(it) }
                    shot?.recycle()
                    main.post {
                        if (instance !== this || !trayComing || capturing || crop != null) return@post
                        trayComing = false
                        if (snips.isEmpty()) {
                            LiveHistory.cancel(this)
                            return@post
                        }
                        tray = HistoryTray(this, snips, small) { if (tray === it) tray = null }
                        tray?.show()
                    }
                }
            }
        }, if (fromShade) 400L else 30L)
    }

    // ---- pins ----

    fun canAddPin() = pins.size < MAX_PINS

    /**
     * Adds a pin showing [bmp] with its top-left corner at screen position (x, y), then in the
     * background: saves it, adds it to History, copies it and reads a QR code (per Settings).
     */
    fun addPin(bmp: Bitmap, x: Float, y: Float, scale: Float, baseScale: Float = scale, fromHistory: Boolean = false) {
        if (!Prefs.on(this, Prefs.KEEP_OLD)) pins.toList().forEach { it.close() }
        val state = PinState(
            id = UUID.randomUUID().toString(),
            cx = 0f,
            cy = 0f,
            scale = scale,
            baseScale = baseScale,
            alpha = 1f,
            locked = false
        )
        val pin = Pin(this, bmp, state)
        pins += pin
        pin.attachAt(x, y, animate = true)
        saveStates()

        val history = !fromHistory && Prefs.on(this, Prefs.HISTORY)
        val copy = Prefs.on(this, Prefs.COPY)
        val readQr = Prefs.on(this, Prefs.QR)
        io.execute {
            val saved = store.writeImage(state.id, bmp)
            if (saved && history) {
                History.add(this, store.file(state.id))
                if (Prefs.on(this, Prefs.LIVE_AUTO)) LiveHistory.show(this)
            }
            val text = if (readQr) Qr.read(bmp) else null
            main.post {
                if (instance !== this || pin !in pins) return@post
                if (copy && saved) pin.copyImage(quiet = true)
                if (text != null) onQr(pin, text)
            }
        }
    }

    /** A QR code was found: open it, remove the snip, or offer it in the pin's menu (Settings). */
    private fun onQr(pin: Pin, text: String) {
        pin.qr = text
        val opened = Prefs.on(this, Prefs.QR_OPEN) && Qr.isUrl(text) && Qr.open(this, text)
        if (Prefs.on(this, Prefs.QR_REMOVE)) {
            // Nothing is lost: if the code was not opened, its text is on the clipboard.
            if (!opened) copyText(text)
            pin.close()
        } else {
            pin.pulse()
        }
    }

    fun copyText(text: String) {
        try {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Snipper", text))
        } catch (_: Exception) {
        }
    }

    /** Pins a snip from History again, in the middle of the screen. */
    fun pinFromHistory(file: File) {
        if (!enabled()) return
        io.execute {
            val bmp = try {
                BitmapFactory.decodeFile(file.path)
            } catch (_: Throwable) {
                null
            } ?: return@execute
            main.post {
                if (instance !== this || !canAddPin()) return@post
                val s = screenSize()
                val fit = min(1f, min(0.8f * s.x / bmp.width, 0.6f * s.y / bmp.height))
                val w = bmp.width * fit
                val h = bmp.height * fit
                addPin(bmp, (s.x - w) / 2f, (s.y - h) / 2f, fit, baseScale = 1f, fromHistory = true)
            }
        }
    }

    fun removePin(pin: Pin) {
        if (!pins.remove(pin)) return
        val id = pin.state.id
        io.execute { store.deleteImage(id) }
        // The rest of its stack closes up: the next snip comes to the front, where this one was.
        if (pin.state.stack != null) pin.deck?.removed(pin)
        saveStates()
    }

    /** Window order counter: a window added later is drawn above earlier ones. */
    internal var zCounter = 0L

    fun saveStates() {
        // While switched off the list is empty on purpose: never overwrite the kept snips.
        if (instance === this && enabled()) store.saveStates(pins.map { it.state })
    }

    /** Closes every snip; with [first], that one goes first and the rest follow in a quick cascade. */
    fun closeAll(first: Pin? = null) {
        decks().forEach { it.letGo() }
        val list = pins.toList().sortedBy { if (it === first) 0 else 1 }
        if (first == null || !animOn()) {
            list.forEach { it.close() }
            return
        }
        list.forEachIndexed { i, p -> main.postDelayed({ p.close() }, i * 35L) }
    }

    private fun restorePins() {
        val states = store.loadStates()
        if (states.isEmpty()) {
            io.execute { store.cleanOrphans(emptySet()) }
            return
        }
        io.execute {
            store.cleanOrphans(states.map { it.id }.toSet())
            val loaded = states.mapNotNull { s -> store.readImage(s.id)?.let { s to it } }
            main.post {
                if (instance !== this || !enabled()) return@post
                val new = loaded.filter { (s, _) -> pins.none { it.state.id == s.id } }.map { (s, b) -> Pin(this, b, s) }
                pins += new
                val stacks = new.filter { it.state.stack != null }.groupBy { it.state.stack }
                for (pin in new) {
                    val cards = stacks[pin.state.stack]?.sortedByDescending { it.state.stackAt }
                    if (cards == null || cards.size < 2) {
                        pin.state.stack = null
                        pin.attachFromState()
                    } else if (pin === cards[0]) {
                        // The front one shows the whole stack; the others wait behind it, unseen.
                        cards.drop(1).forEach { it.attachHidden() }
                        pin.attachFromState()
                        Deck(this, cards).restore()
                    }
                }
                saveStates()
            }
        }
    }

    companion object {
        const val MAX_PINS = 20

        @Volatile
        var instance: KeeperService? = null
            private set
    }
}
