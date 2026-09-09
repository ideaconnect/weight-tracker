# 01 · Today as an event, not a side effect of being away

**Status:** open · **Effort:** small · **Priority:** highest

## What was seen

`temporal-plan` and three sibling temporal scenarios failed in a full run on
2026-09-08 with Home still showing the seeded day after the harness had sent
the app to the background, moved the clock forward a week and brought it back.
The lifecycle log showed why: the activity was resumed by something else four
seconds into the seven-second background pause and stopped again just before
the clock moved, so the real return came within the five-second grace of the
view model's `WhileSubscribed`, the date flow never restarted, and the screen
stayed on the old day. The same thing happens to a person who switches apps
for a moment across midnight, or whose phone corrects its clock while the app
is in the recents.

## Where it lives

- `app/src/main/kotlin/tech/idct/weighttracker/ui/AppViewModel.kt`: the
  `today` flow (a loop that emits `LocalDate.now()` and delays until a minute
  past midnight) combined into `ui`, which is shared with
  `SharingStarted.WhileSubscribed(5_000)` at about line 167. The comment above
  the flow says "re-subscription on resume restarts the flow", which is the
  assumption that fails.
- `app/src/main/kotlin/tech/idct/weighttracker/work/DayChange.kt`: `today`
  is a `StateFlow` the widgets listen to, set in `DayChange.refresh` from the
  midnight alarm and `PlanRefreshWorker`. It conflates equal values, so
  setting it again on the same day is free.
- `app/src/main/kotlin/tech/idct/weighttracker/work/Reminder.kt`:
  `BootReceiver` already handles `TIME_SET`, `TIMEZONE_CHANGED` and boot,
  re-arming alarms and redrawing widgets; it does not tell the UI.
- `AppViewModel.onAppResumed` runs sync, billing restore and a widget update
  on every resume; it is the natural place for a date re-read.

## What should happen

The date the UI uses is refreshed whenever the app could have crossed a
midnight without noticing: on every resume, on `TIME_SET` and `DATE_CHANGED`,
and at midnight as now. The simplest shape is to make the view model's date
come from `DayChange.today` and have `onAppResumed` and `BootReceiver` call
`DayChange.refresh`, so one `StateFlow` is the day for the app and the
widgets alike. The midnight loop in the view model then goes away.

## Tasks

- [ ] Replace the view model's private `today` flow with `DayChange.today`
      in the `combine` that builds `ui`, keeping `AppUiState.today` as is.
- [ ] Call `DayChange.refresh(context)` from `AppViewModel.onAppResumed`
      (or a lighter `DayChange.markToday()` that only sets the flow, since a
      resume already redraws widgets).
- [ ] Have `BootReceiver` set the day as well as re-arming alarms on
      `TIME_SET` and `TIMEZONE_CHANGED`.
- [ ] Remove the "re-subscription restarts the flow" comment and the seven
      second `backgroundApp` pause in `E2eTestBase` can shrink to what the
      lifecycle needs; keep it if other scenarios depend on it.
- [ ] Unit test: a fake-clock test is not possible for `LocalDate.now()`,
      so pin the wiring instead: `DayChange.today` emits once per distinct
      day and `refresh` on the same day emits nothing.
- [ ] E2E: `temporal-chart` already asserts today from the chart's own
      description after a jump; add a variant that backgrounds the app for
      only two seconds, moves the clock and returns, which fails today.
- [ ] Run `temporal-plan`, `temporal-pin`, `temporal-deadline`,
      `temporal-chart`, `seven-days-reached`, `fifteen-days-missed`.
- [ ] CHANGELOG entry; CLAUDE.md note under "Things that bit once already"
      replacing the resume assumption.

## Acceptance

- After any background of any length across a date change, Home, the chart
  marker, the reminder preview and the widgets all show the new day within a
  second of the app being in front.
- The full suite passes with the ad banner present in the seeded scenarios
  (see ticket 05 for why that matters).
