package tech.idct.weighttracker.e2e

import androidx.compose.runtime.Composable
import tech.idct.weighttracker.ui.HealthState
import tech.idct.weighttracker.ui.SyncState
import tech.idct.weighttracker.ui.screens.BackgroundSyncScreen
import tech.idct.weighttracker.ui.screens.HealthConnectScreen

/**
 * The two pages about Health Connect in a state of their own. Most of the states need a
 * permission that is missing, which a test cannot take away from its own app.
 */
internal val healthAllowed = HealthState(
    available = true, readGranted = true, writeGranted = true,
    backgroundGranted = true, backgroundSupported = true, answered = true,
)
internal val nothingAllowed =
    healthAllowed.copy(readGranted = false, writeGranted = false, backgroundGranted = false)

@Composable
internal fun ConnectionPage(
    sync: SyncState,
    health: HealthState,
    refused: Boolean = false,
    inWelcome: Boolean = false,
) = HealthConnectScreen(
    health, sync, refused, onConnect = {}, onOpenHealthConnect = {}, onDecline = {},
    onBack = {}.takeUnless { inWelcome },
)

@Composable
internal fun BackgroundPage(sync: SyncState, refused: Boolean = false, inWelcome: Boolean = false) =
    BackgroundSyncScreen(
        sync, refused, onAllow = {}, onOpenHealthConnect = {}, onDecline = {},
        onBack = {}.takeUnless { inWelcome },
    )
