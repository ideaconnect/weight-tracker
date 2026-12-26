# Changelog

## 1.0 — unreleased

First build, to the *Weight Tracker — build specification* (Rev 2026-08-27).

### Assumptions this build makes

These are choices, not neutral defaults. Section 4 of the specification asks for
the first one to be recorded here; the rest are noted for the same reason.

- **Several Health Connect records on the same day: the earliest one wins.** The
  assumption is a morning weigh-in, before breakfast, which is the reading most
  people intend to track. A scale that syncs an evening reading too will have it
  discarded. Section 14 lists confirming this against real scale behaviour as
  still open.
- **A new plan pins its start to today, at the weight you are today** — which is
  why starting one asks for that weight if the day does not already have one. The
  plan line therefore begins the day you set the goal. Editing an existing plan
  never moves the start.
- **Backdated entries written to Health Connect are stamped 08:00 local**, for
  the same morning-weigh-in reason. Today's entry is stamped with the actual
  time.
- **Writing manual entries back to Health Connect defaults on** whenever the
  write permission has been granted, which section 14 lists as still open.
- **Background sync is in the free tier**, not behind the widget unlock, which
  section 14 also lists as still open.
- **A trend projection more than ten years out is hidden** rather than shown, on
  top of the specification's rule that the trend must run in the right direction
  and have at least two entries behind it.

### Since then

- Google sign-in is gone. Accounts are email + password on Supabase, verified
  with a 6-digit emailed code, with password reset, password change, email
  change and self-serve account deletion.
- Cloud backup exists behind the account: automatic uploads of entries, plan
  and deleted-day tombstones while the switch is on; restore and
  clear-the-cloud-copy only ever by hand. "Delete all data" signs out first so
  the wipe can never auto-upload an empty snapshot over a good backup.
- Reaching the target weight shows the trophy screen — the one moment the app
  congratulates, once per plan.
- Sixteen end-to-end scenarios drive the real UI against the real backend —
  the whole account lifecycle, the backup round trip, Health Connect both
  ways, widget placement, and the plan verdicts — with a screenshot report
  committed under e2e/report/. The suite found and fixed a real bug: a
  successful email change left the user stranded on the code panel.
- The widget gallery no longer offers a mock home screen. Section 7's
  placement preview drew a fake launcher — wallpaper, blank icons, a drop
  zone — so a widget could be seen in place without leaving the app; the
  real home screen is one tap away and shows the real thing. Adding a
  widget from inside the app still works, from the tile's own dialog, and
  now comes back to the gallery instead of to the mock.

### Fixed on a Xiaomi 15 Ultra

Five faults reported from a real phone on a five-column, nine-row home screen.

- **The widgets stop believing the launcher about their own size.** HyperOS
  writes a widget's declared minimum into its options and never revises it, so
  a 4x2 occupying 274x137 dp went on calling itself 250x110 for as long as it
  was placed. The old fit read that figure in both directions, which is the
  single cause of all three symptoms at once: faint small type, a chart using
  half its tile, and a margin above and below the 4x2. The design is now never
  drawn smaller than itself whatever it is told — every widget fits the cell its
  provider declares as a minimum, so a report can never be a reason to shrink —
  and the parts with give, the chart and the ring and the progress bar, fill the
  cell with Glance weights instead of arithmetic over a figure that may be a
  fiction. The progress bar was measured against the reported width too, so a
  finished plan drew a bar that stopped short of the end. `SizeMode.Responsive`
  was tried and reverted: letting the host choose between declared rungs does
  defeat the bad report, but the rung it picks is never the cell, so every
  bitmap ends up stretched to the difference on every device. Instead the rows
  around each chart are given the heights they were counted as, so the picture
  is drawn at exactly the box it is put in, and what scaling is left over is
  uniform rather than a stretch.
- **Both charts always draw both axes, and the lowest weight sits on the X
  axis.** Gridlines and labels without a corner to hang on are a set of
  free-floating rules; §6 puts the weights in a left gutter and the dates
  underneath, and now there is an axis under each of them, on the home screen and
  in every widget that carries a chart. And the plot's floor is now the lowest
  weight it actually draws — the goal, on a loss plan — so the plan line ends on
  the axis and the goal's own figure is the bottom label, instead of both
  hovering over a strip of empty plot. The floor used to carry 0.8 kg of padding
  under it, and the tolerance band reaches half a kilogram lower still; the
  padding is gone and the band is clipped at the floor rather than allowed to
  push it down. `ChartScale.axis` hands back that floor together with the ticks,
  because the two cannot be chosen apart: pick the ticks first and the lowest
  floats above the axis, pick the floor first and it is not a round weight.
- **The widget's chart is the home screen's chart.** Side by side the two were
  plainly different drawings, and most of it was one line: the widget set its
  figures in `Typeface.MONOSPACE`, whatever the platform happens to call
  monospace, while the app sets them in the bundled Roboto Mono. They now share
  the face, the hairline gridlines in the fainter grid grey rather than the
  outline colour, every stroke weight and dash, the 9% band, and the vertical
  hairline on today that tells the drawn half of the plan from the rest. Axis
  figures also stop scaling with the cell — the app sets them at a flat 9.5 sp
  however big the chart is, and type that tracked the box made a widget's scales
  three times the weight of the same scales in the app. Holding them still also
  buys back the room to carry as many figures: the number of weights and dates is
  now read off the plot, the way the app reads it, so a 4x4 that had three of each
  now carries five.
- **Both lines are dated where they reach the goal.** With the goal on the axis,
  the plan meets it on the target date and the trend on the date the weights are
  actually heading for, and each of those crossings now carries its date on the
  axis, in its own line's colour. The projection also gets a dot there; the plan's
  crossing already had the hollow goal ring. The two are a fortnight apart on the
  sample plan and their labels are wider than that, so the second drops to a row
  of its own — but only where the plot can spare the height, which a 4x2 on a
  dense grid cannot. There the projection keeps the row, because a dot on the axis
  with no date beside it explains nothing, while the goal ring explains itself.
- **The widget charts show the whole plan, and read like the home screen's.**
  Same layers in the same order — gridlines, tolerance band, plan line, trend
  projection, the weights and a point per weigh-in — from the day the plan
  started to its target date, with the goal marked where the plan reaches it
  and calendar-aligned dates on a real axis.
- **The trend projection is blue.** Section 6 spends amber on one thing only,
  so the projection could not borrow it; drawn in a second grey it was
  indistinguishable from the dashed plan line it exists to be compared with.
  Chart and widgets both, legend included.
- **Account email carried a link to localhost and no code.** The project was
  still on GoTrue's stock templates, which print `{{ .ConfirmationURL }}` and
  nothing else, built out of a `site_url` that was still the CLI's
  `http://127.0.0.1:3000` placeholder — while the app waited on the code panel
  for six digits that were never sent. Sign-up, password reset and email change
  now have templates of their own that print the code, and
  `e2e/verify_backend.py` checks the mail as well as the flow: minting a code
  was proved, posting one was not.
- **The Home tab is reachable again.** The bar reaches both edges of the
  screen, and on gesture navigation the outer strip of each edge belongs to the
  system's back swipe, so a tap on the leftmost tab was swallowed and came back
  as a back gesture. The bar now claims its own area with
  `systemGestureExclusion`. Separately, the tabs were saving and restoring a
  back stack each, so the Settings tab reopened the Widgets screen that had
  last been on top of it.

### Fixed after a blind-spot review (issues #14–#34)

- **Backup can no longer be clobbered.** An upload that would replace a row this
  device did not write raises a conflict and asks which copy to keep, so signing
  in on a new phone and flipping the switch can no longer overwrite the old
  phone's history with an empty one. Restore runs in a single transaction, off
  the screen's own coroutine scope, and refuses a payload it cannot fully read
  rather than silently restoring part of it.
- **A session that dies on its own is noticed.** Settings used to keep saying
  "backup on" indefinitely after a revoked token stopped every upload.
- **Signing up with an address that already has an account says so**, instead of
  promising a code the server was never going to send.
- **Changing the password signs other devices out.**
- Verification panels survive process death; auth errors are the app's own words
  rather than raw server text; the code field accepts a paste and every field is
  labelled for TalkBack.
- The reminder notification no longer outlives the setting that posted it, and
  can no longer write into a wiped database.
- Gain plans read forwards in History and on the Plan screen.
- The trophy no longer replays after restoring a finished plan.
- The debug fixture is anchored to the plan line rather than to fixed dates, so
  it cannot drift into the wrong status as the calendar moves.
- The backup payload actually carries its version number. Serialization omits a
  field equal to its default, so the compatibility guard had nothing to read.
- The E2E suite grew to 23 scenarios — the error paths, deleting all data, both
  lock-screen widgets, the backup conflict and the once-only trophy — and cleans
  up every account it creates even when a scenario fails.

### Real account email

- **Account email is delivered for real.** Verification, password reset and
  email change all send through SMTP configured on the project. The capture hook
  that stood in for it is gone — disabled, deleted, and its `auth_mail` table
  dropped, so live codes are no longer stored anywhere.
- The E2E suite stopped needing an inbox: it asks GoTrue to mint the same code,
  which sends nothing, and addresses every test account to the mail provider's
  delivery simulator so a run generates no real mail and no bounces.
- `supabase/config.toml` no longer carries SMTP credentials. It held a
  placeholder host, which meant any `config push` silently replaced the
  project's working SMTP settings with a dead one; the values now come from
  `secrets/smtp.env` and `e2e/config-push.sh` refuses to push without them.

### The daily reminder, reviewed

Thirty-eight findings from an adversarial review of section 9, of which these
changed behaviour:

- **`USE_EXACT_ALARM` is gone.** Google Play allows it only to alarm-clock,
  timer and calendar apps; a weight tracker declaring it is refused. The app
  keeps `SCHEDULE_EXACT_ALARM`, which Android 14+ denies by default: the
  reminder then arrives within the hour after the chosen time, the Reminder
  screen says so and offers the "Alarms & reminders" toggle, and the alarm is
  re-armed exact the moment the grant arrives.
- **Snooze works.** It shared the daily alarm's PendingIntent, so any process
  start — a widget refresh, the sync job, opening the app — replaced a pending
  snooze with tomorrow's alarm. It has its own now.
- **The daily chain is armed before the broadcast finishes**, and before the
  notification is posted. It used to be launched fire-and-forget after
  `PendingResult.finish()`, from a scope whose first exception would have killed
  the process from the background — with no alarm for tomorrow.
- **A missed reminder is delivered late rather than dropped.** An inexact alarm
  still pending at 08:20, or one the phone slept through, was moved to tomorrow
  by the next process start. Within two hours of its time it now fires at once —
  across midnight too, so a 23:30 reminder missed by an hour still arrives.
- **One `MainActivity`.** A notification tap while the app was in the background
  stacked a second instance — a second view model, billing client and session —
  on top of the first; `onNewIntent` was dead code. The activity is `singleTop`
  and the intent says so. The route is also no longer replayed on every
  recreation, so the log sheet a reminder opened does not come back after a
  dark-mode flip or a return from Recents.
- **"On" means on.** With notifications blocked in system settings the switch
  stayed on for good while every morning's alarm woke the process to post
  nothing. The Reminder screen and the Settings row now say "blocked" and open
  the settings page.
- **The body is true today.** "Yesterday you were …" was said of an entry days
  old; "0.0 kg ahead" was printed before the schedule had begun; an entry
  already logged today was ignored. The wording comes from `Format.reminderBody`
  now, shared with the preview and pinned by unit tests, and once today is
  logged the inline field is dropped so it cannot replace the day by accident.
- **The inline reply is honest both ways.** A refused number says so and keeps
  the field; a saved one is confirmed in place ("Logged 80.1 kg"), which is also
  what stops the shade's sending spinner. The parser accepts a comma, an Arabic
  separator and any digit script, and refuses anything else instead of
  repairing it ("7٫9" used to become 79).
- **An inline log is a full log**: it is written back to Health Connect like the
  sheet's, and uploaded to the backup by a one-off job rather than at the next
  app open.
- Logging in the app dismisses a reminder still in the shade; changing the unit
  or the quick-log switch rebuilds it; the background sync rebuilds it with the
  merged numbers; the reminder syncs Health Connect, briefly, before it posts.
- Also: the switch component has switch semantics for TalkBack and tests; the
  big time no longer mirrors under RTL locales and its quick options wrap at
  large font sizes; `updateSettings` is transactional; the theme mirror follows
  Delete-all-data; the boot receiver no longer re-enqueues the sync job against
  the setting.
- Three E2E scenarios cover the screen, the notification with its inline reply
  and snooze, and the deep link; three unit-test files pin the body wording,
  the parser and the scheduling decision.

### The tracking algorithm and the charts, reviewed

- **Widgets move on to the new day.** Every derived number hangs off today's
  date — the plan asks for less each morning — yet nothing refreshed a widget at
  midnight, so a placed widget kept "0.4 kg ahead" in green for as long as the
  app stayed closed. An inexact, non-waking alarm a minute past local midnight
  now redraws them and any reminder still in the shade; a clock or time-zone
  change does the same. In the app, "today" is its own flow that re-emits after
  midnight, so a screen left open overnight no longer keeps yesterday's target.
- **"At current pace" is the pace since the plan began.** The trend was fitted
  through the whole history, so a year of pre-plan gain either hid the
  projection or diluted two months of loss into a finish date years away. The
  §5 worked example measures the plan period, and so does the code now.
- A Health Connect record for the plan's start day re-pins the start weight the
  way a manual entry on that day does.
- **Every Health Connect sync reads a full year** (further back still when the
  plan is older). After the first sync the window used to be a fortnight, so
  a record that arrived late or was corrected in another app more than two
  weeks back never landed; and the first sync with a plan in place started at
  the plan rather than importing the history a scale already held.
- **The chart has a real scale.** Weight gridlines sit on round numbers in the
  display unit (74, 76, 78 … or 170, 175, 180 lb) and the dates underneath fall
  on calendar boundaries — days, Mondays, month starts — chosen to fit the
  width; the old labels were whatever value a quarter of the range happened to
  be. Labels before the plan's start are real dates rather than the start date
  repeated.
- **Pinch zooms about the fingers, and two fingers pan.** Zoom was anchored to
  today and there was no way to reach earlier data once zoomed in. The window
  is bounded by the plan and the history, the range chips reset it, and the
  hint says so. The data layers are clipped to the plot, which they used to
  overrun into the gutter when zoomed; readings get their own dots once the
  window is narrow enough to tell them apart; the scrubber snaps only to
  readings in view; the plan line continues flat at the target past the target
  date, as the maths treats it. The chart describes its visible date range for
  accessibility, and the E2E scenario reads the gestures back from it.
- **Widget sparklines share the chart's scale**, with the same round weights and
  calendar dates, and the in-app previews are painted by the widget painter
  itself rather than by a Compose copy of it that had drifted.

### Widgets fit the cell they are given

- **A denser home-screen grid no longer shrinks a widget's contents into the
  corner of it.** The fit was one-way: it grew a design into a cell larger than
  the prototype's, but its scale was floored at the design size and read height
  alone, so a cell *smaller* than the design got the design drawn at full size
  and the launcher clipped whatever hung over. On a five-column, nine-row grid
  that is most of them. The 4x2 chart lost the date axis under its plot, the
  2x2's ring lost its top and bottom, and at the very sizes the two lock-screen
  widgets declare in `res/xml` as their own minimum the type was cut through the
  middle. The fit is now symmetric and two-dimensional, with nothing floored at
  the design size: above the design size it damps exactly as before, and below
  it type tracks the cell one for one down to a 9 sp legibility floor, at which
  point §12 drops a line rather than print one too small to read.
- **The inset follows the cell.** A constant 14 dp all round is right for a cell
  of the prototype's size and takes a third of a nine-row grid's 4x1 before
  anything is drawn. Both insets still saturate at 14 dp, so a cell of the size
  the screenshots were taken at is untouched.
- **Every remainder is a remainder.** `coerceAtLeast(72f)` on a chart height is
  a floor *above* the space left, so it did not make room, it pushed the axis
  off the bottom. The 4x2 and the 4x4 now drop the energy line to find the room
  and then take what is left; the 2x2's ring and both lock-screen rings are
  sized against what their labels leave rather than against a constant.
- **Type budgets count the reader's text size.** A column measured in bare sp
  against a dp box overruns by exactly the system font scale, which is the same
  clipping arriving by a different door. `Cell.lineH` now counts it, and the ring
  captions that are sized to fit a dp box ask for it in sp rather than declaring
  a dp quantity as sp. At the default setting every number is what it was.
- **Rows count the reader's text size too.** `Cell.lineH` fixed that for columns;
  the same bug was still standing in every decision about whether a row of labels
  fits. Those were em counts written as dp — `c.width >= c.text(190f)` on the 4x2,
  `subSp * 13f + weightSp * 2.8f` on the 4x1 — and type is asked for in sp, which
  the host multiplies by the font scale before laying it out, so at 1.3x a row
  overran its budget by exactly that factor. The 4x2's header ran "79.2 kg", the
  energy figure and the percentage together into one word, and the 2x1's
  "43% of plan" was ellipsised on the strips that had the most room for it.
  `WidgetPainter.textWidthDp` measures the face Glance lays out, at the size it
  will really be, and the three budgets now ask it instead of estimating. The 4x2's
  old test was degenerate as well as blind: where the width is what limits the
  scale, `c.text(190f)` inverts back to exactly `c.width`, so it answered yes at
  the one size with nothing to spare.
- **The 2x1's type is sized by its width, not its height.** It is the only widget
  where the two disagree: the caption sits in whatever the ring leaves it, and a
  taller strip grows the type without growing that column. Whether the caption
  survived came down to how the density happened to round it — the same 110x40 dp
  cell fitted "43% of plan" at 480 dpi and cut it at 420.
- Verified by rendering all six widgets at four cell sizes each, at the default
  text size and at 1.3x: `WidgetSizingTest` composes each widget at an explicit
  dp cell and writes a PNG, which is the whole of what a grid change does to a
  composition without needing a launcher that offers the grid. Every cell the
  repo's screenshots were taken at renders byte-identically to before the fix.
  `WidgetCellTest` pins the arithmetic under it, and `SeedData.resizeWidgets`
  (`--ei cellw --ei cellh`) drives the real `APPWIDGET_UPDATE_OPTIONS` path on a
  device.
- `e2e/widget_sizing.py` runs that test across a matrix instead of once: every
  connected device, at several densities and text sizes, 144 cells in a few
  minutes, with the magenta each cell left showing measured rather than eyeballed
  and the lot written to a contact sheet. Density is the variable worth moving —
  dp become pixels at the display's density, so it decides how large every bitmap
  the widgets draw actually is, and the pixel budget only bites at 3.5x. Both row
  bugs above were found by it and by nothing else: each appeared at some densities
  and text sizes and not others, on cells that had been rendered and looked at
  many times at one.

### Time itself is now under test

Every scenario used to see a single day, so it could only ever check the
arithmetic once — and almost nothing this app says is a function of the data
alone. Three scenarios now move the emulator's own clock (`cmd alarm set-time`,
which needs no root) and then only watch: no extra fixtures, no day-change
broadcast, no reminder posted by hand. The fixture is pinned to the section 5
worked example rather than to "today", so the plan really does start on
2026-07-01 at 82.4 kg and aim at 75.0 kg by 2026-11-30.

- **`temporal-plan`** walks day 57, 64, 71 and 92 without logging anything. The
  same 79.2 kg reads 0.4 kg ahead, 0.1 ahead, 0.3 behind and 1.3 behind; "lost
  so far" and "left to go" stay frozen while the rate the plan asks for climbs
  from 0.04 to 0.07 kg a day and the projected finish slides from 2026-11-10 to
  2026-12-15, past the deadline. The clock moves while the app is in the
  background, so it also proves the day is re-read on resume. A weigh-in on the
  last day puts it back on the good side.
- **`temporal-widgets`** places the ring and the bar on day 57 and then only
  moves the clock. Both turn amber for day 71 by themselves, with the launcher's
  own pixels and the widget's own words read back — the bar's figure rises from
  370 to 440 kcal a day, because there are fourteen fewer days left to do the
  same 4.2 kg in.
- **`temporal-reminder`** runs the alarm chain for four days without posting
  anything itself. Each morning's reminder arrives on its own after 08:00 and
  carries that day's arithmetic: "0.4 kg ahead ... yesterday you were 79.2 kg",
  then "0.3 kg ahead ... last logged on 2026-08-27" once the weigh-in is older
  than yesterday, then "0.3 kg behind" eleven days later off the same fixture.

Two defects came out of writing them:

- **A widget that outlived midnight kept yesterday's day.** Redrawing was not
  enough: Glance recomposes a running session rather than calling
  `provideGlance` again, and the widget's data is a combine over four Room
  flows, none of which emits merely because it is tomorrow. So the midnight
  refresh recomposed the same snapshot, date and all, and only a phone whose app
  process had died overnight — the common case, which is why this survived —
  came back right. `DayChange` now publishes the day as a `StateFlow` and the
  widgets combine over it.
- **The log sheet's keypad could be typed wrong by a test.** Keys were found by
  the digit on them, and with a "7" already on the display the merged node
  covering the whole sheet carried the text "7" and a click action too — so
  typing "77.0" clicked the middle of the sheet and produced "75.0". The keys
  carry test tags now. Only repeated digits were affected, which no scenario had
  typed before.

### The launcher wears the real icon

- **The app icon is now the artwork, not a stand-in.** `assets/icon.png` — the
  figure on a mesh gradient that the Play Store icon and the website already use
  — was drawn for an iOS-style plate: one flat picture, 768 px square, with its
  own rounded corners baked in and the figure running nearly edge to edge. Used
  whole as an adaptive icon it would have been rounded twice, and the launcher's
  mask, which shows only the centre 72 dp of the 108 dp canvas, would have taken
  the head and the hands. So the plate is taken apart and rebuilt to that
  geometry: the gradient becomes the background layer, bled past the mask on
  every side, and the figure becomes the foreground, sized so the mask crops it
  below the hands and through the hips — where the store icon is already cropped.
  The two now show the same picture. `assets/make_launcher_icon.py` does the
  work and is the thing to edit; the PNGs under `res/mipmap-*dpi` are its output.
- **The chart motif stays on the notification.** The bars and trend lines in the
  source sit at the plate's edge, which is exactly what the mask eats, and
  unmixed off the gradient they carry an alpha of about 0.03 — invisible at
  48 dp, and at the mask edge only clipped fragments of themselves. Boosting
  them read as dirt rather than as a chart, so the foreground carries the figure
  alone. `ic_notification` is unchanged and still carries the chart.
- **Themed icons get a real monochrome layer.** It used to be the old green
  chart glyph doing double duty as foreground and monochrome both; it is now the
  figure's silhouette, so an Android 13 themed icon is recognisably the same
  mark. The pinholes that a colour icon hides — white on white — had to be
  closed for it, since a tint turns each one into a speck.
- Cutting the figure off the gradient it was painted on is what the script
  mostly does. The white body alone leaves a hole at the neck, because the
  shadow under the chin is a blue-grey the "is this white?" test rejects; a test
  loose enough to keep it also swallows the drop shadow around the figure, which
  is the same colour. So the loose test counts only inside a morphological
  closing of the tight one: the neck fills, the outside does not, and the
  windows between arm and torso stay open onto the background.

### The chart opens on the road ahead, and sync keeps up with the scale

Five things asked for after living with the app on a phone.

- **The plan now lands on the X axis whatever the goal is.** The plot's floor was
  the round weight at or below the lowest weight drawn, which is the goal itself
  on a loss plan — so a goal of 74.5 kg put the floor at 74.0 and left the plan
  line and the hollow goal ring hanging half a kilogram above the axis, while the
  projection's landing dot, which is drawn *on* the axis by construction, sat
  correctly on it. Two marks of the same finish, on two different lines. The floor
  is now the lowest weight itself and is a label in its own right, with round
  weights carrying the grid above it; where the goal is already round — 75.0 with
  a whole-kilogram step — the axis is exactly what it always was. A round label
  close enough to the bottom one to read as a smudge is dropped rather than
  printed. What lands on that floor is a point — the goal ring, the dot on the
  lowest reading — and points are drawn under a clip of their own that reaches a
  little past the axis, in both charts: a clip stopping at the axis drew them as
  half moons. The band and the lines keep the clip that stops there, which is what
  keeps them out of the strip the dates live in.
- **The chart opens on what is left of the plan.** The Plan chip used to open on
  the whole span, so two months of weighed-in history squeezed the part the reader
  is actually asking about — where the plan line, the band and the projection
  converge — into the right-hand third. It now opens with today at the left edge
  and the target date at the right — or at the last weigh-in, when that is older
  than today, because a window anchored on today alone opens with nothing of the
  reader's own in it as soon as they miss a few days: no line, no latest dot, and a
  projection rising out of a point off the left edge. Nothing is thrown away: the
  bounds still reach back to the plan's first day, so a pan or a pinch-out walks
  into July, and the 7d, 30d and 90d chips are unchanged. The tighter window also buys the scale back
  — a plot that ran 75 to 83 to hold the history now runs 75 to 81.
- **The widget's three figures are centred.** Left, Per day and Finish sat against
  the left edge of tiles wider than they were, and against the top of tiles taller
  than they were, so a row of three figures under a centred chart read as three
  paragraphs. They are centred both ways now, in the widget and in the gallery
  preview that mirrors it.
- **Background sync runs every half hour, not once a day.** A weight a scale wrote
  at seven in the morning that a widget picks up tomorrow has, to the person
  looking at the widget, not synced at all: they weigh themselves, glance at the
  home screen, see yesterday's figure, and open the app — which is the one thing
  background sync exists to make unnecessary. Half an hour is close to the floor
  WorkManager allows for periodic work, and the work itself is a few hundred rows
  read over IPC and a merge that usually writes nothing. `DailySyncWorker` is
  `HealthSyncWorker`, and it cancels the old job by its old name so no install
  keeps both.
- **Whether a phone can read in the background is now asked, not assumed.** The
  gate was `SDK_INT >= 35`, and the screen told everyone below it that their phone
  could not do this. Background reads ship in the Health Connect module, not in the
  platform: the version map in the Jetpack SDK puts the feature at API 34 with U
  extension 13, which an Android 14 phone gets from a module update. It now asks
  `HealthConnectFeatures.getFeatureStatus`, which is what Google's own guidance
  says to do, and the copy points at Health Connect's version rather than at
  Android's.
- **Three faults the review of all this turned up.** The ring's caption gate,
  `captionPaint.textSize >= 7f`, compared a pixel size against a number shaped like
  dp, so it really asked "is the ring 68.6 px across": 23 dp on a three-times
  screen, where it kept a caption two dp tall, and 46 dp on a one-and-a-half-times
  one, where it dropped a legible one — a fault that hides on whichever screen you
  happen to look at. The chart's calendar dates were pinned to the second row under
  the axis, which is right below the two landings and wrong when neither landing is
  in view, as on every 7d, 30d and 90d window: they hung a line low with an empty
  row above them. And a row that has no room left below the axis — a reader's 2x
  text leaves none — is no longer offered, because a Canvas does not clip and the
  figures were painting over the chips. Widgets reached from an intent now arrives
  the way the bottom bar arrives, not stacked on whatever screen the app was last
  left on; the row in Settings still pushes, because that is a drill-down and back
  from it belongs on Settings.
- **An hourly heartbeat behind everything the app derives.** Ahead or behind, the
  projected finish, the percentage and the status colour are `PlanMath` read
  against today's date, not rows in the database, so no data trigger fires when
  they change. `DayChange` arms one alarm for a minute past midnight to carry that
  over, and that alarm was the whole of it: miss one — doze, a force-stop, a vendor
  battery policy — and a widget shows yesterday's verdict until somebody opens the
  app. `PlanRefreshWorker` redraws every hour and re-arms the midnight alarm as it
  goes, so the chain repairs itself. It needs no grant of any kind, so unlike
  background sync it runs for everybody.

- **A synced weight is no longer reported as the user's own weigh-in.** The daily
  reminder syncs Health Connect before it posts (section 4 rule 6), and any entry
  for today then made it say "Already logged today" and retire its inline Log
  field. But what sync fills a gap with is whatever Health Connect holds — a scale
  reading from this morning, or another app writing out a profile weight it has
  been carrying for weeks — and reporting that as something the user did is the app
  claiming an act that never happened. Today's entry is now named by where it came
  from: "Already logged today: 79.2 kg" for the user's own, "Health Connect has
  79.2 kg for today" for a synced one, which keeps the field so the real number can
  go in over it. The same rule decides what the in-app preview shows.
- **A plan cannot be started until today has a weight.** Section 3 pins startDate
  and startKg when the plan is created, so the whole plan line — and every number
  measured against it — hangs off what the user weighs that day; starting from a
  reading taken last week draws the line through a number that is no longer true
  and can put day one behind schedule before anything has happened. Saving a new
  goal now asks. Where Health Connect has today covered the figure is offered for
  confirmation rather than taken, with the option to enter another, for the same
  reason the reminder no longer claims it; where nothing is logged the dialog holds
  a stepper and, when Health Connect is connected, a way to fetch this morning's
  reading. What the user confirms becomes today's entry as well as the plan's
  origin, so the two cannot disagree.
- **The chart is framed on the plan, and today is a mark that moves.** It opened on
  the road ahead — today at the left edge, the finish at the right — which put the
  question "am I going to make it" across the whole plot and made the chart look
  stuck: nothing about the drawing changed from one morning to the next except
  which day the window was pinned to, so a reader who did not weigh in saw the same
  picture twice and concluded it had not moved. The window is now the plan itself,
  its first day to its target date, and today is a dashed vertical line in the
  status colour — green on or ahead of plan, amber behind (section 6) — named on the
  X axis under its own marker. The widget sparklines already drew the whole plan and
  now carry the same coloured line, because the two charts are meant to be one
  drawing. The day ranges are unchanged, and the bounds still reach back past the
  plan's first day, so history from before it is a pan away rather than gone.
- **A plan has two endings, not one.** Crossing the target earned the trophy;
  running out of days earned nothing but a line of small print on the Plan screen.
  A target date that goes by unmet now gets its own screen, once per plan, drawn as
  the trophy's counterpart: a struck-out calendar in amber, what the plan asked and
  where it got to, the ground actually covered — usually most of it — and the same
  goal offered on a schedule that starts today. Section 12 says the app never
  congratulates or scolds, so nothing there calls it a failure. Dismissing it leaves
  the same offer as a card on Home and on the Plan screen, because "Target date has
  passed" with nothing to do about it is not a state to leave somebody in.
- **Both endings now lead to a new plan rather than an edit of the finished one.**
  "Set a new goal" on the trophy screen reopened the plan editor, which keeps a
  plan's pinned origin — so the next plan's line began at a weight two months old
  and was already behind on its first day. Both endings go through a restart that
  carries the goal forward and begins today, at today's weight, through the same
  gate as any other plan start.
- **A weigh-in dated after today is no longer read as today's weight.** Entries
  are stamped with the device's own date, so rows can end up in the future without
  anybody doing anything odd: a phone that boots with a wrong future date before
  NTP corrects it, or a backup restored onto a phone whose clock is behind the one
  that wrote it. `PlanMath.stats` took the last row in the table regardless of its
  date, so one of those became the current weight — and every number measured
  against it — for the rest of the plan's life. Walking the worked example a day at
  a time is what showed it: on day one the app reported "3.15 kg ahead" off a
  weigh-in eight weeks away, and went on reporting it until the calendar caught up.
  The rows are kept and still drawn; they are simply not today. The chart and the
  widget sparklines stop framing at today for the same reason, so a single row
  stamped 2036 can no longer stretch a chart over ten years and draw the plan as a
  dot.
- **A daily deficit nobody could act on is now said in words.** `neededPerDay` is
  a catch-up rate — what is left over the days left — so a plan somebody has fallen
  behind on asks for a little more every morning, and in the last stretch the
  energy figure runs away from anything a person could do. Fifteen days of
  simulated use put "−2800 kcal / day" on a home-screen widget with three days to
  go, off an ordinary 2 kg plan. Past 2000 kcal the app prints "Most likely
  impossible" in amber instead, on the home screen, on the widgets and in the
  gallery, from one rule in `PlanStats.kcalOutOfReach`. The daily *weight* figure
  is untouched and still printed beside it, so the sentence never stands without a
  number to explain it.
- **A toast no longer lands on top of an ending.** Logging the weight that earns
  the trophy put "Logged 79.8 kg · widgets updated" straight across "Set a new
  goal" for the two and a half seconds it lasted. A takeover owns the screen, and
  the trophy is already printing the number.
- **The chart says where today is.** Its accessibility description gave the window
  and nothing else, so a reader who cannot see the marker was told which stretch of
  the plan was on screen but not where in it they were standing.
- **Every database migration is now replayed in a test**, against a database the
  older schema really wrote, with rows in it that are read back afterwards. Room
  validates the resulting schema on its own; what it cannot check is whether the
  data survived, and this database holds a diet's whole history.
- **Save closes the sheet at once.** Logging a weight wrote to Health Connect and
  redrew every widget before the keypad came down, so a tap on Save left the
  number standing for as long as those took, which reads as a tap that had not
  landed. The sheet now closes on the save itself; the "widgets updated" toast
  still waits for the widgets. Editing and deleting an entry and starting a plan
  follow the same order.
- **A date is printed once under the chart.** When the trend landed on the target
  date — the fifteenth morning of a plan that worked out — both charts printed
  "07-15" twice under one goal ring, grey over blue, and a calendar tick falling
  on a landing did the same. The trend's label is the one kept, on the widgets as
  on the home screen.
- **The fifteen-day scenarios photograph the deadline morning** of the plan that
  runs out of time, and wait for the keypad to be gone before photographing any
  morning; two of the fourteen were taken with it still up.
- **The E2E harness no longer pins a widget twice.** The launcher's confirmation
  takes a moment to appear, and the gallery's own "Add to home screen" button
  matched the poll first; a duplicate ring then sat on the launcher through
  `temporal-widgets` and, in one run, kept the colour it was pinned with. The
  helper now taps only buttons the system drew.
- **The reminder scenario waits out the arrival storm.** A clock jump past an
  armed alarm fires it on arrival, and the overdue midnight refresh fires with it
  and rebuilds the showing card once the widgets are redrawn; the harness cleared
  the shade once and then found the rebuild in the window that must stay empty.
  It now clears the shade until it stays clear before asserting that nothing
  arrives before 08:00. That was the scenario's second way to fail, beside the
  emulator's alarm stall.
- **On the line is "on plan".** Within the 0.05 kg that decides "behind", on
  either side of the plan line, the margin printed as 0.0 and the word around it
  was still a verdict: "You're 0.0 kg behind plan." in the morning reminder, "0.0
  kg behind" in green under Today's target, "+0.0 vs plan" in the chips. Ten of a
  well-run fortnight's fourteen mornings read that way. `PlanStats.onPlan` now
  prints "You're on plan.", "On plan" and "0.0 vs plan" instead, on the home
  screen, the widgets and the reminder alike.
- **A finished plan's note matches its ending.** The Plan screen's closing note
  told a missed plan to "edit the plan to set a new one", the very path the
  new-plan card above it exists to replace, since editing keeps the stale origin;
  and it compared a reached plan to a pace it had already beaten, or told it its
  date had passed. It now says the goal was reached and invites a new one, or that
  a new plan keeps the goal and starts from today. "0.00 kg / day needed" on a
  reached plan reads "Goal reached".
- **The Plan screen follows the plan's ending too.** Its "Edit" led a finished
  plan into the plain editor, the path both ending screens avoid because editing
  keeps the pinned origin; on a reached or missed plan it now reads "New plan"
  and starts one from today. A reached plan's "Needed per day" and "per week"
  read "—" rather than "0.00 kg" beside Home's "Goal reached". And when the
  catch-up rate has run out of reach, the note says so before comparing paces,
  because the Plan screen prints that rate as a weight, 4.20 kg a week on the
  deadline morning of a one-kilo plan, with no energy figure to carry the
  home screen's "Most likely impossible".
- **The chart says what its colour says.** Its accessibility description gave the
  window and today and stopped there, so a reader using a screen reader was told
  which stretch of the plan was on screen and nothing at all about how the plan
  was going — which is the one thing the colour is for. It now ends with the
  verdict in words, "0.4 kg ahead of plan", "on plan", or the ending it has
  reached, from `Format.planVerdict`, which reads the same fields as the card
  under it.
- **The widgets are read aloud as words, not symbols.** A launcher reads type out
  as it is written, and the headers are written tight: "−0.4 / 7d" was a minus
  sign, a slash and a letter; "43%" was a percentage of nothing; and the chip's
  "−0.4 vs plan" means 0.4 kg *ahead*, a sign belonging to the weight rather than
  to the verdict. Each now carries the fact beside it in words. Two pictures were
  worse than terse: the 2x2 ring's percentage is painted into its bitmap and
  appears nowhere else, and both sparklines are the only place their window and
  status exist, yet all three were marked decorative and said nothing at all.
- **Nothing is cut off at the reader's largest text size.** Home's "Plan asks 0.34
  / week" ended at "Plan asks 0.34…", which is the half of the line that says
  nothing, and the chart's gesture hint ended at "pinch to". Both wrap now.
- **The palette's two changed colours are derived rather than guessed.**
  `e2e/contrast_search.py` looks for the colour closest to the designer's own that
  clears WCAG AA on every surface it is written on, minimising CIEDE2000 with the
  hue and chroma held. The shipped green and amber are within 0.8 of that optimum,
  which is below the difference an eye can see, and they carry more contrast
  headroom — so they stand, and the reasoning is now on the record instead of
  "darkened until it passed".
- **The app is checked at the reader's text size, not only at the designer's.**
  `e2e/text_scale.py` photographs every screen at 1.0x, 1.3x, 1.5x and 2.0x and
  lays them out side by side, which is what the widgets have had for a while. At
  2.0x three pairs of text drew over each other rather than wrapping: the Plan
  screen's Start / Now / Target header ran its three columns and their dates
  together, Home's daily rate collided with its projected finish, and the log
  sheet's title collided with its timestamp. All three wrap now, and the ordinary
  size is unchanged to the pixel.
- **Google's Accessibility Test Framework runs over every screen.** Attached to
  the Compose rule, from the root of the tree, on every tap of a walk through the
  app — an androidTest-only dependency that never reaches the shipped APK. It
  finds nothing, with one check suppressed: it asks for Material's 48 dp touch
  targets where §12 of the specification asks for 44, which is what the app is
  built to and what WCAG 2.1's enhanced criterion asks for.
- **The light theme's green and amber are dark enough to read.** §6 spends them on
  the status and §12 spends the green again on every primary control, so they are
  the palette's most-read colours, and in the light theme they were the only ones
  under WCAG AA: green at 3.4:1 against the cards it sits on, amber at 3.9:1, and
  white on the green button at 3.6:1. Both are darkened by about a fifth, keeping
  the hue, which fixes the button along with the text. `ContrastTest` now holds the
  whole palette, both themes, to 4.5:1, and pins the widgets' copy of it against
  the app's so the two cannot drift.
- **Controls are the size the design says they are.** §12 asks for 44 dp and the
  height was honoured while the width was left to the label: the chart's "7d" chip
  was 33 dp across, the Plan screen's "Edit" 29 dp. History rows were 42 dp tall,
  the Settings segments 41, the steppers 40. Worse, a text field's box is 52 dp
  tall and only the 18 dp line inside it answered a tap, so most of what looks like
  the input was inert.
- **Every control says what it is.** The switches carried a role and a state and no
  name, so a reader heard "switch, on" with no subject. The steppers were a plus
  and a minus glyph. The sheet and dialog scrims are real controls — tapping them
  closes — and said nothing, while the sheet itself held a second, invisible
  "control" that existed only to swallow taps and is now a gesture rather than a
  button. The widget gallery reads its size labels as words, and its previews are
  announced as the pictures they are rather than read out figure by figure.
- **The app is read out as words too.** The widgets were done first and the app's
  own screens were written the same way, tight, with figures placed rather than
  labelled. A history row was announced as "09-08, 79.2, minus 0.2, Manual" — a
  date with no year, a weight with no unit, a delta as a symbol and a source word
  with nothing to attach to — and it is now one sentence. The log sheet's
  backspace key was a control that announced nothing at all, which is the failure
  of this kind that stops somebody rather than merely puzzling them. Home's chip,
  energy line, weekly change, percentage, daily rate and weekly pace, the chart's
  legend and gesture hint, the log sheet's timestamp and the Settings footer all
  carry the fact beside them in words.
- **A test that reads the app out.** `ScreenSpeechTest` walks the merged semantics
  tree an accessibility service walks, over Home, History, Plan, Settings and the
  log sheet, on the same rule the widgets follow: nothing written as symbols may
  be read as symbols, every control must say what it is, and a history row must be
  a sentence. It found the Settings footer on its first run.
- **A test that reads the widgets out.** `WidgetSpeechTest` composes each widget
  to the RemoteViews a launcher is handed, inflates them, and walks the view tree
  an accessibility service would walk: nothing written as symbols may be left to
  be read as symbols, the three pictures that carry figures of their own must say
  them, and the status colour must be spoken on every widget, on track and behind.
  It found the 2x2's own energy line unguarded on its first run.
- **The E2E runner survives its own copy.** It decoded `adb` output with the
  console's codepage, so the moment a test's failure message quoted a true minus
  sign the runner died with the result already in hand. It reads UTF-8 now.
- **The goal label keeps out of the lines' way.** Up and left of the ring is
  the corridor both the plan line and the trend arrive through, and the "81.0
  goal" label drawn there had the dashes running through its digits on every
  morning of a week. It now sits to the right of the ring, where the plan window
  keeps a few days of room, falls back to the left only at a window's edge, and
  carries a halo in the card's own colour so that even there the lines go behind
  it rather than through it. On the launcher the target's date under the ring had its last digit behind the
  ring; the dates now start below the ring's lower half.
- **Home's percentage and pace date wear the status colour.** Section 6 lists
  both among what turns amber; the widgets and the Plan screen coloured theirs
  and the home card was the one surface that never did.
- **Smaller copy.** The start-plan toast prints the weight with its unit like
  every other weight on the screen, and the Plan screen's note names the home
  chart when it speaks of the dashed and dotted lines, since the Plan screen has
  no chart of its own.
- **The harness owns the widget entitlement.** Section 13 keeps it through
  Delete-all-data, so one scenario's unlock leaked into every scenario after it
  and a Settings photograph said "Widgets unlocked" off a seed that asked for
  nothing of the kind; `resetApp` now sets it explicitly.
- **Seven-day arcs join the fifteen-day ones**, 82.0 kg to 81.0 kg in a week,
  one reached on the seventh morning and one 0.6 kg short the morning after.
  Three of the succeeding week's mornings land within the threshold of the
  line, which is where "On plan" replaces a word on 0.0 kg.
- **The fifteen-day scenarios read more of the morning.** The reminder is on
  through the fortnight and its card is checked every morning, word for word,
  with the shade photographed on days 1, 3, 5, 10 and the last; the 4x4 widget
  sits under the 4x2 on the launcher; and the Plan screen is photographed on days
  5 and 10 and at both endings.
- **The launcher and the app name the trend's landing on the same mornings.**
  The widget sparkline cannot be panned, so it stretched its window to whatever
  day the projection lands on; the home chart framed the plan and let the dotted
  line run off its right edge. On the failing fortnight the 4x2 printed 07-21 as
  the finish on a morning the app printed no date at all. Both now ask
  `ChartScale.framedEnd`: a chart reaches past the plan to the landing while that
  is within three weeks of the plan's end and no further past it than the plan is
  long, so the plan always keeps at least half the picture. A projection beyond
  that is the plan card's warning rather than a date to read off an axis, and the
  trend runs off the edge — on both. It also caps the widget, which had no cap at
  all: a three-week plan projecting six months out drew the plan as a stub in the
  left of the cell.

- **One name for the projected finish.** `PlanStats.projectedFinish` is one
  field and had three names on the way to a reader: Home said "On pace:
  2026-11-23", the Plan screen "At current pace", and the 4x4 widget's tile
  "Finish". Every surface prints `Format.ON_PACE` now. "On pace" and not the
  longer "At this pace" because the widget has to be able to say it: its tile is
  a third of the cell with `maxLines = 1`, and a label the widget cannot fit is
  one the widget keeps a private word for, which is the fault itself. The chart
  is unchanged: its blue landing carries the date and its legend names the line
  that reaches it, which is "Trend" in §13 and in `PlanMath` too.

- **Widgets are painted off the broadcast path, and off the main thread.**
  Placing two widgets on a starved emulator made the system kill the app —
  "Reason: Process ProcessRecord failed to complete startup" — because the
  broadcast had to start the process and then compose and paint inside its
  window. Measuring it first found a second fault nobody had looked for: every
  call from the view model ran on the **main thread**, since
  `viewModelScope.launch` is `Dispatchers.Main`, at 1270 ms for the first paint
  in a process. `WidgetUpdater.updateAll` now does its work on
  `Dispatchers.Default`, and the reminder's receiver, the midnight alarm and
  `Application.onCreate` ask for a repaint through `WidgetRefreshWorker` instead
  of painting inline. `DayChange` still sets the new day before it enqueues, so
  the midnight fix is untouched. A repaint whose inputs have not changed is
  skipped for up to ten seconds, which was about half of them. The worst paint in
  a run fell from 1270 ms to 531 ms and the widget-sizing profiles run about 40%
  faster. The unique work is `APPEND_OR_REPLACE`: `KEEP` drops a request made
  while a paint is *running*, and a paint in flight has already read its data, so
  moving the clock at the wrong moment left the launcher on yesterday's colour.

- **A touch target is measured as built, not as currently visible.**
  `ScreenSpeechTest` read `boundsInRoot`, which Compose clips to the screen, so
  the row straddling a scrolling list's edge measured a fraction of its height
  and §12's 44 dp rule passed or failed on scroll offset. It reads the node's own
  laid-out size now, which also measures controls scrolled out of view instead of
  skipping them.

- **The ad banner follows the activity, and is the size section 10 asks for.**
  The `AdView` was never paused, resumed or destroyed, so it kept its WebView and
  its refresh timer running while the app was in the background and outlived the
  composition that made it. `MobileAds.initialize` also ran on the main thread
  inside `Application.onCreate`, against Google's own guidance. Both are fixed,
  and `backgroundApp` now asserts in every scenario that the app has not come
  back to the foreground by itself — which is the thing PLAN/05 saw once and
  which never reproduced afterwards.
- **A banner does not hold its view in snapshot state.** The first attempt at the
  above kept the `AdView` in a `mutableStateOf` written from the `AndroidView`
  factory, which is a snapshot write from inside the layout pass; it crashed the
  process about one run in three, in `SnapshotStateObserver.sendNotifications`
  under `ViewRootImpl.doTraversal`, on screens with no banner on them.
- **A 468x60 ad was being served into a 320x50 slot.** The AdView was stretched
  to `MATCH_PARENT` inside the box, and the SDK fits a creative to the view it is
  given, so it fetched the larger one and the layout squeezed it back with a
  black bar above and below. The view is `WRAP_CONTENT` now — the size
  `setAdSize` declares — and the test creative confirms it: "This is a 320x50
  test ad."

- **A plan is graded while it can still be changed.** A one-kilo week asks for
  about 1200 kcal a day from its first morning, and the app used to accept it
  without comment and speak up only on day five, once the *catch-up* rate had run
  past what it will put a number on. The plan's own rate — `planRatePerDay` times
  8400 — says the same thing on the morning it is drawn and never moves, so the
  editor prints it under the controls that decide it: nothing beyond the figure
  for a steady pace, a plain amber sentence above `PlanMath.STEEP_KCAL` (1000),
  and a refusal above `MAX_ACTIONABLE_KCAL` carrying the soonest date that would
  work. Refused again in the view model, which grades the plan as it would really
  be written — a new plan is pinned to the weight confirmed after the editor has
  gone, and an edit keeps the original origin, so neither is the draft the editor
  saw.

- **A reached plan becomes a plan to hold.** Home used to keep the finished one
  unchanged for ever — "0.0 kg to go · 100%", "Goal reached", and a projected
  finish of the day it happened — and the reminder went on congratulating.
  Reaching a goal is now read off the history rather than off today's weight, so
  a heavy morning cannot un-reach it (logging 75.4 the day after touching 75.0
  used to turn "You did it" into "Time is up" over 400 grams). What follows is a
  level: the card says "Holding 75.0 kg" with the margin above or below it, amber
  when over at the same threshold the plan line uses, the projection is gone, and
  after a fortnight — counted from the first crossing — a card offers a new goal
  rather than leaving a finished plan on screen with nothing to do about it.

- **A moment away is long enough to cross midnight.** The view model kept its
  own date flow and assumed a resume would restart it; `ui` is shared with
  `WhileSubscribed(5_000)`, so a return inside five seconds never re-subscribes
  and the screen kept yesterday — which is switching apps for a moment across
  midnight, or a phone correcting its clock while the app sits in the recents.
  The app and the widgets now read one `DayChange.today`, kept honest by the
  midnight alarm, the hourly worker, `BootReceiver`, every resume, and a tick for
  a screen left open. `temporal-quick-return` backgrounds the app for two seconds,
  moves the clock a fortnight and checks the card, the chip and the chart's
  marker; it fails without the change.

- **History is audited, and deleting a day says what it costs.** The screen where
  entries are edited and deleted had never been photographed, and it holds
  section 4's tombstone rule. Deleting was one tap on a bin icon — irreversible,
  with a toast saying "Entry removed" and nothing about the day being held empty
  against Health Connect from then on. It asks first now, names the weight and
  the date, says both halves of what happens, and "Keep it" puts the edit sheet
  back instead of closing everything (one overlay slot, so the dialog had
  replaced it). Three scenarios: `history-edit`, `history-delete-tombstone` —
  which walks the whole rule, delete, sync, still empty, log by hand, back as
  manual — and `reminder-after-delete`, where a card already in the shade stops
  saying "Already logged today" and gets its inline field back.

- **`backgroundApp` waits for the app to have actually left** before timing its
  pause. `pressHome()` is a request, not an event, so on a loaded machine the
  check that the app has not resumed by itself could fire on a two-second pause
  while the launcher was still arriving.

- **A locked widget still shows something.** Without the unlock every placed
  widget became a blank card reading "Widgets locked · Tap to unlock" — a 4×4 of
  nothing, which is what somebody whose purchase lapses or who restores a backup
  onto a new phone was left with. They keep their shape now: today's weight,
  which is free on the home screen anyway, the goal beside it where there is
  room, and one line naming what the unlock buys. Nothing section 8 sells appears
  — no chart, ring, bar, percentage or energy figure — and no status colour,
  which `widgets-locked` reads off the launcher's own pixels. `widget_sizing.py`
  renders both states now, 48 cells a profile instead of 24, so the locked
  layouts are measured at every density and text scale like the paid ones.

- **The morning card states the target instead of a verdict.** Section 9's
  reminder arrives before the scale and compared yesterday's weight with today's
  target, which is always one day's step lower — so a seven-day plan at 0.14 kg a
  day read "You're 0.1 kg behind plan." on all seven mornings, including those
  after a day that ended exactly on the line, and the fortnight on five of
  fourteen. Section 12 says the app never scolds. It now reads "Today's target is
  81.7 kg. Yesterday you were 81.8 kg." and leaves the arithmetic to the reader.
  The verdict returns the moment there is something to judge: a reading from
  today, or one older than yesterday, where the drift is the news.

### A plan has one state, and the chart always makes sense

- **A lost plan stops, and the next one is offered where the chart was.** After seven
  days in a row more than 0.6 kg behind the line, Home, the Plan screen and every widget
  stop drawing a plan nobody is following and show a suggested one: the same goal, from
  today's weight, at the pace really kept (never under 0.25 kg a week, never steeper than
  before). One tap starts it. A weight back inside the band picks the old plan up again.

- **The chart can be read however far away the goal is.** From 30 kg out the whole
  plan squeezed a week of readings into a smear and the band into two pixels. A chart
  now opens on the whole plan up to 12 kg, and on the last 90 or 30 days beyond that,
  with the goal named at its edge; "Plan" still shows everything. The widgets follow
  the same rule from the same code, and the dotted trend no longer runs out under the axis
  for somebody ahead of the plan.

- **The chart keeps its room on a small widget and at large text.** The smallest 4x2
  had two lines of figures over a plot 18 dp tall. They share one line there now and
  the plot is 33 dp. In the app the weights beside the chart were cut off
  at the largest text setting, the target date was missing under it and the hint lost
  its last word; the margins grow with the text now, and so do the widget gallery's
  previews, which lost their last line.

- **The goal's label keeps off the lines.** It covered the last readings in the week
  before the goal. And on a plan to gain weight the projected finish is marked at the
  goal, where the dotted line ends, instead of down on the axis.

- **Figures no longer contradict the plan.** A plan that is over projects no finish. An
  edit that would end a plan on the spot starts a new one today instead, and says so. A
  second weigh-in on the first morning cannot turn a plan to lose into a plan to gain, and
  a new plan that today's weight turns round says so before it starts.
  The weight at the top of Home is never one dated in the future, nothing gained or lost
  reads "0.0" rather than "−0.0", and "Most likely impossible" is amber on every widget.
  A new plan after a missed one opens on a date worked out from what is left, and how short
  the old one ended no longer changes with what is weighed afterwards.

- **Pounds are kept as they are typed.** Every weight was rounded to 0.1 kg, so more than
  half of those typed in pounds came back changed and the 0.1 steppers did nothing. The
  figure on screen is the figure stored now, in either unit. A goal set in one unit is met
  at the figure the other one shows for it. The start dialog's buttons
  say the step they take ("+1.0", not "+2.2"), paces are round figures in pounds, the
  chart names its band in the unit in use, and the keypad stops at the one decimal kept.

- **Sync ends, and ends with the same answer every time.** On Android 13 and older it
  read the first page of Health Connect for ever. A synced day takes the earliest reading
  however late it arrives, and a reading corrected at its source is corrected here. A
  weight typed while a sync is running is safe from it. Readings no scale of an adult
  gives (under 20 kg) are left out.

- **One record a day in Health Connect.** Logging twice or correcting a day replaces the
  app's own record there instead of adding another, and a correction from History is
  written too. Records written before this stay as they are.

- **A phone without Health Connect is not asked about it.** The step after the welcome,
  the card and the line on Home and the rows in Settings are gone there.

- **Back goes where it came from.** After a plan is saved, back is Home and no longer the
  editor. Back on "Delete this day?" keeps the edit sheet. Background sync has a back arrow
  in Settings, where the only way out besides allowing it was to switch it off. Refusing
  Health Connect in the welcome stays on that step instead of asking about background sync.
  A back arrow tapped twice leaves one screen and not two.

- **A change of theme or font size loses nothing.** It used to send the welcome back to its
  first step, empty the keypad and the plan editor, and close a sheet open on any screen
  but Home. And a sheet left open when Android ended the app no longer hands its weight to
  the next day edited.

- **A goal met before the plan began no longer finishes it.** Anybody who had
  ever weighed the target — last winter, before putting it back on — was shown
  the trophy and a full bar on the first morning of the new plan. Only readings
  since the plan's start count now.

- **The pace no longer hangs on two mornings.** It was the slope from the first
  reading to the last, so an ordinary half kilo of water on either one moved the
  projected finish by weeks. It is a line fitted through the last six weeks now.
  Simulated on the section 5 plan with half a kilo of daily noise, the finish on
  day 57 moves 4 days from one morning to the next instead of 27, and a stall
  shows while it is happening. The first week of a plan projects nothing: the date
  it gave was water.

- **"Last 7 days" compares two weeks, not two mornings.** This week's average
  against the week before. Somebody losing steadily at the section 5 pace was told
  the week had gone the wrong way on 29 mornings in a hundred; now on 7.

- **"Logged 79.2 kg" stays what it says.** The confirmation after logging from the
  reminder turned back into a card asking to be snoozed at the next hourly refresh,
  and after midnight into the new day's prompt. It stays now until it is swiped away
  or the next morning's reminder takes its place, and goes if the entry is deleted.

- **A bad moment no longer needs a restart.** With Google Play out of reach the paywall's
  button was disabled until the app was started again; it says "Try again" now, and the
  app asks again by itself on every return. Once paid for, the paywall closes. A busy
  account server no longer signs anybody out. And a backup that stopped because another
  device holds a newer copy says so on the Settings row, not only on the Account screen;
  one whose answer got lost on the way is no longer taken for another device's.

- **Deleting everything stays deleted.** A server or Health Connect still answering at that
  moment could sign the account back in, let the emptied phone replace the backup, or fill
  the phone again.

- **"Review permissions" opens Health Connect.** It asked for the permissions already
  granted, which shows nothing. With the connection off, the Background sync row says so.

- **The ad SDK starts with the first banner.** It started with the app, for everybody,
  including those who had paid for it to be gone.

- **A payment that takes its time is not an unlock yet.** Paying by cash at a shop could
  unlock the widgets before Google Play had the money. The paywall says it is under way.

- **A refund takes the unlock back.** The terms said so and the app never did it. Once
  Google Play has gone a week without listing the purchase, the widgets lock, the banner
  returns and the paywall says why. Play being out of reach still takes nothing away.

- **Nobody sees an ad before they were asked.** In Europe the app shows Google's consent
  form on Home before the first banner, never over a sheet or an ending, and "Ad privacy
  choices" in Settings changes the answer. Once Google Play has confirmed the unlock, nobody
  is asked and Google's consent service is not contacted.

### Every function reviewed (issues #72–#212)

- **A plan to gain read the other way round.** It said "over" to somebody under the goal
  and put a minus in front of a gain. Signs and words now follow the weight, on every
  screen, widget and in the reminder; the colour says which is good.

- **Somebody exactly on plan was behind every morning.** Yesterday's weight was held
  against today's line, which had moved down overnight. Until today has a weight, it is
  held against its own day's line.

- **The projected finish stands still while nobody logs.** It moved a day later for
  every day without a weigh-in. It now counts from the last weight, and once that day
  has gone by the app asks for a new one.

- **"Last 7 days" is "vs last week".** That is what it always compared. It is no longer
  scaled up in the first days, and its colour is the same on Home and on the widget:
  green for a good week, also on a plan that is behind.

- **An old weight says when it is from.** Home adds "last logged 2026-08-27" to the
  greeting. A plan that stopped because nobody weighed in asks for today's weight before
  it offers a new plan.

- **What is left, where there is no target for today.** Without a deadline, and once the
  date has passed, Home called the final goal "Today's target". It now says "To the
  goal" and how much that is.

- **The Plan screen compares your pace with the one still needed.** It said "almost
  exactly what the plan needs" above a finish date that missed the plan. Where there is
  no finish date it says why.

- **"Most likely impossible" is not said over the last 0.6 kg.** So little can come and
  go overnight, so there is no energy line at all then.

- **A goal is called held only while it is.** More than 0.6 kg over it, or without a
  weight for a week, the card says how long ago it was reached. Somebody well under it
  is told so in the reminder too.

- **A finish that was taken back can still be celebrated.** A slip of the finger or
  somebody else on the scale used up the trophy. Once that day is corrected, the real
  finish gets its own.

- **Smaller figures.** The trophy counts the days until the goal was met, 100% is kept
  for a goal that was reached, a rate too small for a day is given by the week, and the
  day in the greeting is in English on every phone.

- **An evening reminder comes once.** One that Android delivered after midnight came
  back every few seconds until half past one. A reminder moved to later on the same day
  could also be skipped that evening.

- **No reminder on a day that has its weight.** Once today's weight is typed in, neither
  the daily card nor a snoozed one comes. A weight from Health Connect is not an answer,
  so that card still comes. A snooze now survives a restart of the phone.

- **A closed reminder shows both of its numbers.** Android shows a silent notification
  as one line, and the second number was cut off. The line is now "Target 79.6 kg,
  79.2 kg yesterday", with both numbers where a narrow phone does not cut them, and the
  sentences are in the opened card.

- **"175 lb" is 175 lb.** A reply to the reminder that named the other unit was saved in
  the app's own, so 175 lb became 175 kg. The unit typed is the unit used.

- **Allowing notifications in Android's settings switches the reminder on.** After a
  refusal that is the only way to allow them, and the switch was still off on the way
  back.

- **The preview is the next reminder that will really come.** Somebody who had logged
  today was shown a card without the field to type in. The clock picker also stays open,
  with the time turned to, when the phone changes to dark mode.

- **The reminder's switch keeps its width at large text.** On a narrow phone the words
  beside it could push it off the screen. A screen reader now says that the time can be
  changed and that notifications are blocked, and the two links on that screen are as
  tall as every other control.

- **A deleted backup stays deleted.** The switch stayed on, so the next return to the
  app put everything back. Clearing the backed-up data now switches the backup off and
  says so.

- **Signing out is for this phone only.** It ended the session on every other phone too
  and stopped its backup. A new password still signs the others out.

- **The phone knows its own backup.** After signing out and in again it was offered as
  another device's, and taking it lost what had been logged since. Where the two copies
  really differ, the question now gives the date and the number of weights of both, and
  calls neither of them the newer one.

- **Nothing is sent when nothing changed.** Every return to the app fetched and sent the
  whole history. It now asks for a few bytes and uploads only a change, of the plan or
  the unit as well.

- **Weights that arrive with the app closed are backed up.** A weight from a background
  sync waited until somebody opened the app.

- **Settings says when the last backup was.** After a week without a good one it names
  that day in place of "backup on". A new account is asked once whether to back up.

- **A restore brings the unit back.** Somebody who weighs in pounds saw kilograms on the
  new phone. A backup made before this version changes nothing about the unit.

- **Account steps no longer fail without a word.** Signing up twice kept the first
  password, a reset could end with the old one, and a code was promised that had not
  been sent. A failed deletion shows its reason, and back on a question closes the
  question and not the screen.

- **"Delete all data" says what stays.** With an account it did not mention the copy on
  the server. It now says that the copy stays and where to clear it.

- **An export replaces the file it is saved over.** A shorter history could leave the
  last rows of the old file at its end, in another unit. A file that could not be opened
  was called saved.

- **Codes are harder to guess, and the next backend accepts backups.** A code is good
  for 15 minutes, with 30 tries in five minutes. The limits for the tests were what
  production would have got. A new migration grants the rights a new Supabase project no
  longer gives by itself, and refuses a backup of 2 MB or more.

- **The app says how the sync really stands.** With the Health Connect permission taken
  back, Home and Settings went on claiming a sync that no longer happened. They say now
  which permission is missing and lead to the page that asks for it.

- **A refused permission is no longer a dead end.** Android stops asking after two
  refusals, and the button then did nothing. The page says what is missing and opens
  Health Connect, and allowing it there carries on where the reader was. A refusal
  switches nothing off.

- **The Background sync row tells its reasons apart.** Off, off because Health Connect
  is off, not allowed, and not possible on this phone each have their own words. Without
  a connection the row leads to the connection first.

- **A new install starts in the unit of its phone's region.** It was kilograms for
  everybody. Phones set to the United States start in pounds; the United Kingdom gets
  kilograms, because the app has no stone.

- **The welcome says what is written, not only what is read.** Weights typed by hand go
  to Health Connect if that is allowed, and the pages say so now, as the privacy policy
  does.

- **A deleted day is deleted from Health Connect too.** The weight this app had written
  there stayed behind. Only the app's own record goes; what a scale or another app wrote
  stays. "Delete all data" leaves Health Connect alone and says so.

- **"Sync now" mentions a changed weight.** It counted only new entries, so a corrected
  reading arrived without a word. A day that shows the same figure as before is not
  counted. The background job runs only while it is allowed to read, and ends itself
  otherwise.

- **A phone without Health Connect never hears of it.** The edit sheet, the delete
  dialogs and the empty History still mentioned it.

- **Health Connect is tested with every permission given, refused and gone.** The
  scenario runner knows which emulators have Health Connect, and says which scenarios it
  skipped because none fits.

- **An ending waits for the welcome to be over.** For somebody who signed in on a new
  phone with a goal already reached, the trophy could stand over the last step of the
  welcome.

- **The buttons of a sheet or a dialog could be out of reach at large text.** On a small
  phone, in a split screen or at 2.0x text they were pushed off the screen or cut. They
  stay in sight now, and only the text above them scrolls.

- **Labels, dates and weights were cut or broken over two lines at large text.**
  Buttons, rows and badges grow with the text, and a date or a weight stays in one
  piece. Where two figures do not fit beside each other, they stand under each other.

- **The buttons of the two ending screens were under the system's own.** "Keep tracking"
  stands above the navigation bar now, and both screens scroll where they do not fit.

- **On a tablet every screen was stretched from edge to edge.** The content is at most
  600 dp wide and centred. The home chart takes at most three fifths of the height, so
  the figures below it can be seen.

- **The keyboard covered the end of the account form.** The last field and the button
  can be scrolled to while it is open.

- **The calendar did not fit a phone narrower than 360 dp.** All seven days of a week
  can be seen and tapped there.

- **A screen reader did not hear what was chosen, typed or changed.** It says which
  chip, theme, unit or tab is chosen, what stands in a text field, and the new weight
  when it is stepped. The short messages at the bottom are read out as well.

- **A screen reader could wander behind an open sheet, dialog or ending screen.** Only
  what is open is read, and it starts with its title.

- **A wrong weight can be corrected by typing it.** The edit sheet only had steps of 0.1
  kg, so 28.4 typed for 82.4 took 540 taps. A tap on the figure opens the keypad there
  now, and both sheets say which weights they take.

- **Nothing on a widget is cut any more.** At large text or in pounds, figures ended in
  dots, lost the bottom of their letters or squeezed the ring. A line now shrinks a
  little, then says less, and leaves out the least important figure last. A screen
  reader still says what was left out.

- **A plan that is out of reach says so on the widgets too.** The old words were too
  long for most of them, so they showed nothing. The app and the widgets say "Out of
  reach" now.

- **A widget notices that the target date has passed.** It went on showing a percentage
  and a margin for months. It shows the weight, the goal and "Target date passed. Tap
  for a new plan" now.

- **The 4×4 has no empty figures on a reached goal.** It shows the change against last
  week and for how long the goal has been held. A goal without a date shows the week as
  well, and a finish a year or more away is printed with its year.

- **Widgets turn dark with the phone.** With the theme on System they stayed white for
  up to an hour. From Android 12 on they change at once, even with the app closed. Older
  phones, and a change of the text size, wait for the app's next run when it is closed,
  an hour at most.

- **The figures on a widget's chart follow the text size.** They stayed small whatever
  the phone was set to.

- **The gallery shows the widgets themselves.** Its previews were drawings of their own
  and could show figures that the placed widget left out. Without a plan there is a "Set
  a goal" button and a sample to look at.

- **The launcher's list shows what you will get.** Most entries were a few lines of
  text. Each has a picture of its widget now, light and dark, on Android 8 to 11 as
  well.

- **The lock screen is no longer promised to every phone.** The two glances are named by
  their shape, and the app says that only some phones take widgets on the lock screen.

- **A locked or empty widget fills its card.** Its text was the size of the smallest
  widget's, two small lines on a 4×4. Widgets also have round corners before Android 12.

- **On a phone 320 dp wide the place for the ad stayed empty.** The banner needs all of
  that width and the page left it 288. It gets its full width now, and a window that is
  narrower still shows no empty place.

- **A round goal can be set from any weight.** From 82.4 kg the goal moved from 77.4 to
  76.9 and never came to 75.0. It steps to the next .0 or .5 now, and it can be typed.

- **A goal far away is offered dates that can be kept.** From 312 lb to 200 lb every
  date in the list was refused or too hard, and half a kilo was offered months. The
  dates go with the distance now, and with no weight logged no pace is made up.

- **Today's weight can be typed when a plan starts.** The question only had steps, up to
  1.0 at a time. On a small phone the keypad scrolls into sight by itself.

- **A refused plan says why where it was refused.** The reason, with the soonest date
  that would work, was in a short message at the bottom and gone before it could be
  read. It stays in the dialog, and so does the word about a plan that now runs the
  other way.

- **After a reached goal the next one is offered.** "Set a new goal" opened on the goal
  just met, which could not be started or ran back the other way. It opens a little
  further on, 2 kg or 5 lb, and says in words what the plan is.

- **The plan suggested for a stopped one goes by today's weight.** It kept its old date
  when the weight entered was a heavier one, and replaced a plan that was back on its
  line. The first now moves the date, the second keeps the old plan.

- **A running plan can start again from today.** "Start again from today" is in the
  editor and keeps the goal.

- **A goal can be removed.** "Remove goal" in the editor asks first and keeps every
  weight. Until now only "Delete all data" did it.

- **A corrected first weight moves the start of the plan.** 97.2 typed for 79.2 on the
  first morning counted as 18 kg lost for as long as the plan ran, unless it was
  corrected the same day.

- **The calendar only takes days to come.** A day that had gone by could be chosen and
  was then ignored. The calendar and the reminder's clock are in the app's own colours,
  in light and in black.

- **A failure looks like one.** Its message had the same green dot as a success. The dot
  is amber now, and a long message stays until it can be read.

- **No screen says that nothing is there before it has looked.** After Android had ended
  the app in the background, Plan said "No plan yet" and History "Nothing logged yet"
  for a moment, sometimes in the wrong theme.

- **A day that was missed can be logged.** The app only took a weight for today,
  although it told people to log a deleted day by hand. A tap on the date of the log
  sheet opens a calendar, and any day up to today can be chosen.

- **The log sheet says what a save will do.** It names the weight that would be
  replaced, and says how far off a figure is that lies more than 5 kg from the weights
  of two weeks around it. It can be saved all the same.

- **The weeks of the history have their year.** The same dates came round again after a
  year with nothing to tell them apart. A screen reader hears the week and its average
  as a heading.

- **A change in the history has no colour without a goal.** A loss was green and a gain
  amber for somebody who had never set one. The change is also always the difference of
  the two figures on screen, which it was not after a change of unit.

- **"Keep it" keeps the changed weight.** Whoever corrected a weight, tapped the bin and
  then decided against it found the old figure on the sheet.

- **A sheet closes as it stood.** It emptied itself before it had slid away, and its
  buttons could still be tapped on the way.

- **"Widgets updated" is only said to people who have one.** The message at the bottom
  also goes when a sheet or a question opens, because it lay over the keys and the
  buttons.

- **Four small things.** The first day no longer shows an empty grey box, the dialog of
  a widget does not advise the tap that opened it, the unit stands on the line of the
  large weight, and the title of the Plan tab is as high as the others.

- **Weights without a goal are a chart too.** Home showed no chart until a goal was set.
  It draws the weights from the first one on now, with today marked and the ranges 7d,
  30d, 90d and All.

- **The page scrolls when a swipe starts on the chart.** The chart took every finger for
  itself. Move sideways or rest a moment to read a day, swipe up or down to scroll, use
  two fingers to zoom.

- **The goal is named beside the chart and no longer covers it.** Its weight stands in
  bold among the others whenever its height is in view. The pointer to a goal further on
  keeps clear of every line, on the widgets as well.

- **The card over a held finger says what the rest of the app says.** It could call a
  day behind that Home called on plan, and it measured a reached goal against the old
  plan. It uses the same words and colours now, says nothing about a plan before its
  first day, and fits its text at every size.

- **Long charts can be read.** A chart longer than about eleven months prints years, so
  no date appears twice. A plan with more days than the screen can tell apart opens on
  the last 90 days, in the app and on the widgets.

- **A range is never empty.** 7d, 30d and 90d reach back to the last weight when it is
  older than that.

- **Today always has its date under the chart.** It was missing when the end of the plan
  was close. The widgets print it as well.

- **The legend names only what is drawn.** It listed a trend or a plan that was not in
  view, and called a weight over a reached goal behind.

- **The chosen range stays.** It was lost after a look at another screen or a turn of
  the phone.

- **The weights beside the chart no longer run into each other at large text.** How many
  are printed follows from the chart's height.

- **The widget gallery can no longer end the app.** It drew its previews on a thread of
  its own, and in rare cases that met an animation of the screen that was just changing.

- **The keyboard no longer shows the password.** The app drew dots and told the keyboard
  that this was ordinary text, so it stood among the suggestions and could be learned.

- **"0.00 kg per day from today" is gone.** For a goal that is close and a date that is
  far off, the plan editor says the week's share, as Home does. A goal that the last
  weight meets already is called reached there, and nothing is asked for.

- **Late messages no longer lie over the next screen.** "Backed up" could appear on the
  keypad or over "Delete this account?", and "Logged 74.8 kg" on the button that starts
  the next plan.

- **The first day of a plan on a widget can be read.** The dot of today's weight covered
  the end of the figure beside it.

- **The privacy policy, the terms and the product page say what the app does.** They left
  out the time that is kept for a typed weight and what the app remembers about its last
  backup, and said that widgets show nothing without a goal.

- **A second sign-up with the same address leads to signing in.** Where the server says
  outright that the account exists, the app left the reader on "Create an account" with a
  sentence. It opens the sign-in form now, as it did where the server hides the fact.

- **A backup, restore or deletion that fails says so in words.** It was "Upload failed
  (503)"; it is what the rest of the Account screen says, and the number is in the log.

- **The Health Connect page never says that this phone has none.** It could for a moment,
  on a phone that has it, when Android brought the app back on that page.

- **Widgets never lock without a word.** Where Google Play answered before the app had read
  its own database, a purchase that Play no longer lists was taken back in silence.

- **The paywall never offers what is paid for.** Opened from a widget still drawn as locked,
  with Google Play out of reach, it stood there over an unlock the phone knew was paid. It
  says that the widgets are unlocked and closes.

- **Backups never stop without a word.** Where the backup in the background was the one to
  find that the account had been signed out, the next open switched the backup off in silence.

- **"Try again" on the paywall never buys.** With the price known and Play failing for a
  moment, the button said "Try again" and opened Google's payment sheet.

- **"Backups have stopped" is said only where there was a backup.** A session ended by the
  server says "You've been signed out — sign in again" otherwise.

- **Buying the unlock is tested from the button to the widget,** against a stand-in for
  Google Play: turned back, paid, pending, refunded, already owned, on a new phone, and
  with Play failing at each step. Accounts and backup are tested against Supabase itself,
  started from this repository (`e2e/local_server.py`).

### Known gaps

- Play Billing needs a product in a real account before it does anything; until then
  the paywall says that Google Play cannot be reached or offers nothing. That the real
  Play answers as the stand-in does takes a licence tester on a phone.
- The Supabase project's host name did not resolve on 2026-12-23, so accounts and
  backup do not work until it is restored (`docs/production-checklist.md`).
- Syncing with Health Connect below Android 14 is covered by a unit test only: the
  app comes from the Play Store there and no emulator image carries it.
- Lock-screen placement for the glance widget depends on the launcher; it is
  declared for both the keyguard and home-screen categories.
