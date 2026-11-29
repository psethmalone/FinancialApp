package com.example.financehome.domain

import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import java.util.Locale

/**
 * Shared transaction inclusion & classification rules to prevent spending drift
 * across DashboardViewModel, AnalyticsEngine, PaycheckCalculator, and TransactionsScreen.
 */

private val TRANSFER_CATEGORIES = setOf(
    "transfers", "transfer", "internal transfer", "wire transfer", "account transfer"
)

private val CREDIT_CARD_PAYMENT_CATEGORIES = setOf(
    "credit card payment", "credit card payments", "card payment", "debt payment"
)

private val REFUND_CATEGORIES = setOf(
    "refund", "refunds", "return", "returns", "reimbursement", "reimbursements"
)

/**
 * Checks if a transaction represents an internal transfer between accounts.
 */
fun Transaction.isInternalTransfer(): Boolean {
    val cat = this.category.trim().lowercase(Locale.US)
    if (cat in TRANSFER_CATEGORIES) return true

    val merch = this.merchant.trim().lowercase(Locale.US)
    if (merch.contains("transfer to") ||
        merch.contains("transfer from") ||
        merch.contains("internal transfer") ||
        merch.contains("account transfer") ||
        merch.contains("wire transfer") ||
        merch.contains("funds transfer") ||
        merch.contains("bank transfer") ||
        merch.contains("transfer between")
    ) {
        return true
    }

    val note = this.notes?.trim()?.lowercase(Locale.US) ?: ""
    return note.contains("internal transfer") || note.contains("transfer between accounts")
}

/**
 * Checks if a transaction represents a credit card or debt payoff transfer.
 */
fun Transaction.isCreditCardOrDebtPayment(): Boolean {
    if (this.linkedDebtId != null) return true

    val cat = this.category.trim().lowercase(Locale.US)
    if (cat in CREDIT_CARD_PAYMENT_CATEGORIES) return true

    val merch = this.merchant.trim().lowercase(Locale.US)
    if (merch.contains("credit card payment") ||
        merch.contains("card payment") ||
        merch.contains("payment - thank you") ||
        merch.contains("payment thank you") ||
        merch.contains("online payment - thank you") ||
        merch.contains("autopay payment") ||
        merch.contains("citi card payment") ||
        merch.contains("chase card payment") ||
        merch.contains("discover card payment") ||
        merch.contains("amex payment") ||
        merch.contains("capital one payment")
    ) {
        return true
    }

    val note = this.notes?.trim()?.lowercase(Locale.US) ?: ""
    return note.contains("credit card payment") ||
            note.contains("debt payment") ||
            note.contains("debt minimum payment")
}

/**
 * Checks if a transaction represents a refund, return credit, or reimbursement.
 */
fun Transaction.isRefundOrCredit(): Boolean {
    if (this.type == TransactionType.CREDIT) return true

    val cat = this.category.trim().lowercase(Locale.US)
    if (cat in REFUND_CATEGORIES) return true

    val merch = this.merchant.trim().lowercase(Locale.US)
    return merch.contains("refund") || merch.contains("return credit") || merch.contains("reimbursement")
}

/**
 * Determines whether this transaction is a qualified outbound consumer expense.
 *
 * Excludes:
 * 1. Internal transfers between the user's accounts
 * 2. Credit card and loan balance payments (to prevent double counting purchases)
 * 3. Inbound credits and refunds
 */
fun Transaction.isQualifiedSpending(): Boolean {
    if (this.type != TransactionType.DEBIT) return false
    if (this.isInternalTransfer()) return false
    if (this.isCreditCardOrDebtPayment()) return false
    if (this.isRefundOrCredit()) return false
    return true
}
