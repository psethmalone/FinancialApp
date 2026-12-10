package com.example.financehome.data.repository

import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.BillRecurrence
import com.example.financehome.data.model.CategoryRule
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.DebtType
import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.data.model.TravelWeekEntity
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.RefundableStatus
import com.example.financehome.domain.SpendingAlertConfig
import com.example.financehome.domain.TravelBonusMode
import com.example.financehome.domain.TravelInfoType
import com.example.financehome.domain.TravelPayConfig
import com.example.financehome.domain.WageConfig
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DataBackupDataTest {

    private val gson: Gson = GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create()

    @Test
    fun testAppBackupData_serializationAndDeserialization() {
        val original = AppBackupData(
            version = 1,
            timestampMillis = 1700000000000L,
            transactions = listOf(
                Transaction(
                    id = "tx-1",
                    amount = 45.50,
                    merchant = "Trader Joe's",
                    category = "Groceries",
                    type = TransactionType.DEBIT,
                    source = TransactionSource.NOTIFICATION,
                    timestampMillis = 1700000000000L,
                    rawNotificationText = "Card spent at Trader Joe's",
                    notes = "Weekly grocery run",
                    isDiscretionary = false
                )
            ),
            bills = listOf(
                Bill(
                    id = "bill-1",
                    name = "Electric & Power",
                    amount = 115.0,
                    dueDayOfMonth = 15,
                    category = "Utilities",
                    recurrence = BillRecurrence.MONTHLY
                )
            ),
            debts = listOf(
                Debt(
                    id = "debt-1",
                    name = "Chase Sapphire",
                    originalBalance = 1500.0,
                    currentBalance = 1200.0,
                    apr = 0.2499,
                    minimumPayment = 45.0,
                    type = DebtType.CREDIT_CARD,
                    createdAtMillis = 1700000000000L
                )
            ),
            categoryRules = listOf(
                CategoryRule(
                    id = "rule-1",
                    keyword = "trader joe's",
                    category = "Groceries",
                    isDiscretionary = false
                )
            ),
            paycheckConfig = PaycheckConfig(
                frequency = PayFrequency.BI_WEEKLY,
                typicalTakeHomePay = 2100.0,
                anchorPayDateEpochDay = 19700L
            ),
            currentCashBalance = 3450.0,
            wageConfig = WageConfig(
                hourlyWage = 30.0,
                standardWeeklyHours = 40.0
            ),
            spendingAlertConfig = SpendingAlertConfig(
                isAlertsEnabled = true,
                lowCushionThreshold = 150.0
            ),
            monitoredPackages = setOf("com.chase.sig.android", "com.squareup.cash"),
            smsKeywords = setOf("chase", "card", "purchase"),
            isSmsEnabled = true,
            hasCompletedOnboarding = true,
            travelPayConfig = TravelPayConfig(dailyPerDiemRate = 75.0, weeklyBonusRate = 60.0),
            travelWeeks = listOf(
                TravelWeekEntity(
                    id = "tw-1",
                    weekStartEpochDay = 20000L,
                    weekLabel = "Oct 7 – Oct 13",
                    daysOut = 4,
                    perDiemDailyRate = 75.0,
                    weeklyBonusRate = 60.0,
                    bonusMode = TravelBonusMode.PER_DAY_OUT.name,
                    targetDaysForFullBonus = 5
                )
            ),
            refundableExpenses = listOf(
                RefundableExpenseEntity(
                    id = "re-1",
                    merchant = "Delta",
                    amount = 350.0,
                    category = "Airfare",
                    tripName = "Chicago",
                    expenseDateMillis = 1700000000000L,
                    status = RefundableStatus.SUBMITTED,
                    yardNumber = "412",
                    confirmationCode = "DL999X",
                    ticketNumber = "0062345678901"
                )
            ),
            travelInfoRecords = listOf(
                TravelInfoRecordEntity(
                    id = "ti-1",
                    recordType = TravelInfoType.FLIGHT.name,
                    title = "ORD -> DFW",
                    providerName = "Delta Air Lines",
                    confirmationCode = "DL999X",
                    ticketNumber = "0062345678901",
                    travelDateText = "Nov 12",
                    secondaryDetails = "Seat 14A",
                    isPinned = true,
                    tripName = "Chicago",
                    yardNumber = "412"
                )
            )
        )

        val json = gson.toJson(original)
        assertNotNull(json)
        assertTrue(json.contains("Trader Joe's"))
        assertTrue(json.contains("Electric & Power"))

        val restored = gson.fromJson(json, AppBackupData::class.java)
        assertNotNull(restored)
        assertEquals(1, restored.version)
        assertEquals(1, restored.transactions.size)
        assertEquals("Trader Joe's", restored.transactions[0].merchant)
        assertEquals(45.50, restored.transactions[0].amount, 0.001)
        assertEquals(1, restored.bills.size)
        assertEquals("Electric & Power", restored.bills[0].name)
        assertEquals(1, restored.debts.size)
        assertEquals(1200.0, restored.debts[0].currentBalance, 0.001)
        assertEquals(1, restored.categoryRules.size)
        assertEquals(PayFrequency.BI_WEEKLY, restored.paycheckConfig?.frequency)
        assertEquals(2100.0, restored.paycheckConfig?.typicalTakeHomePay ?: 0.0, 0.001)
        assertEquals(3450.0, restored.currentCashBalance, 0.001)
        assertEquals(30.0, restored.wageConfig?.hourlyWage ?: 0.0, 0.001)
        assertEquals(150.0, restored.spendingAlertConfig?.lowCushionThreshold ?: 0.0, 0.001)
        assertTrue(restored.monitoredPackages.contains("com.chase.sig.android"))
        assertTrue(restored.hasCompletedOnboarding)
        assertEquals(75.0, restored.travelPayConfig?.dailyPerDiemRate ?: 0.0, 0.001)
        assertEquals(1, restored.travelWeeks.size)
        assertEquals(1, restored.refundableExpenses.size)
        assertEquals("412", restored.refundableExpenses.firstOrNull()?.yardNumber)
        assertEquals("0062345678901", restored.travelInfoRecords.firstOrNull()?.ticketNumber)
        assertEquals("Chicago", restored.travelInfoRecords.firstOrNull()?.tripName)
        assertEquals("412", restored.travelInfoRecords.firstOrNull()?.yardNumber)
    }

    @Test
    fun testAppBackupData_extendedTablesAndGoalsRoundTrip() {
        val original = AppBackupData(
            version = 2,
            payoffStrategy = "SNOWBALL",
            extraPayoffBudget = 250.0,
            emergencyFundGoal = 7500.0,
            requireDollarSignForSms = false,
            customCategories = listOf(
                com.example.financehome.domain.CustomCategory(
                    name = "Pets",
                    icon = "🐾",
                    defaultIsDiscretionary = false
                )
            ),
            receiptFilesBase64 = mapOf("receipt_1.jpg" to "AQIDBA=="),
            receiptItems = listOf(
                com.example.financehome.data.model.ReceiptItem(
                    id = "ri-1",
                    transactionId = "tx-1",
                    name = "Organic Milk",
                    price = 4.29,
                    quantity = 1.0
                )
            ),
            billOccurrences = listOf(
                com.example.financehome.data.model.BillOccurrenceEntity(
                    billId = "bill-1",
                    dueDateEpochDay = 20000L,
                    isPaid = true,
                    paidDateEpochDay = 20000L,
                    amount = 115.0
                )
            )
        )
        val restored = gson.fromJson(gson.toJson(original), AppBackupData::class.java)
        assertEquals(2, restored.version)
        assertEquals("SNOWBALL", restored.payoffStrategy)
        assertEquals(250.0, restored.extraPayoffBudget ?: 0.0, 0.01)
        assertEquals(7500.0, restored.emergencyFundGoal ?: 0.0, 0.01)
        assertEquals(false, restored.requireDollarSignForSms)
        assertEquals(1, restored.customCategories.size)
        assertEquals("Pets", restored.customCategories.first().name)
        assertEquals("🐾", restored.customCategories.first().icon)
        assertEquals("AQIDBA==", restored.receiptFilesBase64["receipt_1.jpg"])
        assertEquals(1, restored.receiptItems.size)
        assertEquals(1, restored.billOccurrences.size)
    }
}
