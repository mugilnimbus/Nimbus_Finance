package com.nimbus.finance.domain

import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency

/**
 * A currency plus the number of decimal digits used by its stored minor unit.
 *
 * Persisting the exponent beside the ISO code keeps historical values
 * unambiguous even if a currency definition changes. No conversion is implied
 * by sharing a book or appearing in the same query result.
 */
@Serializable
data class CurrencyUnit(
    val code: String,
    val minorUnitDigits: Int
) {
    init {
        require(code.length == 3 && code.all { it in 'A'..'Z' }) {
            "currency code must be three uppercase ISO-4217 letters"
        }
        require(minorUnitDigits in 0..9) { "minor-unit digits must be between 0 and 9" }
    }

    companion object {
        /**
         * Android's ICU-backed Currency.getInstance accepts any well-formed
         * three-letter code, so membership in the platform's known currencies
         * is the ISO-4217 check on both Android and the JVM.
         */
        private val knownCodes: Set<String> by lazy {
            Currency.getAvailableCurrencies().mapTo(HashSet()) { it.currencyCode }
        }

        fun iso(code: String): CurrencyUnit {
            val normalized = code.trim().uppercase()
            require(normalized in knownCodes) { "unknown ISO-4217 currency: $normalized" }
            val currency = runCatching { Currency.getInstance(normalized) }
                .getOrElse { throw IllegalArgumentException("unknown ISO-4217 currency: $normalized", it) }
            val digits = currency.defaultFractionDigits
            require(digits >= 0) { "$normalized does not define an ordinary minor unit" }
            return CurrencyUnit(normalized, digits)
        }

        /**
         * The unit the ledger stores: a real ISO-4217 code with amounts kept in
         * hundredths, whatever the currency's own minor unit. Entry, display,
         * CSV, reminders and invoices all use this scale.
         */
        fun ledger(code: String): CurrencyUnit = CurrencyUnit(iso(code).code, LEDGER_MINOR_UNIT_DIGITS)
    }
}

/** Every stored ledger amount is in hundredths of the profile currency. */
const val LEDGER_MINOR_UNIT_DIGITS = 2

/** Returns the normalized ISO-4217 code, or null when it is not an ordinary currency. */
fun ledgerCurrencyCodeOrNull(raw: String): String? =
    runCatching { CurrencyUnit.ledger(raw).code }.getOrNull()

/** Exact signed money. Floating-point values are never accepted. */
@Serializable
data class Money(
    val minor: Long,
    val currency: CurrencyUnit
) : Comparable<Money> {
    operator fun plus(other: Money): Money {
        requireSameCurrency(other)
        return copy(minor = Math.addExact(minor, other.minor))
    }

    operator fun minus(other: Money): Money {
        requireSameCurrency(other)
        return copy(minor = Math.subtractExact(minor, other.minor))
    }

    operator fun unaryMinus(): Money = copy(minor = Math.negateExact(minor))

    fun absolute(): Money = if (minor >= 0L) this else -this

    override fun compareTo(other: Money): Int {
        requireSameCurrency(other)
        return minor.compareTo(other.minor)
    }

    fun toMajorString(): String = BigDecimal.valueOf(minor, currency.minorUnitDigits).toPlainString()

    private fun requireSameCurrency(other: Money) {
        require(currency == other.currency) {
            "money arithmetic requires the same currency and minor-unit definition"
        }
    }

    companion object {
        fun zero(currency: CurrencyUnit) = Money(0L, currency)

        /** Parses a decimal amount exactly; excess precision is rejected. */
        fun fromMajor(value: String, currency: CurrencyUnit): Money {
            val minor = value.trim().toBigDecimal()
                .movePointRight(currency.minorUnitDigits)
                .setScale(0, RoundingMode.UNNECESSARY)
                .longValueExact()
            return Money(minor, currency)
        }
    }
}

/**
 * Exact totals that may contain several currencies. Currency buckets are never
 * silently converted or netted against one another.
 */
@Serializable
data class MoneyBag(private val values: List<Money> = emptyList()) {
    init {
        require(values.map { it.currency }.distinct().size == values.size) { "a money bag has one total per currency" }
        require(values.none { it.minor == 0L }) { "zero currency buckets must be omitted" }
    }

    fun amount(currency: CurrencyUnit): Money = values.firstOrNull { it.currency == currency }
        ?: Money.zero(currency)

    fun currencies(): Set<CurrencyUnit> = values.mapTo(linkedSetOf()) { it.currency }

    fun amounts(): List<Money> = values.sortedBy { it.currency.code }

    fun plus(value: Money): MoneyBag {
        val total = Math.addExact(amount(value.currency).minor, value.minor)
        val next = values.filterNot { it.currency == value.currency }.toMutableList()
        if (total != 0L) next += Money(total, value.currency)
        return MoneyBag(next)
    }

    operator fun plus(other: MoneyBag): MoneyBag = other.amounts().fold(this, MoneyBag::plus)

    operator fun minus(other: MoneyBag): MoneyBag = other.amounts().fold(this) { result, amount -> result.plus(-amount) }

    fun isZero(): Boolean = values.isEmpty()

    companion object {
        fun of(values: Iterable<Money>): MoneyBag = values.fold(MoneyBag(), MoneyBag::plus)
    }
}
