package keeper.aem

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** Backs up and imports every Snipper setting as a small JSON file you pick (snips and History are not included). */
object Backup {
    private const val LISTED = "snipInAppList"

    fun write(c: Context, uri: Uri): Boolean = try {
        val prefs = JSONObject()
        for ((k, v) in Prefs.sp(c).all) {
            if (k in Prefs.NOT_SETTINGS) continue
            val o = JSONObject()
            when (v) {
                is Boolean -> o.put("b", v)
                is Int -> o.put("i", v)
                is Float -> o.put("f", v.toDouble())
                is String -> o.put("s", v)
                else -> continue
            }
            prefs.put(k, o)
        }
        prefs.put(LISTED, JSONObject().put("b", SnipActivity.listed(c)))
        val root = JSONObject().put("app", "snipper").put("version", 1).put("prefs", prefs)
        c.contentResolver.openOutputStream(uri, "wt")?.use { it.write(root.toString(2).toByteArray()) } != null
    } catch (_: Throwable) {
        false
    }

    fun read(c: Context, uri: Uri): Boolean = try {
        val buf = ByteArrayOutputStream()
        val ok = c.contentResolver.openInputStream(uri)?.use { input ->
            val b = ByteArray(8192)
            while (true) {
                val n = input.read(b)
                if (n <= 0) break
                buf.write(b, 0, n)
                if (buf.size() > 256 * 1024) return false
            }
            true
        } ?: false
        if (!ok) return false
        val root = JSONObject(buf.toString("UTF-8"))
        if (root.optString("app") !in setOf("snipper", "trace", "keeper")) return false
        val prefs = root.getJSONObject("prefs")
        val e = Prefs.sp(c).edit()
        for (k in prefs.keys()) {
            val o = prefs.getJSONObject(k)
            if (k == LISTED) {
                SnipActivity.listed(c, o.optBoolean("b", true))
                continue
            }
            if (k in Prefs.NOT_SETTINGS) continue
            when {
                o.has("b") -> e.putBoolean(k, o.getBoolean("b"))
                o.has("i") -> e.putInt(k, o.getInt("i"))
                o.has("f") -> e.putFloat(k, o.getDouble("f").toFloat())
                o.has("s") -> e.putString(k, o.getString("s"))
            }
        }
        e.apply()
        true
    } catch (_: Throwable) {
        false
    }
}
