package nz.eloque.quits.domain

import kotlin.math.abs

/** An exact decimal number, [unscaled] times 10^-[scale]. Equality ignores trailing zeros. */
class Decimal private constructor(
    val unscaled: Long,
    val scale: Int,
) : Comparable<Decimal> {
    val signum: Int get() = unscaled.compareTo(0L)

    operator fun unaryMinus(): Decimal = Decimal(-unscaled, scale)

    operator fun plus(other: Decimal): Decimal {
        val s = maxOf(scale, other.scale)
        return of(rescaled(s) + other.rescaled(s), s)
    }

    /** Whole [digits]-place units, rounding half away from zero. */
    fun toMinorUnits(digits: Int): Long =
        if (scale <= digits) {
            times10(unscaled, digits - scale)
        } else {
            val divisor = pow10(scale - digits)
            val quotient = unscaled / divisor
            if (abs(unscaled % divisor) * 2 >= divisor) quotient + signum else quotient
        }

    fun fitsIn(digits: Int): Boolean = scale <= digits

    /** This number times 10^[s], for [s] at least [scale]. */
    fun rescaled(s: Int): Long = times10(unscaled, s - scale)

    /** This number times 10^[n]. */
    fun movePointRight(n: Int): Decimal = if (n <= scale) of(unscaled, scale - n) else of(times10(unscaled, n - scale), 0)

    override fun compareTo(other: Decimal): Int {
        val s = maxOf(scale, other.scale)
        return rescaled(s).compareTo(other.rescaled(s))
    }

    override fun equals(other: Any?): Boolean = other is Decimal && unscaled == other.unscaled && scale == other.scale

    override fun hashCode(): Int = 31 * unscaled.hashCode() + scale

    fun toDouble(): Double = toString().toDouble()

    override fun toString(): String {
        if (scale == 0) return unscaled.toString()
        val digits = abs(unscaled).toString().padStart(scale + 1, '0')
        val sign = if (unscaled < 0) "-" else ""
        return "$sign${digits.dropLast(scale)}.${digits.takeLast(scale)}"
    }

    companion object {
        private const val MAX_DIGITS = 18
        private const val MAX_SCALE = 9

        val ZERO = Decimal(0, 0)

        fun of(value: Long): Decimal = Decimal(value, 0)

        /** [unscaled] times 10^-[scale], normalized so equal numbers are equal. */
        fun of(
            unscaled: Long,
            scale: Int,
        ): Decimal {
            require(scale >= 0) { "negative scale" }
            var u = unscaled
            var s = scale
            while (s > 0 && u % 10 == 0L) {
                u /= 10
                s--
            }
            return Decimal(u, s)
        }

        /** Parses a plain decimal like "-12.50" with a '.' separator, or returns null. */
        fun parse(text: String): Decimal? {
            val t = text.trim()
            val negative = t.startsWith('-')
            val body = t.removePrefix("-").removePrefix("+")
            val whole = body.substringBefore('.')
            val rawFraction = body.substringAfter('.', "")
            if (whole.isEmpty() && rawFraction.isEmpty()) return null
            if (!whole.all { it.isDigit() } || !rawFraction.all { it.isDigit() }) return null
            val fraction = rawFraction.trimEnd('0')
            val digits = (whole + fraction).trimStart('0')
            if (digits.length > MAX_DIGITS || fraction.length > MAX_SCALE) return null
            val unscaled = digits.ifEmpty { "0" }.toLong()
            return of(if (negative) -unscaled else unscaled, fraction.length)
        }
    }
}

/** This amount in [currency], rounding half away from zero to its minor units. */
fun Decimal.toMoney(currency: Currency): Money = Money(toMinorUnits(currency.decimalDigits), currency)

/** [value] times 10^[n]. Throws [IllegalArgumentException] when that does not fit a [Long]. */
private fun times10(
    value: Long,
    n: Int,
): Long {
    require(n <= 18) { "number too large" }
    val factor = pow10(n)
    require(value == 0L || abs(value) <= Long.MAX_VALUE / factor) { "number too large" }
    return value * factor
}
