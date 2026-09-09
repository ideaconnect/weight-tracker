# 05 · What resumes the app while the user is away

**Status:** open · **Effort:** investigation first · **Priority:** high

## What was seen

Once the E2E harness stopped leaking the widget entitlement between scenarios
(2026-09-08, `resetApp` now calls `repo.setUnlocked(unlock)`), every seeded
scenario runs with the widgets locked, which means the AdMob test banner is on
Home and any widgets left on the launcher show "Widgets locked". Under those
conditions `temporal-plan` fails every time and `temporal-pin`,
`temporal-deadline` and `temporal-chart` failed once each in a full run.

The instrumentation's lifecycle monitor showed the sequence in the failing
run: Home pressed at 09:00:07, `MainActivity` STOPPED at 09:00:07.4,
RESTARTED and RESUMED at 09:00:11.4 with nobody touching the device, PAUSED
and STOPPED again at 09:00:14.0, the clock moved at 09:00:14.4, and the
harness's own return at 09:00:15. The log around the blip shows the ads
service unbinding ("BoundBrokerSvc onUnbind
com.google.android.gms.ads.service.START") a second before the resume, and the
process being frozen and thawed by the cached-app freezer.

Whatever resumes the app is either the ad SDK or the launcher re-binding the
locked widgets, and both are worth knowing about on real phones: an app that
comes to the front on its own is a bug, and one that resumes briefly resets
the five-second grace that ticket 01 describes.

## Where it lives

- `app/src/main/kotlin/tech/idct/weighttracker/data/ads/AdBanner.kt`: the
  banner composable and the SDK initialisation.
- `app/src/main/kotlin/tech/idct/weighttracker/widget/WeightWidgets.kt`
  line 284 area: the "Widgets locked · Tap to unlock" placeholder and its
  click action.
- `app/src/androidTest/kotlin/tech/idct/weighttracker/e2e/E2eTestBase.kt`:
  `backgroundApp` (Home plus a pause), `foregroundApp`, `resetApp`.
- `e2e/run.py`: scenario order; the failing ones run after the fortnight
  arcs, which leave two chart widgets on the launcher.

## Tasks

- [ ] Reproduce: `python e2e/run.py --skip-build fifteen-days-missed
      temporal-plan` (the fortnight leaves widgets on the launcher; the plan
      scenario then runs locked). Confirm the RESTARTED/RESUMED blip in
      `adb logcat` under `LifecycleMonitor` during `backgroundApp`.
- [ ] Split the suspects: run `temporal-plan` with `resetApp(seed = true,
      unlock = true)` (banner gone, widgets live); then locked but with
      `AdBanner` returning early (widgets locked, no banner); then with the
      launcher cleared first (`pm clear com.google.android.apps.nexuslauncher`).
- [ ] If the ad SDK is the cause: check whether `MobileAds.initialize` or
      the banner's `AdView` starts an activity or requests focus on load;
      load the banner lazily after first frame and only while the activity is
      resumed; consider `AdView.pause()` in `onPause`.
- [ ] If the locked placeholder is the cause: check the Glance
      `actionStartActivity` on the placeholder is bound to a click and not to
      the root; make the placeholder inert except on tap.
- [ ] Either way, land ticket 01 so a blip cannot leave the app on yesterday.
- [ ] Add the split runs' outcome to CLAUDE.md under "Things that bit once
      already", with the lifecycle signature so it is recognised next time.
- [ ] Run the full suite locked, which is now the default, and confirm 48/48.

## Acceptance

- `MainActivity` is never resumed without a user action or a deep link.
- The full suite passes with the banner present.
