# 11 · The chart announces its verdict

**Status:** done (2026-09-08) · **Effort:** small · **Priority:** low

## What was seen

The chart's content description names the window and today ("… today
2026-07-08"), which `temporal-chart` reads back to prove the frame stays put
while the marker moves. It does not say what the colour says: ahead, behind or
on plan, and by how much. A screen-reader user gets the dates and none of the
status.

## Where it lives

- `app/src/main/kotlin/tech/idct/weighttracker/ui/chart/WeightChart.kt`:
  `windowDescription` set through `Modifier.semantics { contentDescription }`
  around line 233; `ChartFrame` parsing of that description in
  `TemporalTest.chartFrame()`.
- `ui/Format.kt`: `aheadLine` already produces "0.1 kg ahead", "On plan",
  "0.4 kg behind", "Starts from today".
- The widgets have no accessibility text beyond their views' own; Glance
  `Text` is read as is, so the 4x2's "−0.4 / 7d" is read as symbols.

## Tasks

- [x] Append the verdict to the chart's description. It is
      `Format.planVerdict`, a clause beside `Format.aheadLine` rather than
      `aheadLine` itself: a label has room a description does not, and the
      description also names the two endings, which `aheadLine` has no branch
      for. Both read the same `PlanStats` fields and a unit test pins that they
      agree state for state. The whole sentence moved into
      `Format.chartDescription` so the widgets could use it too.
- [x] Keep the existing prefix intact so `TemporalTest.chartFrame()` still
      parses; extend `ChartFrame` with the verdict and assert it in
      `temporal-chart` on day 57 (ahead), day 71 (behind) and day 160, where
      the ending is named rather than the margin.
- [x] Widgets: the 4x2 header's week change, goal and energy figure, the
      chip on the 4x4, the bare percentages on the bar and both lock-screen
      glances, the bar's unlabelled start and target weights, and the 4x4's
      per-day and finish tiles.
- [x] **Found while doing it:** three pictures were marked decorative and said
      nothing. The 2x2 ring's percentage is painted into its bitmap and appears
      nowhere else on the widget; both sparklines are the only place their
      window and status exist. All three now carry a description, and the
      widgets take the sparkline's far end from `WidgetPainter.xMaxDays`, newly
      shared with the painter, so the words cannot describe a window the widget
      is not drawing.
- [x] `WidgetSpeechTest`, a new instrumented scenario (`widget-speech`), so
      this cannot rot: it inflates the RemoteViews a launcher is handed and walks
      the tree an accessibility service walks, asserting that nothing written as
      symbols is read as symbols, that the three pictures speak, and that the
      status colour is said out loud on every widget, on track and behind. It
      failed on its first run and found the 2x2's own energy line unguarded.
- [x] Run `temporal-chart`, `chart-frames-the-plan`, `widgets`,
      `widget-charts`, `widgets-behind`, `widget-speech`, and
      `e2e/widget_sizing.py`.
- [x] CHANGELOG, and a "Read aloud" section in CLAUDE.md.

## Found on the way

- The E2E runner decoded `adb` output with the console's codepage, so the first
  failure message quoting the app's own minus sign killed it mid-suite with the
  result already in hand. It reads UTF-8 now (`e2e/run.py`, `sh`).

## Done since (2026-09-09)

- [x] The launcher's own accessibility check. `uiautomator dump` serialises the
      AccessibilityNodeInfo tree — the one TalkBack consumes — and on the real
      launcher the 4x2 and 4x4 report "0.5 kg down over seven days", "goal 75.0
      kg", "about 370 kcal a day deficit needed" and "Weight chart, 2026-07-14 to
      2026-12-13, today 2026-09-09, 0.4 kg ahead of plan". TalkBack was then
      enabled and did speak, but it does not log its utterances at default
      verbosity, so the tree it derives them from is what is pinned rather than
      the audio. The emulator was returned to normal afterwards.
- [x] The app's own screens. The Plan screen's stat rows needed nothing: they are
      label-and-value pairs and read correctly. The other two suspicions were
      right, and an audit of the live accessibility tree found more:
      - a history row announced "09-08, 79.2, minus 0.2, Manual" and is now one
        sentence, `Format.spokenEntry`;
      - the log sheet's backspace key was a control that announced nothing;
      - Home carried the same symbol problem as the widgets had — the chip, the
        energy line, the weekly change, the percentage, the daily rate and the
        weekly pace;
      - so did the chart's legend and gesture hint, the log sheet's timestamp,
        and the Settings footer.
- [x] `ScreenSpeechTest`, a new scenario (`screen-speech`), walking the merged
      semantics tree of Home, History, Plan, Settings and the log sheet on the
      same rule the widgets follow, now shared as `Speech.readsAsSymbols`. It
      found the Settings footer on its first run.

## Done since (2026-09-09, second pass)

- [x] The rest of the screens. `ScreenSpeechTest` now walks Home, History, Plan,
      Settings, the log sheet, the reminder screen, the account screen, the widget
      gallery, the plan editor and onboarding. Each round of it found something the
      round before had hidden behind an earlier failure:
      - the widget gallery's "Unlocked · ads off" and its "2×2 · Progress ring"
        size labels;
      - the two reminder switches and the account backup switch, which carried a
        role and a state and no name, so a reader heard "switch, on";
      - the sheet and dialog scrims, which close what they cover and said nothing,
        and a second invisible "control" inside the sheet that existed only to
        swallow taps and is now a gesture rather than a button;
      - the plan editor's stepper, a bare minus glyph;
      - the gallery's previews, which are pictures of widgets and were being read
        out figure by figure; they announce what they are instead.
- [x] Contrast, as a unit test rather than a device one, which makes it exhaustive
      over the palette instead of over whatever a screenshot happened to show.
      `ContrastTest` found the light theme's green at 3.4:1, amber at 3.9:1 and
      white-on-green at 3.6:1, all under WCAG AA. Both tokens are darkened about a
      fifth, keeping the hue; the button is fixed by the same change. The widgets'
      copy of the palette is pinned against the theme's in the same test.
- [x] Touch targets, measured from the semantics tree against §12's 44 dp. The
      height was honoured everywhere and the width was left to the label: the
      chart's chips were 33 dp across and the Plan header's "Edit" 29. History rows
      were 42 dp tall, the Settings segments 41, the steppers 40. The worst was a
      text field, whose 52 dp box answered a tap only on the 18 dp line inside it.
- [x] The range chips say "last 7 days" rather than "7 d".

## Done since (2026-09-09, third pass)

- [x] The Accessibility Test Framework, after all. The earlier reasoning was
      half wrong: `espresso-accessibility` is the wrong artifact for a Compose app,
      because ATF's per-view checks see one `AndroidComposeView` and find nothing.
      The right one is `androidx.compose.ui:ui-test-junit4-accessibility`, which
      bridges ATF to the semantics tree; it resolved from the network and is
      androidTest-only, so it never reaches the shipped APK.
      `AccessibilityChecksTest` attaches it to the Compose rule and walks every
      screen. It finds nothing, which is the answer this pass wanted, with exactly
      one check suppressed and the reason written at the suppression: it asks for
      Material's 48 dp where §12 asks for 44. The app is at 44–46 dp in fourteen
      places; raising the token would move every row, chip, switch and stepper
      against a written contract. **That is a decision for whoever owns the
      specification, and it is the one thing here worth a second opinion.**
- [x] Dynamic type. `e2e/text_scale.py` photographs every screen at 1.0x, 1.3x,
      1.5x and 2.0x and lays them out side by side, mirroring `widget_sizing.py`;
      `TextScaleTest` takes the pictures and asserts only that each screen still
      arrives, which at 2.0x is not nothing. At 2.0x three pairs of text drew over
      each other rather than wrapping — the Plan header's three columns and their
      dates, Home's daily rate against its projected finish, and the log sheet's
      title against its timestamp. All three are `Row` with `SpaceBetween` holding
      two texts; a `FlowRow` wraps instead and lays out identically on one line,
      which was checked by diffing every 1.0x screenshot before and after.

## Done since (2026-09-09, fourth pass)

- [x] The two truncations at 2.0x. Home's weekly pace ended at "Plan asks 0.34…",
      which is the half of the line that says nothing, and the chart's gesture hint
      ended at "pinch to". Both wrap now; 1.0x is unchanged.
- [x] The colours are derived rather than guessed. `e2e/contrast_search.py`
      searches for the colour closest to the designer's own that clears WCAG AA on
      every surface it is written on, minimising CIEDE2000, once with the hue free
      and once with hue and chroma held. The answer is that what already ships is
      as good as it gets:

      | | designer | nearest, hue held | shipped |
      |---|---|---|---|
      | green | `#2E9A5E`, 3.2:1 | `#277C4B`, ΔE 10.73 | `#257A4B`, ΔE 11.53, 4.7:1 |
      | amber | `#A9720F`, 3.7:1 | `#956309`, ΔE 6.44 | `#91620D`, ΔE 7.29, 4.7:1 |

      The shipped pair is within 0.8 ΔE of the optimum, which is below the
      difference an eye can see, and it holds more contrast headroom. Letting the
      hue move instead buys 0.4 ΔE at the cost of a much more saturated green
      (`#027E47`, saturation 0.54 → 0.97), which would change the brand rather
      than rescue it. So the colours stand and the reasoning is on the record.
- [x] Evidence for the 44 dp question, at `e2e/report/touch-target/index.html`:
      every screen built twice, with `WtDimens.touchTarget` the only difference.
      48 dp is modestly roomier and nothing breaks. Choosing it is a one-line
      change and lets `AccessibilityChecksTest`'s single suppression go with it.

## Left for later

- [ ] **A designer's eye on the two colours.** The search above says the shipped
      shades are the nearest readable ones to the originals, which is the best
      answer available without the prototype — `DesignSync` still needs
      `/design-login` run once from an interactive Claude Code session on this
      machine. A designer may still prefer a different direction entirely.
- [ ] **44 dp or 48**, now a decision with pictures rather than an abstraction.

## Acceptance

- TalkBack on the home chart reads the window, today and the verdict in one
  sentence. *Met: `temporal-chart` reads the description back on three days of
  the plan's life and asserts the verdict on each.*
- The widget header reads as words, not symbols. *Met: every figure in the
  headers carries a spoken form, checked in the rendered widgets' own node
  tree.*
