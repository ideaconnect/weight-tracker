# 10 · The widget window and the app window

**Status:** done (2026-09-09) · **Effort:** decision, then small · **Priority:** low

## What was seen

On the failing fortnight the launcher's 4x2 chart named "07-21" as the
trend's landing while the home chart, whose plan window ends four days past
the target, let the dotted trend run off its right edge with no date. Both are
correct by their own rule: the widget cannot be panned, so it stretches its
window to `max(span, today, projection)`; the home chart frames the plan and
lets history and the far future be a pan away. A person comparing the two on
the same morning sees a date on one and not the other.

CLAUDE.md says the widget sparkline and the home chart are meant to be the
same drawing.

## Where it lives

- `app/src/main/kotlin/tech/idct/weighttracker/ui/chart/WeightChart.kt`:
  `planWindow` (`end = max(span, max(todayIndex, lastEntryDay)) + 4f`),
  `chartBounds`, the landings placed under the axis, `ChartWindowTest`.
- `app/src/main/kotlin/tech/idct/weighttracker/widget/WidgetPainter.kt`:
  `xMax = max(max(span, lastDay), finishDay)`, the `landings` list.

## Options

1. Extend the home chart's default window to the projection landing when it
   falls within, say, three weeks of the target; beyond that keep the plan
   frame. The widget already behaves this way with no cap.
2. Cap the widget's window the way the app does, and let the landing fall off
   the edge there too, with the dotted line running out. Loses the one date a
   behind plan most wants to know.
3. Leave both as they are and record the difference in CLAUDE.md as
   intended.

Recommended: 1, with the cap, so both charts name the landing whenever it is
near enough to be a plan rather than a warning.

## Decision

Option 1, with the cap, as recommended — and the cap is one function both
surfaces ask, `ChartScale.framedEnd`, because the acceptance criterion is
agreement and two rules that happen to agree today will not tomorrow.

Three weeks is the cap, and it needed a second half the ticket did not
anticipate. On the §5 example three weeks is 14% of the plan; on the failing
fortnight's thirteen-day plan it is 160%, and framing a landing that far out
would draw the plan as a stub in the left of the plot — which is the very fault
the widget half of this ticket exists to fix. So the reach is also never further
past the plan's end than the plan is long, which keeps the plan at half the
picture or better whatever the projection says. On a plan of any real length the
three weeks is what binds; on a short one its own length is.

The frame therefore does follow the landing day by day while it is in reach, and
snaps back to the plan on the morning the landing goes out of reach. That is the
right edge only. The left edge is still the plan's first day, which is what
`planWindow` was rewritten for and what makes today's marker the thing that
moves, so `ChartWindowTest`'s "the window does not move while the plan runs"
still holds for a plan whose projection is not framed.

## Tasks

- [x] Decided, and written into CLAUDE.md's chart section beside the
      `planWindow` paragraph it amends.
- [x] `planWindow` and `chartBounds` both take the landing — the bounds too, or
      a framed landing would be clamped straight back off the edge, since the
      bounds are the pan limits the window is clamped into. `ChartWindowTest`
      has cases for a landing inside the cap, one past it, a short plan that
      cannot afford three weeks, a lapsed plan whose reach is measured from
      today, the bounds holding every framed landing, and the day chips being
      unmoved by any of it. `ChartScaleTest` pins the rule itself.
- [x] The same rule in `WidgetPainter.xMaxDays`, which had no cap at all. Its
      projection line is now clamped to the frame the way the home chart's is,
      so a landing out of reach runs off the edge at the slope it really has
      rather than into the padding.
- [x] `LandingFrameTest` is the acceptance criterion as a test: it walks a plan
      morning by morning and asserts the two surfaces frame the landing or drop
      it together — on the §5 example for 200 days, and on the failing
      fortnight day by day including the morning after the deadline.
- [x] Ran `chart-frames-the-plan`, `chart-gestures`, `widget-charts`,
      `fifteen-days-missed`, `e2e/widget_sizing.py`, the unit suite and
      `assembleRelease`; then the whole E2E suite.

## Found while doing it

- `WidgetPainter` could not be read from a plain JVM test: `mediumFace` called
  `Typeface.create` in the object's initialiser, which returns null against the
  stubbed `android.jar` and took the whole object down with it. It is `by lazy`
  now, as `mono` already was and for the same reason — nothing here should ask
  the platform for a face until something draws with it — which is what lets
  `LandingFrameTest` compare the two windows in a unit test rather than on a
  device.
- The `mono` doc block had drifted onto `xMaxDays`, so the function documenting
  the window was headed by a paragraph about a font. Put back.

## Acceptance

- On any morning, the home chart and the launcher widget either both name
  the trend's landing or both let it run off the edge. *Met: pinned in
  `LandingFrameTest` over a 200-day walk and the failing fortnight, and
  photographed on the fortnight's day 10, day 13 and day 14, where the two now
  print 07-21, 07-25 and 07-26 together.*
