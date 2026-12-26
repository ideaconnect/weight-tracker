# Weight Tracker

An Android weight-tracking app: log your weight, set a goal, and watch the line
come down. Free with a single banner ad; one payment unlocks the home-screen
widgets and removes the ad permanently.

Built to the *Weight Tracker — build specification* (Rev 2026-08-27) and its
clickable prototype. Section numbers in the source comments refer to that
document.

## What it does

- **A chart worth opening the app for.** Five layers in order — gridlines, tolerance
  band, dashed plan line, dotted trend projection, and your actual weights — on
  round-number axes with calendar-aligned dates, opening on as much of the plan as can
  still be read, with today marked in green or amber, drag-to-scrub, pinch-to-zoom about
  the fingers, and a two-finger pan. Weights without a goal are drawn too.
- **One plan at a time**, fixed by a date, by a weekly pace, or open-ended.
- **Health Connect sync** that fills gaps only: your manual entries always win,
  and a deleted day is never re-imported.
- **Six widgets**: 2×2 ring, 4×2 bar, 4×2 chart, 4×4 chart + stats, and a glance in a
  wide (4×1, with a progress bar) and a compact (2×1) width, which also fits the lock
  screen on phones that take widgets there. Without the unlock they keep their shape and
  show what is free anyway — today's weight, the goal, and one line naming what the
  unlock buys — rather than going blank.
- **A daily reminder** carrying real numbers, with inline logging.
- **Offline by default.** Everything works with no account and no network;
  Android cloud backup is switched off. An optional email account adds cloud
  backup of your plan and history — uploads happen automatically while it is
  on, restore only ever by hand, and one tap clears the cloud copy for a fresh
  start.
- **A plan that is out of reach makes way.** After a week more than 0.6 kg behind
  its line it stops, and a suggested one stands where the chart was: the same goal, from
  today's weight, at your own pace.
- **Two endings.** Crossing your target weight earns the trophy screen, once per
  plan. A target date that goes by unmet gets its own screen — the calendar struck
  out, the ground you did cover, and the same goal offered on a schedule that
  starts today.

## Building

Nothing beyond a JDK 17 and the Android SDK is needed; the Gradle wrapper
fetches the rest.

```
./gradlew :app:assembleDebug          # debug APK
./gradlew :app:installDebug           # build and install
./gradlew :app:testDebugUnitTest      # plan maths and unit conversion
./gradlew :app:assembleRelease        # minified, shrunk release APK
```

Point `local.properties` at your SDK if `ANDROID_HOME` is not set:

```
sdk.dir=/path/to/android-sdk
```

| | |
|---|---|
| Language / UI | Kotlin, Jetpack Compose, Material 3 with flat styling |
| Min / target SDK | 26 / 36 |
| Storage | Room, one local database, always the source of truth |
| Health data | Health Connect client, `WeightRecord` read and write |
| Widgets | Glance, six providers |
| Scheduling | WorkManager for the half-hourly sync and the hourly refresh, AlarmManager for the reminder |
| Payments | Play Billing, one non-consumable product |
| Ads | One 320×50 banner, home screen only, after consent (Google UMP) |
| Accounts | Supabase email + password, verified with a 6-digit code, optional |
| Backup | One JSON snapshot per account under row-level security |

## Configuration you have to supply

Three integrations need IDs from your own accounts. The app builds and runs
without them — it just says so plainly rather than failing.

**`app/src/main/res/values/config.xml`**

- `billing_product_id` — the Play Console in-app product ID for the widget
  unlock. Defaults to `widgets_unlock`.
- `supabase_url` / `supabase_publishable_key` — the Supabase project behind
  accounts and backup. The publishable key is made to ship in clients;
  row-level security is what protects the data. Empty values disable accounts,
  and the app says so plainly.

The Supabase project itself is code too: `supabase/` holds the config, the
schema migrations and one edge function (`e2e-admin`, for testing only — see
`docs/production-checklist.md`). Account email is delivered for real through
SMTP configured on the project; the credentials live in `secrets/smtp.env` and
`e2e/config-push.sh` is the only sanctioned way to push config. `e2e/local_server.py`
starts the same project on this machine and proves every auth and backup flow against it,
reading the codes out of the mails it delivers there. Against the hosted project
`e2e/verify_backend.py` reads no inbox: it asks GoTrue to mint the same code the user was
emailed, and addresses every test account to Resend's delivery simulator, so it sends
nothing real.

**`secrets/keystore.properties`** (optional, never committed)

- `storeFile`, `storePassword`, `keyAlias`, `keyPassword` — the release signing
  key. Without it a release build falls back to the debug key and says so; Play
  will not accept that APK.

**`secrets/admob.env`** (optional, never committed)

- `APP_ID`, `AD_ID` — the real AdMob app and banner IDs, used by release builds.
  Debug builds, and a checkout without the file, use Google's public test values.

## Layout

```
domain/      Plan maths, units, models, what a sync may write — no Android dependencies, fully tested
data/db/     Room entities and DAOs: entry, plan, settings, entitlement, tombstone
data/account/ Supabase client, email auth and the backup snapshot service
data/repo/   The only door to stored data
data/health/ Health Connect client and the sync service
data/billing/ Play Billing for the one-time unlock
data/ads/    The single banner, and the question that comes before it
ui/          Compose screens, the chart, and the design tokens of section 12
widget/      The Glance widgets and the bitmap painter for rings and sparklines
work/        The sync and refresh workers, and the reminder alarm
```

## The launcher icon

`assets/icon.png` is the artwork. The launcher wants two 108 dp layers it can
mask to whatever shape the device uses, showing only the centre 72 dp, so the
plate is taken apart into a background (the gradient, bled past the mask) and a
foreground (the figure, cropped by the mask below the hands, as the Play Store
icon is). Regenerate after changing the artwork:

```
python3 assets/make_launcher_icon.py     # needs numpy, scipy, Pillow
```

It rewrites `ic_launcher_background/foreground/monochrome.png` in every
`app/src/main/res/mipmap-*dpi`. Edit the script, not the PNGs. The notification
icon is separate and hand-drawn: `res/drawable/ic_notification.xml`.

## Testing fixtures (debug builds only)

The debug build carries a fixture loader so the screens can be exercised without
typing in two months of weights. It is never compiled into a release build.

```bash
PKG=tech.idct.weighttracker.debug
CMP=$PKG/tech.idct.weighttracker.debug.DebugSeedReceiver

# The worked example from section 5, on day 57 of 152: 82.4 kg 57 days ago → 75.0
# in 95 days. With the clock on 2026-08-27 the dates are the specification's own.
adb shell am broadcast -a tech.idct.weighttracker.debug.SEED -n $CMP

adb shell am broadcast -a tech.idct.weighttracker.debug.SEED -n $CMP --ez behind true
adb shell am broadcast -a tech.idct.weighttracker.debug.SEED -n $CMP --ez unlock true
adb shell am broadcast -a tech.idct.weighttracker.debug.SEED -n $CMP --ez clear true

# A plan whose target date has gone by with the goal not reached
adb shell am broadcast -a tech.idct.weighttracker.debug.SEED -n $CMP --ez missed true

# A plan that has been lost for a week, so it has stopped and a new one is suggested
adb shell am broadcast -a tech.idct.weighttracker.debug.SEED -n $CMP --ez stopped true

# Today's reading arrives from Health Connect rather than by hand — what the
# reminder and the plan-start dialog have to tell apart from the user's own answer
adb shell am broadcast -a tech.idct.weighttracker.debug.SEED -n $CMP --ez synced true

# Grant the widget entitlement and touch nothing else — for a real phone, where
# the sample series would be two months of invented weights and Play Billing has
# no product to sell yet
adb shell am broadcast -a tech.idct.weighttracker.debug.SEED -n $CMP --ez unlockonly true

# Write records into Health Connect, then clear those days locally, so a sync
# has to fill them back in
adb shell am broadcast -a tech.idct.weighttracker.debug.SEED -n $CMP --ez hcwrite true

# Tell every placed widget it has been given a cell of this many dp. This writes
# the widget's options bundle, which is exactly what a launcher that lies about
# its grid does, so it reproduces the HyperOS fault rather than a denser grid.
# The widgets should stay legible and keep filling their real cells; only the
# pictures inside them are scaled by however much the report understates:
adb shell am broadcast -a tech.idct.weighttracker.debug.SEED -n $CMP --ei cellw 250 --ei cellh 110

# To see the widgets at a genuinely different grid, render them at explicit dp
# cells instead. This writes a PNG per widget per cell to the app's external
# files dir, with magenta showing anything the widget failed to cover:
adb shell am instrument -w -e class   tech.idct.weighttracker.e2e.WidgetSizingTest#renderEveryWidgetAtEveryGridDensity   $PKG.test/androidx.test.runner.AndroidJUnitRunner

# That renders one grid on one screen. e2e/widget_sizing.py runs the same test on
# the running emulators at several densities and text sizes, measures how much
# magenta each cell left showing, and writes a contact sheet of the lot to
# e2e/report/widget-sizing/index.html. Densities are the variable worth moving:
# dp become pixels at the display's density, so it decides how large every bitmap
# the widgets draw actually is. It puts each screen back the way it found it.
python3 e2e/widget_sizing.py                # the whole matrix, building first
python3 e2e/widget_sizing.py --skip-build   # reuse what is installed
python3 e2e/widget_sizing.py mdpi-240       # one density

# Seed with the daily reminder switched on. Seeding and clearing wipe the
# settings (section 13), which turns the reminder off, and a reminder that is
# off posts nothing. Today's weight has to come from Health Connect, because no
# reminder comes on a day that has one typed by hand.
adb shell am broadcast -a tech.idct.weighttracker.debug.SEED -n $CMP --ez reminder true --ez synced true
# ...at a chosen time, in minutes past midnight (1260 = 21:00)
adb shell am broadcast -a tech.idct.weighttracker.debug.SEED -n $CMP --ez reminder true --ez synced true --ei minute 1260

# Fire the daily reminder without waiting for the alarm. On Android 13+ the app
# also needs the notification permission:
#   adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb shell am broadcast -a tech.idct.weighttracker.SHOW_REMINDER \
  -n $PKG/tech.idct.weighttracker.work.ReminderReceiver

# The snoozed re-post, an hour early
adb shell am broadcast -a tech.idct.weighttracker.SHOW_SNOOZED_REMINDER \
  -n $PKG/tech.idct.weighttracker.work.ReminderReceiver

# The midnight refresh that moves the widgets on to a new day, without
# waiting for midnight (logcat tag DayChange reports what it did)
adb shell am broadcast -a tech.idct.weighttracker.DAY_CHANGED \
  -n $PKG/tech.idct.weighttracker.work.DayChangeReceiver
```

Almost every number the app shows moves with the calendar rather than with the
data, so the most useful thing to change by hand is the date. `cmd alarm
set-time` takes the same path as a user setting the clock in Settings —
AlarmManager rebatches and fires whatever is now overdue, and the system
broadcasts `TIME_SET`, which the app listens for — and it needs no root, which
the Play emulator images will not give you anyway.

```bash
# Stop the network putting it back, then move to a date (GNU date shown)
adb shell settings put global auto_time 0
adb shell cmd alarm set-time $(( $(date -d "2026-09-10 08:01:00" +%s) * 1000 ))

# ...and afterwards
adb shell cmd alarm set-time $(( $(date +%s) * 1000 ))
adb shell settings put global auto_time 1
```

Seed first and travel afterwards: the fixture anchors itself to whatever the
device calls today, so seeding on 2026-08-27 gives you the section 5 worked
example exactly, and every jump from there is a real day of that plan.

The seeded series runs over the 57 days up to the device's current date, ending on
the specification's sample numbers (79.2 kg today, or 80.3 behind).

## End-to-end tests

A hundred and eighty-nine scenarios drive the real UI on an emulator — accounts (sign-up
with the emailed code, login, password reset and change, email change, deletion), the
backup round trip, Health Connect in both directions, logging today and a day that was
missed, widget placement (in both status colours), deleting all data, the daily reminder
(its screen, clock picker and preview, the permissions Android withholds, the
notification with its inline reply and snooze, and the tap that opens the log sheet),
the chart's ranges and gestures read back from its own axis, the two chart-carrying
widgets, every widget and every main screen read out the way a screen reader reads them,
the weigh-in a plan has to start from, and the plan verdicts including both endings —
the trophy and the missed deadline — and a plan that stops and resumes, plus the paths
people hit by accident: a wrong password, a wrong code, a resend, and signing up with an
address that already has an account. The account's server is a stand-in on the phone,
which can also refuse, lose an answer or hold it back; `local_server.py` runs the
scenarios that ask for no such thing against Supabase itself. The unlock is bought from a
stand-in for Google Play, because no emulator can pay: turned back, paid, pending for days,
refunded, and with Play failing at every step. Every scenario has a stand-in for Google's
consent service too, because the real one puts a form over Home when the machine is in
Europe; `ads-google-form` shows the real form, and `ads-no-message` what Google says
while the app has none. Each scenario captures
screenshots as it goes, and every account it creates is deleted afterwards even if it
fails.

Seventeen of them are temporal: they move the emulator's clock across the life of the
plan and then only watch. `temporal-plan` walks day 57 to day 92 without logging
anything: the same 79.2 kg goes from 0.4 kg ahead to 0.9 kg behind, the plan stops on
day 86, and a weigh-in on day 92 picks it up again; `temporal-widgets` proves the
launcher's widgets turn amber on their own; `temporal-reminder` waits four mornings for
the alarm to post a reminder nobody asked it to; `temporal-pin`, `temporal-deadline`,
`temporal-chart`, `temporal-reached`, `temporal-already-logged`,
`temporal-quick-return`, `temporal-late-reminder`, `temporal-time-zone`,
`temporal-midnight-open` and `temporal-editor` each pin one rule of the calendar — the
day a plan is pinned to, the morning the deadline turns over, the frame that stays put
while the marker on today moves, a goal that stays reached however long the clock runs,
a reminder that stays away on a day already answered and asks again the next, a day that
turned while the app was away for two seconds, an evening reminder that comes after
midnight and only once, a phone that lands in another time zone, an app left open over
midnight with the log sheet up, and a plan editor left open over it. The two
`fifteen-days` scenarios and the two `seven-days` ones are the closest thing here to
watching somebody use the app: a morning at a time, the clock moved on by one each time,
the reminder read, the weight typed in on the keypad, and the chart, the launcher
widgets and the Plan screen photographed as the line comes down — one plan of each
length reaches its goal, the other runs out of time. The clock is restored by the test
and again by the runner, so a crash mid-travel cannot leave the emulator living in the
future.

```
python3 e2e/run.py                   # build, install, run everything
python3 e2e/run.py --skip-build      # reuse the installed APKs
python3 e2e/run.py backup restore    # a subset
python3 e2e/screens.py               # every screen, on three sizes of screen, to 2.0x text
python3 e2e/widget_sizing.py         # every widget at every cell and density
python3 e2e/widget_previews.py       # paint the pictures of the launcher's widget list again
python3 e2e/chart_matrix.py          # 43 histories, near and far, on one sheet
python3 e2e/contrast_search.py       # the nearest readable colour to a failing one
python3 e2e/coverage.py              # what the unit tests and the scenarios reach together
python3 e2e/outside.py               # the app ended by Android, a restart, the release build
python3 e2e/local_server.py          # accounts and backup against Supabase, started here
```

`screens.py` and `widget_sizing.py` answer the two questions a single run cannot: what
the reader's screen and text setting do to a layout, and what a launcher's grid does to
a widget. Both put the device back the way they found it, and both write their sheets
beside the report. `chart_matrix.py` answers a third: whether the chart can be read for
every history somebody might have, one weight or three years of them, 2 kg or 60 kg from
the goal or without one. It draws them without touching the app's data.

`outside.py` covers what a scenario cannot, because a scenario lives in the app's process
and ends with it. Its tests are in the module `outside/` and see the app as a reader does.
Android ends the app in the background and what was open comes back; the emulator is
restarted and the alarms are armed again; and the shrunk release build goes through its
first day, installed beside the debug one and removed afterwards. It asks for the phone's
own restart, so name an emulator that nothing else is using.

`local_server.py` starts Supabase on this machine from `supabase/`, its migrations, mails
and limits included, and removes it afterwards. `verify_backend.py` then checks every
answer the app relies on, with the codes read out of the delivered mails, and `run.py`
walks sign-up, password, address, backup and deletion in the app against it. It takes
Docker, `npx` and about 1 GB of memory, five minutes, and no secrets.

Needs a running emulator — with more than one up, all three runners share the work out
between them, and a physical phone is only used when `ANDROID_SERIAL` names it. An
Android 13 emulator beside a newer one also covers the phone without Health Connect:
`run.py` sends each scenario to an emulator that fits it and says which ones it skipped.
`run.py --real-server` by itself means the hosted project. That needs `secrets/`
populated (see `e2e/supa.py`) so the runner can hand the admin secret to the tests at run
time — it is never baked into an APK. The report with screenshots lands at `e2e/report/report.html`; the committed one is
from the latest full run.

## Website

`website/` is the product site, published by `.github/workflows/pages.yml` to
https://idct.tech/weight-tracker/ as a GitHub Pages project site under the org's
apex domain (Settings → Pages → Source: GitHub Actions, custom domain left
blank). It is a Jekyll site: `_layouts/default.html` is the one layout, the
landing page is `index.html`, and the privacy policy, terms, account-deletion
page and contact form each live in their own folder. Screenshots under
`assets/img/shots/` were taken on the emulator from the debug fixture; the icon
set and the Play Store assets in `assets/store/` are derived from
`assets/icon.png`, as is the launcher icon (see above).

```
cd website && bundle install && bundle exec jekyll serve   # http://127.0.0.1:4000/weight-tracker/
```

The workflow builds on pull requests too and fails on anything that would be a
silent problem live: a missing legal page, a canonical or sitemap mismatch, a
dead in-page anchor, an undeclared third-party host, a cleartext URL, or an
em-dash (house style for the site is plain English without them).

## Before a public release

`docs/production-checklist.md` lists what is configured for development convenience and
has to change first — the testing-only edge function, a signing key, and Play's
account-deletion and privacy requirements.

## Still open

The five questions in section 14 of the specification are unresolved and the
code takes no position on them beyond what is documented in `CHANGELOG.md`.
