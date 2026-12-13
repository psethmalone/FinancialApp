package com.example.financehome.data.repository

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.financehome.R
import com.example.financehome.data.local.AppDatabase
import com.example.financehome.data.model.ShiftStatus
import com.example.financehome.data.model.TimePunchEntity
import com.example.financehome.domain.LiveCashBufferState
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.SafeToSpendStatus
import com.example.financehome.domain.WageCalculator
import com.example.financehome.domain.WageConfig
import com.example.financehome.widget.TimeClockWidgetProvider
import com.example.financehome.widget.TimeClockWidgetState
import com.example.financehome.widget.WidgetRenderer
import com.example.financehome.widget.WidgetSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h915dp")
class WageRepositoryTimePunchTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var wageRepo: WageRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("finance_wage_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        wageRepo = WageRepository(context, db.wageDao())
    }

    @After
    fun tearDown() {
        db.close()
        context.getSharedPreferences("finance_wage_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun epochMillis(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(LocalTime.of(hour, minute)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun advanceShiftPunch_cyclesAllFourStatesSubtractsLunchAndSyncsWeeks() = runBlocking {
        val cycleStart = LocalDate.of(2026, 3, 6)
        val paycheckConfig = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            typicalTakeHomePay = 1800.0,
            anchorPayDateEpochDay = cycleStart.toEpochDay()
        )
        // Preserve custom holiday inputs across time clock sync
        wageRepo.setHolidayInputs(week1HolidayHours = 8.0, week1HolidayBonusAmount = 50.0)

        val day1 = LocalDate.of(2026, 3, 9) // Week 1

        // Tap 1: CLOCKED_OUT -> WORKING
        val p1 = wageRepo.advanceShiftPunch(
            paycheckConfig = paycheckConfig,
            nowMillis = epochMillis(day1, 8, 0),
            today = day1,
            refreshWidgets = false
        )
        assertEquals(ShiftStatus.WORKING.name, p1.status)
        assertNotNull(p1.clockInTime)
        assertNull(p1.lunchOutTime)

        // Tap 2: WORKING -> ON_LUNCH
        val p2 = wageRepo.advanceShiftPunch(
            paycheckConfig = paycheckConfig,
            nowMillis = epochMillis(day1, 12, 0),
            today = day1,
            refreshWidgets = false
        )
        assertEquals(ShiftStatus.ON_LUNCH.name, p2.status)
        assertNotNull(p2.lunchOutTime)
        assertEquals(4 * 3_600_000L, p2.netWorkedMillis)

        // Tap 3: ON_LUNCH -> POST_LUNCH
        val p3 = wageRepo.advanceShiftPunch(
            paycheckConfig = paycheckConfig,
            nowMillis = epochMillis(day1, 12, 30),
            today = day1,
            refreshWidgets = false
        )
        assertEquals(ShiftStatus.POST_LUNCH.name, p3.status)
        assertNotNull(p3.lunchInTime)

        // Tap 4: POST_LUNCH -> CLOCKED_OUT (8:00 -> 17:00 = 9h minus 30m lunch = 8.5h)
        val p4 = wageRepo.advanceShiftPunch(
            paycheckConfig = paycheckConfig,
            nowMillis = epochMillis(day1, 17, 0),
            today = day1,
            refreshWidgets = false
        )
        assertEquals(ShiftStatus.CLOCKED_OUT.name, p4.status)
        assertNotNull(p4.clockOutTime)
        assertEquals((8.5 * 3_600_000L).toLong(), p4.netWorkedMillis)
        assertNull(wageRepo.getActiveShiftSync())

        // Verify synced to Week 1 while Week 2 and holiday inputs stay preserved
        assertEquals(8.5, wageRepo.wageConfig.value.week1Hours, 0.01)
        assertEquals(40.0, wageRepo.wageConfig.value.week2Hours, 0.01)
        assertEquals(8.0, wageRepo.wageConfig.value.week1HolidayHours, 0.01)
        assertEquals(50.0, wageRepo.wageConfig.value.week1HolidayBonusAmount, 0.01)

        // Verify Room pay_period_wages mirror persisted
        val storedPeriod = db.wageDao().getCurrentWagePeriodSync()
        assertNotNull(storedPeriod)
        assertEquals(8.5, storedPeriod!!.week1Hours, 0.01)

        // Log a shift in Week 2 (2026-03-16) and confirm Week 2 updates cleanly
        val dayW2 = LocalDate.of(2026, 3, 16)
        wageRepo.saveManualTimePunch(
            punch = TimePunchEntity(
                shiftDate = dayW2.toString(),
                shiftDateEpochDay = dayW2.toEpochDay(),
                clockInTime = epochMillis(dayW2, 7, 30),
                lunchOutTime = epochMillis(dayW2, 12, 0),
                lunchInTime = epochMillis(dayW2, 12, 30),
                clockOutTime = epochMillis(dayW2, 18, 0) // 10.0h net
            ),
            paycheckConfig = paycheckConfig,
            refreshWidgets = false
        )
        assertEquals(8.5, wageRepo.wageConfig.value.week1Hours, 0.01)
        assertEquals(10.0, wageRepo.wageConfig.value.week2Hours, 0.01)
    }

    @Test
    fun manualEditDeleteAndResetActiveShift_updatesNetHoursAndWeekSync() = runBlocking {
        val cycleStart = LocalDate.of(2026, 3, 6)
        val paycheckConfig = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            anchorPayDateEpochDay = cycleStart.toEpochDay()
        )
        val day1 = LocalDate.of(2026, 3, 9)

        // Start a shift and cancel via resetActiveShift without wiping manual Week 1 hours
        wageRepo.advanceShiftPunch(
            paycheckConfig = paycheckConfig,
            nowMillis = epochMillis(day1, 9, 0),
            today = day1,
            refreshWidgets = false
        )
        assertNotNull(wageRepo.getActiveShiftSync())
        wageRepo.resetActiveShift(refreshWidgets = false)
        assertNull(wageRepo.getActiveShiftSync())
        assertEquals(40.0, wageRepo.wageConfig.value.week1Hours, 0.01)

        // Save manual shift (6.0h), verify Week 1 -> 6.0, then delete -> Week 1 -> 0.0
        val saved = wageRepo.saveManualTimePunch(
            punch = TimePunchEntity(
                shiftDate = day1.toString(),
                shiftDateEpochDay = day1.toEpochDay(),
                clockInTime = epochMillis(day1, 9, 0),
                clockOutTime = epochMillis(day1, 15, 0)
            ),
            paycheckConfig = paycheckConfig,
            refreshWidgets = false
        )
        assertEquals(6.0, wageRepo.wageConfig.value.week1Hours, 0.01)

        wageRepo.deleteTimePunch(saved, paycheckConfig, refreshWidgets = false)
        assertEquals(0.0, wageRepo.wageConfig.value.week1Hours, 0.01)
    }

    @Test
    fun timeClockWidgetRenderer_updatesLabelsAcrossAllFourShiftStates() {
        val manager = AppWidgetManager.getInstance(context)
        val shadowManager = Shadows.shadowOf(manager)
        val widgetId = 77
        shadowManager.bindAppWidgetId(widgetId, ComponentName(context, TimeClockWidgetProvider::class.java))

        fun renderForState(tcState: TimeClockWidgetState): android.view.View {
            val snapshot = WidgetSnapshot(
                cashBuffer = LiveCashBufferState(anchorBalance = 1000.0, anchorTimestampMillis = 0L, liveBalance = 1000.0, netDeltaSinceAnchor = 0.0),
                safeToSpend = SafeToSpendStatus.empty(),
                projectedEndOfMonthBuffer = 500.0,
                billsWindowLabel = "Mar 6 – Mar 20",
                billsUnpaidTotal = 0.0,
                billsItems = emptyList(),
                stockQuotes = emptyList(),
                monthlySurplus = 100.0,
                projected5Year = 1000.0,
                projected10Year = 2000.0,
                timeClock = tcState
            )
            WidgetRenderer.updateTimeClockWidgets(context, manager, intArrayOf(widgetId), snapshot)
            return shadowManager.getViewFor(widgetId)
        }

        val day = LocalDate.of(2026, 3, 9)
        val inTs = epochMillis(day, 8, 0)
        val lunchTs = epochMillis(day, 12, 5)
        val backTs = epochMillis(day, 12, 35)
        val outTs = epochMillis(day, 17, 0)

        val v0 = renderForState(TimeClockWidgetState(ShiftStatus.CLOCKED_OUT, outTs, 8.5, 8.5, 8.5, 40.0))
        assertEquals("Punch In", v0.findViewById<TextView>(R.id.widget_btn_punch).text.toString())
        assertEquals("CLOCKED OUT", v0.findViewById<TextView>(R.id.widget_timeclock_status_badge).text.toString())
        assertTrue(v0.findViewById<TextView>(R.id.widget_timeclock_punch_time).text.toString().startsWith("Last out:"))

        val v1 = renderForState(TimeClockWidgetState(ShiftStatus.WORKING, inTs, 4.0, 4.0, 8.5, 40.0))
        assertEquals("Start Lunch", v1.findViewById<TextView>(R.id.widget_btn_punch).text.toString())
        assertEquals("WORKING", v1.findViewById<TextView>(R.id.widget_timeclock_status_badge).text.toString())
        assertTrue(v1.findViewById<TextView>(R.id.widget_timeclock_punch_time).text.toString().startsWith("In:"))

        val v2 = renderForState(TimeClockWidgetState(ShiftStatus.ON_LUNCH, lunchTs, 4.08, 4.08, 8.5, 40.0))
        assertEquals("End Lunch", v2.findViewById<TextView>(R.id.widget_btn_punch).text.toString())
        assertEquals("ON LUNCH", v2.findViewById<TextView>(R.id.widget_timeclock_status_badge).text.toString())
        assertTrue(v2.findViewById<TextView>(R.id.widget_timeclock_punch_time).text.toString().startsWith("Lunch:"))

        val v3 = renderForState(TimeClockWidgetState(ShiftStatus.POST_LUNCH, backTs, 5.5, 5.5, 8.5, 40.0))
        assertEquals("Clock Out", v3.findViewById<TextView>(R.id.widget_btn_punch).text.toString())
        assertEquals("POST LUNCH", v3.findViewById<TextView>(R.id.widget_timeclock_status_badge).text.toString())
        assertTrue(v3.findViewById<TextView>(R.id.widget_timeclock_punch_time).text.toString().startsWith("Back:"))
    }

    @Test
    fun timeClockWidgetProvider_isRegisteredInManifestAndRendersFallback() {
        val updateIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
        val receivers = context.packageManager.queryBroadcastReceivers(
            updateIntent,
            PackageManager.GET_META_DATA
        )
        val providerResolve = receivers.firstOrNull {
            it.activityInfo.name == TimeClockWidgetProvider::class.java.name
        }
        assertNotNull("TimeClockWidgetProvider must be registered in AndroidManifest", providerResolve)
        assertTrue(providerResolve!!.activityInfo.exported)
        val metaData = providerResolve.activityInfo.metaData
        assertNotNull("TimeClockWidgetProvider must declare appwidget provider meta-data", metaData)
        assertTrue(metaData.containsKey(AppWidgetManager.META_DATA_APPWIDGET_PROVIDER))

        val punchReceivers = context.packageManager.queryBroadcastReceivers(
            Intent(TimeClockWidgetProvider.ACTION_PUNCH_ACTION),
            0
        )
        assertTrue(
            "ACTION_PUNCH_ACTION must resolve to TimeClockWidgetProvider",
            punchReceivers.any { it.activityInfo.name == TimeClockWidgetProvider::class.java.name }
        )

        val manager = AppWidgetManager.getInstance(context)
        val shadowManager = Shadows.shadowOf(manager)
        val widgetId = 88
        shadowManager.bindAppWidgetId(widgetId, ComponentName(context, TimeClockWidgetProvider::class.java))
        WidgetRenderer.updateTimeClockState(context, manager, intArrayOf(widgetId), TimeClockWidgetState())
        val view = shadowManager.getViewFor(widgetId)
        assertEquals("Punch In", view.findViewById<TextView>(R.id.widget_btn_punch).text.toString())
    }

    @Test
    fun alignedWorkPeriod_assignsWeek2ShiftsAndResyncsAfterScheduleChange() = runBlocking {
        // Bi-weekly payday Fri Dec 11, 2026; Sun–Sat work pay period runs Nov 22 – Dec 5
        // (Week 1 = Nov 22..28, Week 2 = Nov 29..Dec 5).
        val dec11Payday = LocalDate.of(2026, 12, 11)
        val dec3 = LocalDate.of(2026, 12, 3) // Thursday of Week 2 in Nov 22–Dec 5

        val suggestedStart = PaycheckCalculator.suggestWorkPeriodStart(
            anchorPayDate = dec11Payday,
            frequency = PayFrequency.BI_WEEKLY,
            weekEndDay = DayOfWeek.SATURDAY
        )
        assertEquals(LocalDate.of(2026, 11, 22), suggestedStart)

        val unalignedConfig = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            anchorPayDateEpochDay = dec11Payday.toEpochDay()
        )
        val alignedConfig = unalignedConfig.copy(
            anchorWorkPeriodStartEpochDay = suggestedStart.toEpochDay()
        )

        val alignedPeriod = PaycheckCalculator.getActiveWorkPeriod(alignedConfig, dec3)
        assertEquals(LocalDate.of(2026, 11, 22), alignedPeriod.startDate)
        assertEquals(LocalDate.of(2026, 12, 6), alignedPeriod.endDate)
        assertEquals(2, alignedPeriod.weekNumberFor(dec3))

        // Step 1: Log an 8h shift on Dec 3 while unaligned -> lands in payday-based Week 1 (Nov 27..Dec 3)
        wageRepo.advanceShiftPunch(unalignedConfig, epochMillis(dec3, 8, 0), dec3, refreshWidgets = false)
        wageRepo.advanceShiftPunch(unalignedConfig, epochMillis(dec3, 12, 0), dec3, refreshWidgets = false)
        wageRepo.advanceShiftPunch(unalignedConfig, epochMillis(dec3, 12, 30), dec3, refreshWidgets = false)
        wageRepo.advanceShiftPunch(unalignedConfig, epochMillis(dec3, 16, 30), dec3, refreshWidgets = false)
        assertEquals(8.0, wageRepo.wageConfig.value.week1Hours, 0.01)

        // Step 2: Align work pay period to Sun–Sat & resync -> Dec 3 moves to Week 2 cleanly and clears stale W1
        wageRepo.resyncAfterPayScheduleChange(
            oldConfig = unalignedConfig,
            newConfig = alignedConfig,
            referenceDate = dec3,
            refreshWidgets = false
        )
        assertEquals(0.0, wageRepo.wageConfig.value.week1Hours, 0.01)
        assertEquals(8.0, wageRepo.wageConfig.value.week2Hours, 0.01)

        // Step 3: Add a Week 1 shift (Nov 24) and confirm both Week 1 and Week 2 hold their exact shifts
        val nov24 = LocalDate.of(2026, 11, 24)
        wageRepo.saveManualTimePunch(
            punch = TimePunchEntity(
                shiftDate = nov24.toString(),
                shiftDateEpochDay = nov24.toEpochDay(),
                clockInTime = epochMillis(nov24, 9, 0),
                clockOutTime = epochMillis(nov24, 17, 0)
            ),
            paycheckConfig = alignedConfig,
            refreshWidgets = false
        )
        assertEquals(8.0, wageRepo.wageConfig.value.week1Hours, 0.01)
        assertEquals(8.0, wageRepo.wageConfig.value.week2Hours, 0.01)
        assertEquals(16.0, wageRepo.getCycleWorkedHoursSync(alignedConfig, dec3), 0.01)
    }

    @Test
    fun endedPayPeriodsPartitionIntoHistoryAndPreviousPeriodHoursDoNotOverwriteActivePeriod() = runBlocking {
        // Active period on Dec 8: Sun Dec 6 – Sat Dec 19; Ended period: Sun Nov 22 – Sat Dec 5
        val dec11Payday = LocalDate.of(2026, 12, 11)
        val nov22Start = PaycheckCalculator.suggestWorkPeriodStart(
            anchorPayDate = dec11Payday,
            frequency = PayFrequency.BI_WEEKLY,
            weekEndDay = DayOfWeek.SATURDAY
        )
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            anchorPayDateEpochDay = dec11Payday.toEpochDay(),
            anchorWorkPeriodStartEpochDay = nov22Start.toEpochDay()
        )
        val dec8 = LocalDate.of(2026, 12, 8)
        wageRepo.setHours(week1 = 12.0, week2 = 0.0)

        val endedPeriods = WageCalculator.previousWorkPeriods(config, currentDate = dec8, count = 4)
        assertTrue(endedPeriods.isNotEmpty())
        val nov22Period = endedPeriods.first()
        assertEquals(LocalDate.of(2026, 11, 22), nov22Period.startDate)
        assertEquals(LocalDate.of(2026, 12, 6), nov22Period.endDate)

        // Backfill hours for the ended previous period without affecting Dec 8 active period hours
        wageRepo.savePreviousPayPeriodHours(
            period = nov22Period,
            week1Hours = 42.0,
            week2Hours = 40.0,
            paycheckConfig = config,
            activeToday = dec8,
            notes = "Forgot to punch Nov 22 period",
            refreshWidgets = false
        )

        // Active period hours stay untouched
        assertEquals(12.0, wageRepo.wageConfig.value.week1Hours, 0.01)
        assertEquals(0.0, wageRepo.wageConfig.value.week2Hours, 0.01)

        val history = WageCalculator.partitionPunchesByPayPeriod(
            punches = db.wageDao().getAllTimePunchesList(),
            paycheckConfig = config,
            wageConfig = WageConfig(hourlyWage = 30.0, overtimeMultiplier = 1.5, standardWeeklyHours = 40.0),
            currentDate = dec8
        )
        assertEquals(1, history.size)
        val firstGroup = history.first()
        assertEquals(nov22Period.startDate.toEpochDay(), firstGroup.periodStartEpochDay)
        assertEquals(42.0, firstGroup.week1Hours, 0.01)
        assertEquals(40.0, firstGroup.week2Hours, 0.01)
        assertEquals(82.0, firstGroup.totalHours, 0.01)
        // W1: 40*30 + 2*45 = 1290; W2: 40*30 = 1200 -> 2490
        assertEquals(2490.0, firstGroup.estimatedGrossPay, 0.01)
    }

    @Test
    fun endedPayPeriodHolidayAndSickPayCalculateGrossAndPreserveActivePeriod() = runBlocking {
        val dec11Payday = LocalDate.of(2026, 12, 11)
        val nov22Start = PaycheckCalculator.suggestWorkPeriodStart(
            anchorPayDate = dec11Payday,
            frequency = PayFrequency.BI_WEEKLY,
            weekEndDay = DayOfWeek.SATURDAY
        )
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            anchorPayDateEpochDay = dec11Payday.toEpochDay(),
            anchorWorkPeriodStartEpochDay = nov22Start.toEpochDay()
        )
        val dec8 = LocalDate.of(2026, 12, 8)
        wageRepo.setHours(week1 = 16.0, week2 = 0.0)

        val pastPeriod = WageCalculator.previousWorkPeriods(config, currentDate = dec8, count = 4).first()

        // Week 1: 32h worked + 8h Holiday + $100 flat holiday bonus
        // Week 2: 0h worked (all PTO!) + 16h Sick + $50 flat sick pay
        wageRepo.savePreviousPayPeriodHours(
            period = pastPeriod,
            week1Hours = 32.0,
            week2Hours = 0.0,
            paycheckConfig = config,
            activeToday = dec8,
            notes = "Thanksgiving & flu recovery",
            refreshWidgets = false,
            week1HolidayHours = 8.0,
            week1HolidayPayAmount = 100.0,
            week2SickHours = 16.0,
            week2SickPayAmount = 50.0
        )

        // Active cycle stays untouched
        assertEquals(16.0, wageRepo.wageConfig.value.week1Hours, 0.01)
        assertEquals(0.0, wageRepo.wageConfig.value.week2Hours, 0.01)

        val history = WageCalculator.partitionPunchesByPayPeriod(
            punches = db.wageDao().getAllTimePunchesList(),
            paycheckConfig = config,
            wageConfig = WageConfig(
                hourlyWage = 30.0,
                overtimeMultiplier = 1.5,
                holidayPayMultiplier = 1.5,
                standardWeeklyHours = 40.0
            ),
            currentDate = dec8
        )
        assertEquals(1, history.size)
        val group = history.first()
        assertEquals(2, group.shifts.size)
        assertEquals(32.0, group.week1Hours, 0.01)
        assertEquals(0.0, group.week2Hours, 0.01)
        assertEquals(8.0, group.totalHolidayHours, 0.01)
        assertEquals(460.0, group.totalHolidayPay, 0.01) // 8 * 45 + 100
        assertEquals(16.0, group.totalSickHours, 0.01)
        assertEquals(530.0, group.totalSickPay, 0.01) // 16 * 30 + 50
        // Gross = (32*30 = 960) + Holiday 460 + Sick 530 = 1950
        assertEquals(1950.0, group.estimatedGrossPay, 0.01)
    }

    @Test
    fun setWeekPtoInputs_persistsSickAndHolidayHoursAcrossReloadAndClearsOnPeriodReset() {
        wageRepo.setWeekPtoInputs(weekNumber = 1, holidayHours = 8.0, sickHours = 4.0)
        wageRepo.setWeekPtoInputs(weekNumber = 2, holidayHours = 0.0, sickHours = 8.0)

        assertEquals(8.0, wageRepo.wageConfig.value.week1HolidayHours, 0.01)
        assertEquals(4.0, wageRepo.wageConfig.value.week1SickHours, 0.01)
        assertEquals(0.0, wageRepo.wageConfig.value.week2HolidayHours, 0.01)
        assertEquals(8.0, wageRepo.wageConfig.value.week2SickHours, 0.01)
        assertEquals(0.0, wageRepo.wageConfig.value.week1HolidayBonusAmount, 0.01)

        // Verify SharedPreferences persistence survives recreating the repository
        val reloaded = WageRepository(context, db.wageDao())
        assertEquals(4.0, reloaded.wageConfig.value.week1SickHours, 0.01)
        assertEquals(8.0, reloaded.wageConfig.value.week2SickHours, 0.01)

        reloaded.resetForNextPayPeriod()
        assertEquals(0.0, reloaded.wageConfig.value.week1HolidayHours, 0.01)
        assertEquals(0.0, reloaded.wageConfig.value.week1SickHours, 0.01)
        assertEquals(0.0, reloaded.wageConfig.value.week2SickHours, 0.01)
    }
}
