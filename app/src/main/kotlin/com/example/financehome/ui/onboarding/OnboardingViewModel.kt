package com.example.financehome.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.data.local.PortfolioDao
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.DebtType
import com.example.financehome.data.model.PortfolioHolding
import com.example.financehome.data.repository.BillRepository
import com.example.financehome.data.repository.DataBackupManager
import com.example.financehome.data.repository.DebtRepository
import com.example.financehome.data.repository.WageRepository
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.WageConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

enum class OnboardingMode {
    FIRST_RUN,
    PREVIEW_AND_EDIT
}

data class OnboardingBillItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val amount: Double,
    val dueDayOfMonth: Int = 1,
    val category: String = "Utilities"
)

data class OnboardingDebtItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val balance: Double,
    val aprPercent: Double,
    val minPayment: Double,
    val type: DebtType = DebtType.CREDIT_CARD
)

data class OnboardingState(
    val currentStep: Int = 0,
    val mode: OnboardingMode = OnboardingMode.FIRST_RUN,
    // Paycheck
    val takeHomePay: String = "1800.00",
    val payFrequency: PayFrequency = PayFrequency.BI_WEEKLY,
    val nextPayDateEpochDay: Long = LocalDate.now().plusDays(7).toEpochDay(),
    val currentCashBalance: String = "2500.00",
    // Hourly Wage (Optional)
    val hasHourlyWage: Boolean = false,
    val hourlyWage: String = "25.00",
    val standardWeeklyHours: String = "40.0",
    val overtimeMultiplier: String = "1.5",
    val deductionPercent: String = "18.0",
    // Bills
    val bills: List<OnboardingBillItem> = listOf(
        OnboardingBillItem(name = "Rent / Mortgage", amount = 1200.0, dueDayOfMonth = 1, category = "Housing"),
        OnboardingBillItem(name = "Electric & Gas", amount = 110.0, dueDayOfMonth = 15, category = "Utilities"),
        OnboardingBillItem(name = "Internet / Wi-Fi", amount = 70.0, dueDayOfMonth = 20, category = "Utilities")
    ),
    // Debts
    val debts: List<OnboardingDebtItem> = emptyList(),
    // Stocks / Benchmark
    val selectedTickers: Set<String> = setOf("SPY", "VOO", "QQQ"),
    val customTickerInput: String = "",
    val emergencyFundGoal: String = "5000.00",
    // Completion
    val isSaving: Boolean = false
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val billRepo: BillRepository,
    private val wageRepo: WageRepository,
    private val debtRepo: DebtRepository,
    private val portfolioDao: PortfolioDao,
    private val backupManager: DataBackupManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(OnboardingState())
    val uiState: StateFlow<OnboardingState> = _uiState.asStateFlow()

    init {
        loadExistingData()
    }

    fun setMode(mode: OnboardingMode) {
        _uiState.value = _uiState.value.copy(mode = mode)
    }

    fun hasCompletedOnboarding(): Boolean = backupManager.hasCompletedOnboarding()

    private fun loadExistingData() {
        viewModelScope.launch {
            val paycheck = billRepo.paycheckConfig.value
            val cash = billRepo.currentCashBalance.value
            val wage = wageRepo.wageConfig.value
            val existingBills = billRepo.getAllBills().first()
            val existingDebts = debtRepo.getAllDebts().first()
            val existingHoldings = portfolioDao.getAllHoldings().first()

            val initialBills = if (existingBills.isNotEmpty()) {
                existingBills.map {
                    OnboardingBillItem(
                        id = it.id,
                        name = it.name,
                        amount = it.amount,
                        dueDayOfMonth = it.dueDayOfMonth,
                        category = it.category
                    )
                }
            } else {
                _uiState.value.bills
            }

            val initialDebts = if (existingDebts.isNotEmpty()) {
                existingDebts.map {
                    OnboardingDebtItem(
                        id = it.id,
                        name = it.name,
                        balance = it.currentBalance,
                        aprPercent = it.apr * 100.0,
                        minPayment = it.minimumPayment,
                        type = it.type
                    )
                }
            } else {
                emptyList()
            }

            val tickers = if (existingHoldings.isNotEmpty()) {
                existingHoldings.map { it.ticker }.toSet()
            } else {
                setOf("SPY", "VOO", "QQQ")
            }

            _uiState.value = _uiState.value.copy(
                takeHomePay = if (paycheck.typicalTakeHomePay > 0) String.format("%.2f", paycheck.typicalTakeHomePay) else "1800.00",
                payFrequency = paycheck.frequency,
                nextPayDateEpochDay = paycheck.anchorPayDateEpochDay,
                currentCashBalance = if (cash > 0) String.format("%.2f", cash) else "2500.00",
                hasHourlyWage = wage.hourlyWage > 0 && wage.isPaycheckVerified,
                hourlyWage = String.format("%.2f", wage.hourlyWage),
                standardWeeklyHours = String.format("%.1f", wage.standardWeeklyHours),
                overtimeMultiplier = String.format("%.1f", wage.overtimeMultiplier),
                deductionPercent = String.format("%.1f", wage.estimatedDeductionPercent),
                bills = initialBills,
                debts = initialDebts,
                selectedTickers = tickers
            )
        }
    }

    fun setStep(step: Int) {
        _uiState.value = _uiState.value.copy(currentStep = step.coerceIn(0, 6))
    }

    fun nextStep() {
        setStep(_uiState.value.currentStep + 1)
    }

    fun prevStep() {
        setStep(_uiState.value.currentStep - 1)
    }

    // Paycheck updates
    fun updateTakeHomePay(value: String) { _uiState.value = _uiState.value.copy(takeHomePay = value) }
    fun updatePayFrequency(freq: PayFrequency) { _uiState.value = _uiState.value.copy(payFrequency = freq) }
    fun updateNextPayDate(epochDay: Long) { _uiState.value = _uiState.value.copy(nextPayDateEpochDay = epochDay) }
    fun updateCurrentCashBalance(value: String) { _uiState.value = _uiState.value.copy(currentCashBalance = value) }

    // Wage updates
    fun updateHasHourlyWage(value: Boolean) { _uiState.value = _uiState.value.copy(hasHourlyWage = value) }
    fun updateHourlyWage(value: String) { _uiState.value = _uiState.value.copy(hourlyWage = value) }
    fun updateStandardWeeklyHours(value: String) { _uiState.value = _uiState.value.copy(standardWeeklyHours = value) }
    fun updateOvertimeMultiplier(value: String) { _uiState.value = _uiState.value.copy(overtimeMultiplier = value) }
    fun updateDeductionPercent(value: String) { _uiState.value = _uiState.value.copy(deductionPercent = value) }

    // Bills
    fun addBill(name: String, amount: Double, dueDayOfMonth: Int, category: String) {
        val list = _uiState.value.bills.toMutableList()
        list.add(OnboardingBillItem(name = name, amount = amount, dueDayOfMonth = dueDayOfMonth, category = category))
        _uiState.value = _uiState.value.copy(bills = list)
    }

    fun removeBill(id: String) {
        _uiState.value = _uiState.value.copy(bills = _uiState.value.bills.filterNot { it.id == id })
    }

    // Debts
    fun addDebt(name: String, balance: Double, aprPercent: Double, minPayment: Double, type: DebtType) {
        val list = _uiState.value.debts.toMutableList()
        list.add(OnboardingDebtItem(name = name, balance = balance, aprPercent = aprPercent, minPayment = minPayment, type = type))
        _uiState.value = _uiState.value.copy(debts = list)
    }

    fun removeDebt(id: String) {
        _uiState.value = _uiState.value.copy(debts = _uiState.value.debts.filterNot { it.id == id })
    }

    // Tickers
    fun toggleTicker(ticker: String) {
        val current = _uiState.value.selectedTickers.toMutableSet()
        if (current.contains(ticker)) current.remove(ticker) else current.add(ticker)
        _uiState.value = _uiState.value.copy(selectedTickers = current)
    }

    fun addCustomTicker(ticker: String) {
        val clean = ticker.trim().uppercase()
        if (clean.isNotBlank()) {
            val current = _uiState.value.selectedTickers.toMutableSet()
            current.add(clean)
            _uiState.value = _uiState.value.copy(selectedTickers = current, customTickerInput = "")
        }
    }

    fun updateCustomTickerInput(text: String) {
        _uiState.value = _uiState.value.copy(customTickerInput = text)
    }

    fun updateEmergencyFundGoal(text: String) {
        _uiState.value = _uiState.value.copy(emergencyFundGoal = text)
    }

    fun finishOnboarding(onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true)
            val s = _uiState.value

            // 1. Save Paycheck Config
            val takeHome = s.takeHomePay.toDoubleOrNull() ?: 1800.0
            billRepo.updatePaycheckConfig(
                PaycheckConfig(
                    frequency = s.payFrequency,
                    typicalTakeHomePay = takeHome,
                    anchorPayDateEpochDay = s.nextPayDateEpochDay
                )
            )

            // 2. Save Cash Balance
            val cash = s.currentCashBalance.toDoubleOrNull() ?: 0.0
            billRepo.updateCurrentCashBalance(cash)

            // 3. Save Wage Config
            if (s.hasHourlyWage) {
                val hourly = s.hourlyWage.toDoubleOrNull() ?: 25.0
                val hours = s.standardWeeklyHours.toDoubleOrNull() ?: 40.0
                val ot = s.overtimeMultiplier.toDoubleOrNull() ?: 1.5
                val ded = s.deductionPercent.toDoubleOrNull() ?: 18.0
                wageRepo.updateWageConfig(
                    WageConfig(
                        hourlyWage = hourly,
                        standardWeeklyHours = hours,
                        overtimeMultiplier = ot,
                        estimatedDeductionPercent = ded,
                        week1Hours = hours,
                        week2Hours = hours,
                        isPaycheckVerified = true,
                        autoSyncPaycheckPlanner = true
                    )
                )
            }

            // 4. Save Bills (upsert)
            s.bills.forEach { b ->
                billRepo.addBill(
                    name = b.name,
                    amount = b.amount,
                    dueDayOfMonth = b.dueDayOfMonth,
                    category = b.category
                )
            }

            // 5. Save Debts (upsert)
            s.debts.forEach { d ->
                debtRepo.addDebt(
                    name = d.name,
                    balance = d.balance,
                    apr = d.aprPercent / 100.0,
                    minimumPayment = d.minPayment,
                    type = d.type
                )
            }

            // 6. Save Stock tickers to track
            s.selectedTickers.forEach { ticker ->
                val existing = portfolioDao.getHoldingByTicker(ticker)
                if (existing == null) {
                    portfolioDao.insertOrUpdateHolding(
                        PortfolioHolding(
                            ticker = ticker,
                            totalShares = 0.0,
                            totalCostBasis = 0.0,
                            averageBuyPrice = 0.0,
                            lastUpdatedMillis = System.currentTimeMillis()
                        )
                    )
                }
            }

            // 7. Mark onboarding completed
            backupManager.setOnboardingCompleted(true)

            _uiState.value = _uiState.value.copy(isSaving = false)
            onSuccess()
        }
    }
}
