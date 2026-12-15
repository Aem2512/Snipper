package keeper.aem

import android.content.Context

/** Snipper's own release notes (CHANGELOG.md, copied into the app by the build), newest first. */
object Changelog {
    class Entry(val version: String, val notes: String)

    fun load(c: Context): List<Entry> = try {
        val text = c.assets.open("CHANGELOG.md").bufferedReader().use { it.readText() }
        val out = mutableListOf<Entry>()
        var ver: String? = null
        val lines = mutableListOf<String>()
        fun flush() {
            val v = ver ?: return
            out += Entry(v, lines.joinToString("\n") { tidy(it) }.trim())
        }
        for (raw in text.lines()) {
            val line = raw.trimEnd()
            if (line.startsWith("## ")) {
                flush()
                ver = line.removePrefix("## ").trim()
                lines.clear()
            } else if (ver != null && line.isNotBlank()) {
                lines += line
            }
        }
        flush()
        out
    } catch (_: Exception) {
        emptyList()
    }

    /** "- text" becomes "• text"; markdown arrows and backticks are kept as plain text. */
    private fun tidy(line: String): String {
        val t = line.trim()
        return if (t.startsWith("- ")) "• " + t.removePrefix("- ").replace("`", "") else t.replace("`", "")
    }

    /** GitHub's release body for the latest version, in the same plain style. */
    fun tidyBody(body: String): String = body.lines().filter { it.isNotBlank() }.joinToString("\n") { tidy(it) }.trim()
}
