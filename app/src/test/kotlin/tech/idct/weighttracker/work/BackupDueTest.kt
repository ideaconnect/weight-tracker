package tech.idct.weighttracker.work

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.AppSettings

/** A sync runs every half hour; only one that brought something is worth an upload. */
class BackupDueTest {

    private val on = AppSettings(signedInEmail = "name@example.com", backupEnabled = true)

    @Test
    fun `an upload follows a sync that changed something`() {
        assertTrue(BackupWorker.due(changed = true, settings = on))
        assertFalse("nothing new", BackupWorker.due(changed = false, settings = on))
        assertFalse("switched off", BackupWorker.due(changed = true, settings = on.copy(backupEnabled = false)))
        assertFalse("signed out", BackupWorker.due(changed = true, settings = on.copy(signedInEmail = null)))
    }
}
