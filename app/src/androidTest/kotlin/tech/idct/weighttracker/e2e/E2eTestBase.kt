package tech.idct.weighttracker.e2e

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.core.app.RemoteInput
import androidx.core.os.bundleOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertNotEquals
import org.junit.AssumptionViolatedException
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import tech.idct.weighttracker.MainActivity
import tech.idct.weighttracker.data.account.SupabaseAuth
import tech.idct.weighttracker.data.account.SupabaseClient
import tech.idct.weighttracker.data.ads.AdConsent
import tech.idct.weighttracker.data.billing.BillingManager
import tech.idct.weighttracker.data.db.AppDatabase
import tech.idct.weighttracker.data.repo.WeightRepository
import tech.idct.weighttracker.debug.SeedData
import tech.idct.weighttracker.domain.ThemeChoice
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.AppViewModel
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.nav.WeightTrackerApp
import tech.idct.weighttracker.ui.screens.WidgetPicture
import tech.idct.weighttracker.ui.theme.DarkWtColors
import tech.idct.weighttracker.ui.theme.LightWtColors
import tech.idct.weighttracker.ui.theme.WeightTrackerTheme
import tech.idct.weighttracker.ui.theme.WtColors
import tech.idct.weighttracker.ui.theme.WtTheme
import tech.idct.weighttracker.widget.WidgetData
import tech.idct.weighttracker.widget.WidgetKind
import tech.idct.weighttracker.widget.WidgetPalette
import tech.idct.weighttracker.widget.WidgetUpdater
import tech.idct.weighttracker.work.Reminder
import tech.idct.weighttracker.work.ReminderReceiver
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * The scenarios run on the real emulator UI, and against the real Supabase project when
 * `run.py --real-server` names it. Privileged calls (reading verification codes, deleting
 * test users) then go through the e2e-admin edge function; its secret arrives as an
 * instrumentation argument at run time and is never part of any APK. Without that the
 * account's server is [StandInServer], on the phone itself.
 */
abstract class E2eTestBase {

    @get:Rule
    val compose = createEmptyComposeRule()

    protected val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    protected val device: UiDevice by lazy { UiDevice.getInstance(instrumentation) }
    protected val app: Context get() = instrumentation.targetContext.applicationContext
    protected val repo: WeightRepository get() = WeightRepository.get(app)

    private var scenario: ActivityScenario<MainActivity>? = null
    private var shot = 0
    private val ownedAccounts = linkedSetOf<String>()

    /**
     * The emulator's own clock, for the scenarios that have to see more than one
     * day. Untouched unless a scenario travels; see [DeviceClock].
     */
    protected val clock: DeviceClock by lazy { DeviceClock(device) }

    /** Answers for Google when the app asks about ads. See [StandInConsent]. */
    protected val google = StandInConsent()

    @Before
    fun answerForGoogle() {
        AdConsent.platformForTests = google
    }

    /** The account's server on the phone. Started by whoever needs it first. */
    protected val server: StandInServer by lazy { StandInServer().also { serverStarted = true } }
    private var serverStarted = false

    private var standsIn = false

    /** From here on the app and [admin] talk to [server], whatever the run was given. */
    protected fun standInAccount() {
        standsIn = true
        SupabaseClient.urlForTests = server.url
        SupabaseClient.keyForTests = null
    }

    private val realServer: String? =
        InstrumentationRegistry.getArguments().getString("supabaseUrl")

    @Before
    fun chooseServer() {
        if (realServer == null) return standInAccount()
        SupabaseClient.urlForTests = realServer
        SupabaseClient.keyForTests = arg("supabaseKey")
    }

    /**
     * What is cleared up after a scenario, however it went, and what is kept of one that went
     * wrong. A rule and not an `@After`: those have closed the app before anybody hears of a
     * failure, and the picture of it showed the launcher.
     */
    @get:Rule(order = 1)
    val ending = object : TestWatcher() {
        override fun failed(e: Throwable, description: Description) {
            runCatching { device.takeScreenshot(File(pictures, "99-at-failure.png")) }
        }

        /** To JUnit a test that was called off is one that passed. `run.py` looks for this file. */
        override fun skipped(e: AssumptionViolatedException, description: Description) =
            File(pictures, "skipped.txt").writeText(e.message.orEmpty())

        override fun finished(description: Description) {
            try {
                scenario?.close()
            } finally {
                scenario = null
                AdConsent.platformForTests = null
                BillingManager.playForTests = null
                SupabaseClient.urlForTests = null
                SupabaseClient.keyForTests = null
                WidgetUpdater.pinsForTests = null
                if (serverStarted) runCatching { server.close() }
                // A scenario that failed half-way through a fortnight of time travel must not
                // leave the emulator, and every scenario after it, living in the future.
                runCatching { clock.release() }
                // Nor a live, verified account on the real project, reachable with a password
                // that is committed in this repository.
                ownedAccounts.forEach { email -> runCatching { deleteUser(email) } }
                ownedAccounts.clear()
            }
        }
    }

    /**
     * A per-run address, so two runs — or two machines — never collide, and no
     * scenario can read a verification code left behind by an earlier one.
     */
    protected fun testEmail(name: String): String {
        val email = "delivered+e2e.$name.$runId@resend.dev"
        ownedAccounts += email
        return email
    }

    private val runId: String by lazy {
        InstrumentationRegistry.getArguments().getString("runId")
            ?: (System.currentTimeMillis() % 1_000_000L).toString()
    }

    // ---- backend admin -----------------------------------------------------

    private fun arg(key: String): String =
        InstrumentationRegistry.getArguments().getString(key)
            ?: error("missing instrumentation argument -e $key")

    protected fun admin(action: String, vararg fields: Pair<String, Any>): JSONObject {
        if (standsIn) return server.admin(action, fields.toMap())
        val body = JSONObject().put("action", action)
        fields.forEach { (k, v) -> body.put(k, v) }
        val conn = URL("$realServer/functions/v1/e2e-admin")
            .openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("x-admin-secret", arg("adminSecret"))
        conn.doOutput = true
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        val ok = conn.responseCode in 200..299
        val text = (if (ok) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        conn.disconnect()
        check(ok) { "admin $action failed: ${conn.responseCode} $text" }
        return JSONObject(text.ifBlank { "{}" })
    }

    protected fun deleteUser(email: String) {
        admin("delete_user", "email" to email)
    }

    protected fun createConfirmedUser(email: String, password: String) {
        deleteUser(email)
        admin("create_user", "email" to email, "password" to password)
    }

    /**
     * The six-digit code the user would read in their inbox.
     *
     * Account mail is really delivered now, so there is no inbox to scrape: GoTrue
     * mints the same OTP on demand instead, without sending. The flow under test is
     * unchanged — the app still triggers the real send, and this is only how the
     * test learns what the user would have read.
     */
    protected fun waitForCode(
        email: String,
        type: String,
        /** The address that owns the account; only an email change needs it. */
        currentEmail: String? = null,
    ): String {
        val code = when (type) {
            "email_change" -> admin(
                "generate_otp",
                "type" to "email_change_new",
                "email" to (currentEmail ?: error("an email change needs the current address")),
                "new_email" to email,
            )

            else -> admin("generate_otp", "type" to type, "email" to email)
        }.optString("email_otp")
        check(code.length == 6) { "could not obtain a $type code for $email" }
        return code
    }

    protected fun serverBackup(email: String): JSONObject? =
        admin("get_backup", "email" to email).optJSONObject("backup")

    protected fun openAccount() {
        tapTab("Settings")
        tap("Account & backup")
    }

    protected fun signIn(email: String, password: String) {
        waitFor("Create an account")
        typeInto("EMAIL", email)
        typeInto("PASSWORD", password)
        tap("Sign in")
    }

    /** Up to the panel that asks for the emailed code. */
    protected fun signUp(email: String, password: String) {
        tap("Create an account")
        typeInto("EMAIL", email)
        typeInto("PASSWORD · AT LEAST 6 CHARACTERS", password)
        tap("Create account")
        waitFor("Check your email")
    }

    /** What a new account is asked once its code was right. */
    protected fun answerBackupQuestion(yes: Boolean) {
        waitFor("Back up your weights to this account?")
        tap(if (yes) "Back up" else "Not now")
        waitUntilGone("Back up your weights to this account?")
    }

    /** The real server sends one address no more than one message a minute. */
    protected fun waitForTheNextMail() {
        if (!standsIn) SystemClock.sleep(61_000)
    }

    /** What the app wrote to the log since it was started, which any adb and bug report can read. */
    protected fun assertNotInTheLog(vararg private: String) {
        val log = device.executeShellCommand("logcat -d --pid=${android.os.Process.myPid()}")
        private.forEach { check(it !in log) { "\"$it\" is in the log" } }
    }

    // ---- device state ------------------------------------------------------

    /** Every scenario starts from a state it fully owns. */
    protected fun resetApp(
        seed: Boolean = false,
        behind: Boolean = false,
        unlock: Boolean = false,
        /** Leave the daily reminder switched on and its alarm armed. */
        reminder: Boolean = false,
        /** The reminder's time as minutes past midnight; null keeps the default 08:00. */
        reminderMinute: Int? = null,
        /** A plan whose target date has gone by with the goal not reached. */
        missed: Boolean = false,
        stopped: Boolean = false,
        /** Today's reading arrives from Health Connect rather than by hand. */
        syncedToday: Boolean = false,
        signedIn: Pair<String, String>? = null,
    ) = runBlocking {
        // A launcher dialog left by an earlier scenario — the pin confirmation, when
        // a placement failed — is closed before this one starts.
        device.findObjects(By.text("Cancel"))
            .firstOrNull { it.applicationPackage != app.packageName }
            ?.click()
        repo.deleteAllData()
        // Kilograms, wherever the emulator says it lives: a new install follows its region.
        repo.updateSettings { it.copy(unit = WeightUnit.KG) }
        // Section 13 keeps the entitlement through Delete-all-data, so a scenario
        // that unlocked the widgets left the next fifty unlocked as well: the
        // backup scenario's Settings photograph said "Widgets unlocked" off a seed
        // that asked for nothing of the kind. The state a scenario owns includes
        // this row.
        repo.setUnlocked(unlock)
        app.getSharedPreferences("wt_account", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("wt_backup", Context.MODE_PRIVATE).edit().clear().commit()
        // The alarm-side mirror — what the daily alarm was last armed for, and the
        // last day it was delivered. It survives deleteAllData, and a scenario that
        // travels to a new day would otherwise inherit the previous scenario's idea
        // of which reminder had already been sent.
        app.getSharedPreferences("reminder", Context.MODE_PRIVATE).edit().clear().commit()
        if (seed) SeedData.seed(
            app,
            behind = behind,
            unlock = unlock,
            reminder = reminder,
            reminderMinute = reminderMinute,
            missed = missed,
            stopped = stopped,
            syncedToday = syncedToday,
        )
        repo.updateSettings { it.copy(onboardingComplete = true) }
        if (signedIn != null) {
            val auth = SupabaseAuth(app, SupabaseClient(app))
            val outcome = auth.signIn(signedIn.first, signedIn.second)
            check(outcome is SupabaseAuth.Outcome.Ok) { "test sign-in failed: $outcome" }
            repo.updateSettings { it.copy(signedInEmail = signedIn.first) }
        }
    }

    /** The phone before the first start: no settings, so the welcome is due and the unit is the region's. */
    protected fun newInstall() {
        resetApp()
        runBlocking { AppDatabase.get(app).settings().deleteAll() }
    }

    protected fun launchApp() {
        scenario?.close()
        val intent = Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        scenario = ActivityScenario.launch<MainActivity>(intent)
        density = app.resources.displayMetrics.density
        compose.waitForIdle()
    }

    /** What a change of theme or font size does: the same screen, built again. */
    protected fun rebuildScreen() {
        checkNotNull(scenario) { "launchApp first" }.recreate()
        compose.waitForIdle()
    }

    /**
     * [content] in place of the app, for a state that the phone cannot be put into from here,
     * in the space and at the text size it is to be looked at: the phone's own unless given.
     */
    protected fun show(
        width: Dp? = null,
        fontScale: Float? = null,
        height: Dp? = null,
        behind: Boolean = false,
        content: @Composable () -> Unit,
    ) = draw { _ ->
        WeightTrackerTheme(themeChoice = ThemeChoice.LIGHT, behindPlan = behind) {
            Window(width, height, fontScale) {
                Box(Modifier.fillMaxSize().background(WtTheme.colors.background).safeDrawingPadding()) { content() }
            }
        }
    }

    /** The whole app, as it is in a window of that size on a phone with that text size. */
    protected fun showApp(width: Dp, height: Dp, fontScale: Float) = draw { activity ->
        val viewModel = ViewModelProvider(activity)[AppViewModel::class.java]
        Window(width, height, fontScale) { WeightTrackerApp(viewModel, initialRoute = null, onRouteConsumed = {}) }
    }

    private fun draw(content: @Composable (MainActivity) -> Unit) {
        launchApp()
        onActivity { activity -> activity.setContent { content(activity) } }
        compose.waitForIdle()
    }

    /** As Android moves the app when something else covers it, or takes its place. */
    protected fun moveTo(state: Lifecycle.State) {
        checkNotNull(scenario) { "launchApp first" }.moveToState(state)
        // The activity is there a moment before those who watch its lifecycle hear of it.
        instrumentation.waitForIdleSync()
    }

    protected fun <T : Any> onActivity(read: (MainActivity) -> T): T {
        lateinit var answer: T
        checkNotNull(scenario) { "launchApp first" }.onActivity { answer = read(it) }
        return answer
    }

    /** Pixels to the dp in what is on screen: the phone's own, unless [Window] drew it smaller. */
    protected var density = 0f
        private set

    /** What a layout sees of a window. One that is larger than the phone is drawn smaller. */
    @Composable
    private fun Window(width: Dp?, height: Dp?, fontScale: Float?, content: @Composable () -> Unit) {
        BoxWithConstraints {
            val fit = minOf(1f, width?.let { maxWidth / it } ?: 1f, height?.let { maxHeight / it } ?: 1f)
            val phone = LocalDensity.current
            val inside = Density(phone.density * fit, fontScale ?: phone.fontScale)
            val size = DpSize(width ?: (maxWidth / fit), height ?: (maxHeight / fit))
            SideEffect { density = inside.density }
            val pixels = with(inside) { IntSize(size.width.roundToPx(), size.height.roundToPx()) }
            CompositionLocalProvider(
                LocalDensity provides inside,
                LocalWindowInfo provides WindowOf(pixels, LocalWindowInfo.current),
            ) {
                Box(Modifier.size(size).clipToBounds()) { content() }
            }
        }
    }

    private class WindowOf(override val containerSize: IntSize, phone: WindowInfo) : WindowInfo by phone

    /**
     * The launcher's own way in, and the only one that survives being sent to the
     * background and brought back: ActivityScenario cannot follow an activity
     * through a stop and a fresh intent, and its teardown fails afterwards.
     */
    protected fun startAppByIntent() {
        app.startActivity(
            Intent(app, MainActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        compose.waitForIdle()
    }

    /**
     * Home, and the app really gone. Pressing it is a request, not an event: on a loaded
     * emulator the launcher arrives a moment later, and what was started in between is
     * covered by it. Nor does "it came back" mean anything before it has left.
     */
    protected fun goHome() {
        device.pressHome()
        pollUntil(timeoutMs = 15_000, intervalMs = 200) {
            device.currentPackageName != app.packageName
        }
    }

    /**
     * Home, then back into the running instance — no CLEAR_TASK, so the activity
     * and its view model are the ones that were already there.
     *
     * [pauseMs] is not padding: `ui` is shared with `WhileSubscribed(5_000)` and
     * collected with `collectAsStateWithLifecycle`, so the flow behind it only
     * really stops five seconds after the screen does. A shorter trip to the home
     * screen leaves the old collector running and the date it captured with it.
     */
    protected fun backgroundApp(pauseMs: Long = 7_000) {
        goHome()
        SystemClock.sleep(pauseMs)
        // An app that comes back to the front on its own is a bug, and PLAN/05 saw
        // one: MainActivity STOPPED, then RESTARTED and RESUMED four seconds later
        // with nobody touching the device, and PAUSED again before the harness had
        // done anything. Whatever the cause — the ad SDK's unpaused banner was the
        // best suspect and is now paused with the activity — the way to know it has
        // not come back is to look, and to look on every scenario that ever leaves
        // the app rather than once in a log. It also matters to what the app then
        // reads: a resume restarts the five-second grace that keeps the ui flow
        // alive, which is the whole reason [pauseMs] exists.
        assertNotEquals(
            "the app came back to the foreground on its own during the $pauseMs ms it was away",
            app.packageName,
            device.currentPackageName,
        )
    }

    /**
     * Home is up and has its numbers.
     *
     * "Today's target" was the marker, and it stopped being one: a plan that has
     * been reached has no target for today, it has a level to hold, so that card
     * says "Holding" instead (PLAN/04). "vs last week" is the card beside it and
     * says the same thing in every state.
     */
    protected fun waitForHome() = waitFor(Format.VS_LAST_WEEK)

    protected fun foregroundApp() {
        app.startActivity(
            Intent(app, MainActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        compose.waitForIdle()
    }

    // ---- compose helpers ---------------------------------------------------

    protected fun node(text: String, substring: Boolean = false): SemanticsNodeInteraction =
        compose.onAllNodes(hasText(text, substring = substring)).onFirst()

    /** The colour [text] is really drawn in, which nothing in the semantics says. */
    protected fun colourOf(text: String): Color {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onAllNodes(hasText(text), useUnmergedTree = true).onFirst()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.first().layoutInput.style.color
    }

    /** The palette the app is drawn in, for [colourOf]. */
    protected val colours: WtColors
        get() {
            val night = app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return if (night == Configuration.UI_MODE_NIGHT_YES) DarkWtColors else LightWtColors
        }

    protected fun waitFor(text: String, substring: Boolean = false, timeoutMs: Long = 25_000) {
        compose.waitUntil(timeoutMs) {
            compose.onAllNodes(hasText(text, substring = substring))
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    /**
     * The opposite wait: for [text] to have left the screen. Needed wherever the
     * next step is a photograph — a sheet that has been told to close and a sheet
     * that has closed look the same to [waitFor], and two of the fifteen-day
     * scenario's mornings were photographed with the keypad still up.
     */
    protected fun waitUntilGone(text: String, substring: Boolean = false, timeoutMs: Long = 25_000) {
        compose.waitUntil(timeoutMs) {
            compose.onAllNodes(hasText(text, substring = substring))
                .fetchSemanticsNodes().isEmpty()
        }
    }

    /** Taps the clickable carrying [text] — merged semantics, so a button's or
     * row's whole surface matches while a plain title does not. */
    protected fun tap(text: String, substring: Boolean = false) {
        waitFor(text, substring)
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(text, substring = substring) and hasClickAction())
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(hasText(text, substring = substring) and hasClickAction())
            .onFirst()
            // The keyboard takes half of the screen and may have pushed it out of reach. What
            // stands in nothing that scrolls is tapped where it is.
            .also { runCatching { it.performScrollTo() } }
            .performClick()
        compose.waitForIdle()
    }

    /**
     * The same, for a control that may be below the fold. performClick on a node
     * whose centre is off-screen throws rather than scrolling to it.
     */
    protected fun tapInScroll(text: String, substring: Boolean = false) {
        waitFor(text, substring)
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(text, substring = substring) and hasClickAction())
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(hasText(text, substring = substring) and hasClickAction())
            .onFirst().performScrollTo().performClick()
        compose.waitForIdle()
    }

    /** A bottom-bar tab, by its role: the chart has a "Plan" too, and Home a "Settings". */
    protected fun tapTab(label: String) {
        val tab = hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        compose.waitUntil(15_000) { compose.onAllNodes(tab).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(tab).performClick()
        compose.waitForIdle()
    }

    protected fun tapByDescription(description: String) {
        compose.onAllNodes(hasContentDescription(description)).onFirst().performClick()
        compose.waitForIdle()
    }

    protected fun shows(text: String, substring: Boolean = false): Boolean =
        compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()

    protected fun assertNotVisible(text: String) {
        val nodes = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes()
        check(nodes.isEmpty()) { "\"$text\" should not be on screen, but is" }
    }

    /** The same for a while, for a message that something still under way may bring. */
    protected fun assertStaysAway(text: String, forMs: Long = 3_000) {
        val until = SystemClock.uptimeMillis() + forMs
        while (SystemClock.uptimeMillis() < until) {
            compose.waitForIdle()
            assertNotVisible(text)
        }
    }

    protected fun typeInto(tag: String, value: String) {
        compose.onNodeWithTag(tag).performTextClearance()
        compose.onNodeWithTag(tag).performTextInput(value)
        compose.waitForIdle()
    }

    /**
     * Types a weight on the log sheet's keypad and saves.
     *
     * The keys are found by tag rather than by the digit on them. Matching the
     * text picked the wrong node the moment a digit was repeated — "77.0" put a
     * "7" on the display, and the merged node covering the sheet then carried the
     * text "7" and a click action too, so the tap landed in the middle of the
     * keypad and typed a 5.
     */
    protected fun logWeightViaKeypad(digits: String) {
        waitFor("Log weight")
        typeOnKeypad(digits)
        tap("Save")
    }

    protected fun typeOnKeypad(keys: String) = keys.forEach { key ->
        compose.onNodeWithTag("key-$key").performClick()
        compose.waitForIdle()
    }

    /** Another day for the log sheet that is open, from the calendar behind its date. */
    protected fun chooseDay(day: LocalDate) {
        compose.onNodeWithTag("log-day").performClick()
        waitFor("Choose")
        inTheCalendar(day).performClick()
        tap("Choose")
        waitUntilGone("Choose")
        compose.onNodeWithTag("log-day").assertTextContains(day.toString(), substring = true)
    }

    /** [day] in the open calendar, which is turned to its month first. */
    protected fun inTheCalendar(day: LocalDate): SemanticsNodeInteraction {
        val name = day.format(DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH))
        val cells = compose.onAllNodes(hasText(name, substring = true) and hasClickAction())
        val arrow = if (day > LocalDate.now()) "Change to next month" else "Change to previous month"
        // The months beside the one in sight are there too, outside the window.
        fun inSight() = cells.fetchSemanticsNodes().any { it.boundsInRoot.width > it.size.width / 2f }
        repeat(30) { if (!inSight()) tapByDescription(arrow) }
        return cells.onFirst()
    }

    protected fun pollUntil(
        timeoutMs: Long = 30_000,
        intervalMs: Long = 1_000,
        condition: () -> Boolean,
    ) {
        val until = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < until) {
            if (condition()) return
            SystemClock.sleep(intervalMs)
        }
        error("condition not met within ${timeoutMs}ms")
    }

    // ---- system UI ---------------------------------------------------------

    /**
     * Google Password Manager offers to save the password the moment credentials
     * are submitted, in a sheet over the app. It is the emulator's, not the app's,
     * and it sat across every sign-up and sign-in photograph; "Not now" is what a
     * person taps.
     */
    protected fun dismissAutofillPrompt() {
        tapSystemButton("Not now", timeoutMs = 4_000)
    }

    /**
     * Taps a button the *system* is showing — the launcher's pin confirmation —
     * and never one of the app's own. The candidates are tried in order and
     * anything this package drew is skipped: the launcher's "Add automatically"
     * takes a moment to appear, and until it did the gallery's own "Add to home
     * screen" underneath matched first, which asked the launcher to pin the widget
     * a second time. The copy sat on the launcher for the rest of the scenario,
     * and in one run it kept the colour it was pinned with — which the pixel count
     * read as a widget that had not noticed the day change, on a day the others had.
     */
    protected fun tapSystemButton(vararg labels: String, timeoutMs: Long = 12_000): Boolean {
        val until = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < until) {
            for (label in labels) {
                val obj = listOf(By.text(label), By.textStartsWith(label), By.descStartsWith(label))
                    .flatMap { selector -> device.findObjects(selector) }
                    .firstOrNull { it.applicationPackage != app.packageName }
                if (obj != null) {
                    obj.click()
                    return true
                }
            }
            SystemClock.sleep(400)
        }
        return false
    }

    /**
     * Settings → Widgets, the gallery every widget scenario places from. Shared
     * because two scenarios now place widgets and the flow is fiddly enough that
     * two copies of it would drift.
     */
    protected fun openWidgetGallery() {
        tapTab("Settings")
        tap("Widgets unlocked")
        waitFor("Unlocked · ads off")
        galleryPictures()
    }

    /** The gallery's six pictures, once each has its widget in it. They arrive a moment later. */
    protected fun galleryPictures(): List<ViewGroup> {
        var pictures = emptyList<ViewGroup>()
        pollUntil(timeoutMs = 15_000, intervalMs = 100) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                pictures = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .flatMap { WidgetViews.all(it.window.decorView) }.filterIsInstance<WidgetPicture>()
            }
            pictures.isNotEmpty() && pictures.all { it.childCount > 0 }
        }
        return pictures
    }

    /** Nothing on the launcher, so whatever is placed next lands on its first page. */
    protected fun emptyLauncher() {
        val launcher = "com.google.android.apps.nexuslauncher"
        device.executeShellCommand("pm clear $launcher")
        device.pressHome()
        // Android starts it again by itself, now and then while it is still being cleared. That
        // start fails, and every screen after it waits for a process that does not come.
        repeat(5) {
            if (device.wait(Until.hasObject(By.pkg(launcher)), 5_000) == true) return SystemClock.sleep(1_500)
            device.executeShellCommand("am force-stop $launcher")
            device.pressHome()
        }
        error("the launcher does not start again")
    }

    /**
     * How many of [kind] are placed. Asked of Android by id: `dumpsys appwidget` names every
     * provider that is installed, so looking for a name in it was true of an empty launcher.
     */
    protected fun placed(kind: String): Int = AppWidgetManager.getInstance(app)
        .getAppWidgetIds(ComponentName(app, WidgetKind.valueOf(kind).receiver)).size

    /** Pins the widget named by [kind] — a WidgetKind — from the gallery. The
     * confirmation is the launcher's own dialog, so UiAutomator taps it. */
    protected fun placeWidget(kind: String) {
        val before = placed(kind)
        compose.onNodeWithTag("widget-$kind").performScrollTo().performClick()
        compose.waitForIdle()
        tap("Add to home screen")
        val added = tapSystemButton("Add automatically", "Add to home screen", "ADD", "Add")
        // Whatever the launcher did show stays on its task if this throws, and the
        // scenarios after a failed placement all read a stale day on Home until one
        // of them cleared the launcher. Close it before giving up.
        if (!added) device.pressBack()
        check(added) { "the launcher never offered to pin the $kind widget" }
        pollUntil { placed(kind) > before }
        SystemClock.sleep(1_500)
    }

    /**
     * Whether an alarm under [action] is pending. Only a pending entry has its
     * `tag=` line followed by the `type=… origWhen=` line; the removal history
     * repeats the tag, so a plain contains() would never see a cancel.
     */
    protected fun pendingAlarm(action: String): Boolean {
        val dump = device.executeShellCommand("dumpsys alarm")
        return Regex("""tag=\*walarm\*:${Regex.escape(action)}\s*\n\s*type=RTC_WAKEUP origWhen=""")
            .containsMatchIn(dump)
    }

    /** The receiver, exactly as SystemUI would send it an inline reply. */
    protected fun replyInline(text: String) {
        val intent = Intent(app, ReminderReceiver::class.java).setAction(Reminder.ACTION_LOG)
        RemoteInput.addResultsToIntent(
            arrayOf(RemoteInput.Builder(Reminder.KEY_WEIGHT_INPUT).build()),
            intent,
            bundleOf(Reminder.KEY_WEIGHT_INPUT to text),
        )
        app.sendBroadcast(intent)
    }

    protected fun grantHealthPermissions() {
        listOf(
            "android.permission.health.READ_WEIGHT",
            "android.permission.health.WRITE_WEIGHT",
        ).forEach { permission ->
            device.executeShellCommand("pm grant ${app.packageName} $permission")
        }
    }

    protected fun grantBackgroundRead() {
        device.executeShellCommand(
            "pm grant ${app.packageName} android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"
        )
    }

    // ---- the launcher, read off its own pixels ------------------------------

    /**
     * §6's colour as the tests see it. A screenshot in the report shows a reader
     * that the widgets turned amber; this counts the pixels.
     *
     * Both counts come from the top of the screen, above the dock and the search
     * bar, so the wallpaper and the app icons — which carry plenty of yellows of
     * their own — cannot be mistaken for a status colour.
     *
     * It lived in `TemporalTest` until PLAN/07 needed it for the opposite question,
     * whether a locked widget shows *no* status colour at all. One reader, so the
     * two cannot disagree about what green is.
     */
    protected data class StatusPixels(val onTrack: Int, val behind: Int) {
        override fun toString() = "on-track $onTrack px, behind $behind px"
    }

    /** Whether the launcher is showing [text] — the widget's own rendered words. */
    protected fun onLauncher(text: String): Boolean =
        device.wait(Until.hasObject(By.text(text)), 10_000) == true

    /** The opposite, asked once: for a launcher already seen to have been redrawn. */
    protected fun notOnLauncher(text: String): Boolean = !device.hasObject(By.text(text))

    protected fun statusPixels(): StatusPixels {
        val palette = WidgetPalette(dark = runBlocking { WidgetData.load(app).dark }, behind = false)
        val raw = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            ?: error("could not photograph the launcher")
        val shot = if (raw.config == Bitmap.Config.HARDWARE) {
            raw.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            raw
        }
        val width = shot.width
        val height = (shot.height * 0.55f).toInt()
        val pixels = IntArray(width * height)
        shot.getPixels(pixels, 0, width, 0, 0, width, height)
        var onTrack = 0
        var behind = 0
        for (pixel in pixels) {
            if (near(pixel, palette.onTrack)) onTrack++
            if (near(pixel, palette.behindColor)) behind++
        }
        return StatusPixels(onTrack, behind)
    }

    /**
     * How far a screenshot's pixel may sit from the palette's own colour and still
     * count. Screenshots go through the compositor, and a widget's rounded corners
     * and antialiasing put every edge pixel somewhere between the two.
     */
    private val COLOUR_TOLERANCE = 26

    private fun near(pixel: Int, colour: Int): Boolean =
        abs((pixel shr 16 and 0xFF) - (colour shr 16 and 0xFF)) <= COLOUR_TOLERANCE &&
            abs((pixel shr 8 and 0xFF) - (colour shr 8 and 0xFF)) <= COLOUR_TOLERANCE &&
            abs((pixel and 0xFF) - (colour and 0xFF)) <= COLOUR_TOLERANCE

    // ---- evidence ----------------------------------------------------------

    /** Numbered so the report shows the story in order. */
    protected fun screenshot(name: String) {
        compose.waitForIdle()
        SystemClock.sleep(350)
        shot += 1
        device.takeScreenshot(File(pictures, "%02d-%s.png".format(shot, name)))
    }

    private val pictures get() = File(app.getExternalFilesDir(null), "e2e").apply { mkdirs() }
}
