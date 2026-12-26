package tech.idct.weighttracker.e2e

import tech.idct.weighttracker.domain.AppSettings
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.AppUiState
import java.time.LocalDate

/**
 * A plan from 330.5 lb down to 265.0 whose day was yesterday, with [nowKg] on the scale today:
 * reached from 120.2 kg down, and missed above it. Three digits and a decimal are as wide as a
 * weight gets, and it is somebody in pounds who has them on every line.
 */
internal fun planInPounds(nowKg: Float): AppUiState {
    val today = LocalDate.now()
    val start = today.minusDays(100)
    return AppUiState(
        loading = false,
        entries = listOf(start to 149.9f, today to nowKg).map { (day, kg) -> WeightEntry(day, kg, EntrySource.MANUAL) },
        plan = Plan(
            startDate = start, startKg = 149.9f, targetKg = 120.2f,
            mode = PlanMode.BY_DATE, targetDate = today.minusDays(1), ratePerWeek = null,
        ),
        settings = AppSettings(onboardingComplete = true, unit = WeightUnit.LB),
        today = today,
    )
}
