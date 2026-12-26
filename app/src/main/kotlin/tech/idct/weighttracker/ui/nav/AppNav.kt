package tech.idct.weighttracker.ui.nav

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.launch
import tech.idct.weighttracker.data.ads.AdBanner
import tech.idct.weighttracker.data.export.CsvExport
import tech.idct.weighttracker.data.health.HealthConnectManager
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.StartWeightNeed
import tech.idct.weighttracker.ui.AppViewModel
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.Overlay
import tech.idct.weighttracker.ui.PlanDraft
import tech.idct.weighttracker.ui.components.WtIcons
import tech.idct.weighttracker.ui.components.centred
import tech.idct.weighttracker.ui.components.lineWidth
import tech.idct.weighttracker.ui.components.silentWhile
import tech.idct.weighttracker.ui.screens.AccountScreen
import tech.idct.weighttracker.ui.screens.BackgroundSyncScreen
import tech.idct.weighttracker.ui.screens.BottomSheetScaffold
import tech.idct.weighttracker.ui.screens.ConfirmDeleteDialog
import tech.idct.weighttracker.ui.screens.ConfirmDeleteEntryDialog
import tech.idct.weighttracker.ui.screens.DialogScaffold
import tech.idct.weighttracker.ui.screens.EditEntrySheet
import tech.idct.weighttracker.ui.screens.EmptyHomeScreen
import tech.idct.weighttracker.ui.screens.HealthConnectScreen
import tech.idct.weighttracker.ui.screens.HistoryScreen
import tech.idct.weighttracker.ui.screens.HomeScreen
import tech.idct.weighttracker.ui.screens.LogSheet
import tech.idct.weighttracker.ui.screens.MissedScreen
import tech.idct.weighttracker.ui.screens.NotificationPreview
import tech.idct.weighttracker.ui.screens.OnboardingScreen
import tech.idct.weighttracker.ui.screens.PaywallSheet
import tech.idct.weighttracker.ui.screens.PlanEditScreen
import tech.idct.weighttracker.ui.screens.PlanScreen
import tech.idct.weighttracker.ui.screens.ReminderScreen
import tech.idct.weighttracker.ui.screens.SettingsScreen
import tech.idct.weighttracker.ui.screens.StartWeightDialog
import tech.idct.weighttracker.ui.screens.SuccessScreen
import tech.idct.weighttracker.ui.screens.WidgetInfoDialog
import tech.idct.weighttracker.ui.screens.WidgetsScreen
import tech.idct.weighttracker.ui.theme.WeightTrackerTheme
import tech.idct.weighttracker.ui.theme.WtDimens
import tech.idct.weighttracker.ui.theme.WtTheme
import tech.idct.weighttracker.ui.theme.isDark
import tech.idct.weighttracker.ui.toDraft
import tech.idct.weighttracker.widget.WidgetUpdater
import tech.idct.weighttracker.work.Reminder
import tech.idct.weighttracker.work.ReminderSchedule
import java.time.LocalDateTime

object Routes {
    const val ONBOARD = "onboard"
    const val HEALTH_CONNECT = "healthConnect"
    const val BACKGROUND_SYNC = "backgroundSync"
    const val HOME = "home"
    const val HISTORY = "history"
    const val PLAN = "plan"
    const val PLAN_EDIT = "planEdit"

    /**
     * The same screen, replacing the plan on file instead of editing it: reached
     * from the trophy and from a deadline that went by, both of which mean a fresh
     * schedule for a goal that is already set. Written as an optional argument, so
     * [PLAN_EDIT] still names the same destination.
     */
    const val PLAN_EDIT_ARG = "planEdit?restart={restart}"
    const val PLAN_RESTART = "planEdit?restart=true"
    const val SETTINGS = "settings"
    const val ACCOUNT = "account"
    const val REMINDER = "reminder"
    const val WIDGETS = "widgets"

    /** Section 7: the bottom bar shows on these destinations only. */
    val withBottomBar = setOf(HOME, HISTORY, PLAN, SETTINGS, WIDGETS)
}

@SuppressLint("BatteryLife")
@Composable
fun WeightTrackerApp(
    viewModel: AppViewModel,
    initialRoute: String?,
    onRouteConsumed: () -> Unit,
) {
    val state by viewModel.ui.collectAsStateWithLifecycle()
    val healthState by viewModel.healthState.collectAsStateWithLifecycle()
    val billingState by viewModel.billing.state.collectAsStateWithLifecycle()
    val consent by viewModel.adConsent.state.collectAsStateWithLifecycle()
    val lastBackupAt by viewModel.backup.lastBackupAt.collectAsStateWithLifecycle()
    val lastGoodBackupAt by viewModel.backup.lastGoodAt.collectAsStateWithLifecycle()

    WeightTrackerTheme(themeChoice = state.settings.theme, behindPlan = state.behind) {
        val colors = WtTheme.colors
        val context = LocalContext.current
        val view = LocalView.current
        val darkTheme = isDark(state.settings.theme)

        // System bar icons follow the app's own theme, not only the system one.
        SideEffect {
            (view.context as? android.app.Activity)?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
        val activity = context as? ComponentActivity
        val navController = rememberNavController()

        // Whether a reminder can actually reach the shade, re-checked every time the
        // app comes back: notifications or exact alarms may have been blocked in
        // system settings meanwhile, and the switch must not go on saying "On".
        var notificationsBlocked by remember { mutableStateOf(false) }
        var exactAlarmsDenied by remember { mutableStateOf(false) }
        // Set for one trip to system settings, made to switch the reminder on. Saved, because
        // Android may end the process while that page is open.
        var reminderAwaitsSettings by rememberSaveable { mutableStateOf(false) }
        LifecycleResumeEffect(Unit) {
            notificationsBlocked = !Reminder.canDeliver(context)
            if (reminderAwaitsSettings && !notificationsBlocked) viewModel.setReminderEnabled(true)
            reminderAwaitsSettings = false
            val exactAllowed = Reminder.canScheduleExact(context)
            // Granted while we were away: re-arm so the alarm is exact from now on.
            if (exactAllowed && exactAlarmsDenied) Reminder.reschedule(context)
            exactAlarmsDenied = !exactAllowed
            onPauseOrDispose { }
        }

        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route ?: Routes.HOME

        // ---- permission and document launchers ---------------------------

        val healthPermissionLauncher = rememberLauncherForActivityResult(
            contract = viewModel.health.permissionContract(),
        ) { granted ->
            viewModel.onHealthPermissionResult(granted)
            // Without the read grant there is nothing to do in the background, and this
            // screen still offers both answers. With it, the next one takes its place,
            // unless its question is answered already.
            if (HealthConnectManager.READ_PERMISSION in granted && !state.settings.backgroundSyncEnabled) {
                navController.navigate(Routes.BACKGROUND_SYNC) {
                    popUpTo(Routes.HEALTH_CONNECT) { inclusive = true }
                }
            }
        }

        val backgroundPermissionLauncher = rememberLauncherForActivityResult(
            contract = viewModel.health.permissionContract(),
        ) { granted ->
            viewModel.onBackgroundPermissionResult(granted)
            // Section 2: the battery-optimisation exemption is asked for alongside
            // background sync so the daily job is not deferred indefinitely.
            if (HealthConnectManager.PERMISSION_READ_BACKGROUND in granted) {
                requestBatteryExemption(context)
            }
            if (navController.pastWelcome()) navController.leave(Routes.BACKGROUND_SYNC)
            else navController.navigateSingle(Routes.HOME, clearFlow = true)
        }

        var notificationAskRefused by remember { mutableStateOf(false) }
        val notificationLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { granted ->
            viewModel.setReminderEnabled(granted)
            if (!granted) {
                notificationAskRefused = true
                viewModel.showToast("Notifications are off — tap again to open settings")
            }
        }

        val csvLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("text/csv"),
        ) { uri: Uri? ->
            if (uri != null) viewModel.exportCsv(uri)
        }

        // The destination an intent asked for. Arriving there is not a user
        // navigation, so it must not count as one and close the overlay the intent
        // came to open.
        var routeFromIntent by remember { mutableStateOf<String?>(null) }
        var previousRoute by remember { mutableStateOf<String?>(null) }

        // A widget or notification tap can ask for a specific destination.
        LaunchedEffect(initialRoute) {
            when (initialRoute) {
                // Only a real hop is marked: arriving on the route already showing
                // (a reminder tapped while Home is up) would leave the mark behind to
                // swallow the next genuine navigation's overlay clear.
                // Widgets carries the bottom bar, so an intent arrives at it the way
                // the bar does — the same rule as Home below. Pushed instead, it
                // landed on top of whatever happened to be showing: back from a
                // widget's own tap went to Plan or Settings depending on where the
                // app was last left, and the gallery reached from Settings and the
                // gallery reached from a widget stopped being the same screen.
                // The row in Settings still pushes: that is a drill-down, and back
                // from it belongs on Settings.
                tech.idct.weighttracker.MainActivity.ROUTE_PAYWALL -> {
                    routeFromIntent = Routes.WIDGETS.takeIf { it != navController.currentDestination?.route }
                    navController.navigateTab(Routes.WIDGETS)
                    viewModel.openOverlay(Overlay.Paywall)
                }

                tech.idct.weighttracker.MainActivity.ROUTE_WIDGETS ->
                    navController.navigateTab(Routes.WIDGETS)

                // Home is a tab, so an intent arrives at it the way the tab bar does.
                // navigateSingle only ever pushes, which put a second Home on top of
                // whatever was showing every time a widget or reminder was tapped from
                // another screen, and the stack grew a layer per tap.
                tech.idct.weighttracker.MainActivity.ROUTE_LOG -> {
                    routeFromIntent = Routes.HOME.takeIf { it != navController.currentDestination?.route }
                    navController.navigateTab(Routes.HOME)
                    viewModel.openOverlay(Overlay.LogSheet)
                }

                tech.idct.weighttracker.MainActivity.ROUTE_HOME ->
                    navController.navigateTab(Routes.HOME)
            }
            if (initialRoute != null) onRouteConsumed()
        }

        // Section 7: no overlay survives a destination change. The first composition
        // is not a change, and neither is the single hop an intent asked for — both
        // used to wipe the sheet a widget or notification had just opened. Nor is the wait
        // for the back stack a destination: read as Home, it closed the sheet on every other
        // screen whenever a change of theme or font size built this one again.
        val shownRoute = backStackEntry?.destination?.route
        LaunchedEffect(shownRoute) {
            if (shownRoute == null) return@LaunchedEffect
            if (previousRoute != null && previousRoute != shownRoute && shownRoute != routeFromIntent) {
                viewModel.onNavigate()
            }
            if (shownRoute == routeFromIntent) routeFromIntent = null
            previousRoute = shownRoute
        }

        // Section 10's banner, and what comes with it since the law asks: the question before
        // the first ad, and the row in Settings that changes the answer. All of it is for
        // somebody who would see the banner. Anybody else is not mentioned to Google at all,
        // and whether they own the unlock is Play's to say first: a new phone does not know.
        val bannerDue = !state.loading && state.settings.onboardingComplete && state.hasEntries &&
            state.unlock.bannerDue(billingState.owned)
        LifecycleResumeEffect(bannerDue, activity) {
            if (bannerDue && activity != null) viewModel.adConsent.refresh(activity)
            onPauseOrDispose { }
        }
        // The form is a window of its own and covers whatever is open, so it waits for a Home
        // with nothing on it: no sheet, no ending, no tap on a widget still being followed.
        val quietHome = bannerDue && consent.questionWaiting && initialRoute == null &&
            shownRoute == Routes.HOME && viewModel.overlay == Overlay.None &&
            !state.showSuccess && !state.showMissed
        LaunchedEffect(quietHome, activity) {
            if (!quietHome || activity == null) return@LaunchedEffect
            activity.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                viewModel.adConsent.ask(activity) { viewModel.overlay == Overlay.None }
            }
        }

        val startRoute = remember(state.loading, state.settings.onboardingComplete) {
            if (state.settings.onboardingComplete) Routes.HOME else Routes.ONBOARD
        }
        // Saved with the back stack it belongs to: a change of theme or font size builds this
        // screen again, and a step of the welcome was thrown back to the first one.
        var started by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(state.loading, startRoute) {
            if (!state.loading && !started) {
                started = true
                if (startRoute != Routes.HOME) navController.navigateSingle(startRoute, clearFlow = true)
            }
        }

        // After the welcome comes Health Connect, on a phone that has it. One that has not
        // goes straight in: a step whose only answer is "no" is not a step.
        val afterWelcome = {
            if (healthState.available) {
                navController.navigateSingle(Routes.HEALTH_CONNECT)
            } else {
                viewModel.setOnboardingComplete()
                navController.navigateSingle(Routes.HOME, clearFlow = true)
            }
        }

        // A plan started or saved in the editor leads to the Plan screen, and as a tab: the
        // editor is finished with, and pushed on top of it back went there again. A plan
        // started from the card on Home or Plan leaves the reader where the chart comes back.
        val leaveEditor = {
            if (currentRoute == Routes.PLAN_EDIT_ARG) navController.navigateTab(Routes.PLAN)
        }
        // Section 3: a plan cannot start until today has a weight. Where the user
        // entered one by hand there is nothing left to ask, and the plan simply begins.
        val startDraft: (PlanDraft) -> Unit = { draft ->
            val todays = PlanMath.todaysEntry(state.entries, state.today)
            val need = PlanMath.startWeightNeed(state.entries, state.today)
            if (need == StartWeightNeed.READY && todays != null) {
                if (viewModel.startPlan(draft, todays.kg) == null) leaveEditor()
            } else {
                viewModel.openOverlay(Overlay.StartPlan(draft))
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.background)
        ) {
            Column(
                modifier = Modifier
                    // Whatever stands over the screen is all there is to read, as in a window
                    // of its own.
                    .silentWhile(viewModel.overlay != Overlay.None || state.showSuccess || state.showMissed)
                    .fillMaxSize()
                    // The keyboard too, or the last field and its button lie under it.
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = Routes.HOME,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        composable(Routes.ONBOARD) {
                            OnboardingScreen(
                                onSignIn = { navController.navigateSingle(Routes.ACCOUNT) },
                                onContinueOffline = afterWelcome,
                            )
                        }

                        composable(Routes.HEALTH_CONNECT) {
                            // During onboarding this is a step with a decline. Reached
                            // later from Settings it is a settings screen: it gets a back
                            // arrow, and leaving it must not silently switch off a
                            // connection the user already has.
                            val duringOnboarding = !state.settings.onboardingComplete
                            val connect = {
                                healthPermissionLauncher.launch(HealthConnectManager.FOREGROUND_PERMISSIONS)
                            }
                            val review = {
                                runCatching { context.startActivity(viewModel.health.settingsIntent()) }
                                    .onFailure { viewModel.showToast("Health Connect could not be opened") }
                                Unit
                            }
                            HealthConnectScreen(
                                available = healthState.available,
                                connected = state.settings.healthConnectEnabled && healthState.readGranted,
                                onBack = if (duringOnboarding) null else ({ navController.leave(Routes.HEALTH_CONNECT) }),
                                onConnect = connect,
                                // A step of the welcome still has to lead on to the next one.
                                onReview = if (duringOnboarding) connect else review,
                                onSkip = {
                                    if (duringOnboarding) {
                                        viewModel.setHealthConnectEnabled(false)
                                        viewModel.setOnboardingComplete()
                                        navController.navigateSingle(Routes.HOME, clearFlow = true)
                                    } else {
                                        viewModel.setHealthConnectEnabled(false)
                                        navController.leave(Routes.HEALTH_CONNECT)
                                    }
                                },
                                skipLabel = if (duringOnboarding) {
                                    "Not now, I'll log by hand"
                                } else {
                                    "Turn Health Connect off"
                                },
                            )
                        }

                        composable(Routes.BACKGROUND_SYNC) {
                            BackgroundSyncScreen(
                                supported = healthState.backgroundSupported && healthState.available,
                                onBack = if (navController.pastWelcome()) ({ navController.leave(Routes.BACKGROUND_SYNC) }) else null,
                                onAllow = {
                                    viewModel.setOnboardingComplete()
                                    backgroundPermissionLauncher.launch(
                                        HealthConnectManager.BACKGROUND_PERMISSIONS
                                    )
                                },
                                onDecline = {
                                    viewModel.setBackgroundSyncEnabled(false)
                                    if (navController.pastWelcome()) {
                                        navController.leave(Routes.BACKGROUND_SYNC)
                                    } else {
                                        viewModel.setOnboardingComplete()
                                        navController.navigateSingle(Routes.HOME, clearFlow = true)
                                    }
                                },
                            )
                        }

                        composable(Routes.HOME) {
                            // Nothing is known until the first database emission; showing
                            // the day-one screen in the meantime would flash on every start.
                            if (state.loading) {
                                Box(Modifier.fillMaxSize())
                            } else if (state.hasEntries) {
                                HomeScreen(
                                    state = state,
                                    syncing = viewModel.syncing,
                                    onSettings = { navController.navigateSingle(Routes.SETTINGS) },
                                    onPlan = { navController.navigateSingle(Routes.PLAN) },
                                    onPlanEdit = { navController.navigateSingle(Routes.PLAN_EDIT) },
                                    onNewPlan = { navController.navigateSingle(Routes.PLAN_RESTART) },
                                    onStartSuggested = { startDraft(it.toDraft()) },
                                    healthAvailable = healthState.available,
                                    onHealthConnect = { navController.navigateSingle(Routes.HEALTH_CONNECT) },
                                    onLog = { viewModel.openOverlay(Overlay.LogSheet) },
                                    onSyncNow = { viewModel.syncNow() },
                                    adSlot = { if (bannerDue && consent.adsAllowed) AdBanner() },
                                )
                            } else {
                                EmptyHomeScreen(
                                    state = state,
                                    onLogFirst = { viewModel.openOverlay(Overlay.LogSheet) },
                                    onImport = { navController.navigateSingle(Routes.HEALTH_CONNECT) }
                                        .takeIf { healthState.available },
                                    onSetGoal = { navController.navigateSingle(Routes.PLAN_EDIT) },
                                )
                            }
                        }

                        composable(Routes.HISTORY) {
                            HistoryScreen(
                                state = state,
                                onEdit = { viewModel.openOverlay(Overlay.EditEntry(it)) },
                            )
                        }

                        composable(Routes.PLAN) {
                            PlanScreen(
                                state = state,
                                onEdit = { navController.navigateSingle(Routes.PLAN_EDIT) },
                                onNewPlan = { navController.navigateSingle(Routes.PLAN_RESTART) },
                                onStartSuggested = { startDraft(it.toDraft()) },
                                onLog = { viewModel.openOverlay(Overlay.LogSheet) },
                            )
                        }

                        composable(
                            Routes.PLAN_EDIT_ARG,
                            arguments = listOf(
                                navArgument("restart") {
                                    type = NavType.BoolType
                                    defaultValue = false
                                }
                            ),
                        ) { backStack ->
                            PlanEditScreen(
                                state = state,
                                restart = backStack.arguments?.getBoolean("restart") == true,
                                onBack = { navController.leave(Routes.PLAN_EDIT_ARG) },
                                onSave = { target, mode, date, rate ->
                                    viewModel.savePlan(target, mode, date, rate)
                                    leaveEditor()
                                },
                                onStart = startDraft,
                            )
                        }

                        composable(Routes.SETTINGS) {
                            // Gone with the screen, and what it was fetching with it.
                            val onThisScreen = rememberCoroutineScope()
                            var choicesOpening by remember { mutableStateOf(false) }
                            SettingsScreen(
                                state = state,
                                health = healthState,
                                reminderBlocked = state.settings.reminderEnabled && notificationsBlocked,
                                onUnit = viewModel::setUnit,
                                onTheme = viewModel::setTheme,
                                onHealthConnect = { navController.navigateSingle(Routes.HEALTH_CONNECT) },
                                onBackgroundSync = { navController.navigateSingle(Routes.BACKGROUND_SYNC) },
                                onReminder = { navController.navigateSingle(Routes.REMINDER) },
                                onAccount = { navController.navigateSingle(Routes.ACCOUNT) },
                                onExportCsv = { csvLauncher.launch(CsvExport.filename(state.today)) },
                                // §7 marks the gallery's previews "Locked until
                                // purchase", which only means anything if someone who
                                // has not paid can look at them.
                                onWidgets = { navController.navigateSingle(Routes.WIDGETS) },
                                backupPaused = viewModel.backupConflict != null,
                                lastBackupAt = lastBackupAt,
                                lastGoodBackupAt = lastGoodBackupAt,
                                onAdChoices = {
                                    if (activity != null && !choicesOpening) onThisScreen.launch {
                                        choicesOpening = true
                                        val opened = viewModel.adConsent.openChoices(activity) {
                                            viewModel.overlay == Overlay.None &&
                                                navController.currentDestination?.route == Routes.SETTINGS &&
                                                activity.lifecycle.currentState == Lifecycle.State.RESUMED
                                        }
                                        choicesOpening = false
                                        if (!opened) {
                                            viewModel.showToast("Your ad choices could not be opened. Try again in a moment.")
                                        }
                                    }
                                    Unit
                                }.takeIf { bannerDue && consent.choicesOffered },
                                adChoicesOpening = choicesOpening,
                                onDeleteAll = { viewModel.openOverlay(Overlay.ConfirmDeleteAll) },
                            )
                        }

                        composable(Routes.ACCOUNT) {
                            AccountScreen(
                                state = state,
                                viewModel = viewModel,
                                onBack = { navController.leave(Routes.ACCOUNT) },
                                // From onboarding the flow continues; a restored
                                // backup is already on board at this point.
                                onContinueOnboarding = afterWelcome,
                            )
                        }

                        composable(Routes.REMINDER) {
                            ReminderScreen(
                                state = state,
                                notificationsBlocked = notificationsBlocked,
                                exactAlarmsDenied = exactAlarmsDenied,
                                onBack = { navController.leave(Routes.REMINDER) },
                                onToggle = { enabled ->
                                    val needsPermission = enabled &&
                                        Build.VERSION.SDK_INT >= 33 &&
                                        ContextCompat.checkSelfPermission(
                                            context,
                                            android.Manifest.permission.POST_NOTIFICATIONS,
                                        ) != PackageManager.PERMISSION_GRANTED
                                    // Once Android stops showing the dialog, launching it
                                    // again does nothing and the switch would never move
                                    // again — so send the user to the settings page that
                                    // can still grant it.
                                    when {
                                        !needsPermission -> viewModel.setReminderEnabled(enabled)
                                        notificationAskRefused -> {
                                            reminderAwaitsSettings = true
                                            openNotificationSettings(context)
                                        }
                                        else -> notificationLauncher.launch(
                                            android.Manifest.permission.POST_NOTIFICATIONS
                                        )
                                    }
                                },
                                onTime = viewModel::setReminderTime,
                                onQuickLog = viewModel::setQuickLog,
                                onPreview = { viewModel.openOverlay(Overlay.NotificationPreview) },
                                onOpenNotificationSettings = { openNotificationSettings(context) },
                                onAllowExactAlarms = { openExactAlarmSettings(context) },
                            )
                        }

                        composable(Routes.WIDGETS) {
                            WidgetsScreen(
                                state = state,
                                onTapWidget = { viewModel.openOverlay(Overlay.WidgetInfo(it)) },
                                onUnlock = { viewModel.openOverlay(Overlay.Paywall) },
                            )
                        }
                    }
                }

                if (currentRoute in Routes.withBottomBar) {
                    BottomBar(
                        currentRoute = currentRoute,
                        onHome = { navController.navigateTab(Routes.HOME) },
                        onHistory = { navController.navigateTab(Routes.HISTORY) },
                        onLog = { viewModel.openOverlay(Overlay.LogSheet) },
                        onPlan = { navController.navigateTab(Routes.PLAN) },
                        onSettings = { navController.navigateTab(Routes.SETTINGS) },
                    )
                }
            }

            // ---- overlays ------------------------------------------------

            val overlay = viewModel.overlay
            // See AppViewModel.overlaySession.
            key(viewModel.overlaySession) {
                // Sheets and dialogs are drawn in this Box rather than in windows of their
                // own, so back would otherwise sail past them into the NavController — and
                // on Home, where the back stack is empty, straight out of the app.
                // On a question it means "keep it", as everywhere else on that dialog.
                BackHandler(enabled = overlay !is Overlay.None) {
                    if (overlay is Overlay.ConfirmDeleteEntry) viewModel.keepEntry(overlay.entry)
                    else viewModel.dismissOverlay()
                }

                BottomSheetScaffold(
                    visible = overlay is Overlay.LogSheet,
                    onDismiss = viewModel::dismissOverlay,
                ) {
                    LogSheet(
                        unit = state.settings.unit,
                        lastKnownKg = state.currentKg,
                        lastWeighIn = tech.idct.weighttracker.ui.Format.lastWeighIn(
                            state.entries, state.today, state.settings.unit,
                        ),
                        today = state.today,
                        onSave = { viewModel.saveWeight(it) },
                    )
                }

                val editing = overlay as? Overlay.EditEntry
                BottomSheetScaffold(visible = editing != null, onDismiss = viewModel::dismissOverlay) {
                    editing?.let { current ->
                        EditEntrySheet(
                            entry = current.entry,
                            unit = state.settings.unit,
                            onSave = { viewModel.updateEntry(current.entry.date, it) },
                            onDelete = { viewModel.askToDeleteEntry(current.entry) },
                        )
                    }
                }

                BottomSheetScaffold(
                    visible = overlay is Overlay.Paywall,
                    onDismiss = viewModel::dismissOverlay,
                ) {
                    PaywallSheet(
                        price = billingState.price,
                        unreachable = billingState.unreachable,
                        takenBack = state.unlock.takenBack && !billingState.pending,
                        message = billingState.notice,
                        onBuy = { activity?.let { viewModel.purchase(it) } },
                        onDismiss = viewModel::dismissOverlay,
                    )
                }

                val widgetInfo = overlay as? Overlay.WidgetInfo
                DialogScaffold(visible = widgetInfo != null, onDismiss = viewModel::dismissOverlay) {
                    widgetInfo?.let { info ->
                        WidgetInfoDialog(
                            kind = info.kind,
                            unlocked = state.unlocked,
                            onPrimary = {
                                if (state.unlocked) {
                                    if (!WidgetUpdater.requestPin(context, info.kind)) {
                                        viewModel.showToast(
                                            "Your launcher doesn't support adding widgets from apps"
                                        )
                                    }
                                    viewModel.dismissOverlay()
                                } else {
                                    viewModel.openOverlay(Overlay.Paywall)
                                }
                            },
                            onDismiss = viewModel::dismissOverlay,
                        )
                    }
                }

                DialogScaffold(
                    visible = overlay is Overlay.ConfirmDeleteAll,
                    onDismiss = viewModel::dismissOverlay,
                ) {
                    ConfirmDeleteDialog(
                        signedIn = state.settings.signedInEmail != null,
                        onConfirm = { viewModel.deleteAllData() },
                        onDismiss = viewModel::dismissOverlay,
                    )
                }

                val deleting = overlay as? Overlay.ConfirmDeleteEntry
                DialogScaffold(
                    visible = deleting != null,
                    // Back to the sheet it was opened from, not out of everything.
                    onDismiss = { deleting?.let { viewModel.keepEntry(it.entry) } },
                ) {
                    deleting?.let { pending ->
                        ConfirmDeleteEntryDialog(
                            entry = pending.entry,
                            unit = state.settings.unit,
                            onConfirm = { viewModel.deleteEntry(pending.entry.date) },
                            onDismiss = { viewModel.keepEntry(pending.entry) },
                        )
                    }
                }

                if (overlay is Overlay.NotificationPreview) {
                    // The next one that will really come, in its own words and from the same
                    // functions. The card of this moment says nothing about it: today may be
                    // answered, and then none comes before tomorrow.
                    val time = state.settings.reminderTime
                    val day = ReminderSchedule.nextCardDay(
                        LocalDateTime.now(), time, Format.loggedByHandToday(state.entries, state.today),
                    )
                    NotificationPreview(
                        at = LocalDateTime.of(day, time),
                        title = Reminder.title(time),
                        body = Format.reminderBody(state.entries, state.plan, state.settings.unit, day),
                        lastKnownKg = state.currentKg,
                        unit = state.settings.unit,
                        quickLog = state.settings.quickLogFromNotification,
                        onDismiss = viewModel::dismissOverlay,
                    )
                }

                val startPlan = overlay as? Overlay.StartPlan
                DialogScaffold(visible = startPlan != null, onDismiss = viewModel::dismissOverlay) {
                    startPlan?.let { pending ->
                        val todays = PlanMath.todaysEntry(state.entries, state.today)
                        StartWeightDialog(
                            need = PlanMath.startWeightNeed(state.entries, state.today),
                            syncedKg = todays?.takeIf { it.source != EntrySource.MANUAL }?.kg,
                            turnedTowardsKg = pending.draft.targetKg.takeIf { pending.turned },
                            lastKnownKg = state.currentKg,
                            unit = state.settings.unit,
                            today = state.today,
                            healthConnected = state.settings.healthConnectEnabled &&
                                healthState.readGranted,
                            syncing = viewModel.syncing,
                            onSyncNow = { viewModel.syncNow() },
                            onConfirm = { kg ->
                                // Only on a plan that really started: a weight the target
                                // rules out leaves the dialog up with the reason on screen.
                                if (viewModel.startPlan(pending.draft, kg) == null) leaveEditor()
                            },
                            onDismiss = viewModel::dismissOverlay,
                        )
                    }
                }
            }

            // §12 said the app never congratulates; the finish line is the one
            // exception, and it happens exactly once per plan. Both endings lead to a
            // NEW plan rather than an edit of the finished one: keeping the old pinned
            // origin would draw the next plan line from a weight two months old and
            // start it already behind.
            if (state.showSuccess) {
                SuccessScreen(
                    state = state,
                    onDismiss = viewModel::dismissSuccess,
                    onNewGoal = {
                        viewModel.dismissSuccess()
                        navController.navigateSingle(Routes.PLAN_RESTART)
                    },
                )
            }

            // The other ending: the date ran out with the goal not reached.
            if (state.showMissed) {
                MissedScreen(
                    state = state,
                    onDismiss = viewModel::dismissMissed,
                    onNewPlan = {
                        viewModel.dismissMissed()
                        navController.navigateSingle(Routes.PLAN_RESTART)
                    },
                )
            }

            // Not over an ending. A takeover owns the screen, and the toast sits at
            // the same height as its primary button: logging the weight that earns
            // the trophy put "Logged 79.8 kg" straight over "Set a new goal" for as
            // long as it lasted. The trophy is already saying the number anyway.
            viewModel.toast?.takeIf { !state.showSuccess && !state.showMissed }?.let { message ->
                Message(
                    message,
                    // Clear of the bottom bar, where there is one.
                    Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(bottom = if (currentRoute in Routes.withBottomBar) 82.dp else 24.dp),
                )
            }
        }
    }
}

/** What the app has to say about something just done. It is read out when it comes. */
@Composable
private fun Message(text: String, modifier: Modifier = Modifier) {
    val colors = WtTheme.colors
    val shape = RoundedCornerShape(WtDimens.rowRadius)
    Row(
        modifier = modifier
            .centred()
            .padding(horizontal = WtDimens.screenPadding)
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceAlt)
            .border(WtDimens.hairline, colors.outline, shape)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 15.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(7.dp).background(colors.onTrack, CircleShape))
        Text(text, style = TextStyle(fontSize = 13.sp), color = colors.onSurface)
    }
}

@Composable
private fun BottomBar(
    currentRoute: String,
    onHome: () -> Unit,
    onHistory: () -> Unit,
    onLog: () -> Unit,
    onPlan: () -> Unit,
    onSettings: () -> Unit,
) {
    val colors = WtTheme.colors
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(66.dp)
            // The tab bar reaches both edges of the screen, and on gesture navigation
            // the outermost ~20 dp of each edge belongs to the system's back swipe.
            // Home is the leftmost tab, so a tap that landed in that strip — or drifted
            // a pixel sideways — was swallowed and came back as a back gesture: the
            // button "did nothing" and the previous screen returned. Claiming the strip
            // for the bar is what the exclusion API is for.
            .systemGestureExclusion()
            .background(colors.background)
            .drawBehind {
                drawLine(
                    color = colors.outline,
                    start = Offset(0f, 0f),
                    end = Offset(size.width, 0f),
                    strokeWidth = 1f,
                )
            },
    ) {
        val labelStyle = barLabelStyle((minOf(maxWidth, WtDimens.contentWidth) - logButtonWidth) / 4 - 6.dp)
        Row(
            modifier = Modifier.centred().selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavItem(WtIcons.Home, "Home", labelStyle, currentRoute == Routes.HOME, onHome, Modifier.weight(1f))
            NavItem(
                WtIcons.ListBulleted,
                "History",
                labelStyle,
                currentRoute == Routes.HISTORY,
                onHistory,
                Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .width(logButtonWidth)
                    .fillMaxHeight()
                    .clickable(role = Role.Button, onClick = onLog),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(23.dp))
                        .background(colors.onTrack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        WtIcons.Add,
                        contentDescription = "Log weight",
                        modifier = Modifier.size(26.dp),
                        tint = colors.onAccent,
                    )
                }
            }
            NavItem(WtIcons.Flag, "Plan", labelStyle, currentRoute == Routes.PLAN, onPlan, Modifier.weight(1f))
            NavItem(
                WtIcons.Settings,
                "Settings",
                labelStyle,
                currentRoute == Routes.SETTINGS || currentRoute == Routes.WIDGETS,
                onSettings,
                Modifier.weight(1f),
            )
        }
    }
}

private val logButtonWidth = 70.dp

/** The reader's text size, as far as "Settings" fits its quarter of the bar on one line. */
@Composable
private fun barLabelStyle(room: Dp): TextStyle {
    val style = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
    val measurer = rememberTextMeasurer()
    return with(LocalDensity.current) {
        val fit = (room.toPx() / measurer.lineWidth("Settings", style)).coerceAtMost(1f)
        if (fit == 1f) style else style.copy(fontSize = (style.fontSize.toPx() * fit).toSp())
    }
}

@Composable
private fun NavItem(
    icon: ImageVector,
    label: String,
    labelStyle: TextStyle,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = WtTheme.colors
    val tint = if (selected) colors.onTrack else colors.muted
    Column(
        modifier = modifier
            .fillMaxHeight()
            .selectable(
                selected = selected,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(23.dp), tint = tint)
        Spacer(Modifier.height(5.dp))
        Text(label, style = labelStyle, color = tint, maxLines = 1)
    }
}

/**
 * Whether the welcome is behind us. It runs on a stack of its own, without Home under it, so
 * this is the question "is there anywhere to go back to". The setting cannot answer it: it is
 * written before the last step's permission dialog opens.
 */
private fun NavHostController.pastWelcome(): Boolean =
    runCatching { getBackStackEntry(Routes.HOME) }.isSuccess

/**
 * Back from [route], however many times it is asked for. A screen can still be tapped while
 * it fades out, and a second pop took the screen underneath it too: Home, or the welcome,
 * which left nothing on screen at all.
 */
private fun NavHostController.leave(route: String) {
    popBackStack(route, inclusive = true)
}

/**
 * Single-top navigation, popping the onboarding flow when it is finished with.
 *
 * [clearFlow] pops the whole graph, so entering or leaving the onboarding flow leaves
 * exactly one entry behind. Popping only to the start destination left Home sitting
 * underneath onboarding, and back from the first screen escaped into an app that had
 * never finished setting itself up.
 */
private fun NavHostController.navigateSingle(route: String, clearFlow: Boolean = false) {
    navigate(route) {
        launchSingleTop = true
        if (clearFlow) popUpTo(graph.id) { inclusive = true }
    }
}

/**
 * A bottom-bar destination — the four tabs, and Widgets when an intent asks for it,
 * which is a bar-carrying screen reached from outside the app. Tabs replace one
 * another instead of stacking, so back from any tab leaves the app rather than
 * replaying the order the tabs were visited in.
 *
 * Deliberately without saveState/restoreState. The standard recipe pairs them so each
 * tab keeps its own back stack, which is right for tabs that have one — and wrong
 * here, where Widgets sits on top of Settings: popping to Home saved that pair, and
 * the next tap on Settings restored it, so the Settings tab opened the Widgets screen
 * instead. A tab goes to its own destination, every time it is pressed.
 */
private fun NavHostController.navigateTab(route: String) {
    navigate(route) {
        launchSingleTop = true
        popUpTo(graph.findStartDestination().id) { inclusive = false }
    }
}

/** The only route left once Android has stopped showing the permission dialog. */
private fun openNotificationSettings(context: android.content.Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

/** Android 12+: "Alarms & reminders" is a Settings toggle, not a runtime dialog. */
private fun openExactAlarmSettings(context: android.content.Context) {
    if (Build.VERSION.SDK_INT < 31) return
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

private fun requestBatteryExemption(context: android.content.Context) {
    val power = context.getSystemService(PowerManager::class.java) ?: return
    if (power.isIgnoringBatteryOptimizations(context.packageName)) return
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
