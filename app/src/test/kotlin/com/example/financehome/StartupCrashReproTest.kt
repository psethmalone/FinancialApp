package com.example.financehome

import android.content.Context
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.financehome.data.local.AppDatabase
import com.example.financehome.data.repository.HomeModulesRepository
import com.example.financehome.domain.HomeModuleType
import com.example.financehome.util.CrashHandler
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
                    composeRule.waitUntil(timeoutMillis = 3000) {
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
            composeRule.waitUntil(timeoutMillis = 5000) {
                composeRule.onAllNodesWithText("Modules").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()
            assertNull("Expected no crash after onboarding completion", CrashHandler.getLastCrash(context))

            // Switch to Bills & Debt tab and verify deleting a debt with confirmation works
            composeRule.onNodeWithText("Bills & Debt").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("Delete Chase Sapphire CC").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Delete Debt?").assertExists()
            composeRule.onNodeWithText("Delete").performClick()
            composeRule.waitUntil(timeoutMillis = 5000) {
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

            // Navigate through every bottom tab
            for (tabLabel in listOf("Cash Flow", "Bills & Debt", "Invest", "Settings", "Home")) {
                composeRule.onNodeWithText(tabLabel).performClick()
                composeRule.waitForIdle()
                assertNull("Expected no crash on tab $tabLabel", CrashHandler.getLastCrash(context))
            }

            // Long-click the visible Monthly Outlook Hero module on Home to enter reorder mode
            val monthHeader = YearMonth.now().format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US))
            composeRule.onNodeWithText(monthHeader).performTouchInput { longClick() }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Reorganizing Home Modules").assertExists()
            composeRule.onNodeWithContentDescription("Move Monthly Buffer & Cash Runway down").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Done").performClick()
            composeRule.waitForIdle()
        }
    }

    @Test
    fun homeModulesRepository_moveModuleReordersAndPersists() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("finance_home_modules_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        val repo = HomeModulesRepository(context)
        val initial = repo.activeModules.value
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
}
