package nz.eloque.quits.data.transfer

import kotlinx.datetime.LocalDate
import nz.eloque.quits.domain.Decimal

/** A header row and the rows below it, read by column name, ignoring case and surrounding spaces. */
internal class CsvTable(
    header: List<String>,
    val rows: List<CsvRow>,
) {
    private val columns = header.withIndex().associate { it.value.trim().lowercase() to it.index }

    fun has(name: String) = name.lowercase() in columns

    fun cell(
        row: CsvRow,
        name: String,
    ): String = columns[name.lowercase()]?.let { row.cells.getOrNull(it) }?.trim().orEmpty()
}

/** A CSV row and its 1-based line number in the file. A blank line is a row without cells. */
internal data class CsvRow(
    val line: Int,
    val cells: List<String>,
)

/** Reads RFC 4180 CSV with a separator of comma, semicolon, tab or pipe, whichever the first line uses most. */
internal object Csv {
    private val separators = listOf(',', ';', '\t', '|')

    fun nonBlank(rows: List<CsvRow>): List<CsvRow> = rows.filter { row -> row.cells.any { it.isNotBlank() } }

    fun read(text: String): List<CsvRow> {
        val body = text.removePrefix("\uFEFF")
        return parse(body, separator(body))
    }

    private fun separator(text: String): Char {
        val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() } ?: return ','
        var quoted = false
        val counts = mutableMapOf<Char, Int>()
        firstLine.forEach { c ->
            if (c == '"') quoted = !quoted
            if (!quoted && c in separators) counts[c] = (counts[c] ?: 0) + 1
        }
        return counts.maxByOrNull { it.value }?.key ?: ','
    }

    private fun parse(
        text: String,
        separator: Char,
    ): List<CsvRow> {
        val rows = mutableListOf<CsvRow>()
        val cells = mutableListOf<String>()
        val cell = StringBuilder()
        var line = 1
        var rowLine = 1
        var quoted = false
        var touched = false
        var i = 0

        fun endRow() {
            if (touched || cells.isNotEmpty()) cells += cell.toString()
            rows += CsvRow(rowLine, cells.toList())
            cells.clear()
            cell.clear()
            touched = false
        }

        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> {
                    cell.append('"')
                    i++
                }
                c == '"' && (quoted || cell.isEmpty()) -> {
                    quoted = !quoted
                    touched = true
                }
                quoted -> {
                    if (c == '\n') line++
                    cell.append(c)
                }
                c == separator -> {
                    cells += cell.toString()
                    cell.clear()
                    touched = true
                }
                c == '\r' || c == '\n' -> {
                    if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                    endRow()
                    line++
                    rowLine = line
                }
                else -> {
                    cell.append(c)
                    touched = true
                }
            }
            i++
        }
        if (touched || cells.isNotEmpty()) endRow()
        return rows
    }
}

/**
 * Parses an amount as spreadsheets write it, accepting either '.' or ',' as the decimal mark and the other
 * as a thousands separator. A lone ',' or '.' is the decimal mark. Blank means zero. Java's exponent form like 1.2E7 is read too.
 */
internal fun parseAmount(text: String): Decimal? {
    val t = text.filterNot { it.isWhitespace() || it == '\'' || it == '\u00A0' || it == '\u202F' }
    if (t.isEmpty()) return Decimal.ZERO
    exponentNotation.matchEntire(t)?.let { match ->
        val mantissa = Decimal.parse(match.groupValues[1]) ?: return null
        return runCatching { mantissa.movePointRight(match.groupValues[2].toInt()) }.getOrNull()
    }
    val decimalMark = if (t.lastIndexOf(',') > t.lastIndexOf('.')) ',' else '.'
    val thousands = if (decimalMark == ',') '.' else ','
    return Decimal.parse(t.replace(thousands.toString(), "").replace(decimalMark, '.'))
}

/** Java writes doubles from 10 million up and below 0.001 like 1.23456789E7. */
private val exponentNotation = Regex("""([+-]?\d+(?:\.\d+)?)[eE]([+-]?\d{1,2})""")

private val separatedDate = Regex("""(\d{4})[-/](\d{1,2})[-/](\d{1,2}).*""")
private val compactDate = Regex("""(\d{4})(\d{2})(\d{2})""")

/** Parses a year-first date like 2023-07-22, 2023/07/22 or 20230722, ignoring any time after it. */
internal fun parseDate(text: String): LocalDate {
    val match = separatedDate.matchEntire(text) ?: compactDate.matchEntire(text) ?: throw IllegalArgumentException("bad date \"$text\"")
    val (year, month, day) = match.destructured
    return LocalDate(year.toInt(), month.toInt(), day.toInt())
}
