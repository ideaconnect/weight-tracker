package tech.idct.weighttracker.debug

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import tech.idct.weighttracker.data.db.AppDatabase
import tech.idct.weighttracker.data.health.HealthConnectManager
import tech.idct.weighttracker.data.repo.WeightRepository
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.widget.WidgetKind
import tech.idct.weighttracker.widget.WidgetUpdater
import tech.idct.weighttracker.work.Reminder
import java.time.LocalDate
import kotlin.math.sin

/**
 * The fixtures behind DebugSeedReceiver, callable directly so the E2E tests can
 * seed synchronously in-process. Debug builds only.
 */
object SeedData {

    /**
     * The worked example from section 5: 82.4 kg on 2026-07-01 → 75.0 by 2026-11-30.
     *
     * Seeding wipes settings (§13), which switches the reminder off; [reminder]
     * turns it back on and arms the alarm, so the README's SHOW_REMINDER broadcast
     * has something to post.
     */
    suspend fun seed(
        app: Context,
        behind: Boolean = false,
        unlock: Boolean = false,
        reminder: Boolean = false,
        /** Minutes past midnight for the reminder; null keeps the default 08:00. */
        reminderMinute: Int? = null,
        /**
         * A plan whose deadline went by unmet: the same history, with the target
         * date pulled back behind today. Implies [behind] — a plan that ran out of
         * days without reaching its goal was, by then, behind it.
         */
        missed: Boolean = false,
        /**
         * Today's reading comes from Health Connect rather than by hand, which is
         * what the false "already logged today" reminder was reported over.
         */
        syncedToday: Boolean = false,
    ) {
        val repo = WeightRepository.get(app)
        repo.deleteAllData()

        // Day 57 of a 152-day plan — the specification's worked example — anchored to
        // the device's today, so the fixture keeps those numbers on any date. Absolute
        // dates rotted twice: first "today" lost its entry after 2026-08-27, then the
        // plan line fell past the pinned reading and the on-track seed started reading
        // behind (2026-09-06), and the plan would have expired outright on 2026-11-30.
        val today = LocalDate.now()
        val todayIndex = 57
        val startDate = today.minusDays(todayIndex.toLong())
        val startKg = 82.4f
        val plan = Plan(
            startDate = startDate,
            startKg = startKg,
            targetKg = 75.0f,
            mode = PlanMode.BY_DATE,
            // A missed plan is the same plan with a deadline that has gone by: day
            // 50 of the same history, seven days behind today.
            targetDate = startDate.plusDays(if (missed) 50 else 152),
            ratePerWeek = null,
        )
        repo.savePlan(plan)

        // The prototype's own sample series: a steady fall with daily noise,
        // a few missing days, and every fourth reading arriving from a scale.
        // A missed plan is a plan that nearly made it: the series has to land where
        // the pinned last reading is (0.7 above a target the plan line reached on day
        // 50), or the fixture draws a cliff on the final day that no real history has.
        val slope = when {
            missed -> (startKg - 75.7f) / todayIndex
            behind -> 0.0400f
            else -> 0.05614f
        }
        val entries = (0..todayIndex).mapNotNull { d ->
            if ((d % 7 == 3 || d % 11 == 5) && d != todayIndex) return@mapNotNull null
            val kg = startKg - slope * d + 0.32f * sin(d * 1.7f) + 0.18f * sin(d * 0.55f)
            WeightEntry(
                date = startDate.plusDays(d.toLong()),
                kg = Units.roundKg(kg),
                source = if (d % 4 == 2) EntrySource.HEALTH_CONNECT else EntrySource.MANUAL,
                recordedAt = System.currentTimeMillis() - (todayIndex - d) * 86_400_000L,
            )
        }.toMutableList()

        // Today's reading is pinned relative to the plan line — 0.4 kg on the good
        // side, or 0.7 on the wrong one — which on day 57 is the documented 79.2 and
        // 80.3, and stays a true "ahead"/"behind" fixture forever.
        val planToday = PlanMath.planKgAt(plan, todayIndex)
        entries[entries.lastIndex] = entries.last().copy(
            kg = Units.roundKg(planToday + if (behind || missed) 0.7f else -0.4f),
            source = if (syncedToday) EntrySource.HEALTH_CONNECT else EntrySource.MANUAL,
        )

        entries.forEach { entry ->
            if (entry.source == EntrySource.MANUAL) repo.saveManualEntry(entry.date, entry.kg)
        }
        repo.mergeHealthConnectEntries(entries.filter { it.source == EntrySource.HEALTH_CONNECT })

        if (unlock) repo.setUnlocked(true)
        repo.updateSettings {
            it.copy(
                onboardingComplete = true,
                reminderEnabled = reminder,
                reminderTime = reminderMinute?.let { m -> java.time.LocalTime.ofSecondOfDay(m * 60L) } ?: it.reminderTime,
            )
        }
        Reminder.rescheduleNow(app)
        WidgetUpdater.updateAll(app)
        Log.i(
            "DebugSeed",
            "seeded ${entries.size} entries, behind=$behind missed=$missed synced=$syncedToday " +
                "unlock=$unlock reminder=$reminder minute=$reminderMinute",
        )
    }

    /**
     * Grant the widget entitlement and touch nothing else.
     *
     * [seed]'s `unlock` flag comes with two months of invented weights, which is
     * right for a screenshot and wrong for a real phone. Play Billing has no
     * product to sell yet (see docs/production-checklist.md), so on a device this
     * is the only way to see the widgets at all.
     */
    suspend fun unlock(app: Context) {
        WeightRepository.get(app).setUnlocked(true)
        WidgetUpdater.updateAll(app)
        Log.i("DebugSeed", "widgets unlocked; no data touched")
    }

    suspend fun clear(app: Context) {
        WeightRepository.get(app).deleteAllData()
        // The settings went with the data, so the alarm and any posted reminder go too.
        Reminder.rescheduleNow(app)
        WidgetUpdater.updateAll(app)
        Log.i("DebugSeed", "cleared")
    }

    /**
     * Write records straight into Health Connect, then clear those days locally,
     * so the next sync genuinely has to fill them in. Two records land on the
     * same day to prove earliest-of-day wins.
     */
    suspend fun hcWrite(app: Context) {
        val health = HealthConnectManager(app)
        val today = LocalDate.now()
        val written = listOf(
            Triple(today.minusDays(2), 81.9f, 7),
            Triple(today.minusDays(1), 81.1f, 6),
            Triple(today.minusDays(1), 88.8f, 20),
        ).count { (date, kg, hour) ->
            health.writeWeight(
                date = date,
                kg = kg,
                atTime = date.atTime(hour, 0)
                    .atZone(java.time.ZoneId.systemDefault())
                    .toInstant(),
            )
        }
        val db = AppDatabase.get(app)
        listOf(today.minusDays(1), today.minusDays(2)).forEach { date ->
            db.entries().deleteByDate(date.toEpochDay())
            db.tombstones().clear(date.toEpochDay())
        }
        Log.i("DebugSeed", "wrote $written records to Health Connect")
    }

    /**
     * Tell every placed widget it has been given a [widthDp] x [heightDp] cell, the
     * way a launcher does when its home-screen grid changes. Debug only: it is how a
     * denser grid is reproduced on an emulator whose launcher offers no such setting,
     * and it drives the real APPWIDGET_UPDATE_OPTIONS path rather than a plain redraw.
     */
    fun resizeWidgets(app: Context, widthDp: Int, heightDp: Int) {
        if (widthDp <= 0 || heightDp <= 0) return
        val manager = AppWidgetManager.getInstance(app) ?: return
        val options = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, widthDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, widthDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, heightDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, heightDp)
            if (Build.VERSION.SDK_INT >= 31) {
                putParcelableArrayList(
                    AppWidgetManager.OPTION_APPWIDGET_SIZES,
                    arrayListOf(SizeF(widthDp.toFloat(), heightDp.toFloat())),
                )
            }
        }
        var touched = 0
        WidgetKind.entries.forEach { kind ->
            val provider = ComponentName(app, kind.receiver)
            runCatching { manager.getAppWidgetIds(provider) }.getOrDefault(intArrayOf())
                .forEach { id ->
                    manager.updateAppWidgetOptions(id, options)
                    touched++
                }
        }
        Log.i("DebugSeed", "told $touched widget(s) they are ${widthDp}x${heightDp} dp")
    }
}
