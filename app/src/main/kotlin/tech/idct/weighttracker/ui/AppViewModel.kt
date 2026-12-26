package tech.idct.weighttracker.ui

import android.app.Activity
import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import tech.idct.weighttracker.domain.PlanStats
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

/** Overlays: sheets, dialogs and the notification preview. */
sealed interface Overlay {
    data object None : Overlay
    /**
     * Every opening is one of its own. A tap on the reminder while the sheet is up asks for
     * today, and must not find the day that was chosen there before.
     */
    class LogSheet : Overlay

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
    data class StartPlan(val draft: PlanDraft) : Overlay

    data object ConfirmRemoveGoal : Overlay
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
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), beforeTheDatabase(app))

    /** Until the database has answered only the theme is known, and it colours the first frame. */
    private fun beforeTheDatabase(app: Application) =
        AppUiState(settings = AppSettings(theme = ThemePrefs.read(app)))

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

    var toast by mutableStateOf<Toast?>(null)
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
     *
     * The mirror is what tells that somebody was signed in, and not the session this began
     * with: the backup that runs in the background can be the one that finds it dead, and the
     * next open then has none to lose.
     */
    private fun watchSession() {
        viewModelScope.launch {
            auth.session.map { it?.email }.collect { email ->
                val settings = repo.settings()
                if (email == null) {
                    if (settings.signedInEmail != null) {
                        repo.updateSettings { it.copy(signedInEmail = null, backupEnabled = false) }
                        backup.onSignedOut()
                        forgetAccountTalk()
                        WidgetUpdater.updateAll(getApplication())
                        if (!sessionEndExpected) {
                            showFailure(
                                if (settings.backupEnabled) "Signed out — backups have stopped"
                                else "You've been signed out — sign in again"
                            )
                        }
                    }
                } else if (settings.signedInEmail != email) {
                    repo.updateSettings { it.copy(signedInEmail = email) }
                }
                sessionEndExpected = false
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
     * Paid for, the paywall has nothing left to sell: it closes and says what changed, also
     * where it is opened after that, from a widget that has not been drawn again yet. Taken
     * back, it is said as it happens, and the paywall goes on saying why.
     */
    private fun watchUnlock() {
        viewModelScope.launch {
            combine(repo.observeUnlock(), snapshotFlow { overlay is Overlay.Paywall }) { unlock, selling ->
                unlock.unlocked && selling
            }.collect { nothingToSell ->
                if (nothingToSell) {
                    dismissOverlay()
                    showToast("Widgets unlocked · the ad banner is gone")
                }
            }
        }
        viewModelScope.launch {
            billing.takenBack.collect { showFailure("Google Play lists no purchase · widgets locked") }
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

    fun showToast(message: String) = show(Toast(message))

    /** For what was asked for and did not happen, or has ended by itself. */
    fun showFailure(message: String) = show(Toast(message, failed = true))

    private fun outcome(failure: String?, done: String) = Toast(failure ?: done, failed = failure != null)

    private fun show(message: Toast) {
        toast = message
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(message.millisOnScreen(getApplication()).toLong())
            toast = null
        }
    }

    /** The message lies where a sheet has its buttons, so it goes when one opens. */
    fun hideMessage() {
        toastJob?.cancel()
        toast = null
    }

    /** What was just done, or has come of it, once there is an answer. */
    private fun confirm(done: String, since: Int = endingsLeft) = confirm(Toast(done), since)

    /**
     * Not said where a sheet or a question was opened in the meantime: it would lie on its
     * buttons. Nor where an ending was read and left [since], which is then the older news.
     */
    private fun confirm(message: Toast, since: Int = endingsLeft) {
        if (overlay is Overlay.None && accountQuestion == null && endingsLeft == since) show(message)
    }

    /** The Account screen has questions of its own, which are not an [Overlay]. */
    private var accountQuestion: Any? = null

    /** [question] names this opening of it, so that a screen on its way out closes only its own. */
    fun questionOpened(question: Any) {
        accountQuestion = question
        hideMessage()
    }

    fun questionClosed(question: Any) {
        if (accountQuestion === question) accountQuestion = null
    }

    /**
     * Said here and not left to the screen, which closes its question when it is drawn next:
     * a quick server has answered by then, and nobody heard that the backup was deleted.
     */
    private fun questionAnswered() {
        accountQuestion = null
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
            val since = endingsLeft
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
            // The weight may have ended the plan, and the ending be read and left by now.
            confirm(message(), since)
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
            val since = endingsLeft
            repo.deleteEntry(date)
            dismissOverlay()
            syncService.deleteWritten(date)
            WidgetUpdater.updateAll(getApplication())
            // A card saying "Logged 79.2 kg", or one that names the day, would be wrong now.
            Reminder.refreshIfShowing(getApplication())
            // The tombstone is the part worth saying: the row is gone AND the day
            // is now held empty against the next sync.
            confirm("Entry removed · the day stays empty until you log it", since)
        }
    }

    // ---- plan --------------------------------------------------------------

    /**
     * Section 3: startDate and startKg are pinned when the plan is created and the
     * plan line always begins there, so editing an existing plan leaves them alone.
     * A first plan, and one that replaces another, goes through [startPlan].
     *
     * Answers at once whether it is saved, because only then may the editor be left.
     */
    fun savePlan(draft: PlanDraft): Boolean {
        fun Plan.changed() = edited(draft.targetKg, draft.mode, draft.targetDate, draft.ratePerWeek)
        val seen = ui.value.plan ?: return false
        refusal(seen.changed())?.let {
            showFailure(it.text)
            return false
        }
        viewModelScope.launch {
            val since = endingsLeft
            // As it is by now, and not at all once it has been deleted.
            repo.savePlan((repo.plan() ?: return@launch).changed())
            WidgetUpdater.updateAll(getApplication())
            Reminder.refreshIfShowing(getApplication())
            confirm(Format.planSaved(widgetsShowIt()), since)
        }
        return true
    }

    /**
     * §3: start a plan from the weight the user is at today.
     *
     * Always a new plan, never an edit of the old one — this is the path the first
     * goal takes and the path "start again" takes after a finish or a missed
     * deadline, and both mean a line that begins today at today's weight. Editing an
     * existing plan keeps its pinned origin and goes through [savePlan] instead.
     *
     * [todayKg] is saved as today's entry with it, so the plan's start weight and the
     * chart's first reading are the same number rather than two that agree by luck.
     *
     * Answers at once whether that is done, because only then may the caller move on: a
     * refusal is about the screen the reader is still on. What comes of a weight is
     * [PlanDraft.startFrom]'s to say, and the dialog that asks for one says it beforehand.
     */
    fun startPlan(draft: PlanDraft, todayKg: Float): Boolean {
        val today = LocalDate.now()
        val seen = ui.value
        val unit = seen.settings.unit
        val kg = Units.asShown(todayKg, unit)
        val start = draft.startFrom(kg, seen.plan, seen.entries, today)
        if (start is PlanStart.Refused) {
            showFailure(start.why.text)
            return false
        }
        viewModelScope.launch {
            val since = endingsLeft
            if (start is PlanStart.New) repo.startPlan(start.plan) else repo.saveManualEntry(today, kg)
            // Closed on what is stored, not on the fan-out after it — see saveWeight.
            dismissOverlay()
            // Section 4: the optional write-back, as every other way of logging does.
            syncService.writeBack(today, kg)
            WidgetUpdater.updateAll(getApplication())
            Reminder.answered(getApplication())
            val weight = Units.formatWithUnit(kg, unit)
            confirm(
                when {
                    start is PlanStart.New -> "Plan started from $weight today"
                    start is PlanStart.OldGoesOn && start.stats.reached -> "Logged $weight"
                    else -> "Logged $weight · your plan goes on"
                },
                since,
            )
        }
        return true
    }

    /** Back to weights without a goal. A backup, the widgets and the reminder follow the plan. */
    fun removeGoal() {
        viewModelScope.launch {
            repo.removePlan()
            dismissOverlay()
            WidgetUpdater.updateAll(getApplication())
            Reminder.refreshIfShowing(getApplication())
            confirm("Goal removed · your weights are kept")
        }
    }

    // ---- settings ----------------------------------------------------------

    // A reminder already in the shade is rebuilt so its numbers, and its inline
    // field, follow the setting rather than waiting for tomorrow's.
    fun setUnit(unit: WeightUnit) = mutateSettings({ it.copy(unit = unit) }) {
        Reminder.refreshIfShowing(getApplication())
    }

    fun setTheme(theme: ThemeChoice) {
        ThemePrefs.write(getApplication(), theme)
        mutateSettings({ it.copy(theme = theme) })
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
            val message = outcome(result.reason, "Synced · ${changes(result) ?: "nothing new"}")
            // A plan about to start asks for the sync itself and waits for what comes of it.
            if (overlay is Overlay.StartPlan) show(message) else confirm(message)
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
            val linked = listOfNotNull("Health Connect linked", changes(result)).joinToString(" · ")
            confirm(outcome(result.reason, linked))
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
        questionAnswered()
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
                confirm(done)
            } else {
                sessionEndExpected = false
                // For whoever has left the screen that shows [accountError].
                showFailure("Account not deleted · $failure")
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
        questionAnswered()
        backupQuestionOpen = false
        if (yes) setBackupEnabled(true)
    }

    /** The user has seen what is stored and chosen to replace it. */
    fun backupReplaceRemote() {
        putOffBackupConflict()
        runBackup("Backed up") { backup.backupNow(force = true) }
    }

    fun putOffBackupConflict() {
        questionAnswered()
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
    fun backupRestore() {
        questionAnswered()
        runBackup("Everything restored from the backup") { backup.restore() }
    }

    fun backupClear() {
        questionAnswered()
        runBackup("Backed-up data deleted, backup is off") { backup.clear() }
    }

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
                    confirm(successMessage)
                }
            }

            is BackupService.Result.Conflict -> {
                // Asked again when somebody just tried, or when the other copy has
                // changed since; every upload meets the same conflict until it is settled.
                val news = result != backupConflict
                if (news || successMessage != null) backupConflictPutOff = false
                // Settings goes on saying it, for whoever has a sheet open now.
                if (news && successMessage == null) {
                    confirm(Toast("Backup paused · the copy in your account differs", failed = true))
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

    /** How often one was read and left. */
    private var endingsLeft = 0

    /**
     * What was done before the ending is old by the time it is left, and would be said on the
     * button of the next screen. What went wrong is still news.
     */
    private fun leaveEnding() {
        endingsLeft++
        if (toast?.failed == false) hideMessage()
    }

    /** §12: once. Dismissing writes the plan's key so it never replays. */
    fun dismissSuccess() {
        leaveEnding()
        val key = ui.value.plan?.key ?: return
        mutateSettings({ it.copy(celebratedPlanKey = key) })
    }

    /** The same bookkeeping for the ending that is not a celebration. */
    fun dismissMissed() {
        leaveEnding()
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
            show(outcome("Could not write the file".takeIf { !written }, "CSV saved"))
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
