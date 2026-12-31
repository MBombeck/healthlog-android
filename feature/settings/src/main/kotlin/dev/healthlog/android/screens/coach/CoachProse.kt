package dev.healthlog.android.screens.coach

import dev.healthlog.android.designsystem.HLInsightProse

/**
 * An answer of the coach in its words and its tables. What counts as a table
 * is what the web app takes for one: a head, the line of dashes below it, and
 * the rows that follow. Anything else stays the text it is.
 */
sealed interface CoachProse {
    data class Words(val text: String) : CoachProse

    data class Table(val header: List<String>, val alignments: List<Alignment>, val rows: List<List<String>>) : CoachProse {
        enum class Alignment { leading, center, trailing }

        /** Every value behind the name of its column, one sentence a row. */
        internal val spoken: String
            get() = rows.map { row -> row.withIndex().filter { it.value.isNotEmpty() }.joinToString(", ") { (column, cell) -> if (header[column].isEmpty()) cell else "${header[column]}: $cell" } }
                .ifEmpty { listOf(header.filter { it.isNotEmpty() }.joinToString(", ")) }
                .filter { it.isNotEmpty() }
                .joinToString("\n") { if (it.last() in ".!?…。！？") it else "$it." }
    }

    companion object {
        private const val maxColumns = 20
        private const val maxRows = 100
        private const val maxCells = 1000
        private val dashes = Regex(":?-+:?")

        /** @param isArriving the last line is still being written: a row that has begun waits until it is whole */
        fun parts(text: String, isArriving: Boolean = false): List<CoachProse> {
            val lines = text.split("\n")
            val parts = mutableListOf<CoachProse>()
            val words = mutableListOf<String>()
            fun closeWords() {
                val said = words.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
                if (said.isNotEmpty()) parts += Words(said.joinToString("\n"))
                words.clear()
            }
            var index = 0
            while (index < lines.size) {
                val head = if (isArriving && index + 2 >= lines.size) null else head(lines, index)
                if (head == null) {
                    words += lines[index++]
                    continue
                }
                var next = index + 2
                val rows = mutableListOf<List<String>>()
                while (next < lines.size) {
                    if (isArriving && next == lines.lastIndex) {
                        if (lines[next].trimStart().startsWith("|")) next++
                        break
                    }
                    rows += fitted(cells(lines[next]) ?: break, head.header.size)
                    next++
                }
                if (rows.size > maxRows || (rows.size + 1) * head.header.size > maxCells) {
                    words += lines.subList(index, next)
                } else {
                    closeWords()
                    parts += head.copy(rows = rows)
                }
                index = next
            }
            closeWords()
            return parts
        }

        /** As a voice reads it: no asterisks and no bars. */
        fun spoken(text: String): String = parts(text).joinToString("\n") { part ->
            HLInsightProse.attributed(
                when (part) {
                    is Words -> part.text
                    is Table -> part.spoken
                },
            ).text
        }

        private fun head(lines: List<String>, index: Int): Table? {
            val header = cells(lines[index])?.takeIf { it.isNotEmpty() } ?: return null
            val below = lines.getOrNull(index + 1)?.let(::cells) ?: return null
            if (below.size != header.size || !below.all(dashes::matches)) return null
            val alignments = below.map {
                when {
                    !it.endsWith(":") -> Table.Alignment.leading
                    it.startsWith(":") -> Table.Alignment.center
                    else -> Table.Alignment.trailing
                }
            }
            return Table(header, alignments, rows = emptyList())
        }

        /** Null for a line that is no row. A bar behind a backslash belongs to the words of its cell. */
        private fun cells(line: String): List<String>? {
            val cells = mutableListOf<String>()
            val cell = StringBuilder()
            var at = 0
            while (at < line.length) {
                val character = line[at]
                if (character == '\\' && line.getOrNull(at + 1) in listOf('|', '\\')) {
                    cell.append(line[++at])
                } else if (character == '|') {
                    cells += cell.trim().toString()
                    cell.clear()
                } else {
                    cell.append(character)
                }
                at++
            }
            if (cells.isEmpty()) return null
            cells += cell.trim().toString()
            if (line.trimStart().startsWith("|")) cells.removeAt(0)
            if (line.trimEnd().endsWith("|") && cells.lastOrNull() == "") cells.removeAt(cells.lastIndex)
            return cells.takeIf { it.size <= maxColumns }
        }

        /** As many cells as the head has. What a row holds beyond that joins its last one, so nothing is lost. */
        private fun fitted(cells: List<String>, columns: Int): List<String> =
            if (cells.size <= columns) {
                cells + List(columns - cells.size) { "" }
            } else {
                cells.take(columns - 1) + cells.drop(columns - 1).filter { it.isNotEmpty() }.joinToString(", ")
            }
    }
}
