/**
 * ============================================================================
 * FILE: ReceiptParser.kt
 * ============================================================================
 * WHAT THIS FILE IS IN EVERYDAY TERMS:
 * When you snap a photo of a paper store or gas-station receipt, the camera's
 * text-recognition engine (OCR) hands this file a messy wall of text lines.
 * `ReceiptParser` reads that text line-by-line to figure out:
 *   1. Which store you visited (e.g., Walmart, Kroger, Shell).
 *   2. Whether you bought gas (gallons, grade, price per gallon, fuel total) —
 *      while carefully ignoring loyalty-card "Fuel Rewards / You Saved $X"
 *      lines so discounts don't get mistaken for the amount you actually paid.
 *   3. Each item you bought and its price (even when the receipt wraps the
 *      price onto the next line), categorized into Groceries, Household, etc.
 *   4. Sales tax and the final grand total.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - The Receipt Capture UI / ViewModel feeds raw camera OCR text into `parse(...)`.
 * - Uses `ReceiptItemCategory` from `data/model` so the receipt screen and
 *   spending charts can break down one trip into Fuel vs. Groceries vs. Tax.
 *
 * WHAT IS SAFE FOR A BEGINNER TO EDIT VS. LEAVE ALONE:
 * - SAFE TO EDIT: Adding your local stores to `KNOWN_MERCHANTS`, adding food
 *   or cleaning words to `GROCERY_KEYWORDS` / `HOUSEHOLD_KEYWORDS` /
 *   `FUEL_KEYWORDS`, or adding receipt footer words to `ignoreKeywords` in
 *   `isNonItemLine`.
 * - BE CAREFUL WITH: The `Regex(...)` patterns and the `hasRewardsOrSavings`
 *   checks in `extractFuelInfo` — changing them can cause loyalty savings or
 *   per-gallon prices to overwrite your real gas total.
 * ============================================================================
 */
package com.example.financehome.service

import com.example.financehome.data.model.ReceiptItemCategory
import java.util.Locale

/**
 * One parsed item row from a receipt (for example: "2x Organic Milk — $7.98").
 */
data class ParsedReceiptItem(
    val name: String,
    val price: Double,
    val quantity: Double = 1.0,
    val unitPrice: Double? = null,
    val category: ReceiptItemCategory = ReceiptItemCategory.GROCERY,
    val rawLine: String? = null
)

/**
 * Gas-pump summary extracted when a receipt includes a fuel purchase.
 */
data class ParsedFuelInfo(
    val fuelGrade: String,
    val gallons: Double,
    val pricePerGallon: Double,
    val totalAmount: Double
)

/**
 * Complete result returned after scanning a receipt's OCR text.
 */
data class ParsedReceipt(
    val merchant: String?,
    val totalAmount: Double?,
    val taxAmount: Double?,
    val items: List<ParsedReceiptItem>,
    val fuelInfo: ParsedFuelInfo? = null,
    val rawText: String
)

/**
 * Pure Kotlin parser that turns raw camera OCR text from paper receipts into
 * structured merchant, fuel, line-item, tax, and total data.
 */
class ReceiptParser {

    /**
     * Regex patterns and keyword dictionaries shared across all receipt scans.
     */
    companion object {
        // Matches decimal prices like "$12.99", "1,234.50", or "4.25"
        private val PRICE_REGEX = Regex("""(?:\$|\b)(?<amount>(?:\d{1,3}(?:,\d{3})+|\d{1,5})\.\d{2})\b""")
        // Matches quantity prefixes like "2x " or "1.5 x " at the start of an item line
        private val QTY_PREFIX_REGEX = Regex("""^(?<qty>\d+(?:\.\d+)?)\s*x\s*""", RegexOption.IGNORE_CASE)
        // Matches fuel volume like "12.345 GAL" or "10.50 gallons"
        private val GALLONS_REGEX = Regex("""(?i)(?<gal>\d{1,3}\.\d{2,3})\s*(?:gal(?:lons?)?)""")
        // Matches gas price per gallon in 3 common formats: "PRICE/GAL $3.499", "$3.499/gal", or "@ $3.499"
        private val PRICE_PER_GAL_REGEX = Regex(
            """(?i)(?:price\s*(?:/|per)\s*(?:gal(?:lon)?|g)\s*:?\s*\$?(?<price1>\d\.\d{2,3})|\$?(?<price2>\d\.\d{2,3})\s*(?:/|per)\s*(?:gal(?:lon)?|g)|@\s*\$?(?<price3>\d\.\d{2,3}))"""
        )

        private val KNOWN_MERCHANTS = listOf(
            "WALMART", "KROGER", "COSTCO", "TARGET", "HEB", "TRADER JOE", "ALDI", "SAFEWAY",
            "PUBLIX", "WHOLE FOODS", "SAM'S CLUB", "MEIJER", "SHELL", "CHEVRON", "EXXON", "MOBIL",
            "BP", "TEXACO", "CIRCLE K", "7-ELEVEN", "WAWA", "BUC-EE'S", "SPEEDWAY", "RACETRAC",
            "CVS", "WALGREENS", "HOME DEPOT", "LOWE'S", "BEST BUY"
        )

        private val FUEL_KEYWORDS = listOf(
            "unleaded", "regular", "diesel", "premium", "plus", "gallons", "pump", "fuel", "gasoline", "super"
        )

        private val GROCERY_KEYWORDS = listOf(
            "milk", "egg", "bread", "banana", "apple", "orange", "meat", "chicken", "beef", "pork",
            "cheese", "yogurt", "butter", "cereal", "water", "soda", "juice", "coffee", "tea",
            "produce", "fruit", "veg", "onion", "potato", "tomato", "lettuce", "rice", "pasta",
            "sauce", "oil", "sugar", "flour", "snack", "chips", "cookie", "frozen", "deli",
            "bakery", "organic", "bacon", "berry", "grape", "avocado", "spinach", "salad"
        )

        private val HOUSEHOLD_KEYWORDS = listOf(
            "paper", "towel", "toilet", "tissue", "detergent", "soap", "clean", "bleach", "trash",
            "bag", "sponge", "shampoo", "conditioner", "tooth", "paste", "foil", "wrap", "wipe",
            "dish", "battery", "napkin", "spray", "cleaner"
        )
    }

    /**
     * Parses a multi-line OCR text dump from a receipt photo into a `ParsedReceipt`.
     *
     * Flow:
     * 1. Split text into clean non-blank lines.
     * 2. Extract header/summary fields first: merchant, fuel fill-up, tax, and total.
     * 3. Walk the remaining lines to extract item names and prices (supporting both
     *    same-line `"MILK $3.99"` and two-line `"MILK"` + `"$3.99"` receipt layouts).
     * 4. Append a Sales Tax row if tax was detected and not already listed as an item.
     */
    fun parse(rawText: String): ParsedReceipt {
        val lines = rawText.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val merchant = extractMerchant(lines)
        val fuelInfo = extractFuelInfo(lines)
        val taxAmount = extractTax(lines)
        val totalAmount = extractTotal(lines)
        val items = mutableListOf<ParsedReceiptItem>()

        // If gas-pump details were found, record one structured FUEL line item up front
        if (fuelInfo != null) {
            items.add(
                ParsedReceiptItem(
                    name = fuelInfo.fuelGrade,
                    price = fuelInfo.totalAmount,
                    quantity = fuelInfo.gallons,
                    unitPrice = fuelInfo.pricePerGallon,
                    category = ReceiptItemCategory.FUEL,
                    rawLine = "Fuel: ${fuelInfo.gallons} GAL @ $${fuelInfo.pricePerGallon}/gal"
                )
            )
        }

        // Parse line items one line (or two lines) at a time
        var i = 0
        while (i < lines.size) {
            val line = lines[i]

            // Skip lines that represent merchant, headers, subtotal, tax, total, or payment
            if (isNonItemLine(line)) {
                i++
                continue
            }

            // Case A: Check if line itself contains an item name followed by a price at the end
            val priceMatch = PRICE_REGEX.findAll(line).lastOrNull()
            if (priceMatch != null) {
                val priceVal = parseAmount(priceMatch)
                val rawPrefix = line.substring(0, priceMatch.range.first).trim()
                val qtyMatch = QTY_PREFIX_REGEX.find(rawPrefix)
                val quantity = qtyMatch?.groups?.get("qty")?.value?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 1.0
                val namePart = rawPrefix
                    .replace(QTY_PREFIX_REGEX, "")
                    .trimEnd('-', ':', '.', '$', ' ')

                if (priceVal != null && namePart.length >= 2 && !isNonItemLine(namePart)) {
                    val cat = categorizeItem(namePart)
                    // Don't duplicate fuel line if already captured by `extractFuelInfo` above
                    if (cat != ReceiptItemCategory.FUEL || fuelInfo == null) {
                        items.add(
                            ParsedReceiptItem(
                                name = cleanItemName(namePart),
                                price = priceVal,
                                quantity = quantity,
                                unitPrice = if (quantity > 1.0) priceVal / quantity else null,
                                category = cat,
                                rawLine = line
                            )
                        )
                    }
                }
            } else if (i + 1 < lines.size) {
                // Case B: Item name is on line i, and a standalone price is wrapped onto line i+1
                val nextLine = lines[i + 1]
                val nextPriceMatch = PRICE_REGEX.matchEntire(nextLine.trim('$', ' '))
                if (nextPriceMatch != null && line.length >= 2 && !isNonItemLine(line)) {
                    val priceVal = parseAmount(nextPriceMatch)
                    if (priceVal != null) {
                        val qtyMatch = QTY_PREFIX_REGEX.find(line)
                        val quantity = qtyMatch?.groups?.get("qty")?.value?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 1.0
                        val cleanedRawLine = line.replace(QTY_PREFIX_REGEX, "")
                        val cat = categorizeItem(cleanedRawLine)
                        if (cat != ReceiptItemCategory.FUEL || fuelInfo == null) {
                            items.add(
                                ParsedReceiptItem(
                                    name = cleanItemName(cleanedRawLine),
                                    price = priceVal,
                                    quantity = quantity,
                                    unitPrice = if (quantity > 1.0) priceVal / quantity else null,
                                    category = cat,
                                    rawLine = "$line $nextLine"
                                )
                            )
                        }
                        i++ // Skip nextLine as it was consumed as the price
                    }
                }
            }

            i++
        }

        // Add Tax item if recognized and not already present
        if (taxAmount != null && taxAmount > 0.0 && items.none { it.category == ReceiptItemCategory.TAX }) {
            items.add(
                ParsedReceiptItem(
                    name = "Sales Tax",
                    price = taxAmount,
                    category = ReceiptItemCategory.TAX,
                    rawLine = "Tax $taxAmount"
                )
            )
        }

        return ParsedReceipt(
            merchant = merchant,
            // Fall back to summing line items if the receipt's "TOTAL" line was cut off or unreadable
            totalAmount = totalAmount ?: items.sumOf { it.price }.takeIf { it > 0.0 },
            taxAmount = taxAmount,
            items = items,
            fuelInfo = fuelInfo,
            rawText = rawText
        )
    }

    /**
     * Looks at the top 6 lines of the receipt to identify the store name.
     * Checks `KNOWN_MERCHANTS` first, then falls back to the first short text-only line
     * that isn't a phone number, street address, or "Welcome/Receipt" banner.
     */
    private fun extractMerchant(lines: List<String>): String? {
        val topLines = lines.take(6)
        for (line in topLines) {
            val upper = line.uppercase()
            for (known in KNOWN_MERCHANTS) {
                if (upper.contains(known)) {
                    return known.lowercase().replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
                }
            }
        }
        // Fallback: pick first clean line from the top that isn't a phone, address, or date
        return topLines.firstOrNull { l ->
            l.length in 3..30 &&
            !l.any { it.isDigit() } &&
            !l.contains("receipt", ignoreCase = true) &&
            !l.contains("welcome", ignoreCase = true)
        }
    }

    /**
     * Scans the receipt for gas-station pump data: gallons pumped, price per gallon,
     * fuel grade (Regular, Diesel, Premium), and total fuel dollar charge.
     *
     * IMPORTANT LOYALTY-SAVINGS GUARD:
     * Gas stations like Kroger, Shell, or Speedway often print lines such as
     * `"FUEL REWARDS SAVED $0.10/GAL - TOTAL FUEL SAVINGS $1.45"`.
     * Without guarding against `"REWARD"`, `"POINT"`, `"SAVE"`, `"SAVING"`, `"DISCOUNT"`,
     * `"/GAL"`, and `"PRICE"`, the parser could mistake the $1.45 discount (or $3.49/gal)
     * for the total fuel bill. So `fuelTotal` only accepts clean FUEL/PUMP charge lines,
     * falling back to a clean TOTAL line or `gallons * pricePerGallon`.
     */
    private fun extractFuelInfo(lines: List<String>): ParsedFuelInfo? {
        var gallons: Double? = null
        var ppg: Double? = null
        var fuelTotal: Double? = null
        var fallbackTotal: Double? = null
        var grade = "Fuel"

        for (line in lines) {
            val upper = line.uppercase()

            // Grab the first gallons count we see (e.g., "12.450 GAL")
            if (gallons == null) {
                GALLONS_REGEX.find(line)?.let { m ->
                    gallons = m.groups["gal"]?.value?.toDoubleOrNull()
                }
            }

            // Grab the first price-per-gallon we see (e.g., "$3.459/gal")
            if (ppg == null) {
                PRICE_PER_GAL_REGEX.find(line)?.let { m ->
                    val priceStr = m.groups["price1"]?.value
                        ?: m.groups["price2"]?.value
                        ?: m.groups["price3"]?.value
                    ppg = priceStr?.toDoubleOrNull()
                }
            }

            // Detect fuel grade label
            if (upper.contains("REGULAR") || upper.contains("UNLEADED")) grade = "Regular Unleaded"
            else if (upper.contains("DIESEL")) grade = "Diesel"
            else if (upper.contains("PREMIUM") || upper.contains("SUPER")) grade = "Premium Unleaded"

            // Ignore rewards/savings/discount lines and per-gallon price lines when picking total dollars
            val hasRewardsOrSavings = upper.contains("REWARD") || upper.contains("POINT") ||
                upper.contains("SAVE") || upper.contains("SAVING") || upper.contains("DISCOUNT")
            val isFuelLine = (upper.contains("FUEL") || upper.contains("PUMP")) &&
                !hasRewardsOrSavings && !upper.contains("/GAL") && !upper.contains("PRICE")
            if (isFuelLine) {
                parseAmount(PRICE_REGEX.find(line))?.let { fuelTotal = it }
            } else if (!hasRewardsOrSavings && upper.contains("TOTAL") && !upper.contains("SUBTOTAL")) {
                parseAmount(PRICE_REGEX.find(line))?.let { fallbackTotal = it }
            }
        }

        val gal = gallons
        val pricePerGal = ppg
        if (gal != null && pricePerGal != null) {
            // Priority: explicit Fuel/Pump total -> general Total -> gallons * price/gallon math
            val calculatedTotal = fuelTotal ?: fallbackTotal ?: (gal * pricePerGal)
            return ParsedFuelInfo(
                fuelGrade = grade,
                gallons = gal,
                pricePerGallon = pricePerGal,
                totalAmount = calculatedTotal
            )
        }

        return null
    }

    /**
     * Finds the sales tax line (skipping phrases like "TAXABLE" or "BEFORE TAX").
     */
    private fun extractTax(lines: List<String>): Double? {
        for (line in lines) {
            val lower = line.lowercase()
            if (lower.contains("tax") && !lower.contains("taxable") && !lower.contains("before tax")) {
                parseAmount(PRICE_REGEX.find(line))?.let { return it }
            }
        }
        return null
    }

    /**
     * Searches from the bottom of the receipt upward for "TOTAL", "BALANCE DUE", or
     * "AMOUNT DUE" (ignoring "SUBTOTAL", "TAX", or "ITEMS" lines) so we grab the final
     * amount charged rather than an intermediate subtotal.
     */
    private fun extractTotal(lines: List<String>): Double? {
        // Search from bottom up for "TOTAL" or "BALANCE DUE"
        for (line in lines.asReversed()) {
            val upper = line.uppercase()
            if ((upper.contains("TOTAL") || upper.contains("BALANCE DUE") || upper.contains("AMOUNT DUE")) &&
                !upper.contains("SUBTOTAL") && !upper.contains("TAX") && !upper.contains("ITEMS")) {
                parseAmount(PRICE_REGEX.find(line))?.let { return it }
            }
        }
        return null
    }

    /**
     * Helper that turns a regex price match (e.g., "1,234.56") into a Double (1234.56).
     */
    private fun parseAmount(match: MatchResult?): Double? =
        match?.groups?.get("amount")?.value?.replace(",", "")?.toDoubleOrNull()

    /**
     * Classifies a receipt line item into Fuel, Household, Grocery, Tax, Clothing,
     * or Electronics using simple keyword matching (defaults to GROCERY if unsure).
     */
    fun categorizeItem(itemName: String): ReceiptItemCategory {
        val lower = itemName.lowercase()
        return when {
            FUEL_KEYWORDS.any { lower.contains(it) } -> ReceiptItemCategory.FUEL
            HOUSEHOLD_KEYWORDS.any { lower.contains(it) } -> ReceiptItemCategory.HOUSEHOLD
            GROCERY_KEYWORDS.any { lower.contains(it) } -> ReceiptItemCategory.GROCERY
            lower.contains("tax") -> ReceiptItemCategory.TAX
            lower.contains("shirt") || lower.contains("pants") || lower.contains("shoes") || lower.contains("apparel") -> ReceiptItemCategory.CLOTHING
            lower.contains("cable") || lower.contains("charger") || lower.contains("electronics") -> ReceiptItemCategory.ELECTRONICS
            else -> ReceiptItemCategory.GROCERY
        }
    }

    /**
     * Returns true if a receipt line is a header, payment method, loyalty message,
     * subtotal, tax, or total rather than an actual item you purchased.
     */
    private fun isNonItemLine(line: String): Boolean {
        val upper = line.uppercase()
        val ignoreKeywords = listOf(
            "SUBTOTAL", "SUB TOTAL", "BALANCE DUE", "CHANGE", "CASH", "VISA", "MASTERCARD",
            "DISCOVER", "AMEX", "APPROVED", "ACCOUNT", "AUTH", "CARD", "CASHIER", "REGISTER",
            "STORE", "PHONE", "TEL", "DATE", "TIME", "THANK YOU", "ITEMS SOLD", "CUSTOMER",
            "SAVINGS", "DISCOUNT", "LOYALTY", "INVOICE", "WELCOME", "ORDER", "STREET", "HIGHWAY"
        )
        return ignoreKeywords.any { upper.startsWith(it) || upper.contains(" $it") } ||
               upper.startsWith("TAX") || upper.startsWith("TOTAL")
    }

    /**
     * Strips leading barcode/SKU digits and converts messy all-caps receipt text
     * (like "004123 ORG BANANAS") into readable Title Case ("Org Bananas").
     */
    private fun cleanItemName(name: String): String {
        return name
            .replace(Regex("""^\d+\s*"""), "") // strip leading SKU/number
            .trim(' ', '-', '.', '#', ':')
            .lowercase()
            .split(" ")
            .filter { it.isNotBlank() }
            .joinToString(" ") { it.replaceFirstChar { c -> if (c.isLowerCase()) c.titlecase(Locale.US) else c.toString() } }
    }
}
