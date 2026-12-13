package com.example.financehome.domain

import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.DebtType
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class TransactionSpendingRulesTest {

    private fun createTx(
        id: String = "1",
        amount: Double = 50.0,
        merchant: String = "Merchant",
        category: String = "Shopping",
        type: TransactionType = TransactionType.DEBIT,
        notes: String? = null,
        linkedDebtId: String? = null
    ): Transaction {
        return Transaction(
            id = id,
            amount = amount,
            merchant = merchant,
            category = category,
            type = type,
            source = TransactionSource.MANUAL,
            timestampMillis = System.currentTimeMillis(),
            rawNotificationText = null,
            notes = notes,
            isDiscretionary = true,
            linkedDebtId = linkedDebtId
        )
    }

    @Test
    fun testIsInternalTransfer_identifiesTransfersCorrectly() {
        val transferByCat = createTx(category = "Transfers", merchant = "Account 123")
        assertTrue(transferByCat.isInternalTransfer())

        val transferByMerch = createTx(category = "General", merchant = "Transfer to Savings")
        assertTrue(transferByMerch.isInternalTransfer())

        val wireTransfer = createTx(category = "Other", merchant = "Wire Transfer Out")
        assertTrue(wireTransfer.isInternalTransfer())

        val transferByNote = createTx(category = "Other", merchant = "Bank", notes = "internal transfer between accounts")
        assertTrue(transferByNote.isInternalTransfer())

        val normalSpend = createTx(category = "Groceries", merchant = "Trader Joe's")
        assertFalse(normalSpend.isInternalTransfer())
    }

    @Test
    fun testIsCreditCardOrDebtPayment_identifiesDebtPayments() {
        val linkedDebt = createTx(merchant = "Chase", linkedDebtId = "debt_1")
        assertTrue(linkedDebt.isCreditCardOrDebtPayment())

        val cardPaymentByCat = createTx(category = "Credit Card Payment", merchant = "Chase")
        assertTrue(cardPaymentByCat.isCreditCardOrDebtPayment())

        val amexPayment = createTx(category = "Finance", merchant = "Amex Payment Autopay")
        assertTrue(amexPayment.isCreditCardOrDebtPayment())

        val paymentThankYou = createTx(category = "Bills", merchant = "ONLINE PAYMENT - THANK YOU")
        assertTrue(paymentThankYou.isCreditCardOrDebtPayment())

        val normalSpend = createTx(category = "Entertainment", merchant = "AMC Theatres")
        assertFalse(normalSpend.isCreditCardOrDebtPayment())
    }

    @Test
    fun testIsRefundOrCredit_identifiesCredits() {
        val creditTx = createTx(type = TransactionType.CREDIT, merchant = "Employer", category = "Income")
        assertTrue(creditTx.isRefundOrCredit())

        val refundDebit = createTx(type = TransactionType.DEBIT, category = "Refund", merchant = "Target")
        assertTrue(refundDebit.isRefundOrCredit())

        val returnMerch = createTx(type = TransactionType.DEBIT, category = "Shopping", merchant = "Return Credit Amazon")
        assertTrue(returnMerch.isRefundOrCredit())

        val normalSpend = createTx(type = TransactionType.DEBIT, category = "Shopping", merchant = "Target")
        assertFalse(normalSpend.isRefundOrCredit())
    }

    @Test
    fun testIsQualifiedSpending_filtersCorrectly() {
        // Normal consumer spending
        val groceryTx = createTx(category = "Groceries", merchant = "Kroger", type = TransactionType.DEBIT)
        assertTrue(groceryTx.isQualifiedSpending())

        val diningTx = createTx(category = "Dining", merchant = "Chipotle", type = TransactionType.DEBIT)
        assertTrue(diningTx.isQualifiedSpending())

        // Exclusions:
        // 1. Credit transactions (income/deposit)
        val incomeTx = createTx(type = TransactionType.CREDIT, category = "Income", merchant = "Work")
        assertFalse(incomeTx.isQualifiedSpending())

        // 2. Internal transfers
        val transferTx = createTx(category = "Transfers", merchant = "Bank Transfer", type = TransactionType.DEBIT)
        assertFalse(transferTx.isQualifiedSpending())

        // 3. Credit card / debt payments
        val ccPaymentTx = createTx(category = "Credit Card Payment", merchant = "Discover", type = TransactionType.DEBIT)
        assertFalse(ccPaymentTx.isQualifiedSpending())

        val linkedDebtTx = createTx(category = "Other", merchant = "Auto Loan Payment", linkedDebtId = "debt_car", type = TransactionType.DEBIT)
        assertFalse(linkedDebtTx.isQualifiedSpending())

        // 4. Refunds
        val refundTx = createTx(category = "Refund", merchant = "Store", type = TransactionType.DEBIT)
        assertFalse(refundTx.isQualifiedSpending())
    }

    @Test
    fun testDefensiveNullAndCorruptedFields_doesNotCrash() {
        val tx = createTx(category = "Groceries", merchant = "Store", type = TransactionType.DEBIT)

        // Simulate SQLite Room mapping where String field was NULL in the database
        try {
            val merchantField = Transaction::class.java.getDeclaredField("merchant")
            merchantField.isAccessible = true
            merchantField.set(tx, null)

            val categoryField = Transaction::class.java.getDeclaredField("category")
            categoryField.isAccessible = true
            categoryField.set(tx, null)
        } catch (_: Exception) {
            // If reflection restricted, continue
        }

        // None of these should throw NullPointerException!
        assertNotNull(tx.isInternalTransfer())
        assertNotNull(tx.isCreditCardOrDebtPayment())
        assertNotNull(tx.isRefundOrCredit())
        assertNotNull(tx.isQualifiedSpending())
    }

    @Test
    fun testRestitutionAndOtherNonCardDebtsCountInSpendingAndAnalytics_creditCardsStayExcluded() {
        val restitutionDebt = Debt(
            id = "debt_restitution",
            name = "Restitution",
            originalBalance = 5000.0,
            currentBalance = 4500.0,
            apr = 0.0,
            minimumPayment = 500.0,
            type = DebtType.OTHER,
            createdAtMillis = 1L
        )
        val visaDebt = Debt(
            id = "debt_visa",
            name = "Visa Card",
            originalBalance = 2000.0,
            currentBalance = 1800.0,
            apr = 0.19,
            minimumPayment = 50.0,
            type = DebtType.CREDIT_CARD,
            createdAtMillis = 1L
        )
        val debtsById = mapOf(restitutionDebt.id to restitutionDebt, visaDebt.id to visaDebt)

        val restitutionTx = createTx(
            id = "tx_rest",
            amount = 500.0,
            merchant = "Payment: Restitution",
            category = "Debts",
            linkedDebtId = restitutionDebt.id
        )
        val feeTx = createTx(
            id = "tx_fee",
            amount = 17.50,
            merchant = "Payment Fee (Restitution)",
            category = "Fees",
            linkedDebtId = null
        )
        val cardTx = createTx(
            id = "tx_card",
            amount = 200.0,
            merchant = "Payment: Visa Card",
            category = "Debt Payment",
            linkedDebtId = visaDebt.id
        )

        assertTrue(restitutionTx.isQualifiedSpending(debtsById))
        assertTrue(feeTx.isQualifiedSpending(debtsById))
        assertFalse(cardTx.isQualifiedSpending(debtsById))

        val report = AnalyticsEngine.generateReport(
            transactions = listOf(restitutionTx, feeTx, cardTx),
            period = AnalyticsPeriod.THIS_MONTH,
            today = LocalDate.now(),
            debts = listOf(restitutionDebt, visaDebt)
        )
        assertEquals(517.50, report.cashFlow.totalExpense, 0.01)
        assertEquals(500.0, report.categorySlices.first { it.category == "Debts" }.amount, 0.01)
        assertEquals(17.50, report.categorySlices.first { it.category == "Fees" }.amount, 0.01)
        assertFalse(report.categorySlices.any { it.category == "Debt Payment" })
    }

    @Test
    fun testPayrollDepositsAndLegacyCreditsDoNotCountAsRefunds_explicitRefundsDo() {
        val paycheckCredit = createTx(
            id = "tx_pay",
            amount = 1500.0,
            merchant = "Employer Payroll",
            category = "Income",
            type = TransactionType.CREDIT
        )
        val directDepositUnknownCat = createTx(
            id = "tx_dd",
            amount = 1500.0,
            merchant = "Direct Deposit",
            category = "Uncategorized",
            type = TransactionType.CREDIT
        )
        val legacyDepositCredit = createTx(
            id = "tx_legacy",
            amount = 500.0,
            merchant = "Deposit / Refund",
            category = "Uncategorized",
            type = TransactionType.CREDIT
        )
        val actualRefundCredit = createTx(
            id = "tx_refund",
            amount = 65.0,
            merchant = "Expense Reimbursement",
            category = "Refund",
            type = TransactionType.CREDIT
        )

        assertTrue(paycheckCredit.isPayrollOrIncomeDeposit())
        assertFalse(paycheckCredit.isExplicitRefundOrReimbursement())
        assertTrue(directDepositUnknownCat.isPayrollOrIncomeDeposit())
        assertFalse(directDepositUnknownCat.isExplicitRefundOrReimbursement())
        assertFalse(legacyDepositCredit.isExplicitRefundOrReimbursement())
        assertFalse(actualRefundCredit.isPayrollOrIncomeDeposit())
        assertTrue(actualRefundCredit.isExplicitRefundOrReimbursement())
    }
}
