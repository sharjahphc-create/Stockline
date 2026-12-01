package com.example.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

data class CurrencyOption(
    val code: String,
    val symbol: String,
    val name: String,
    val defaultCountry: String,
    val defaultTaxName: String,
    val defaultTaxRateBps: Int,
    val defaultTimeZone: String
)

enum class TaxCategory(val label: String) {
    STANDARD("Standard Rate"),
    ZERO_RATED("Zero-Rated (0%)"),
    EXEMPT("Tax Exempt"),
    CUSTOM("Custom Rate");

    companion object {
        fun fromRaw(raw: String?): TaxCategory =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: STANDARD
    }
}

data class LineCalculation(
    val grossMinor: Long,
    val discountMinor: Long,
    val netBeforeTaxMinor: Long,
    val taxMinor: Long,
    val lineTotalMinor: Long,
    val appliedTaxCategory: String = TaxCategory.STANDARD.name,
    val appliedTaxRateBps: Int = 0
)

data class InvoiceTotals(
    val subtotalMinor: Long,
    val discountMinor: Long,
    val taxMinor: Long,
    val totalMinor: Long
)

/**
 * Exact decimal financial arithmetic engine using BigDecimal and minor units (100 minor = 1.00 major).
 * Never uses binary floating-point (Float/Double) for monetary math.
 */
object MoneyMath {
    private val HUNDRED = BigDecimal(100)
    private val TEN_THOUSAND = BigDecimal(10000)

    val supportedCurrencies: List<CurrencyOption> = listOf(
        CurrencyOption("AED", "AED ", "UAE Dirham", "United Arab Emirates", "VAT", 500, "Asia/Dubai"),
        CurrencyOption("SAR", "SAR ", "Saudi Riyal", "Saudi Arabia", "VAT", 1500, "Asia/Riyadh"),
        CurrencyOption("USD", "$", "US Dollar", "United States", "Sales Tax", 800, "America/New_York"),
        CurrencyOption("EUR", "€", "Euro", "European Union", "VAT", 2000, "Europe/Berlin"),
        CurrencyOption("GBP", "£", "British Pound", "United Kingdom", "VAT", 2000, "Europe/London"),
        CurrencyOption("PHP", "₱", "Philippine Peso", "Philippines", "VAT", 1200, "Asia/Manila"),
        CurrencyOption("SGD", "S$", "Singapore Dollar", "Singapore", "GST", 900, "Asia/Singapore"),
        CurrencyOption("MYR", "RM", "Malaysian Ringgit", "Malaysia", "SST", 800, "Asia/Kuala_Lumpur"),
        CurrencyOption("INR", "₹", "Indian Rupee", "India", "GST", 1800, "Asia/Kolkata"),
        CurrencyOption("AUD", "A$", "Australian Dollar", "Australia", "GST", 1000, "Australia/Sydney"),
        CurrencyOption("CAD", "C$", "Canadian Dollar", "Canada", "GST/HST", 500, "America/Toronto"),
        CurrencyOption("NGN", "₦", "Nigerian Naira", "Nigeria", "VAT", 750, "Africa/Lagos"),
        CurrencyOption("KES", "KSh ", "Kenyan Shilling", "Kenya", "VAT", 1600, "Africa/Nairobi"),
        CurrencyOption("ZAR", "R", "South African Rand", "South Africa", "VAT", 1500, "Africa/Johannesburg"),
        CurrencyOption("MXN", "MX$", "Mexican Peso", "Mexico", "IVA", 1600, "America/Mexico_City")
    )

    fun optionForCountry(country: String): CurrencyOption? =
        supportedCurrencies.firstOrNull { it.defaultCountry.equals(country.trim(), ignoreCase = true) }

    fun symbolFor(currencyCode: String): String =
        supportedCurrencies.firstOrNull { it.code.equals(currencyCode, ignoreCase = true) }?.symbol
            ?: if (currencyCode.isBlank()) "" else "$currencyCode "

    fun parseMajorToMinor(input: String): Long? {
        val cleaned = input.trim().replace(",", "")
        if (cleaned.isEmpty()) return 0L
        return try {
            val bd = BigDecimal(cleaned)
            if (bd < BigDecimal.ZERO) return null
            bd.multiply(HUNDRED).setScale(0, RoundingMode.HALF_UP).longValueExact()
        } catch (_: Exception) {
            // Returning null signals invalid numeric input to the caller for form validation.
            null
        }
    }

    fun parsePercentToBps(input: String): Int? {
        val cleaned = input.trim().replace("%", "").replace(",", "")
        if (cleaned.isEmpty()) return 0
        return try {
            val bd = BigDecimal(cleaned)
            if (bd < BigDecimal.ZERO || bd > HUNDRED) return null
            bd.multiply(HUNDRED).setScale(0, RoundingMode.HALF_UP).intValueExact()
        } catch (_: Exception) {
            // Returning null signals invalid percentage input to the caller for form validation.
            null
        }
    }

    fun formatBpsAsPercent(bps: Int): String {
        val bd = BigDecimal(bps).divide(HUNDRED, 2, RoundingMode.HALF_UP).stripTrailingZeros()
        return "${bd.toPlainString()}%"
    }

    fun minorToEditableMajor(minor: Long): String {
        val bd = BigDecimal(minor).divide(HUNDRED, 2, RoundingMode.HALF_UP)
        return bd.toPlainString()
    }

    fun formatMinor(minor: Long, currencySymbol: String): String {
        val negative = minor < 0L
        val absMinor = if (negative) -minor else minor
        val major = BigDecimal(absMinor).divide(HUNDRED, 2, RoundingMode.HALF_UP)
        val symbols = DecimalFormatSymbols(Locale.US)
        val formatter = DecimalFormat("#,##0.00", symbols)
        val formatted = formatter.format(major)
        return if (negative) "-$currencySymbol$formatted" else "$currencySymbol$formatted"
    }

    fun formatMinorByCode(minor: Long, currencyCode: String): String =
        formatMinor(minor, symbolFor(currencyCode))

    /**
     * Resolves the effective tax rate (basis points) for a product's TaxCategory.
     */
    fun resolveEffectiveTaxRateBps(
        taxEnabled: Boolean,
        businessStandardRateBps: Int,
        businessCustomRateBps: Int,
        taxCategory: TaxCategory,
        productCustomRateBps: Int? = null,
        legacyTaxExempt: Boolean = false
    ): Int {
        if (!taxEnabled) return 0
        val effectiveCategory = if (legacyTaxExempt && taxCategory == TaxCategory.STANDARD) {
            TaxCategory.EXEMPT
        } else {
            taxCategory
        }
        return when (effectiveCategory) {
            TaxCategory.STANDARD -> businessStandardRateBps.coerceIn(0, 10000)
            TaxCategory.ZERO_RATED -> 0
            TaxCategory.EXEMPT -> 0
            TaxCategory.CUSTOM -> (productCustomRateBps?.takeIf { it >= 0 } ?: businessCustomRateBps).coerceIn(0, 10000)
        }
    }

    /**
     * Calculates an invoice/delivery line with exact BigDecimal arithmetic.
     * Supports tax-exclusive, tax-inclusive, STANDARD, ZERO_RATED, EXEMPT, and CUSTOM tax categories.
     */
    fun calculateLine(
        unitPriceMinor: Long,
        quantity: Long,
        discountBps: Int,
        taxEnabled: Boolean,
        taxRateBps: Int,
        taxInclusive: Boolean,
        taxExempt: Boolean = false,
        taxCategory: TaxCategory = if (taxExempt) TaxCategory.EXEMPT else TaxCategory.STANDARD,
        customTaxRateBps: Int = 0
    ): LineCalculation {
        require(unitPriceMinor >= 0L) { "Unit price cannot be negative" }
        require(quantity >= 0L) { "Quantity cannot be negative" }
        val clampedDiscountBps = discountBps.coerceIn(0, 10000)
        val resolvedCategory = if (taxExempt && taxCategory == TaxCategory.STANDARD) TaxCategory.EXEMPT else taxCategory
        val effectiveTaxBps = resolveEffectiveTaxRateBps(
            taxEnabled = taxEnabled,
            businessStandardRateBps = taxRateBps,
            businessCustomRateBps = customTaxRateBps,
            taxCategory = resolvedCategory,
            legacyTaxExempt = taxExempt
        )

        val grossBd = BigDecimal(unitPriceMinor).multiply(BigDecimal(quantity))
        val discountBd = grossBd
            .multiply(BigDecimal(clampedDiscountBps))
            .divide(TEN_THOUSAND, 0, RoundingMode.HALF_UP)
        val discountedBd = grossBd.subtract(discountBd)

        val grossMinor = grossBd.longValueExact()
        val discountMinor = discountBd.longValueExact()

        if (effectiveTaxBps == 0) {
            val net = discountedBd.longValueExact()
            return LineCalculation(
                grossMinor = grossMinor,
                discountMinor = discountMinor,
                netBeforeTaxMinor = net,
                taxMinor = 0L,
                lineTotalMinor = net,
                appliedTaxCategory = resolvedCategory.name,
                appliedTaxRateBps = 0
            )
        }

        return if (taxInclusive) {
            val divisor = TEN_THOUSAND.add(BigDecimal(effectiveTaxBps))
            val netBd = discountedBd.multiply(TEN_THOUSAND).divide(divisor, 0, RoundingMode.HALF_UP)
            val taxBd = discountedBd.subtract(netBd)
            LineCalculation(
                grossMinor = grossMinor,
                discountMinor = discountMinor,
                netBeforeTaxMinor = netBd.longValueExact(),
                taxMinor = taxBd.longValueExact(),
                lineTotalMinor = discountedBd.longValueExact(),
                appliedTaxCategory = resolvedCategory.name,
                appliedTaxRateBps = effectiveTaxBps
            )
        } else {
            val taxBd = discountedBd
                .multiply(BigDecimal(effectiveTaxBps))
                .divide(TEN_THOUSAND, 0, RoundingMode.HALF_UP)
            val totalBd = discountedBd.add(taxBd)
            LineCalculation(
                grossMinor = grossMinor,
                discountMinor = discountMinor,
                netBeforeTaxMinor = discountedBd.longValueExact(),
                taxMinor = taxBd.longValueExact(),
                lineTotalMinor = totalBd.longValueExact(),
                appliedTaxCategory = resolvedCategory.name,
                appliedTaxRateBps = effectiveTaxBps
            )
        }
    }

    fun aggregateLines(lines: List<LineCalculation>): InvoiceTotals {
        var subtotal = 0L
        var discount = 0L
        var tax = 0L
        var total = 0L
        for (line in lines) {
            subtotal += line.netBeforeTaxMinor
            discount += line.discountMinor
            tax += line.taxMinor
            total += line.lineTotalMinor
        }
        return InvoiceTotals(
            subtotalMinor = subtotal,
            discountMinor = discount,
            taxMinor = tax,
            totalMinor = total
        )
    }

    fun calculateGrossProfitMinor(revenueNetMinor: Long, cogsMinor: Long): Long =
        revenueNetMinor - cogsMinor

    fun calculateMarginPercent(revenueNetMinor: Long, cogsMinor: Long): String {
        if (revenueNetMinor <= 0L) return "0.0%"
        val profit = BigDecimal(revenueNetMinor - cogsMinor)
        val margin = profit.multiply(HUNDRED).divide(BigDecimal(revenueNetMinor), 1, RoundingMode.HALF_UP)
        return "${margin.toPlainString()}%"
    }
}
