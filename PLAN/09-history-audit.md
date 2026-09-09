# 09 · Audit History the way the chart was audited

**Status:** open · **Effort:** medium · **Priority:** medium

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

## Tasks

- [ ] Read the screen and list what it shows per row (date, weight, source
      badge, change from the previous entry?) and what the edit sheet allows
      (date change? source change?).
- [ ] E2E `history-edit`: seeded fixture, open History, edit day 57's weight
      to 79.0 from the row, assert Home's figures follow ("0.6 kg ahead"),
      photograph the list before and after.
- [ ] E2E `history-delete-tombstone`: delete a day that Health Connect holds
      (use `SeedData`'s HC rows or `syncedToday`), run a sync, assert the day
      stays empty; then log it by hand and assert it comes back as MANUAL.
      Photograph the list at each step and the row's source badge.
- [ ] E2E: delete today's entry and check the reminder card is rebuilt
      without "Already logged today" (`Reminder.refreshIfShowing` is called
      from `deleteEntry`).
- [ ] Copy audit against section 12 for every string on the screen and the
      sheet; confirmation dialogs say what is kept and what is lost, like the
      backup ones do.
- [ ] Widgets after an edit or delete: the same-day widget update is in the
      view model; check the launcher after each in the scenarios above.
- [ ] Add findings to CHANGELOG and any new rule to CLAUDE.md.

## Acceptance

- Two History scenarios in `e2e/run.py` with screenshots, both green in a
  full run.
- The tombstone behaviour is visible in the report, not only in the code.
