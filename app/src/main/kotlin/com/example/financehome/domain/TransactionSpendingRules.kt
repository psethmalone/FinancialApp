/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file is the app's "What Counts as Real Spending?" rulebook. Not every dollar leaving
 * your checking account is actual shopping or bills—for example, moving money from Checking to
 * Savings ("internal transfer"), paying off a credit card bill (the purchases were already counted
 * when you swiped the card!), getting a refund, or paying a work-reimbursable travel expense.
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Before this shared rulebook existed, different screens (Analytics vs. Dashboard vs. Transactions)
 * could disagree on how much you spent! Putting these extension functions in `domain` guarantees
 * every screen and calculator uses the exact same spending and transfer exclusion rules.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - `AnalyticsEngine` calls `isQualifiedSpending()` and `isInternalTransfer()` for charts and net savings.
 * - `CashBufferCalculator` calls `isInternalTransfer()` so moving money between your own accounts
 *   doesn't falsely inflate or shrink your total cash buffer.
 * - `PaycheckCalculator` calls `isQualifiedSpending()`, `isInternalTransfer()`, `isWorkReimbursable()`,
 *   and `isRefundOrCredit()` when computing Safe-to-Spend and Monthly Income Breakdowns.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Adding extra bank-statement phrases to `TRANSFER_CATEGORIES`, `CREDIT_CARD_PAYMENT_CATEGORIES`,
 *   or `REFUND_CATEGORIES` if your bank uses a slightly different label.
 * - LEAVE ALONE: Function names, return types, and the exclusion order in `isQualifiedSpending()`.
 */
package com.example.financehome.domain

import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.DebtType
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import java.util.Locale

/**
 * Shared transaction inclusion & classification rules to prevent spending drift
 * across DashboardViewModel, AnalyticsEngine, PaycheckCalculator, and TransactionsScreen.
 */

// Exact category names (lowercased) that indicate money moved between the user's own accounts.
private val TRANSFER_CATEGORIES = setOf(
    "transfers", "transfer", "internal transfer", "wire transfer", "account transfer"
)

// Exact category names (lowercased) that indicate paying down a credit card or loan balance.
private val CREDIT_CARD_PAYMENT_CATEGORIES = setOf(
    "credit card payment", "credit card payments", "card payment", "debt payment"
)

// Exact category names (lowercased) that represent money returned to the user.
private val REFUND_CATEGORIES = setOf(
    "refund", "refunds", "return", "returns", "reimbursement", "reimbursements"
)

// Exact category names (lowercased) that represent wages, payroll, or direct-deposit income.
private val INCOME_OR_PAYROLL_CATEGORIES = setOf(
    "income", "paycheck", "payroll", "salary", "direct deposit", "wages", "deposit"
)

/**
 * Checks if a [Transaction] represents an internal transfer between the user's own accounts
 * (e.g., Checking -> Savings). Transfers are excluded from both income and spending so moving
 * your own money doesn't look like earning or losing money.
 *
 * Checks category first, then common bank merchant phrases, then notes.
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
    // Defensive catch: if any field is unexpectedly malformed, fail safely as non-transfer.
    false
}

/**
 * Checks if a [Transaction] represents a credit card payment or debt payoff transfer.
 *
 * WHY WE EXCLUDE THIS FROM QUALIFIED SPENDING:
 * When you buy groceries on a credit card, that counts as spending once. When you later pay
 * the credit card bill from checking, counting that payment too would double-count the expense!
 */
fun Transaction.isCreditCardOrDebtPayment(): Boolean = try {
    // 1. If the user explicitly linked this transaction to a Debt account, it's a debt payment.
    if (!this.linkedDebtId.isNullOrBlank()) {
        true
    } else {
        // 2. Check the category name.
        val cat = (this.category as String?).orEmpty().trim().lowercase(Locale.US)
        if (cat in CREDIT_CARD_PAYMENT_CATEGORIES) {
            true
        } else {
            // 3. Check well-known bank statement phrases for card autopay / thank-you payments.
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
                // 4. Finally check user notes.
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
 * Checks if a [Transaction] represents a refund, return credit, or reimbursement.
 * Any `CREDIT` (money coming in) or refund-tagged entry returns `true` so it won't be counted
 * as outbound spending.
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
 * Returns `true` if this `CREDIT` transaction is payroll, direct deposit, or regular wage income
 * (NOT an expense refund or work reimbursement). Used so paychecks deposited into checking are
 * never mistakenly summed into "Received Refunds & Reimbursements".
 */
fun Transaction.isPayrollOrIncomeDeposit(): Boolean = try {
    if ((this.type as TransactionType?) != TransactionType.CREDIT || this.isInternalTransfer()) {
        false
    } else if (this.isWorkReimbursable() || !(this.linkedTravelExpenseId as String?).isNullOrBlank()) {
        false
    } else {
        val cat = (this.category as String?).orEmpty().trim().lowercase(Locale.US)
        if (cat in INCOME_OR_PAYROLL_CATEGORIES) {
            true
        } else {
            val merch = (this.merchant as String?).orEmpty().trim().lowercase(Locale.US)
            val note = (this.notes as String?).orEmpty().trim().lowercase(Locale.US)
            merch.contains("direct deposit") ||
                merch.contains("payroll") ||
                merch.contains("paycheck") ||
                merch.contains("salary") ||
                merch.contains("employer deposit") ||
                merch.contains("ach credit") ||
                merch.contains("ach deposit") ||
                note.contains("direct deposit") ||
                note.contains("payroll") ||
                note.contains("paycheck") ||
                note.contains("auto-added") ||
                note.contains("expected paycheck")
        }
    }
} catch (_: Throwable) {
    false
}

/**
 * Returns `true` ONLY when a transaction is an explicit refund, return credit, or work expense
 * reimbursement (NOT an ordinary `CREDIT` paycheck/deposit).
 */
fun Transaction.isExplicitRefundOrReimbursement(): Boolean = try {
    if (this.isInternalTransfer() || this.isPayrollOrIncomeDeposit()) {
        false
    } else {
        val linkedExp = (this.linkedTravelExpenseId as String?).isNullOrBlank().not()
        if (this.isWorkReimbursable() || linkedExp) {
            true
        } else {
            val merch = (this.merchant as String?).orEmpty().trim().lowercase(Locale.US)
            if (merch == "deposit / refund") {
                // Legacy parser label used on generic deposits; do not treat as a work refund unless flagged above.
                false
            } else {
                val cat = (this.category as String?).orEmpty().trim().lowercase(Locale.US)
                val note = (this.notes as String?).orEmpty().trim().lowercase(Locale.US)
                (cat in REFUND_CATEGORIES) ||
                    merch.contains("refund") ||
                    merch.contains("return credit") ||
                    merch.contains("reimburs") ||
                    merch.contains("expense report") ||
                    note.contains("refund") ||
                    note.contains("reimburs")
            }
        }
    }
} catch (_: Throwable) {
    false
}

/**
 * Checks if a [Transaction] is flagged as a refundable/reimbursable work expense
 * (such as a company-reimbursed hotel, flight, or gas purchase).
 */
fun Transaction.isWorkReimbursable(): Boolean = try {
    (this.isReimbursable as Boolean?) == true
} catch (_: Throwable) {
    false
}

/**
 * Determines whether this [Transaction] is a qualified outbound consumer expense.
 *
 * Calls [isInternalTransfer], [isCreditCardOrDebtPayment], [isWorkReimbursable], and
 * [isRefundOrCredit] so every screen applies the exact same 5-step filter:
 * 1. Must be a `DEBIT` (money leaving, not money arriving)
 * 2. Not an internal transfer between the user's accounts
 * 3. Not a credit card or loan balance payment (prevents double counting purchases)
 * 4. Not a reimbursable company/travel expense (tracked separately in Work Travel)
 * 5. Not a refund or return credit
 */
fun Transaction.isQualifiedSpending(): Boolean = isQualifiedSpending(emptyMap())

/**
 * Determines whether this [Transaction] is a qualified outbound consumer expense using [debtsById]
 * so credit-card payoffs (already counted at swipe time) remain excluded while non-credit-card
 * debt payments (such as restitution, auto loans, mortgages, and personal loans) count cleanly
 * in Analytics charts and spending totals—just like recurring bills.
 */
fun Transaction.isQualifiedSpending(debtsById: Map<String, Debt>): Boolean = try {
    if ((this.type as TransactionType?) != TransactionType.DEBIT) {
        false
    } else if (this.isInternalTransfer()) {
        false
    } else if (this.isExcludedCreditCardPayment(debtsById)) {
        false
    } else if (this.isWorkReimbursable()) {
        false
    } else {
        !this.isRefundOrCredit()
    }
} catch (_: Throwable) {
    false
}

/**
 * Checks whether this debit should be excluded as a credit-card payoff transfer.
 * Non-credit-card debts (`LOAN`, `MORTGAGE`, `OTHER` like Restitution) are NOT double-counted
 * credit swipes, so when [debtsById] identifies them, they remain qualified spending.
 */
fun Transaction.isExcludedCreditCardPayment(debtsById: Map<String, Debt>): Boolean = try {
    val debtId = this.linkedDebtId
    if (!debtId.isNullOrBlank()) {
        val linkedDebt = debtsById[debtId]
        // Include Loans, Mortgages, and Other debts (e.g. Restitution); exclude Credit Cards (or unknown when map empty).
        linkedDebt == null || linkedDebt.type == DebtType.CREDIT_CARD
    } else {
        this.isCreditCardOrDebtPayment()
    }
} catch (_: Throwable) {
    false
}
