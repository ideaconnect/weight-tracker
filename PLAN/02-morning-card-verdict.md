# 02 · The morning card's verdict on a steep plan

**Status:** open · **Effort:** small · **Priority:** high

## What was seen

On the seven-day arc (82.0 kg to 81.0 kg in seven days, 0.14 kg a day) the
reminder before the weigh-in read "You're 0.1 kg behind plan. Yesterday you
were 81.8 kg." on every one of the seven mornings, including the mornings
after a day that ended exactly on the line. The fortnight (also 0.14 kg a day)
read that way on five of fourteen. The card compares yesterday's weight with
today's target, and today's target is always one day's step lower, so any plan
steeper than the 0.05 kg threshold scolds every morning before the person has
stepped on the scale. Section 12 says the app never scolds and numbers do the
encouraging.

The comparison is deliberate in one respect: `temporal-reminder` pins that a
card on day 71, off a reading from day 56, says "behind", because the drift
while nobody logs is information. Keep that.

## Where it lives

- `app/src/main/kotlin/tech/idct/weighttracker/ui/Format.kt`:
  `reminderBody` (the "You're X ahead/behind plan." branch, after `onPlan`)
  and `lastWeighIn` ("Yesterday you were …" / "Last logged … on …").
- `app/src/test/kotlin/tech/idct/weighttracker/ui/FormatReminderTest.kt`
  pins every sentence; `assertMorningCard` in
  `app/src/androidTest/kotlin/tech/idct/weighttracker/e2e/TemporalTest.kt`
  spells out the expected card on every simulated morning.
- The reminder scenario `temporal-reminder` asserts the day-58, day-59 and
  day-71 texts verbatim.

## Options

1. **State the facts, no verdict, when the last reading is yesterday's.**
   "Today's target is 81.7 kg. Yesterday you were 81.8 kg." The person sees
   both numbers and the difference is theirs to read. When the last reading is
   older than yesterday, keep the verdict, because then the drift is the news:
   "You're 0.3 kg behind plan. Last logged 79.2 kg on 2026-08-27."
   Recommended: it fits section 12 and keeps `temporal-reminder` meaningful.
2. **Judge yesterday's reading against yesterday's line.** "You're on plan.
   Yesterday you were 81.8 kg." Truthful about where the person stood, but
   the same reading then gets two verdicts, one on the card and another on
   Home a minute later against today's target.
3. **Widen the threshold on the card to one day's plan step.** Hides the
   problem for steep plans and blurs the meaning of "behind".

## Tasks

- [ ] Decide between options 1 and 2 (1 is recommended) and write the new
      sentence(s) in `Format.reminderBody`; keep `lastWeighIn` as the second
      sentence.
- [ ] `FormatReminderTest`: rewrite the "logged yesterday" cases for the new
      wording; add a steep-plan case (82.0 to 81.0 over seven days, yesterday
      81.8, today day 2) and a stale-reading case that still says "behind".
- [ ] `TemporalTest.assertMorningCard`: update the expected text builder.
- [ ] `temporal-reminder` and `reminder-synced-weight`: update the verbatim
      expectations for the day-58 and day-59 cards, which are "yesterday"
      cards; day 71 keeps its verdict.
- [ ] Reminder preview in `ReminderScreen.kt` reads `Format.reminderBody`
      too; confirm it shows the new sentence.
- [ ] Run `temporal-reminder`, `reminder-synced-weight`, `reminder-screen`,
      `seven-days-reached`, `seven-days-missed`.
- [ ] CHANGELOG; CLAUDE.md gets a line next to the "on plan" rule saying what
      the pre-weigh-in card says and why.

## Acceptance

- A plan followed to the gram never produces a "behind" card before the
  weigh-in.
- A card built from a reading older than yesterday still says how far the
  person has drifted.
