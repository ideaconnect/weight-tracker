# 07 · A locked widget still shows something

**Status:** done (2026-09-10) · **Effort:** small · **Priority:** medium

## What was seen

After a scenario left two chart widgets on the launcher and the next scenario
ran with the entitlement locked, both cells became blank white cards reading
"Widgets locked · Tap to unlock", a 4x4 of nothing. A person whose purchase
lapses, or who restores a backup on a phone without the entitlement, sees the
same.

## Where it lives

- `app/src/main/kotlin/tech/idct/weighttracker/widget/WeightWidgets.kt`
  around line 284: the locked placeholder shared by the widgets.
- `WidgetData` carries `unlocked`; `repo.observeUnlocked()` feeds it.
- The gallery in `ui/screens/WidgetsScreen.kt` and the previews in
  `ui/screens/WidgetPreviews.kt` show what the paid widgets look like.
- Section 8 of the specification puts the widgets behind the unlock; the
  README and CHANGELOG record the free tier's contents (background sync is
  free, widgets are paid).

## What should happen

A locked widget keeps its shape and shows the free facts: today's weight and
the goal, in muted type, with the status colour withheld and the chart, ring,
bar and energy line replaced by one line, "Unlock for the chart" (or "for the
ring"), tappable into the paywall. It reads as the app's widget with a part
missing rather than an empty card, and it never leaks the paid content.

## Decision taken

Show the weight, as recommended. It is free on the home screen already, so it
sells nothing §8 is selling; and the goal goes beside it for the same reason. The
paid part is the picture — the chart, the ring, the bar — and the figures derived
from the plan's arithmetic, and none of those appear.

## Tasks

- [x] `LockedState` keeps the widget's shape: weight and unit, the goal on the
      right where there is room, and "Unlock for the chart" / "the ring" /
      "the bar" / "the glance" in `palette.muted`.
- [x] The tap action is untouched — it is on `BaseWeightWidget`'s root, outside
      the branch that chooses between locked, no-plan and content, which is why
      every state of every widget has always behaved the same way.
- [x] `WidgetCellTest.theLockedLayoutFitsEveryDeclaredMinimum`, at 1.0x and 1.3x.
- [x] The gallery is unaffected: `WidgetPreviews` never reads `unlocked`, and
      `WidgetsScreen` uses it only to decide whether tapping a preview places the
      widget or opens the paywall. Confirmed by reading and by `widget-charts`.
- [x] `widgets-locked`, which places two widgets unlocked and then takes the
      entitlement away — see below for why not `resetApp`.
- [x] `widget_sizing.py` renders both states: 48 cells a profile instead of 24.

## Where the design had to argue with itself

- **One design box for every size was wrong.** The locked layout is the same two
  lines everywhere, so it seemed to want one box — but that typeset a 4x2 as
  though it were a doubled 2x1: the scale came out at 2.05, the note at 24 sp
  effective, and "Unlock for the chart" no longer fitted across a cell with room
  to spare for it. Each size now scales in its own box, the one its unlocked
  `Content` already uses.
- **Sizing and deciding cannot share an estimate.** The shrink is
  `height / need` by construction, so `need × k` is exactly the height available
  and any error at all overruns it — which clipped the descenders off "Unlock for
  the glance" on both lock-screen strips. The type is chosen against a generous
  line budget and the two-line decision is taken against the real one.
- **The 2x1 was dropping the weight, not the note.** At 1.3x a 110x40 dp strip has
  32 dp for two lines and cannot hold them, and the first version dropped the line
  the ticket most wanted. They share one row instead — two `Text`s with a spacer,
  not "79.2 kg · Unlock", because that separator is a glyph `Speech.readsAsSymbols`
  refuses to let a reader hear spelled out.
- **The scenario does not use `resetApp` to lock.** It moved the launcher back to
  its default page, where the widgets are not. Flipping the entitlement in place
  is also the truer story: a lapsed purchase changes nothing else.

## Found while doing it

- `StatusPixels`, `statusPixels()` and `onLauncher()` were private to
  `TemporalTest`, and this ticket needed them for the opposite question — whether
  a locked widget shows *no* status colour. They are on `E2eTestBase` now, so the
  two cannot disagree about what green is.

## Acceptance

- A locked widget of every size shows today's weight and how to unlock, and fits
  its cell at 1.3x text. *Met, photographed at every declared minimum on three
  density and text profiles; the two lock-screen strips fall back to one row and
  still show both.*
- No chart, ring, bar, percentage or energy figure appears while locked. *Met, and
  `widgets-locked` proves the colour half of it off the launcher's own pixels:
  over 500 on-track pixels while unlocked, under 200 of either colour after.*
