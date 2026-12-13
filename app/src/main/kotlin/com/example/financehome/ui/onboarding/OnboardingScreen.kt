/**
 * What this file does:
 *   Draws the 7-step setup wizard shown the first time you open FinanceHome—or anytime you tap
 *   "Review Setup Questionnaire" in Settings.
 *
 * How it connects to the rest of the app:
 *   - Reads `uiState` from `OnboardingViewModel` (`collectAsState()` redraws whenever you type or tap).
 *   - Calls `viewModel.nextStep()`, `prevStep()`, field updaters, and `finishOnboarding(onFinished)`.
 *   - When `onFinished()` runs, `Navigation.kt` switches to the main Home screen.
 *
 * Safe to edit:
 *   Screen titles, step descriptions, starter ticker symbols (`commonTickers`), and button text.
 */
package com.example.financehome.ui.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.financehome.data.model.DebtType
import com.example.financehome.domain.PayFrequency
import com.example.financehome.util.DateTimeUtils
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Main container composable for the 7-step onboarding flow (`Scaffold` provides top bar,
 * bottom Back/Next bar with progress indicator, and scrollable step content in the middle).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(
    viewModel: OnboardingViewModel,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    val currencyFormat = remember { NumberFormat.getCurrencyInstance(Locale.US) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (state.mode == OnboardingMode.FIRST_RUN) "FinanceHome Setup" else "Review Setup Questionnaire",
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    if (state.currentStep > 0) {
                        IconButton(onClick = { viewModel.prevStep() }) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                        }
                    } else if (state.mode == OnboardingMode.PREVIEW_AND_EDIT) {
                        IconButton(onClick = onFinished) {
                            Icon(Icons.Default.Close, contentDescription = "Close")
                        }
                    }
                },
                actions = {
                    if (state.mode == OnboardingMode.FIRST_RUN && state.currentStep in 1..5) {
                        TextButton(onClick = { viewModel.finishOnboarding(onFinished) }) {
                            Text("Skip Setup")
                        }
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 3.dp,
                shadowElevation = 8.dp,
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    // Step indicator
                    LinearProgressIndicator(
                        progress = { (state.currentStep + 1) / 7f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (state.currentStep > 0) {
                            OutlinedButton(
                                onClick = { viewModel.prevStep() },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Back")
                            }
                        } else {
                            Spacer(modifier = Modifier.width(1.dp))
                        }

                        if (state.currentStep < 6) {
                            Button(
                                onClick = { viewModel.nextStep() },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(if (state.currentStep == 0) "Get Started" else "Next")
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(Icons.Default.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        } else {
                            Button(
                                onClick = { viewModel.finishOnboarding(onFinished) },
                                enabled = !state.isSaving,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                if (state.isSaving) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text(if (state.mode == OnboardingMode.FIRST_RUN) "Complete Setup & Launch" else "Save Changes")
                            }
                        }
                    }
                }
            }
        },
        modifier = modifier
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Decide which of the 7 wizard steps (`0..6`) to display right now.
            when (state.currentStep) {
                0 -> item { WelcomeStep(mode = state.mode) }
                1 -> item { PaycheckStep(state = state, viewModel = viewModel) }
                2 -> item { WageStep(state = state, viewModel = viewModel) }
                3 -> item { BillsStep(state = state, viewModel = viewModel, currencyFormat = currencyFormat) }
                4 -> item { DebtsStep(state = state, viewModel = viewModel, currencyFormat = currencyFormat) }
                5 -> item { StocksStep(state = state, viewModel = viewModel) }
                6 -> item { SummaryStep(state = state, currencyFormat = currencyFormat) }
            }
        }
    }
}

/** Step 0: Friendly welcome overview introducing app features and privacy. */
@Composable
private fun WelcomeStep(mode: OnboardingMode) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.AccountBalance,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(40.dp)
            )
        }

        Text(
            text = if (mode == OnboardingMode.FIRST_RUN) "Welcome to FinanceHome" else "Financial Profile Questionnaire",
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface
        )

        Text(
            text = "To give you precise daily safe-to-spend targets, automated notification tracking, and real-time cash flow projections, let's configure your baseline data.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(8.dp))

        FeatureHighlight(
            icon = Icons.Default.NotificationsActive,
            title = "Zero-Effort Notification Sync",
            description = "Monitors Chase, Capital One, Wells Fargo, and Cash App alerts to log expenses instantaneously."
        )

        FeatureHighlight(
            icon = Icons.Default.Savings,
            title = "True Safe-to-Spend Projection",
            description = "Know down to the dollar what you can spend each day without touching money reserved for rent and bills."
        )

        FeatureHighlight(
            icon = Icons.Default.TrendingUp,
            title = "Opportunity Cost Engine",
            description = "Shows what impulse purchases could grow to if invested in S&P 500 benchmark index funds."
        )

        FeatureHighlight(
            icon = Icons.Default.Lock,
            title = "100% Private & Local",
            description = "Your financial data stays securely on your device. No cloud logins, no Plaid subscriptions."
        )
    }
}

/** Reusable card row highlighting one FinanceHome capability with an icon, title, and caption. */
@Composable
private fun FeatureHighlight(icon: ImageVector, title: String, description: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Step 1: Collects take-home paycheck amount, pay frequency, anchor payday, and checking balance. */
@Composable
private fun PaycheckStep(state: OnboardingState, viewModel: OnboardingViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = "Step 1: Income & Cash Flow",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
        )
        Text(
            text = "Enter your typical take-home paycheck and pay cadence so FinanceHome can calculate your daily spending cushion.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedTextField(
            value = state.takeHomePay,
            onValueChange = { viewModel.updateTakeHomePay(it) },
            label = { Text("Net Take-Home Pay Per Paycheck ($)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Text("Pay Frequency:", style = MaterialTheme.typography.labelMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(PayFrequency.values()) { freq ->
                FilterChip(
                    selected = state.payFrequency == freq,
                    onClick = { viewModel.updatePayFrequency(freq) },
                    label = { Text(freq.displayName, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }

        Text("Next Payday Anchor:", style = MaterialTheme.typography.labelMedium)
        var showPaydayDatePicker by remember { mutableStateOf(false) }
        val nextPayDate = LocalDate.ofEpochDay(state.nextPayDateEpochDay)

        Surface(
            onClick = { showPaydayDatePicker = true },
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Selected Payday Date",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = nextPayDate.format(DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy")),
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                FilledTonalButton(
                    onClick = { showPaydayDatePicker = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pick Date", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        if (showPaydayDatePicker) {
            PaydayDatePickerDialog(
                initialDate = nextPayDate,
                onDateSelected = { picked ->
                    viewModel.updateNextPayDate(picked.toEpochDay())
                    showPaydayDatePicker = false
                },
                onDismiss = { showPaydayDatePicker = false }
            )
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                SuggestionChip(
                    onClick = { viewModel.updateNextPayDate(LocalDate.now().plusDays(7).toEpochDay()) },
                    label = { Text("In 1 Week") }
                )
            }
            item {
                SuggestionChip(
                    onClick = { viewModel.updateNextPayDate(LocalDate.now().plusDays(14).toEpochDay()) },
                    label = { Text("In 2 Weeks") }
                )
            }
            item {
                SuggestionChip(
                    onClick = {
                        val firstOfNext = LocalDate.now().plusMonths(1).withDayOfMonth(1)
                        viewModel.updateNextPayDate(firstOfNext.toEpochDay())
                    },
                    label = { Text("1st of Month") }
                )
            }
            item {
                SuggestionChip(
                    onClick = {
                        val day15 = if (LocalDate.now().dayOfMonth < 15) LocalDate.now().withDayOfMonth(15)
                                    else LocalDate.now().plusMonths(1).withDayOfMonth(15)
                        viewModel.updateNextPayDate(day15.toEpochDay())
                    },
                    label = { Text("15th of Month") }
                )
            }
        }

        OutlinedTextField(
            value = state.currentCashBalance,
            onValueChange = { viewModel.updateCurrentCashBalance(it) },
            label = { Text("Current Checking Account Cash Balance ($)") },
            supportingText = { Text("Initial starting cash buffer to seed your real-time balance.") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** Step 2: Optional hourly wage, overtime multiplier, and tax deduction percentage fields. */
@Composable
private fun WageStep(state: OnboardingState, viewModel: OnboardingViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = "Step 2: Hourly Wage & Overtime (Optional)",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
        )
        Text(
            text = "If your income fluctuates based on weekly hours or overtime, FinanceHome can estimate paycheck amounts automatically.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("I work hourly or receive overtime", style = MaterialTheme.typography.bodyLarge)
            Switch(
                checked = state.hasHourlyWage,
                onCheckedChange = { viewModel.updateHasHourlyWage(it) }
            )
        }

        AnimatedVisibility(visible = state.hasHourlyWage) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = state.hourlyWage,
                    onValueChange = { viewModel.updateHourlyWage(it) },
                    label = { Text("Base Hourly Wage ($/hr)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = state.standardWeeklyHours,
                    onValueChange = { viewModel.updateStandardWeeklyHours(it) },
                    label = { Text("Standard Weekly Hours") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = state.overtimeMultiplier,
                    onValueChange = { viewModel.updateOvertimeMultiplier(it) },
                    label = { Text("Overtime Multiplier (e.g. 1.5)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = state.deductionPercent,
                    onValueChange = { viewModel.updateDeductionPercent(it) },
                    label = { Text("Estimated Tax & Deductions (%)") },
                    supportingText = { Text("Typical effective deduction is 15% – 22%.") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/** Step 3: Lets you pick common recurring bills or add custom monthly bills with due days. */
@Composable
private fun BillsStep(
    state: OnboardingState,
    viewModel: OnboardingViewModel,
    currencyFormat: NumberFormat
) {
    var showCustomDialog by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = "Step 3: Fixed Recurring Bills",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
        )
        Text(
            text = "Add fixed monthly overhead (Rent, Utilities, Internet, Insurance) so money is protected before calculating your safe-to-spend budget.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text("Quick-Add Preset Bills:", style = MaterialTheme.typography.labelMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val presets = listOf(
                Quadruple("Rent / Mortgage", 1200.0, "Housing", 1),
                Quadruple("Electric & Power", 115.0, "Utilities", 15),
                Quadruple("Car Insurance", 130.0, "Insurance", 15),
                Quadruple("Cell Phone", 65.0, "Utilities", 15),
                Quadruple("Gym Membership", 35.0, "Subscriptions", 15),
                Quadruple("Streaming Subs", 20.0, "Subscriptions", 15)
            )
            items(presets) { (name, amt, cat, dueDay) ->
                val alreadyAdded = state.bills.any { it.name.equals(name, ignoreCase = true) }
                SuggestionChip(
                    onClick = { viewModel.addBill(name, amt, dueDay, cat) },
                    enabled = !alreadyAdded,
                    label = {
                        Text(
                            if (alreadyAdded) "✓ $name (${currencyFormat.format(amt)})"
                            else "+ $name (${currencyFormat.format(amt)})"
                        )
                    }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Configured Bills (${state.bills.size}):", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
            TextButton(onClick = { showCustomDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add Custom Bill")
            }
        }

        state.bills.forEach { bill ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(bill.name, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold))
                        Text("Due on the ${ordinalDay(bill.dueDayOfMonth)} • ${bill.category}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            currencyFormat.format(bill.amount),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        IconButton(onClick = { viewModel.removeBill(bill.id) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }

    if (showCustomDialog) {
        var name by remember { mutableStateOf("") }
        var amount by remember { mutableStateOf("") }
        var day by remember { mutableStateOf("1") }
        var category by remember { mutableStateOf("Utilities") }
        val billCategories = remember {
            listOf("Housing", "Utilities", "Insurance", "Subscriptions", "Phone/Internet", "Other")
        }

        AlertDialog(
            onDismissRequest = { showCustomDialog = false },
            title = { Text("Add Recurring Bill") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Bill Name (e.g. Water, Rent)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { amount = it },
                        label = { Text("Amount ($)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = day,
                        onValueChange = { day = it },
                        label = { Text("Day of Month Due (1-31)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Category:", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(billCategories) { cat ->
                            FilterChip(
                                selected = category == cat,
                                onClick = { category = cat },
                                label = { Text(cat, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsedAmt = amount.toDoubleOrNull() ?: 0.0
                        val parsedDay = day.toIntOrNull()?.coerceIn(1, 31) ?: 1
                        if (name.isNotBlank() && parsedAmt > 0) {
                            viewModel.addBill(name.trim(), parsedAmt, parsedDay, category)
                            showCustomDialog = false
                        }
                    }
                ) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDialog = false }) { Text("Cancel") }
            }
        )
    }
}

/** Step 4: Lets you add credit cards, auto loans, or student loans for Snowball/Avalanche payoff tracking. */
@Composable
private fun DebtsStep(
    state: OnboardingState,
    viewModel: OnboardingViewModel,
    currencyFormat: NumberFormat
) {
    var showCustomDebtDialog by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = "Step 4: Debts & Loans (Optional)",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
        )
        Text(
            text = "Track balances, APR interest rates, and minimum payments for credit cards, auto loans, or student loans to accelerate debt payoff.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text("Quick-Add Common Debts:", style = MaterialTheme.typography.labelMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val debtPresets = listOf(
                DebtPreset("Chase Sapphire CC", 1500.0, 24.99, 50.0, DebtType.CREDIT_CARD),
                DebtPreset("Auto Loan", 12000.0, 5.9, 320.0, DebtType.LOAN),
                DebtPreset("Student Loan", 18000.0, 4.5, 200.0, DebtType.LOAN)
            )
            items(debtPresets) { preset ->
                val alreadyAdded = state.debts.any { it.name.equals(preset.name, ignoreCase = true) }
                SuggestionChip(
                    onClick = {
                        viewModel.addDebt(preset.name, preset.balance, preset.apr, preset.minPayment, preset.type)
                    },
                    enabled = !alreadyAdded,
                    label = {
                        Text(
                            if (alreadyAdded) "✓ ${preset.name} (${currencyFormat.format(preset.balance)})"
                            else "+ ${preset.name} (${currencyFormat.format(preset.balance)})"
                        )
                    }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Tracked Debts (${state.debts.size}):", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
            TextButton(onClick = { showCustomDebtDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add Debt")
            }
        }

        if (state.debts.isEmpty()) {
            Text(
                "No debts added. You can skip this step if debt-free!",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )
        } else {
            state.debts.forEach { debt ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(debt.name, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold))
                            Text(
                                "APR: ${String.format("%.2f", debt.aprPercent)}% • Min: ${currencyFormat.format(debt.minPayment)}/mo • Due ${ordinalDay(debt.dueDayOfMonth)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                currencyFormat.format(debt.balance),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.error
                            )
                            IconButton(onClick = { viewModel.removeDebt(debt.id) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCustomDebtDialog) {
        var name by remember { mutableStateOf("") }
        var balance by remember { mutableStateOf("") }
        var apr by remember { mutableStateOf("21.99") }
        var minPayment by remember { mutableStateOf("50.00") }
        var selectedType by remember { mutableStateOf(DebtType.CREDIT_CARD) }
        var dueDayText by remember { mutableStateOf("15") }

        AlertDialog(
            onDismissRequest = { showCustomDebtDialog = false },
            title = { Text("Add Debt / Loan") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Account Type:", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(DebtType.entries) { debtType ->
                            val typeLabel = when (debtType) {
                                DebtType.CREDIT_CARD -> "Credit Card"
                                DebtType.LOAN -> "Loan"
                                DebtType.MORTGAGE -> "Mortgage"
                                DebtType.OTHER -> "Other"
                            }
                            FilterChip(
                                selected = selectedType == debtType,
                                onClick = { selectedType = debtType },
                                label = { Text(typeLabel, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Account Name (e.g. Discover Card)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = balance,
                        onValueChange = { balance = it },
                        label = { Text("Current Balance ($)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = apr,
                        onValueChange = { apr = it },
                        label = { Text("APR % (e.g. 21.99)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = minPayment,
                        onValueChange = { minPayment = it },
                        label = { Text("Minimum Monthly Payment ($)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = dueDayText,
                        onValueChange = { dueDayText = it },
                        label = { Text("Due Day (1–31)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsedBal = balance.toDoubleOrNull() ?: 0.0
                        val parsedApr = apr.toDoubleOrNull() ?: 0.0
                        val parsedMin = minPayment.toDoubleOrNull() ?: 0.0
                        val parsedDueDay = dueDayText.toIntOrNull()?.coerceIn(1, 31) ?: 15
                        if (name.isNotBlank() && parsedBal > 0) {
                            viewModel.addDebt(
                                name = name.trim(),
                                balance = parsedBal,
                                aprPercent = parsedApr,
                                minPayment = parsedMin,
                                type = selectedType,
                                dueDayOfMonth = parsedDueDay
                            )
                            showCustomDebtDialog = false
                        }
                    }
                ) {
                    Text("Add Debt")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDebtDialog = false }) { Text("Cancel") }
            }
        )
    }
}

/** Step 5: Selects stock/ETF benchmarks (SPY, VOO, QQQ, etc.) and sets the Emergency Savings goal. */
@Composable
private fun StocksStep(state: OnboardingState, viewModel: OnboardingViewModel) {
    val commonTickers = listOf("SPY", "VOO", "QQQ", "AAPL", "MSFT", "NVDA", "TSLA", "AMZN")

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = "Step 5: Stocks & Benchmark Tracking",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
        )
        Text(
            text = "Select index benchmarks or tickers to follow. FinanceHome uses these to calculate opportunity cost (\"What if you invested instead of buying that coffee?\").",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text("Select Tickers to Track:", style = MaterialTheme.typography.labelMedium)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            commonTickers.forEach { ticker ->
                val selected = state.selectedTickers.contains(ticker)
                FilterChip(
                    selected = selected,
                    onClick = { viewModel.toggleTicker(ticker) },
                    label = { Text(ticker) },
                    leadingIcon = if (selected) {
                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else null
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = state.customTickerInput,
                onValueChange = { viewModel.updateCustomTickerInput(it) },
                placeholder = { Text("Add custom ticker (e.g. GOOG, VT)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { viewModel.addCustomTicker(state.customTickerInput) },
                enabled = state.customTickerInput.isNotBlank()
            ) {
                Text("Add")
            }
        }

        OutlinedTextField(
            value = state.emergencyFundGoal,
            onValueChange = { viewModel.updateEmergencyFundGoal(it) },
            label = { Text("Emergency Savings Goal ($)") },
            supportingText = { Text("Baseline cushion target for financial peace of mind.") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** Step 6: Final review card calculating projected monthly income, obligations, and daily surplus before saving. */
@Composable
private fun SummaryStep(state: OnboardingState, currencyFormat: NumberFormat) {
    val takeHome = state.takeHomePay.toDoubleOrNull() ?: 1800.0
    val monthlyIncome = (takeHome * state.payFrequency.paychecksPerYear) / 12.0
    val monthlyBills = state.bills.sumOf { it.amount }
    val monthlyDebts = state.debts.sumOf { it.minPayment }
    val totalObligations = monthlyBills + monthlyDebts
    val monthlySurplus = (monthlyIncome - totalObligations).coerceAtLeast(0.0)
    val dailySafeToSpend = monthlySurplus / 30.0

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = "Step 6: Review & Safe-to-Spend",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
        )
        Text(
            text = "Based on your configured cash flow, here is your calculated monthly baseline and daily safe-to-spend target:",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Recommended Daily Safe-to-Spend",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = currencyFormat.format(dailySafeToSpend),
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = "Spending under this limit keeps you 100% on track for rent, bills, and debt payoff without stress.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SummaryRow("Estimated Monthly Net Income", currencyFormat.format(monthlyIncome), MaterialTheme.colorScheme.onSurface)
                SummaryRow("Fixed Monthly Bills (${state.bills.size})", "-${currencyFormat.format(monthlyBills)}", MaterialTheme.colorScheme.error)
                SummaryRow("Debt Minimum Payments (${state.debts.size})", "-${currencyFormat.format(monthlyDebts)}", MaterialTheme.colorScheme.error)
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                SummaryRow("Estimated Monthly Surplus", currencyFormat.format(monthlySurplus), MaterialTheme.colorScheme.primary, isBold = true)
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Tracked Benchmark Stocks: ${state.selectedTickers.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                Text("Starting Cash Buffer: ${currencyFormat.format(state.currentCashBalance.toDoubleOrNull() ?: 0.0)}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Single label-and-amount row inside `SummaryStep`. */
@Composable
private fun SummaryRow(label: String, value: String, valueColor: Color, isBold: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = if (isBold) MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold) else MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = value,
            style = if (isBold) MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold) else MaterialTheme.typography.bodyMedium,
            color = valueColor
        )
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

private data class DebtPreset(
    val name: String,
    val balance: Double,
    val apr: Double,
    val minPayment: Double,
    val type: DebtType
)

/**
 * Reusable calendar popup allowing the user to pick their next or most recent payday.
 * Converts the selected date via UTC midnight (`DateTimeUtils`) so timezone offsets never shift the day.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaydayDatePickerDialog(
    initialDate: LocalDate,
    onDateSelected: (LocalDate) -> Unit,
    onDismiss: () -> Unit
) {
    val initialUtcMillis = DateTimeUtils.toStartOfDayMillis(initialDate, ZoneId.of("UTC"))
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialUtcMillis)

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = datePickerState.selectedDateMillis
                    if (millis != null) {
                        onDateSelected(DateTimeUtils.toLocalDate(millis, ZoneId.of("UTC")))
                    } else {
                        onDismiss()
                    }
                }
            ) {
                Text("Select")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    ) {
        DatePicker(state = datePickerState)
    }
}

/** Formats a calendar day number with its English suffix (e.g., `1 -> "1st"`, `15 -> "15th"`, `22 -> "22nd"`). */
private fun ordinalDay(day: Int): String {
    val safeDay = day.coerceIn(1, 31)
    if (safeDay in 11..13) return "${safeDay}th"
    val suffix = when (safeDay % 10) {
        1 -> "st"
        2 -> "nd"
        3 -> "rd"
        else -> "th"
    }
    return "$safeDay$suffix"
}
