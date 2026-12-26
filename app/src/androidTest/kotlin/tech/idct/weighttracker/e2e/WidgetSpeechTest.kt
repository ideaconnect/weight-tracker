package tech.idct.weighttracker.e2e

import android.view.View
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.e2e.WidgetViews.Shot
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.Tone
import tech.idct.weighttracker.widget.WidgetData
import tech.idct.weighttracker.widget.WidgetKind
import tech.idct.weighttracker.widget.WidgetPalette

/**
 * What a widget says when it is read out rather than looked at.
 *
 * A launcher reads type as it is written, and §8's widgets are written tight:
 * "−0.4" is a minus sign and a number, "43%" on its own is a percentage of
 * nothing, and the chip's "−0.4 vs plan" means 0.4 kg *ahead* —
 * a sign belonging to the weight and not to the verdict. Worse, three of the
 * pictures carry figures that appear nowhere else on their widget: the 2x2's
 * ring holds its own percentage, and both sparklines are the only place their
 * window and their status exist.
 *
 * The wording itself is pinned by FormatPlanCopyTest, which needs no device.
 * What this pins is the wiring: that the words reach the views a host inflates.
 * [WidgetViews] inflates what a launcher would be handed into the real view tree, so
 * what is walked below is what an accessibility service would walk.
 */
class WidgetSpeechTest {

    /** One node of the inflated tree: what it shows, in which colour, and what it would say. */
    private data class Node(val text: String?, val description: String?, val colour: Int?)

    /** A roomy cell for each, where nothing has to be left out. */
    private val cells = mapOf(
        WidgetKind.RING to (186 to 212),
        WidgetKind.BAR to (386 to 213),
        WidgetKind.CHART to (386 to 213),
        WidgetKind.BIG to (386 to 426),
        WidgetKind.GLANCE to (411 to 146),
        WidgetKind.GLANCE_COMPACT to (186 to 106),
    )

    /** And the least each declares, at large type, where most has to be. */
    private val smallest = mapOf(
        WidgetKind.RING to (110 to 110),
        WidgetKind.BAR to (250 to 110),
        WidgetKind.CHART to (250 to 110),
        WidgetKind.BIG to (250 to 250),
        WidgetKind.GLANCE to (250 to 60),
        WidgetKind.GLANCE_COMPACT to (110 to 40),
    )

    private val kilograms = WidgetStates.kilograms

    private fun read(
        kind: WidgetKind,
        data: WidgetData,
        cell: Pair<Int, Int> = cells.getValue(kind),
        textSize: Float = 1f,
    ): List<Node> = nodes(WidgetViews.inflate(Shot(kind, cell, data, phone = WidgetViews.phone(textSize))))

    private fun nodes(widget: View): List<Node> = WidgetViews.all(widget).mapNotNull { view ->
        val text = (view as? TextView)?.text?.toString()?.takeIf { it.isNotBlank() }
        val description = view.contentDescription?.toString()?.takeIf { it.isNotBlank() }
        if (text == null && description == null) null
        else Node(text, description, (view as? TextView)?.currentTextColor)
    }

    /** Every widget of each of [named], in a roomy cell and at large type in the smallest. */
    private fun everywhere(named: Map<String, WidgetData>): List<Shot> {
        val large = WidgetViews.phone(textSize = 2f)
        return named.flatMap { (name, data) ->
            WidgetKind.entries.flatMap { kind ->
                listOf(
                    Shot(kind, cells.getValue(kind), data, name, WidgetViews.phone()),
                    Shot(kind, smallest.getValue(kind), data, name, large),
                )
            }
        }
    }

    /** What is heard of a node: the description where there is one, and else the text. */
    private val Node.heard get() = description ?: text!!

    /**
     * The invariant, over every widget and every state: nothing that is written as symbols
     * is left to be read as symbols, whether it was printed whole or shortened.
     */
    @Test
    fun noWidgetIsLeftReadingOutItsPunctuation() {
        listOf(kilograms, WidgetStates.pounds).forEach { states ->
            WidgetViews.each(everywhere(states.all)) { shot, view ->
                val nodes = nodes(view)
                assertTrue("$shot says nothing", nodes.isNotEmpty())
                nodes.forEach { node ->
                    // The rule itself lives with ScreenSpeechTest: one set of characters
                    // for the app and its widgets alike.
                    assertTrue(
                        "$shot: \"${node.text}\" would be read out as \"${node.heard}\"",
                        !Speech.readsAsSymbols(node.heard) && node.heard != "—",
                    )
                }
            }
        }
    }

    /**
     * And the three pictures that carry figures of their own say them, rather
     * than being passed over as decoration.
     */
    @Test
    fun everyPictureThatCarriesAFigureSpeaks() {
        val data = kilograms.running
        val stats = data.stats!!
        val verdict = Format.planVerdict(stats, data.unit)
        val progress = Format.spokenProgress(stats)

        // The 2x2's percentage is painted into the ring and printed nowhere else.
        val ring = read(WidgetKind.RING, data)
        assertTrue(
            "the 2x2 ring never says its own percentage: $ring",
            ring.any { it.text == null && it.description?.contains(progress) == true },
        )
        assertTrue(
            "nor its status: $ring",
            ring.any { it.description?.contains(verdict) == true },
        )

        // Both sparklines are the only place their window and status exist.
        listOf(WidgetKind.CHART, WidgetKind.BIG).forEach { kind ->
            val nodes = read(kind, data)
            assertTrue(
                "$kind's chart says nothing: $nodes",
                nodes.any { node ->
                    val said = node.description
                    node.text == null && said != null &&
                        said.startsWith("Weight chart, ") && said.endsWith(verdict)
                },
            )
        }
    }

    /**
     * The verdict reaches every widget that carries the status colour at all, in every state
     * that has a line, a ring or a bar.
     */
    @Test
    fun theStatusColourIsSaidOutLoudOnEveryWidget() {
        listOf(kilograms, WidgetStates.pounds).forEach { states ->
            assertTrue("the fixture should be behind", states.behind.behind)
            assertTrue("and this one not", !states.running.behind)
            val withALine = setOf("running", "behind", "reached", "undated", "gain")
            WidgetViews.each(everywhere(states.all.filterKeys { it in withALine })) { shot, view ->
                val verdict = Format.planVerdict(shot.data!!.stats!!, shot.data.unit)
                val nodes = nodes(view)
                assertTrue(
                    "$shot never says \"$verdict\": $nodes",
                    nodes.any { it.description?.contains(verdict) == true },
                )
            }
        }
    }

    /**
     * The week on the 4x2 is green after a good week, on a plan that is behind as well: it
     * is the same figure as on Home and has the same colour. The rule is pinned by
     * FormatPlanCopyTest.
     */
    @Test
    fun aGoodWeekIsGreenOnAPlanThatIsBehind() {
        val data = kilograms.behind
        val stats = data.stats!!
        val palette = WidgetPalette(dark = false, behind = true)
        assertEquals("the fixture's week", Tone.GOOD, Format.weekTone(stats, data.unit))

        val week = read(WidgetKind.CHART, data).single { it.text == Format.weekLine(stats, data.unit) }
        assertEquals(palette.onTrack, week.colour)
        assertTrue("said in words: $week", week.description!!.endsWith("down on last week"))

        val percent = read(WidgetKind.BAR, data).single { it.text == Format.percent(stats) }
        assertEquals("the plan's own colour is amber", palette.behindColor, percent.colour)
    }

    // ---- the figure that has run away ----------------------------------------

    /**
     * Three days left and too much to lose. Every widget with an energy figure prints the
     * words that replace it, in amber, in the room the figure had.
     */
    @Test
    fun outOfReachIsPrintedOnEveryWidgetThatHasTheFigure() {
        listOf(kilograms, WidgetStates.pounds).forEach { states ->
            assertTrue("the fixture", states.outOfReach.stats!!.kcalOutOfReach)
            val amber = WidgetPalette(dark = false, behind = true).behindColor
            WidgetKind.entries.forEach { kind ->
                val nodes = read(kind, states.outOfReach)
                if (kind == WidgetKind.GLANCE_COMPACT) {
                    assertTrue("it has no room for either: $nodes", nodes.none { it.text == Format.OUT_OF_REACH })
                } else {
                    val words = nodes.single { it.text == Format.OUT_OF_REACH }
                    assertEquals("$kind", amber, words.colour)
                    assertTrue(
                        "$kind has the figure as well: $nodes",
                        nodes.none { it.text?.endsWith("kcal / day") == true },
                    )
                }
            }
        }
    }

    /** What a small cell has no room to print is said by what is left on it. */
    @Test
    fun aFigureWithoutRoomIsStillSaid() {
        val data = kilograms.running
        val energy = Format.spokenKcal(data.stats!!)!!
        WidgetKind.entries.filter { it != WidgetKind.GLANCE_COMPACT }.forEach { kind ->
            val nodes = read(kind, data, smallest.getValue(kind), textSize = 2f)
            assertTrue("$kind never says \"$energy\": $nodes", nodes.any { energy in it.heard })
        }
        val chart = read(WidgetKind.CHART, data, smallest.getValue(WidgetKind.CHART), textSize = 2f)
        val goal = Format.spokenGoal(data.stats!!, data.unit)
        assertTrue("the goal is on the chart alone: $chart", chart.any { goal in it.heard })
        val left = Format.remaining(data.stats!!, data.unit)
        val ring = read(WidgetKind.RING, data, smallest.getValue(WidgetKind.RING), textSize = 2f)
        assertTrue("the ring stands alone and never says \"$left\": $ring", ring.any { left in it.heard })
        val big = read(WidgetKind.BIG, data, smallest.getValue(WidgetKind.BIG), textSize = 2f)
        Format.tiles(data.stats!!, data.unit).forEach { tile ->
            assertTrue("nothing says ${tile.label} ${tile.spoken}: $big", big.any { tile.spoken in it.heard })
        }
    }

    /** On a plan's first day the 4x4 has no chip, which used to say what was left out. */
    @Test
    fun theFirstDaySaysItsEnergyFigureToo() {
        val data = kilograms.startedToday
        assertTrue("the fixture", !data.stats!!.scheduleStarted && data.stats!!.hasKcal)
        val energy = Format.spokenKcal(data.stats!!)!!
        listOf(1f, 1.3f, 2f).forEach { textSize ->
            val big = read(WidgetKind.BIG, data, smallest.getValue(WidgetKind.BIG), textSize)
            assertTrue("at ${textSize}x: $big", big.any { energy in it.heard })
        }
    }

    // ---- the plans that are over ---------------------------------------------

    /** Neither has a picture on any widget, and every one of them says why and what to do. */
    private fun assertOver(data: WidgetData, says: String) = WidgetKind.entries.forEach { kind ->
        val nodes = read(kind, data)
        val weight = Units.formatWithUnit(data.latestKg!!, data.unit)
        assertTrue("$kind never says \"$says\": $nodes", nodes.any { it.text?.startsWith(says) == true })
        assertTrue("$kind never says what to do: $nodes", nodes.any { it.text?.endsWith("Tap for a new plan") == true })
        assertTrue("$kind lost the weight: $nodes", nodes.any { it.text == weight })
        assertTrue("$kind has a percentage: $nodes", nodes.none { "%" in it.heard })
        assertTrue("$kind draws a chart: $nodes", nodes.none { it.heard.startsWith("Weight chart") })
        val amber = WidgetPalette(dark = false, behind = true).behindColor
        assertEquals("$kind", amber, nodes.first { it.text?.startsWith(says) == true }.colour)
    }

    @Test
    fun aStoppedPlanIsSaidInWordsOnEveryWidget() {
        listOf(kilograms, WidgetStates.pounds).forEach { states ->
            assertTrue("the fixture", states.stopped.stats!!.stopped)
            assertOver(states.stopped, Format.STOPPED)
        }
        // The two tall ones have room for what the app suggests instead.
        listOf(WidgetKind.BIG, WidgetKind.CHART).forEach { kind ->
            val nodes = read(kind, kilograms.stopped)
            assertTrue("$kind: $nodes", nodes.any { it.text?.startsWith("Suggested: ") == true })
        }
    }

    /** It said "4.2 kg left" and "43%" for ever after its date, next to the app's "Time is up". */
    @Test
    fun aMissedPlanIsSaidInWordsOnEveryWidget() {
        listOf(kilograms, WidgetStates.pounds).forEach { states ->
            assertTrue("the fixture", states.missed.stats!!.missed)
            assertOver(states.missed, Format.DATE_PASSED)
            val goal = "goal " + Units.formatWithUnit(states.missed.plan!!.targetKg, states.missed.unit)
            WidgetKind.entries.forEach { kind ->
                val roomy = read(kind, states.missed)
                val small = read(kind, states.missed, smallest.getValue(kind), textSize = 2f)
                listOf(roomy, small).forEach { nodes ->
                    assertTrue("$kind has no goal: $nodes", nodes.any { goal in it.heard })
                }
            }
        }
    }

    /** A goal that was reached has no figure left empty on any widget. */
    @Test
    fun aReachedPlanHasNoEmptyFigure() {
        val data = kilograms.reached
        assertTrue("the fixture", data.stats!!.reached)
        WidgetKind.entries.forEach { kind ->
            val nodes = read(kind, data)
            assertTrue("$kind: $nodes", nodes.none { it.text == "—" })
            assertTrue("$kind asks for energy still: $nodes", nodes.none { "kcal" in it.heard })
        }
        val big = read(WidgetKind.BIG, data)
        listOf("Goal", Format.VS_LAST_WEEK, "Held for", "75.0 kg", "9 days").forEach { figure ->
            assertTrue("no \"$figure\": $big", big.any { it.text == figure })
        }
        assertTrue("$big", big.any { it.text == Format.aheadChip(data.stats!!, data.unit) })
    }

    // ---- the other plans -----------------------------------------------------

    @Test
    fun aPlanWithoutADateHasTheWeekInPlaceOfADaysShare() {
        val data = kilograms.undated
        val big = read(WidgetKind.BIG, data)
        assertTrue("$big", big.any { it.text == Format.VS_LAST_WEEK })
        assertTrue("$big", big.none { it.text == "Per day" || it.text == "—" })
        // Its finish is years off, and a month and a day would name one of this year.
        val slow = kilograms.slow.stats!!.projectedFinish!!
        assertTrue("the fixture: $slow", slow > WidgetStates.TODAY.plusYears(1))
        val far = read(WidgetKind.BIG, kilograms.slow)
        assertTrue("$far", far.any { it.text == slow.toString().take(7) && it.description == slow.toString() })
    }

    @Test
    fun aPlanToGainCountsTheOtherWay() {
        val data = kilograms.gain
        val stats = data.stats!!
        assertTrue("the fixture", stats.direction < 0)
        val bar = read(WidgetKind.BAR, data)
        assertTrue("$bar", bar.any { it.text == "+${stats.neededKcalRounded} kcal / day" })
        assertTrue("$bar", bar.any { it.description?.contains("surplus") == true })
    }

    /** What §8 sells is not said either: a reader is not told what the eye is not shown. */
    @Test
    fun aLockedWidgetSaysOnlyWhatIsFree() = WidgetKind.entries.forEach { kind ->
        val data = kilograms.locked
        val nodes = read(kind, data)
        assertTrue("$kind: $nodes", nodes.any { it.text == Units.formatWithUnit(data.latestKg!!, WeightUnit.KG) })
        assertTrue("$kind: $nodes", nodes.any { it.text?.contains("nlock") == true })
        nodes.forEach { node ->
            val said = node.heard
            assertTrue("$kind says \"$said\"", "%" !in said && "kcal" !in said && "plan" !in said && "chart," !in said)
        }
    }

    @Test
    fun withoutAPlanEveryWidgetSaysHowToGetOne() = WidgetKind.entries.forEach { kind ->
        val nodes = read(kind, kilograms.noPlan)
        assertTrue("$kind: $nodes", nodes.any { it.text?.endsWith("et a goal") == true })
        assertTrue("$kind: $nodes", nodes.any { it.text == "79.2 kg" })
        val empty = read(kind, kilograms.empty)
        assertTrue("$kind, with no weight either: $empty", empty.single().text!!.endsWith("et a goal"))
    }
}
