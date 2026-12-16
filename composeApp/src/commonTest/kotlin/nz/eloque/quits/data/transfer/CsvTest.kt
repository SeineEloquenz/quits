package nz.eloque.quits.data.transfer

import nz.eloque.quits.application.transfer.Decimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CsvTest {
    private fun cells(text: String) = Csv.read(text).map { it.cells }

    @Test
    fun reads_quoted_cells_and_line_endings() {
        val rows = Csv.read("a,\"b,c\",\"say \"\"hi\"\"\"\r\n1,\"two\nlines\",3\n\n4,,\n")

        assertEquals(
            listOf(listOf("a", "b,c", "say \"hi\""), listOf("1", "two\nlines", "3"), emptyList(), listOf("4", "", "")),
            rows.map { it.cells },
        )
        assertEquals(listOf(1, 2, 4, 5), rows.map { it.line })
    }

    @Test
    fun picks_the_separator_the_header_uses() {
        assertEquals(listOf(listOf("a", "b,5"), listOf("1", "2,5")), cells("a;b,5\n1;2,5"))
        assertEquals(listOf(listOf("a", "b")), cells("a\tb"))
        assertEquals(listOf(listOf("a", "b")), cells("a|b"))
        assertEquals(listOf(listOf("only")), cells("only"))
    }

    @Test
    fun strips_a_byte_order_mark() {
        assertEquals(listOf(listOf("Date", "Title")), cells("﻿Date,Title"))
    }

    @Test
    fun keeps_the_last_row_without_a_newline() {
        assertEquals(listOf(listOf("a"), listOf("")), cells("a\n\"\""))
    }

    @Test
    fun parses_amounts_with_either_decimal_mark() {
        assertEquals(Decimal.parse("1234.5"), parseAmount("1,234.50"))
        assertEquals(Decimal.parse("1234.5"), parseAmount("1.234,50"))
        assertEquals(Decimal.parse("12.5"), parseAmount("12,5"))
        assertEquals(Decimal.parse("-3"), parseAmount(" -3 "))
        assertEquals(Decimal.parse("1234.5"), parseAmount("1'234.50"))
        assertEquals(Decimal.ZERO, parseAmount(""))
        assertNull(parseAmount("abc"))
    }

    @Test
    fun parses_java_exponent_amounts() {
        assertEquals(Decimal.parse("12345678.9"), parseAmount("1.23456789E7"))
        assertEquals(Decimal.parse("0.0005"), parseAmount("5.0E-4"))
        assertNull(parseAmount("1.0E30"))
    }
}
