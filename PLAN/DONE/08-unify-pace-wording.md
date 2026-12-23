# 08 · One word for the pace

**Status:** done (2026-09-09) · **Effort:** trivial · **Priority:** low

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

## Decision

"On pace" everywhere, not the proposed "At this pace" — decided with the user,
because the prototype could not be consulted (`DesignSync` needs `/design-login`,
which cannot run in a non-interactive session).

The reason to depart from the proposal is the widget. Its tile label is
`maxLines = 1` on a third of the cell, so a twelve-character phrase silently
ellipsises there and the 4x4 would have had to keep "Finish" — which is the
three-names fault with one name knocked off rather than fixed. "On pace" is
seven characters, exactly what the "Per day" tile beside it already spends, so
the widget can carry the same phrase as the app. It is also already Home's word.

"Target" needed no work: the Plan screen's header column has named the plan's
own weight and date that for as long as the screen has existed.

## Tasks

- [x] One phrase, and it lives in one place: `Format.ON_PACE`. The three
      surfaces print the constant rather than their own string, so the defect
      cannot come back one screen at a time.
- [x] Applied in `Format.projection` (Home), the Plan screen's `StatLine`, the
      4x4's `StatTile`, and `WidgetPreviews`' matching cell — the in-app gallery
      draws its own copy of that widget, and leaving it behind would have put
      the old word back on a screen inside the app.
- [x] `FormatPlanCopyTest` pins the label, the sentence Home builds from it, the
      empty string when there is no projection, and the *length* against the
      tile label beside it, because the width is why this phrase and not the
      other one. Nothing in `androidTest` or `e2e/` waited on the old wording —
      grepped, and there was nothing to update.
- [x] Ran `on-track`, `behind`, `widget-charts`, `seven-days-reached`, and
      `e2e/widget_sizing.py`, whose 1.3x-text profile is the render that would
      show the label truncating. It does not: photographed on the smallest 4x4
      cell, 250x250 at 1.3x, where "On pace" sits as comfortably as "Per day".
      The in-app preview was photographed too, by driving the gallery.
- [x] CHANGELOG, and a paragraph in CLAUDE.md's Copy section: one figure, one
      name, and the launcher is what decides how long that name may be.

## Not changed, deliberately

- **The chart.** Its landing is a blue date with a dot and no word, and the
  legend beside it names the *line* that reaches it — "Trend", which is what §13
  and `PlanMath.trendPerDay` call it. Renaming a line after a date would be a
  different error, and the ticket's acceptance is about Home, Plan and the
  widgets.
- **The colour.** The same date is the status colour on Home, on the Plan screen
  and on the 4x4 tile, and blue on both charts, where it belongs to the trend
  line. Worth a look by whoever owns §6, but it is not a wording question.

## Acceptance

- The projected finish is named the same way on Home, Plan and the widgets.
  *Met: all four surfaces that print it — Home's card, the Plan screen's row,
  the 4x4 widget and the gallery's preview of that widget — read `Format.ON_PACE`
  and were photographed saying "On pace".*
