package com.example.financehome.domain

import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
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
}
