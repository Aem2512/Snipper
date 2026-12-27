package keeper.aem

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle

/**
 * Invisible entry that starts a snip and closes. It is the app icon's "Snip" shortcut, and (when
 * "Snip in App List" is on) its own app, so any "open an app" feature can start a snip: Samsung's
 * side key, Pixel's Quick Tap, Good Lock, Tasker...
 */
class SnipActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val service = KeeperService.instance
        if (service != null && service.enabled()) {
            if (intent?.action == RECENT) service.recentSnips(fromShade = false)
            else service.capture(delayMs = 300, fromShade = false)
        } else {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    companion object {
        /** The icon's Recent Snips shortcut. */
        private const val RECENT = "keeper.aem.RECENT"

        private fun alias(c: Context) = ComponentName(c, "keeper.aem.SnipLauncher")

        /** Is "Snip" shown in the app list? (On unless turned off: the manifest default.) */
        fun listed(c: Context): Boolean =
            c.packageManager.getComponentEnabledSetting(alias(c)) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED

        /** Back to the default (shown), for Reset App Settings. */
        fun resetListed(c: Context) {
            c.packageManager.setComponentEnabledSetting(
                alias(c), PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP
            )
        }

        fun listed(c: Context, on: Boolean) {
            c.packageManager.setComponentEnabledSetting(
                alias(c),
                if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }
}
