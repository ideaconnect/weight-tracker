# Working in this repository

## What this is

An Android weight tracker built to a written specification and a clickable
prototype (Claude Design project `f0f93347-4984-4731-bc2b-b50e1d129098`, files
`Weight Tracker Spec.dc.html` and `Weight Tracker.dc.html`). The specification is
the contract; the prototype settles anything the specification leaves open —
layout, spacing, wording, and the exact behaviour of each flow.

Source comments reference specification sections by number ("section 4 rule 3").
Keep that habit: it is how a reader checks the code against the contract.

## Build and run

```
./gradlew :app:assembleDebug
./gradlew :app:installDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

The toolchain is pinned deliberately: **AGP 8.13.1 with Gradle 9.1.0, Kotlin
2.2.20, KSP 2.2.20-2.0.4, Compose BOM 2025.09.01, compileSdk 36.** Newer
androidx releases (core 1.19, Compose 1.12, lifecycle 2.11, navigation 2.10)
require AGP 9.1+, which removes the Kotlin Gradle plugin in favour of AGP's
built-in Kotlin. Upgrading means moving the whole set at once, not one artifact.

## Where the rules live

`domain/PlanMath.kt` is the single source of every derived number — ahead/behind,
needed per day, progress, projection. The home screen, plan screen, widgets and
reminder all read from it, so they can never disagree. `PlanMathTest` pins the
specification's worked example (82.4 kg → 75.0 kg, day 57 of 152) to the decimal.
If a number on screen looks wrong, fix `PlanMath` and extend that test rather
than adjusting a screen.

`data/repo/WeightRepository.kt` holds the section 4 sync rules. Manual entries
win, Health Connect fills gaps, deleted days keep a tombstone. What a sync may write is
decided in `domain/SyncMerge.kt`, away from the database, and `SyncMergeTest` pins it: a
synced day takes whatever is read for it now, so the earliest reading wins whenever it
arrives. After a change of unit it is rounded again in the new one, except where that would
take back a goal reached. The merge and a manual save are transactions, or one typed during a
sync is lost.

A phone without Health Connect is never asked or told about it: no step after the
welcome, no line on Home, no rows in Settings, no word in the edit sheet, the delete
dialogs or the empty History. `no-health-connect` holds that; it needs an Android 13
emulator, and `run.py` skips it with a line where none is up. Android 13 and older have
it only where somebody installed the app, and it pages differently there: its last page
says "" where Android 14 says null. `allPages` ends on both. No emulator image carries
that app, so `AllPagesTest` is what holds it. A new connection reaches back 30 days and
no further, because the app does not ask for `READ_HEALTH_DATA_HISTORY`.

A weight is stored in kilograms and rounded in the reader's unit (`Units.asShown`): what
is kept is exactly the figure on screen. Rounded to 0.1 kg instead, more than half of
the weights typed in pounds came back as another weight. Every stepper is
`Units.stepped`, for the same reason. The goal is the exception: it goes to the next .0
or .5 (`Units.toNextHalf`), or 77.4 never comes to 75.0. `PlanMath.meets` lets a goal
set in one unit be met at the same figure in the other: a weight that is a whole tenth
of a kilogram is held against the goal as kilograms print it. A wider `SAME_KG` is not
the way, because it would let somebody weighing in pounds arrive a step early.
`UnitsTest` walks every weight the app accepts, both ways.

Signs: a gain plan uses the same maths with the sign reversed (`direction`), and "ahead"
always means the good side of the plan line. What is printed is about the weight:
`Format.distance` gives its sign, so on a plan to gain "+1.0 vs plan" is ahead, and
"under" the goal is the wrong side.

A plan is in exactly one `PlanState`, and `GLOSSARY.md` says what each means: RUNNING,
STOPPED, REACHED or MISSED. `reached`, `missed` and `stopped` are readings of that one
field, so no two can be true together. Reaching outranks everything. A plan already
stopped when its date comes stays stopped, because one plan gets one ending. A plan with
nothing logged against it just lapses. The trophy and "Time is up" are each shown once,
marked off by `celebratedPlanKey` and `missedPlanKey`. A changed weight that takes the
ending back clears its mark in the same transaction
(`AppSettings.withoutEndingsUndone`), and the view model reads `observeStored`, one
snapshot of weights, plan and settings, or the trophy flashes up during the correction.

Only a RUNNING plan has a rate, an energy figure or a projected finish. The other three
are over, and a missed one used to say "On pace: tomorrow" every day.

A dated plan stops after `STOP_AFTER_DAYS` (7) days in a row more than `TOLERANCE_KG`
(0.6) on the wrong side of its line — outside the band the chart draws. A day without a
weigh-in counts with the last weight known by then, and today counts only once it has a
weight of its own, so nobody is told it is over on the morning they are about to step on
the scale. Past the target date the week judged is the last one of the plan. It is read
off the history every time and not stored, which is what lets a weight back inside the
band pick the plan up again.

What a stopped plan shows is not a chart. The line has been out of reach for a week and
drawing it squeezes the readings flat, so `StoppedPlanCard` stands in the chart's place
on Home and heads the Plan screen, and every widget shows `OverState`, which is also
what a missed plan gets. All of them print the one plan `PlanMath.suggest` works out:
the same goal, from today's weight, at the reader's own fitted pace, held between 0.25
kg a week and the slower of the old plan's pace and `STEEP_KCAL`. "Change it" opens the
editor on those figures. Without a weight from today or yesterday
(`PlanStats.weighedLately`) the card names the last one and its date, and "Log today's
weight" comes before the suggested plan.

Reaching a goal is something that **happened**, and it is read off the plan's own
history — the first reading since `startDate` that met the target — not off today's
weight, and not off a reading from an earlier attempt at the same goal. Read off today's
weight it could be undone: logging 75.4 the morning after touching 75.0 took the
plan back to "behind plan", and past the target date all the way to `missed`,
turning "You did it" into "Time is up" over 400 grams.

Two numbers are measured over many readings because one reading is mostly noise: a body
moves about half a kilo from one morning to the next. The pace (`PlanMath.trend`) is a
line fitted through the last six weeks since `startDate`, not first reading to last, and
the projection starts from where that line stands; it waits for a week of readings, or a
quarter of a plan shorter than four weeks. The weekly change (`PlanMath.weekChange`) is
this week's average against the week before, never scaled up, and is printed as "vs last
week" everywhere (`Format.VS_LAST_WEEK`). §5's two-reading example still lands on
2026-11-10; the seeded fixture, which is the same plan with noise in it, lands on
2026-11-07. The status — ahead, behind, needed per day — is still judged on the last
reading alone, as §5 has it. Until today has a weight, a reading from yesterday is held
against yesterday's line; an older one against today's. The projected finish counts from
the last reading, and there is none once that day has gone by; `PlanStats.outlook` says
why there is none.

What follows a reached plan is not nothing. It becomes a plan to *hold*, and the number
that matters changes with it: `overGoalKg` — positive over the goal, negative under it —
replaces `aheadKg`, which measured a journey that is over. §6's amber follows the same
swap and at the same threshold, so a bounce back over the goal is amber for the reason
"behind" is. Home's first card shows the goal rather than a point on a line drawn to
somewhere already arrived at (`Format.targetCard` picks its label and figure for every
state); `projectedFinish` is null, because it was naming the day the goal was reached as
the finish, for ever; `progress` stays at 1, because the journey was made and the drift
since is a weight rather than a percentage. After `HOLD_BEFORE_NEW_GOAL_DAYS` (14,
counted from the **first** crossing so a good morning in the middle does not restart it)
`HeldGoalCard` offers a successor — an offer, not a nag: ignoring it changes nothing. A
goal is only called held (`PlanStats.held`) while the weight is inside the band and no
more than a week old. Otherwise the card counts the weeks since it was reached.

## The energy figure

`neededPerDay` is a catch-up rate, not the plan's pace: what is left divided by the days
left. A plan somebody has fallen behind on therefore asks for a little more every
morning, and in the last stretch it diverges — 1.0 kg with three days to go is 0.33 kg a
day, which is 2800 kcal. `PlanStats.kcalOutOfReach` is the one rule that says the figure
has stopped being advice (over `PlanMath.MAX_ACTIONABLE_KCAL`, 2000), and every surface
then prints `Format.OUT_OF_REACH` in amber instead. The weight figure is deliberately
left alone: it is still on the plan card beside the sentence, so "Out of reach" never
appears without the number that explains it. The words are no longer than the figure
they replace, because a widget has no more room for them. With 0.6 kg or less left
nothing is said at all: that much comes and goes overnight (`hasKcal`).

The amber here is `colors.behind` / `palette.behindColor` used as a warning, not
`WtTheme.accent` — which would be green on the rare plan that is somehow still on
track while asking for the impossible.

There is a second energy figure and it is not that one. `PlanStats.planKcalPerDay`
is the plan's *own* rate — `planRatePerDay` × `KCAL_PER_KG` — which is the same
number on day one and on day one hundred, because the plan line does not move. The
catch-up rate says nothing about whether a plan was reasonable to begin with, and
waiting for it to run away means the app diagnoses a hopeless plan on day five, from
five bad mornings. The plan's own rate says it while the editor is still open.

`PlanMath.pace` grades that figure into `PlanPace`: STEADY, STEEP above
`PlanMath.STEEP_KCAL` (1000, about a kilo a week), OUT_OF_REACH above
`MAX_ACTIONABLE_KCAL`. Steep is described and allowed — §12 says the app does not scold,
and a hard plan is somebody's to choose. Out of reach is refused by one function,
`refusal` in `ui/PlanDraft.kt`, on the plan as it would really be written. The editor
asks it on every change, and the start dialog for every weight entered, because a new
plan is pinned to the weight confirmed after the editor has gone. The reason stands in
the dialog, over the button it switches off, with its own way out:
`PlanMath.earliestActionableDate`, the fewest days that clear the threshold.

On the morning a plan is created the two figures are the same number, which is what
lets the editor quote something Home will repeat that day; they part company
afterwards, and `PlanMathTest` pins both halves of that.

## Read aloud

The status colour is the message, and a screen reader receives none of it, so
every surface that carries it says it in words too. `Format.planVerdict` is that
clause — "0.4 kg ahead of plan", "on plan", "goal reached", "target date passed,
4.2 kg to go" — and it reads the same `PlanStats` fields as `Format.aheadLine`,
so a chart can never say "behind" under a card saying "on plan". The two endings
are named there and not in `aheadLine` because a drawing shows them and its
colour alone cannot.

A picture that carries a number is not decorative. The 2x2 ring's percentage is
painted into its bitmap and appears nowhere else on that widget, so
`contentDescription = null` left the whole thing saying only how much was left to
go; both sparklines are likewise the only place their window and their status
exist. `Format.chartDescription` is the sentence all three use, and the widgets ask
`ChartFrame.sparkline` for the window — the same one the painter draws — so the words
can never describe a window the widget is not showing. A chart whose window stops short
of the goal says so in both forms: "80.0 goal →" at its edge, "goal of 80.0 kg further
on" aloud.

Type on a launcher is read out as it is written and the headers are written tight, so
each figure carries the fact beside it: `Format.spokenWeekChange` for "−0.4 vs last
week", `spokenGoal` for "81.0 goal", `spokenProgress` for a bare "43%", `spokenKcal` for
"−370 kcal / day". The chip is the sharpest case: "−0.4 vs plan" is 0.4 kg *ahead*, a
sign belonging to the weight and not to the verdict.

The app's own screens are written the same way and were read the same way. A
history row announced four fragments — a date with no year, a weight with no unit,
a delta as a symbol, a source word — so it is merged into one sentence
(`Format.spokenEntry`); the log sheet's backspace key announced nothing at all,
which is the failure of this kind that stops somebody rather than puzzling them.
The Plan screen needed nothing: its rows are label-and-value pairs already.

Two tests keep all of it true, and both test the wiring rather than the wording —
`FormatPlanCopyTest` pins the words and needs no device. `WidgetSpeechTest` composes
each widget to the RemoteViews a launcher is handed, inflates them and walks the view
tree. `ScreenSpeechTest` walks the merged semantics tree of Home, History, Plan,
Settings, the log sheet, the locked gallery with its dialog, and both endings. It also
holds that a choice says it is chosen (`Modifier.choice`), that a sheet or dialog has a
title (`Modifier.pane`), and that what changes is a live region. They share one rule,
`Speech.readsAsSymbols`: any text holding `−`, `≈`, `·`, `±`, `×`, `⌫`, a spaced slash
or a bare percentage must carry a description. Adding a figure without a spoken form
fails them, which is how the 2x2's own energy line and the Settings footer were caught.

Google's own framework runs too, in `AccessibilityChecksTest`: attached to the Compose
rule, from the root of the tree, on every tap of a walk through every screen and once on
each screen it opens (`judge`), because the checks run before a tap and the last screen
of a walk is never tapped. It is worth having beside this repository's own rules because
it says the things nobody thought to write down, and because it judges what was rendered
rather than what the tokens promise. One check is suppressed and only one: it asks for
Material's 48 dp touch target where §12 asks for 44. Raising the token would move every
row, chip, switch and stepper in the app against a written contract, so it is a decision
for whoever owns the specification. The dependency is androidTest-only and never reaches
the shipped APK.

`e2e/contrast_search.py` is the other half of `ContrastTest`: the test says whether
a colour can be read, and the search says which colour to pick — the one closest to
the original that clears the threshold, by CIEDE2000, with the hue held. Run it
when a palette colour fails or when the surfaces it sits on change, rather than
darkening by eye.

Type is asked for in sp and the host multiplies it, so the reader's text setting is the
one variable the design cannot see, and `maxLines = 1` with an ellipsis fails silently —
the semantics tree still reports the whole string. `e2e/screens.py` photographs every
screen, sheet and dialog from top to end, for people in pounds, on a gain plan or
without a date too, on three sizes of screen, in both themes and up to 2.0x text: one
sheet of pictures per look in `e2e/report/screens/`, the same answer `widget_sizing.py`
gives for the widgets. Run it after touching a layout. Three pairs of text drew over
each other at 2.0x when it was first run, all of them a `Row` with `SpaceBetween`
holding two texts that fit at one size and not at another; `BothEnds`, `WtRow` and
`EqualParts` in `Common.kt` wrap instead, and lay out identically on one line.

The buttons of a sheet or dialog are handed to `SheetPanel` or `DialogPanel` apart from
the text (`buttons = …`), or they scroll away at large text. A screen uses
`Modifier.page`, which keeps it 600 dp wide on a tablet. `LayoutTest` draws the app at
any window and text size (`show`, `showApp`) and checks that the buttons can be reached
and no text is cut. Before Android 16 the look `tablet-wide` of `screens.py` stays a
portrait picture, because the app is locked to portrait there.

A text field's label lives in its decoration box. Do not give the field a
`contentDescription`: it is read instead of what was typed. The icons of the bottom bar
have no description either, so a test finds a tab with `tapTab`. A password field asks
for a password keyboard also while its text is shown: the dots are only the app's, and a
keyboard told that this is text suggests what is typed and learns it.


Two more things a screen reader needs, and both are measured rather than trusted.
`ContrastTest` holds every text colour to WCAG AA's 4.5:1 on every surface it is
written on, in both themes, and pins the widgets' copy of the palette against the
app's — the light green and amber were under it, which is why they are darker than
a design tool would suggest. `ScreenSpeechTest.everyControlIsBigEnoughToHit`
measures every clickable node against §12's 44 dp: the height was honoured
throughout and the width was left to the label, and a text field's 52 dp box
answered taps only on the 18 dp line inside it.

Verified through the real thing, not only the tests: `uiautomator dump` on the
launcher shows the widgets' descriptions in the AccessibilityNodeInfo tree TalkBack
consumes, and TalkBack itself was run against it. TalkBack does not log its
utterances at default verbosity, so what is pinned is the tree it derives them
from.

## The status colour

Section 6 lists exactly what turns amber when the user is behind: the chart line,
band, latest dot, scrub dot, all progress bars, both rings, every widget
sparkline, the percentage labels and the projected finish date. The marker on
today — the dashed vertical line and its label on the X axis, on both charts —
was added to that list deliberately: it says where the reader stands against the
plan, which is the one thing the colour is for. Nothing else.

`WtTheme.accent` is that status colour. `WtTheme.colors.onTrack` is the green
that section 12 also assigns to *primary actions* — chips, switches, the log
button, primary buttons. Reaching for `accent` on a control is almost always
wrong.

The weekly change is not on that list. Its colour is `Format.weekTone`, about the week
and not about the plan, on Home, the 4x2 and the 4x4.

## Things that bit once already

- The chart must derive its geometry from the `DrawScope`'s own `size`, not from
  a state-backed measurement, or it misses its first frame.
- Every destination in `AppNav` is a `screen(…)`, which draws nothing while
  `state.loading`. A plain `composable` says "No plan yet" for a moment whenever Android
  brings the app back. The state before the database has answered carries the theme from
  `ThemePrefs`, so write that first when the theme changes.
- `ThemePrefs` mirrors the theme choice into SharedPreferences so `MainActivity`
  can paint the launch window before the first frame. Section 12 wants true
  black on AMOLED, and a white flash undoes that. Keep the mirror in step when
  the theme changes.
- The reminder receiver is not exported in release. The debug manifest exports it
  so it can be fired from `adb`; shell broadcasts cannot reach a non-exported
  receiver.
- What day it is has one answer, `DayChange.today`, and the app reads it rather
  than keeping its own. The view model used to have a private date flow ticking at
  midnight, above a comment saying "re-subscription on resume restarts the flow, so
  a return from the background also picks up the current day". That is the
  assumption and it is false: `ui` is shared with `WhileSubscribed(5_000)`, so a
  return inside five seconds never unsubscribes and never re-subscribes — nothing
  restarts and the screen keeps the day it had. It is a person switching apps for a
  moment across midnight, a phone correcting its clock while the app sits in the
  recents, and four temporal scenarios in one full run. Several people now keep the
  StateFlow honest — the midnight alarm, `PlanRefreshWorker`, `BootReceiver` on
  TIME_SET and TIMEZONE_CHANGED, `onAppResumed`, and a tick in the view model's
  `init` for a screen left open — and it conflates, so saying the same day twice
  costs nothing. `temporal-quick-return` is the test: two seconds away, a fortnight
  on the clock, and the card, the chip and the chart's marker have all moved.
- Redrawing a widget does not move it on to a new day. Glance recomposes a
  running session instead of calling `provideGlance` again, and `WidgetData.flow`
  is a combine over Room flows that emit nothing merely because it is tomorrow.
  `DayChange.today` is the fifth source that makes the day itself an event; drop
  it and the midnight refresh silently redraws yesterday.
- The size a launcher reports for a widget is a floor, not a measurement. HyperOS
  writes the provider's declared minimum into the options bundle and never
  revises it, so a 4x2 filling 274x137 dp goes on answering 250x110. Two rules
  cope with that without trusting the figure: `Cell.scale` never falls below 1,
  because every design fits the cell its provider declares as a minimum
  (`WidgetCellTest` checks that, so the floor stays safe); and anything that has
  to fill the cell is a Glance weight, never a dp computed from `LocalSize`.
- `SizeMode.Responsive` looks like the answer to that and is not. It ships a
  layout per declared rung and lets the host choose by the bounds it measured
  itself, which no launcher can get wrong — but the host picks the largest rung
  that *fits*, and a rung is never the cell. A 4x2 at 386x213 composes for a
  330x160 rung, so every bitmap is drawn for a box two thirds the height of the
  one it is put in and the ImageView stretches the difference. It reads as
  squashed axis figures, on every device, in exchange for one launcher's fault.
  `Exact` is right for the same reason: where the launcher is honest the pictures
  are drawn at the size they are put in and nothing is scaled at all.
- The widget sparkline and the home screen's chart are meant to be the same drawing, and
  drift between them is a bug. `WidgetPainter` takes its face from
  `WidgetPainter.mono(context)` — the bundled Roboto Mono, not `Typeface.MONOSPACE` —
  and keeps the app's stroke weights, dashes, grid colour and 9% band. Axis figures are
  9.5 sp in both and follow the reader's text size, on a widget up to a share of the
  chart's height (`Axes.figureDp`). They never follow the cell: that is what made the
  widget look like a different product.
- The header of the 4x2 gives way to its chart, and not the other way round. A launcher
  that reports the bare 250x110 left the plot 18 dp under two lines of figures, 10 dp at
  1.3x text; it has 33 and 38 now. Under `MIN_CHART_DP` (60) the header is one line: the
  weight, the week, and the goal where `textWidthDp` says it fits. One that does not fit
  is spoken with the week. The chart prints the goal's figure in bold beside the plot
  whenever its level is in view, and `Axes.nameGoal` lets the pointer to a goal out of
  view grow further with the reader's text.
- The margins of the home chart are the prototype's shares of the box until the figures
  need more. The gutter is as wide as its widest weight and the strip below holds two
  rows of dates, both measured in the reader's text size: fixed at 34/331, the gutter
  printed "83.0" as "33.0" at 2.0x. How many weights are named follows from the plot's
  height (`ChartScale.labels`).
- The gestures live in `Modifier.chartGestures`, in `pointerInput(Unit)`, and outlive
  every change of plan. What they read and what they write to therefore goes through
  `rememberUpdatedState`: a pinch wrote to the window of the plan before, and the chart
  stood still. Nothing is consumed before the first movement: one finger up or down
  belongs to the page, sideways or a rest of 100 ms reads a day, two fingers zoom and
  pan.
- A chart's floor is the lowest weight it draws, and that floor is its own lowest label.
  `ChartScale.axis` returns the two together because they cannot be chosen apart. The
  floor is that weight exactly, not the round number under it: rounding it down put a
  74.5 kg goal 0.5 kg above the axis while the projection's landing dot — then drawn on
  the axis by construction — sat correctly on it, and two marks of the same finish on
  two different lines is the chart being wrong about its own subject. So a floor that is
  already round keeps the plain ladder it always had, and one that is not is a label in
  its own right with the round weights carrying the grid above it, the first of them
  dropped when it would sit close enough to the floor's label to smudge it. Whatever
  lands on that floor is a point — the goal ring, the dot on the lowest reading — and
  points are drawn under a clip of their own that reaches a few dp past the axis. Both
  charts learned that the same way: a clip stopping at the axis draws them as half
  moons. The goal's figure is in the gutter, in bold. Its name is on the plot only
  within its own height of the ring (`goalLabel`), clear of every line that crosses its
  width (`ChartFrame.lines`), or not at all. A goal without a date has no ring. The
  pointer to a goal out of view (`placePointer`) takes a corner no line comes near, or a
  row of its own above the plot. Neither `ChartFrame.weights` nor the widget sparkline
  pads below that floor — padding there is what left the plan line ending in mid-air —
  and the tolerance band, which reaches TOLERANCE_KG lower, is clipped to the plot
  instead of being allowed to push the floor down. Both charts therefore clip their data
  layers at the plot's bottom; without it the band paints down into the strip the dates
  live in. The step for the floor is picked for tightness and the label budget only
  thins out which weights get printed — deriving the step from the budget instead is
  what makes a three-label widget drop 74.4 all the way to 70.
- A picture that has to match its box needs the rows around it to have imposed
  heights, not measured ones. Glance text comes out a few dp under what
  `Cell.lineH` budgets, and with the chart on `defaultWeight()` that difference
  lands entirely on the chart, which the ImageView then scales. The 4x2 and 4x4
  give every row but the chart an explicit `height()` equal to what they were
  counted as, so the weight left over is the height the bitmap was drawn at and
  the scaling is the identity. The charts are `ContentScale.Fit` rather than
  `FillBounds` for what is left: where a launcher does understate its cell, Fit
  spends the difference on a band above and below rather than on stretching the
  axis figures, and a chart with a margin still reads as a chart.
- A widget cannot ask how wide a label is, so every "does this fit across the row"
  decision is made before the layout runs — and each time one was written as a dp budget
  it was wrong twice over. It cannot see the reader's text setting (type is asked for in
  sp, which the host multiplies before laying it out, so a row overruns by exactly that
  factor at 1.3x), and a budget phrased in the design's own terms can be degenerate:
  `c.width >= c.text(190f)` is an identity wherever the width is what limits
  `Cell.scale`. Every line of a widget therefore goes through `Type.fit`
  (`widget/Line.kt`), which measures the face Glance lays out at its real size. It
  shrinks the line a little, then says its parts shorter, then leaves out the least
  important. Give it `Cell.lineWidth` as its room. `shrinkInto` asks again at each size,
  because from Android 14 on type is not half as wide at half its sp.
- The 2x1 strip is the one widget whose type size is decided by width rather than
  height: the caption sits in what the ring leaves, and a taller cell grows the
  type without growing that column.
- "Now" is the last reading **on or before today**, not the last row in the table.
  Entries carry the device's own date, so a phone that boots in 2036 before NTP
  catches it, or a backup restored onto a phone whose clock is behind, leaves rows
  in the future — and `entries.last()` then reported one of them as the current
  weight, with ahead/behind, progress, the trend and `reached` all measured against
  it. `PlanMath.stats` filters to `counted` for exactly this; the chart and the
  widget sparkline stop their frames at today for the same reason. The rows are
  never dropped, only ignored until the calendar reaches them.
- `TemporalTest#fifteenDaysThatReachTheGoal` and `#fifteenDaysThatRunOutOfTime` are
  the closest thing here to watching somebody use the app: fifteen mornings, the
  clock moved on by one each time, the weight typed in on the keypad, and both the
  chart and a 4x2 widget on the launcher photographed as the line comes down. They
  are slow — about four minutes each — and they are the only scenarios that show
  the two endings arrived at rather than seeded. Look at their screenshots in the
  report before believing any change to the chart, the widgets or the endings.
- `PlanTimelineTest` walks the worked example a day at a time, from the morning it
  was created to a month past its deadline, and asserts what must hold on *all* of
  them. It is where the future-reading bug turned up, and where three "invariants"
  turned out to be encoding it: the margin, the daily rate and `reached` are only
  monotone over a stretch with no weigh-in in it, because a weigh-in is the one
  thing allowed to move them the other way. Scope a temporal invariant to a stretch
  with no reading in it, or it is asserting the wrong thing.
- `TemporalTest#theReminderArrivesEveryDayAndKnowsWhatDayItIs` grants itself exact
  alarms. Without them Android may hold the 08:00 alarm for an hour (`window=+1h` in
  `dumpsys alarm`), which is what the app promises then, and the scenario waits 30
  seconds. It was written off here as a flake that failed one run in three, and it was
  the emulator: three of three failed on one and none on the other, which happened to
  exempt the app from battery optimisation. Before calling a scenario flaky, run it a
  few times on each device. An overdue reminder also brings the overdue midnight refresh
  with it, and each rebuilds the card a second or two later, so `awaitReminderOn` clears
  the shade until it stays clear before it asserts that nothing arrives before 08:00.
  `e2e/run.py` starts every scenario without the notification and exact-alarm grants
  (`as_installed`), because a grant outlives the scenario that asked for it. Taking one
  back ends the app, so a test cannot do it for itself, and `reminder-permission` only
  runs through `run.py`.
- `e2e/widget_sizing.py` is the harness for all of this — every running emulator,
  several densities, 1.0x to 2.0x text. The scenario `widget-fit` fails by itself on a
  text that is cut, covered or ends in dots. Run it after touching a widget layout. A
  bug that appears at 420 dpi and not at 480 is invisible to any number of looks at one
  screen, and two have now been that shape.
- Repainting the widgets is not something a broadcast may do. It is six Glance sessions
  to start, each painting a chart or a ring into a bitmap at the cell's real pixel size.
  A starved emulator turned that into the system killing the app outright — "Reason:
  Process ProcessRecord failed to complete startup" — and a slow phone with a full page
  of widgets is the same shape. So `WidgetUpdater` has two doors. `updateAll` starts the
  repaint now. `requestRefresh` hands the job to `WidgetRefreshWorker` (unique work,
  `APPEND_OR_REPLACE`) and is what the reminder's receiver, the midnight alarm and
  `Application.onCreate` use, the last of those because a cold start is very often a
  widget broadcast's own doing. `DayChange.refresh` still sets `DayChange.today` inline
  before it enqueues, or the worker would repaint yesterday.
- `ExistingWorkPolicy.KEEP` is the obvious policy for that worker and it is wrong,
  in a way that shows up about one run in three. It drops a request when one is
  *running*, not only when one is queued — and a paint already in flight has already
  read its data. Move the clock while a repaint is running and the new day's request
  is the one dropped, so the launcher keeps yesterday's colour until the next hourly
  beat. `temporal-widgets` caught it: both widgets still green forty seconds after
  the day turned. `APPEND_OR_REPLACE` queues a second pass instead, and a second pass
  over unchanged data is nearly free because of the fingerprint below.
- Neither door waits for the pictures. Glance 1.1.1 composes on the **main thread** and
  the painting is part of composing; `updateAll` only starts that, and its log line times
  the start. Measured on 2026-12-23: a chart takes 6 ms, the first in a process up to
  101 ms, and the longest composition held the main thread for 153 ms, less than half of
  it painting. It is left there because Glance composes there whatever the pictures cost,
  and a composition that waited for its picture would first show the widget without one.
- A repaint whose inputs have not changed draws what is already on the launcher, and
  §8's triggers overlap enough that half of them are that: a save syncs, a sync backs
  up, each asks for a repaint, and one run showed six full repaints inside twelve
  seconds. `WidgetData.fingerprint()` is what `updateAll` compares, and it is trusted
  for ten seconds and never across a process, so a fingerprint that missed something
  costs a few seconds of staleness rather than the open-ended kind. The day is in it
  for exactly that reason, and `WidgetFingerprintTest` pins the day, the readings,
  the plan, the unit, the theme, the entitlement, and the status colour turning while
  nothing is logged.
- An `AdView` has three lifecycle calls and the app was making none of them.
  `pause()`, `resume()` and `destroy()` are not optional on that API: an unpaused
  banner goes on running — its WebView, its refresh timer, its binding to the Play
  services ads process — for as long as the view exists, whether or not anybody is
  looking. That is the shape of what PLAN/05 recorded: `MainActivity` STOPPED, then
  RESTARTED and RESUMED four seconds later with nobody touching the device, with
  "BoundBrokerSvc onUnbind com.google.android.gms.ads.service.START" a second
  before it. That signature never reproduced afterwards and so was never pinned on
  the SDK — but the banner now follows the activity and is destroyed with the
  composition, and `MobileAds.initialize` runs on IO, called by the first banner and by
  nothing else. From `Application.onCreate` it also ran for people who had paid, whose
  privacy policy says that the SDK has nothing to send. `E2eTestBase.backgroundApp` asserts the app is
  not in the foreground after its pause, so every scenario that ever leaves the app
  is now a test of this.
- No ad before the reader was asked, and nobody is asked who would see no ad. `AdConsent`
  holds what Google's UMP says, and `bannerDue` in `AppNav` is the gate for all of it: the
  question, the banner and the row in Settings. The gate needs Play's answer (`owned`), not
  only the stored unlock: on a new phone an owner looks like anybody else until Play has
  spoken. The scenarios run with `StandInConsent`, since a machine in Europe would meet the
  real form.
- Google's own two calls for the form are the documented ones and the wrong ones here.
  `loadAndShowConsentFormIfRequired` shows it whenever it is ready, over whatever is open by
  then. `showPrivacyOptionsForm` shows one it fetched when the app started, and the page in
  that can have died since: an invisible window that Back does not close. `AdConsent.open`
  fetches a fresh form for both, and `Ump` builds the screen again when a page dies while it
  is up; `ads-google-form` kills a real one. It finds the buttons through the page and not
  through UiAutomator, to which the WebView of Android 13 is an empty box. UMP 4.0.0 is
  declared by hand, because the 3.2.0 that the ads library brings takes the app down with
  its WebView.
- `canRequestAds()` alone decides whether an ad may be asked for: with no message published
  in AdMob the update *fails* (code 3) and the answer is still yes. Until the server was heard
  in this run only an answer the reader gave counts (`AdConsent.adsAllowed`), because "nothing
  to ask" may have been said in another country.
  It is yes after a refusal too, and the banner stays: Google serves limited ads at most after
  a full one. That is the owner's decision and what the privacy policy says, so do not hide it.
- Google draws nothing in a place narrower than the 320 dp of its banner, and on a 320 dp
  phone the padding left it 288. `AdBanner` therefore takes its own width
  (`requiredSize`), and Home offers no place at all in a window narrower than the banner.
- The banner asks for 320x50, as §10 has it, and which picture comes back is Google's
  choice. The test creative names its own size, and it has said "468x60" both before and
  after `AdView` was given `WRAP_CONTENT`: Compose hands the view its exact 320x50 box
  either way, so a wide picture with a black bar above and below is not a layout bug here.
- Widgets do not keep private copies of `Format`'s rules, and the one that did
  proved why. `aheadChipLabel` in `WeightWidgets.kt` carried the comment "Mirrors
  Format.aheadChip" and drifted the moment a reached plan started being measured
  against its goal: the app read "+0.3 vs goal" and the 4x4 read "+0.3 vs plan"
  about the same morning. The widget calls `Format.aheadChip` now.
- With the theme on System a widget is sent in light and dark together (`WidgetLook`),
  from Android 12 on, because the app is usually closed when the phone turns dark. Text,
  backgrounds and pictures all have to be pairs: take colours from `look.colour { }` and
  pictures from `Picture`, never from one palette. `PhoneLook.now` is what redraws a
  live widget for a new text size.
- The gallery shows the real widgets (`WidgetPreview`), so there is no second drawing to
  keep in step. It composes them on the main thread, where Glance composes the placed
  ones too. On another one Glance tells Compose of its changes from there, and that can
  meet an animation the main thread is just changing, which ends the app
  ("IndexOutOfBounds" in `Transition`). It was seen once in all the runs there have
  been, so `widget-gallery` holds the thread and not the crash. The pictures in the
  launcher's own list are painted by the widgets as well. After a change to how a widget
  looks run `e2e/widget_previews.py`, or `widget-previews` fails.
- There is one overlay slot, so a dialog opened from a sheet *replaces* it, and
  dismissing that dialog therefore threw the sheet away too. Somebody who tapped the bin
  on the edit sheet, read what deleting would cost and decided against it lost the
  screen they were on — a strange answer to "keep it". `AppViewModel.keepEntry` reopens
  the sheet rather than clearing the slot, with the figure it stood at
  (`ConfirmDeleteEntry.figureKg`); anything else that stacks an overlay on an overlay
  needs the same. `back` in `AppNav` is the one way out for the button, the dark area
  and system back.
- A screen that is finished with is not left under the next one. The plan editor hands
  over to the Plan *tab*, and the Health Connect step is replaced by Background sync;
  pushed on top instead, back returned to a form that was already saved. The welcome
  runs on a stack without Home in it, and `pastWelcome` asks the stack:
  `onboardingComplete` is written before the last permission dialog opens, so by the
  time it answers the setting lies. Neither ending shows before that either
  (`hc-ending-waits`).
- Android builds the screen again on a change of theme or font size. The view model and the
  back stack survive that and `remember` does not: a flag beside the stack that said "not
  started yet" sent the second step of the welcome back to the first. What somebody has
  typed or stepped to is `rememberSaveable`. `welcome-survives` walks it. On a sheet that
  state sits under `key(viewModel.overlaySession)`: the overlay dies with the process and the
  saved state does not, so the next edit sheet opened on another day's weight and saved it.
  The back stack is also null for a moment after a rebuild, and that is not a destination.
- Back is `leave(route)`, never a bare `popBackStack()`. A screen can be tapped while it
  fades out, and the second pop took the one underneath as well. `back-twice` is the test.
- Whatever waited for a server or for Health Connect looks again before it writes.
  "Delete all data" during a token refresh signed the account back in on an empty phone,
  during an upload it let that phone replace the cloud copy, and during a restore
  everything came back. `BackupService.cuts` counts the times the tie to the cloud copy
  was cut, because "is this account signed in" is true again as soon as somebody signs
  back in. What is stored about the copy is written through `ifStillTied`, which checks
  that count. `delete-during-upload` and `delete-during-restore` hold the stand-in
  server's answers back to walk it.
- Deleting a day is not just removing a row: §4 writes a tombstone, so the day is
  held empty against the next sync until it is logged by hand again. It used to be
  one tap on a bin icon with a toast saying "Entry removed" — irreversible, with a
  lasting effect nothing on screen mentioned. It asks first now, and the sentence
  says both halves. `history-delete-tombstone` walks the whole rule: delete a day
  Health Connect holds, sync, find it still empty, log it by hand, find it back as
  MANUAL.
- A locked widget is a layout like any other, and for a long time it was not one: a
  centred "Widgets locked · Tap to unlock" on every size, which is a 4x4 of nothing
  and what makes somebody remove the widget rather than buy it. It keeps the widget's
  shape now — today's weight, which is free on the home screen anyway, the goal beside
  it where there is room, and one line naming what the unlock buys — and it carries
  nothing §8 sells and no status colour, because §6's amber belongs to a plan being
  tracked rather than to an advertisement. `widgets-locked` reads that off the
  launcher's own pixels.
- Locked, no plan and plan over are one layout, `BriefLayout`, in the type sizes of the
  widget they stand in for (`BriefDesign`). Where two lines will not fit, the weight and
  the note share one row, as two `Text`s and not as "79.2 kg · Unlock", because that
  separator is one of the glyphs `Speech.readsAsSymbols` refuses.
- Bottom-bar tabs do not save and restore a back stack each. `popUpTo(start) {
  saveState = true }` with `restoreState = true` is the standard recipe and the
  wrong one here: Widgets is pushed on top of Settings, so popping to Home saved
  that pair and the next tap on Settings restored it, opening Widgets instead.
  The bar also calls `systemGestureExclusion`, or the back-swipe strip at the
  screen edge eats taps on the leftmost tab.
- `domain/ChartFrame.kt` decides which days a chart shows and on what scale, for the
  home chart and the widget sparklines alike. The whole plan (`ChartRange.PLAN`) runs
  from two days before the start to the target date, extended when today has run past
  it, while `bounds` still reaches back past the plan's first day, so pre-plan history
  is a pan away rather than gone. That window is fixed, so the mark on today is the
  thing that moves. It opened on the road ahead once, today at the left edge, and the
  drawing was the same every morning because the window walked along with the day.
- A chart opens on the whole plan only while the whole plan can be read. From 30 kg away
  the 0.6 kg band is two pixels tall and the readings are a smear along the plan line,
  so nobody could see whether they were ahead. `ChartFrame.opening` therefore picks the
  plan up to `LEGIBLE_KG` (12 kg), and not in the first quarter of a plan longer than
  half a year; otherwise the last 90 days, or 30 where 90 would cover more than those 12
  kg as well. Nor on more days than `readableDays` allows, one dp a day. The widgets are
  given the phone's width for that and not their cell's, or the two would open on
  different days. Once a plan is over its rate counts no more, only what the 90 days
  hold. Every range reaches back to the last reading. `stats` is null without a plan:
  day 0 is then the first reading and the scale at least 1 kg. A widget cannot be
  panned, so that window is the only one it has. An undated goal has no day to be out of
  view on and is left off the scale by weight instead. A dated goal is on the scale from
  its day onwards, not only while that day is in view: the plan line runs on at the
  goal, and "further on" is wrong once it has gone by. A window past that day has no
  ring, and names the goal in the gutter and not on the plot. The trend is on the scale
  as far as it is drawn (`ChartFrame.trendLine`), because ahead of a loss plan it is the
  lowest line there is. `ChartWindowTest` pins the rule in the figure it protects:
  whatever a plan opens on, the band is at least a fifteenth of the plot's height.
  `e2e/chart_matrix.py` draws 43 histories, from one weight to three years, as the app
  and both widgets would, on one sheet in under a minute. Look at it after any change to
  a chart.
- Neither chart draws a reading dated after today, and `ChartFrame.readings` is the
  only list they draw from. The home chart used to stop its window at today but keep
  the row, which pulled a line across the plot towards 2036.
- How far past the plan either drawing reaches for the trend's landing is one rule,
  `ChartScale.framedEnd`, and it has to be, or the two disagree about the same
  morning. They did: a widget cannot be panned, so it stretched its window to
  whatever day the projection landed on, while the home chart framed the plan and
  let the dotted line run off its right edge — the launcher named 07-21 as the
  finish on a morning the app named no date at all. Neither rule was right alone. A
  landing a few days past the target is the answer to "will I make it" and belongs
  on both; a landing months out is a warning the plan card already gives in words,
  and reaching for it squashes the plan into the left of the plot. So a chart
  reaches to the landing while it is within three weeks of the plan's end and never
  further past that end than the plan is long — the plan keeps at least half the
  picture — and past that both stay on the plan and let the trend run off the edge.
  `LandingFrameTest` walks a plan morning by morning and asserts the two surfaces
  frame it or drop it together, which is the property; `ChartScaleTest` pins the
  rule itself. The frame therefore does follow the landing day by day while it is
  in reach, and snaps back to the plan on the morning it goes out of reach: that is
  the right edge only, and the left edge is still the plan's first day, which is
  what makes today's marker the thing that moves. The landing's dot sits at the goal's
  weight, not on the axis: on a gain plan the goal is at the top of the plot.
- A type size is judged in dp, never in the pixels it was computed from. The ring's
  caption gate read `captionPaint.textSize >= 7f` against a size derived from the
  bitmap's pixel width, so the threshold moved with the screen — kept at 3x where it
  should have been dropped, dropped at 1.5x where it should have been kept. Multiply
  the dp figure by the bitmap's own scale (`render.scale`, not the display density,
  which `Render`'s pixel budget may undercut).
- Under the axis there are two rows for dates: the landings take the first and the
  calendar the one below, or the only one when no landing is in view. Today is placed
  before anything else, in the calendar's row, and is always named; then the trend's
  landing, the target date, the calendar (`dateLabels`). A widget takes the second row
  only when a day of the plan would lose its date without it. Over 330 days the dates
  carry their year. A row with no room left below the axis is not offered at all: the
  widget's strip may only have room for one, the figures in it are sp, and a Canvas does
  not clip. A day is named once, on both charts: the trend can land on the target date,
  and the calendar can fall on a landing, and each printed the same date twice in two
  colours, one row under the other. The trend's landing goes first and is the label
  kept, because it carries the dot that would otherwise sit on the axis unexplained.
- What a chart shows is decided outside the drawing: `ChartFrame` has the days, the
  lines and the scale, `ChartLabels.kt` the places of all texts, `Format.against` the
  words and colour of the card over a held finger, `Format.actualLine` the legend.
  `ChartPainter` places everything once per size and then only draws, so a finger on the
  chart measures nothing again. The chosen range is `rememberSaveable`, a pinch is not.
- Widgets is reached two ways and they are not the same navigation. From the Settings
  row it is a drill-down (`navigateSingle`), so back returns to Settings. From an
  intent — a widget's own tap, the paywall — it is a bar-carrying screen arriving
  from outside, so it goes through `navigateTab` like Home does: pushed instead, back
  went to whatever screen the app was last left on, and the same gallery was a
  different screen depending on how it was opened.
- Background work is two jobs, and only one of them needs a grant. `HealthSyncWorker`
  reads Health Connect every 30 minutes, and is queued only while both switches are on
  and both permissions are there. `HealthSyncWorker.reconcile` is the way to queue or
  cancel it. Nobody tells the app that a permission was taken back, so every run asks
  and ends the job itself; `PlanRefreshWorker` redraws every hour, needs nothing, and is
  enabled for everybody at process start, because what it refreshes is `PlanMath`
  against today's date rather than anybody's data. It re-arms `DayChange` as it goes,
  which is the only thing that repairs a missed midnight. Both use
  `ExistingPeriodicWorkPolicy.UPDATE` with an initial delay well under their period: the
  jobs are re-asserted on every process start, so a delay of a whole period can be
  pushed out for ever on a phone that is picked up often. Renaming a worker is not
  enough to retire it — unique work is addressed by name, so `HealthSyncWorker.enable`
  also cancels `daily-health-sync` by name.
- How the sync stands has one answer, `HealthState.syncOnOpen` and `syncInBackground`. A
  switch says only what somebody wanted, and a permission only what is allowed. No
  permission counts as missing before Health Connect has replied once (`answered`).
- Android asks for a health permission twice and then answers "no" without showing
  anything. The page therefore says what is missing and opens Health Connect, and a
  grant given there counts as the answer (`rememberHealthRequest`). A refusal changes no
  switch.
- The first settings come from `WeightRepository.firstSettings()`, never from a bare
  `SettingsRow()`, because the unit follows the phone's region (`FirstUnit`). `resetApp`
  puts scenarios on kilograms; `newInstall()` is the real first start.
- Deleting a day deletes this app's own Health Connect record (`weight-<date>`). It
  needs the write permission and not the in-app switch, and where the entry came from
  settles nothing: after a new installation the app's own record comes back as one from
  Health Connect. "Delete all data" leaves Health Connect alone.
- Whether today is answered is a claim about the *user*, not about the database. Sync
  fills gaps with whatever Health Connect holds, so `Format.loggedByHandToday` is the
  rule: only a MANUAL entry is the user's own answer. With one, no card is posted,
  neither the daily nor a snoozed one: `Reminder.post` is the one gate, and
  `Reminder.answered` also cancels a waiting snooze. A synced weight is attributed
  ("Health Connect has 79.2 kg for today") and keeps the inline Log field, so the real
  number can go in over it. The in-app preview shows the next card that will really come
  (`ReminderSchedule.nextCardDay`), not the card of this moment.
- What the reminder's receiver records is the trigger that was delivered, not the day it
  arrived. Android may hold a 23:30 alarm until 00:20, and by then the day is another
  one: taken for the new day's, the alarm is armed again in the past and fires every few
  seconds. A trigger already delivered is never armed again. The snooze is stored beside
  it, because a restart takes every alarm with it.
- The reminder's channel is silent, so Android shows the card closed, with one line.
  That line is `Format.reminderLine`: the plan's number, the weight, and only then the word
  that says when the weight is from, because the end is what a narrow phone cuts. Android
  13 at 360 dp has room for about 25 characters, less than the versions after it, and
  `FormatReminderTest` holds that both numbers are said by then. `reminderBody` is the
  opened card.
- The confirmation after an inline reply stands in the reminder's place, under the same
  id, and carries the day it confirms (`EXTRA_CONFIRMS`). `Reminder.refreshIfShowing`
  leaves it alone while that entry stands. Taken for a reminder, "Logged 79.2 kg" was back
  to asking to be snoozed within the hour.
- A plan is not started until today has a weight. §3 pins startDate and startKg at
  creation, so the whole plan line hangs off what the user weighs that day; from a
  reading taken last week the line is drawn through a number that is no longer true and
  day one can already be behind. `PlanMath.startWeightNeed` is the gate and
  `Overlay.StartPlan` carries the draft to the dialog that answers it. A synced weight
  is CONFIRM_SYNCED, not READY, for the same reason the reminder does not claim it.
  `AppViewModel.startPlan` writes the confirmed weight as today's entry *and* as the
  plan's origin, so the two cannot disagree; `savePlan` remains the edit path and leaves
  a running plan's origin alone. A weight on the other side of the goal turns the plan
  round. `PlanDraft.startFrom` says what a weight comes to: a new plan (turned round or
  not), the old one going on, or a refusal. The dialog shows it for every weight entered
  and `AppViewModel.startPlan` acts on the same answer, so neither has a rule of its
  own. A draft that is `suggested` is worked out again from the weight confirmed;
  without a date it gets one then.
- A finished plan is not a plan to edit. Both endings — the trophy and the missed
  deadline — route to `Routes.PLAN_RESTART`, which is the same screen with `restart =
  true`: a missed or stopped plan supplies the goal to aim at again, a reached one the
  goal after it (`PlanMath.nextGoal`), and everything else begins today. "Start again
  from today" in the editor of a running plan does the same. Reopening the plain editor
  instead kept the old pinned origin, so the next plan's line started at a weight two
  months old and was behind on its first day. The route is an optional argument
  (`planEdit?restart={restart}`) so `Routes.PLAN_EDIT` still names the same destination
  — but `currentRoute` is then the *pattern*, so never compare it to `PLAN_EDIT`.
- An edit keeps the plan's first day, so the new line runs through weeks already lived,
  and some edits are over the moment they are saved: a faster pace can put the end in
  the past, and a much lower goal leaves the last seven days outside its band.
  `PlanMath.overOnceSaved` is the question, asked by the editor on every change, and
  the answer turns "Save plan" into "Start this plan", from today. Without it the app
  accepted the edit and showed "Time is up" or "Plan stopped" as the next screen.
- The start weight follows whatever the plan's first day holds, also when it is
  corrected weeks later or by a sync, but only to where the plan could have been started
  from (`PlanMath.startedFrom`). Moved blindly, 74.8 logged over 75.5 turned a plan down
  to 75.0 into a plan to gain 0.2 kg.
- The dates in the editor are `PlanMath.dateOptions`, one for each of `OFFERED_PACES`.
  Fixed distances from today were all refused for a far goal and months too long for a
  near one.
- `showToast` is for what was done and `showFailure` for what was not: the dot is green
  or amber by that, and a message stays as long as its text takes to read (`Toast`).
- Every colour role of Material is named in `Theme.kt`. One left out is Material's
  lavender, and it shows in the calendar or the reminder's clock first.
- A test that brings the app back as a new process replaces only `AppViewModel` in the
  activity's store. Clearing the whole store also drops what the screens have saved,
  which Android does not do (`cold-start-restored`).
- An ending screen is a takeover, not a layer: Home is still composed underneath it and
  still hit-testable. `Modifier.pane` on their root therefore consumes touches, and what
  is behind an ending, a sheet or a dialog is silent (`silentWhile`). A test cannot find
  a text behind one, so close it first. Without it a tap that missed a button reached
  whatever was behind — and since a lapsed plan puts the same offer on a card down
  there, that included a second copy of the screen's own button.
- Every database migration is replayed in `MigrationTest` against a database the
  older schema really wrote, and the rows are read back. Room validates the
  resulting schema itself; what it cannot check is whether the data survived, and
  this database holds a diet's whole history. Add a migration to
  `AppDatabase.MIGRATIONS` — the list `get()` applies and the test walks — or it is
  a migration nothing tests.
- A refresh that fails ends the session only when the server says by name that it is over
  (`SupabaseAuth.endsSession`). Any 4xx used to, so "too many requests" signed people out
  and switched their backup off.
- A backup conflict stands until somebody chooses: `backupConflict` is what Settings
  says "Backup paused" from, and "Decide later" only puts the question off until the
  next visit to Account. The toast is for an automatic upload, once per foreign copy,
  and the dialog gives the date and size of both copies without calling either the newer
  one: nobody has checked that. A copy carrying the `uploadId` this phone sent last is
  its own, whatever its time says: the answer to an upload can be lost after the row is
  written. The id outlives a sign-out and a session that ended (`onSignedOut`); only
  "Delete all data" and deleting the account forget it (`forgetCopy`).
- A backup is sent when `BackupPayload.fingerprint` differs from the last one sent, and
  the look before it asks for `updated_at` and `uploadId` only. So the row's time
  (`lastBackupAt`, the one printed) can be weeks old while the copy is complete. For how
  long nobody could tell is `lastGoodAt`, and `Format.accountLine` judges by that one. A
  field added to the payload is part of the fingerprint by itself; bump
  `BackupPayload.VERSION` only when an older app could not do without it.
- Clearing the copy switches the backup off, or the next change puts it back. Whether
  the backup is on is asked with the lock held (`backupIfOn`), because what held the
  lock may have been the clearing.
- A right code signs in, and the password is saved by a second call. The Account screen
  therefore changes its panel only when the whole step is over, and `passwordUnsaved`
  brings the form back when the second half failed. Sign-up saves the password as well:
  for an address that was never verified the server keeps the first one without a word.
- `logout` without a scope ends every session of the account. `signOut` sends
  `scope=local`, a new password `scope=others`.
- `BillingManager.connect` is called on every return to the app and whenever the paywall
  opens, because a connection that failed or dropped stays closed until somebody opens it.
  The library's `enableAutoServiceReconnection` is not the shortcut it looks like: with it
  `isReady` is true for a connection that never opened.
- A purchase that Play has gone a week without listing loses the unlock. That is meant for
  refunds, and Play never says "refunded": the purchase is just not in its list any more. A
  list can also lack one that is paid for, while Play rebuilds it or when it uses another
  account for this app, and somebody locked out by mistake may pay twice. So
  `Unlock.afterPlay` waits for a second such answer a week after the first with none in
  between that had it, and `UnlockTest` walks that. What counts as an answer is
  `BillingManager`'s to say: only a list asked for after Play's server has named the product
  (`conclusive`).
- No emulator can buy anything, so `PurchaseTest` puts `StandInPlay` in the place of the
  library's client (`BillingManager.playForTests`): the connection, the shop, its list, its
  sheet and the acknowledgement, each of which can fail or be late. What it holds outlives
  the app's own client, so a second start finds the purchase as on a phone. It says what
  Google documents and not what Play was seen to do; only a licence tester on a real phone
  shows that the two agree. It answers from several threads in no certain order, as the
  library does, and that is what showed the unlock going without a word.
- What changed is not found by comparing with a reading from the start of the app. Play, or
  the backup in the background, can be first, and then both readings say the same: the
  widgets locked, and backups stopped, without a message. So `BillingManager.takenBack`
  keeps the news until somebody reads it, the settings' own `signedInEmail` tells that
  somebody was signed in, and the paywall asks whether it is open over a paid unlock, not
  whether one has just come. `refund-told-late`, `session-ended-closed` and
  `purchase-pending-closed` hold the three.
- Every account scenario runs against `StandInServer`, a server on the phone itself
  (`SupabaseClient.urlForTests`, plain http to 127.0.0.1 in debug only). It keeps
  accounts, sessions and one backup each, honours logout scopes and `select=`, and lists
  what it was asked with the bytes both ways (`asked`). It can refuse, lose or hold back
  an answer, which the real one cannot be asked to do.
- A stand-in repeats what the app believes. A sign-up with a taken address has two answers,
  depending on a setting of the project, and both the app and the stand-in knew only one
  (`hidesAccounts` is the switch). So run `e2e/local_server.py` after a change to
  `supabase/` or to what the app asks the server: it starts Supabase itself from that
  folder, in Docker and for this machine only, reads the codes out of the delivered mails
  (`verify_backend.py`), runs the scenarios that a real server can answer
  (`run.py --real-server`), and removes all of it.
- What a server's failure is called has one place: `SupabaseAuth.words` by its code and
  `SupabaseClient.Response.trouble` by its status. The number goes to the log and never on
  the screen.
- Whether a phone can read health data in the background is asked of Health
  Connect (`HealthConnectFeatures.getFeatureStatus`), never inferred from
  `SDK_INT`. The feature ships in the Health Connect module, not the platform: its
  version map puts it at API 34 with U extension 13, so an Android 14 phone with an
  updated module has it. The SDK check survives only as `backgroundReadLikely`, the
  guess used for the frame before the real answer arrives.
- An overlay is dismissed on the write it was for, not after everything that follows it.
  `saveWeight` used to write to Health Connect and redraw every widget before closing
  the log sheet, so a tap on Save left the keypad standing, number typed, for as long as
  Glance took — long enough to read as a tap that had not landed, and long enough for
  two of the fifteen-day scenario's photographs to catch it. Editing, deleting and
  starting a plan follow the same order. The message is the one thing that still waits,
  because it can say the widgets are updated. It goes through `confirm`, which says
  nothing once another sheet or question is open: it would lie on its buttons. So does
  whatever waited for a server and went well. An ending drops the message it kept back.
  The questions of the Account screen are not overlays. The screen says that one is open
  (`questionOpened`), and the call that answers it says that it is over
  (`questionAnswered`): left to the next frame, a quick server had answered first and
  nothing was said.
- A sheet or dialog is given what is open (`OverScreen(open = …)`) and not a boolean: it
  draws the last thing that was open until it is gone, and takes no taps on the way. In
  `AppNav` the content reads `state` from `Shown`, not from outside, or the save that
  closes a sheet rewrites its words first.
- The day of the log sheet is null for today, so that a sheet open over midnight moves
  on. It belongs to one opening of the sheet (`Overlay.LogSheet` is a new one each
  time): the reminder tapped while the sheet stood on another day used to save this
  morning's weight to that day. What a day has already and which figure looks like a
  slip is `DayLog`; the sentence is `Format.logHint`. A past day never answers today's
  reminder.
- A control that reaches out of its line (`Modifier.onItsLine`) needs that room inside
  its own row. Where it sticks out over the padding of a scrolling column,
  `performScrollTo` in a test never ends.
- A weight is typed or stepped in one place, `KeypadEntry` and `WeightInput`
  (`WeightPad.kt`), on the log sheet, the edit sheet, the plan editor and the start
  dialog. What they hand on is kilograms: `saveWeight(kg, date)` never sees the text.
- A widget is pinned by the launcher's dialog, and the dialog takes a moment. The
  E2E placement helper polled for its button by label with the gallery's own "Add
  to home screen" among the candidates, and until the dialog was up that button
  was still on screen underneath and matched first — so the launcher was asked
  twice, and a second ring sat beside the first through the rest of
  `temporal-widgets`. In one run the copy kept the colour it was pinned with, and
  the pixel count read it as a widget that had not noticed the day.
  `tapSystemButton` now skips anything drawn by this package. Whether it
  arrived is `placed(kind)`, asked of `AppWidgetManager`: `dumpsys appwidget` names every
  provider installed, so a search in it passed on an empty launcher.
- The margin within `BEHIND_THRESHOLD_KG` of the line, on either side, is not a
  verdict. It prints as 0.0, and every sentence built around it — the reminder's
  "You're 0.0 kg behind plan.", the home card's "0.0 kg behind" in green — was the
  wrong word over a number that says nothing; a well-run fortnight read that way
  ten mornings out of fourteen. `PlanStats.onPlan` is the rule and every surface
  prints "on plan" from it. A finished plan's note is the other copy that has to
  follow the ending: "edit the plan" on a missed plan is exactly the path the
  new-plan card replaces, and a reached plan is not compared to a pace it beat.
  The Plan screen's header action follows it too — "New plan" on a finished
  plan, into the restart flow, never the plain editor — its rates read "—" on a
  reached plan, and its note carries the out-of-reach caveat when the catch-up
  rate has run away, because that screen prints the rate as a weight only and
  had no way to say what the home screen's energy line says.
- The morning card passes no verdict at all. §9's reminder arrives before the scale
  and compares yesterday's weight with *today's* target, which is always one day's
  step lower — so a seven-day plan at 0.14 kg a day read "You're 0.1 kg behind
  plan." on all seven mornings, including the ones after a day that ended exactly on
  the line, and the fortnight read that way on five of fourteen. It is not wrong,
  which is what makes it worse: the only thing being judged is the calendar. Before
  the weigh-in the card states the two numbers — "Today's target is 81.7 kg.
  Yesterday you were 81.8 kg." — and the difference is the reader's to make. The
  verdict comes back the moment there is something to judge: a reading from today,
  or a reading older than yesterday, where the drift itself is the news. That last
  is what `temporal-reminder` pins on day 71 off a reading from day 56.
- Google Password Manager's save-password sheet is a GMS window that outlives the
  app: after the sign-up scenario it stayed on screen into the next one, where a
  back press dismissed the sheet instead of leaving the Account screen, and the
  backup scenario failed only when it ran after sign-up. `e2e/run.py` switches the
  emulator's autofill service off at the start of every run. When a scenario
  fails on a tap that "has no node", `device.dumpWindowHierarchy` before the tap
  says whose window is really on top.

## Testing on a device

The debug build carries a fixture loader (`DebugSeedReceiver`) — see the README
for the `adb` invocations. It is debug-only and must stay that way.

Verify UI changes on a real emulator rather than from previews; every bug in the
list above was invisible in code and obvious in a screenshot.

Anything that depends on the date is tested by moving the emulator's clock, not by
injecting a fake one: `DeviceClock` in the E2E sources drives `cmd alarm set-time`,
which is the path Settings itself takes, so alarms really fire and `TIME_SET` really
reaches the app. `DeviceClock.flyTo` changes the time zone the same way. `TemporalTest`
seeds on 2026-08-27 — which makes the fixture the section 5 worked example to the day —
and then only travels. The clock is always given back, in `E2eTestBase.ending` and again
in `run.py`. That rule also photographs a test that failed, before it closes the app, and
leaves a note where an `assumeTrue` ended one: to JUnit that is a test that passed, to
`run.py` one that failed.

Taking a permission back kills the app, and the test with it. `as_installed` in
`e2e/device.py` therefore takes the health permissions back before each scenario, and
"permission gone" is tested as one that is not there. The Compose rule drives the app's
frame clock: while a test waits on UiAutomator alone no `LaunchedEffect` runs, so pump
Compose in the wait.

A scenario runs in the app's process and ends with it. What must survive the end of the
process, a restart of the phone or R8 is tested from outside: the module `outside/`, run
by `e2e/outside.py`. It sees texts and descriptions only, and no test tags. A new screen
or anything read by reflection belongs in its `FirstDayTest`, because a class that R8
takes away is missing in no other build. Run it after renaming a button: nothing else
knows its texts.

## Configuration

`app/src/main/res/values/config.xml` holds the Play product ID and the Supabase URL and
publishable key. Values may be empty or placeholder; the app degrades gracefully and
says so rather than failing. The Supabase project lives in `supabase/` (schema
migrations, auth config, one edge function); `e2e/check_config.py` holds the limits, the
lifetime of a code and the grants without a server, `e2e/verify_backend.py` proves the
backend contract against a real one, which `e2e/local_server.py` starts from that
folder, and `secrets/` (never committed) holds the admin secret the E2E tooling uses.
The real AdMob IDs live in `secrets/admob.env` (`APP_ID` into the manifest placeholder,
`AD_ID` into the release `BuildConfig`); debug builds and checkouts without that file
use Google's public test values. Do not commit real credentials.

## Copy

Section 12: warm but factual. Numbers do the encouraging; the app never
congratulates or scolds. Dates are ISO, the clock is 24-hour. When adding a
string, check the prototype for existing wording before inventing new wording.

One figure, one name, wherever it is printed. `PlanStats.projectedFinish` had
three — Home's "On pace", the Plan screen's "At current pace" and the 4x4's
"Finish" — so the same date on the launcher and in the app read as three
different answers. The label is `Format.ON_PACE` now and every surface prints
that constant rather than its own string.

The launcher is what decides how long such a label may be. A widget tile is a
third of the cell with `maxLines = 1`, and a phrase that does not fit there is a
phrase the widget keeps a private word for, which is how the three names started.
"On pace" is seven characters, exactly what the "Per day" beside it already
spends, and `FormatPlanCopyTest` pins the length as well as the words.
