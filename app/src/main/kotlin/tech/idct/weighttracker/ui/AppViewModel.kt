package tech.idct.weighttracker.ui

import android.app.Activity
import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tech.idct.weighttracker.data.account.BackupService
import tech.idct.weighttracker.data.account.SupabaseAuth
import tech.idct.weighttracker.data.account.SupabaseClient
import tech.idct.weighttracker.data.ads.AdConsent
import tech.idct.weighttracker.data.billing.BillingManager
import tech.idct.weighttracker.data.export.CsvExport
import tech.idct.weighttracker.data.health.HealthConnectManager
import tech.idct.weighttracker.data.health.SyncService
import tech.idct.weighttracker.data.repo.ThemePrefs
import tech.idct.weighttracker.data.repo.WeightRepository
import tech.idct.weighttracker.domain.AppSettings
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.PlanPace
import tech.idct.weighttracker.domain.PlanStats
import tech.idct.weighttracker.domain.SuggestedPlan
import tech.idct.weighttracker.domain.ThemeChoice
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.Unlock
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.widget.WidgetKind
import tech.idct.weighttracker.widget.WidgetUpdater
import tech.idct.weighttracker.work.DayChange
import tech.idct.weighttracker.work.HealthSyncWorker
import tech.idct.weighttracker.work.Reminder
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

/**
 * A plan the user has finished describing but not yet started: everything the edit
 * screen settled, less the starting weight, which §3 takes from today and which the
 * start dialog is about to establish.
 */
data class PlanDraft(
    val targetKg: Float,
    val mode: PlanMode,
    val targetDate: LocalDate?,
    val ratePerWeek: Float?,
    /** The weight all this was chosen against; null where none was known. */
    val fromKg: Float?,
)

/** The plan suggested in place of a stopped one, as something the start flow can take. */
fun SuggestedPlan.toDraft(): PlanDraft =
    PlanDraft(plan.targetKg, plan.mode, plan.targetDate, plan.ratePerWeek, fromKg = plan.startKg)

/** Overlays: sheets, dialogs and the notification preview. */
sealed interface Overlay {
    data object None : Overlay
    data object LogSheet : Overlay

    /** [figureKg] is the figure the sheet opens on. */
    data class EditEntry(val entry: WeightEntry, val figureKg: Float = entry.kg) : Overlay

    data object Paywall : Overlay
    data class WidgetInfo(val kind: WidgetKind) : Overlay
    data object NotificationPreview : Overlay
    data object ConfirmDeleteAll : Overlay

    /**
     * Deleting one day, confirmed first. It is one tap on a bin icon and it is
     * irreversible — and, §4, it leaves a tombstone, so the day stays empty
     * against Health Connect until it is logged by hand again. Neither of those
     * was said anywhere.
     *
     * [figureKg] is what the edit sheet stood at, for whoever keeps the entry.
     */
    data class ConfirmDeleteEntry(val entry: WeightEntry, val figureKg: Float) : Overlay

    /** §3: a plan cannot start until today has a weight. [draft] is what is waiting. */
    /** [turned] once today's weight has turned the plan round, and the dialog says so. */
    data class StartPlan(val draft: PlanDraft, val turned: Boolean = false) : Overlay
}

data class AppUiState(
    val loading: Boolean = true,
    val entries: List<WeightEntry> = emptyList(),
    val plan: Plan? = null,
    val settings: AppSettings = AppSettings(),
    val unlock: Unlock = Unlock(),
    val today: LocalDate = LocalDate.now(),
) {
    val unlocked: Boolean get() = unlock.unlocked
    val stats: PlanStats? = plan?.let { PlanMath.stats(it, entries, today) }
    val behind: Boolean get() = stats?.behind == true
    /** The last weight up to today: a row dated after it is not the current one. */
    val lastEntry: WeightEntry? get() = entries.lastOrNull { !it.date.isAfter(today) }
    val currentKg: Float? get() = lastEntry?.kg
    val hasEntries: Boolean get() = entries.isNotEmpty()

    /**
     * Restoring a finished plan during onboarding used to raise the trophy over the
     * setup flow, whose "Set a new goal" button then abandoned the rest of it.
     */
    val showSuccess: Boolean = settings.onboardingComplete &&
        stats?.reached == true && settings.celebratedPlanKey != plan?.key

    /**
     * The other ending: the target date went by with the goal not reached. Shown
     * once, on the same terms as the trophy, and never at the same time — [PlanStats]
     * cannot be both reached and missed.
     */
    val showMissed: Boolean = settings.onboardingComplete && !showSuccess &&
        stats?.missed == true && settings.missedPlanKey != plan?.key
}

/** Only used when a goal is set before any weight has ever been logged. */
const val DEFAULT_START_KG = 80f

/** The two ways out of an account. Both wait for the server, and their row says so. */
enum class Leaving { SIGN_OUT, DELETE }

/** Creating an account has three endings, and two of them are not errors. */
sealed interface SignUpOutcome {
    data object CodeSent : SignUpOutcome
    data object AlreadyRegistered : SignUpOutcome
    data class Failed(val message: String) : SignUpOutcome
}

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = WeightRepository.get(app)
    val health = HealthConnectManager(app)
    private val syncService = SyncService(app, repo, health)
    val billing = BillingManager(app, repo)
    val adConsent = AdConsent(app)
    private val supabase = SupabaseClient(app)
    val auth = SupabaseAuth(app, supabase)
    val backup = BackupService(app, supabase, auth, repo)

    /**
     * Today's date, and the same one the widgets use.
     *
     * Every derived number — the plan's target for today, ahead/behind, the day
     * index the chart draws "today" at — hangs off it, and it used to be a private
     * flow of this view model's own, ticking at midnight, with a comment saying
     * "re-subscription on resume restarts the flow, so a return from the background
     * also picks up the current day".
     *
     * That was the assumption and it is not true. `ui` is shared with
     * `WhileSubscribed(5_000)`, so a return inside five seconds never unsubscribes
     * and never re-subscribes: nothing restarts, and the screen keeps the day it
     * had. A person switching apps for a moment across midnight sees yesterday's
     * plan line; so does one whose phone corrects its clock while the app sits in
     * the recents. It cost four temporal scenarios a full run, where the harness's
     * seven-second pause was cut short by the app being resumed by something else
     * (PLAN/05) and the real return landed inside the grace.
     *
     * [DayChange.today] is a StateFlow that several people keep honest — the
     * midnight alarm, `PlanRefreshWorker`'s hourly beat, `BootReceiver` on
     * TIME_SET and TIMEZONE_CHANGED, [onAppResumed] below, and the tick in `init`
     * for a screen left open — and it conflates, so saying the same day twice
     * costs nothing. Reading it here makes the app and the launcher agree about
     * what day it is by construction rather than by two mechanisms happening to
     * arrive at the same answer.
     */
    private val today: Flow<LocalDate> = DayChange.today

    val ui: StateFlow<AppUiState> = combine(
        repo.observeStored(),
        repo.observeUnlock(),
        today,
    ) { stored, unlock, today ->
        AppUiState(
            loading = false,
            entries = stored.entries,
            plan = stored.plan,
            settings = stored.settings,
            unlock = unlock,
            today = today,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppUiState())

    private val _healthState = MutableStateFlow(HealthState(available = health.isAvailable))
    val healthState: StateFlow<HealthState> = _healthState

    var overlay by mutableStateOf<Overlay>(Overlay.None)
        private set

    /**
     * What the sheets keep their saved state under. An overlay lives here and not in the
     * saved state, so it ends with the process, while what had been stepped or typed in it
     * waited to be restored: the next day opened on the edit sheet showed the weight of the
     * day before the process was killed, and saved it. Under a key that ends with this
     * object nobody asks for it.
     */
    val overlaySession: String = UUID.randomUUID().toString()

    var toast by mutableStateOf<String?>(null)
        private set

    var syncing by mutableStateOf(false)
        private set

    /** A backup upload, restore or clear is in flight. */
    var backupBusy by mutableStateOf(false)
        private set

    /** Whatever the last backup operation had to say, for the Account screen. */
    var backupMessage by mutableStateOf<String?>(null)
        private set

    /**
     * Set while the stored backup is some other device's and nobody has said which copy
     * to keep. Uploads fail until then, so it stands until it is settled: Settings says
     * "Backup paused" from it.
     */
    var backupConflict by mutableStateOf<BackupService.Result.Conflict?>(null)
        private set

    /** "Decide later": the question waits for the next visit to the Account screen. */
    var backupConflictPutOff by mutableStateOf(false)
        private set

    /**
     * Asked once, right after a new account's code was accepted: backing up is all an account
     * is for, and the switch is the consent, so it cannot simply be on.
     */
    var backupQuestionOpen by mutableStateOf(false)
        private set

    /**
     * The code was right and signed the reader in, but the password that was typed with it is
     * not saved. The Account screen asks for it again until it is.
     */
    var passwordUnsaved by mutableStateOf(false)
        private set

    /** Which way out of the account is being taken, while the server has not answered. */
    var leaving by mutableStateOf<Leaving?>(null)
        private set

    /** Why the account could not be deleted. */
    var accountError by mutableStateOf<String?>(null)
        private set

    /** Distinguishes "we signed out" from "the session died under us". */
    private var sessionEndExpected = false

    private var toastJob: Job? = null

    init {
        billing.connect()
        refreshHealthState()
        watchForBackup()
        watchSession()
        watchUnlock()
        tickOverMidnight()
    }

    /**
     * Midnight, for a screen somebody is looking at.
     *
     * [DayChange]'s alarm and `PlanRefreshWorker`'s hourly beat both set the day, and
     * they are what a widget on a launcher depends on — but an alarm can be missed,
     * and "the app is open at 00:00" is the one case where the app can simply notice
     * for itself. It writes to the shared StateFlow rather than keeping a date of its
     * own, so there is still only one answer to what day it is; conflation means the
     * write is free whenever one of the others got there first.
     */
    private fun tickOverMidnight() {
        viewModelScope.launch {
            while (true) {
                DayChange.markToday()
                val now = LocalDate.now()
                val midnight = now.plusDays(1)
                    .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                delay((midnight - System.currentTimeMillis()).coerceAtLeast(1_000L) + 1_000L)
            }
        }
    }

    /**
     * A refresh token can die on its own — revoked elsewhere, or the account deleted
     * from another device — and the session is then cleared deep inside SupabaseAuth.
     * Without this the Room mirror kept its email and its backup switch, so Settings
     * went on saying "backup on" while nothing was being uploaded, indefinitely.
     */
    private fun watchSession() {
        viewModelScope.launch {
            var hadSession = auth.session.value != null
            auth.session.map { it?.email }.collect { email ->
                val settings = repo.settings()
                if (email == null) {
                    if (settings.signedInEmail != null) {
                        repo.updateSettings { it.copy(signedInEmail = null, backupEnabled = false) }
                        backup.onSignedOut()
                        forgetAccountTalk()
                        WidgetUpdater.updateAll(getApplication())
                        if (hadSession && !sessionEndExpected) {
                            showToast("Signed out — backups have stopped")
                        }
                    }
                } else if (settings.signedInEmail != email) {
                    repo.updateSettings { it.copy(signedInEmail = email) }
                }
                sessionEndExpected = false
                hadSession = email != null
            }
        }
    }

    /**
     * While backup is on and someone is signed in, any change to what a backup holds
     * is uploaded a moment later. The debounce folds a burst of edits into
     * one upload; failures stay silent here, the next app open tries again, and after a
     * week of them Settings names the day of the last one ([Format.accountLine]).
     */
    @OptIn(FlowPreview::class)
    private fun watchForBackup() {
        viewModelScope.launch {
            combine(repo.observeEntries(), repo.observePlan(), repo.observeSettings()) { entries, plan, settings ->
                listOf(entries, plan, settings.unit, settings.celebratedPlanKey).hashCode()
            }
                .distinctUntilChanged()
                .drop(1)
                .debounce(2_500)
                .collect { noteBackupResult(backup.backupIfOn(), successMessage = null) }
        }
    }

    /**
     * Paid for, the paywall has nothing left to sell: it closes and says what changed. Taken
     * back, it is said as it happens, and the paywall goes on saying why.
     */
    private fun watchUnlock() {
        viewModelScope.launch {
            var unlocked = repo.isUnlocked()
            repo.observeUnlock().collect { unlock ->
                if (unlock.unlocked && overlay is Overlay.Paywall) {
                    dismissOverlay()
                    showToast("Widgets unlocked · the ad banner is gone")
                }
                if (unlocked && unlock.takenBack) {
                    showToast("Google Play lists no purchase · widgets locked")
                }
                unlocked = unlock.unlocked
            }
        }
    }

    // ---- overlays ----------------------------------------------------------

    fun openOverlay(next: Overlay) {
        hideMessage()
        overlay = next
        if (next is Overlay.Paywall) billing.onPaywallOpened()
    }

    fun dismissOverlay() {
        overlay = Overlay.None
    }

    /** Section 7: no overlay survives a destination change. */
    fun onNavigate() {
        overlay = Overlay.None
    }

    fun showToast(message: String) {
        toast = message
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(2400)
            toast = null
        }
    }

    /** The message lies where a sheet has its buttons, so it goes when one opens. */
    fun hideMessage() {
        toastJob?.cancel()
        toast = null
    }

    /** What was just done, unless a sheet or a question was opened before it could be said. */
    private fun confirm(done: String) {
        if (overlay is Overlay.None) showToast(done)
    }

    // ---- lifecycle ---------------------------------------------------------

    /** Section 4 rule 1: autosync runs on every app open, silently. */
    fun onAppResumed() {
        // First, and not inside the coroutine below: the day is what every number on
        // the screen about to be drawn is measured against, and it costs one
        // comparison when nothing has changed.
        DayChange.markToday()
        refreshHealthState()
        billing.connect()
        viewModelScope.launch {
            val settings = repo.settings()
            if (settings.healthConnectEnabled && !syncing) syncService.syncNow()
            noteBackupResult(backup.backupIfOn(), successMessage = null)
            WidgetUpdater.updateAll(getApplication())
        }
    }

    fun refreshHealthState() {
        viewModelScope.launch {
            val phone = _healthState.value.copy(
                available = health.isAvailable,
                backgroundSupported = health.backgroundReadSupported,
            )
            _healthState.value = phone
            // Without an answer no permission has changed: Health Connect being updated is no refusal.
            val granted = runCatching { health.granted() }
                .onFailure { Log.w("AppViewModel", "Health Connect did not answer", it) }
                .getOrNull() ?: return@launch
            val now = phone.copy(
                readGranted = HealthConnectManager.READ_PERMISSION in granted,
                writeGranted = HealthConnectManager.WRITE_PERMISSION in granted,
                backgroundGranted = HealthConnectManager.PERMISSION_READ_BACKGROUND in granted,
                answered = true,
            )
            _healthState.value = now
            // Given in Health Connect's own pages, a permission brings the job back.
            val changed = now.readGranted != phone.readGranted ||
                now.backgroundGranted != phone.backgroundGranted
            if (changed) HealthSyncWorker.reconcile(getApplication())
        }
    }

    // ---- entries -----------------------------------------------------------

    /** Save on the log sheet, for the day it names. */
    fun saveWeight(kg: Float, day: LocalDate) = writeDown(kg, day) {
        Format.logged(kg, repo.settings().unit, day, LocalDate.now(), widgetsShowIt())
    }

    /** Whether there is a widget to speak of. A locked one shows no plan and no chart. */
    private suspend fun widgetsShowIt(): Boolean =
        repo.isUnlocked() && WidgetUpdater.anyPlaced(getApplication())

    fun updateEntry(date: LocalDate, kg: Float) = writeDown(kg, date) { "Entry saved" }

    private fun writeDown(kg: Float, day: LocalDate, message: suspend () -> String) {
        viewModelScope.launch {
            repo.saveManualEntry(day, kg)
            // The sheet closes on the save, not on everything that follows it. The
            // write-back and the widget redraw below take as long as Health Connect
            // and Glance take, and with the dismissal after them a tap on Save left
            // the keypad standing, number typed, for the better part of a second —
            // long enough to read as a tap that had not landed. The message still waits
            // for the widgets, because it can say they are updated.
            dismissOverlay()
            // Section 4: the optional write-back, shared with the notification path.
            syncService.writeBack(day, kg)
            WidgetUpdater.updateAll(getApplication())
            // Today's weight answers the reminder, in the shade or snoozed. Any other day
            // only changes the numbers in it.
            if (day == LocalDate.now()) Reminder.answered(getApplication())
            else Reminder.refreshIfShowing(getApplication())
            confirm(message())
        }
    }

    /** The bin on the edit sheet, which asks before it acts. */
    fun askToDeleteEntry(entry: WeightEntry, figureKg: Float) {
        openOverlay(Overlay.ConfirmDeleteEntry(entry, figureKg))
    }

    /**
     * "Keep it" puts back the sheet the question was asked from, with the figure as it stood
     * there. There is one overlay slot, so the question has replaced it.
     */
    fun keepEntry(question: Overlay.ConfirmDeleteEntry) {
        openOverlay(Overlay.EditEntry(question.entry, question.figureKg))
    }

    fun deleteEntry(date: LocalDate) {
        viewModelScope.launch {
            repo.deleteEntry(date)
            dismissOverlay()
            syncService.deleteWritten(date)
            WidgetUpdater.updateAll(getApplication())
            // A card saying "Logged 79.2 kg", or one that names the day, would be wrong now.
            Reminder.refreshIfShowing(getApplication())
            // The tombstone is the part worth saying: the row is gone AND the day
            // is now held empty against the next sync.
            confirm("Entry removed · the day stays empty until you log it")
        }
    }

    // ---- plan --------------------------------------------------------------

    /**
     * PLAN/03's gate, on a plan as it would really be written.
     *
     * The editor refuses an out-of-reach draft while it can still be changed, which
     * is the point of the whole ticket — but the editor grades the weight it
     * *expects* to start from, and neither of the two paths here is given that. A
     * new plan is pinned to the weight the user confirms on the dialog after the
     * editor has gone, and a plan asking a steady 900 kcal against 82.4 kg asks an
     * impossible 2100 against 84.0. An edit keeps §3's pinned origin, so its pace is
     * measured from a weight and a date the editor never had either.
     *
     * Read the same way every surface reads a plan, on its own first day with
     * nothing logged, so the sentence returned is the one Home would have printed.
     */
    private fun outOfReach(plan: Plan): String? {
        val stats = PlanMath.stats(plan, emptyList(), plan.startDate)
        return if (stats.pace == PlanPace.OUT_OF_REACH) Format.draftEnergy(stats) else null
    }

    /**
     * Section 3: startDate and startKg are pinned when the plan is created and the
     * plan line always begins there, so editing an existing plan leaves them alone.
     * A first plan, and one that replaces another, goes through [startPlan].
     */
    fun savePlan(targetKg: Float, mode: PlanMode, targetDate: LocalDate?, ratePerWeek: Float?) {
        viewModelScope.launch {
            val existing = repo.plan() ?: return@launch
            val plan = existing.edited(targetKg, mode, targetDate, ratePerWeek)
            // The same gate as startPlan's, on the plan as it would really be
            // saved — an edit keeps §3's pinned origin, so the pace is measured from
            // that weight and that date rather than from today's.
            outOfReach(plan)?.let { problem ->
                showToast(problem)
                return@launch
            }
            repo.savePlan(plan)
            WidgetUpdater.updateAll(getApplication())
            Reminder.refreshIfShowing(getApplication())
            confirm(Format.planSaved(widgetsShowIt()))
        }
    }

    /**
     * §3: start a plan from the weight the user is at today.
     *
     * Always a new plan, never an edit of the old one — this is the path the first
     * goal takes and the path "start again" takes after a finish or a missed
     * deadline, and both mean a line that begins today at today's weight. Editing an
     * existing plan keeps its pinned origin and goes through [savePlan] instead.
     *
     * [todayKg] is written as today's entry first, so the plan's start weight and the
     * chart's first reading are the same number rather than two that agree by luck.
     *
     * Returns the reason it could not start, or null. Answered synchronously so the
     * caller knows whether to navigate: the write is a coroutine, and a screen that
     * had already moved on would have left the refusal as a toast over the wrong
     * screen, with the old plan — or no plan — still in place behind it.
     */
    fun startPlan(draft: PlanDraft, todayKg: Float): String? {
        val today = LocalDate.now()
        val kg = Units.asShown(todayKg, ui.value.settings.unit)
        // The edit screen validated the target against a provisional start — the last
        // known weight, or the fallback. Today's confirmed weight is the one the plan
        // is really pinned to, so §13's rule is checked again against it: a plan that
        // starts where it ends has no line and no progress to report.
        PlanMath.validateTarget(kg, draft.targetKg)?.let { problem ->
            showToast(problem)
            return problem
        }
        // The editor refused this already — but it graded the weight it *expected*
        // to start from, and this is the weight the user has just confirmed. A plan
        // that was steady against 82.4 kg can be out of reach against 84.0 kg, and
        // the difference arrives on the dialog after the editor has gone.
        outOfReach(
            PlanMath.newPlan(today, kg, draft.targetKg, draft.mode, draft.targetDate, draft.ratePerWeek)
        )?.let { problem ->
            showToast(problem)
            return problem
        }
        // Asked once, in the dialog and not in a toast: whoever missed one would have
        // started the other plan with the next tap. From here on the dialog names the plan
        // it starts, so there is no side left to compare with.
        if (PlanMath.turnsRound(draft.fromKg, kg, draft.targetKg)) {
            overlay = Overlay.StartPlan(draft.copy(fromKg = null), turned = true)
            return "The plan runs the other way"
        }
        viewModelScope.launch {
            repo.saveManualEntry(today, kg)
            repo.savePlan(
                PlanMath.newPlan(
                    today = today,
                    startKg = kg,
                    targetKg = draft.targetKg,
                    mode = draft.mode,
                    targetDate = draft.targetDate,
                    ratePerWeek = draft.ratePerWeek,
                )
            )
            // Closed on the two writes, not on the fan-out after them — see writeDown.
            dismissOverlay()
            // Section 4: the optional write-back, as every other way of logging does.
            syncService.writeBack(today, kg)
            WidgetUpdater.updateAll(getApplication())
            Reminder.answered(getApplication())
            confirm("Plan started from ${Units.formatWithUnit(kg, repo.settings().unit)} today")
        }
        return null
    }

    // ---- settings ----------------------------------------------------------

    // A reminder already in the shade is rebuilt so its numbers, and its inline
    // field, follow the setting rather than waiting for tomorrow's.
    fun setUnit(unit: WeightUnit) = mutateSettings({ it.copy(unit = unit) }) {
        Reminder.refreshIfShowing(getApplication())
    }

    fun setTheme(theme: ThemeChoice) = mutateSettings({ it.copy(theme = theme) }) {
        ThemePrefs.write(getApplication(), theme)
    }

    fun setReminderEnabled(enabled: Boolean) {
        mutateSettings({ it.copy(reminderEnabled = enabled) }) {
            Reminder.reschedule(getApplication())
        }
    }

    fun setReminderTime(time: LocalTime) {
        mutateSettings({ it.copy(reminderTime = time) }) {
            Reminder.reschedule(getApplication())
        }
    }

    fun setQuickLog(enabled: Boolean) = mutateSettings({ it.copy(quickLogFromNotification = enabled) }) {
        Reminder.refreshIfShowing(getApplication())
    }

    /** On again only through Android's own question: see [onHealthPermissionResult]. */
    fun turnHealthConnectOff() = mutateSettings({ it.copy(healthConnectEnabled = false) }) {
        HealthSyncWorker.reconcile(getApplication())
    }

    fun setBackgroundSyncEnabled(enabled: Boolean) =
        mutateSettings({ it.copy(backgroundSyncEnabled = enabled) }) {
            HealthSyncWorker.reconcile(getApplication())
        }

    fun setOnboardingComplete() = mutateSettings({ it.copy(onboardingComplete = true) })

    fun setSignedInEmail(email: String?) = mutateSettings({ it.copy(signedInEmail = email) })

    private fun mutateSettings(
        transform: (AppSettings) -> AppSettings,
        after: (suspend () -> Unit)? = null,
    ) {
        viewModelScope.launch {
            repo.updateSettings(transform)
            WidgetUpdater.updateAll(getApplication())
            after?.invoke()
        }
    }

    // ---- sync --------------------------------------------------------------

    fun syncNow() {
        if (syncing) return
        viewModelScope.launch {
            val result = syncAloud()
            refreshHealthState()
            showToast(result.reason ?: "Synced · ${changes(result) ?: "nothing new"}")
        }
    }

    /**
     * A sync that ends in a message. The silent one on opening the app stands back from the
     * start of [first], or it would bring the new weights and leave none to count here.
     */
    private suspend fun syncAloud(first: suspend () -> Unit = {}): SyncService.Result {
        syncing = true
        return try {
            first()
            syncService.syncNow()
        } finally {
            syncing = false
        }
    }

    private fun changes(result: SyncService.Result): String? =
        result.merged?.let { Format.syncChanges(it.added, it.updated) }

    /**
     * Called after the Health Connect grant sheet returns. A refusal changes no switch: the
     * page says what is missing, and allowing it later is enough.
     */
    fun onHealthPermissionResult(granted: Set<String>) {
        viewModelScope.launch {
            if (HealthConnectManager.READ_PERMISSION !in granted) return@launch refreshHealthState()
            val result = syncAloud {
                repo.updateSettings { it.copy(healthConnectEnabled = true) }
                refreshHealthState()
            }
            HealthSyncWorker.reconcile(getApplication())
            showToast(result.reason ?: listOfNotNull("Health Connect linked", changes(result)).joinToString(" · "))
        }
    }

    fun onBackgroundPermissionResult(granted: Set<String>) {
        refreshHealthState()
        if (HealthConnectManager.PERMISSION_READ_BACKGROUND !in granted) return
        setBackgroundSyncEnabled(true)
        showToast("Background sync on · checks every 30 minutes")
    }

    // ---- account -----------------------------------------------------------

    /**
     * Section 11: an account is optional and exists only for backup. Every call
     * returns null on success or a sentence for the screen to show inline —
     * failing never blocks anything, offline is the default and complete.
     */
    private fun SupabaseAuth.Outcome.orMessage(): String? =
        (this as? SupabaseAuth.Outcome.Error)?.message

    private fun onSignedIn(): String? {
        val session = auth.session.value ?: return "Sign-in did not complete"
        accountError = null
        setSignedInEmail(session.email)
        return null
    }

    suspend fun accountSignIn(email: String, password: String): String? =
        auth.signIn(email, password).orMessage() ?: onSignedIn()

    suspend fun accountSignUp(email: String, password: String): SignUpOutcome =
        when (val outcome = auth.signUp(email, password)) {
            is SupabaseAuth.Outcome.Ok -> SignUpOutcome.CodeSent
            is SupabaseAuth.Outcome.AlreadyRegistered -> SignUpOutcome.AlreadyRegistered
            is SupabaseAuth.Outcome.Error -> SignUpOutcome.Failed(outcome.message)
        }

    /**
     * [password] goes along because the server may hold another: the one from the first time
     * somebody signed up with this address ([SupabaseAuth.signUp]).
     */
    suspend fun accountVerifySignup(email: String, code: String, password: String): String? {
        auth.verifyCode("signup", email, code).orMessage()?.let { return it }
        backupQuestionOpen = true
        return accountSavePassword(password)
    }

    suspend fun accountResendSignupCode(email: String): String? =
        auth.resendSignupCode(email).orMessage()

    suspend fun accountRequestReset(email: String): String? =
        auth.requestPasswordReset(email).orMessage()

    /** The recovery code signs the user in, then the new password is set. */
    suspend fun accountCompleteReset(email: String, code: String, newPassword: String): String? =
        auth.verifyCode("recovery", email, code).orMessage() ?: accountSavePassword(newPassword)

    /** The second half of both, and by itself where only that half failed. */
    suspend fun accountSavePassword(password: String): String? {
        passwordUnsaved = true
        val error = auth.updatePassword(password, mayBeTheSame = true).orMessage()
        if (error == null) passwordUnsaved = false
        return error ?: onSignedIn()
    }

    /** Whoever turns back keeps the password the server has; "Change password" is still there. */
    fun keepOldPassword() {
        passwordUnsaved = false
    }

    suspend fun accountChangePassword(newPassword: String): String? =
        auth.updatePassword(newPassword).orMessage()

    suspend fun accountRequestEmailChange(newEmail: String): String? =
        auth.requestEmailChange(newEmail).orMessage()

    suspend fun accountVerifyEmailChange(newEmail: String, code: String): String? =
        auth.verifyCode("email_change", newEmail, code).orMessage() ?: onSignedIn()

    fun accountSignOut() = leaveAccount(Leaving.SIGN_OUT, "Signed out · data stays on this phone") {
        auth.signOut()
        backup.onSignedOut()
        null
    }

    /** The account, its backup row and the session all go; local data stays. */
    fun accountDelete() = leaveAccount(Leaving.DELETE, "Account deleted · data stays on this phone") {
        auth.deleteAccount().orMessage().also { if (it == null) backup.forgetCopy() }
    }

    /**
     * Here and not in the screen's own scope: whoever left the screen in the meantime was
     * still signed in to an account that was gone.
     */
    private fun leaveAccount(way: Leaving, done: String, leave: suspend () -> String?) {
        if (leaving != null) return
        leaving = way
        accountError = null
        viewModelScope.launch {
            sessionEndExpected = true
            val failure = leave()
            accountError = failure
            if (failure == null) {
                forgetAccountTalk()
                repo.updateSettings { it.copy(signedInEmail = null, backupEnabled = false) }
                showToast(done)
            } else {
                sessionEndExpected = false
                // For whoever has left the screen that shows [accountError].
                showToast("Account not deleted · $failure")
            }
            leaving = null
        }
    }

    /** What was being said and asked about an account nobody is signed in to any more. */
    private fun forgetAccountTalk() {
        backupConflict = null
        backupMessage = null
        backupQuestionOpen = false
        passwordUnsaved = false
    }

    // ---- backup ------------------------------------------------------------

    fun setBackupEnabled(enabled: Boolean) {
        backupConflict = null
        backupMessage = null
        mutateSettings({ it.copy(backupEnabled = enabled) }) {
            if (enabled) runBackup("Backed up") { backup.backupNow() }
        }
    }

    fun answerBackupQuestion(yes: Boolean) {
        backupQuestionOpen = false
        if (yes) setBackupEnabled(true)
    }

    /** The user has seen what is stored and chosen to replace it. */
    fun backupReplaceRemote() {
        putOffBackupConflict()
        runBackup("Backed up") { backup.backupNow(force = true) }
    }

    fun putOffBackupConflict() {
        backupConflictPutOff = true
    }

    /** The question is asked again on every visit; what went wrong last time is not. */
    fun onAccountOpened() {
        backupConflictPutOff = false
        accountError = null
        if (backupConflict == null) backupMessage = null
    }

    fun refreshBackupInfo() {
        viewModelScope.launch { if (auth.session.value != null) backup.fetchLastBackupAt() }
    }

    /**
     * Restore runs here rather than in the screen's own scope: on the composable's
     * scope, navigating away cancelled it half-way through replacing the database.
     */
    fun backupRestore() =
        runBackup("Everything restored from the backup") { backup.restore() }

    fun backupClear() = runBackup("Backed-up data deleted, backup is off") { backup.clear() }

    private fun runBackup(successMessage: String, block: suspend () -> BackupService.Result) {
        if (backupBusy) return
        backupMessage = null
        viewModelScope.launch {
            backupBusy = true
            val result = block()
            backupBusy = false
            noteBackupResult(result, successMessage)
        }
    }

    /**
     * A [successMessage] marks something the user just asked for. Automatic uploads
     * pass null and stay quiet, as §11 wants. A conflict is never quiet: it needs a decision.
     */
    private suspend fun noteBackupResult(
        result: BackupService.Result?,
        successMessage: String?,
    ) {
        when (result) {
            null -> Unit

            is BackupService.Result.Ok -> {
                backupConflict = null
                backupMessage = null
                if (successMessage != null) {
                    WidgetUpdater.updateAll(getApplication())
                    showToast(successMessage)
                }
            }

            is BackupService.Result.Conflict -> {
                // Asked again when somebody just tried, or when the other copy has
                // changed since; every upload meets the same conflict until it is settled.
                val news = result != backupConflict
                if (news || successMessage != null) backupConflictPutOff = false
                if (news && successMessage == null) {
                    showToast("Backup paused · the copy in your account differs")
                }
                backupConflict = result
                backupMessage = "The backup and this phone differ. Choose which copy to keep."
            }

            is BackupService.Result.Error -> if (successMessage != null) {
                backupMessage = result.message
            }
        }
    }

    // ---- celebration -------------------------------------------------------

    /** §12: once. Dismissing writes the plan's key so it never replays. */
    fun dismissSuccess() {
        val key = ui.value.plan?.key ?: return
        mutateSettings({ it.copy(celebratedPlanKey = key) })
    }

    /** The same bookkeeping for the ending that is not a celebration. */
    fun dismissMissed() {
        val key = ui.value.plan?.key ?: return
        mutateSettings({ it.copy(missedPlanKey = key) })
    }

    // ---- billing -----------------------------------------------------------

    fun purchase(activity: Activity) = billing.launchPurchase(activity)

    // ---- data --------------------------------------------------------------

    /** Section 7 Settings: export CSV. */
    fun exportCsv(uri: Uri) {
        viewModelScope.launch {
            val text = CsvExport.text(repo.entries(), repo.settings().unit)
            val written = CsvExport.write(getApplication(), uri, text)
            showToast(if (written) "CSV saved" else "Could not write the file")
        }
    }

    /**
     * Section 13: clears entries, plan and settings, but not the purchase
     * entitlement. It also signs out first — a signed-in session with backup on
     * would otherwise upload the empty state a moment later and take the cloud
     * copy down with it. The backup row itself is left alone: restoring after a
     * wipe is exactly what it is for.
     */
    fun deleteAllData() {
        viewModelScope.launch {
            sessionEndExpected = auth.session.value != null
            auth.clearSession()
            backup.forgetCopy()
            forgetAccountTalk()
            repo.deleteAllData()
            // As in writeDown: the question closes on the deed, not on the widgets.
            dismissOverlay()
            // The theme went back to SYSTEM with the settings; the launch-window
            // mirror has to follow, or the next cold start paints the old colour.
            ThemePrefs.write(getApplication(), ThemeChoice.SYSTEM)
            HealthSyncWorker.cancel(getApplication())
            Reminder.reschedule(getApplication())
            WidgetUpdater.updateAll(getApplication())
            confirm("All data deleted")
        }
    }

    override fun onCleared() {
        billing.release()
        super.onCleared()
    }
}
