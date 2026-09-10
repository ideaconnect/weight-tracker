# 06 · Widget rendering off the broadcast path

**Status:** done (2026-09-10) · **Effort:** medium · **Priority:** medium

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

## What the measurement said

A `Log.d` around `updateAll`, kept, with a warning above 1500 ms. Read off a run
of `widgets` and `widget-charts` with the widgets really on the launcher:

| | before | after |
|---|---|---|
| first paint in a process | **1270 ms, on the main thread** | 390-531 ms, off it |
| warm paint | 32-350 ms | 17-142 ms |
| repaints in one 12 s stretch | 6, five of them identical | 6 asked for, 3 painted |
| `widget_sizing.py` per profile | 25-32 s | 16-18 s |

The first row is the finding the ticket did not anticipate and the larger of the
two faults. `updateAll` was running **on the main thread**: every caller in
`AppViewModel` is a `viewModelScope.launch`, which is `Dispatchers.Main`, and the
tid in the log was the pid. A second and a third of that is jank on any phone and
an ANR on a bad one, and it had nothing to do with broadcasts at all.

## Tasks

- [x] Measured first, and the log line stayed — at `Log.d` always, and a warning
      over 1500 ms, so the next reader gets the number rather than a suspicion.
- [x] `WidgetRefreshWorker`, unique work `widget-refresh`, `ExistingWorkPolicy.KEEP`.
      `WidgetUpdater.requestRefresh` enqueues it and the three callers that are on
      a broadcast's clock or a cold start's critical path use it: `Reminder`'s
      inline-log receiver, `DayChange.refresh`, and `Application.onCreate` — that
      last one because a cold start is very often a widget broadcast's own doing,
      which is the ANR in the report.
      The direct call stays for callers that already own a background thread and
      must know the paint has happened: the view model (its toast says "widgets
      updated"), `SyncService`, `BillingManager`, the workers, and the debug fixture
      loader, so the E2E shots stay deterministic.
- [x] **`updateAll` is `withContext(Dispatchers.Default)` inside itself** — one
      place rather than at eighteen call sites, so no caller can get it wrong again.
- [x] The unchanged-inputs skip, but not in `updateAppWidgetState`. It is
      `WidgetData.fingerprint()` against a process-local last-painted value, trusted
      for ten seconds only. Persisting it would have made a wrong fingerprint an
      open-ended stale widget, which is the fault this repository has been bitten by
      most; a ten-second window collapses the bursts — which is all the cost there
      was — and bounds the damage at a few seconds. `WidgetFingerprintTest` pins
      what has to be in it.
- [x] `DayChange.refresh` sets `DayChange.today` inline and *then* enqueues, so the
      worker paints the new day whenever it runs. Watched it happen in the log:
      `08-27 09:00:00` and `09-10 09:00:00` both painted rather than skipped, which
      is the date being in the fingerprint.
- [x] `WidgetCellTest` and `widget_sizing.py` unchanged in intent; both run.
- [x] E2E: `widgets`, `widgets-behind`, `widget-charts`, `temporal-widgets`, the
      fortnight arcs, then the whole suite.
- [x] CHANGELOG; CLAUDE.md, three paragraphs — why rendering is not in the
      receiver, the main-thread finding, and what the fingerprint is trusted for.

## Found while doing it

- **`ScreenSpeechTest` was measuring the wrong box.** `everyControlIsBigEnoughToHit`
  read `boundsInRoot`, which Compose clips to what is on screen, where §12's 44 dp
  is a question about how big a control was *built*. A scrolling list always has one
  row straddling its edge, so the rule passed or failed on scroll offset: History's
  row came out 395x0.4 dp on a day when the seeded dates happened to put one there,
  and the suite failed on a screen nothing had touched. It reads `node.size` now,
  which is also strictly more coverage — a control scrolled out of view used to
  measure 0 and be skipped, and is now measured properly.
- **`signup` timed out against Supabase** (`SocketTimeoutException` on the verify
  call) and passed on a re-run. Network, not the app.

## Follow-up (2026-09-10, found while working PLAN/05)

- **`ExistingWorkPolicy.KEEP` was the wrong policy**, and the ticket proposed it.
  It drops a request when one is *running*, not only when one is queued, and a
  paint already in flight has already read its data — so moving the clock while a
  repaint runs drops the new day's request and the launcher keeps yesterday's
  colour until the hourly beat. `temporal-widgets` failed on it in a full suite run
  (both widgets still green forty seconds after the day turned) and passed on the
  next, which is the one-run-in-three shape. It is `APPEND_OR_REPLACE` now: a
  second pass instead of a dropped one, and a second pass over unchanged data is
  nearly free because the fingerprint skips it. Four consecutive runs of
  `temporal-widgets` since, plus the full suite.

## Acceptance

- No widget update runs on the broadcast thread's clock. *Met: the three broadcast
  and cold-start callers enqueue.*
- `temporal-widgets` still turns amber on its own after the clock moves. *Met, and
  the log shows why it still does.*
- Under `e2e/widget_sizing.py`'s heaviest profile the app never ANRs. *Met: all
  three profiles, 24 cells each, no ANR in logcat — and 40% faster than before.*
- **And one the ticket could not have written:** no widget update runs on the main
  thread either. *Met: every timing line in a run now carries a tid that is not the
  pid.*
