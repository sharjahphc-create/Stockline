package com.example.domain

import java.math.BigDecimal

data class PackSplit(
    val packs: Long,
    val remainder: Long
)

/**
 * Pure conversion and display helper for optional product pack units.
 *
 * Stock is ALWAYS stored in the base unit as whole numbers; packs are only an
 * input convenience and human-readable display format.
 */
object PackConverter {

    const val MIN_UNITS_PER_PACK: Long = 2L
    const val MAX_UNITS_PER_PACK: Long = 10_000L
    const val MAX_PACK_UNIT_LENGTH: Int = 30

    fun isValidPackConfig(packUnit: String, unitsPerPack: Long): Boolean {
        val cleanPack = packUnit.trim()
        if (cleanPack.isEmpty() && unitsPerPack == 0L) return true
        return cleanPack.isNotEmpty() &&
            cleanPack.length <= MAX_PACK_UNIT_LENGTH &&
            unitsPerPack in MIN_UNITS_PER_PACK..MAX_UNITS_PER_PACK
    }

    fun validatePackConfig(packUnit: String, unitsPerPack: Long) {
        val cleanPack = packUnit.trim()
        require(cleanPack.length <= MAX_PACK_UNIT_LENGTH) {
            "Pack unit must be at most $MAX_PACK_UNIT_LENGTH characters."
        }
        require(unitsPerPack == 0L || unitsPerPack in MIN_UNITS_PER_PACK..MAX_UNITS_PER_PACK) {
            "Units per pack must be 0 or between $MIN_UNITS_PER_PACK and $MAX_UNITS_PER_PACK."
        }
        val bothEmpty = cleanPack.isEmpty() && unitsPerPack == 0L
        val bothSet = cleanPack.isNotEmpty() && unitsPerPack in MIN_UNITS_PER_PACK..MAX_UNITS_PER_PACK
        require(bothEmpty || bothSet) {
            "Pack unit and units per pack must both be set or both left empty/0."
        }
    }

    /**
     * Parses a user-entered whole non-negative quantity string, rejecting decimals,
     * negative values, non-numeric characters, and Long overflow.
     */
    fun parseWholeNonNegativeLong(raw: String, allowBlankAsZero: Boolean = false): Long {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            if (allowBlankAsZero) return 0L
            throw IllegalArgumentException("Quantity is required.")
        }
        require(!trimmed.startsWith("-")) { "Quantity cannot be negative." }
        require(trimmed.all { it.isDigit() }) {
            "Quantity must be a whole number without decimals or symbols."
        }
        return trimmed.toLongOrNull()
            ?: throw ArithmeticException("Quantity exceeds supported range.")
    }

    /**
     * Validates a numeric floating-point input represents a whole non-negative Long
     * (rejecting decimals, negatives, NaN, infinity, and overflow).
     */
    fun requireWholeNonNegativeLong(value: Double): Long {
        require(!value.isNaN() && !value.isInfinite()) { "Quantity must be a finite number." }
        require(value >= 0.0) { "Quantity cannot be negative." }
        val bd = BigDecimal.valueOf(value).stripTrailingZeros()
        require(bd.scale() <= 0) { "Decimal quantities are not allowed." }
        return try {
            bd.longValueExact()
        } catch (_: ArithmeticException) {
            throw ArithmeticException("Quantity exceeds supported range.")
        }
    }

    /**
     * Converts packs and loose base units into total base units with overflow checks.
     */
    fun toBaseUnits(packs: Long, looseUnits: Long, unitsPerPack: Long): Long {
        require(packs >= 0L) { "Packs cannot be negative." }
        require(looseUnits >= 0L) { "Loose units cannot be negative." }
        if (unitsPerPack == 0L) {
            require(packs == 0L) { "Cannot enter packs when product has no pack unit." }
            return looseUnits
        }
        require(unitsPerPack in MIN_UNITS_PER_PACK..MAX_UNITS_PER_PACK) {
            "Units per pack must be 0 or between $MIN_UNITS_PER_PACK and $MAX_UNITS_PER_PACK."
        }
        val packBase = Math.multiplyExact(packs, unitsPerPack)
        return Math.addExact(packBase, looseUnits)
    }

    /**
     * String-input overload that rejects decimal or negative strings and checks for overflow.
     */
    fun toBaseUnits(
        packsInput: String,
        looseUnitsInput: String,
        unitsPerPack: Long
    ): Long {
        val packs = parseWholeNonNegativeLong(packsInput, allowBlankAsZero = true)
        val loose = parseWholeNonNegativeLong(looseUnitsInput, allowBlankAsZero = true)
        return toBaseUnits(packs = packs, looseUnits = loose, unitsPerPack = unitsPerPack)
    }

    /**
     * Splits a base-unit stock quantity into whole packs and remainder base units for display.
     */
    fun splitForDisplay(baseUnits: Long, unitsPerPack: Long): PackSplit {
        require(baseUnits >= 0L) { "Stock cannot be negative." }
        if (unitsPerPack == 0L) {
            return PackSplit(packs = 0L, remainder = baseUnits)
        }
        require(unitsPerPack in MIN_UNITS_PER_PACK..MAX_UNITS_PER_PACK) {
            "Units per pack must be 0 or between $MIN_UNITS_PER_PACK and $MAX_UNITS_PER_PACK."
        }
        return PackSplit(
            packs = baseUnits / unitsPerPack,
            remainder = baseUnits % unitsPerPack
        )
    }

    /**
     * Formats base-unit stock for human display, e.g. "5 Packs + 3 Bottles (63 total)"
     * or "63 Bottles" when there is no pack unit.
     */
    fun formatStock(
        baseUnits: Long,
        unitsPerPack: Long,
        packName: String,
        baseUnitName: String
    ): String {
        require(baseUnits >= 0L) { "Stock cannot be negative." }
        val cleanBase = baseUnitName.trim().ifBlank { "unit" }
        val cleanPack = packName.trim()

        if (unitsPerPack == 0L || cleanPack.isEmpty()) {
            return "$baseUnits ${pluralizeUnit(baseUnits, cleanBase)}"
        }

        val split = splitForDisplay(baseUnits, unitsPerPack)
        if (baseUnits == 0L) {
            return "0 ${pluralizeUnit(0L, cleanBase)}"
        }
        if (split.packs == 0L) {
            return "${split.remainder} ${pluralizeUnit(split.remainder, cleanBase)}"
        }
        val packLabel = "${split.packs} ${pluralizeUnit(split.packs, cleanPack)}"
        return if (split.remainder == 0L) {
            "$packLabel ($baseUnits total)"
        } else {
            val remLabel = "${split.remainder} ${pluralizeUnit(split.remainder, cleanBase)}"
            "$packLabel + $remLabel ($baseUnits total)"
        }
    }

    internal fun pluralizeUnit(count: Long, rawUnit: String): String {
        val unit = rawUnit.trim().ifBlank { "unit" }
        val lower = unit.lowercase()
        if (lower == "pcs" || lower == "pc") {
            return if (count == 1L && lower == "pcs") unit.dropLast(1) else if (count != 1L && lower == "pc") "${unit}s" else unit
        }

        val singular = when {
            lower.endsWith("ies") && unit.length > 3 -> unit.dropLast(3) + if (unit[unit.length - 4].isUpperCase()) "Y" else "y"
            (lower.endsWith("ses") || lower.endsWith("xes") || lower.endsWith("zes") ||
                lower.endsWith("ches") || lower.endsWith("shes")) && unit.length > 3 -> unit.dropLast(2)
            lower.endsWith("s") && unit.length > 2 &&
                !lower.endsWith("ss") && !lower.endsWith("us") && !lower.endsWith("is") -> unit.dropLast(1)
            else -> unit
        }

        if (count == 1L) return singular

        val sLower = singular.lowercase()
        val lastIsUpper = singular.lastOrNull()?.isUpperCase() == true
        return when {
            sLower.endsWith("s") || sLower.endsWith("x") || sLower.endsWith("z") ||
                sLower.endsWith("ch") || sLower.endsWith("sh") -> {
                singular + if (lastIsUpper) "ES" else "es"
            }
            sLower.endsWith("y") && singular.length > 1 &&
                sLower[sLower.length - 2] !in setOf('a', 'e', 'i', 'o', 'u') -> {
                singular.dropLast(1) + if (lastIsUpper) "IES" else "ies"
            }
            else -> singular + if (lastIsUpper && singular.all { !it.isLetter() || it.isUpperCase() }) "S" else "s"
        }
    }
}
