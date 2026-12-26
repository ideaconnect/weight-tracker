package tech.idct.weighttracker.ui

import tech.idct.weighttracker.data.health.HealthConnectManager
import tech.idct.weighttracker.domain.AppSettings

/** How a way of syncing stands. A switch by itself says only what somebody wanted. */
enum class SyncState {
    /** This phone cannot do it. */
    UNSUPPORTED,
    OFF,

    /** Switched on, and the permission it needs is not there, or not any more. */
    NEEDS_PERMISSION,
    ON,
}

/**
 * What this phone's Health Connect can do and lets the app do. Every screen that says how
 * the sync stands asks here, so that no two of them can disagree.
 */
data class HealthState(
    val available: Boolean = false,
    val readGranted: Boolean = false,
    val writeGranted: Boolean = false,
    val backgroundGranted: Boolean = false,
    val backgroundSupported: Boolean = HealthConnectManager.backgroundReadLikely,
    /** False until Health Connect has answered once. No permission is missed before that. */
    val answered: Boolean = false,
) {
    /** The sync every time the app is opened. */
    fun syncOnOpen(settings: AppSettings): SyncState = when {
        !available -> SyncState.UNSUPPORTED
        !settings.healthConnectEnabled -> SyncState.OFF
        answered && !readGranted -> SyncState.NEEDS_PERMISSION
        else -> SyncState.ON
    }

    /**
     * The sync every half hour with the app closed. Its switch is kept while Health Connect
     * is off, so that connecting again brings it back. Until then it does nothing, and is off.
     */
    fun syncInBackground(settings: AppSettings): SyncState = when {
        syncOnOpen(settings) != SyncState.ON -> SyncState.OFF
        !backgroundSupported -> SyncState.UNSUPPORTED
        !settings.backgroundSyncEnabled -> SyncState.OFF
        answered && !backgroundGranted -> SyncState.NEEDS_PERMISSION
        else -> SyncState.ON
    }
}
