package tech.idct.weighttracker.ui.chart

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import tech.idct.weighttracker.domain.ChartFrame
import tech.idct.weighttracker.domain.Win
import kotlin.math.abs
import kotlin.math.max

/** What a touch on the chart turned out to be for. */
private enum class Touch { SCRUB, SCROLL, PINCH, OVER }

/** A finger that rests for this long asks about a day. One that is on its way does not. */
private const val REST_MS = 100L

/**
 * One finger across or at rest scrubs, two fingers zoom about the day between them and pan it.
 * One finger up or down is the page's: the chart is the top third of a page that scrolls, and
 * it used to hold every thumb that began on it.
 *
 * Nothing here is captured. The handler outlives the composition that made it, so it asks for
 * the chart as it is now: captured, the plot was the one of the first composition, which has no
 * width. And restarting the handler for a new window would end a pinch at its first step.
 */
internal fun Modifier.chartGestures(
    /** The frame and the plot as they are now, or null before the chart has a size. */
    chart: () -> Pair<ChartFrame, Plot>?,
    /** The day under the finger, or null once there is none. */
    onScrub: (Float?) -> Unit,
    onWindow: (Win) -> Unit,
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        fun scrubAt(finger: PointerInputChange) = onScrub(chart()?.second?.dayAt(finger.position.x))
        val down = awaitFirstDown(requireUnconsumed = false)
        var touch = withTimeoutOrNull(REST_MS) { whatFor(down) }
        if (touch == null) {
            scrubAt(down)
            touch = whatFor(down, onMove = ::scrubAt)
        }
        if (touch == Touch.SCRUB || touch == Touch.PINCH) {
            followFingers(chart, onOne = ::scrubAt, onTwo = { window ->
                onScrub(null)
                window?.let(onWindow)
            })
        }
        onScrub(null)
    }
}

/**
 * Waits until the finger has moved, or is not alone any more. Nothing is consumed before that,
 * so the page can still take the gesture.
 */
private suspend fun AwaitPointerEventScope.whatFor(
    down: PointerInputChange,
    onMove: (PointerInputChange) -> Unit = {},
): Touch {
    while (true) {
        val pressed = awaitPointerEvent().changes.filter { it.pressed }
        val finger = pressed.firstOrNull() ?: return Touch.OVER
        if (pressed.size > 1) return Touch.PINCH
        val moved = finger.position - down.position
        if (moved.getDistance() > viewConfiguration.touchSlop) {
            return if (abs(moved.y) > abs(moved.x)) Touch.SCROLL else Touch.SCRUB
        }
        onMove(finger)
    }
}

/** From here on every movement is the chart's, until the last finger is up. */
private suspend fun AwaitPointerEventScope.followFingers(
    chart: () -> Pair<ChartFrame, Plot>?,
    onOne: (PointerInputChange) -> Unit,
    /** The window two fingers have moved the chart to, or null while they have only landed. */
    onTwo: (Win?) -> Unit,
) {
    var pinched = false
    var before: Fingers? = null
    // The window as this pinch last left it. Read back from the composition, two events in one
    // frame both started from the same window and the second undid the first.
    var window: Win? = null
    var event = currentEvent
    while (true) {
        val pressed = event.changes.filter { it.pressed }
        val (frame, plot) = chart() ?: return
        when {
            pressed.isEmpty() -> return
            pressed.size > 1 -> {
                val now = Fingers(pressed[0].position.x, pressed[1].position.x)
                window = before?.let { from ->
                    frame.pinched(
                        window ?: plot.win, plot.across(from.middle), plot.across(now.middle),
                        spread = now.apart / from.apart,
                    )
                }
                onTwo(window)
                before = now
                pinched = true
            }
            // The finger left over from a pinch does not scrub.
            pinched -> before = null
            else -> onOne(pressed.first())
        }
        event.changes.forEach { if (it.positionChange() != Offset.Zero) it.consume() }
        event = awaitPointerEvent()
    }
}

private class Fingers(a: Float, b: Float) {
    val middle = (a + b) / 2f
    val apart = max(20f, abs(a - b))
}
