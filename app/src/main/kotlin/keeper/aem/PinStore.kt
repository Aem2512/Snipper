package keeper.aem

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * One pinned snip. cx and cy are the pin centre as fractions of the screen size, so pins
 * keep their place after a rotation. scale is screen pixels per image pixel; baseScale is
 * the size it was snipped at (double-tap goes back to it).
 */
data class PinState(
    val id: String,
    var cx: Float,
    var cy: Float,
    var scale: Float,
    val baseScale: Float,
    var alpha: Float,
    var locked: Boolean,
    /** The stack this snip is in (null: on its own), and its place: the highest [stackAt] is on top. */
    var stack: String? = null,
    var stackAt: Long = 0L,
    /** The angle (degrees) it lies at behind a stack's top; picked once, when it first joins a stack. */
    var tilt: Float = 0f,
)

/** Pin images live in files/pins/<id>.png; the pin list lives in shared preferences. */
class PinStore(context: Context) {
    private val dir = File(context.filesDir, "pins").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("pins", Context.MODE_PRIVATE)

    fun file(id: String) = File(dir, "$id.png")

    /** Call from a background thread. */
    fun writeImage(id: String, bmp: Bitmap): Boolean {
        val tmp = File(dir, "$id.tmp")
        return try {
            FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            tmp.renameTo(file(id))
        } catch (_: Exception) {
            tmp.delete()
            false
        }
    }

    /** Call from a background thread. */
    fun readImage(id: String): Bitmap? = try {
        BitmapFactory.decodeFile(file(id).path)
    } catch (_: Throwable) {
        null
    }

    fun deleteImage(id: String) {
        file(id).delete()
    }

    /** Deletes image files that no saved pin uses. Call from a background thread. */
    fun cleanOrphans(keep: Set<String>) {
        dir.listFiles()?.forEach { f ->
            if (f.extension != "png" || f.nameWithoutExtension !in keep) f.delete()
        }
    }

    fun saveStates(list: List<PinState>) {
        val arr = JSONArray()
        for (s in list) {
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("cx", s.cx.toDouble())
                    .put("cy", s.cy.toDouble())
                    .put("scale", s.scale.toDouble())
                    .put("base", s.baseScale.toDouble())
                    .put("alpha", s.alpha.toDouble())
                    .put("locked", s.locked)
                    .put("stack", s.stack ?: "")
                    .put("stackAt", s.stackAt)
                    .put("tilt", s.tilt.toDouble())
            )
        }
        prefs.edit().putString("list", arr.toString()).apply()
    }

    fun loadStates(): List<PinState> = try {
        val arr = JSONArray(prefs.getString("list", "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            PinState(
                id = o.getString("id"),
                cx = o.getDouble("cx").toFloat(),
                cy = o.getDouble("cy").toFloat(),
                scale = o.getDouble("scale").toFloat(),
                baseScale = o.getDouble("base").toFloat(),
                alpha = o.getDouble("alpha").toFloat(),
                locked = o.getBoolean("locked"),
                stack = o.optString("stack", "").ifEmpty { null },
                stackAt = o.optLong("stackAt", 0L),
                tilt = o.optDouble("tilt", 0.0).toFloat(),
            )
        }
    } catch (_: Exception) {
        emptyList()
    }

    /** Removes every pin while the service is off. */
    fun clear() {
        prefs.edit().remove("list").apply()
        dir.listFiles()?.forEach { it.delete() }
    }
}
