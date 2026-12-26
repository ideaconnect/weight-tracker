package tech.idct.weighttracker.widget

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import tech.idct.weighttracker.data.repo.WeightRepository
import tech.idct.weighttracker.domain.AppSettings
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanStats
import tech.idct.weighttracker.domain.ThemeChoice
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.Tone
import tech.idct.weighttracker.work.DayChange
import java.time.LocalDate

/**
 * One read of the local database, shared by every widget size. Each reads the
 * same local data and needs no network (section 8).
 */
data class WidgetData(
    val unlocked: Boolean,
    val unit: WeightUnit,
    val dark: Boolean,
    /** The theme is on System, so [dark] is only what the phone is in right now. */
    val followsSystem: Boolean = false,
    /** The reader's text size, which every row of a widget is measured at. */
    val fontScale: Float = 1f,
    val plan: Plan?,
    val stats: PlanStats?,
    val entries: List<WeightEntry>,
    val today: LocalDate,
) {
    val hasPlan: Boolean get() = plan != null && stats != null

    /**
     * The last reading on or before today, whether or not there is a plan.
     *
     * [stats] carries the same figure but only exists when a plan does, and a locked
     * widget has to be able to say something on a phone that has weights and no goal.
     * "On or before today" for the reason `PlanMath.stats` filters the same way: a
     * row stamped 2036 by a phone whose clock was wrong is not today's weight.
     */
    val latestKg: Float? get() = entries.lastOrNull { !it.date.isAfter(today) }?.kg
    val behind: Boolean get() = stats?.behind == true

    /** The plan ended without its goal: it stopped, or its date has gone by. */
    val overWithoutGoal: Boolean
        get() = stats?.let { it.stopped || it.targetDatePassed && !it.reached } == true

    /**
     * Everything a widget draws, as one string, so two snapshots can be compared
     * without comparing two months of weights.
     *
     * [WidgetUpdater] uses it to skip a repaint that would draw what is already on
     * the launcher. It therefore has to name every input the pictures depend on and
     * nothing that changes on its own: the day is here because every derived number
     * hangs off it, and `entries` is reduced to its size and its last reading, which
     * is what the charts' right-hand end and every figure beside them are drawn from.
     * A change further back in the history arrives with a changed count or a changed
     * last row in practice, and where it does not, the ten-second window this is
     * trusted for closes over it.
     */
    fun fingerprint(): String {
        val last = entries.lastOrNull()
        return listOf(
            unlocked, unit, dark, followsSystem, fontScale, today,
            plan?.startDate, plan?.startKg, plan?.targetKg, plan?.targetDate, plan?.mode,
            entries.size, last?.date, last?.kg, last?.source,
            stats?.aheadKg, stats?.behind, stats?.progress, stats?.state,
            stats?.neededPerDay, stats?.projectedFinish, stats?.weekChangeKg,
        ).joinToString("|")
    }

    companion object {
        /** A one-shot read, for the first frame of a new Glance session. */
        suspend fun load(context: Context): WidgetData {
            val repo = WeightRepository.get(context)
            return build(
                context = context,
                entries = repo.entries(),
                plan = repo.plan(),
                settings = repo.settings(),
                unlocked = repo.isUnlocked(),
            )
        }

        /**
         * The same snapshot as a flow.
         *
         * This has to be collected inside `provideContent`, not read before it. Glance
         * keeps a session alive for a while after an update, and a later update
         * recomposes that session's existing content rather than calling
         * `provideGlance` again — so anything loaded outside the composition is frozen
         * at the value it had when the session started, and a theme or unit change
         * would not reach a placed widget until the session expired.
         */
        fun flow(context: Context): Flow<WidgetData> {
            val repo = WeightRepository.get(context)
            return combine(
                repo.observeEntries(),
                repo.observePlan(),
                repo.observeSettings(),
                repo.observeUnlocked(),
                // The fifth source is what no table knows. Every number below hangs off
                // "today", and none of the four above emits merely because the day
                // turned — so without this a session that outlived midnight
                // recomposed yesterday's snapshot however often it was asked to
                // redraw. [DayChange.today] says when the day really moved, and
                // [PhoneLook.now] when the phone went dark or changed its text size;
                // both are read again in [build], which is correct whichever source
                // woke the combine up.
                combine(DayChange.today, PhoneLook.now) { _, _ -> },
            ) { entries, plan, settings, unlocked, _ ->
                build(context, entries, plan, settings, unlocked)
            }
        }

        /** Section 8: widgets follow the app's theme setting, not only the phone's. */
        internal fun isDark(theme: ThemeChoice, night: Boolean): Boolean = when (theme) {
            ThemeChoice.DARK -> true
            ThemeChoice.LIGHT -> false
            ThemeChoice.SYSTEM -> night
        }

        private fun build(
            context: Context,
            entries: List<WeightEntry>,
            plan: Plan?,
            settings: AppSettings,
            unlocked: Boolean,
        ): WidgetData {
            val today = LocalDate.now()
            val stats = plan?.let { PlanMath.stats(it, entries, today) }

            val phone = PhoneLook.of(context.resources.configuration)
            return WidgetData(
                unlocked = unlocked,
                unit = settings.unit,
                dark = isDark(settings.theme, phone.night),
                followsSystem = settings.theme == ThemeChoice.SYSTEM,
                fontScale = phone.fontScale,
                plan = plan,
                stats = stats,
                entries = entries,
                today = today,
            )
        }
    }
}

/** The section 12 palette, as plain integers for the widget's own drawing. */
class WidgetPalette(dark: Boolean, behind: Boolean) {
    val background = if (dark) 0xFF0D0D0D.toInt() else 0xFFFAFAFA.toInt()
    val surfaceAlt = if (dark) 0xFF161616.toInt() else 0xFFF2F2F2.toInt()
    val outline = if (dark) 0xFF242424.toInt() else 0xFFE4E4E4.toInt()
    /** WtColors.grid: fainter than [outline], because a gridline is not a border. */
    val grid = if (dark) 0xFF1D1D1D.toInt() else 0xFFECECEC.toInt()
    val onSurface = if (dark) 0xFFF3F3F3.toInt() else 0xFF121212.toInt()
    val muted = if (dark) 0xFF8B8B8B.toInt() else 0xFF6B6B6B.toInt()
    // The light pair is darker than it looks in a design tool: see LightWtColors.
    // ContrastTest pins these against WtColors, so the two palettes cannot drift.
    val onTrack = if (dark) 0xFF4FC97F.toInt() else 0xFF257A4B.toInt()
    val behindColor = if (dark) 0xFFE0A44A.toInt() else 0xFF91620D.toInt()
    val onAccent = if (dark) 0xFF00160B.toInt() else 0xFFFFFFFF.toInt()

    /** Every widget sparkline turns amber when the user is behind the plan (section 6). */
    val accent = if (behind) behindColor else onTrack

    /** The colour of a figure that is not about the plan, as the app has it. */
    fun of(tone: Tone): Int = when (tone) {
        Tone.NEUTRAL -> muted
        Tone.GOOD -> onTrack
        Tone.BAD -> behindColor
    }

    /**
     * The projection's own colour, matching WtColors.trend. It is deliberately not a
     * status: §6 reserves amber for being behind, so the line that says where the
     * weights are heading is told apart from the grey plan line by hue instead.
     */
    val trend = if (dark) 0xFF5AA9FF.toInt() else 0xFF1668D6.toInt()
}
