# 04 · A reached plan's afterlife

**Status:** open · **Effort:** medium · **Priority:** medium

## What was seen

After the trophy and "Keep tracking", Home keeps the finished plan: "0.0 kg
to go · 100%", "Goal reached", and "On pace: 2026-07-08" which is the day
itself, for ever. The chart's plan line ends at the goal and the band stops.
The Plan screen says the goal was reached and invites a new one, and "New
plan" in its header opens the restart flow. Nothing else changes as days pass,
and the reminder keeps saying "You've reached your goal of 81.0 kg."

## Where it lives

- `domain/PlanMath.kt`: `PlanStats.reached`, `projectedFinish` (today when
  reached and the trend is still falling), `planKgAt` clamps at the target
  past the span.
- `ui/Format.kt`: `rateNeeded` ("Goal reached"), `projection` ("On pace: …"),
  `planNote` (reached branch), `reminderBody` (reached branch).
- `ui/screens/HomeScreen.kt`: the plan card and the "Today's target" card.
- `ui/screens/SuccessScreen.kt`: "Set a new goal" goes to `Routes.PLAN_RESTART`.
- `ui/chart/WeightChart.kt` and `widget/WidgetPainter.kt`: the plan line's
  flat continuation past the target and the band.

## What should happen

A reached plan becomes a maintenance plan without the person having to do
anything:

- The projection is hidden once `reached` (there is nothing to project to).
- The "Today's target" card reads the goal as a level to hold: "Holding 81.0
  kg", with the margin above or below it in the status colour, so a bounce of
  0.4 kg over the goal reads as "0.4 kg over" in amber and a further loss as
  "0.2 kg under" in green.
- The chart keeps the flat line and band at the goal, which it already draws,
  and the today marker keeps walking.
- After a period (proposed fourteen days), the plan card offers a new goal:
  "Held for two weeks. Set a new goal?" leading to the restart flow.
- The reminder says "You're holding 81.0 kg. Yesterday you were 80.9 kg."

This is copy and a few rules, not new maths: `aheadKg` against the flat line
already gives the margin.

## Open decisions

- Whether "over the goal" on a maintenance plan turns the status amber at the
  same 0.05 kg threshold or a wider one. Recommended: the same threshold, so
  one rule governs the colour everywhere.
- Whether to keep the trophy's "Keep tracking" wording or change it to "Hold
  it here".

## Tasks

- [ ] `PlanStats.maintaining` = `reached && dated`; `projectedFinish` null
      when reached.
- [ ] `Format.aheadLine`, `aheadChip`, `reminderBody`, `planHeadline`,
      `rateNeeded`, `planNote`: maintenance wording, pinned in
      `FormatPlanCopyTest` and `FormatReminderTest`.
- [ ] Home plan card: the "held for N days, new goal?" offer after fourteen
      days, using `MissedPlanCard` as the pattern.
- [ ] `PlanTimelineTest`: extend the walk past a reached goal and assert the
      margin flips colour when the weight bounces over the goal.
- [ ] E2E: `seven-days-reached` continues three more mornings after the
      trophy, logging 80.9, 81.3 (over, amber) and 80.8 (under), photographing
      Home and the widget; `temporal-reached` gains the fourteen-day offer.
- [ ] Widgets read the same `PlanStats`; check the 4x2 bar's percentage and
      the 4x4's "Finish" cell on a maintenance plan (probably "—").
- [ ] CHANGELOG; CLAUDE.md gets a paragraph under the two endings.

## Acceptance

- No "On pace: today" on a reached plan.
- A weight above the goal after reaching it is shown as such, in amber, and a
  weight below it in green.
- The person is invited to a new goal after two weeks of holding.
