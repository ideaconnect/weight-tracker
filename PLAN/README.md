# Plan

Improvements found while watching the app run through simulated weeks and
fortnights on the emulator (2026-09-05 to 2026-09-08). Each file is one ticket:
what was seen, where it lives, what should happen instead, and a checklist to
work through. Ordered by how much a real user is likely to notice.

| # | Ticket | Effort | Why it matters |
|---|--------|--------|----------------|
| 01 | [Today as an event](DONE/01-today-as-an-event.md) | small | **done** — one `DayChange.today` for the app and the widgets |
| 02 | [The morning card's verdict](DONE/02-morning-card-verdict.md) | small | **done** — the card states the target and judges nothing |
| 03 | [Feasibility at plan creation](DONE/03-plan-feasibility-at-creation.md) | small | **done** — graded in the editor, refused if impossible |
| 04 | [A reached plan's afterlife](DONE/04-reached-plan-afterlife.md) | medium | **done** — a goal reached becomes a goal held |
| 05 | [The ad SDK and the foreground](DONE/05-ad-sdk-foreground-blip.md) | investigation | **done** — blip never reproduced; the banner is fixed anyway |
| 06 | [Widget rendering off the broadcast path](DONE/06-widget-rendering-off-broadcast.md) | medium | **done** — off the broadcast, and off the main thread |
| 07 | [A locked widget still shows something](DONE/07-locked-widget-degradation.md) | small | **done** — it keeps its shape and shows the free facts |
| 08 | [One word for the pace](DONE/08-unify-pace-wording.md) | trivial | **done** — "On pace" on every surface |
| 09 | [Audit History](DONE/09-history-audit.md) | medium | **done** — three scenarios, and deleting says what it costs |
| 10 | [The widget window and the app window](DONE/10-widget-window-vs-app-window.md) | decision | **done** — one rule frames the landing on both |
| 11 | [The chart announces its verdict](DONE/11-chart-accessibility-verdict.md) | small | **done** — screen readers get the verdict too |

A finished ticket keeps its write-up and moves to [DONE/](DONE/); the row above
stays, so the table is the whole history rather than only what is left.

## Working a ticket

- Read `CLAUDE.md` first. It holds the rules the tickets refer to by name:
  the status colour, the energy figure, "on plan", the plan's two endings,
  the chart floor, and the list of things that bit once already.
- `domain/PlanMath.kt` is the single source of every derived number and
  `ui/Format.kt` of every sentence. A change to what a screen says starts in
  one of those two files and is pinned in `PlanMathTest`, `PlanTimelineTest`,
  `FormatReminderTest` or `FormatPlanCopyTest` before any screen is touched.
- Verify on the emulator, never from previews. The relevant scenarios are
  named in each ticket; `python e2e/run.py --skip-build <names>` runs a subset
  and overwrites `e2e/report/report.html`, so restore the report from a full
  run afterwards or finish with `python e2e/run.py`.
- The temporal scenarios move the emulator's clock; `TemporalTest` seeds on
  2026-08-27 and the seven- and fifteen-day arcs start on 2026-07-01. Their
  expected figures are worked out by hand before the run, not read off the
  screen.
- Update `CHANGELOG.md`, and `CLAUDE.md` when a rule changes. Do not commit
  anything under `secrets/`.

## Verification that applies to every ticket

```
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
python e2e/run.py --skip-build <scenarios named in the ticket>
python e2e/widget_sizing.py      # after any widget change
python e2e/run.py                # before calling it done
```
