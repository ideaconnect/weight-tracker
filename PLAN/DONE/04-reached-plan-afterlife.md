# 04 · A reached plan's afterlife

**Status:** done (2026-09-10) · **Effort:** medium · **Priority:** medium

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

## Decisions taken

- **The same 0.05 kg threshold**, as recommended. One rule governs §6's colour
  everywhere, and "0.4 kg over" is amber for exactly the reason "0.4 kg behind"
  is.
- **"Keep tracking" stays.** It is the prototype's wording and CLAUDE.md says to
  check the prototype before inventing; "Hold it here" would be a change for its
  own sake, and the screen it leads to now says "Holding" anyway.

## The one thing the ticket did not anticipate

`reached` was read off *today's weight*, so it could be undone. Logging 75.4 the
morning after touching 75.0 took the plan back to "behind plan" — and past the
target date all the way to `missed`, turning "You did it" into "Time is up" over
400 grams. None of the maintenance copy below means anything while that is true,
because the state it describes evaporates on the first heavy morning.

Reaching a goal is something that happened. It is read off the history now
(`counted.any { it met the target }`), which also makes it monotone over a plan's
whole life rather than only over a stretch with no weigh-in in it — one of the
three "invariants" CLAUDE.md warns about is simply true now.

## Tasks

- [x] Not `maintaining` — that would have been an alias for `reached`. What the
      screens needed was the *number*: `overGoalKg`, positive over the goal and
      negative under it, with `holdingSteady` / `overGoal` / `underGoal` around it
      mirroring `onPlan`. `projectedFinish` is null when reached, `progress` stays
      at 1, `todaysLevelKg` is the goal rather than a point on a line drawn to
      somewhere already arrived at, and `behind` follows `overGoal`.
- [x] `aheadLine` ("On target" / "0.4 kg over" / "0.2 kg under"), `aheadChip`
      ("vs goal", the sign on the weight), `planVerdict`, `rateNeeded` ("Holding
      75.0 kg"), `planHeadline`, `planNote` and `reminderBody`. Pinned in
      `FormatPlanCopyTest` and `FormatReminderTest`.
- [x] `HeldGoalCard`, beside `MissedPlanCard` in the same file because they are
      the same shape: an ending, a sentence, and the one thing to do about it.
- [x] `PlanTimelineTest` walks past the reached goal on every day: the bounce
      does not un-reach it, the margin flips colour, nothing is projected, and the
      offer counts from the first crossing.
- [x] `seven-days-reached` continues exactly as the ticket describes — 80.9, 81.3,
      80.8 — with Home and the launcher photographed on each. `temporal-reached`
      gains the offer *and* a bounce to 75.6 a hundred days later, which is the
      old fault in its sharpest form and is now three assertions.
- [x] Widgets: the 4x4's tile reads "—" as predicted, its bar stays full, and both
      turn amber over the goal.
- [x] CHANGELOG; CLAUDE.md, a paragraph under the two endings and a line about
      the widget copy below.

## Found while doing it

- **The widget kept a private copy of `Format.aheadChip`.** `aheadChipLabel`, whose
  own comment said "Mirrors Format.aheadChip", drifted the moment a reached plan
  started being measured against its goal: the app read "+0.3 vs goal" and the 4x4
  read "+0.3 vs plan" about the same morning, which a screenshot caught. The copy is
  gone and the widget calls `Format` like every other surface.
- **"0.6 kg to go" beside a bar reading 100%** — two answers to one question, on a
  plan that had drifted back over its goal. `planHeadline` says "Goal 75.0 kg" once
  reached; how far off it the reader is today belongs to the line under the bar.
- **`shootPlan` and two scenarios waited for "Today's target"** to know Home was
  up, and a reached plan does not say that any more. `waitForHome()` waits for
  "Last 7 days", which is the card beside it and says the same thing in both states.

## Acceptance

- No "On pace: today" on a reached plan. *Met: `projectedFinish` is null once
  reached, pinned on every day of `PlanTimelineTest`'s walk, and the 4x4's tile
  reads "—" in the photograph.*
- A weight above the goal after reaching it is shown as such, in amber, and a
  weight below it in green. *Met: "0.3 kg over" amber and "0.2 kg under" green,
  photographed on consecutive mornings of `seven-days-reached`, on Home and on the
  launcher.*
- The person is invited to a new goal after two weeks of holding. *Met: thirteen
  days is not enough and fourteen is, pinned in both `FormatPlanCopyTest` and
  `PlanTimelineTest`, and photographed in `temporal-reached`.*
