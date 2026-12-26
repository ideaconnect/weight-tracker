# Weight Tracker

Following one body weight towards one goal, a day at a time.

## Language

**Plan**:
A goal weight, the day and weight it starts from, and either a target date, a weekly pace, or no deadline.
_Avoid_: goal (that is only the weight), diet

**Plan line**:
The straight line from a plan's start weight to its goal, which says what weight each day asks for.
_Avoid_: target line, ideal line

**Band**:
The 0.6 kg on either side of the plan line inside which a weight counts as following the plan.
_Avoid_: tolerance, margin

**Running**:
The state of a plan that still asks something of today.
_Avoid_: active

**Stopped**:
The state of a plan whose reader has been outside the band, on the wrong side, for seven days in a row. A weight back inside the band makes it running again.
_Avoid_: failed, paused, lapsed

**Reached**:
The state of a plan whose goal has been met once, for good. What follows is holding the goal, for as long as the weight is no more than 0.6 kg over it.
_Avoid_: completed, finished

**Missed**:
The state of a plan whose target date went by, still followed, without the goal being met.
_Avoid_: failed, expired

**Suggested plan**:
The plan offered in place of a stopped one: the same goal, from today's weight, at a pace the reader has shown they can keep.
_Avoid_: recovery plan, new goal

**Next goal**:
The goal offered after a reached one: 2 kg or 5 lb further the same way.
_Avoid_: suggested plan (that is for a stopped one)

**Backup**:
The one copy of a person's weights, deleted days, plan and unit that their account holds. A new one replaces it whole.
_Avoid_: sync, cloud save
