# 03 · Feasibility at plan creation

**Status:** open · **Effort:** small · **Priority:** high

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

- [ ] Add `PlanMath.STEEP_KCAL` (proposed 1000) with a doc comment that says
      what it is for, and `PlanStats` (or a small `DraftStats`) accessor that
      gives a draft's daily kcal before it is saved. `PlanMath.newPlan` plus
      `PlanMath.stats` on day zero already yields `planRatePerDay`; reuse it.
- [ ] `Format.draftEnergy(kcal)`: the three grades above, one function.
- [ ] `PlanEditScreen`: show the line under the date/pace controls, amber for
      the steep grade using `colors.behind` (not `WtTheme.accent`, see the
      CLAUDE.md note on the energy figure).
- [ ] Refuse an out-of-reach draft in `AppViewModel.startPlan` and
      `savePlan`, returning the sentence the way `validateTarget` does, and
      suggest the earliest workable date in the toast.
- [ ] `PlanMathTest`: grade boundaries, including the seven-day one-kilo plan
      (1200) and the worked example (about 370).
- [ ] E2E: extend `plan-edit` or `plan-start-weight` with a steep draft and
      photograph the hint; add an out-of-reach draft that is refused.
- [ ] Check the widget gallery previews and `WidgetPreviews.kt` are
      unaffected (they read saved plans only).
- [ ] CHANGELOG; CLAUDE.md "The energy figure" section gets the new
      threshold.

## Acceptance

- A draft asking for more than 2000 kcal a day cannot be started.
- A draft between the two thresholds can, and the person has been told.
- Home, widgets and the editor print the same kcal for the same plan.
