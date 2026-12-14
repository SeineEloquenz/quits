package nz.eloque.quits.application.transfer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DecimalTest {
    private fun d(text: String) = Decimal.parse(text)!!

    @Test
    fun parses_plain_decimals() {
        assertEquals(Decimal.of(1250, 2), d("12.50"))
        assertEquals(Decimal.of(-5, 1), d("-0.5"))
        assertEquals(Decimal.of(5, 1), d(".5"))
        assertEquals(Decimal.of(7), d("+7."))
        assertEquals(Decimal.ZERO, d("0.000"))
        assertEquals("12.5", d(" 12.50 ").toString())
        assertEquals("-0.05", d("-0.05").toString())
    }

    @Test
    fun rejects_what_is_not_a_plain_decimal() {
        listOf("", "-", ".", "1,5", "1.2.3", "1e3", "abc", "1234567890123456789", "0.0000000001").forEach {
            assertNull(Decimal.parse(it), it)
        }
    }

    @Test
    fun equality_ignores_trailing_zeros() {
        assertEquals(d("1.50"), d("1.5"))
        assertEquals(d("1.50").hashCode(), d("1.5").hashCode())
        assertEquals(0, d("2").compareTo(d("2.000")))
        assertTrue(d("-1") < d("0.1"))
    }

    @Test
    fun adds_and_negates() {
        assertEquals(d("3.75"), d("1.25") + d("2.5"))
        assertEquals(d("-1.25"), -d("1.25"))
        assertEquals(Decimal.ZERO, d("1.1") + d("-1.1"))
    }

    @Test
    fun converts_to_minor_units_rounding_half_away_from_zero() {
        assertEquals(1250L, d("12.5").toMinorUnits(2))
        assertEquals(13L, d("12.5").toMinorUnits(0))
        assertEquals(-13L, d("-12.5").toMinorUnits(0))
        assertEquals(12L, d("12.49").toMinorUnits(0))
        assertEquals(1235L, d("1.2345").toMinorUnits(3))
        assertTrue(d("1.23").fitsIn(2))
        assertFalse(d("1.234").fitsIn(2))
    }
}
