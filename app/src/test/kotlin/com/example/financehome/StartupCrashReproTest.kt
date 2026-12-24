package com.example.financehome

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.financehome.data.local.AppDatabase
import com.example.financehome.data.repository.HomeModulesRepository
import com.example.financehome.domain.HomeModuleType
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.util.CrashHandler
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h915dp")
class StartupCrashReproTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Before
    fun setup() {
        AppDatabase.resetInstanceForTesting()
        val context = ApplicationProvider.getApplicationContext<Context>()
        CrashHandler.clearLastCrash(context)
        context.getSharedPreferences("finance_onboarding_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("finance_paycheck_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        if (!WorkManager.isInitialized()) {
            WorkManager.initialize(context, Configuration.Builder().build())
        }
    }

    @After
    fun tearDown() {
        AppDatabase.resetInstanceForTesting()
    }

    @Test
    fun startup_freshUser_rendersOnboardingAndDashboardWithoutCrash() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitForIdle()
            assertNull("Expected no crash saved in CrashHandler", CrashHandler.getLastCrash(context))
            composeRule.onNodeWithText("FinanceHome Setup").assertExists()

            for (step in 0..5) {
                if (step == 1) {
                    // Step 1: verify exact payday calendar date picker opens cleanly
                    composeRule.onNodeWithText("Pick Date").performClick()
                    composeRule.waitUntil(timeoutMillis = 10000) {
                        composeRule.onAllNodesWithText("Select").fetchSemanticsNodes().isNotEmpty()
                    }
                    composeRule.onNodeWithText("Select").performClick()
                    composeRule.waitForIdle()
                }
                if (step == 4) {
                    // Step 4: add a quick debt so we can verify deleting it later on Bills & Debt
                    composeRule.onNodeWithText("+ Chase Sapphire CC (\$1,500.00)").performClick()
                    composeRule.waitForIdle()
                }
                val btnText = if (step == 0) "Get Started" else "Next"
                composeRule.onNodeWithText(btnText).performClick()
                composeRule.waitForIdle()
            }
            composeRule.onNodeWithText("Complete Setup & Launch").performClick()
            composeRule.waitUntil(timeoutMillis = 10000) {
                composeRule.onAllNodesWithText("Modules").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()
            assertNull("Expected no crash after onboarding completion", CrashHandler.getLastCrash(context))

            // Switch to Bills & Debt tab and verify deleting a debt with confirmation works
            composeRule.onNodeWithText("Bills & Debt").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("debts_obligations_list").performTouchInput {
                swipeUp(startY = bottom * 0.8f, endY = top + 50f)
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("Options for Chase Sapphire CC").performScrollTo().performClick()
            composeRule.waitUntil(timeoutMillis = 5000) {
                composeRule.onAllNodesWithText("Delete Debt").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Delete Debt").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Delete Debt?").assertExists()
            composeRule.onNodeWithText("Delete").performClick()
            composeRule.waitUntil(timeoutMillis = 10000) {
                composeRule.onAllNodesWithText("Chase Sapphire CC").fetchSemanticsNodes().isEmpty()
            }
            assertEquals(0, composeRule.onAllNodesWithText("Chase Sapphire CC").fetchSemanticsNodes().size)
        }
    }

    @Test
    fun startup_upgradedUserWithPaycheckPrefs_skipsOnboardingAndLoadsAllTabsWithoutCrash() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // Simulate an existing user upgrading from v1.0.32 (has pay_frequency, no has_completed_onboarding)
        context.getSharedPreferences("finance_paycheck_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("pay_frequency", "BI_WEEKLY")
            .commit()

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitForIdle()
            assertNull("Expected no crash on upgraded dashboard load", CrashHandler.getLastCrash(context))
            composeRule.onNodeWithText("Modules").assertExists()

            // Open Modules sheet and confirm contents render cleanly
            composeRule.onNodeWithText("Modules").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Customize Home Modules").assertExists()
            scenario.onActivity { activity ->
                activity.onBackPressedDispatcher.onBackPressed()
            }
            composeRule.waitForIdle()

            // Navigate through Invest -> verify What-If benchmark selector and Projections index-fund controls
            composeRule.onNodeWithText("Invest").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("What-If").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Opportunity Cost Benchmark").assertExists()
            composeRule.onNodeWithText("Fake Portfolio (SPY)").assertExists()
            composeRule.onNodeWithText("Projections").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Starting Real Portfolio").assertExists()
            composeRule.onNodeWithText("Select Index Fund Benchmark").assertExists()

            // Navigate to Cash Flow -> Window Spending & Work Travel Hub
            composeRule.onNodeWithText("Cash Flow").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("Work Travel & Per Diem").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Work Travel Hub").assertExists()
            composeRule.onNodeWithText("Per Diem & Bonus").assertExists()
            composeRule.onNodeWithText("Refundable").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Travel Vault").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("Back").performClick()
            composeRule.waitForIdle()

            // Navigate through remaining bottom tabs back to Home
            for (tabLabel in listOf("Bills & Debt", "Settings", "Home")) {
                composeRule.onNodeWithText(tabLabel).performClick()
                composeRule.waitForIdle()
                assertNull("Expected no crash on tab $tabLabel", CrashHandler.getLastCrash(context))
            }

            // Verify a brief 500ms hold does NOT accidentally enter reorder mode, while a 1000ms hold does
            val monthHeader = YearMonth.now().format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US))
            composeRule.onNodeWithText(monthHeader).performTouchInput {
                down(center)
                advanceEventTime(500L)
                moveBy(Offset(0f, 40f))
                up()
            }
            composeRule.waitForIdle()
            assertEquals(0, composeRule.onAllNodesWithText("Reorganizing Home Modules").fetchSemanticsNodes().size)

            composeRule.onNodeWithText(monthHeader).performTouchInput {
                longClick(durationMillis = 1000L)
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Reorganizing Home Modules").assertExists()
            assertEquals(2, composeRule.onAllNodesWithText("Done").fetchSemanticsNodes().size)
            composeRule.onNodeWithContentDescription("Move Monthly Buffer & Cash Runway down").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("Done Reordering").performClick()
            composeRule.waitForIdle()
            assertEquals(0, composeRule.onAllNodesWithText("Reorganizing Home Modules").fetchSemanticsNodes().size)
        }
    }

    @Test
    fun roomMigration13To14_opensAndQueriesTravelTablesWithoutSchemaError() {
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val dbName = "migration_13_14_test.db"
            context.deleteDatabase(dbName)

            // Create a v13 schema SQLite DB first with baseline tables, then upgrade to v14
            val helper = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbName)
                    .callback(object : SupportSQLiteOpenHelper.Callback(13) {
                        override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                            db.execSQL("""
                                CREATE TABLE IF NOT EXISTS `transactions` (
                                    `id` TEXT NOT NULL,
                                    `amount` REAL NOT NULL,
                                    `merchant` TEXT NOT NULL,
                                    `category` TEXT NOT NULL,
                                    `type` TEXT NOT NULL,
                                    `source` TEXT NOT NULL,
                                    `timestampMillis` INTEGER NOT NULL,
                                    `rawNotificationText` TEXT,
                                    `notes` TEXT,
                                    `isDiscretionary` INTEGER NOT NULL,
                                    `isSynced` INTEGER NOT NULL,
                                    `receiptImageUri` TEXT,
                                    `hasItemizedReceipt` INTEGER NOT NULL,
                                    `noReceiptNeeded` INTEGER NOT NULL,
                                    `linkedBillId` TEXT,
                                    `linkedDebtId` TEXT,
                                    PRIMARY KEY(`id`)
                                )
                            """.trimIndent())
                        }
                        override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                    })
                    .build()
            )
            helper.writableDatabase.use { sqlDb ->
                AppDatabase.MIGRATION_13_14.migrate(sqlDb)
                sqlDb.query("PRAGMA table_info(transactions)").use { cursor ->
                    val cols = mutableListOf<String>()
                    val nameIdx = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) cols.add(cursor.getString(nameIdx))
                    assertTrue("Expected isReimbursable column after migration", cols.contains("isReimbursable"))
                }
                sqlDb.execSQL("INSERT INTO travel_weeks VALUES ('w1', 20000, 'Oct 7 - Oct 13', 4, 60.0, 50.0, 'PER_DAY_OUT', 5, NULL, 1, 0, NULL, 1000)")
                sqlDb.execSQL("INSERT INTO refundable_expenses VALUES ('e1', 'Delta', 300.0, 'Flight', 'Trip', 1000, 'PENDING', 0.0, NULL, NULL, NULL, 1000)")
                sqlDb.execSQL("INSERT INTO travel_info_records VALUES ('i1', 'FLIGHT', 'Delta', 'Delta Air Lines', 'PNR123', '006123', 'Nov 1', 'Seat 12A', NULL, 1, 1000)")
            }
            helper.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun homeModulesRepository_moveModuleReordersAndPersists() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("finance_home_modules_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        val repo = HomeModulesRepository(context)
        val initial = repo.activeModules.value
        assertEquals(5, initial.size)
        val third = initial[2]
        repo.moveModule(2, 0)
        assertEquals(third, repo.activeModules.value[0])

        val reloaded = HomeModulesRepository(context)
        assertEquals(third, reloaded.activeModules.value[0])
    }

    @Test
    fun startup_withPriorCrashLog_displaysCrashDialogPrioritized() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("crash_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString("last_crash_trace", "java.lang.RuntimeException: Synthetic test crash").commit()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitForIdle()
            composeRule.onNodeWithText("App Crash Diagnostic Report").assertExists()
            composeRule.onNodeWithText("Copy Crash Log").assertExists()
        }
    }

    @Test
    fun cashFlowCalendarBadgeAndTabBackNavigation_workCorrectly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val anchorDate = LocalDate.now()
        context.getSharedPreferences("finance_paycheck_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("pay_frequency", "BI_WEEKLY")
            .putLong("anchor_pay_date_epoch", anchorDate.toEpochDay())
            .commit()

        val countdown = PaycheckCalculator.calculateThreePaycheckCountdown(anchorDate, PayFrequency.BI_WEEKLY)!!

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            composeRule.waitForIdle()

            // Navigate to Bills & Debt and press Back -> must return to Home tab ("Modules")
            composeRule.onNodeWithText("Bills & Debt").performClick()
            composeRule.waitForIdle()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Modules").assertExists()

            // Navigate to Cash Flow -> verify no bulky 3-Paycheck Months strip in Due This Pay Cycle,
            // compact number badge in calendar opens info dialog, and Back returns to Home
            composeRule.onNodeWithText("Cash Flow").performClick()
            composeRule.waitForIdle()
            assertEquals(
                0,
                composeRule.onAllNodesWithText("3-Paycheck Months:", substring = true).fetchSemanticsNodes().size
            )

            composeRule.onNodeWithContentDescription("${countdown.monthsRemaining} months until 3-Paycheck month")
                .performScrollTo()
                .performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Got it").assertExists()
            composeRule.onNodeWithText("Got it").performClick()
            composeRule.waitForIdle()

            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Modules").assertExists()
        }
    }
}
