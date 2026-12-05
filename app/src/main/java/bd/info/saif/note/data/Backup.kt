package bd.info.saif.note.data

/**
 * Backup export/import (v5) — one plain-text file for all saved texts, so
 * the user can keep a copy outside the app and bring texts back. Pure
 * Kotlin, no Android dependencies: the file is human-readable and the
 * format round-trips through [export] / [parse].
 *
 * Format:
 *   SaifNote backup — N texts
 *   ========================================
 *
 *   ===== <first line of the text> =====
 *   <body, as-is>
 *   (checklists: one "- [x] done" / "- [ ] todo" line per item)
 *
 *   ===== <next text> =====
 *   ...
 *
 * [parse] splits on the "===== ... =====" separator lines. A file without
 * any separator is imported as a single text titled with the file name.
 * Entries with an empty body are skipped.
 */
object NoteBackup {
    private const val HEADER_PREFIX = "SaifNote backup — "
    private const val SEPARATOR_PREFIX = "===== "
    private const val SEPARATOR_SUFFIX = " ====="
    private const val RULE = "========================================"

    fun export(notes: List<NoteWithItems>): String {
        val out = StringBuilder()
        out.append(HEADER_PREFIX).append(notes.size).append(" texts\n")
        out.append(RULE).append('\n')
        for (entry in notes) {
            val note = entry.note
            val title = (note.title.ifBlank { note.bodyText })
                .lineSequence().firstOrNull()?.trim().orEmpty()
                .ifBlank { "Untitled" }
            out.append("\n").append(SEPARATOR_PREFIX).append(title)
                .append(SEPARATOR_SUFFIX).append('\n')
            if (note.type == "checklist") {
                for (item in entry.items) {
                    out.append(if (item.done) "- [x] " else "- [ ] ")
                        .append(item.text).append('\n')
                }
            } else {
                out.append(note.bodyText)
                if (!note.bodyText.endsWith('\n')) out.append('\n')
            }
        }
        return out.toString()
    }

    /** Returns (title, body) pairs, in file order. */
    fun parse(content: String, defaultTitle: String): List<Pair<String, String>> {
        val lines = content.lines()
        var firstSeparator = -1
        for (i in lines.indices) {
            if (isSeparator(lines[i])) {
                firstSeparator = i
                break
            }
        }
        if (firstSeparator < 0) {
            val body = content.trim()
            return if (body.isEmpty()) emptyList()
            else listOf(defaultTitle to body)
        }
        val result = mutableListOf<Pair<String, String>>()
        var title = ""
        val body = StringBuilder()
        fun flush() {
            val text = body.toString().trim()
            if (text.isNotEmpty()) result.add(title to text)
            body.clear()
        }
        for (i in firstSeparator until lines.size) {
            val line = lines[i]
            if (isSeparator(line)) {
                flush()
                title = line.removePrefix(SEPARATOR_PREFIX)
                    .removeSuffix(SEPARATOR_SUFFIX).trim()
                    .ifBlank { "Untitled" }
            } else {
                body.append(line).append('\n')
            }
        }
        flush()
        return result
    }

    private fun isSeparator(line: String): Boolean =
        line.startsWith(SEPARATOR_PREFIX) && line.endsWith(SEPARATOR_SUFFIX) &&
            line.length > SEPARATOR_PREFIX.length + SEPARATOR_SUFFIX.length
}
