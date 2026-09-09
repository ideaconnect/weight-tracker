# 06 · Widget rendering off the broadcast path

**Status:** open · **Effort:** medium · **Priority:** medium

## What was seen

On 2026-09-07, with the host machine starving the emulator, placing two
widgets made the system kill the app: "ANR in tech.idct.weighttracker.debug,
Reason: Process ProcessRecord failed to complete startup", reported by the
runner as "Process crashed". The widget broadcast had to start the process,
which then had to compose two Glance widgets and paint their chart bitmaps
inside the broadcast's window. A slow phone with a full launcher page of
widgets is the same shape.

## Where it lives

- `app/src/main/kotlin/tech/idct/weighttracker/widget/WidgetUpdater.kt`:
  `updateAll` calls `GlanceAppWidget.updateAll` for six widget classes in
  sequence.
- `app/src/main/kotlin/tech/idct/weighttracker/widget/WeightWidgets.kt`:
  `BaseWeightWidget` and the six widgets; `provideGlance` loads
  `WidgetData.flow` and paints with `WidgetPainter`.
- `app/src/main/kotlin/tech/idct/weighttracker/widget/WidgetPainter.kt`:
  bitmap rendering at the cell's pixel size; `Render` has a pixel budget.
- `work/DayChange.kt`, `work/PlanRefreshWorker.kt`, `work/Reminder.kt`,
  `ui/AppViewModel.kt`: the callers of `updateAll`.
- Glance receivers: `*WidgetReceiver` classes at the end of
  `WeightWidgets.kt`, each a `GlanceAppWidgetReceiver`.

## What should happen

Nothing heavy runs inside `onReceive`. The receiver records that an update is
wanted and a `CoroutineWorker` (or Glance's own worker via
`GlanceAppWidget.update` from a worker) composes and paints. The first frame
after a cold start may show the last RemoteViews the launcher cached, which is
acceptable; what is not acceptable is the process being killed for taking
longer than ten seconds to draw six bitmaps on a slow phone.

Also worth doing: paint the bitmaps once per size, not once per widget
instance, when two instances share a cell size, and skip repainting when
`WidgetData` and the day have not changed since the last paint (a hash of the
inputs stored in the widget's state).

## Tasks

- [ ] Measure first: time `WidgetUpdater.updateAll` on the emulator with the
      six widgets placed (a log line around it) at native density and at
      `hdpi-320-text130`, which `e2e/widget_sizing.py` sets up.
- [ ] Move `updateAll` behind a unique `OneTimeWorkRequest`
      (`ExistingWorkPolicy.KEEP`) named `widget-refresh`; have the receivers,
      `DayChange`, `PlanRefreshWorker` and the view model enqueue it rather
      than call it. Keep a direct path for the debug fixture loader so the E2E
      shots are deterministic.
- [ ] Cache the last inputs' hash in Glance `updateAppWidgetState`; skip the
      paint when unchanged and the day is the same.
- [ ] Keep `DayChange.today` as the fifth source of `WidgetData.flow`; the
      worker must not undo the midnight fix (CLAUDE.md, "Redrawing a widget
      does not move it on to a new day").
- [ ] `WidgetCellTest` and `widget_sizing.py` unchanged in intent; run them.
- [ ] E2E: `widgets`, `widgets-behind`, `widget-charts`, `temporal-widgets`
      (which proves the day change reaches widgets with the app closed) and
      the fortnight arcs.
- [ ] CHANGELOG; CLAUDE.md note on why rendering is not in the receiver.

## Acceptance

- No widget update runs on the broadcast thread's clock.
- `temporal-widgets` still turns amber on its own after the clock moves.
- Under `e2e/widget_sizing.py`'s heaviest profile the app never ANRs.
