# 05 · What resumes the app while the user is away

**Status:** done (2026-09-10) · **Effort:** investigation first · **Priority:** high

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

## What the investigation found

**The blip did not reproduce.** `fifteen-days-missed temporal-plan` was run in
exactly the ticket's order, with the widgets on the launcher and the app locked so
the banner is on Home, and every `START` of `MainActivity` in the log came `from
uid 10237 (tech.idct.weighttracker.debug)` — the harness's own `foregroundApp`.
Nothing resumed the app. The same is true of two full suite runs before any of
this was touched. So the signature in the report cannot be pinned on anything with
confidence, and this write-up does not pretend otherwise.

What the investigation did find is that the ad code had two defects of exactly the
kind that would produce it, and a third that had nothing to do with it:

1. **The `AdView` was never paused, resumed or destroyed.** Those three calls are
   not optional on that API. An unpaused banner goes on running — its WebView, its
   refresh timer, its binding to the Play services ads process — for as long as the
   view exists, whether or not anybody is looking at it. That is a banner ticking
   over on somebody's battery while the phone is in a pocket, it is a process kept
   warm and busy while the user is away, and it is the best available explanation
   for "BoundBrokerSvc onUnbind com.google.android.gms.ads.service.START" a second
   before an untouched app came to the front. An AdView that is never destroyed
   also outlives its composition, holding a WebView and the receivers it
   registered.
2. **`MobileAds.initialize` ran on the main thread**, inside
   `Application.onCreate`. Google's own guidance is to initialise on a background
   thread because the SDK reads files and reaches the network first. That is the
   same cold-start clock PLAN/06 moved the widgets off, and on the same evidence.
3. **A 468x60 creative was being served into a 320x50 slot** — see below.

## Tasks

- [x] Reproduced, or rather: tried to, and could not. See above. There is no
      `LifecycleMonitor` in the tree any more, so the activity's own transitions
      were read from `ActivityTaskManager` in logcat instead, which also names the
      uid that asked for each start.
- [x] The split runs. Locked with the banner is now the *default* for every seeded
      scenario, so the whole suite is that arm; `fifteen-days-missed` supplies the
      other arm — unlocked, live widgets — immediately before it. Both pass, and
      with the assertion below in place they are a test rather than an observation.
      The remaining two arms were not needed once the first two came back clean.
- [x] The ad SDK: the banner is paused and resumed with the activity and destroyed
      with the composition, and `MobileAds.initialize` moved to IO.
- [x] The locked placeholder: read, and it is already right. The
      `actionStartActivity` is on `BaseWeightWidget`'s root `clickable`, which is
      how every state of every widget behaves, and `LockedState` adds nothing of
      its own. A launcher binding a widget does not fire its click.
- [ ] Ticket 01 is next but one in the queue and is where "a blip cannot leave the
      app on yesterday" belongs. Left to it deliberately rather than done here.
- [x] CLAUDE.md, two entries under "Things that bit once already": the lifecycle
      signature with what is and is not known about it, and the banner size.
- [x] The full suite, locked, which is the default.

## Found while doing it

- **§10 asks for a 320x50 banner and a 468x60 one was being served.** The `AdView`
  was stretched to `MATCH_PARENT` inside the 320x50 box this composable reserves,
  with a comment saying that was what kept it to size. It is the opposite: the SDK
  fits a creative to the view it is given, so a stretched view fetched the larger
  creative, which the box then squeezed back with a black bar above and below and
  the type shrunk to match. `WRAP_CONTENT` — the size `setAdSize` already declared
  — is the whole fix. The test creative names its own size, so a screenshot settles
  it: "This is a 468x60 test ad." before, "This is a 320x50 test ad." after.

## Made and then unmade

The first version of the lifecycle-aware banner kept the `AdView` in a
`remember { mutableStateOf(...) }` and wrote to it from the `AndroidView` factory.
That is a snapshot write from inside the layout pass, and it sent apply-notifications
in the middle of a frame: `password-reset` crashed the process about one run in
three, in `SnapshotStateObserver.sendNotifications` under `ViewRootImpl.doTraversal`,
on a screen with no banner on it at all. The view is kept in a plain holder now —
nothing on screen depends on which `AdView` instance it is, so nothing should
recompose because one was made — and the `DisposableEffect` is keyed on the
lifecycle owner alone rather than re-running every time the view changes.

## Acceptance

- `MainActivity` is never resumed without a user action or a deep link. *Met, and
  now guarded: `E2eTestBase.backgroundApp` asserts the app is not the foreground
  package after its pause, so every scenario that ever leaves the app tests this
  rather than one logcat read doing so once.*
- The full suite passes with the banner present. *Met — and locked-with-banner is
  the default for every seeded scenario, so that is most of the suite.*
