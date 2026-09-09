# 08 · One word for the pace

**Status:** open · **Effort:** trivial · **Priority:** low

## What was seen

The same date appears under three names: Home's plan card says "On pace:
2026-07-08", the Plan screen's row says "At current pace 2026-07-08", the 4x4
widget's cell says "Finish 07-08", and the chart labels the landing with a
blue "07-08" and a dot. They are all `PlanStats.projectedFinish`.

## Where it lives

- `ui/Format.kt`: `projection` ("On pace: …").
- `ui/screens/PlanScreen.kt`: the "At current pace" `StatLine`.
- `widget/WeightWidgets.kt`: the 4x4's "Finish" cell (search for
  `isoShort`).
- `ui/chart/WeightChart.kt` and `widget/WidgetPainter.kt`: the landing
  label and the "Trend" legend entry.
- The prototype settles wording; check it before choosing.

## Tasks

- [ ] Pick one phrase for the projected date and one for the plan's target
      date (proposed: "At this pace" for the projection everywhere, "Target"
      for the plan's date; the widget's short cell may keep "Finish" only if
      the prototype uses it).
- [ ] Apply in `Format.projection`, the Plan screen row, and the 4x4 cell.
- [ ] `FormatPlanCopyTest` and any E2E `waitFor` on "On pace" (grep the
      `androidTest` tree) updated.
- [ ] Run `on-track`, `behind`, `widget-charts`, `seven-days-reached`.
- [ ] CHANGELOG.

## Acceptance

- The projected finish is named the same way on Home, Plan and the widgets.
