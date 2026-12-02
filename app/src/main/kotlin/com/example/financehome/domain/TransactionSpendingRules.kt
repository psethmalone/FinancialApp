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
fun Transaction.isInternalTransfer(): Boolean = try {
    val cat = (this.category as String?).orEmpty().trim().lowercase(Locale.US)
    if (cat in TRANSFER_CATEGORIES) {
        true
    } else {
        val merch = (this.merchant as String?).orEmpty().trim().lowercase(Locale.US)
        if (merch.contains("transfer to") ||
            merch.contains("transfer from") ||
            merch.contains("internal transfer") ||
            merch.contains("account transfer") ||
            merch.contains("wire transfer") ||
            merch.contains("funds transfer") ||
            merch.contains("bank transfer") ||
            merch.contains("transfer between")
        ) {
            true
        } else {
            val note = (this.notes as String?).orEmpty().trim().lowercase(Locale.US)
            note.contains("internal transfer") || note.contains("transfer between accounts")
        }
    }
} catch (_: Throwable) {
    false
}

/**
 * Checks if a transaction represents a credit card or debt payoff transfer.
 */
fun Transaction.isCreditCardOrDebtPayment(): Boolean = try {
    if (!this.linkedDebtId.isNullOrBlank()) {
        true
    } else {
        val cat = (this.category as String?).orEmpty().trim().lowercase(Locale.US)
        if (cat in CREDIT_CARD_PAYMENT_CATEGORIES) {
            true
        } else {
            val merch = (this.merchant as String?).orEmpty().trim().lowercase(Locale.US)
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
                true
            } else {
                val note = (this.notes as String?).orEmpty().trim().lowercase(Locale.US)
                note.contains("credit card payment") ||
                        note.contains("debt payment") ||
                        note.contains("debt minimum payment")
            }
        }
    }
} catch (_: Throwable) {
    false
}

/**
 * Checks if a transaction represents a refund, return credit, or reimbursement.
 */
fun Transaction.isRefundOrCredit(): Boolean = try {
    if ((this.type as TransactionType?) == TransactionType.CREDIT) {
        true
    } else {
        val cat = (this.category as String?).orEmpty().trim().lowercase(Locale.US)
        if (cat in REFUND_CATEGORIES) {
            true
        } else {
            val merch = (this.merchant as String?).orEmpty().trim().lowercase(Locale.US)
            merch.contains("refund") || merch.contains("return credit") || merch.contains("reimbursement")
        }
    }
} catch (_: Throwable) {
    false
}

/**
 * Checks if a transaction is flagged as a refundable/reimbursable work expense.
 */
fun Transaction.isWorkReimbursable(): Boolean = try {
    (this.isReimbursable as Boolean?) == true
} catch (_: Throwable) {
    false
}

/**
 * Determines whether this transaction is a qualified outbound consumer expense.
 *
 * Excludes:
 * 1. Internal transfers between the user's accounts
 * 2. Credit card and loan balance payments (to prevent double counting purchases)
 * 3. Inbound credits and refunds
 * 4. Reimbursable company/travel expenses (tracked separately in Work Travel)
 */
fun Transaction.isQualifiedSpending(): Boolean = try {
    if ((this.type as TransactionType?) != TransactionType.DEBIT) {
        false
    } else if (this.isInternalTransfer()) {
        false
    } else if (this.isCreditCardOrDebtPayment()) {
        false
    } else if (this.isWorkReimbursable()) {
        false
    } else {
        !this.isRefundOrCredit()
    }
} catch (_: Throwable) {
    false
}
