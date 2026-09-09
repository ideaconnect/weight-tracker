# 07 · A locked widget still shows something

**Status:** open · **Effort:** small · **Priority:** medium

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

## Open decision

Whether showing the weight for free undercuts section 8. Recommended: yes,
show it; the weight is already free on the home screen, and a blank card is
what makes people remove the widget instead of unlocking it.

## Tasks

- [ ] Design the locked layout per size in `WeightWidgets.kt`: weight and
      unit at the size the unlocked widget uses, goal on the right, the
      "Unlock for the …" line where the chart or ring would be, in
      `palette.muted`; the 2x1 glance shows weight and the line only.
- [ ] Keep the tap action on the whole widget leading to the paywall route
      (`MainActivity.ROUTE_WIDGETS`).
- [ ] `WidgetCellTest`: the locked layouts fit every declared minimum cell.
- [ ] `WidgetPreviews.kt`: nothing changes in the gallery, which only shows
      the unlocked previews; confirm.
- [ ] E2E: a `widgets-locked` scenario that places widgets unlocked, then
      `resetApp(seed = true)` locked, and photographs the launcher; assert
      "Unlock for the chart" and the weight are on the launcher and no
      status colour pixels are (the `StatusPixels` reader in `TemporalTest`
      is the tool).
- [ ] `e2e/widget_sizing.py`: add a locked profile or a locked flag so the
      layouts are checked across densities and text scales.
- [ ] CHANGELOG; the README's widget section.

## Acceptance

- A locked widget of every size shows today's weight and how to unlock, and
  fits its cell at 1.3x text.
- No chart, ring, bar, percentage or energy figure appears while locked.
