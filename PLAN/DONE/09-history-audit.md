# 09 · Audit History the way the chart was audited

**Status:** done (2026-09-10) · **Effort:** medium · **Priority:** medium

## What was seen

Nothing, which is the point. The seven- and fifteen-day arcs photographed
Home, the widgets, the Plan screen, the reminder and both endings every
morning, and the audit that followed found six things to fix. The History
screen, where entries are edited and deleted, was never photographed, and it
holds the one rule with the most room for surprise: a deleted day keeps a
tombstone so Health Connect does not refill it (section 4), and a manual save
lifts the tombstone.

## Where it lives

- `app/src/main/kotlin/tech/idct/weighttracker/ui/screens/HistoryScreen.kt`.
- `app/src/main/kotlin/tech/idct/weighttracker/ui/screens/Sheets.kt`: the
  edit sheet, if it is shared with the log sheet.
- `app/src/main/kotlin/tech/idct/weighttracker/data/repo/WeightRepository.kt`:
  `deleteEntry` (writes the tombstone), `saveManualEntry` (clears it, around
  line 45), the section 4 sync rules.
- `ui/AppViewModel.kt`: `updateEntry`, `deleteEntry` (both now dismiss the
  sheet before the widget redraw).
- `app/src/androidTest/kotlin/tech/idct/weighttracker/e2e/TrackingTest.kt`:
  `manual-entry` covers logging and same-day replacement; `hc-sync-in` and
  `hc-sync-out` cover sync; nothing covers edit, delete or the tombstone from
  the History screen.

## What the screen shows

Grouped by week, newest first. A group header carries the date range and the
week's average; a row carries the date (`MM-dd`), the weight, the day-over-day
delta — green towards the goal, amber away from it, muted inside 0.05 kg — and a
source badge. The header above the list counts the entries.

The edit sheet allows the **weight only**, in 0.1 steps of the unit on screen.
Not the date, not the source — the date is the row's identity and the source is
§4's own rule, and the sheet says the consequence of editing a synced entry in
plain words rather than offering to change it.

## Tasks

- [x] Read, and listed above.
- [x] `history-edit`. It edits *today's* row rather than "day 57", because that is
      the row §5's own margin is measured from and the one Home reacts to: 79.2
      corrected to 79.0 takes "0.4 kg ahead" to "0.6 kg ahead". The list is
      photographed before and after, and so is the sheet.
- [x] `history-delete-tombstone`, the whole rule end to end: a day Health Connect
      holds is deleted, a sync runs, the day is still empty, then it is logged by
      hand and comes back as MANUAL. Every step photographed.
- [x] The reminder check, as `reminder-after-delete` and in `ReminderTest` rather
      than a third copy of `waitForReminder` and `grantNotifications` in a new
      file. A card already in the shade stops saying "Already logged today" and
      gets its inline field back — which is the half that matters, since a card
      asking for a weigh-in with no way to answer is worse than a stale one.
- [x] The copy audit, below.
- [x] Widgets after an edit: `WidgetData.load` — the snapshot a widget draws
      from — is read back and carries the corrected weight. Not by placing a
      widget: `temporal-widgets` and the fortnight arcs already watch real ones
      redraw, and a placement here buys flake rather than coverage.
- [x] CHANGELOG and CLAUDE.md.

## The copy audit

- **Deleting a day said nothing about what it costs.** One tap on a bin icon,
  irreversible, and a toast reading "Entry removed" — while §4 had quietly written
  a tombstone, so the day is held empty against every future sync until it is
  logged by hand again. Nothing on screen said either half. It asks first now, in
  the shape the backup dialogs use: what is removed, that it cannot be recovered,
  what goes on being true afterwards, and how to undo it. The toast says the
  second half too.
- **"Keep it" closed the edit sheet as well.** There is one overlay slot, so the
  confirmation replaced the sheet it was opened from, and dismissing it cleared
  everything — somebody who read the warning and decided against it lost the
  screen they were on. Cancelling reopens the sheet.
- **The row's badge says "Sync" where every other surface says "Health Connect"** —
  the edit sheet ("Came from Health Connect."), the reminder ("Health Connect has
  79.2 kg for today."), and the row's own spoken description ("from Health
  Connect"). Left as it is, deliberately and not by omission: the badge is a chip
  at the end of a row already carrying three figures, "Health Connect" is three
  times as long and would have to ellipsise at a large text scale, and §12 says to
  check the prototype before inventing wording — which cannot be done from here
  (`DesignSync` needs `/design-login`). Flagged for whoever owns the specification.
- Everything else on the screen and the sheet reads as §12 asks: factual, no
  congratulation, ISO dates, the empty state explains where entries come from.

## Found while doing it

- **`backgroundApp`'s own assertion could fire on a slow machine.** PLAN/05 added a
  check that the app has not come back to the foreground by itself; it slept the
  pause and then looked, and `pressHome()` is a request rather than an event. On a
  loaded run the launcher was still arriving two seconds later, so a two-second
  pause read as "the app is in front" and `temporal-quick-return` failed on a green
  build. It now waits for the app to have really gone before starting the pause,
  which is also what makes the check mean "it came back" rather than "it had not
  left yet".

## Acceptance

- Two History scenarios in `e2e/run.py` with screenshots, both green in a full
  run. *Met — three, with `reminder-after-delete`.*
- The tombstone behaviour is visible in the report, not only in the code. *Met:
  six screenshots walk it, from the synced row through the dialog that now names
  the consequence to the day coming back as the user's own.*
