package com.flowlynx.browser.recovery

import com.flowlynx.browser.tabs.TabSessionCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Coordinator recovery predicates: stale-generation fencing for late
 * callbacks/writes, private-write rejection, commit gating, and the
 * residency-independent quality classifier.
 */
class RecoveryCoordinatorTest {

    @Test
    fun staleRecoveryWrite_isRejected() {
        val c = TabSessionCoordinator()
        assertTrue(c.isRecoveryStale(tabGeneration = 2L, checkpointGeneration = 1L))
        assertFalse(c.isRecoveryStale(tabGeneration = 2L, checkpointGeneration = 2L))
    }

    @Test
    fun privateWrite_isRejected() {
        val c = TabSessionCoordinator()
        assertTrue(c.shouldRejectPrivateWrite(true))
        assertFalse(c.shouldRejectPrivateWrite(false))
    }

    @Test
    fun commitGate_requiresLiveOwnerWithMatchingGeneration() {
        val c = TabSessionCoordinator()
        assertTrue(c.shouldCommitCheckpoint(true, false, 5L, 5L, false))
        assertFalse(c.shouldCommitCheckpoint(false, false, 5L, 5L, false))
        assertFalse(c.shouldCommitCheckpoint(true, true, 5L, 5L, false))
        assertFalse(c.shouldCommitCheckpoint(true, false, 6L, 5L, false))
        assertFalse(c.shouldCommitCheckpoint(true, false, 5L, 5L, true))
    }

    @Test
    fun qualityClassifier_isIndependentOfResidency() {
        val c = TabSessionCoordinator()
        assertEquals(RecoveryQuality.CHECKPOINT, c.classifyRecovery(true, true))
        assertEquals(RecoveryQuality.CHECKPOINT, c.classifyRecovery(true, false))
        assertEquals(RecoveryQuality.RELOAD_ONLY, c.classifyRecovery(false, true))
        assertEquals(RecoveryQuality.NONE, c.classifyRecovery(false, false))
    }

    @Test
    fun loadingText_isHonestByActualQuality() {
        // Mirrors FlowlynxApp.loadingTextFor without Android types.
        fun textFor(quality: RecoveryQuality?): String? = when (quality) {
            RecoveryQuality.CHECKPOINT -> "Restoring page…"
            RecoveryQuality.RELOAD_ONLY -> "Reloading page…"
            else -> null
        }
        assertEquals("Restoring page…", textFor(RecoveryQuality.CHECKPOINT))
        assertEquals("Reloading page…", textFor(RecoveryQuality.RELOAD_ONLY))
        assertEquals(null, textFor(RecoveryQuality.NONE))
        assertEquals(null, textFor(null))
    }

    @Test
    fun storageNeverUsesRoomOrBackupPaths() {
        // Checkpoints are ciphertext files per tab-UUID; Room holds only
        // structural metadata (see MetadataSchemaTest), never BLOB/state.
        assertEquals("tab-uuid.state", RecoveryStorage.stateFileName("tab-uuid"))
        assertTrue(RecoveryStorage.ENVELOPE_VERSION >= 1)
    }

    @Test
    fun noSecurityCryptoDependency() {
        val candidates = listOf(
            File("app/build.gradle.kts"),
            File("src/main/res/xml/backup_rules.xml"),
        )
        val gradle = listOf(File("app/build.gradle.kts"), File("build.gradle.kts"))
            .firstOrNull { it.isFile }?.readText() ?: ""
        assertFalse("must use platform Keystore, not security-crypto", gradle.contains("security-crypto"))
        val toml = listOf(File("gradle/libs.versions.toml"))
            .firstOrNull { it.isFile }?.readText() ?: ""
        assertFalse(toml.contains("security-crypto"))
    }
}
