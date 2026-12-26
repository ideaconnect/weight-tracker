"""Runs the E2E suite on the running emulators and writes the report.

    python3 e2e/run.py                # build, install, run everything
    python3 e2e/run.py --skip-build   # reuse the APKs already installed
    python3 e2e/run.py backup restore # just these scenarios
    python3 e2e/run.py --out=/tmp/e2e # report somewhere else
    python3 e2e/run.py --real-server  # the account's scenarios against the hosted project

With more than one emulator up the scenarios are shared out between them.

Every scenario is one instrumented test driving the real UI. The account's server is a
stand-in on the phone (`StandInServer`), so a run needs no secrets, and only
`ads-google-form` and `ads-no-message` need a connection. `local_server.py` runs the
account's scenarios, and `verify_backend.py`, against Supabase itself. Screenshots land in e2e/report/screenshots/<scenario>/ and e2e/report/report.html
tells the whole story. A subset writes the same two under e2e/report/.subset/ instead, which
is not committed.
"""

import contextlib
import pathlib
import re
import shutil
import sys
import time

from device import (FILES, ROOT, arguments, as_installed, build_and_install, devices, downscale,
                    restore_clock, share_out, undisturbed)

REPORT = ROOT / "e2e" / "report"
SUBSET = REPORT / ".subset"
DEVICE_SHOTS = f"{FILES}/e2e"
# Every account this run creates carries it, so two runs never collide and no
# scenario can read a verification code left behind by an earlier one.
RUN_ID = str(int(time.time()) % 1_000_000)

SCENARIOS = [
    ("signup", "AccountTest#signup",
     "Create an account in the app, verify it with the emailed 6-digit code, land signed in. The backup "
     "is asked about once, and starts with the yes."),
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
    ("duplicate-signup-hidden", "AccountStepsTest#aTakenAddressIsNotPromisedACode",
     "The same with a server that hides the account behind a success. Runs against a stand-in server on the phone."),
    ("signup-twice", "AccountStepsTest#theLastPasswordTypedIsTheOneThatCounts",
     "Sign up, go back, correct the password and sign up again: the corrected one is what signs in afterwards."),
    ("password-not-saved", "AccountStepsTest#aPasswordThatWasNotSavedIsAskedForAgain",
     "The reset code is right and the connection drops before the password is stored: the app says so and asks for it again."),
    ("reset-code-again", "AccountStepsTest#theCodeForANewPasswordCanBeSentAgain",
     "The code for a new password has expired: that is said, and the next one sets the password. Runs against a stand-in server on the phone."),
    ("session-ends-midway", "AccountStepsTest#aSessionThatEndsWhileThePasswordIsChanged",
     "The session cannot be renewed while the password is being changed: offline the form stays, and ended by the server it leads back to signing in."),
    ("no-server", "AccountStepsTest#aBuildWithoutAServerSaysSo",
     "A build without the server's address says that accounts are not configured, and everything else works."),
    ("code-not-sent", "AccountStepsTest#noCodeIsPromisedThatWasNotSent",
     "Signing in to an address that was never verified while the mail limit is reached: no code is promised, and the reason is there."),
    ("account-form-kept", "AccountStepsTest#theFormIsStillThereAfterTheMailWasRead",
     "The address, the panel and half a code survive the screen being rebuilt; a code read too late is refused and a new one works."),
    ("account-typing", "AccountStepsTest#aPasswordCanBeSeenAndACodePasted",
     "The eye shows the password and hides it again; a code pasted with spaces keeps its six digits."),
    ("account-mail-trip", "AccountStepsTest#theCodePanelWaitsWhileTheMailIsRead",
     "Leave the app for the mail and come back: the code panel is still there, with the address."),
    ("sign-in-offline", "AccountStepsTest#signingInWithoutAConnectionKeepsWhatWasTyped",
     "Signing in without a connection says so and keeps the form; the same tap works once there is one."),
    ("address-taken", "AccountStepsTest#anAddressChangesOnlyWithItsCode",
     "A new address that belongs to somebody is refused, and one whose code was never entered changes nothing."),
    ("sign-out-here-only", "AccountStepsTest#signingOutIsForThisPhoneOnly",
     "Signing out leaves the other devices signed in and works without a connection; a new password signs them out."),
    ("deletion-refused", "AccountStepsTest#aRefusedDeletionIsSaid",
     "A failed account deletion shows its progress and its reason, beside an open question about the backup."),
    ("welcome-sign-in", "AccountStepsTest#theWelcomeBringsEverythingBack",
     "On a new phone: sign in from the welcome, restore, and go on to Home with the history there."),
    ("backup", "BackupTest#backup",
     "Turn backup on: the seeded entries and the plan appear server-side, and a newly logged weight follows by itself."),
    ("restore", "BackupTest#restore",
     "A fresh phone, the same account: restore brings everything back, then clearing the cloud copy leaves the phone alone."),
    ("backup-conflict", "BackupTest#conflict",
     "A second phone turning backup on is asked which copy to keep, instead of silently overwriting the first phone's history."),
    ("backup-stays-deleted", "CloudCopyTest#aDeletedCopyStaysDeleted",
     "Clearing the backed-up data switches the backup off and says so; neither a return to the app nor a new weight puts it back."),
    ("backup-refused", "CloudCopyTest#whatTheServerRefusesChangesNothing",
     "A restore, a deletion and an upload that the server refuses, or that never reach it: in words and without a number, and nothing has changed. Runs against a stand-in server on the phone."),
    ("backup-own-copy", "CloudCopyTest#thisPhoneKnowsItsOwnCopyAfterSigningInAgain",
     "Sign out, log a weight, sign in: the copy is this phone's own and is replaced without a question. The same after the server ended the session."),
    ("backup-unchanged", "CloudCopyTest#anUnchangedHistoryIsNotSentAgain",
     "Two returns to the app ask for a few bytes each and send nothing; a change of the plan or the unit alone is sent once."),
    ("backup-app-closed", "CloudCopyTest#aWeightIsBackedUpWithTheAppClosed",
     "A weight a sync brings in, and one typed into the notification, are backed up with the app closed."),
    ("backup-late-answer", "CloudCopyTest#aLateAnswerIsNotSaidOverWhatIsOpen",
     "The first upload is answered once the log sheet or a question is open: its message does not lie on them."),
    ("backup-two-questions", "CloudCopyTest#theAnswerToOneQuestionIsNotSaidOverAnother",
     "Another phone's copy is found while \"Delete this account?\" is open: settling the one says nothing over the other."),
    ("restore-everything", "CloudCopyTest#everythingInTheCopyComesBack",
     "Every field of a copy made in pounds comes back, the unit and the deleted days included, and the copy is then this phone's."),
    ("restore-unreadable", "CloudCopyTest#aCopyThatCannotBeReadChangesNothing",
     "A copy from a newer version, or a broken one, is refused in words and the phone keeps what it has."),
    ("busy-server", "RecoveryTest#aBusyServerDoesNotSignAnybodyOut",
     "\"Too many requests\" keeps the session and the backup switch; a session the server says is "
     "gone still ends. After a month without a backup Settings names its date and not \"backup on\". "
     "Runs against a stand-in server on the phone."),
    ("session-ended-closed", "RecoveryTest#aSessionFoundOverWithTheAppClosedIsSaidOnTheNextOpen",
     "The backup in the background finds the session over with the app closed: the next open says that backups have stopped, once."),
    ("backup-paused", "RecoveryTest#aPausedBackupIsSaidOutLoud",
     "An automatic upload that meets a copy this phone does not know says so, on Home once and in "
     "Settings until somebody chooses, with the date and size of both. Runs against a stand-in server on the phone."),
    ("backup-lost-answer", "RecoveryTest#aLostAnswerIsNotAnotherDevice",
     "An upload whose answer never arrives is still this phone's own: the next one goes up "
     "without asking about another device. Runs against a stand-in server on the phone."),
    ("delete-during-upload", "RecoveryTest#deletingEverythingIsNotUndoneByALateAnswer",
     "Delete all data while the server is still answering: the late answer neither signs the "
     "account back in nor lets the emptied phone replace the cloud copy."),
    ("delete-during-question", "RecoveryTest#deletingEverythingTakesTheQuestionAboutTheCopyWithIt",
     "Delete all data while another phone's copy is being fetched: nobody is asked about a copy they have left."),
    ("delete-during-restore", "RecoveryTest#deletingEverythingIsNotUndoneByARestore",
     "Delete all data while a restore is on its way down: nothing comes back."),
    ("paywall", "RecoveryTest#thePaywallAsksAgainAndClosesOncePaid",
     "With Play not answering, the paywall's button asks again; once paid for, the paywall closes."),
    ("purchase-answers", "BillingTest#everyAnswerToAPurchase",
     "Cancelled, refused, pending, owned already and paid: each of Play's answers to a purchase has its words, and only the last unlocks."),
    ("purchase", "PurchaseTest#aPurchaseUnlocksTheWidgetsAndTakesTheBannerAway",
     "From a locked widget to a paid one: the price from Play, turning back once, paying, the widget on the launcher "
     "and the banner. It is acknowledged once, and still there after a new start. Runs against a stand-in for Google Play, as the next eight do."),
    ("purchase-pending", "PurchaseTest#aPendingPaymentUnlocksOnceItHasGoneThrough",
     "Cash at a shop: the paywall says that the payment is pending, also after a new start, and unlocks once it has gone through."),
    ("purchase-pending-closed", "PurchaseTest#aPendingPaymentThatGoesThroughWhileTheAppIsClosed",
     "The payment goes through while the app is closed: the next start finds it, and acknowledges it. "
     "A paywall opened after that with Play out of reach, from a widget still drawn as locked, says so and closes."),
    ("purchase-acknowledged", "PurchaseTest#aPurchaseIsAcknowledgedInTheEnd",
     "Google refunds what nobody acknowledges. A refusal is tried again, over a new connection where the old one is gone, and at the next start."),
    ("purchase-failures", "PurchaseTest#whatThePaywallSaysWhilePlayDoesNotSell",
     "No Play, Play not set up, not selling, dropped, and a purchase that fails: each has its words, and the button gets past all of them."),
    ("purchase-owned", "PurchaseTest#whoeverOwnsItAlreadyIsNotLeftWithoutAWord",
     "Play says that the unlock is owned already and does not list it yet. Nothing is charged, that is said, and the next list unlocks."),
    ("purchase-new-phone", "PurchaseTest#aNewPhoneFindsThePurchaseBeforeItShowsAnAd",
     "On a new phone nobody sees an ad, or is mentioned to Google's ads, before Play has said whether they paid."),
    ("refund", "PurchaseTest#aRefundTakesTheUnlockBack",
     "A purchase missing from Google Play for a week locks the widgets and says why. A Play that cannot be reached takes nothing away, "
     "and the unlock comes back when Play lists it again."),
    ("refund-told-late", "PurchaseTest#aRefundIsKeptForWhoeverAsksLater",
     "Play answers before the app has read its own database: that the unlock is gone waits until somebody can be told."),
    ("ads-consent", "ConsentTest#theQuestionComesBeforeTheFirstAdAndNeverOverASheet",
     "Where the law wants an answer first there is no banner until it is given. The question waits for a Home "
     "with nothing open on it, survives a change of theme, and can be answered differently from Settings."),
    ("ads-only-home", "ConsentTest#onlyHomeCarriesTheBanner",
     "The banner is on Home and on no other screen, and goes the moment the unlock is bought."),
    ("ads-ending", "ConsentTest#theQuestionWaitsUntilAnEndingWasRead",
     "“Time is up” is on screen when Google wants an answer. The question comes after it was read, not over it."),
    ("ads-owner", "ConsentTest#ownersAreNeverMentionedToGoogle",
     "Somebody who paid is not asked and Google is not contacted. Once the purchase is gone, the question comes before the banner."),
    ("ads-offline", "ConsentTest#aFirstStartWithoutAConnectionAsksAgain",
     "A first start without a connection shows no banner; the next return to the app asks again."),
    ("ads-banner", "BannerTest",
     "The banner rests when the app goes to the background and ends with its place on Home. A phone 320 dp wide has the whole of it, and a window narrower than that has none."),
    ("ads-google-form", "ConsentTest#googlesOwnForm",
     "Google's own consent form, from its server. Its page is killed and the question comes back; refused, the banner follows; the app is started again, and from Settings the answer is changed. Needs a connection."),
    ("ads-no-message", "ConsentTest#withoutAMessageAdsRunAndNobodyIsAsked",
     "Google's own consent service, asked for an app with no message in AdMob: it answers with an error, ads run and nobody is asked. Needs a connection."),
    ("celebration-once", "BackupTest#celebrationDoesNotReplayAfterRestore",
     "Restoring a finished plan onto a new phone does not replay the trophy."),
    ("delete-all-data", "TrackingTest#deleteAllData",
     "Delete all data empties the phone, keeps the purchase, and does not restart onboarding. The "
     "reminder's alarm, the background sync and the chosen theme go with it."),
    ("settings-kept", "SettingsTest#theUnitAndTheThemeAreKept",
     "Pounds and Dark are tapped in Settings: the app and the widget on the launcher follow, and a new start still has both."),
    ("csv-export", "SettingsTest#theHistoryIsSavedAsCsv",
     "Export the history through Android's file picker, on a phone set to Polish: one row a day, with a decimal point."),
    ("csv-overwrite", "SettingsTest#aFileIsReplacedAndNotWrittenInto",
     "A shorter export over a longer file leaves nothing of the old one, and a file that cannot be written is not called saved."),
    ("manual-entry", "TrackingTest#manualEntry",
     "Log the first weight by hand and the chart begins; logging again the same day says what it replaces, and replaces it."),
    ("log-past-day", "LoggingTest#aMissedDayIsLoggedFromTheSheet",
     "Yesterday is logged from the calendar behind the date on the log sheet: the sheet and the message name the day, "
     "today's reminder goes on asking and opens the sheet on today, and the plan starts at its first day's new weight."),
    ("log-sheet-says", "LoggingTest#theSheetSaysWhatItWillDo",
     "The log sheet says how far a figure is from the last weights and what a save replaces; no figure outside "
     "20 to 400 kg can be saved, and a day still to come is nobody's last weight."),
    ("migrations", "MigrationTest",
     "Every database migration replayed against a database the older schema really wrote: "
     "the weights, the plan and the settings all come through."),
    ("plan-start-weight", "TrackingTest#startingAPlanAsksForTodaysWeight",
     "A plan is pinned to today's weight, so saving a goal with nothing logged asks for it "
     "first, and the answer becomes both the plan's origin and the chart's first reading."),
    ("plan-start-turned", "TrackingTest#aPlanThatTurnsRoundSaysSo",
     "Today's weight is on the other side of the goal: the dialog names the plan it is now, takes "
     "that back when the weight is stepped back over the goal, and starts what it names."),
    ("plan-same-goal", "TrackingTest#theSameGoalCanBeSetFromTheWeightItWasLeftAt",
     "The last weigh-in is the goal itself and today's is over it: the same goal can be set again."),
    ("plan-start-synced", "TrackingTest#aSyncedWeightIsConfirmedBeforeItBecomesAPlansOrigin",
     "A weight Health Connect supplied for today is offered for confirmation, not taken: "
     "starting from it makes it the user's own entry."),
    ("plan-round-goal", "PlanSetupTest#aRoundGoalIsReachedFromAnyWeight",
     "82.4 kg is logged and the goal is 75.0: it steps from half to half, each date is offered with "
     "its pace, and the date tapped is the date of the plan."),
    ("plan-typed-weights", "PlanSetupTest#aFarGoalIsSetByTypingBothWeights",
     "With nothing logged no pace is made up. The goal of 90.7 kg and today's 141.7 are typed, the "
     "typed figure survives a change of theme, Cancel and back write nothing, and the date is one "
     "that can be kept."),
    ("plan-refused-in-dialog", "PlanSetupTest#aRefusalStaysInTheDialog",
     "A weight that puts the plan out of reach is refused in the dialog that asked for it, with the "
     "soonest date that would work, and it is still there five seconds later."),
    ("plan-synced-corrected", "PlanSetupTest#aSyncedWeightCanBeCorrected",
     "Health Connect's weight for today is not the reader's: they enter their own, and the plan "
     "starts from that."),
    ("plan-next-goal", "PlanSetupTest#theNextGoalGoesOnTheSameWay",
     "\"Set a new goal\" on the trophy, and on the card two weeks later: the editor opens on a goal a "
     "little further the same way, names the plan, and it starts, to lose and to gain."),
    ("plan-endings-back", "PlanSetupTest#backOnAnEndingKeepsTracking",
     "Back on \"Time is up\" and on the trophy is \"Keep tracking\": the plan stays, and neither comes "
     "back on the next start."),
    ("plan-stopped-weighed-late", "PlanSetupTest#theSuggestionFollowsTheWeightConfirmed",
     "The plan suggested for a stopped one is started without a weight for today: a heavier one moves "
     "its date and keeps its pace, and one back at the old line leaves the old plan running."),
    ("plan-start-again", "PlanSetupTest#aRunningPlanIsStartedAgainFromToday",
     "A running plan is started again from today's weight, with the same goal and date."),
    ("plan-remove-goal", "PlanSetupTest#theGoalIsRemovedAndTheWeightsStay",
     "The goal is removed after a question. Every weight stays, and the copy in the account loses the "
     "plan too."),
    ("plan-first-day-corrected", "PlanSetupTest#aCorrectedFirstDayMovesTheStart",
     "97.2 typed for 79.2 on the first morning is corrected the day after: the plan starts from the "
     "corrected weight."),
    ("plan-choices-saved", "PlanSetupTest#everyWayToFixAPlanIsSaved",
     "Another date, a pace and no deadline: each is saved as it was tapped, and what was tapped "
     "survives a change of theme."),
    ("plan-calendar", "PlanSetupTest#theCalendarTakesOnlyADayToCome",
     "The calendar, in light and in dark: today and the days before it cannot be chosen, and "
     "2027-01-05 becomes the date of the plan."),
    ("cold-start-restored", "PlanSetupTest#aRestoredScreenWaitsForTheData",
     "Android ended the app in the background: until the database answers, Plan, History and the "
     "editor do not say that nothing is there, and the screen is in the theme that was chosen."),
    ("message-kinds", "PlanSetupTest#aMessageLooksLikeWhatItSaysAndStays",
     "What went wrong has an amber dot and not the green one, and a long message stays until it can "
     "have been read."),
    ("plan-feasibility", "TrackingTest#aPlanIsGradedWhileItCanStillBeChanged",
     "A plan is graded while it can still be changed: the worked example is a steady pace, "
     "a steeper draft is told so plainly, and one nobody could keep is refused with the "
     "soonest date that would work."),
    ("plan-edit", "TrackingTest#editingAPlanKeepsItsOriginAndAsksNothing",
     "Editing a running plan moves the goal and leaves its pinned origin — and its start "
     "weight — exactly where they were."),
    ("plan-edit-too-far", "TrackingTest#aGoalTooFarForAnEditStartsAgainFromToday",
     "A goal the plan was never on course for starts again from today instead of stopping on the "
     "spot, and a second weigh-in that morning cannot turn it into a different plan."),
    ("missed-plan", "TrackingTest#missedPlan",
     "A target date that goes by unmet: the app says so once, with the calendar struck out, "
     "and the new plan it offers keeps the original goal and starts from today."),
    ("missed-plan-card", "TrackingTest#aMissedPlanKeepsItsWayForward",
     "Dismissing that ending leaves the same offer on Home and on the Plan screen."),
    ("plan-stopped", "TrackingTest#aStoppedPlanMakesWayForTheNextOne",
     "A plan more than 0.6 kg behind its line for a week stops: a suggested plan stands where the "
     "chart was, on Home and on the Plan screen, and one tap starts it and brings the chart back."),
    ("plan-resumed", "TrackingTest#aWeightBackInTheBandResumesAStoppedPlan",
     "A stopped plan is not final: one weigh-in back inside the band picks it up again."),
    ("back-navigation", "NavigationTest#backGoesWhereItCameFrom",
     "Back from a saved plan is Home and not the editor, back on \"Delete this day?\" keeps the "
     "sheet, and back from Background sync leaves its switch alone."),
    ("back-on-account", "NavigationTest#backOnAQuestionAboutTheAccountKeepsTheScreen",
     "Back on each of the questions on the Account screen closes the question, chooses nothing and stays on the screen."),
    ("welcome-survives", "NavigationTest#theWelcomeSurvivesTheScreenBeingRebuilt",
     "A change of theme or font size rebuilds the screen: the step of the welcome, the figure "
     "typed on the keypad, the goal in the editor and the sheet open on History are all still "
     "there."),
    ("back-twice", "NavigationTest#aBackArrowTappedTwiceLeavesOneScreen",
     "A back arrow tapped twice leaves one screen, not the one underneath as well."),
    ("overlay-way-back", "OverlayTest#theDarkAreaIsAWayBack",
     "A tap beside a sheet closes it and beside the delete question means \"keep it\", with the figure as it was "
     "stepped; the message at the bottom goes when a sheet opens."),
    ("overlay-ends", "OverlayTest#aSheetEndsWithWhatItWasOpenedOn",
     "A tap on a widget closes an open sheet, and after the process was killed the next edit sheet shows its own day's weight."),
    ("overlay-closing", "OverlayTest#aClosingPanelIsOnlyAPicture",
     "A sheet and a dialog keep their size and their words until they are gone, and a tap on them no longer counts."),
    ("history-edit", "HistoryTest#editingAnEntryFromTheListMovesEverythingDerivedFromIt",
     "Correct a weight from the History list: the row, the sheet's source sentence, Home's "
     "margin and the snapshot the widgets draw from all follow it."),
    ("pounds", "HistoryTest#poundsComeBackAsTheyWereTyped",
     "In pounds the figure typed is the figure kept: from the start-weight dialog, the keypad "
     "and the edit sheet, whose 0.1 steps move it by exactly that."),
    ("history-typed-correction", "HistoryTest#aWrongWeightIsCorrectedByTypingIt",
     "97.2 typed for 79.2 is put right on the keypad of the edit sheet: a figure that is no weight cannot be "
     "saved, and the steppers go on from the one typed."),
    ("history-list", "HistoryTest#theListFollowsItsEntries",
     "The weeks of History with their averages and changes: no colour without a plan, the colours of a plan to gain, "
     "a day still to come, a synced weight corrected, and the last entry deleted."),
    ("history-delete-tombstone", "HistoryTest#aDeletedDayStaysEmptyUntilItIsLoggedByHand",
     "Section 4's tombstone, on screen: deleting a day Health Connect holds asks first and "
     "says what it costs, the day is not refilled by the next sync, and logging it by hand "
     "brings it back as the user's own."),
    ("hc-sync-in", "HealthConnectTest#syncFromHealthConnect",
     "Records written into Health Connect appear after app open; the earliest reading of a day wins."),
    ("hc-sync-out", "HealthConnectTest#syncToHealthConnect",
     "A weight logged by hand is written into Health Connect, corrected there with it, and gone from there "
     "once the day is deleted."),
    ("hc-permissions", "HealthConnectTest#permissionsAreReviewedWhereTheyCanBeTakenBack",
     "\"Review permissions\" opens Health Connect, where a grant can be taken back. Turning the connection off "
     "stops the background sync, its row leads to the connection, and connecting again brings it back."),
    ("hc-sync-now", "HealthConnectTest#syncNowSaysWhatItBrought",
     "\"Sync now\" says whether a weight is new or was changed, coming back to the app syncs without a "
     "word, and \"Connect\" opens the page that can."),
    ("hc-import", "HealthConnectTest#theEmptyHomeIsFilledFromHealthConnect",
     "The empty Home's import card leads through the connection to a Home with weights on it."),
    ("hc-start-plan", "HealthConnectTest#aPlanStartsFromTodaysWeightInHealthConnect",
     "The start of a plan takes today's weight from Health Connect, and writes back the confirmed one."),
    ("hc-past-day", "HealthConnectTest#aPastDayIsStampedAndNothingIsWrittenWhileItIsOff",
     "A day corrected or logged later is written at 08:00 of that day, and not at all while the connection is off."),
    ("hc-why", "HealthConnectTest#healthConnectCanAskWhy",
     "Health Connect's \"why does this app need this\" opens the app, asked the old way and the new one."),
    ("hc-welcome", "HealthPermissionTest#theWelcomeConnectsHealthConnect",
     "The whole welcome through Health Connect's own dialogs: weights come in, the background sync starts, "
     "and the next start goes straight Home."),
    ("hc-refused", "HealthPermissionTest#aRefusalIsSaidAndCanBeUndone",
     "Refused twice, Android stops asking: the page says what is missing and opens Health Connect, and "
     "allowing it there carries on where the welcome was."),
    ("hc-ending-waits", "HealthPermissionTest#anEndingWaitsForTheWelcome",
     "A goal reached before this phone: the trophy waits until the last step of the welcome is answered."),
    ("hc-own-record", "HealthConnectTest#aRecordOfThisAppGoesWithItsDay",
     "A weight written before a new installation comes back from Health Connect, and deleting its day deletes it there too."),
    ("hc-write-only", "HealthPermissionTest#onlyWritingIsNotAConnection",
     "Only writing is allowed: the page says that nothing can be read, and Settings says Off."),
    ("hc-read-only", "HealthPermissionTest#readingAloneWritesNothing",
     "Only reading is allowed: a weight logged and deleted leaves Health Connect as it was."),
    ("hc-permission-gone", "HealthPermissionTest#aPermissionThatIsGoneIsSaidAndStopsTheJob",
     "Switched on and no longer allowed: the job ends itself, Home and Settings say which permission is "
     "missing, and all of it comes back once it is given."),
    ("hc-readings", "HealthReadingsTest",
     "Which records count and for which day, what a merge adds and changes, and a weight typed while one runs."),
    ("no-health-connect", "NoHealthConnectTest",
     "A phone without Health Connect goes from the welcome straight Home and never hears of it."),
    ("first-unit", "FirstUnitTest",
     "A new install on an American phone starts in pounds, and keeps what is chosen in Settings after that."),
    ("widgets", "WidgetsTest#multipleWidgets",
     "Place the ring, the bar and both glances from the gallery; all four end up on the launcher."),
    ("widgets-behind", "WidgetsTest#widgetsBehindPlan",
     "The ring and the bar over the behind fixture: amber, and nothing on the launcher still green, "
     "read off its own pixels."),
    ("widgets-locked", "WidgetsTest#lockedWidgetsKeepTheirShape",
     "Widgets placed while unlocked, then the entitlement taken away: they keep their shape "
     "and show the free facts - today's weight, the goal, and what the unlock buys - with no "
     "chart, no percentage, no energy figure and, read off the launcher's own pixels, no "
     "status colour."),
    ("widget-charts", "WidgetsTest#chartWidgets",
     "The 4×2 chart and the 4×4 on an empty launcher: both sparklines carry round weights and calendar dates."),
    ("widget-tap", "WidgetsTest#aTapOpensTheAppOrTheUnlock",
     "A tap on a widget on the launcher opens Home; on a locked one it opens the purchase, and after "
     "the purchase it opens Home again."),
    ("widget-phone-settings", "WidgetsTest#widgetsFollowThePhonesDarkModeAndTextSize",
     "Dark mode and the text size are changed in the phone's settings: the widget turns dark and back, and at "
     "twice the text size leaves out what no longer fits, read off the launcher."),
    ("widget-gallery", "WidgetGalleryTest",
     "The gallery shows the widgets themselves, for every kind of plan; without a plan it shows a sample "
     "and leads to the plan editor, and before the unlock a preview leads to the purchase. "
     "A launcher that takes no widgets from an app is named."),
    ("widget-previews", "WidgetPreviewArtTest",
     "The launcher's own list of widgets shows what the widgets draw, by day and by night."),
    ("widget-look", "WidgetLookTest",
     "One widget is light by day and dark by night, the ring and the bar are as long as the plan is done, "
     "a chart draws the plan, the readings and the trend in their own colours, and its figures follow the text size."),
    ("widget-fit", "WidgetSizingTest",
     "Every widget in four cells, three text sizes, both units and every state a plan has: no text is cut, ends "
     "in dots, lies over another or stands outside the widget."),
    ("a11y-framework", "AccessibilityChecksTest",
     "Google's Accessibility Test Framework, attached to the Compose rule and run from the "
     "root of the tree on every tap of a walk through every screen: what the app's own rules "
     "do not think to say, evaluated on what was actually rendered."),
    ("screen-speech", "ScreenSpeechTest",
     "Home, History, Plan, Settings and the log sheet, walked through the merged semantics "
     "tree an accessibility service walks: nothing written as symbols is read as symbols, "
     "every control says what it is, and a history row is one sentence. Of every group of "
     "choices exactly one is the chosen one, a sheet, a dialog or an ending is all there is to "
     "read while it is up, and what changes under a tap is said."),
    ("layout", "LayoutTest",
     "Every sheet, dialog and screen on the smallest phone at one and a half times and twice the "
     "text size: each button is there and 44 dp high, and no text is cut or broken inside a word "
     "or a figure. The card over a held finger is whole and inside the chart, in pounds as well. The "
     "log sheet in half of a split screen, and a tablet on which nothing is stretched across. Both "
     "endings stand above the system's buttons, and the titles of the tabs at one height."),
    ("widget-speech", "WidgetSpeechTest",
     "Every widget rendered as a launcher would inflate it, then read the way a screen reader "
     "reads it: nothing written as symbols is left to be read as symbols, the ring and both "
     "sparklines say the figures painted into them, and the status colour is said out loud."),
    ("chart-frames-the-plan", "ChartTest#theChartFramesThePlanAndMarksToday",
     "The chart opens on the whole plan, its first day to its target date, with today marked "
     "in the status colour between them — read back from the chart's own axis."),
    ("chart-far-goal", "ChartTest#aFarGoalOpensOnTheDaysThatCanBeRead",
     "Thirty kilograms from the goal the chart opens on the last 90 days, where the band and the "
     "readings can be seen, and names the goal at its edge. The Plan chip still shows it all."),
    ("chart-gestures", "ChartTest#rangesZoomAndPan",
     "The four ranges, a pinch that keeps the day between the fingers, a two-finger pan, and a chip that "
     "takes both back: each read back from the chart's own axis."),
    ("chart-scrub", "ChartTest#aHeldFingerReadsADay",
     "A finger on the chart shows the date, the weight and the distance from the plan of the day it is on, "
     "in the header's own words and colour, and nothing once it is lifted."),
    ("chart-scroll", "ChartTest#aSwipeUpOnTheChartScrollsThePage",
     "On a small phone a swipe up that begins on the chart scrolls Home, and one that goes across it reads "
     "the days and leaves the page where it is."),
    ("chart-range-kept", "ChartTest#theChosenRangeIsKept",
     "The range that was tapped is still there after a visit to another tab and after the screen was built "
     "again. A pinch is not, and a new goal opens a new chart."),
    ("chart-no-goal", "ChartTest#weightsWithoutAGoalAreAChart",
     "One weight and no goal is a chart already; with forty days of them it has the same ranges."),
    ("chart-legend", "ChartTest#theLegendNamesWhatIsDrawn",
     "The legend lists the lines that are on the chart and no others, and says \"over goal\", not \"behind\", "
     "of a goal that has slipped."),
    ("chart-drawing", "ChartDrawingTest",
     "The chart read back from its pixels: every reading, the plan line in its band, the trend to the day it "
     "lands, today with its date and the goal beside its own height. Three years of daily weights are drawn, "
     "pinched and scrubbed within a frame each."),
    ("on-track", "TrackingTest#onTrack",
     "The sample plan, on schedule: green, and ahead."),
    ("behind", "TrackingTest#behind",
     "The same plan losing too slowly: the status colour turns amber and says behind."),
    ("finish-plan", "TrackingTest#finishPlan",
     "Logging the target weight earns the trophy screen, once."),
    ("finish-figures", "TrackingTest#theTrophyCountsToTheDayTheGoalWasMet",
     "A goal met by a synced reading and first seen ten days later: the trophy counts the days to "
     "the reading, here in pounds, and its button leads to the next goal."),
    ("finish-taken-back", "TrackingTest#aFinishThatWasTakenBackIsCelebratedWhenItComes",
     "Somebody else on the scale earns the trophy and the day is corrected: the plan runs on, and "
     "its real finish is celebrated when it comes."),
    ("no-deadline", "TrackingTest#aPlanWithoutADeadlineSaysWhatIsLeft",
     "A goal without a date says what is left to it and asks nothing of today, and once it is "
     "reached the Plan screen says when."),
    ("gain-plan", "TrackingTest#aPlanToGainReadsTheOtherWayRound",
     "A plan to gain: over the line is \"+\" and green, under the goal is \"−\" and amber, on Home, on "
     "the chart's own card, on the Plan screen and on both endings."),
    ("reminder-screen", "ReminderTest#reminderScreen",
     "Switch the daily reminder on, pick 21:00 and preview tomorrow's card with the field and "
     "without it; the alarm is really armed for 21:00, and gone once the switch is off."),
    ("reminder-clock", "ReminderTest#theClockPickerKeepsWhatWasTurnedTo",
     "The clock picker: Cancel changes nothing, and the time turned to survives the screen being "
     "built again."),
    ("reminder-permission", "ReminderPermissionTest#theReminderWithoutItsPermissions",
     "A new install, with nothing granted: refusing leaves the switch off, allowing notifications in "
     "Android's settings switches it on, the reminder still comes within the hour, and to the minute "
     "once exact alarms are allowed."),
    ("reminder-synced-weight", "ReminderTest#aSyncedWeightIsNotTheUsersOwnWeighIn",
     "A weight Health Connect supplied for today is named as such rather than reported as "
     "the user's own weigh-in, and the inline field stays so the real number can go in."),
    ("reminder-after-delete", "ReminderTest#deletingTodaysEntryBringsTheQuestionBack",
     "Deleting today's entry reaches the confirmation in the shade: \"Logged 79.2 kg\" goes, and the "
     "question comes back with its field."),
    ("reminder-inline-log", "ReminderTest#postAndInlineLog",
     "The reminder posts with real numbers, two of them on its closed line; a bad inline reply is "
     "refused in words, a good one saves and confirms, and the confirmation stays."),
    ("reminder-snooze", "ReminderTest#aSnoozeComesBackUnlessTheDayIsAnswered",
     "Snooze brings the card back an hour later, a restart in between or not, and leaves the daily "
     "one alone. A weight logged in the app during the hour calls it off."),
    ("reminder-reply-units", "ReminderTest#aReplyIsReadInTheUnitItNames",
     "\"175 lb\" is saved as 175 lb on a phone set to kilograms, and \"80 kg\" as 80 kg on one set to pounds."),
    ("reminder-reply-everywhere", "ReminderTest#aReplyReachesHealthConnectTheWidgetsAndTheBackup",
     "A weight logged from the shade with the app closed reaches Health Connect, the widgets and the cloud copy."),
    ("reminder-health-connect", "ReminderTest#theCardHasWhatHealthConnectHas",
     "Health Connect is asked just before the card is posted, and the half-hourly sync keeps the card in step."),
    ("reminder-settings", "ReminderTest#theCardFollowsTheSettings",
     "A change of unit and the switch for the field reach a card already in the shade; a reply sent "
     "after a switch went off saves nothing."),
    ("reminder-plan", "ReminderTest#theCardFollowsThePlan",
     "A new goal weight reaches a card already in the shade, and so does the goal being removed."),
    ("reminder-hanging-sync", "ReminderTest#aSyncThatHangsDoesNotHoldTheCard",
     "Health Connect's answer cannot be stored, and the reminder comes after a few seconds all the same."),
    ("reminder-muted", "ReminderTest#aMutedChannelIsSaidToBeBlocked",
     "The channel is muted on Android's own page: Settings and the reminder screen say that nothing will arrive, until it is allowed again."),
    ("reminder-channel", "ReminderTest#theChannelIsQuiet",
     "The channel as a new install gets it: low importance, no sound, no vibration."),
    ("reminder-deep-link", "ReminderTest#theTapOpensTheLogSheetOnce",
     "A tap on the card opens the log sheet, once, with the app closed and with it in the background; "
     "a tap on the confirmation opens Home. \"Open app\" does what the card does."),
    ("background-jobs", "BackgroundJobsTest",
     "The background sync switch starts and stops its job, asks about the battery once, and the job ends "
     "itself with Health Connect off; the hourly job puts a missed midnight right."),
    ("seven-days-reached", "TemporalTest#sevenDaysThatReachTheGoal",
     "A week of real use on a plan that works out: 82.0 kg to 81.0 kg in seven days, the clock moved "
     "on a morning at a time, the weight typed in on the keypad, the reminder read each morning, and "
     "the chart, the launcher widgets and the Plan screen photographed as the line comes down. The "
     "seventh morning crosses the target and earns the trophy."),
    ("seven-days-missed", "TemporalTest#sevenDaysThatRunOutOfTime",
     "The same week with the weights stalling: on plan on the first morning, amber from the second, "
     "the energy figure out of reach on the fifth, and the morning after the target date the app "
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
     "A goal reached before the deadline stays reached however far past the deadline the clock runs, "
     "and is called held only while the weight is within 0.6 kg of it."),
    ("temporal-already-logged", "TemporalTest#aDayThatIsAnsweredGetsNoReminder",
     "A weight typed in before 08:00 is the day's answer and no reminder comes. The next morning's asks, "
     "names a weight Health Connect brings as its own, and at midnight moves on with the app closed."),
    ("temporal-plan", "TemporalTest#planFollowsTheCalendar",
     "The clock moves from day 57 to day 92 of the plan and nothing else does: the same 79.2 kg reads "
     "0.4 ahead, 0.1 ahead, 0.3 behind, 0.7 behind, the daily rate climbs from 0.04 to 0.06 kg, and on "
     "day 86, after seven days outside the band, the plan stops. Home says how old the weight is and "
     "asks for a new one first, and that weigh-in on day 92 picks the plan up."),
    ("temporal-widgets", "TemporalTest#widgetsFollowTheCalendar",
     "The ring and the bar are placed on day 57 and then only the clock moves: with the app closed, both "
     "widgets redraw themselves amber for day 71 — read back from the launcher's own pixels."),
    ("temporal-reminder", "TemporalTest#theReminderArrivesEveryDayAndKnowsWhatDayItIs",
     "Four days of the alarm chain with nothing posted by hand: the reminder arrives by itself each "
     "morning after 08:00, carrying that day's arithmetic, and turns from ahead to behind on the same data."),
    ("temporal-late-reminder", "TemporalTest#anEveningReminderAfterMidnightComesOnce",
     "The time is moved from 08:00 to 23:30 after the morning's card. The evening's still comes, "
     "delivered after midnight, and once it is swiped away it stays away."),
    ("temporal-time-zone", "TemporalTest#aFlightMovesTheReminderAndTheDay",
     "The phone lands in another time zone: the reminder is due at 08:00 there, and the app has the day it is there."),
    ("temporal-midnight-open", "TemporalTest#theOpenAppNoticesMidnight",
     "The app is left open across midnight with the log sheet up, and the day on both moves on."),
    ("temporal-editor", "PlanSetupTest#theEditorIsLeftOpenOverMidnight",
     "The plan editor is left open over midnight: its dates move on, and the plan starts from the new "
     "day, which has no weight yet and is asked for one."),
]

# Health Connect is part of Android since version 14. Older emulators have none, and that is
# a phone worth testing too.
NEEDS_HEALTH_CONNECT = {name for name, *_ in SCENARIOS if name.startswith("hc-")} | {
    "back-navigation", "background-jobs", "history-delete-tombstone", "reminder-hanging-sync", "reminder-health-connect",
    "reminder-reply-everywhere", "welcome-survives",
}
NEEDS_NO_HEALTH_CONNECT = {"no-health-connect"}
# Older ones allow exact alarms without asking.
NEEDS_ANDROID_14 = {"reminder-permission"}


# The ones that ask nothing of the account's server that a real one cannot be asked for.
ON_REAL_SERVER = {"AccountTest", "AccountErrorsTest", "BackupTest"}


def fits(device, scenario):
    name = scenario[0]
    if name in NEEDS_ANDROID_14:
        return device.sdk >= 34
    if name in NEEDS_HEALTH_CONNECT:
        return device.has_health_connect
    return name not in NEEDS_NO_HEALTH_CONNECT or not device.has_health_connect


def account_server():
    """What a scenario needs to reach the real project; nothing means the stand-in."""
    if "--real-server" not in sys.argv:
        return {}
    import supa

    return {"supabaseUrl": supa.URL, "supabaseKey": supa.KEY, "adminSecret": supa.ADMIN_SECRET}


@contextlib.contextmanager
def reachable(device, url):
    """A server on this machine, under the same address on the device."""
    local = re.fullmatch(r"http://127\.0\.0\.1:(\d+)", url or "")
    port = local and f"tcp:{local.group(1)}"
    if port:
        device.adb("reverse", port, port)
    try:
        yield
    finally:
        if port:
            with undisturbed():
                device.adb("reverse", "--remove", port)


def run_scenario(device, scenario, report):
    name, target, description = scenario
    device.shell("rm", "-rf", DEVICE_SHOTS)
    as_installed(device)
    started = time.time()
    ok, out = device.instrument(
        f"tech.idct.weighttracker.e2e.{target}",
        runId=RUN_ID, **account_server(),
    )
    duration = time.time() - started
    restore_clock(device)

    shots_dir = report / "screenshots" / name
    if shots_dir.exists():
        shutil.rmtree(shots_dir)
    shots_dir.mkdir(parents=True)
    device.adb("pull", DEVICE_SHOTS + "/.", str(shots_dir))
    skipped = shots_dir / "skipped.txt"
    if skipped.exists():
        if ok:
            ok, out = False, f"Called off before it tested anything: {skipped.read_text()}"
        skipped.unlink()
    if not ok and not (shots_dir / "99-at-failure.png").exists():
        # The test takes this picture itself, unless it was ended together with the app.
        png = device.screenshot()
        if png:
            (shots_dir / "99-at-failure.png").write_bytes(png)
    for png in shots_dir.glob("*.png"):
        downscale(png)
    shots = sorted(p.name for p in shots_dir.glob("*.webp"))
    print(f"{name:26s} {'PASS' if ok else 'FAIL'}  {duration:4.0f}s  {len(shots):2d} shots"
          f"  {device.serial}", flush=True)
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
    label = pathlib.Path(filename).stem[3:]
    out, last = [], 0
    for match in ISO_DATE.finditer(label):
        out.append(label[last:match.start()].replace("-", " "))
        out.append(match.group())
        last = match.end()
    out.append(label[last:].replace("-", " "))
    return "".join(out).strip()


def tail_failure(out):
    lines = out.splitlines()
    for i, line in enumerate(lines):
        if (re.match(r"There (was|were) \d+ failure", line) or "FAILURES!!!" in line
                or "INSTRUMENTATION_STATUS: stack=" in line):
            return "\n".join(lines[i:i + 60])
    return "\n".join(lines[-40:])


def render(results, fingerprint, report):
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
against {account_server().get("supabaseUrl", "a stand-in for the account's server")} · device {fingerprint}<br>
The <code>temporal-*</code> scenarios move the emulator's own clock across weeks of the plan and
then only watch: no extra fixtures, no day-change broadcast, no reminder posted by hand. Each caption
below is the date the device believed in when the shot was taken.</p>
<table><tr><th>Scenario</th><th>Result</th><th>Time</th><th>What it proves</th></tr>{rows}</table>
{sections}
"""
    (report / "report.html").write_text(html, encoding="utf-8")


def run_on(targets, chosen, report, full):
    for scenario in chosen:
        if not any(fits(device, scenario) for device in targets):
            wants = ("with Android 14 or newer" if scenario[0] in NEEDS_ANDROID_14 else
                     "without Health Connect" if scenario[0] in NEEDS_NO_HEALTH_CONNECT else
                     "with Health Connect")
            print(f"{scenario[0]:26s} SKIP  no emulator {wants} is up", flush=True)
    with contextlib.ExitStack() as settings:
        for device in targets:
            settings.enter_context(device.test_settings())
            settings.enter_context(reachable(device, account_server().get("supabaseUrl")))
            if full:
                # A full run starts from a clean home screen, or every past run's
                # pinned widgets pile up in the launcher screenshots.
                # Stopped once more after that, for the reason E2eTestBase.emptyLauncher gives.
                device.shell("pm", "clear", "com.google.android.apps.nexuslauncher")
                device.shell("sleep 1; am force-stop com.google.android.apps.nexuslauncher")
                device.shell("input", "keyevent", "KEYCODE_HOME")
        return share_out(targets, chosen, lambda d, s: run_scenario(d, s, report), fits)


def main():
    args = arguments(__doc__, "--skip-build", "--out", "--real-server")
    unknown = [a for a in args if a not in {s[0] for s in SCENARIOS}]
    if unknown:
        sys.exit(f"no such scenario: {', '.join(unknown)}")
    real = "--real-server" in sys.argv
    chosen = [s for s in SCENARIOS if (s[0] in args if args else not real or s[1].split("#")[0] in ON_REAL_SERVER)]

    targets = devices()
    if "--skip-build" not in sys.argv:
        build_and_install(targets)
    out = [a.split("=", 1)[1] for a in sys.argv[1:] if a.startswith("--out=")]
    full = len(chosen) == len(SCENARIOS)
    report = pathlib.Path(out[0]).resolve() if out else REPORT if full else SUBSET
    if (report / "screenshots").exists():
        shutil.rmtree(report / "screenshots")

    results = run_on(targets, chosen, report, full=full)
    render(results, ", ".join(
        d.shell("getprop", "ro.build.fingerprint").strip() for d in targets), report)

    passed = sum(1 for r in results if r["ok"])
    for r in results:
        if not r["ok"]:
            print(f"\n--- {r['name']}\n{r['log'][:2500]}")
    skipped = len(chosen) - len(results)
    print(f"\n{passed}/{len(results)} passed{f', {skipped} skipped' if skipped else ''}"
          f" · report: {report / 'report.html'}")
    sys.exit(0 if passed == len(results) else 1)


if __name__ == "__main__":
    main()
