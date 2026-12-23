# 02 · The morning card's verdict on a steep plan

**Status:** done (2026-09-10) · **Effort:** small · **Priority:** high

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

## Decision taken

**Option 1**, as recommended. Before the weigh-in the card states the two numbers
— "Today's target is 81.7 kg. Yesterday you were 81.8 kg." — and the difference
is the reader's to make.

Option 2 was the tempting one and is worse in a way that only shows up a minute
later: judging yesterday's reading against yesterday's line is truthful, but the
same reading then carries two different verdicts, one on the card and another on
Home. Option 3 hides the problem and blurs what "behind" means.

The gate is narrow on purpose. It is not "the card never judges" — it is "the
card does not judge a reading it has had no chance to replace". A reading from
today keeps its verdict, because the scale has spoken; a reading older than
yesterday keeps its verdict, because then the drift is the news rather than the
calendar. That second half is what `temporal-reminder` pins on day 71 off a
reading from day 56, and the ticket asked for it to survive.

## Tasks

- [x] `Format.reminderBody` gains one branch, `pendingWeighIn`, in front of the
      three that carry a verdict. `lastWeighIn` is untouched and still supplies
      the second sentence.
- [x] `FormatReminderTest`: the "logged yesterday" cases rewritten, the pounds
      case with them, and two new ones — a steep plan walked exactly down its own
      line for six mornings, asserting none of them says "behind", and the
      week-old reading that still does.
      `on the line is on plan, not zero behind` had to move to cards that still
      carry a verdict: the rule it pins is real, and after this change the
      pre-weigh-in card is not where it applies.
- [x] `TemporalTest.assertMorningCard` builds the new sentence, off
      `stats.planKgToday` rather than the margin.
- [x] `temporal-reminder`'s day-58 card and the midnight-rebuild card, both
      "yesterday" cards; day 59 and day 71 keep their verdicts, and the comments
      now say why the two differ.
- [x] The preview reads `Format.reminderBody` and follows automatically. Its
      scenario asserts "ahead of plan" and still passes, because the seeded
      fixture has today logged — which is exactly the case that keeps its verdict.
- [x] Ran the five named scenarios, then the whole suite.
- [x] CHANGELOG; CLAUDE.md, next to the "on plan" rule.

## Found while doing it

- **`reminder-inline-log` asserted `contains("of plan")`** to mean "the card carries
  the plan and not only the prompt". That scenario deletes today's entry so the
  inline field shows — which makes its card the *morning* one, the very card this
  ticket changes — so the assertion was checking the shape of a sentence rather than
  the thing it cared about. It looks for "Today's target is " now, with a comment
  saying which card it is holding and why.

## Acceptance

- A plan followed to the gram never produces a "behind" card before the weigh-in.
  *Met: `FormatReminderTest` walks a seven-day plan down its own line morning by
  morning and asserts none of them says it, and the arc's own shade is
  photographed — "Today's target is 81.9 kg. Yesterday you were 82.0 kg."*
- A card built from a reading older than yesterday still says how far the person
  has drifted. *Met: pinned in the unit test and on a real clock by
  `temporal-reminder`, day 59 ahead and day 71 behind, both off day 56's reading.*
