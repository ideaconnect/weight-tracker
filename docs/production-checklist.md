# Before this ships

The app is feature-complete against the specification, but several things are
configured for development convenience in ways that are wrong for a public
release. Each item below is a decision or a credential someone has to supply —
none of them can be settled from inside the repository.

## Store identity

- Package name: `tech.idct.weighttracker` (already the release
  `applicationId`; the debug build appends `.debug` and never ships).
- Play listing name: **Weight tracker with widgets**. The launcher label stays
  the shorter "Weight Tracker" on purpose — a label that long is ellipsized
  under the icon; the listing name and the label do not have to match.

## Supabase

- [ ] **The project has to exist.** On 2026-12-23 its host name did not resolve
      (NXDOMAIN), so accounts and backup do not work in any build. The scenarios do not
      show it, because they bring a server of their own: `verify_backend.py` and
      `run.py --real-server` do. Free projects are paused when idle; restore it from the
      Supabase dashboard, or create one and update `config.xml`.

**Use a second project for the E2E suite.** Everything in this section follows
from a single choice: whether the project holding real users is also the one the
tests drive. It should not be.

- [ ] **`e2e-admin` must not exist on the production project.** It holds the
      service role and is gated by one static header. It has been narrowed — no
      arbitrary SQL, and every action refuses any address that is not
      `delivered+e2e.*@resend.dev` — but it is still a privileged endpoint that exists
      only for testing. Deploy it to the E2E project only.
- [ ] **Rotate `E2E_ADMIN_SECRET`** if it has ever been shared, and keep the
      copy in `secrets/` backed up somewhere the team can reach: nothing else
      can recover it.
- [x] **Real SMTP is configured on the project** (Resend, 2026-08-29), and
      account email is genuinely delivered: verification, password reset and
      email change all send. Verified end to end — the credentials authenticate,
      a test message reached the admin address, and `e2e/verify_backend.py`
      drives all three flows against the live project.
- [x] **The send-email capture hook is gone** — disabled, then the function
      deleted and its config block removed. Nothing intercepts account mail.
- [x] **`public.auth_mail` is dropped** (migration
      `20260829120000_drop_auth_mail.sql`). Live verification and reset codes are
      no longer stored anywhere.
- [x] **SMTP values live in `secrets/smtp.env`**, not in the committed
      `config.toml`, and `e2e/config-push.sh` refuses to push without them —
      the file used to carry a placeholder host, so any push would have replaced
      working SMTP settings with a dead one.
- [ ] **Decide where the E2E suite runs.** It no longer needs a mail hook (it
      asks GoTrue to mint codes) and it only ever addresses Resend's delivery
      simulator, so it sends nothing real and generates no bounces. What remains
      is `e2e-admin`: a service-role function, narrow and address-guarded, but
      still privileged. Deploying it to a project that holds real users is a
      choice to make deliberately — see the E2E section above.
- [ ] **Push the migrations before the first user**, all of them. A project created after
      2026-05-30 gives a new table no rights by itself, and without
      `20261226120000_backup_grants_and_size.sql` sign-in works and every backup is refused.
      It also refuses a copy of 2 MB or more; five years of daily weights are about 250 KB.
- [ ] **Push the config, and look at what is live afterwards.** `supabase/config.toml` holds
      production values since 2026-12-26 and nothing in it is raised for tests.
      `python3 e2e/check_config.py` holds them without a server and `e2e/verify_backend.py`
      runs the same checks. What an earlier push raised stays raised until the next one, so compare the
      dashboard (Authentication → Rate Limits, and the email provider):
      - `token_verifications` 30 and `sign_in_sign_ups` 30, for 5 minutes and one IP address.
        The auth server does not count wrong tries for an account, so this is the only limit on
        guessing a code.
      - `max_frequency` 60 s between two mails to the same person.
      - `otp_expiry` 900 s. The three mails and the privacy policy say 15 minutes.
      - `email_sent` 30 an hour, for all users together. That is the default and enough for a
        start; once it is reached nobody gets a code, so raise it with the number of sign-ups,
        at most to what the plan at Resend covers.
- [ ] **Run `e2e/verify_backend.py` against the new project.** Its answers to the small look at
      the backup, to `logout?scope=local`, to a second sign-up and to a backup that is too
      large were written from the documentation and the source of auth v2.195.0. No server has
      been asked yet.

## Google Play

- [ ] **The product site has to answer.** https://idct.tech/weight-tracker/ gave
      404 on 2026-12-23 although the Pages workflow is green. The privacy policy
      and the account-deletion page below live there.
- [ ] **A web account-deletion URL.** In-app deletion exists (Account → Delete
      account), which Play requires — but it also requires a publicly reachable
      page where someone can request deletion *without* installing the app. The page
      is written: `website/delete-account/`.
- [ ] **A privacy policy URL**, written in `website/privacy/`. Its text has to match
      what the app says:
      weights stay on the device unless cloud backup is switched on; an email
      address is stored for the account; both are deletable by the user.
- [ ] **The app has to show that policy.** Nothing in it links to the policy, and the
      privacy link in Health Connect's permission screen opens the app at Home:
      `MainActivity` ignores both rationale intents the manifest declares. Google asks
      for this before an app may read health data. It needs the live address first.
- [ ] **Data Safety declaration**: email address collected; weight history and
      plan uploaded only when backup is on; both deletable; nothing shared with
      third parties. The AdMob banner's own disclosures apply too, and Google's consent tool
      sends the IP address and device details before anybody has answered.
- [x] **No `USE_EXACT_ALARM`.** Play grants it only to alarm-clock, timer and
      calendar apps. The reminder uses `SCHEDULE_EXACT_ALARM` — user-revocable,
      denied by default on Android 14+ — and degrades to "within the hour" with a
      settings link when it is not granted. Do not add `USE_EXACT_ALARM` back.
- [ ] **`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` needs a decision.** Section 2
      asks for the exemption alongside background sync, and onboarding says so,
      but Play's Device and Network Abuse policy allows the prompt only where the
      app's core function is otherwise broken. The half-hourly WorkManager sync
      still runs without it, only later: in Doze it waits for a maintenance window. Either drop the permission,
      the prompt (`requestBatteryExemption` in `AppNav.kt`) and the onboarding
      row together, or be ready to justify it in review.

## The build

- [ ] **A real signing key.** `secrets/keystore.properties` supplies
      `storeFile`, `storePassword`, `keyAlias` and `keyPassword`; without it the
      release build falls back to the debug key and logs a warning. Play will
      not accept a debug-signed APK, and the key cannot be changed later without
      losing the listing.
- [x] **Smoke-test the release build on a device.** Done on 2026-08-28: the
      minified release APK signed in against the real project and uploaded a
      backup, so R8 does not break serialization or the HTTP path. Worth
      repeating whenever the proguard rules or the payload change — it is how
      the missing payload `version` field was caught.
- [x] **Real AdMob IDs.** Supplied by `secrets/admob.env` (`APP_ID`, `AD_ID`)
      since 2026-08-29: release builds carry them, debug builds keep Google's
      test units as AdMob policy asks. Without the file the release falls back
      to test values and logs a warning.
- [ ] **Publish the consent message in AdMob.** The app asks through Google's User
      Messaging Platform, and the form itself is made in the AdMob console: Privacy &
      messaging → European regulations → create one for the app, with the privacy policy's
      address, and publish it. A draft is not enough. Until then nobody is asked, and Google
      serves at most limited ads in the EEA, the UK and Switzerland. The form has to load
      within ten seconds, and a long list of ad partners is what slows it down. A message for
      the US states is optional; the app opens it from Settings if there is one.
- [ ] **Check that "Programmatic limited ads" is on in AdMob** (Settings → Account
      information). It is on by default and is meant to stay on: somebody who refuses consent
      still sees a banner, with limited ads (decided 2026-12-26). For that Google keeps data on
      the phone to detect fraud, without consent, and section 6 of the privacy policy says so.
- [ ] **Real Play Billing product ID.** Still a placeholder in
      `app/src/main/res/values/config.xml` (see the README). Settle it before the first
      sale: with another ID in a later version, every earlier buyer looks refunded.
- [ ] **Refund one purchase for real.** With a licence tester: buy, then refund and revoke.
      Open the app online once Google Play has stopped listing the purchase, which starts
      the week, and again 7 days later: the widgets lock, the banner returns and the paywall
      says why. A refund that does not revoke leaves the purchase listed, and the unlock with it.
- [ ] **Try a phone with two Google accounts.** Which of them Google Play lists purchases
      for is not documented, and the paywall advises somebody who paid with the other one.

## Known residual behaviour

Not blockers, but worth deciding on deliberately:

- **Two devices sharing an account** are protected against silent clobbering —
  an upload that would replace a row this device did not write raises a conflict
  and the user chooses — but there is no merge. Whoever chooses "replace" wins.
- **Backup restores wholesale.** There is no partial or per-day recovery, and no
  history of previous backups: the row holds one snapshot.
