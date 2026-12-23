"""Runs the E2E suite on the connected emulator and writes the report.

    python e2e/run.py                # build, install, run everything
    python e2e/run.py --skip-build   # reuse the APKs already installed
    python e2e/run.py backup restore # just these scenarios
    python e2e/run.py --generated-codes  # as if the mail-capture hook were off

Every scenario is one instrumented test driving the real UI against the real
Supabase project. Screenshots land in e2e/report/screenshots/<scenario>/ and
e2e/report/report.html tells the whole story.
"""

import pathlib
import re
import shutil
import subprocess
import sys
import time

import supa

ROOT = pathlib.Path(__file__).resolve().parents[1]
REPORT = ROOT / "e2e" / "report"
PKG = "tech.idct.weighttracker.debug"
RUNNER = f"{PKG}.test/androidx.test.runner.AndroidJUnitRunner"
DEVICE_SHOTS = f"/storage/emulated/0/Android/data/{PKG}/files/e2e"
# Every account this run creates carries it, so two runs never collide and no
# scenario can read a verification code left behind by an earlier one.
RUN_ID = str(int(time.time()) % 1_000_000)
# --generated-codes runs as though the mail-capture hook did not exist, which is
# how a project holding real users should be configured.
CODE_SOURCE = "generate" if "--generated-codes" in sys.argv else "auto"

SCENARIOS = [
    ("signup", "AccountTest#signup",
     "Create an account in the app, verify it with the emailed 6-digit code, land signed in."),
    ("login", "AccountTest#login",
     "Sign in to an existing account with email and password."),
    ("password-reset", "AccountTest#passwordReset",
     "Forgot password: request a code, set a new password, then prove it by signing in with it."),
    ("password-change", "AccountTest#passwordChange",
     "Change the password while signed in, sign out, sign back in with the new one."),
    ("email-change", "AccountTest#emailChange",
     "Move the account to a new address, verified by a code sent to that address."),
    ("account-removal", "AccountTest#accountRemoval",
     "Delete the account from the app; the server forgets it, the phone keeps its data."),
    ("wrong-password", "AccountErrorsTest#wrongPassword",
     "A wrong password is refused in the app's own words, and the panel that can fix it stays put."),
    ("wrong-code", "AccountErrorsTest#wrongCode",
     "A wrong verification code is rejected, and the real one still works afterwards."),
    ("resend-code", "AccountErrorsTest#resendCode",
     "“Send a new code” really sends a second one, and that one verifies."),
    ("duplicate-signup", "AccountErrorsTest#signUpWithAnAddressThatAlreadyExists",
     "Signing up with an address that already has an account says so, instead of promising a code that never comes."),
    ("backup", "BackupTest#backup",
     "Turn backup on: the seeded entries and the plan appear server-side, and a newly logged weight follows by itself."),
    ("restore", "BackupTest#restore",
     "A fresh phone, the same account: restore brings everything back, then clearing the cloud copy leaves the phone alone."),
    ("backup-conflict", "BackupTest#conflict",
     "A second phone turning backup on is asked which copy to keep, instead of silently overwriting the first phone's history."),
    ("celebration-once", "BackupTest#celebrationDoesNotReplayAfterRestore",
     "Restoring a finished plan onto a new phone does not replay the trophy."),
    ("delete-all-data", "TrackingTest#deleteAllData",
     "Delete all data empties the phone, keeps the purchase, and does not restart onboarding."),
    ("manual-entry", "TrackingTest#manualEntry",
     "Log the first weight by hand; logging again the same day replaces the value."),
    ("migrations", "MigrationTest",
     "Every database migration replayed against a database the older schema really wrote: "
     "the weights, the plan and the settings all come through."),
    ("plan-start-weight", "TrackingTest#startingAPlanAsksForTodaysWeight",
     "A plan is pinned to today's weight, so saving a goal with nothing logged asks for it "
     "first, and the answer becomes both the plan's origin and the chart's first reading."),
    ("plan-start-synced", "TrackingTest#aSyncedWeightIsConfirmedBeforeItBecomesAPlansOrigin",
     "A weight Health Connect supplied for today is offered for confirmation, not taken: "
     "starting from it makes it the user's own entry."),
    ("plan-feasibility", "TrackingTest#aPlanIsGradedWhileItCanStillBeChanged",
     "A plan is graded while it can still be changed: the worked example is a steady pace, "
     "a steeper draft is told so plainly, and one nobody could keep is refused with the "
     "soonest date that would work."),
    ("plan-edit", "TrackingTest#editingAPlanKeepsItsOriginAndAsksNothing",
     "Editing a running plan moves the goal and leaves its pinned origin — and its start "
     "weight — exactly where they were."),
    ("missed-plan", "TrackingTest#missedPlan",
     "A target date that goes by unmet: the app says so once, with the calendar struck out, "
     "and the new plan it offers keeps the original goal and starts from today."),
    ("missed-plan-card", "TrackingTest#aMissedPlanKeepsItsWayForward",
     "Dismissing that ending leaves the same offer on Home and on the Plan screen."),
    ("history-edit", "HistoryTest#editingAnEntryFromTheListMovesEverythingDerivedFromIt",
     "Correct a weight from the History list: the row, the sheet's source sentence, Home's "
     "margin and the snapshot the widgets draw from all follow it."),
    ("history-delete-tombstone", "HistoryTest#aDeletedDayStaysEmptyUntilItIsLoggedByHand",
     "Section 4's tombstone, on screen: deleting a day Health Connect holds asks first and "
     "says what it costs, the day is not refilled by the next sync, and logging it by hand "
     "brings it back as the user's own."),
    ("hc-sync-in", "HealthConnectTest#syncFromHealthConnect",
     "Records written into Health Connect appear after app open; the earliest reading of a day wins."),
    ("hc-sync-out", "HealthConnectTest#syncToHealthConnect",
     "A manually logged weight is written back into Health Connect."),
    ("widgets", "WidgetsTest#multipleWidgets",
     "Place the ring, the bar and both lock-screen glances from the gallery; all four end up on the launcher."),
    ("widgets-behind", "WidgetsTest#widgetsBehindPlan",
     "The same widgets over the behind fixture: every ring, bar and percentage on the launcher turns amber."),
    ("widgets-locked", "WidgetsTest#lockedWidgetsKeepTheirShape",
     "Widgets placed while unlocked, then the entitlement taken away: they keep their shape "
     "and show the free facts - today's weight, the goal, and what the unlock buys - with no "
     "chart, no percentage, no energy figure and, read off the launcher's own pixels, no "
     "status colour."),
    ("widget-charts", "WidgetsTest#chartWidgets",
     "The 4×2 chart and the 4×4 on an empty launcher: both sparklines carry round weights and calendar dates."),
    ("a11y-framework", "AccessibilityChecksTest",
     "Google's Accessibility Test Framework, attached to the Compose rule and run from the "
     "root of the tree on every tap of a walk through every screen: what the app's own rules "
     "do not think to say, evaluated on what was actually rendered."),
    ("screen-speech", "ScreenSpeechTest",
     "Home, History, Plan, Settings and the log sheet, walked through the merged semantics "
     "tree an accessibility service walks: nothing written as symbols is read as symbols, "
     "every control says what it is, and a history row is one sentence."),
    ("widget-speech", "WidgetSpeechTest",
     "Every widget rendered as a launcher would inflate it, then read the way a screen reader "
     "reads it: nothing written as symbols is left to be read as symbols, the ring and both "
     "sparklines say the figures painted into them, and the status colour is said out loud."),
    ("chart-frames-the-plan", "ChartTest#theChartFramesThePlanAndMarksToday",
     "The chart opens on the whole plan, its first day to its target date, with today marked "
     "in the status colour between them — read back from the chart's own axis."),
    ("chart-gestures", "ChartTest#rangesZoomAndPan",
     "The four ranges, a pinch that zooms about the fingers, a two-finger pan, and a scrub — each read back from the chart's own axis."),
    ("on-track", "TrackingTest#onTrack",
     "The sample plan, on schedule: green, and ahead."),
    ("behind", "TrackingTest#behind",
     "The same plan losing too slowly: the status colour turns amber and says behind."),
    ("finish-plan", "TrackingTest#finishPlan",
     "Logging the target weight earns the trophy screen, once."),
    ("reminder-screen", "ReminderTest#reminderScreen",
     "Switch the daily reminder on, pick 21:00 and preview it; the alarm is really armed."),
    ("reminder-synced-weight", "ReminderTest#aSyncedWeightIsNotTheUsersOwnWeighIn",
     "A weight Health Connect supplied for today is named as such rather than reported as "
     "the user's own weigh-in, and the inline field stays so the real number can go in."),
    ("reminder-after-delete", "ReminderTest#deletingTodaysEntryRebuildsAReminderAlreadyInTheShade",
     "Deleting today's entry reaches a card already in the shade: \"Already logged today\" stops "
     "being said, and the inline field comes back with the question."),
    ("reminder-inline-log", "ReminderTest#postInlineLogAndSnooze",
     "The reminder posts with real numbers; a bad inline reply is refused in words, a good one saves and confirms; Snooze arms its own alarm without touching the daily one."),
    ("reminder-deep-link", "ReminderTest#notificationTapOpensTheLogSheetOnce",
     "Tapping the reminder while the app is in the background opens the log sheet in the one existing activity."),
    ("seven-days-reached", "TemporalTest#sevenDaysThatReachTheGoal",
     "A week of real use on a plan that works out: 82.0 kg to 81.0 kg in seven days, the clock moved "
     "on a morning at a time, the weight typed in on the keypad, the reminder read each morning, and "
     "the chart, the launcher widgets and the Plan screen photographed as the line comes down. The "
     "seventh morning crosses the target and earns the trophy."),
    ("seven-days-missed", "TemporalTest#sevenDaysThatRunOutOfTime",
     "The same week with the weights stalling: on plan on the first morning, amber from the second, "
     "the energy figure out of reach from the fifth, and the morning after the target date the app "
     "says time is up, 0.6 kg short, and offers the goal again."),
    ("fifteen-days-reached", "TemporalTest#fifteenDaysThatReachTheGoal",
     "Fifteen mornings of real use on a plan that works out: the clock moves on a day at a time, "
     "the weight is typed in on the keypad, and the chart and the launcher widget are photographed "
     "as the line comes down. The last morning crosses the target and earns the trophy."),
    ("fifteen-days-missed", "TemporalTest#fifteenDaysThatRunOutOfTime",
     "The same fortnight with the weights stalling: green for four mornings, amber from the fifth, "
     "and the morning after the target date the app says time is up and offers the goal again."),
    ("temporal-pin", "TemporalTest#aPlanIsPinnedOnTheDayItStartsAndTheScheduleBeginsTomorrow",
     "A plan started through the app on a phone that has never logged anything: it is pinned to "
     "that day and that weight, day zero judges nobody, a second weigh-in that day still moves the "
     "origin, and one midnight later the schedule is running and the origin is frozen."),
    ("temporal-deadline", "TemporalTest#theDeadlineTurnsOverOnItsOwnDayAndTheEndingIsShownOnce",
     "The target date has not passed on the target date. The morning after, it has: the rate is "
     "gone, the ending is shown once, and the day after that it is only a card."),
    ("temporal-quick-return", "TemporalTest#aMomentAwayIsLongEnoughToCrossMidnight",
     "Two seconds in the background is long enough to cross midnight: the app comes back "
     "inside the five-second grace that used to be the only thing restarting the date, and "
     "the card, the chip and the chart's marker have all moved on regardless."),
    ("temporal-chart", "TemporalTest#theChartFramesThePlanWhileTodayMovesThroughIt",
     "Three days, one plan: the frame does not move and the marker on today does, read out of the "
     "chart's own accessibility description."),
    ("temporal-reached", "TemporalTest#aReachedGoalIsNeverAMissedPlan",
     "A goal reached before the deadline stays reached however far past the deadline the clock runs."),
    ("temporal-already-logged", "TemporalTest#theReminderStopsSayingAlreadyLoggedWhenTodayEnds",
     "The card that says today is answered stops saying it at midnight, with the app closed and "
     "nothing posted by hand."),
    ("temporal-plan", "TemporalTest#planFollowsTheCalendar",
     "The clock moves from day 57 to day 92 of the plan and nothing else does: the same 79.2 kg reads "
     "0.4 ahead, 0.1 ahead, 0.3 behind, 1.3 behind, the daily rate climbs from 0.04 to 0.07 kg, and the "
     "projected finish slides past the deadline. One weigh-in on day 92 puts it back on the good side."),
    ("temporal-widgets", "TemporalTest#widgetsFollowTheCalendar",
     "The ring and the bar are placed on day 57 and then only the clock moves: with the app closed, both "
     "widgets redraw themselves amber for day 71 — read back from the launcher's own pixels."),
    ("temporal-reminder", "TemporalTest#theReminderArrivesEveryDayAndKnowsWhatDayItIs",
     "Four days of the alarm chain with nothing posted by hand: the reminder arrives by itself each "
     "morning after 08:00, carrying that day's arithmetic, and turns from ahead to behind on the same data."),
]


def sh(*args, timeout=600):
    # UTF-8, and never the console's codepage: a test whose failure message quotes
    # the app's own copy sends back a true minus sign or an ellipsis, and decoding
    # that as cp1250 killed the runner mid-suite with the result already in hand.
    return subprocess.run(
        args, capture_output=True, text=True, timeout=timeout,
        encoding="utf-8", errors="replace",
    ).stdout


def adb(*args, timeout=600):
    return sh("adb", *args, timeout=timeout)


def build_and_install():
    print("building and installing app + test APKs …")
    gradle = str(ROOT / ("gradlew.bat" if sys.platform == "win32" else "gradlew"))
    r = subprocess.run(
        [gradle, ":app:installDebug", ":app:installDebugAndroidTest", "-q"],
        cwd=ROOT, capture_output=True, text=True, timeout=1200,
    )
    if r.returncode != 0:
        print(r.stdout[-4000:])
        print(r.stderr[-4000:])
        sys.exit("install failed")


def restore_clock():
    """The temporal scenarios move the emulator's clock and put it back themselves,
    but only if their process lives long enough to. Doing it again here means a
    crash mid-time-travel cannot leave the next scenario — or the developer's
    emulator — living three weeks in the future."""
    adb("shell", "cmd", "alarm", "set-time", str(int(time.time() * 1000)), timeout=60)
    adb("shell", "settings", "put", "global", "auto_time", "1", timeout=60)


def run_scenario(name, target, description):
    adb("shell", "rm", "-rf", DEVICE_SHOTS)
    adb("shell", "am", "force-stop", PKG)
    started = time.time()
    out = adb(
        "shell", "am", "instrument", "-w",
        "-e", "class", f"tech.idct.weighttracker.e2e.{target.replace('#', '#')}",
        "-e", "runId", RUN_ID,
        "-e", "codeSource", CODE_SOURCE,
        "-e", "supabaseUrl", supa.URL,
        "-e", "adminSecret", supa.ADMIN_SECRET,
        RUNNER,
        timeout=900,
    )
    duration = time.time() - started
    restore_clock()
    ok = bool(re.search(r"OK \(\d+ test", out)) and "FAILURES" not in out

    shots_dir = REPORT / "screenshots" / name
    shots_dir.mkdir(parents=True, exist_ok=True)
    adb("pull", DEVICE_SHOTS + "/.", str(shots_dir))
    if not ok:
        # whatever was on screen when it died is the best clue there is
        png = adb_exec_screencap()
        if png:
            (shots_dir / "99-at-failure.png").write_bytes(png)
    for png in shots_dir.glob("*.png"):
        downscale(png)
    shots = sorted(p.name for p in shots_dir.glob("*.png"))
    return {
        "name": name, "target": target, "description": description,
        "ok": ok, "duration": duration, "shots": shots,
        "log": "" if ok else tail_failure(out),
    }


ISO_DATE = re.compile(r"\d{4}-\d{2}-\d{2}")


def caption(filename):
    """The ordering prefix off, hyphens back to spaces — except inside a date, now
    that the temporal scenarios name their shots after the day they were taken on.
    "2026 09 10" is not a date anybody reads."""
    label = filename[3:-4]
    out, last = [], 0
    for match in ISO_DATE.finditer(label):
        out.append(label[last:match.start()].replace("-", " "))
        out.append(match.group())
        last = match.end()
    out.append(label[last:].replace("-", " "))
    return "".join(out).strip()


def downscale(path, width=540):
    """A full-resolution phone screenshot is ~500 KB and the report holds sixty of
    them; every committed run used to add megabytes to the repository forever.
    Half width is still comfortably readable in the report."""
    try:
        from PIL import Image
    except ImportError:
        return
    try:
        with Image.open(path) as im:
            if im.width <= width:
                return
            im = im.convert("RGB")
            im.thumbnail((width, width * 4), Image.LANCZOS)
            im.save(path, "PNG", optimize=True)
    except Exception:
        pass


def adb_exec_screencap():
    r = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60)
    return r.stdout if r.returncode == 0 else None


def tail_failure(out):
    lines = out.splitlines()
    for i, line in enumerate(lines):
        if "There was 1 failure" in line or "FAILURES!!!" in line or "INSTRUMENTATION_STATUS: stack=" in line:
            return "\n".join(lines[i:i + 60])
    return "\n".join(lines[-40:])


def render(results, fingerprint):
    total = len(results)
    passed = sum(1 for r in results if r["ok"])
    stamp = time.strftime("%Y-%m-%d %H:%M")
    rows = "\n".join(
        f'<tr><td><a href="#{r["name"]}">{r["name"]}</a></td>'
        f'<td class="{"pass" if r["ok"] else "fail"}">{"PASS" if r["ok"] else "FAIL"}</td>'
        f'<td>{r["duration"]:.0f}s</td><td>{r["description"]}</td></tr>'
        for r in results
    )
    sections = "\n".join(
        f'<section id="{r["name"]}"><h2>{r["name"]} '
        f'<span class="{"pass" if r["ok"] else "fail"}">{"PASS" if r["ok"] else "FAIL"}</span></h2>'
        f'<p>{r["description"]} <em>({r["target"]}, {r["duration"]:.0f}s)</em></p>'
        + (f'<pre>{r["log"]}</pre>' if r["log"] else "")
        + '<div class="shots">'
        + "".join(
            f'<figure><img src="screenshots/{r["name"]}/{s}" loading="lazy">'
            f'<figcaption>{caption(s)}</figcaption></figure>'
            for s in r["shots"]
        )
        + "</div></section>"
        for r in results
    )
    html = f"""<!doctype html>
<meta charset="utf-8">
<title>Weight Tracker · E2E report</title>
<style>
 body {{ font: 15px/1.5 system-ui, sans-serif; margin: 40px auto; max-width: 1100px; padding: 0 20px; color: #222; }}
 h1 {{ font-weight: 300; font-size: 34px; }} h2 {{ margin-top: 48px; }}
 table {{ border-collapse: collapse; width: 100%; }}
 td, th {{ border-bottom: 1px solid #e4e4e4; padding: 8px 10px; text-align: left; vertical-align: top; }}
 .pass {{ color: #257a4b; font-weight: 600; }} .fail {{ color: #91620d; font-weight: 600; }}
 .shots {{ display: flex; flex-wrap: wrap; gap: 14px; }}
 figure {{ margin: 0; width: 240px; }}
 img {{ width: 240px; border: 1px solid #e4e4e4; border-radius: 10px; }}
 figcaption {{ font-size: 12px; color: #6b6b6b; text-align: center; }}
 pre {{ background: #f6f6f6; border: 1px solid #e4e4e4; border-radius: 8px; padding: 12px; overflow-x: auto; font-size: 12px; }}
 .meta {{ color: #6b6b6b; }}
</style>
<h1>Weight Tracker · E2E report</h1>
<p class="meta">{stamp} · {passed}/{total} passed · every scenario drives the real UI on the emulator
against the real Supabase project ({supa.URL}) · device {fingerprint}<br>
The three <code>temporal-*</code> scenarios move the emulator's own clock across weeks of the plan and
then only watch: no extra fixtures, no day-change broadcast, no reminder posted by hand. Each caption
below is the date the device believed in when the shot was taken.</p>
<table><tr><th>Scenario</th><th>Result</th><th>Time</th><th>What it proves</th></tr>{rows}</table>
{sections}
"""
    (REPORT / "report.html").write_text(html, encoding="utf-8")


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    skip_build = "--skip-build" in sys.argv
    chosen = [s for s in SCENARIOS if not args or s[0] in args]
    if not chosen:
        sys.exit(f"no scenario matches {args}")

    if not skip_build:
        build_and_install()
    for setting in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
        adb("shell", "settings", "put", "global", setting, "0")
    # Google Password Manager offers to save every password the account scenarios
    # submit, in a system sheet that outlives the app: it stayed on screen into
    # the next scenario, where a back press dismissed it instead of leaving the
    # Account screen. The emulator is a test device; it keeps no passwords.
    adb("shell", "settings", "put", "secure", "autofill_service", "null")

    if not args:
        if (REPORT / "screenshots").exists():
            shutil.rmtree(REPORT / "screenshots")
        # A full run starts from a clean home screen, or every past run's pinned
        # widgets pile up in the launcher screenshots.
        adb("shell", "pm", "clear", "com.google.android.apps.nexuslauncher")
        adb("shell", "input", "keyevent", "KEYCODE_HOME")
    fingerprint = adb("shell", "getprop", "ro.build.fingerprint").strip()

    results = []
    for name, target, description in chosen:
        print(f"{name:16s} … ", end="", flush=True)
        r = run_scenario(name, target, description)
        results.append(r)
        print(("PASS" if r["ok"] else "FAIL") + f"  {r['duration']:.0f}s  {len(r['shots'])} shots")

    render(results, fingerprint)
    passed = sum(1 for r in results if r["ok"])
    print(f"\n{passed}/{len(results)} passed · report: e2e/report/report.html")
    sys.exit(0 if passed == len(results) else 1)


if __name__ == "__main__":
    main()
