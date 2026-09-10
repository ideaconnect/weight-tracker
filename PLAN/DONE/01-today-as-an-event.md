# 01 · Today as an event, not a side effect of being away

**Status:** done (2026-09-10) · **Effort:** small · **Priority:** highest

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

- [x] `private val today: Flow<LocalDate> = DayChange.today`. One StateFlow is the
      day for the app and the launcher alike, so the two cannot disagree by
      construction rather than by two mechanisms happening to arrive at the same
      answer.
- [x] `DayChange.markToday()` — the whole of `refresh` minus the redraw — called
      from `onAppResumed`, and called *first*, before the coroutine that syncs and
      backs up: the day is what every number on the screen about to be drawn is
      measured against, and it costs one comparison when nothing has changed.
- [x] `BootReceiver` already did this on `TIME_SET` and `TIMEZONE_CHANGED`.
      Read, confirmed, left alone.
- [x] The comment is gone, replaced by one that says why the assumption was wrong.
      The seven-second pause in `backgroundApp` stays: PLAN/05 put an assertion in
      there that the app has not come back to the foreground on its own, and a
      shorter pause is a smaller window for it. The new scenario below uses two
      seconds explicitly, which is the point of it.
- [x] `DayChangeTest`, pinning the wiring rather than the clock, as the ticket
      says — the app tests dates by moving a real emulator's clock, not by
      injecting one. Two things: saying the same day five times emits once, which
      is what stops every resume redrawing the world; and a late subscriber is told
      the day at once, which is what makes reading it from the view model safe.
- [x] **The midnight loop did not go away, it moved.** The ticket expected it to
      be redundant once the alarm sets the day — but an alarm can be missed, and
      "the app is open at 00:00" is the one case where the app can notice for
      itself without waiting for anything. It is `tickOverMidnight()` in the view
      model's `init` now and it *writes to the shared flow* instead of keeping a
      date of its own, so there is still only one answer; conflation makes the
      write free whenever the alarm got there first.
- [x] `temporal-quick-return`: two seconds away, the clock forward a fortnight,
      and the card, the chip and the chart's own marker all checked. **It was run
      against the reverted fix first and fails there**, which is the only way to
      know a regression test tests the regression.
- [x] Ran the five named scenarios, then the whole suite.
- [x] CHANGELOG; CLAUDE.md, replacing the resume assumption with what is true.

## Acceptance

- After any background of any length across a date change, Home, the chart marker,
  the reminder preview and the widgets all show the new day within a second of the
  app being in front. *Met, and `temporal-quick-return` measures the shortest
  background the harness can express — two seconds, well inside the five-second
  grace that was the only thing restarting the date before.*
- The full suite passes with the ad banner present in the seeded scenarios.
  *Met: locked-with-banner is the default for every seeded scenario (PLAN/05), so
  that is most of the suite.*
