package com.example.financehome.service

import com.example.financehome.data.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationParserTest {

    private val parser = NotificationParser()

    @Test
    fun testCashApp_youPaidToMerchant() {
        val result = parser.parse(
            packageName = "com.squareup.cash",
            title = "Cash App",
            text = "You paid $12.50 to McDonald's"
        )

        assertNotNull(result)
        assertEquals(12.50, result!!.amount, 0.001)
        assertEquals("McDonald's", result.merchant)
        assertEquals(TransactionType.DEBIT, result.type)
    }

    @Test
    fun testCashApp_youPaidMerchantDirect() {
        val result = parser.parse(
            packageName = "com.squareup.cash",
            title = "Cash App",
            text = "You paid McDonald's $12.50"
        )

        assertNotNull(result)
        assertEquals(12.50, result!!.amount, 0.001)
        assertEquals("McDonald's", result.merchant)
        assertEquals(TransactionType.DEBIT, result.type)
    }

    @Test
    fun testCashApp_cardPurchase() {
        val result = parser.parse(
            packageName = "com.squareup.cash",
            title = "Cash Card",
            text = "Cash Card purchase: $24.99 at Target"
        )

        assertNotNull(result)
        assertEquals(24.99, result!!.amount, 0.001)
        assertEquals("Target", result.merchant)
        assertEquals(TransactionType.DEBIT, result.type)
    }

    @Test
    fun testCashApp_approvedAt() {
        val result = parser.parse(
            packageName = "com.squareup.cash",
            title = "Cash App",
            text = "Approved: $8.50 at Chipotle"
        )

        assertNotNull(result)
        assertEquals(8.50, result!!.amount, 0.001)
        assertEquals("Chipotle", result.merchant)
        assertEquals(TransactionType.DEBIT, result.type)
    }

    @Test
    fun testCashApp_spentWithCashCard() {
        val result = parser.parse(
            packageName = "com.squareup.cash",
            title = "Cash Card",
            text = "You spent $32.00 with your Cash Card at Kroger"
        )

        assertNotNull(result)
        assertEquals(32.00, result!!.amount, 0.001)
        assertEquals("Kroger", result.merchant)
        assertEquals(TransactionType.DEBIT, result.type)
    }

    @Test
    fun testCashApp_receivedMoney() {
        val result = parser.parse(
            packageName = "com.squareup.cash",
            title = "Cash App",
            text = "$50.00 from John Doe"
        )

        assertNotNull(result)
        assertEquals(50.00, result!!.amount, 0.001)
        assertEquals("John Doe", result.merchant)
        assertEquals(TransactionType.CREDIT, result.type)
    }

    @Test
    fun testCashApp_senderSentYou() {
        val result = parser.parse(
            packageName = "com.squareup.cash",
            title = "Cash App",
            text = "Alex sent you $25.00"
        )

        assertNotNull(result)
        assertEquals(25.00, result!!.amount, 0.001)
        assertEquals("Alex", result.merchant)
        assertEquals(TransactionType.CREDIT, result.type)
    }

    @Test
    fun testCashApp_bigTextExtraction() {
        val result = parser.parse(
            packageName = "com.squareup.cash",
            title = "Cash App",
            text = null,
            bigText = "You paid $14.20 to Wendy's"
        )

        assertNotNull(result)
        assertEquals(14.20, result!!.amount, 0.001)
        assertEquals("Wendy's", result.merchant)
        assertEquals(TransactionType.DEBIT, result.type)
    }

    @Test
    fun testAlly_debitCardTransaction() {
        val result = parser.parse(
            packageName = "com.ally.mobile",
            title = "Debit Card Alert",
            text = "A $45.00 transaction was made using your Ally Bank Debit Card at WALMART"
        )

        assertNotNull(result)
        assertEquals(45.00, result!!.amount, 0.001)
        assertEquals("WALMART", result.merchant)
        assertEquals(TransactionType.DEBIT, result.type)
    }

    @Test
    fun testAlly_debitPurchaseAt() {
        val result = parser.parse(
            packageName = "com.ally.mobile",
            title = "Card Alert",
            text = "Debit card purchase of $55.00 at Costco"
        )

        assertNotNull(result)
        assertEquals(55.00, result!!.amount, 0.001)
        assertEquals("Costco", result.merchant)
        assertEquals(TransactionType.DEBIT, result.type)
    }

    @Test
    fun testAlly_directDeposit() {
        val result = parser.parse(
            packageName = "com.ally.mobile",
            title = "Account Alert",
            text = "A direct deposit of $1,250.00 has posted"
        )

        assertNotNull(result)
        assertEquals(1250.00, result!!.amount, 0.001)
        assertEquals(TransactionType.CREDIT, result.type)
    }

    @Test
    fun testAlly_balanceNotificationIgnored() {
        val result = parser.parse(
            packageName = "com.ally.mobile",
            title = "Balance Update",
            text = "Your balance is now $3,450.00"
        )

        assertNull("Balance updates should be ignored", result)
    }

    @Test
    fun testGenericFallback_chargedAt() {
        val result = parser.parse(
            packageName = "com.someotherbank.app",
            title = "Card Alert",
            text = "You were charged $15.75 at Starbucks"
        )

        assertNotNull(result)
        assertEquals(15.75, result!!.amount, 0.001)
        assertEquals("Starbucks", result.merchant)
        assertEquals(TransactionType.DEBIT, result.type)
    }

    @Test
    fun testBankSms_chaseMadePurchase() {
        val result = parser.parse(
            packageName = "com.google.android.apps.messaging",
            title = "Chase",
            text = "Chase: You made a purchase of $64.20 at TARGET on card ending 1234"
        )

        assertNotNull(result)
        assertEquals(64.20, result!!.amount, 0.001)
        assertEquals("TARGET", result.merchant)
        assertEquals(TransactionType.DEBIT, result.type)
    }

    @Test
    fun testBankSms_citiTransactionOfAt() {
        val result = parser.parse(
            packageName = "com.samsung.android.messaging",
            title = "Citi Alert",
            text = "Citi Alert: A transaction of $45.10 at SHELL OIL was approved"
        )

        assertNotNull(result)
        assertEquals(45.10, result!!.amount, 0.001)
        assertEquals("SHELL OIL", result.merchant)
        assertEquals(TransactionType.DEBIT, result.type)
    }

    @Test
    fun testBankSms_usedForAt() {
        val result = parser.parse(
            packageName = "com.google.android.apps.messaging",
            title = "Bank Alert",
            text = "Card ending 4321 was used for $128.50 at BEST BUY"
        )

        assertNotNull(result)
        assertEquals(128.50, result!!.amount, 0.001)
        assertEquals("BEST BUY", result.merchant)
        assertEquals(TransactionType.DEBIT, result.type)
    }

    @Test
    fun testBankSms_authorizedAt() {
        val result = parser.parse(
            packageName = "com.google.android.apps.messaging",
            title = "Card Notification",
            text = "Alert: $75.00 authorized at HOME DEPOT"
        )

        assertNotNull(result)
        assertEquals(75.00, result!!.amount, 0.001)
        assertEquals("HOME DEPOT", result.merchant)
        assertEquals(TransactionType.DEBIT, result.type)
    }

    @Test
    fun testBankSms_chargeApprovedAt() {
        val result = parser.parse(
            packageName = "com.google.android.apps.messaging",
            title = "Bank",
            text = "FreeMsg: Charge at WALMART for $82.15 was approved"
        )

        assertNotNull(result)
        assertEquals(82.15, result!!.amount, 0.001)
        assertEquals("WALMART", result.merchant)
        assertEquals(TransactionType.DEBIT, result.type)
    }

    @Test
    fun testExtractProbableAmount_parsesVariousFormats() {
        assertEquals(45.50, parser.extractProbableAmount("Notification: Paid $45.50 to Coffee Shop") ?: 0.0, 0.001)
        assertEquals(1250.00, parser.extractProbableAmount("Your payment of $1,250.00 was received") ?: 0.0, 0.001)
        assertEquals(9.99, parser.extractProbableAmount("Charge of USD 9.99 at Spotify") ?: 0.0, 0.001)
        assertNull(parser.extractProbableAmount("No amount here, just text"))
    }

    @Test
    fun testExtractProbableMerchant_parsesVariousFormats() {
        assertEquals("Target", parser.extractProbableMerchant("Card was used at Target for $24.99"))
        assertEquals("Home Depot", parser.extractProbableMerchant("Payment sent to Home Depot"))
        assertEquals("Chevron", parser.extractProbableMerchant("Transaction at Chevron: $40.00"))
        assertEquals("Your password was updated", parser.extractProbableMerchant("Your password was updated"))
    }

    @Test
    fun testExtractProbableMerchant_stripsPackageNoiseAndDisallowedWords() {
        // Notification prefix "Notification from com.chase.sig.android" should not yield "com"
        val merchant = parser.extractProbableMerchant(
            text = "Notification from com.chase.sig.android: Your card was charged $42.50 at Trader Joe's",
            title = "Chase Alert",
            packageName = "com.chase.sig.android"
        )
        assertEquals("Trader Joe's", merchant)

        // Title with clean merchant name
        val merchantFromTitle = parser.extractProbableMerchant(
            text = "Your card was charged $15.00",
            title = "Starbucks",
            packageName = "com.starbucks.mobilecard"
        )
        assertEquals("Starbucks", merchantFromTitle)
    }

    @Test
    fun testCleanMerchant_stripsDomainExtensions() {
        assertEquals("AMAZON", parser.cleanMerchant("AMAZON.COM"))
        assertEquals("TARGET", parser.cleanMerchant("TARGET.COM*123"))
        assertEquals("BESTBUY", parser.cleanMerchant("BESTBUY.ORG"))
    }

    @Test
    fun testCleanMerchant_preservesSquareAndToastMerchants() {
        assertEquals("JOES COFFEE", parser.cleanMerchant("SQ *JOES COFFEE"))
        assertEquals("TACOS EL REY", parser.cleanMerchant("TST* TACOS EL REY"))
        assertEquals("NETFLIX", parser.cleanMerchant("PAYPAL *NETFLIX.COM"))
    }

    @Test
    fun testSmsDepositsAndModernBankAlerts_parseCleanlyWithoutRefundFalsePositives() {
        val dd = parser.parse(
            packageName = "com.google.android.apps.messaging",
            title = "Chase Alert",
            text = "Direct deposit of $1,642.50 has been posted to your checking account."
        )
        assertNotNull(dd)
        assertEquals(TransactionType.CREDIT, dd!!.type)
        assertEquals(1642.50, dd.amount, 0.001)
        assertEquals("Direct Deposit", dd.merchant)
        assertEquals("Income", com.example.financehome.domain.AutoCategorizer.categorize(dd.merchant).category)

        val genericDep = parser.parse(
            packageName = "com.samsung.android.app.message",
            title = "Bank SMS",
            text = "A deposit of $450.00 was credited to acct ending 1234."
        )
        assertNotNull(genericDep)
        assertEquals(TransactionType.CREDIT, genericDep!!.type)
        assertEquals("Deposit", genericDep.merchant)

        val refund = parser.parse(
            packageName = "com.chase.sig.android",
            title = "Chase Alert",
            text = "A refund of $42.10 was posted to your card."
        )
        assertNotNull(refund)
        assertEquals(TransactionType.CREDIT, refund!!.type)
        assertEquals("Refund", refund.merchant)

        val zelleOut = parser.parse(
            packageName = "com.google.android.apps.messaging",
            title = "Bank SMS",
            text = "Zelle: You sent $75.00 to Alex Morgan"
        )
        assertNotNull(zelleOut)
        assertEquals(TransactionType.DEBIT, zelleOut!!.type)
        assertEquals(75.0, zelleOut.amount, 0.001)
        assertEquals("Alex Morgan", zelleOut.merchant)

        val usdCharge = parser.parse(
            packageName = "com.google.android.apps.messaging",
            title = "Bank SMS",
            text = "Debit of USD 18.90 at CHIPOTLE"
        )
        assertNotNull(usdCharge)
        assertEquals(TransactionType.DEBIT, usdCharge!!.type)
        assertEquals(18.90, usdCharge.amount, 0.001)
        assertEquals("CHIPOTLE", usdCharge.merchant)
    }
}
