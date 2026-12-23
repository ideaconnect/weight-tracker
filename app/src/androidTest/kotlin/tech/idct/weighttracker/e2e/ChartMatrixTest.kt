package tech.idct.weighttracker.e2e

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import tech.idct.weighttracker.MainActivity
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.PlanStats
import tech.idct.weighttracker.domain.ThemeChoice
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.chart.WeightChart
import tech.idct.weighttracker.ui.theme.WeightTrackerTheme
import tech.idct.weighttracker.ui.theme.WtTheme
import tech.idct.weighttracker.widget.WidgetPainter
import tech.idct.weighttracker.widget.WidgetPalette
import java.io.File
import java.time.LocalDate
import kotlin.math.sin

/**
 * The home chart and the two widget charts, drawn over one plan after another: short
 * and long, near and far, on the first morning and past the end.
 *
 * The seeded fixture is one plan on one day, and it is a kind one: 7 kg over five
 * months, a third of the way through. A chart that is a fine picture of it can still be
 * a dot in a corner for somebody forty kilos from a goal two years away. So this is
 * where a change to the framing or the scale is looked at. `e2e/chart_matrix.py` runs it
 * and lays the pictures out on one sheet.
 */
class ChartMatrixTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext

    private val today = LocalDate.of(2026, 8, 27)

    private class Case(
        val name: String,
        val entries: List<WeightEntry>,
        val stats: PlanStats,
        val unit: WeightUnit,
        /** The range tapped in the app; null leaves the chart as it opens. */
        val chip: String?,
    )

    /**
     * A plan of [span] days from [from] to [to] kg, seen on [day] with the readings
     * [offKg] behind its line by now (negative is ahead). A [span] of zero has no date.
     */
    private fun case(
        name: String,
        from: Float,
        to: Float,
        span: Int,
        day: Int,
        offKg: Float = -0.2f,
        every: Int = 1,
        unit: WeightUnit = WeightUnit.KG,
        /** Days of history from before the plan, coming down from this much heavier. */
        before: Int = 0,
        beforeKg: Float = 0f,
        chip: String? = null,
    ): Case {
        val start = today.minusDays(day.toLong())
        val dated = span > 0
        val plan = Plan(
            startDate = start,
            startKg = from,
            targetKg = to,
            mode = if (dated) PlanMode.BY_DATE else PlanMode.NO_DEADLINE,
            targetDate = if (dated) start.plusDays(span.toLong()) else null,
            ratePerWeek = null,
        )
        val direction = if (to > from) -1f else 1f
        fun line(d: Int) =
            if (dated) PlanMath.planKgAt(plan, d) else from - direction * 0.05f * d
        val own = (0..day).filter { it % every == 0 || it == day }.map { d ->
            val noise = if (d == 0) 0f else 0.32f * sin(d * 1.7f) + 0.18f * sin(d * 0.55f)
            val drift = if (day == 0) 0f else offKg * d / day
            entry(start.plusDays(d.toLong()), line(d) + direction * drift + noise)
        }
        val earlier = (before downTo 1).filter { it % 3 == 0 }.map { d ->
            entry(start.minusDays(d.toLong()), from + beforeKg * d / before)
        }
        val entries = earlier + own
        return Case(name, entries, PlanMath.stats(plan, entries, today), unit, chip)
    }

    private fun entry(date: LocalDate, kg: Float) =
        WeightEntry(date, Units.asShown(kg, WeightUnit.KG), EntrySource.MANUAL)

    private fun cases() = listOf(
        case("week-long, day 3", 82f, 81f, 7, 3),
        case("worked example, day 1", 82.4f, 75f, 152, 1),
        case("worked example, day 7", 82.4f, 75f, 152, 7),
        case("worked example, day 25", 82.4f, 75f, 152, 25),
        case("worked example, day 57", 82.4f, 75f, 152, 57),
        case("worked example, day 57, behind", 82.4f, 75f, 152, 57, offKg = 0.5f),
        case("worked example, day 140", 82.4f, 75f, 152, 140),
        case("worked example, nine days late", 82.4f, 75f, 152, 161, offKg = 0.5f),
        case("30 kg in a year, day 0", 110f, 80f, 365, 0),
        case("30 kg in a year, day 5", 110f, 80f, 365, 5),
        case("30 kg in a year, day 30", 110f, 80f, 365, 30),
        case("30 kg in a year, day 30, behind", 110f, 80f, 365, 30, offKg = 0.55f),
        case("30 kg in a year, day 120", 110f, 80f, 365, 120),
        case("30 kg in a year, day 300", 110f, 80f, 365, 300),
        case("30 kg in a year, day 355", 110f, 80f, 365, 355),
        case("60 kg in two years, day 14", 140f, 80f, 730, 14),
        case("60 kg in two years, day 200", 140f, 80f, 730, 200),
        case("60 kg in two years, pounds", 140f, 80f, 730, 60, unit = WeightUnit.LB),
        case("5 kg in a year, day 60", 70f, 65f, 365, 60),
        case("weighed every fortnight", 100f, 85f, 200, 98, every = 14),
        case("gaining 15 kg, day 40", 60f, 75f, 300, 40),
        case("gaining 5 kg, day 60", 60f, 65f, 120, 60),
        case("no deadline, 2 kg away", 82f, 78f, 0, 40),
        case("no deadline, 45 kg away", 120f, 72f, 0, 40),
        case("history from before", 95f, 80f, 200, 20, before = 200, beforeKg = 15f),
        case("reached and held", 78f, 75f, 60, 90, offKg = 0.2f),
        case("reached and held, last 7 days", 78f, 75f, 60, 90, offKg = 0.2f, chip = "7d"),
        case("gained and held, last 7 days", 60f, 65f, 60, 72, offKg = 0.4f, chip = "7d"),
    )

    @Test
    fun drawEveryPlan() {
        val outDir = File(app.getExternalFilesDir(null), "chart-matrix").apply {
            deleteRecursively()
            mkdirs()
        }
        val cases = cases()
        var shown by mutableStateOf(cases.first())
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    WeightTrackerTheme(ThemeChoice.LIGHT, behindPlan = shown.stats.behind) {
                        Box(
                            Modifier.fillMaxWidth().background(WtTheme.colors.surface).testTag("matrix")
                        ) {
                            key(shown) {
                                WeightChart(
                                    entries = shown.entries,
                                    plan = shown.stats.plan,
                                    stats = shown.stats,
                                    unit = shown.unit,
                                    today = today,
                                )
                            }
                        }
                    }
                }
            }
            cases.forEachIndexed { index, case ->
                shown = case
                compose.waitForIdle()
                case.chip?.let { compose.onNodeWithText(it).performClick() }
                compose.waitForIdle()
                val chart = compose.onNodeWithTag("matrix").captureToImage().asAndroidBitmap()
                val name = "%02d %s".format(index, case.name)
                File(outDir, "$name.png").outputStream().use { out ->
                    sheet(name, chart, case).compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            }
        }
    }

    /** One case as one picture: the app's chart, and the 4x2's and 4x4's beside it. */
    private fun sheet(name: String, chart: Bitmap, case: Case): Bitmap {
        val density = app.resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).toInt()
        fun widget(heightDp: Int) = WidgetPainter.sparkline(
            widthPx = px(288),
            heightPx = px(heightDp),
            entries = case.entries,
            stats = case.stats,
            palette = WidgetPalette(dark = false, behind = case.stats.behind),
            density = density,
            axes = WidgetPainter.Axes(case.unit, textSp = 9.5f, typeface = WidgetPainter.mono(app)),
        )
        val small = widget(92)
        val large = widget(170)
        val head = px(26)
        val gap = px(14)
        val height = head + maxOf(chart.height, small.height + gap + large.height)
        return Bitmap.createBitmap(
            chart.width + gap + small.width, height, Bitmap.Config.ARGB_8888,
        ).also { sheet ->
            Canvas(sheet).apply {
                drawColor(Color.WHITE)
                drawText(
                    "$name (${case.stats.state.name.lowercase()})", px(8).toFloat(), px(18).toFloat(),
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = px(14).toFloat() },
                )
                drawBitmap(chart.copy(Bitmap.Config.ARGB_8888, false), 0f, head.toFloat(), null)
                val x = (chart.width + gap).toFloat()
                drawBitmap(small, x, head.toFloat(), null)
                drawBitmap(large, x, (head + small.height + gap).toFloat(), null)
            }
        }
    }
}
