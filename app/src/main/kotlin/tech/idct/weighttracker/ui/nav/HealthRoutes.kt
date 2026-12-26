package tech.idct.weighttracker.ui.nav

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import tech.idct.weighttracker.data.health.HealthConnectManager
import tech.idct.weighttracker.domain.AppSettings
import tech.idct.weighttracker.ui.AppViewModel
import tech.idct.weighttracker.ui.HealthState
import tech.idct.weighttracker.ui.SyncState
import tech.idct.weighttracker.ui.screens.BackgroundSyncScreen
import tech.idct.weighttracker.ui.screens.HealthConnectScreen

/**
 * What follows once weight may be read: the question about the background, where this phone
 * can do that and it is not answered yet. Otherwise Home in the welcome, and null for staying
 * on the page, which says how things stand.
 */
internal fun afterHealthConnected(health: HealthState, settings: AppSettings, inWelcome: Boolean): String? = when {
    health.backgroundSupported && !(settings.backgroundSyncEnabled && health.backgroundGranted) ->
        Routes.BACKGROUND_SYNC
    inWelcome -> Routes.HOME
    else -> null
}

/** Background sync is nothing without the connection, so without one its row opens that page. */
internal fun backgroundSyncPage(health: HealthState, settings: AppSettings): String =
    if (health.syncOnOpen(settings) == SyncState.ON) Routes.BACKGROUND_SYNC else Routes.HEALTH_CONNECT

/** A step of the welcome, which leads on, and a page of Settings, which goes back. */
@Composable
internal fun HealthConnectRoute(
    navController: NavHostController,
    viewModel: AppViewModel,
    settings: AppSettings,
    health: HealthState,
) {
    // Asked once: the page still fades out after the welcome is over.
    val inWelcome = remember { !navController.pastWelcome() }
    val request = rememberHealthRequest(
        permission = HealthConnectManager.READ_PERMISSION,
        held = health.readGranted,
        viewModel = viewModel,
    ) { granted ->
        viewModel.onHealthPermissionResult(granted)
        if (HealthConnectManager.READ_PERMISSION in granted) {
            when (afterHealthConnected(health, settings, inWelcome)) {
                Routes.BACKGROUND_SYNC -> navController.navigate(Routes.BACKGROUND_SYNC) {
                    popUpTo(Routes.HEALTH_CONNECT) { inclusive = true }
                }
                Routes.HOME -> navController.finishWelcome(viewModel)
            }
        }
    }
    HealthConnectScreen(
        health = health,
        sync = health.syncOnOpen(settings),
        refused = request.refused,
        onConnect = { request.ask(HealthConnectManager.FOREGROUND_PERMISSIONS) },
        onOpenHealthConnect = rememberOpenHealthConnect(viewModel),
        onDecline = {
            viewModel.turnHealthConnectOff()
            if (inWelcome) navController.finishWelcome(viewModel) else navController.leave(Routes.HEALTH_CONNECT)
        },
        onBack = { navController.leave(Routes.HEALTH_CONNECT) }.takeUnless { inWelcome },
    )
}

/** The last step of the welcome, and a page of Settings afterwards. */
@Composable
internal fun BackgroundSyncRoute(
    navController: NavHostController,
    viewModel: AppViewModel,
    settings: AppSettings,
    health: HealthState,
) {
    val inWelcome = remember { !navController.pastWelcome() }
    val context = LocalContext.current
    val leave = {
        if (inWelcome) navController.finishWelcome(viewModel) else navController.leave(Routes.BACKGROUND_SYNC)
    }
    val request = rememberHealthRequest(
        permission = HealthConnectManager.PERMISSION_READ_BACKGROUND,
        held = health.backgroundGranted,
        viewModel = viewModel,
    ) { granted ->
        viewModel.onBackgroundPermissionResult(granted)
        if (HealthConnectManager.PERMISSION_READ_BACKGROUND in granted) {
            // Section 2: the battery-optimisation exemption is asked for alongside
            // background sync so the job is not deferred indefinitely.
            requestBatteryExemption(context)
            leave()
        }
    }
    BackgroundSyncScreen(
        sync = health.syncInBackground(settings),
        refused = request.refused,
        onAllow = {
            // Android may end the process while its question is open.
            viewModel.setOnboardingComplete()
            request.ask(HealthConnectManager.BACKGROUND_PERMISSIONS)
        },
        onOpenHealthConnect = rememberOpenHealthConnect(viewModel),
        onDecline = {
            viewModel.setBackgroundSyncEnabled(false)
            leave()
        },
        onBack = leave.takeUnless { inWelcome },
    )
}

private class HealthRequest(val refused: Boolean, val ask: (Set<String>) -> Unit)

/**
 * Asks Health Connect for [permission] and hands on what was granted. After a refusal the
 * reader may still allow it in Health Connect's own pages, and coming back with it is the
 * same answer, only later.
 */
@Composable
private fun rememberHealthRequest(
    permission: String,
    /** Whether the permission is there now, as far as the app knows. */
    held: Boolean,
    viewModel: AppViewModel,
    onAnswer: (Set<String>) -> Unit,
): HealthRequest {
    var refused by rememberSaveable { mutableStateOf(false) }
    val answered = { granted: Set<String> ->
        refused = permission !in granted
        onAnswer(granted)
    }
    val launcher = rememberLauncherForActivityResult(viewModel.health.permissionContract(), answered)
    LaunchedEffect(refused, held) {
        if (refused && held) answered(setOf(permission))
    }
    return HealthRequest(refused, launcher::launch)
}

@Composable
private fun rememberOpenHealthConnect(viewModel: AppViewModel): () -> Unit {
    val context = LocalContext.current
    return {
        runCatching { context.startActivity(viewModel.health.settingsIntent()) }
            .onFailure { viewModel.showFailure("Health Connect could not be opened") }
    }
}

@SuppressLint("BatteryLife")
private fun requestBatteryExemption(context: Context) {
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
