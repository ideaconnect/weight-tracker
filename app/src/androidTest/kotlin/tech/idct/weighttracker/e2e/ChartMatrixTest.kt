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
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import tech.idct.weighttracker.MainActivity
import tech.idct.weighttracker.domain.ChartRange
import tech.idct.weighttracker.domain.PlanStats
import tech.idct.weighttracker.domain.ThemeChoice
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.chart.WeightChart
import tech.idct.weighttracker.ui.theme.WeightTrackerTheme
import tech.idct.weighttracker.ui.theme.WtTheme
import tech.idct.weighttracker.widget.WidgetData
import tech.idct.weighttracker.widget.WidgetPainter
import tech.idct.weighttracker.widget.WidgetPalette
import tech.idct.weighttracker.widget.chartFrame
import java.io.File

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

    private fun cases() = listOf(
        ChartCase.plan("week-long, day 3", 82f, 81f, 7, 3),
        ChartCase.plan("worked example, day 1", 82.4f, 75f, 152, 1),
        ChartCase.plan("worked example, day 7", 82.4f, 75f, 152, 7),
        ChartCase.plan("worked example, day 25", 82.4f, 75f, 152, 25),
        ChartCase.plan("worked example, day 57", 82.4f, 75f, 152, 57),
        ChartCase.plan("worked example, day 57, behind", 82.4f, 75f, 152, 57, offKg = 0.5f),
        ChartCase.plan("worked example, day 140", 82.4f, 75f, 152, 140),
        ChartCase.plan("worked example, nine days late", 82.4f, 75f, 152, 161, offKg = 0.5f),
        ChartCase.plan("30 kg in a year, day 0", 110f, 80f, 365, 0),
        ChartCase.plan("30 kg in a year, day 5", 110f, 80f, 365, 5),
        ChartCase.plan("30 kg in a year, day 30", 110f, 80f, 365, 30),
        ChartCase.plan("30 kg in a year, day 30, behind", 110f, 80f, 365, 30, offKg = 0.55f),
        ChartCase.plan("30 kg in a year, day 120", 110f, 80f, 365, 120),
        ChartCase.plan("30 kg in a year, day 300", 110f, 80f, 365, 300),
        ChartCase.plan("30 kg in a year, day 355", 110f, 80f, 365, 355),
        ChartCase.plan("60 kg in two years, day 14", 140f, 80f, 730, 14),
        ChartCase.plan("60 kg in two years, day 200", 140f, 80f, 730, 200),
        ChartCase.plan("60 kg in two years, pounds", 140f, 80f, 730, 60, unit = WeightUnit.LB),
        ChartCase.plan("5 kg in a year, day 60", 70f, 65f, 365, 60),
        ChartCase.plan("weighed every fortnight", 100f, 85f, 200, 98, every = 14),
        ChartCase.plan("gaining 15 kg, day 40", 60f, 75f, 300, 40),
        ChartCase.plan("gaining 5 kg, day 60", 60f, 65f, 120, 60),
        ChartCase.plan("no deadline, 2 kg away", 82f, 78f, 0, 40),
        ChartCase.plan("no deadline, 45 kg away", 120f, 72f, 0, 40),
        ChartCase.plan("history from before", 95f, 80f, 200, 20, before = 200, beforeKg = 15f),
        ChartCase.plan("reached and held", 78f, 75f, 60, 90, offKg = 0.2f),
        ChartCase.plan("reached and held, last 7 days", 78f, 75f, 60, 90, offKg = 0.2f, chip = ChartRange.D7),
        ChartCase.plan("gained and held, last 7 days", 60f, 65f, 60, 72, offKg = 0.4f, chip = ChartRange.D7),
        // Where the goal's name, the dates and the days of the opening have been wrong before.
        ChartCase.plan("a fortnight that ran out", 82f, 80f, 13, 13, offKg = 0.9f),
        ChartCase.plan("worked example, day 148", 82.4f, 75f, 152, 148, offKg = 0.3f),
        ChartCase.plan("a year, its first morning", 85f, 80f, 365, 0),
        ChartCase.plan("60 kg in two years, all of it", 140f, 80f, 730, 60, chip = ChartRange.PLAN),
        ChartCase.plan("10 kg in two years, day 400", 90f, 80f, 730, 400),
        ChartCase.plan("reached, and held for a year", 78f, 75f, 60, 425, offKg = 0.2f),
        ChartCase.plan("no deadline, two years on", 90f, 80f, 0, 730, perDay = 0.0085f),
        ChartCase.plan("no deadline, two years, all of it", 90f, 80f, 0, 730, perDay = 0.0085f, chip = ChartRange.PLAN),
        ChartCase.plan("no deadline, last 7 days", 82f, 78f, 0, 50, perDay = 0.034f, chip = ChartRange.D7),
        ChartCase.plan("gaining 7 kg, last 7 days", 58f, 65f, 180, 50, offKg = 0.4f, chip = ChartRange.D7),
        ChartCase.plan("nine days without the scale, last 7", 82.4f, 75f, 152, 57, silent = 9, chip = ChartRange.D7),
        ChartCase.weights("no goal, one weight", 0),
        ChartCase.weights("no goal, 40 days", 40, every = 2),
        ChartCase.weights("no goal, three years", 1095, perDay = 0.004f),
        ChartCase.weights("no goal, three years, all of it", 1095, perDay = 0.004f, chip = ChartRange.PLAN),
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
                    WeightTrackerTheme(ThemeChoice.LIGHT, behindPlan = shown.stats?.behind == true) {
                        Box(
                            Modifier.fillMaxWidth().background(WtTheme.colors.surface).testTag("matrix")
                        ) {
                            key(shown) {
                                WeightChart(
                                    entries = shown.entries,
                                    stats = shown.stats,
                                    unit = shown.unit,
                                    today = ChartCase.today,
                                )
                            }
                        }
                    }
                }
            }
            cases.forEachIndexed { index, case ->
                shown = case
                compose.waitForIdle()
                case.chip?.let { compose.onNodeWithTag("range-${it.name}").performClick() }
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
    private fun sheet(name: String, chart: Bitmap, case: ChartCase): Bitmap {
        val density = app.resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).toInt()
        val head = px(26)
        val gap = px(14)
        // A widget without a goal has no chart.
        val widgets = case.stats?.let { stats -> listOf(92, 170).map { widget(case, stats, px(288), px(it), density) } }.orEmpty()
        val height = head + maxOf(chart.height, widgets.sumOf { it.height + gap })
        return Bitmap.createBitmap(chart.width + gap + px(288), height, Bitmap.Config.ARGB_8888).also { sheet ->
            Canvas(sheet).apply {
                drawColor(Color.WHITE)
                val state = case.stats?.state?.name?.lowercase() ?: "no goal"
                drawText(
                    "$name ($state)", px(8).toFloat(), px(18).toFloat(),
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = px(14).toFloat() },
                )
                drawBitmap(chart.copy(Bitmap.Config.ARGB_8888, false), 0f, head.toFloat(), null)
                var top = head.toFloat()
                widgets.forEach { widget ->
                    drawBitmap(widget, (chart.width + gap).toFloat(), top, null)
                    top += widget.height + gap
                }
            }
        }
    }

    private fun widget(case: ChartCase, stats: PlanStats, width: Int, height: Int, density: Float): Bitmap =
        WidgetPainter.sparkline(
            widthPx = width,
            heightPx = height,
            frame = chartFrame(app, stats, widgetData(case, stats)),
            stats = stats,
            palette = WidgetPalette(dark = false, behind = stats.behind),
            density = density,
            axes = WidgetPainter.Axes(
                case.unit, textSp = 9.5f, typeface = WidgetPainter.mono(app), goalTypeface = WidgetPainter.monoMedium(app),
            ),
        )

    private fun widgetData(case: ChartCase, stats: PlanStats) = WidgetData(
        unlocked = true, unit = case.unit, dark = false, followsSystem = false,
        plan = stats.plan, stats = stats, entries = case.entries, today = ChartCase.today,
    )
}
