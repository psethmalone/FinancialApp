package com.example.financehome

import android.content.Context
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.financehome.data.local.AppDatabase
import com.example.financehome.util.CrashHandler
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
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
        }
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
