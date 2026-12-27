package keeper.aem

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick Settings tile: closes the shade and starts a snip. Opens setup if the service is off. */
class CaptureTile : ServiceTile() {
    // Wait for the shade to finish closing so it is not in the screenshot.
    override fun run(service: KeeperService) = service.capture(delayMs = 550, fromShade = true)
}

/** Quick Settings tile: the recent snips, as a live activity with its tray open. */
class HistoryTile : ServiceTile() {
    override fun run(service: KeeperService) {
        if (isLocked) unlockAndRun { service.recentSnips(fromShade = true) } else service.recentSnips(fromShade = true)
    }
}

abstract class ServiceTile : TileService() {
    protected abstract fun run(service: KeeperService)

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val service = KeeperService.instance
        if (service != null && service.enabled()) {
            run(service)
            return
        }
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
