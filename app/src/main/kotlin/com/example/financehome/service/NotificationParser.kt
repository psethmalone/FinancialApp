/**
 * ============================================================================
 * FILE: NotificationParser.kt
 * ============================================================================
 * WHAT THIS FILE IS IN EVERYDAY TERMS:
 * Think of this file as a text-reading detective. Banks, Cash App, credit cards,
 * and stock apps each phrase their notifications slightly differently — for
 * example:
 *   "You paid $12.50 to SQ *STARBUCKS #1234"
 *   "Your Ally Bank balance is $1,200.00"
 *   "Bought 2 shares of SPY at $500.00"
 * This file uses pattern-matching rules (called "regular expressions" or
 * "regex") to spot real purchases, ignore non-money alerts like balance checks,
 * pull out the exact dollar amount, and scrub messy store codes down to a
 * clean merchant name like "STARBUCKS".
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - FinanceNotificationListenerService calls `parse(...)` and
 *   `parseBrokerageTrade(...)` every time a monitored notification arrives.
 * - The Unrecognized Notification Inbox calls `extractProbableAmount(...)` and
 *   `extractProbableMerchant(...)` to guess the amount and store when an
 *   unknown bank wording needs manual review.
 * - Uses `TradeAction` and `TransactionType` models so saved transactions know
 *   whether money went out (DEBIT), came in (CREDIT), or bought/sold stock.
 *
 * WHAT IS SAFE FOR A BEGINNER TO EDIT VS. LEAVE ALONE:
 * - SAFE TO EDIT: Adding a new bank prefix to `cleanMerchant` (like
 *   `.removePrefix("MyBank:")`), adding noisy words to `DISALLOWED_MERCHANT_WORDS`,
 *   or adding a brokerage app keyword to `parseBrokerageTrade`.
 * - BE CAREFUL WITH: The `Regex(...)` patterns. Every symbol inside a regex
 *   (like `\d`, `\s`, `(?<amount>...)`) has a special meaning; test carefully
 *   if you add or change a pattern so you don't accidentally match balance alerts.
 * ============================================================================
 */
package com.example.financehome.service

import com.example.financehome.data.model.TradeAction
import com.example.financehome.data.model.TransactionType
import java.util.Locale

/**
 * Simple bundle holding the result of a successfully parsed bank/card alert:
 * - `amount`: Dollar value as a decimal number (e.g., 12.50).
 * - `merchant`: Cleaned store or person name (e.g., "McDonald's").
 * - `type`: DEBIT (money spent/sent) or CREDIT (deposit/refund/money received).
 * - `rawText`: Original combined notification text kept for diagnostics.
 */
data class ParsedTransaction(
    val amount: Double,
    val merchant: String,
    val type: TransactionType,   // DEBIT or CREDIT
    val rawText: String
)

/**
 * Bundle holding a parsed stock/ETF trade alert from a brokerage app like Fidelity.
 * - `ticker`: Stock symbol (e.g., "SPY", "AAPL").
 * - `action`: BUY or SELL.
 * - `shares`: Number of shares traded (0.0 if the alert only gave a dollar amount).
 * - `pricePerShare`: Price of 1 share.
 * - `totalAmount`: Total dollar value of the trade.
 * - `rawText`: Original combined notification text.
 */
data class ParsedBrokerageTrade(
    val ticker: String,
    val action: TradeAction,
    val shares: Double,
    val pricePerShare: Double,
    val totalAmount: Double,
    val rawText: String
)

/**
 * Pure Kotlin parser that inspects notification text from known financial apps
 * (Cash App, Ally Bank, Fidelity, generic banking apps) and extracts transaction details.
 *
 * "Pure Kotlin" means this class doesn't touch Android screens or databases at all —
 * text goes in, and a `ParsedTransaction` (or `null` if it isn't a money transaction)
 * comes out.
 */
class NotificationParser {

    /**
     * Known app package IDs (Android's unique internal IDs for apps) plus a list
     * of generic words we never want to mistake for a store name.
     */
    companion object {
        const val PACKAGE_CASH_APP = "com.squareup.cash"
        const val PACKAGE_ALLY_BANK = "com.ally.mobile"
        const val PACKAGE_FIDELITY = "com.fidelity.android"
        const val PACKAGE_FIDELITY_SPIRE = "com.fidelity.spire"

        // Words that look like boilerplate (e.g. "bank", "alert", "com") rather than a real store
        val DISALLOWED_MERCHANT_WORDS = setOf(
            "com", "net", "org", "android", "app", "mobile", "notification", "alert",
            "bank", "your", "an", "the", "a", "card", "debit", "credit", "account",
            "purchase", "transaction", "payment", "freemsg", "system", "text", "sms", "messages"
        )
    }

    /**
     * Main entry point for bank/card alerts: combines all notification text fields
     * into one string, then picks the right set of regex rules for that app.
     *
     * @param packageName Which Android app posted the alert (used to choose app-specific rules).
     * @param title Bold header line of the notification.
     * @param text Main body line of the notification.
     * @param bigText Expanded paragraph text (when the notification can expand).
     * @param subText Small secondary label (often account nickname or app tag).
     * @return ParsedTransaction if a purchase/deposit pattern matched, or null if ignored.
     */
    fun parse(
        packageName: String,
        title: String?,
        text: String?,
        bigText: String? = null,
        subText: String? = null
    ): ParsedTransaction? {
        // Glue the non-empty text pieces together with spaces so patterns work even if
        // one bank puts the amount in `title` and the store in `text`.
        val combined = buildCombined(title, text, bigText, subText) ?: return null

        // Try the app-specific rules first; if none match, fall back to `parseGeneric`.
        return when (packageName) {
            PACKAGE_CASH_APP -> parseCashApp(combined) ?: parseGeneric(combined)
            PACKAGE_ALLY_BANK -> parseAllyBank(combined) ?: parseGeneric(combined)
            else -> parseGeneric(combined)
        }
    }

    // -----------------------------------------------------------------------
    // Cash App
    // -----------------------------------------------------------------------

    // "You paid $12.50 to McDonald's"
    private val cashAppYouPaidTo = Regex(
        """You paid \${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?) to (?<merchant>[^.\n\r]+)""",
        RegexOption.IGNORE_CASE
    )

    // "You paid McDonald's $12.50"
    private val cashAppYouPaidMerchant = Regex(
        """You paid (?<merchant>[^.\n\r$]+?)\s+\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )

    // "You sent $12.50 to Sarah"
    private val cashAppYouSentTo = Regex(
        """You sent \${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?) to (?<merchant>[^.\n\r]+)""",
        RegexOption.IGNORE_CASE
    )

    // "You sent Sarah $12.50"
    private val cashAppYouSentRecipient = Regex(
        """You sent (?<merchant>[^.\n\r$]+?)\s+\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )

    // "You sent $12.50"
    private val cashAppYouSent = Regex(
        """You sent \${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\b""",
        RegexOption.IGNORE_CASE
    )

    // "Cash Card purchase: $12.50 at Target" or "Cash Card: $12.50 at Target"
    private val cashAppCardPurchase = Regex(
        """Cash Card(?:\s+purchase)?:\s*\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+at\s+(?<merchant>[^.\n\r]+)""",
        RegexOption.IGNORE_CASE
    )

    // "Approved: $12.50 at Target"
    private val cashAppApprovedAt = Regex(
        """Approved:\s*\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+at\s+(?<merchant>[^.\n\r]+)""",
        RegexOption.IGNORE_CASE
    )

    // "You spent $12.50 (with your Cash Card) at Target"
    private val cashAppSpentAt = Regex(
        """You spent\s+\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)(?:\s+with your Cash Card)?\s+at\s+(?<merchant>[^.\n\r]+)""",
        RegexOption.IGNORE_CASE
    )

    // "Payment of $12.50 to Target"
    private val cashAppPaymentTo = Regex(
        """(?:Cash App:\s*)?Payment of \${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?) to (?<merchant>[^.\n\r]+)""",
        RegexOption.IGNORE_CASE
    )

    // "Sarah paid you $12.50"
    private val cashAppSenderPaidYou = Regex(
        """(?:Cash App:?\s*)?(?<merchant>[^.\n\r$]+?)\s+paid you \${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )

    // "Sarah sent you $12.50"
    private val cashAppSenderSentYou = Regex(
        """(?:Cash App:?\s*)?(?<merchant>[^.\n\r$]+?)\s+sent you \${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )

    // "$12.50 from Sarah" or "$12.50 received from Sarah"
    private val cashAppFromSender = Regex(
        """\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+(?:received\s+)?from\s+(?<merchant>[^.\n\r]+)""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Checks Cash App's known alert phrasings in order from most specific to least specific.
     * Each regex uses named capture groups: `(?<amount>...)` grabs numbers like `1,234.56`
     * and `(?<merchant>...)` grabs the store or person name up to the end of the sentence.
     *
     * Outgoing payments return `TransactionType.DEBIT`; incoming money returns `TransactionType.CREDIT`.
     */
    private fun parseCashApp(text: String): ParsedTransaction? {
        // Outgoing: "You paid $X to Store"
        cashAppYouPaidTo.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        // Outgoing: "You paid Store $X"
        cashAppYouPaidMerchant.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        // Outgoing: Cash Card swipe at a store
        cashAppCardPurchase.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        cashAppApprovedAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        cashAppSpentAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        cashAppPaymentTo.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        cashAppYouSentTo.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        cashAppYouSentRecipient.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        // Fallback when Cash App only says "You sent $X" without naming a recipient
        cashAppYouSent.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), "Cash App Transfer", TransactionType.DEBIT, text)
        }
        // Incoming money from someone else -> CREDIT
        cashAppSenderPaidYou.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.CREDIT, text)
        }
        cashAppSenderSentYou.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.CREDIT, text)
        }
        cashAppFromSender.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.CREDIT, text)
        }
        return null
    }

    // -----------------------------------------------------------------------
    // Ally Bank
    // -----------------------------------------------------------------------

    // Guard pattern: spots informational balance alerts so we NEVER log a balance check as spending
    private val allyBalanceAlert = Regex(
        """your\s+(?:ally\s+bank\s+)?balance\s+is""",
        RegexOption.IGNORE_CASE
    )

    // "A $45.00 transaction was made using your Ally Bank Debit Card at WALMART"
    private val allyDebitCardTransaction = Regex(
        """(?:A\s+)?\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+transaction was made using your Ally Bank Debit Card at (?<merchant>[^.\n\r]+)""",
        RegexOption.IGNORE_CASE
    )

    // "Debit card purchase of $45.00 at WALMART"
    private val allyDebitPurchaseAt = Regex(
        """Debit card purchase of \${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+at\s+(?<merchant>[^.\n\r]+)""",
        RegexOption.IGNORE_CASE
    )

    // "A transaction of $45.00 was made at WALMART"
    private val allyTransactionAt = Regex(
        """(?:A\s+)?transaction of \${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+was made at\s+(?<merchant>[^.\n\r]+)""",
        RegexOption.IGNORE_CASE
    )

    // "Card ending in 1234 was charged $45.00 at WALMART"
    private val allyCardChargedAt = Regex(
        """Card ending in \d+ was charged \${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+at\s+(?<merchant>[^.\n\r]+)""",
        RegexOption.IGNORE_CASE
    )

    // "Ally Bank: $45.00 charge at WALMART"
    private val allyChargeAt = Regex(
        """(?:Ally Bank:\s*)?\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+charge at (?<merchant>[^.\n\r]+)""",
        RegexOption.IGNORE_CASE
    )

    // "A direct deposit of $1,200.00 has posted"
    private val allyDirectDeposit = Regex(
        """A direct deposit of \${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+has posted""",
        RegexOption.IGNORE_CASE
    )

    // "A deposit of $1,200.00 has been made"
    private val allyDeposit = Regex(
        """(?:A\s+)?deposit of \${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+has been made""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Parses Ally Bank app alerts.
     * First explicitly skips "Your Ally Bank balance is $..." alerts so routine balance
     * notifications don't turn into fake transactions, then checks debit card charges
     * and direct deposits.
     */
    private fun parseAllyBank(text: String): ParsedTransaction? {
        // Ignore non-money balance status alerts
        if (allyBalanceAlert.containsMatchIn(text)) return null

        allyDebitCardTransaction.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        allyDebitPurchaseAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        allyTransactionAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        allyCardChargedAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        allyChargeAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        allyDirectDeposit.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), "Direct Deposit", TransactionType.CREDIT, text)
        }
        allyDeposit.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), "Deposit", TransactionType.CREDIT, text)
        }
        return null
    }

    // -----------------------------------------------------------------------
    // Generic Bank & SMS Text Alert Fallback
    // -----------------------------------------------------------------------

    // "Chase: You made a $24.50 purchase at SHELL OIL" or "A $45.00 purchase at WALMART"
    private val smsMadePurchaseAt = Regex(
        """(?:made\s+(?:a\s+)?)?\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+(?:debit|credit)?\s*(?:purchase|transaction|charge)\s+at\s+(?<merchant>[^.\n\r$]+)""",
        RegexOption.IGNORE_CASE
    )

    // "Alert: A transaction of $45.12 was made on your card at WALMART"
    private val smsTransactionOfAt = Regex(
        """(?:transaction|charge|purchase)\s+of\s+\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+(?:was\s+made\s+)?(?:on\s+your\s+card\s+)?at\s+(?<merchant>[^.\n\r$]+)""",
        RegexOption.IGNORE_CASE
    )

    // "Navy Federal: Debit card ending 1234 was used for $18.25 at CHIPOTLE"
    private val smsUsedForAt = Regex(
        """used\s+for\s+\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+at\s+(?<merchant>[^.\n\r$]+)""",
        RegexOption.IGNORE_CASE
    )

    // "Wells Fargo: $50.00 was authorized at EXXON" or "Authorized: $50.00 at EXXON"
    private val smsAuthorizedAt = Regex(
        """(?:was\s+)?authorized(?:\s+for)?\s+\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+at\s+(?<merchant>[^.\n\r$]+)""",
        RegexOption.IGNORE_CASE
    )

    private val smsAmountAuthorizedAt = Regex(
        """\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+(?:was\s+)?authorized\s+at\s+(?<merchant>[^.\n\r$]+)""",
        RegexOption.IGNORE_CASE
    )

    // "Capital One: A charge of $65.40 at HOME DEPOT was approved"
    private val smsChargeAtApproved = Regex(
        """charge\s+of\s+\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+at\s+(?<merchant>[^.\n\r$]+?)\s+(?:was\s+)?approved""",
        RegexOption.IGNORE_CASE
    )

    // "FreeMsg: Charge at WALMART for $82.15 was approved" or "Purchase at TARGET for $45.00 was approved"
    private val smsChargeAtForApproved = Regex(
        """(?:charge|purchase|transaction)\s+at\s+(?<merchant>[^.\n\r$]+?)\s+for\s+\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)(?:\s+(?:was\s+)?approved)?""",
        RegexOption.IGNORE_CASE
    )

    // "Discover: A $35.00 purchase at BEST BUY was approved"
    private val smsPurchaseAtApproved = Regex(
        """\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+purchase\s+at\s+(?<merchant>[^.\n\r$]+?)\s+(?:was\s+)?approved""",
        RegexOption.IGNORE_CASE
    )

    // "Amex: Approved $42.00 at TRADER JOE'S"
    private val smsApprovedAt = Regex(
        """Approved(?::)?\s+\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+at\s+(?<merchant>[^.\n\r$]+)""",
        RegexOption.IGNORE_CASE
    )

    private val smsDebitOfAt = Regex(
        """(?:debit|withdrawal|charge|purchase|pos(?:\s+purchase)?)\s*(?:of|:)?\s*(?:\$|USD\s*)(?<amount>[\d,]+(?:\.\d{1,2})?)\s+(?:at|to|from)\s+(?<merchant>[^.\n\r$]+)""",
        RegexOption.IGNORE_CASE
    )

    private val smsAcctAmountAt = Regex(
        """(?:acct|account|card)\b[^$\n\r]{0,35}(?:\$|USD\s*)(?<amount>[\d,]+(?:\.\d{1,2})?)\s+(?:at|to)\s+(?<merchant>[^.\n\r$]+)""",
        RegexOption.IGNORE_CASE
    )

    private val smsZelleSent = Regex(
        """(?:you\s+sent|zelle[^.\n\r]{0,25}sent)\s+(?:\$|USD\s*)(?<amount>[\d,]+(?:\.\d{1,2})?)\s+to\s+(?<merchant>[^.\n\r$]+)""",
        RegexOption.IGNORE_CASE
    )

    private val smsZelleReceived = Regex(
        """(?:received|sent\s+you)\s+(?:\$|USD\s*)(?<amount>[\d,]+(?:\.\d{1,2})?)(?:\s+from\s+(?<merchant>[^.\n\r$]+))?""",
        RegexOption.IGNORE_CASE
    )

    private val smsDirectDeposit = Regex(
        """(?:direct\s+deposit|payroll(?:\s+deposit)?|paycheck|ach\s+(?:credit|deposit))(?:[^$\d]{0,40})(?:\$|USD\s*)(?<amount>[\d,]+(?:\.\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )

    private val smsAmountDirectDeposit = Regex(
        """(?:\$|USD\s*)(?<amount>[\d,]+(?:\.\d{1,2})?)\s+(?:direct\s+deposit|payroll|paycheck|ach\s+(?:credit|deposit)|(?:was\s+)?deposited)""",
        RegexOption.IGNORE_CASE
    )

    private val smsDepositedOrCredited = Regex(
        """(?:deposited|credited)(?:\s+(?:to|into)\s+your\s+account)?[:\s]+(?:\$|USD\s*)(?<amount>[\d,]+(?:\.\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )

    private val smsWithdrawalOf = Regex(
        """(?:atm\s+)?withdrawal\s+of\s+(?:\$|USD\s*)(?<amount>[\d,]+(?:\.\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )

    private val genericChargedAt = Regex(
        """(?:was\s+)?charged\s+\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+at\s+(?<merchant>[^.\n\r]+)""",
        RegexOption.IGNORE_CASE
    )

    private val genericSpentAt = Regex(
        """(?:spent|purchased?)\s+\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+at\s+(?<merchant>[^.\n\r]+)""",
        RegexOption.IGNORE_CASE
    )

    private val genericPurchaseOfAt = Regex(
        """purchase of\s+\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+at\s+(?<merchant>[^.\n\r]+)""",
        RegexOption.IGNORE_CASE
    )

    private val genericPaidTo = Regex(
        """paid\s+\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+to\s+(?<merchant>[^.\n\r]+)""",
        RegexOption.IGNORE_CASE
    )

    private val genericAmountAt = Regex(
        """(?:\$|USD\s*)(?<amount>[\d,]+(?:\.\d{1,2})?)\s+(?:charged|spent|purchase|debited)?\s*at\s+(?<merchant>[^.\n\r]+)""",
        RegexOption.IGNORE_CASE
    )

    private val genericDepositOf = Regex(
        """(?<kind>direct\s+deposit|payroll\s+deposit|deposit|refund|reimbursement|credit)\s+of\s+(?:\$|USD\s*)(?<amount>[\d,]+(?:\.\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )

    private val genericDebit = Regex(
        """(?:\$|USD\s*)(?<amount>[\d,]+(?:\.\d{1,2})?)\s+debit\b""",
        RegexOption.IGNORE_CASE
    )

    private val genericCredit = Regex(
        """(?:\$|USD\s*)(?<amount>[\d,]+(?:\.\d{1,2})?)\s+credit\b""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Fallback parser used for all other banks (Chase, Capital One, Amex, Discover,
     * Wells Fargo, Navy Federal, Citi, etc.) and bank SMS text messages.
     *
     * Tries very specific bank/SMS sentence templates first (so we accurately capture
     * both the dollar amount and the store name), then falls back to broader patterns
     * like `"$XX.XX debit"`.
     */
    private fun parseGeneric(text: String): ParsedTransaction? {
        // High-specificity SMS & Bank text alerts first
        smsMadePurchaseAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        smsTransactionOfAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        smsUsedForAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        smsChargeAtApproved.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        smsChargeAtForApproved.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        smsPurchaseAtApproved.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        smsApprovedAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        smsAuthorizedAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        smsAmountAuthorizedAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        smsDebitOfAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        smsAcctAmountAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        smsZelleSent.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }

        // General notifications (broader patterns if none of the specific bank templates matched)
        genericChargedAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        genericSpentAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        genericPurchaseOfAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        genericPaidTo.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        genericAmountAt.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), cleanMerchant(m.groups["merchant"]!!.value), TransactionType.DEBIT, text)
        }
        smsWithdrawalOf.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), "ATM Withdrawal", TransactionType.DEBIT, text)
        }
        // Deposits, payroll, Zelle incoming, and refunds count as CREDIT (money coming in)
        smsDirectDeposit.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), "Direct Deposit", TransactionType.CREDIT, text)
        }
        smsAmountDirectDeposit.find(text)?.let { m ->
            val lower = text.lowercase(Locale.US)
            val label = if (lower.contains("direct") || lower.contains("payroll") || lower.contains("paycheck") || lower.contains("ach")) {
                "Direct Deposit"
            } else {
                "Deposit"
            }
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), label, TransactionType.CREDIT, text)
        }
        smsDepositedOrCredited.find(text)?.let { m ->
            val lower = text.lowercase(Locale.US)
            val label = when {
                lower.contains("direct") || lower.contains("payroll") || lower.contains("paycheck") || lower.contains("ach") -> "Direct Deposit"
                lower.contains("refund") || lower.contains("reimburs") -> "Refund"
                else -> "Deposit"
            }
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), label, TransactionType.CREDIT, text)
        }
        genericDepositOf.find(text)?.let { m ->
            val kind = m.groups["kind"]?.value?.lowercase(Locale.US).orEmpty()
            val lower = text.lowercase(Locale.US)
            val label = when {
                kind.contains("refund") || kind.contains("reimbursement") -> "Refund"
                kind.contains("direct") || kind.contains("payroll") || lower.contains("direct deposit") || lower.contains("payroll") -> "Direct Deposit"
                else -> "Deposit"
            }
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), label, TransactionType.CREDIT, text)
        }
        smsZelleReceived.find(text)?.let { m ->
            val rawMerch = m.groups["merchant"]?.value
            val label = if (!rawMerch.isNullOrBlank()) cleanMerchant(rawMerch) else "Transfer Received"
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), label, TransactionType.CREDIT, text)
        }
        genericDebit.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), "Unknown", TransactionType.DEBIT, text)
        }
        genericCredit.find(text)?.let { m ->
            return ParsedTransaction(parseAmount(m.groups["amount"]!!.value), "Deposit", TransactionType.CREDIT, text)
        }
        return null
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    /**
     * Joins optional notification pieces (title, text, bigText, subText) into a single
     * trimmed sentence separated by spaces, or returns null if everything was blank.
     */
    private fun buildCombined(vararg parts: String?): String? {
        val nonBlank = parts.filterNotNull().map { it.trim() }.filter { it.isNotEmpty() }
        return if (nonBlank.isEmpty()) null else nonBlank.joinToString(separator = " ")
    }

    /**
     * Converts a dollar string like "1,234.50" into a Double (1234.50) by stripping commas.
     */
    private fun parseAmount(raw: String): Double =
        raw.replace(",", "").toDoubleOrNull() ?: 0.0

    /**
     * Scrubs a raw merchant string so "Chase: SQ *STARBUCKS.com on 05/12 using your card"
     * becomes simply "STARBUCKS".
     *
     * Runs a pipeline of cleanups in order:
     * 1. Strips known bank/SMS header prefixes ("FreeMsg:", "Chase:", "Cash App:", etc.).
     * 2. Removes trailing punctuation (".", ",", ";").
     * 3. Strips trailing boilerplate ("was approved", "on 05/12", "card ending in 1234").
     * 4. Strips payment processor tags ("SQ *", "TOAST *", "PAYPAL *"), website endings
     *    (".com", ".net"), and trailing terminal IDs like "*1A2B".
     */
    fun cleanMerchant(raw: String): String {
        return raw.trim()
            .removePrefix("Cash App:")
            .removePrefix("Cash App")
            .removePrefix("Cash Card:")
            .removePrefix("Cash Card")
            .removePrefix("FreeMsg:")
            .removePrefix("FreeMsg")
            .removePrefix("Alert:")
            .removePrefix("Alert")
            .removePrefix("Chase:")
            .removePrefix("Citi:")
            .removePrefix("Citi Alert:")
            .removePrefix("Amex:")
            .removePrefix("Discover:")
            .removePrefix("Capital One:")
            .removePrefix("Wells Fargo:")
            .removePrefix("Navy Federal:")
            .removePrefix("USAA:")
            .removeSuffix(".")
            .removeSuffix(",")
            .removeSuffix(";")
            .replace(Regex("""\s+(?:was\s+)?approved.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+on\s+\d{1,2}/\d{1,2}(?:/\d{2,4})?.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+(?:on|using|with)\s+(?:your\s+)?card.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+card\s+ending.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^(?:SQ|SQUARE|TST|TOAST|SP|SHOPIFY|PAYPAL|PP)\s*\*+\s*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\.(?:com|org|net|io|co|us)\b""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\*[A-Z0-9]*\d[A-Z0-9-]*$""", RegexOption.IGNORE_CASE), "")
            .trim()
    }

    // -----------------------------------------------------------------------
    // Brokerage & Fidelity Trade Parsing
    // -----------------------------------------------------------------------

    // Matches: "Your order to Buy 5 shares of SPY at $500.00" or "Sold 2 AAPL for $400.00"
    private val fidelityTradeRegex1 = Regex(
        """(?:.*?\border\s+(?:to\s+)?(?:was\s+)?(?:executed|filled)[:\s]*)?(?:Your order to\s+)?(?<action>Buy|Bought|Purchased|Sell|Sold)\s+(?<shares>\d+(?:\.\d+)?)\s+(?:shares?\s+of\s+)?(?<ticker>[A-Z]{1,6})\s+(?<prep>at|for|@)\s+\${'$'}(?<amount>[\d,]+(?:\.\d{1,4})?)""",
        RegexOption.IGNORE_CASE
    )

    // Matches: "Order executed: Bought 5 SPY @ $500.00"
    private val fidelityTradeRegex2 = Regex(
        """(?:Order\s+executed:\s+)?(?<action>Bought|Sold|Buy|Sell)\s+(?<shares>\d+(?:\.\d+)?)\s+(?<ticker>[A-Z]{1,6})\s*@\s*\${'$'}(?<price>[\d,]+(?:\.\d{1,4})?)""",
        RegexOption.IGNORE_CASE
    )

    // Matches: "Executed: Buy 5 shares of SPY at $500.00"
    private val fidelityTradeRegex3 = Regex(
        """(?:Executed|Filled)[:\s]+(?<action>Buy|Sell)\s+(?<shares>\d+(?:\.\d+)?)\s+(?:shares?\s+of\s+)?(?<ticker>[A-Z]{1,6})\s*(?:@|at)\s*\${'$'}(?<price>[\d,]+(?:\.\d{1,4})?)""",
        RegexOption.IGNORE_CASE
    )

    // Matches fractional dollar-based orders: "Bought $100.00 of SPY"
    private val fidelityDollarTradeRegex = Regex(
        """(?<action>Bought|Purchased|Sold|Buy|Sell)\s+\${'$'}(?<amount>[\d,]+(?:\.\d{1,2})?)\s+(?:of|in)\s+(?<ticker>[A-Z]{1,6})""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Parses stock and ETF execution alerts from brokerage apps (Fidelity, Schwab,
     * Robinhood, E-Trade, Vanguard, Webull). Returns null for non-brokerage apps.
     */
    fun parseBrokerageTrade(
        packageName: String,
        title: String?,
        text: String?,
        bigText: String? = null,
        subText: String? = null
    ): ParsedBrokerageTrade? {
        // Only run brokerage trade regexes if the sender app is a recognized investment app
        val isSupportedBrokerage = packageName == PACKAGE_FIDELITY ||
            packageName == PACKAGE_FIDELITY_SPIRE ||
            listOf("fidelity", "schwab", "robinhood", "etrade", "vanguard", "webull")
                .any { packageName.contains(it, ignoreCase = true) }
        if (!isSupportedBrokerage) {
            return null
        }
        val combined = buildCombined(title, text, bigText, subText) ?: return null
        return parseBrokerageTradeText(combined)
    }

    /**
     * Runs the brokerage regexes on combined alert text and calculates both
     * `pricePerShare` and `totalAmount`.
     *
     * Note the preposition check:
     * - "Bought 2 SPY **for** $1,000" -> $1,000 is the total, so price/share = $1,000 / 2.
     * - "Bought 2 SPY **at** $500"    -> $500 is the share price, so total = 2 * $500.
     */
    fun parseBrokerageTradeText(text: String): ParsedBrokerageTrade? {
        fidelityTradeRegex1.find(text)?.let { m ->
            val actStr = m.groups["action"]!!.value.uppercase()
            // "Buy", "Bought", "Purchased" all start with B or P -> BUY; otherwise SELL
            val action = if (actStr.startsWith("B") || actStr.startsWith("P")) TradeAction.BUY else TradeAction.SELL
            val shares = m.groups["shares"]!!.value.toDoubleOrNull() ?: 1.0
            val rawAmount = parseAmount(m.groups["amount"]!!.value)
            val prep = m.groups["prep"]?.value?.lowercase() ?: "at"
            val ticker = m.groups["ticker"]!!.value.uppercase()

            val pricePerShare: Double
            val totalAmount: Double
            if (prep == "for" && shares > 0.0) {
                totalAmount = rawAmount
                pricePerShare = totalAmount / shares
            } else {
                pricePerShare = rawAmount
                totalAmount = shares * pricePerShare
            }

            return ParsedBrokerageTrade(ticker, action, shares, pricePerShare, totalAmount, text)
        }

        fidelityTradeRegex2.find(text)?.let { m ->
            val actStr = m.groups["action"]!!.value.uppercase()
            val action = if (actStr.startsWith("B") || actStr.startsWith("P")) TradeAction.BUY else TradeAction.SELL
            val shares = m.groups["shares"]!!.value.toDoubleOrNull() ?: 1.0
            val price = parseAmount(m.groups["price"]!!.value)
            val ticker = m.groups["ticker"]!!.value.uppercase()
            return ParsedBrokerageTrade(ticker, action, shares, price, shares * price, text)
        }

        fidelityTradeRegex3.find(text)?.let { m ->
            val actStr = m.groups["action"]!!.value.uppercase()
            val action = if (actStr.startsWith("B") || actStr.startsWith("P")) TradeAction.BUY else TradeAction.SELL
            val shares = m.groups["shares"]!!.value.toDoubleOrNull() ?: 1.0
            val price = parseAmount(m.groups["price"]!!.value)
            val ticker = m.groups["ticker"]!!.value.uppercase()
            return ParsedBrokerageTrade(ticker, action, shares, price, shares * price, text)
        }

        fidelityDollarTradeRegex.find(text)?.let { m ->
            val actStr = m.groups["action"]!!.value.uppercase()
            val action = if (actStr.startsWith("B") || actStr.startsWith("P")) TradeAction.BUY else TradeAction.SELL
            val totalAmount = parseAmount(m.groups["amount"]!!.value)
            val ticker = m.groups["ticker"]!!.value.uppercase()
            return ParsedBrokerageTrade(ticker, action, 0.0, 0.0, totalAmount, text)
        }

        return null
    }

    /**
     * Extracts a probable dollar amount from unparsed notification text (e.g. "$45.20" -> 45.20).
     * Used when a notification landed in the Unrecognized Inbox so we can still pre-fill
     * the amount box for the user.
     */
    fun extractProbableAmount(text: String): Double? {
        val regex = Regex("""(?:\$|USD\s*)([0-9]{1,3}(?:,[0-9]{3})*(?:\.[0-9]{2})?|[0-9]+(?:\.[0-9]{2})?)""", RegexOption.IGNORE_CASE)
        val match = regex.find(text) ?: return null
        return parseAmount(match.groupValues[1])
    }

    /**
     * Extracts a probable merchant candidate or keywords from unrecognized notification text,
     * taking optional title or package context.
     * Guaranteed to never return "com", package tokens, or generic notification words.
     *
     * Tries 6 strategies in priority order (clean title -> "at/to/from" -> "purchase at" ->
     * short title -> friendly app name -> short text snippet -> "Unknown Merchant").
     */
    fun extractProbableMerchant(text: String, title: String? = null, packageName: String? = null): String {
        // 1. If title is a clean, specific merchant or service name (e.g., "Target", "Starbucks", "Venmo")
        val cleanTitle = title?.trim()?.removeSuffix(":")?.trim().orEmpty()
        if (cleanTitle.length in 2..40 &&
            cleanTitle.lowercase(Locale.US) !in DISALLOWED_MERCHANT_WORDS &&
            !cleanTitle.contains("notification", ignoreCase = true) &&
            !cleanTitle.contains("alert", ignoreCase = true) &&
            !cleanTitle.contains("message", ignoreCase = true) &&
            !cleanTitle.contains(".")
        ) {
            return cleanTitle
        }

        // Clean out package names or "Notification from com.xxx" from the text before pattern matching
        val sanitizedText = text
            .replace(Regex("""(?:notification|alert)\s+from\s+[a-z0-9_\.]+\b""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\b[a-z0-9_]+\.[a-z0-9_]+(?:\.[a-z0-9_]+)+\b""", RegexOption.IGNORE_CASE), "")
            .trim()

        // 2. Look for patterns like "at MERCHANT", "to MERCHANT", "from MERCHANT"
        val atRegex = Regex("""(?:at|to|from)\s+([A-Za-z0-9&'’\s\-]+?)(?:\s*[:\.,]|\s+on|\s+for|\s+\$|\s+with|$)""", RegexOption.IGNORE_CASE)
        val match = atRegex.find(sanitizedText)
        if (match != null) {
            val candidate = match.groupValues[1].trim().trimEnd(':', '.', ',')
            val candLower = candidate.lowercase(Locale.US)
            if (candidate.length in 2..40 && candLower !in DISALLOWED_MERCHANT_WORDS) {
                return cleanMerchant(candidate)
            }
        }

        // 3. Look for "purchase at / charge at"
        val purchaseRegex = Regex("""(?:purchase|charge|spent)\s+(?:at|for|of\s+\$?\d+[\d\.,]*\s+at)\s+([A-Za-z0-9&'’\s\-]+?)(?:\s*[:\.,]|\s+on|\s+for|\s+\$|\s+was|$)""", RegexOption.IGNORE_CASE)
        val pMatch = purchaseRegex.find(sanitizedText)
        if (pMatch != null) {
            val candidate = pMatch.groupValues[1].trim().trimEnd(':', '.', ',')
            val candLower = candidate.lowercase(Locale.US)
            if (candidate.length in 2..40 && candLower !in DISALLOWED_MERCHANT_WORDS) {
                return cleanMerchant(candidate)
            }
        }

        // 4. If title was valid (e.g. "Chase", "Ally Bank"), return it
        if (cleanTitle.length in 2..30 && !cleanTitle.contains(".")) {
            return cleanTitle
        }

        // 5. Friendly app name fallback if packageName is present (e.g., "com.chase.mobile" -> "Mobile")
        if (!packageName.isNullOrBlank()) {
            val appCandidate = packageName.substringAfterLast(".").replaceFirstChar { it.uppercase() }
            if (appCandidate.lowercase(Locale.US) !in DISALLOWED_MERCHANT_WORDS) {
                return appCandidate
            }
        }

        // 6. Safe non-garbage fallback
        val candidateFromText = sanitizedText.take(30).trim()
        if (candidateFromText.isNotBlank() && candidateFromText.lowercase(Locale.US) !in DISALLOWED_MERCHANT_WORDS) {
            return candidateFromText
        }
        return "Unknown Merchant"
    }
}
