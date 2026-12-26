package tech.idct.weighttracker.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.Format
import java.time.LocalDate

/**
 * What each widget keeps and what it gives up, over the cells of two home-screen grids and
 * three text sizes. The arithmetic only: `WidgetSizingTest` lays the same out on a device.
 */
class WidgetLayoutTest {

    private class Kind(
        val name: String,
        val designWidth: Float,
        val designHeight: Float,
        val brief: BriefDesign,
        /** The cells of a five-row grid and of a nine-row one, and the declared minimum last. */
        vararg val cells: Pair<Int, Int>,
        val maxScale: Float = 2.2f,
    )

    private val ring = Kind(
        "ring", 96f, 104f, RingWidget().brief, 186 to 212, 158 to 140, 158 to 78, 110 to 110,
    )
    private val bar = Kind(
        "bar", 190f, 78f, BarWidget().brief, 386 to 213, 316 to 280, 316 to 156, 250 to 110,
    )
    private val chart = Kind(
        "chart", 175f, 86f, ChartWidget().brief, 386 to 213, 316 to 280, 316 to 156, 250 to 110,
    )
    private val big = Kind(
        "big", 215f, 238f, BigWidget().brief, 386 to 426, 316 to 560, 316 to 312, 250 to 250,
    )
    private val glance = Kind(
        "glance", 165f, 44f, GlanceWidget().brief, 411 to 146, 316 to 140, 316 to 78, 250 to 60, maxScale = 1.7f,
    )
    private val compact = Kind(
        "compact", 122f, 36f, GlanceCompactWidget().brief,
        186 to 106, 158 to 78, 158 to 40, 110 to 40, maxScale = 1.7f,
    )
    private val all = listOf(ring, bar, chart, big, glance, compact)
    private val textSizes = listOf(1f, 1.3f, 1.5f, 2f)

    private fun Kind.at(cell: Pair<Int, Int>, textSize: Float) = Cell(
        cell.first.toFloat(), cell.second.toFloat(), designWidth, designHeight, PaperType(textSize), maxScale,
    )

    private fun each(kind: Kind, check: (where: String, c: Cell) -> Unit) = textSizes.forEach { textSize ->
        kind.cells.forEach { cell ->
            check("${kind.name} ${cell.first}x${cell.second} at ${textSize}x", kind.at(cell, textSize))
        }
    }

    private val Cell.smallest get() = 8.4f

    // ---- 2x2 -----------------------------------------------------------------

    private fun ringIn(c: Cell, energy: String? = "−1980 kcal / day") = RingLayout.of(
        c, RingLayout.left(c, "42.7 lb left"), energy?.let { RingLayout.energy(c, it) },
    )

    /**
     * The percentage is what this widget is for. At large type the two lines took the ring's
     * height, and the percentage painted into it came out smaller than they were.
     */
    @Test
    fun `larger type never makes the percentage smaller`() = ring.cells.forEach { cell ->
        val sizes = textSizes.map { it to ringIn(ring.at(cell, it)) }
        val normal = sizes.first().second
        sizes.forEach { (textSize, layout) ->
            assertTrue(
                "$cell: ${layout.percentDp} dp at ${textSize}x, ${normal.percentDp} at 1.0x",
                layout.percentDp >= normal.percentDp - 0.01f,
            )
        }
    }

    @Test
    fun `the percentage is never smaller than what is written under it`() = each(ring) { where, c ->
        val layout = ringIn(c)
        layout.under.forEach { part ->
            val line = layout.line(part)
            assertTrue(where, line.legible)
            assertTrue(where, line.width <= c.lineWidth + 0.01f)
            assertTrue(
                "$where: ${line.text(part)} at ${c.type.size(line.sp(part))} dp over ${layout.percentDp}",
                layout.percentDp >= c.type.size(line.sp(part)) - 0.01f,
            )
        }
        val under = layout.under.sumOf { c.lineH(layout.line(it).sp(it)).toDouble() }.toFloat()
        assertTrue(where, layout.ring + layout.gap + under <= c.height + 0.1f)
        assertTrue(where, layout.ring <= c.width)
    }

    @Test
    fun `the energy line goes before what is left`() {
        val roomy = ringIn(ring.at(186 to 212, 1f))
        assertEquals(2, roomy.under.size)
        textSizes.flatMap { size -> ring.cells.map { ringIn(ring.at(it, size)) } }
            .filter { it.under.size == 1 }
            .also { assertTrue("no cell drops only the one", it.isNotEmpty()) }
            .forEach { assertEquals("42.7 lb left", it.under.single().texts.single()) }
    }

    /** 110x110 is what many launchers report for every 2x2, however large it is. */
    @Test
    fun `the smallest ring gives up a little size before it gives up a line`() =
        listOf("−370 kcal / day", Format.OUT_OF_REACH).forEach { energy ->
            val c = ring.at(110 to 110, 1f)
            val layout = RingLayout.of(c, RingLayout.left(c, "4.2 kg left"), RingLayout.energy(c, energy))
            assertEquals(energy, 2, layout.under.size)
            layout.under.forEach { assertTrue(layout.line(it).k in Keep.IF_ROOM.floor..1f) }
        }

    // ---- the chart's header --------------------------------------------------

    private fun header(c: Cell, weight: String = "312.4", unit: String = "lb", energy: String? = "−1980 kcal / day") =
        ChartHeader(
            c, weight, unit,
            week = "−1.3 ${Format.VS_LAST_WEEK}", goal = "269.7 goal", energy = energy,
        )

    /** The bug this rule came from: at the size many launchers report, 18 dp were left for the plot. */
    @Test
    fun `the chart keeps its height and the header gives way`() {
        each(chart) { where, c ->
            val h = header(c)
            assertTrue("$where: ${h.chart} dp", h.chart >= 24f)
            assertTrue(where, h.height + h.gap + h.chart <= c.height + 0.01f)
            assertTrue(where, h.first.width <= c.lineWidth + 0.01f)
        }
        assertTrue(header(chart.at(386 to 213, 1f)).chart > 100f)
        assertTrue(header(chart.at(250 to 110, 1f)).oneLine)
        assertTrue(header(chart.at(250 to 110, 1f)).chart > 50f)
    }

    @Test
    fun `what the chart's header leaves out is on the chart or said`() = each(chart) { where, c ->
        val h = header(c)
        assertTrue("$where has no weight", h.weight in h.first)
        val goalShown = if (h.oneLine) h.goal in h.first else h.goal in h.second!!
        assertTrue("$where has the goal nowhere", goalShown || h.goalOnChart)
    }

    @Test
    fun `the chart's header has the energy figure where there is room for a second line`() {
        fun energyShown(cell: Pair<Int, Int>) =
            header(chart.at(cell, 1f), weight = "79.2", unit = "kg", energy = "−370 kcal / day").energyShown
        assertTrue(energyShown(316 to 280))
        assertFalse(energyShown(250 to 110))
    }

    // ---- 4x4 -----------------------------------------------------------------

    private val today = LocalDate.of(2026, 8, 27)
    private val pounds = SamplePlan.data(today, WeightUnit.LB)

    private fun bigIn(c: Cell) = BigLayout(c, Format.tiles(pounds.stats!!, WeightUnit.LB), "−1980 kcal / day")

    /** At 2.0x the three figures took the height, and the chart was a 40 dp strip. */
    @Test
    fun `the big chart is never a strip`() {
        each(big) { where, c -> assertTrue("$where: ${bigIn(c).chart} dp", bigIn(c).chart >= MIN_CHART_DP) }
        val roomy = bigIn(big.at(386 to 426, 1f))
        assertTrue(roomy.tilesShown && roomy.energyShown)
        val tight = bigIn(big.at(250 to 250, 2f))
        assertFalse("three figures and a chart do not fit there", tight.tilesShown)
        assertTrue("and the energy figure has their room", tight.energyShown)
    }

    @Test
    fun `three tiles have one type size and fit their thirds`() = each(big) { where, c ->
        val b = bigIn(c)
        if (b.tilesShown) {
            assertEquals(where, 1, b.valueLines.map { it.k }.distinct().size)
            assertEquals(where, 1, b.labelLines.map { it.k }.distinct().size)
            (b.valueLines + b.labelLines).forEach {
                assertTrue("$where: ${it.width}", it.width <= (c.width - 2f) / 3f - BigLayout.TILE_PAD_H * 2f)
            }
        }
    }

    // ---- the glances ---------------------------------------------------------

    @Test
    fun `the wide glance keeps its weight and what is left`() = each(glance) { where, c ->
        val g = GlanceLayout(c, "312.4 lb", "42.7 lb left", "−1980 kcal / day", "43%")
        val rows = c.lineH(g.top.sp(g.weight)) + c.lineH(g.under.sp(g.left))
        val track = if (g.trackShown) g.track + g.gap else 0f
        assertTrue("$where: $rows + $track in ${c.height}", rows + track <= c.height + 0.1f)
        assertTrue(where, g.weight in g.top && g.left in g.under)
        assertTrue(where, g.ring + GlanceLayout.RING_GAP + g.top.width <= c.width)
        assertTrue(where, g.ring + GlanceLayout.RING_GAP + g.under.width <= c.width)
        listOf(g.top.sp(g.weight), g.under.sp(g.left)).forEach { sp ->
            assertTrue("$where: ${sp * c.type.scale} dp", sp * c.type.scale >= c.smallest)
        }
    }

    @Test
    fun `the compact glance never cuts its weight`() = each(compact) { where, c ->
        val g = CompactLayout.of(c, "312.4 lb", "43%", "43% of plan")
        val picture = if (g.ring == 0f) 0f else g.ring + CompactLayout.RING_GAP
        g.lines.forEach { (line, part) ->
            assertNotNull(where, line.text(part))
            assertTrue(where, picture + line.width <= c.width)
            assertTrue(where, line.sp(part) * c.type.scale >= c.smallest)
        }
        assertEquals(where, "312.4 lb", g.lines.first().let { (line, part) -> line.text(part) })
        val height = g.lines.sumOf { (line, part) -> c.lineH(line.sp(part)).toDouble() }.toFloat()
        assertTrue("$where: $height in ${c.height}", height <= c.height + 0.1f)
    }

    @Test
    fun `the compact glance loses words first, then its ring`() {
        fun captionAndRing(cell: Pair<Int, Int>, textSize: Float, weight: String): Pair<String?, Boolean> {
            val g = CompactLayout.of(compact.at(cell, textSize), weight, "43%", "43% of plan")
            return g.lines.getOrNull(1)?.let { (line, part) -> line.text(part) } to (g.ring > 0f)
        }
        assertEquals("43% of plan" to true, captionAndRing(186 to 106, 1f, "79.2 kg"))
        assertEquals("43%" to true, captionAndRing(158 to 78, 1.5f, "79.2 kg"))
        assertEquals("the figures outlive the picture", false, captionAndRing(110 to 40, 2f, "312.4 lb").second)
    }

    // ---- without a picture ---------------------------------------------------

    private fun briefIn(kind: Kind, c: Cell, weight: String? = "312.4 lb", vararg notes: String) =
        BriefLayout(c, kind.brief, weight, "269.7 goal", notes.toList()) { listOf("Tap for a new plan") }

    /**
     * A locked widget and one whose plan is over are layouts too: two lines, or one row with
     * the weight and the note side by side, and never more than the cell.
     */
    @Test
    fun `the brief layout fits every cell`() = all.forEach { kind ->
        listOf(
            arrayOf("Unlock for ${kind.brief.missing}", "Tap to unlock", "Unlock"),
            arrayOf("Target date passed. Tap for a new plan", "Target date passed", "Date passed"),
        ).forEach { notes ->
            each(kind) { where, c ->
                val b = briefIn(kind, c, notes = notes)
                assertTrue("$where: ${b.top.width}", b.top.width <= c.lineWidth + 0.01f)
                assertTrue(where, b.weight in b.top)
                val note = if (b.oneRow) b.top.text(b.note) else b.under.text(b.note)
                assertNotNull("$where says nothing", note)
                val rows = c.lineH(b.top.sp(b.weight)) +
                    if (b.oneRow) 0f else b.gap + c.lineH(b.under.sp(b.note)) +
                        (b.details + listOfNotNull(b.goalBelow))
                            .sumOf { (line, part) -> (b.gap + c.lineH(line.sp(part))).toDouble() }.toFloat()
                assertTrue("$where: $rows in ${c.height}", rows <= c.height + 0.1f)
            }
        }
        val alone = briefIn(kind, kind.at(kind.cells.last(), 1.3f), weight = null, "Tap to set a goal", "Set a goal")
        assertTrue(kind.name, alone.under.width <= kind.at(kind.cells.last(), 1.3f).lineWidth)
    }

    /** It set every widget in the glance's 15 sp, so a locked 4x4 was two small lines in a void. */
    @Test
    fun `each widget is as large without its picture as with it`() {
        val headers = mapOf(ring to 18f, bar to 24f, chart to 20f, big to 26f, glance to 15f, compact to 15f)
        headers.forEach { (kind, sp) ->
            assertEquals(kind.name, sp, kind.brief.weightSp, 0f)
            assertTrue(kind.name, kind.brief.noteSp / kind.brief.weightSp in 0.55f..0.8f)
        }
        // On the cells of a common phone nothing is in the way of that.
        listOf(bar, chart, big).forEach { kind ->
            val c = kind.at(kind.cells.first(), 1f)
            val b = briefIn(kind, c, notes = arrayOf("Unlock"))
            assertEquals(kind.name, c.text(kind.brief.weightSp), b.top.sp(b.weight), 0.01f)
        }
    }

    /** The larger type left no room for the goal beside the weight, and rows of nothing below. */
    @Test
    fun `the goal gets a line of its own where the weight leaves it none`() {
        val b = BriefLayout(
            ring.at(186 to 212, 1f), ring.brief, "79.2 kg", "75.0 goal", listOf("Unlock for the ring"),
        ) { emptyList() }
        assertFalse(b.goal in b.top)
        assertEquals("75.0 goal", b.goalBelow!!.let { (line, part) -> line.text(part) })
    }

    @Test
    fun `a tall widget says more and a strip only what matters`() {
        val tall = big.at(386 to 426, 1f)
        assertEquals(1, briefIn(big, tall, notes = arrayOf("Plan stopped")).details.size)
        val strip = compact.at(110 to 40, 2f)
        val b = briefIn(compact, strip, notes = arrayOf("Plan stopped. Tap for a new plan", "Plan stopped", "Stopped"))
        assertTrue(b.oneRow)
        assertTrue(b.details.isEmpty())
        assertNull("the goal makes way for the note", b.top.text(b.goal))
    }
}
