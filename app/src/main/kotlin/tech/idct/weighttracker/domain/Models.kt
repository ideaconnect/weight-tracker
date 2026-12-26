package tech.idct.weighttracker.domain

import java.time.LocalDate
import java.time.LocalTime

/** Display unit only — stored data is always kilograms (§3). */
enum class WeightUnit { KG, LB;
    val label: String get() = if (this == KG) "kg" else "lb"
}

enum class ThemeChoice { DARK, LIGHT, SYSTEM }

/** Where an entry came from. Manual always wins over sync (§4). */
enum class EntrySource { MANUAL, HEALTH_CONNECT }

/** §5: the target weight is always required; what varies is which of date or pace is fixed. */
enum class PlanMode { BY_DATE, AT_PACE, NO_DEADLINE }

data class WeightEntry(
    val date: LocalDate,
    val kg: Float,
    val source: EntrySource,
    val hcRecordId: String? = null,
    val recordedAt: Long? = null,
)

data class Plan(
    val startDate: LocalDate,
    val startKg: Float,
    val targetKg: Float,
    val mode: PlanMode,
    val targetDate: LocalDate?,
    val ratePerWeek: Float?,
) {
    /**
     * What an ending is remembered under, so that each is shown once per plan. It survives
     * an edit that keeps the goal.
     */
    val key: String get() = "$startDate|$targetKg|$mode"

    /** The same plan aimed elsewhere: the first day and its weight stay (section 3). */
    fun edited(targetKg: Float, mode: PlanMode, targetDate: LocalDate?, ratePerWeek: Float?): Plan = copy(
        targetKg = targetKg,
        mode = mode,
        targetDate = targetDate.takeIf { mode == PlanMode.BY_DATE },
        ratePerWeek = ratePerWeek.takeIf { mode == PlanMode.AT_PACE },
    )
}

data class AppSettings(
    val unit: WeightUnit = WeightUnit.KG,
    val theme: ThemeChoice = ThemeChoice.SYSTEM,
    val healthConnectEnabled: Boolean = false,
    val backgroundSyncEnabled: Boolean = false,
    val lastSyncAt: Long? = null,
    val reminderEnabled: Boolean = false,
    val reminderTime: LocalTime = LocalTime.of(8, 0),
    val quickLogFromNotification: Boolean = true,
    val onboardingComplete: Boolean = false,
    val signedInEmail: String? = null,
    val backupEnabled: Boolean = false,
    /** The plan whose trophy was shown, by its [Plan.key], and the one whose "Time is up" was. */
    val celebratedPlanKey: String? = null,
    val missedPlanKey: String? = null,
) {
    /**
     * Whether anything is to be synced while the app is closed. The second switch is kept
     * while Health Connect is off, so by itself it says nothing.
     */
    val wantsBackgroundSync: Boolean get() = healthConnectEnabled && backgroundSyncEnabled

    /**
     * These settings without an ending that has not happened after all. A slip of the
     * finger or somebody else on the scale can meet the goal, and once that weight is
     * corrected the plan runs on. Its real end is still to come, and is to be shown then.
     */
    fun withoutEndingsUndone(stats: PlanStats): AppSettings = copy(
        celebratedPlanKey = celebratedPlanKey.takeIf { it != stats.plan.key || stats.reached },
        missedPlanKey = missedPlanKey.takeIf { it != stats.plan.key || stats.targetDatePassed },
    )
}
