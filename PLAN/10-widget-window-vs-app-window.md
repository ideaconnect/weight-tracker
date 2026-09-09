# 10 · The widget window and the app window

**Status:** open · **Effort:** decision, then small · **Priority:** low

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

## Tasks

- [ ] Decide, and write the rule into CLAUDE.md's chart section either way.
- [ ] If 1: change `planWindow` to include `finishDay` when it is within the
      cap; `ChartWindowTest` gets cases for a landing inside and outside the
      cap and for a lapsed plan; the fortnight's day-8 to day-12 charts should
      then show the blue landing.
- [ ] If 1: apply the same cap in `WidgetPainter` so a projection years out
      does not squash the widget's plot (a ten-year projection is already
      hidden by `PlanMath`, but a six-month one is not).
- [ ] Run `chart-frames-the-plan`, `chart-gestures`, `fifteen-days-missed`,
      `widget-charts`, `e2e/widget_sizing.py`.
- [ ] CHANGELOG.

## Acceptance

- On any morning, the home chart and the launcher widget either both name
  the trend's landing or both let it run off the edge.
