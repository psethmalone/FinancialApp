# FinanceHome Codebase Guide (Beginner-Friendly)

Welcome! If you have never programmed before and want to customize text, colors, numbers, formulas, or screen layouts yourself, this guide explains how the whole app is organized and **exactly which file to open** for anything you want to change.

---

## 1. How This App Works in Everyday Terms

Every Android screen in this app follows one clean pattern (**MVVM**: Model–View–ViewModel) split across four folders under `app/src/main/kotlin/com/example/financehome/`:

| Folder | Everyday Role | Analogy |
| :--- | :--- | :--- |
| **`data/model/`** | Defines what each item looks like (e.g., a Bill, Debt, Transaction, Travel Week, Receipt). | Blank forms / spreadsheet templates |
| **`data/local/`** | Room database (`AppDatabase.kt`) and **DAOs** (`TransactionDao.kt`, `BillDao.kt`, etc.) that read/write rows stored on your phone. | Database filing clerks |
| **`data/repository/`** | **Repositories** combine phone storage, preferences, and internet calls into clean functions. | Department managers |
| **`domain/`** | Pure math and business rules (no UI drawing here): paydays, overtime, travel per diem, debt payoff, spending filters. | The accounting & math engine |
| **`ui/`** | **Screens** (`*Screen.kt`, `*Card.kt`), **State/Events** (`*Contract.kt`), and **Screen Brains** (`*ViewModel.kt`). | Storefront window + display cards + brain feeding them numbers |
| **`service/`, `sync/`, `widget/`** | Background listeners (reading bank alerts, camera receipts, daily backup/sync, Android home-screen widgets). | Automated helpers running behind the scenes |

### Glossary of Words You Will See in Comments
- **`@Composable` function**: A UI building block you can draw on screen (`Row` places things side-by-side, `Column` stacks things top-to-bottom, `Card` / `Surface` draws a rounded box, `LazyColumn` makes a scrollable list, `ModalBottomSheet` slides up a popup drawer, `AlertDialog` shows a popup box).
- **`StateFlow` / `Flow`**: A live stream of data. Whenever you save a bill, clock out, or delete a transaction, the database pushes the updated list automatically so screens redraw themselves right away.
- **`ViewModel`**: The "brain" behind a screen. It collects `Flow`s, calls `domain/` calculators, builds a snapshot called `uiState`, and handles button clicks (`onEvent(...)`).
- **`remember { mutableStateOf(...) }`**: Temporary screen memory (like text currently typed in a dialog or whether a popup is open).
- **`suspend fun`**: A task that runs cleanly in the background (like saving to disk or checking GitHub) without freezing the app UI.
- **`SharedPreferences`**: Small key-value settings saved on your phone (e.g., hourly wage, per diem rate, selected Home module order, dark/light settings).

---

## 2. "Where Do I Go If I Want To Edit...?"

### App Colors, Fonts, Bottom Tabs & Startup
- **Change app colors (Green income, Red expenses, Amber warnings, dark/light theme)**: `ui/theme/Color.kt` and `ui/theme/Theme.kt`
- **Change font sizes or weights globally**: `ui/theme/Type.kt`
- **Change bottom navigation tab names, icons, or Back button behavior**: `Navigation.kt`
- **App launch, notification deep links, crash dialog**: `MainActivity.kt` and `util/CrashHandler.kt`
- **In-app APK updater popup or GitHub repo settings**: `data/repository/AppUpdateRepository.kt` and `ui/update/UpdateDialog.kt`
- **App version number (`versionCode` / `versionName`)**: `app/build.gradle.kts`

### Home Screen (Bento Dashboard)
- **Change which tiles are on Home by default or whether a tile pairs 2-up (`isBentoTile`)**: `domain/HomeModuleModels.kt`
- **Change how Home arranges the Bento Grid vs Reorder mode**: `ui/dashboard/DashboardScreen.kt`
- **Edit the Top Monthly Hero card (End Buffer, Est. Income, Obligations, Monthly Net, Breakdown sheet)**: `ui/dashboard/UnifiedMonthlyHeroCard.kt`
- **Edit compact Bento tiles (`Safe to Spend`, `Due This Check`, `Work Travel`, `Time Clock`, `Cash Buffer`, `Debt Focus`, `Stocks`, `Recent Activity` feed)**: `ui/dashboard/BentoDashboardTiles.kt`
- **Edit how Home computes monthly income, stocks, and dashboard data**: `ui/dashboard/DashboardViewModel.kt`
- **Edit Customize Home Modules popup sheet**: `ui/dashboard/DashboardModules.kt`
- **Edit Pending Actions / Top Categories / Missing Receipts strip / Edit Balance dialog**: `ui/dashboard/DashboardHelperComponents.kt`

### Cash Flow Tab, Paychecks, Calendar & Time Clock
- **Paydays, work periods (`Sun–Sat` / `Mon–Sun`), US bank holiday shifts, monthly per-cycle income (`calculateMonthlyIncomeBreakdown`), Safe-to-Spend math**: `domain/PaycheckCalculator.kt` and `domain/BankHolidayUtil.kt`
- **Overtime thresholds, holiday pay, sick pay, past-period hour math**: `domain/WageCalculator.kt` and `data/repository/WageRepository.kt`
- **3-Paycheck / 5-Paycheck calendar countdown number & popup info**: `ui/cashflow/CashFlowCalendarCard.kt`
- **Cash Flow screen layout & sub-tabs (`Cash Flow` / `Transactions`)**: `ui/cashflow/CashFlowScreen.kt`
- **Due This Pay Cycle card & Safe-to-Spend hero card**: `ui/cashflow/CashFlowHeroCard.kt`
- **Time Clock punch card, Weekly/Past Period hours editor, Payout breakdown**: `ui/cashflow/CashFlowWageHoursCard.kt`
- **Pay Schedule settings dialog & Past Period hours/holiday/sick modal**: `ui/cashflow/CashFlowDialogs.kt`
- **Cash Flow data wiring & actions**: `ui/debts/DebtsViewModel.kt` (shared by both Cash Flow and Bills & Debt)

### Bills & Debts Tab
- **Bill recurring schedule (`Weekly`, `Bi-Weekly`, `Monthly`, `Quarterly`, `Annual`)**: `data/model/Bill.kt`
- **Debt payoff Snowball vs Avalanche optimizer math & amortization**: `domain/DebtCalculator.kt`
- **Bills & Debts unified cards, Bills detail sheet, Debt detail screen**: `ui/debts/DebtsScreen.kt`, `ui/debts/DebtsObligationCards.kt`, `ui/debts/BillDetailBottomSheet.kt`, `ui/debts/DebtDetailScreen.kt`
- **Keeping linked Transactions, Bills, and Debts synced when paying, linking, or deleting**: `data/repository/ObligationTransactionSyncHelper.kt`

### Work Travel, Per Diem, Refundables & Vault
- **Per diem / weekly bonus defaults (`$45/day`, `$100` Business, `$250` CAT), saving weeks & refunds**: `data/repository/TravelRepository.kt`
- **Per diem & bonus formulas, period history archiving, Vault receipt matching rules**: `domain/TravelModels.kt`
- **Work Travel Hub tabs (`Per Diem & Bonus`, `Refundable`, `Travel Vault`) & Rates Editor dialog**: `ui/travel/TravelScreen.kt`, `ui/travel/TravelViewModel.kt`, `ui/travel/TravelVaultRecordSheet.kt`

### Transactions, Receipts, Bank Notifications & CSV Import
- **Spending / internal transfer / credit-card payment / refund rules**: `domain/TransactionSpendingRules.kt`
- **Automatic transaction categorization keywords**: `domain/AutoCategorizer.kt`
- **Add / Edit transaction & Receipt camera OCR scanner**: `ui/transactions/AddTransactionScreen.kt`, `ui/transactions/TransactionDetailSheet.kt`, `service/ReceiptParser.kt`, `data/repository/ReceiptRepository.kt`
- **Swipe-to-Categorize screen**: `ui/categorize/SwipeCategorizeScreen.kt`
- **CSV bank statement importer**: `ui/csvimport/CsvImportScreen.kt`, `ui/csvimport/CsvImportViewModel.kt`
- **Background bank/SMS notification capture & parser regex rules**: `service/FinanceNotificationListenerService.kt`, `service/NotificationParser.kt`, `data/repository/NotificationFilterRepository.kt`

### Invest, Analytics, Widgets, Backup & Settings
- **Portfolio holdings & "What If" S&P 500/benchmark math**: `ui/opportunity/OpportunityScreen.kt`, `ui/opportunity/OpportunityViewModel.kt`, `domain/InvestmentProjector.kt`, `data/repository/MarketDataRepository.kt`
- **Charts & spending analytics**: `domain/AnalyticsEngine.kt`, `ui/analytics/AnalyticsScreen.kt`, `ui/analytics/components/`
- **Settings, JSON/Receipt Backup & Restore, Monitored Banking Apps, Spending Thresholds**: `ui/settings/SettingsScreen.kt`, `data/repository/DataBackupManager.kt`
- **Android Home-Screen Widgets**: `widget/FinanceWidgets.kt`, `widget/WidgetDataLoader.kt`, `widget/WidgetRenderer.kt`

---

## 3. Safe Editing Tips Before You Change Code
1. **Start with text, numbers, colors, and spacing**: Changing UI labels (`Text("...")`), padding (`16.dp`), defaults (`45f`), or colors (`Color.kt`) is generally safe.
2. **Keep IDs & database columns intact**: Avoid renaming fields in `@Entity` files (`data/model/`) or Room table/column names (`AppDatabase.kt`) unless you also add a database `Migration`.
3. **Run the safety check after editing**: In Android Studio's terminal (or PowerShell), run:
   ```powershell
   .\gradlew.bat cleanTestDebugUnitTest testDebugUnitTest --no-daemon
   ```
   If it prints `BUILD SUCCESSFUL`, all checks compiled and passed!
