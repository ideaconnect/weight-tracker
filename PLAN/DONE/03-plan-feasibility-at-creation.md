# 03 · Feasibility at plan creation

**Status:** done (2026-09-10) · **Effort:** small · **Priority:** high

## What was seen

A one-kilo week asks for about 1200 kcal a day below maintenance from its
first morning. The app accepts it without comment and only speaks up once the
catch-up rate passes `PlanMath.MAX_ACTIONABLE_KCAL` (2000), which on that plan
happened on day five of the failing arc. The person learns the plan was
unrealistic from the amber "Most likely impossible" line, days in.

The editor knows the plan's own rate the moment a target and a date (or a
weekly pace) are chosen: `PlanStats.planRatePerDay` times
`PlanMath.KCAL_PER_KG`.

## Where it lives

- `app/src/main/kotlin/tech/idct/weighttracker/ui/screens/PlanEditScreen.kt`:
  the "Your goal" editor with target stepper, "What should stay fixed?"
  (date or weekly pace), the "Pick a date" row and "Start this plan".
- `app/src/main/kotlin/tech/idct/weighttracker/domain/PlanMath.kt`:
  `validateTarget(startKg, targetKg)` already refuses a target on the wrong
  side; `newPlan(...)` builds the plan; `KCAL_PER_KG`, `MAX_ACTIONABLE_KCAL`.
- `Format.kcalNeeded` / `Format.OUT_OF_REACH` are the existing energy copy.
- `ui/AppViewModel.kt`: `startPlan(draft, todayKg)` is where a draft becomes
  a plan and where `validateTarget` is called synchronously.

## What should happen

The editor shows the plan's daily energy figure as it is being set, in the
same words the home screen uses, and grades it:

- up to about 1000 kcal a day: no comment, or "≈500 kcal / day, a steady
  pace";
- above about 1000 kcal a day: an amber hint, "This asks for about 1200 kcal a
  day below maintenance, more than most guidance. A later date or a lighter
  goal would ease it.";
- above `MAX_ACTIONABLE_KCAL`: the plan is refused with the same sentence the
  home screen would print, "Most likely impossible", and the editor offers the
  earliest date at which it becomes actionable.

Thresholds belong in `PlanMath` next to `MAX_ACTIONABLE_KCAL` so the editor,
Home and the widgets never disagree. The wording belongs in `Format`.

## Tasks

- [x] `PlanMath.STEEP_KCAL` (1000), beside `MAX_ACTIONABLE_KCAL`, and the accessor
      is `PlanStats.planKcalPerDay` / `planKcalRounded` — the plan's own rate, not
      the catch-up one — with `PlanMath.pace` grading it into a `PlanPace`.
      `PlanMath.draftStats` is the reuse the ticket asked for: `newPlan`, then
      `stats` on its own first day with nothing logged, so a draft is read exactly
      as a saved plan is.
- [x] `Format.draftEnergy(stats)`: the three grades, one function. It takes the
      stats rather than a bare kcal so it can say "deficit" or "surplus" — a gain
      plan is graded by the same arithmetic — and returns null for an undated plan,
      which asks for no daily rate and so has nothing to grade.
- [x] `PlanEditScreen` shows it under the mode's own controls, amber via
      `colors.behind`.
- [x] Refused in `AppViewModel`, on both paths, through one `outOfReach(plan)`
      helper. It grades the plan *as it would really be written* — which is the
      point of doing it there at all rather than trusting the editor: a new plan is
      pinned to the weight confirmed on the dialog after the editor has gone, and a
      plan asking a steady 900 kcal against 82.4 kg asks an impossible 2100 against
      84.0; an edit keeps §3's origin, so its pace is measured from a weight and a
      date the editor never had either.
- [x] `PlanMathTest`: both thresholds from just under to just over, the one-kilo
      week at 1200, the worked example, an undated plan, and that the suggested
      date really is both workable and the earliest.
- [x] A scenario of its own, `plan-feasibility`, rather than an extension of
      `plan-edit`: three drafts photographed and the refusal proved by trying to
      save it and reading the plan back unchanged.
- [x] The widget previews read saved plans only and are untouched; `widget-charts`
      and `widgets` confirm.
- [x] CHANGELOG; CLAUDE.md's "The energy figure" section gains the second figure,
      the two thresholds and why the refusal is in two places.

## Found while doing it

Both of these were caught by the new tests rather than by reading.

- **The worked example's plan rate is 410 kcal a day, not the 370 the home screen
  prints.** They are different figures and both are right: 370 is the catch-up rate
  on day 57, over the 95 days left; 410 is what the plan has asked for every day
  since it was drawn. That difference is the whole reason the grade is measured on
  the plan's own rate, and the test now pins both numbers side by side so nobody
  reconciles them by "fixing" one.
- **`earliestActionableDate` was offering a date a day later than it needed to.**
  A margin day had been added on the theory that landing exactly on the threshold
  would be refused by the same arithmetic that suggested it — it is not, because
  the grade refuses what is *over* the threshold and rounding to the nearest
  10 kcal cannot carry a figure already under it above. Three days is enough for
  half a kilo and it was offering four.

- **The new sentence could not be read aloud.** `ScreenSpeechTest` failed on it the
  first time it shipped: "≈410 kcal / day deficit — a steady pace." spends a "≈" and
  a spaced slash on being short, and a screen reader gets neither. That rule exists
  precisely so a figure cannot be added without a spoken form, and it worked.
  `Format.spokenDraftEnergy` is the spoken twin, rewriting only the figure because
  the sentences after it are already words, and `FormatPlanCopyTest` now pins both.

## Acceptance

- A draft asking for more than 2000 kcal a day cannot be started. *Met, in the
  editor and again in the view model; `plan-feasibility` taps Save on one and reads
  the plan back unchanged.*
- A draft between the two thresholds can, and the person has been told. *Met: the
  scenario saves a 1130 kcal/day plan after being told plainly what it asks for.*
- Home, widgets and the editor print the same kcal for the same plan. *Met on the
  day that matters — the morning a plan is created, when nothing has been lost yet
  and the catch-up rate is the plan's own rate. Pinned in `PlanMathTest`.*
