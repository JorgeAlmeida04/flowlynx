package com.flowlynx.browser.recovery

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/**
 * Storage I/O matrix with an in-memory AES-GCM fake (same algorithm/shape as
 * the Keystore provider, without Android): fresh nonces, AAD-bound envelope,
 * atomic temp-flush replace under an owner/revision gate, private rejection
 * before serialization, and corrupt/mismatch/key-loss fallback.
 */
class RecoveryStorageTest {

    private class FakeAesGcm(var keyLost: Boolean = false, var failEncrypt: Boolean = false) :
        RecoveryStorage.CryptoProvider {
        private var key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

        fun rotateKey() {
            key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        }

        override fun encrypt(plaintext: ByteArray, aad: ByteArray): RecoveryStorage.CryptoProvider.Payload {
            if (failEncrypt) throw IllegalStateException("encrypt boom")
            val nonce = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
            cipher.updateAAD(aad)
            return RecoveryStorage.CryptoProvider.Payload(nonce, cipher.doFinal(plaintext))
        }

        override fun decrypt(nonce: ByteArray, ciphertext: ByteArray, aad: ByteArray): ByteArray? {
            if (keyLost) return null
            return try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce))
                cipher.updateAAD(aad)
                cipher.doFinal(ciphertext)
            } catch (_: Exception) {
                null
            }
        }
    }

    private companion object {
        const val TAB_A = "550e8400-e29b-41d4-a716-446655440001"
        const val TAB_B = "550e8400-e29b-41d4-a716-446655440002"
    }

    private fun sanitizedState(): String =
        """{"history":{"entries":[{"url":"https://example.com/a"}],"index":1}}"""

    private fun storage(dir: File, crypto: FakeAesGcm): RecoveryStorage =
        RecoveryStorage(dir, crypto)

    @Test
    fun commit_thenLoad_roundTripsSameContext() {
        val dir = Files.createTempDirectory("sessions").toFile()
        val crypto = FakeAesGcm()
        val store = storage(dir, crypto)
        val commit = store.commit(TAB_A, "ws-1", 3L, false, sanitizedState()) { true }
        assertTrue(commit is RecoveryStorage.CommitResult.Committed)
        val loaded = store.load(TAB_A, "ws-1", 3L)
        val hit = loaded as RecoveryStorage.LoadResult.Hit
        assertEquals(sanitizedState(), hit.sanitizedState)
        assertEquals("https://example.com/a", hit.safeFallbackUrl)
    }

    @Test
    fun fractionalOrOverflowingAuthorityFieldsAreRejectedWithoutTruncation() {
        val dir = Files.createTempDirectory("sessions").toFile()
        val store = storage(dir, FakeAesGcm())
        store.commit(TAB_A, "ws-1", 3L, false, sanitizedState())
        val file = File(dir, "$TAB_A.state")
        val original = RecoveryJson.parseObject(file.readText())!!
        for ((field, value) in listOf("revision" to 3.5, "v" to 2.5, "policy" to 1.5,
                "v" to 4294967298L)) {
            file.writeText(RecoveryJson.stringify(original + (field to value)))
            assertTrue("Malformed $field accepted", store.load(TAB_A, "ws-1", 3L) is RecoveryStorage.LoadResult.Miss)
        }
    }

    @Test
    fun freshNonce_everyCommitDiffers() {
        val dir = Files.createTempDirectory("sessions").toFile()
        val crypto = FakeAesGcm()
        val store = storage(dir, crypto)
        store.commit(TAB_A, "ws-1", 1L, false, sanitizedState()) { true }
        val first = File(dir, "$TAB_A.state").readText()
        store.commit(TAB_A, "ws-1", 1L, false, sanitizedState()) { true }
        val second = File(dir, "$TAB_A.state").readText()
        assertNotEquals(first, second)
    }

    @Test
    fun tamperedCiphertext_discardedSafely() {
        val dir = Files.createTempDirectory("sessions").toFile()
        val store = storage(dir, FakeAesGcm())
        store.commit(TAB_A, "ws-1", 1L, false, sanitizedState()) { true }
        val file = File(dir, "$TAB_A.state")
        val envelopeText = file.readText()
        val envelope = RecoveryJson.parseObject(envelopeText)!!
        val data = envelope["data"] as String
        // Flip one base64 char so GCM auth fails.
        val tamperedData = if (data[0] != 'A') "A" + data.drop(1) else "B" + data.drop(1)
        val tampered = envelope.toMutableMap().apply { put("data", tamperedData) }
        file.writeText(RecoveryJson.stringify(tampered))
        val loaded = store.load(TAB_A, "ws-1", 1L)
        assertTrue(loaded is RecoveryStorage.LoadResult.Miss)
    }

    @Test
    fun contextMismatch_rejected() {
        val dir = Files.createTempDirectory("sessions").toFile()
        val store = storage(dir, FakeAesGcm())
        store.commit(TAB_A, "ws-1", 1L, false, sanitizedState()) { true }
        assertTrue(store.load(TAB_B, "ws-1", 1L) is RecoveryStorage.LoadResult.Miss)
        assertTrue(store.load(TAB_A, "ws-2", 1L) is RecoveryStorage.LoadResult.Miss)
        assertTrue(store.load(TAB_A, "ws-1", 2L) is RecoveryStorage.LoadResult.Miss)
        assertTrue(
            store.load(TAB_A, "ws-1", 1L, engineBuild = "0.0") is RecoveryStorage.LoadResult.Miss,
        )
    }

    @Test
    fun keyLoss_fallsBackToMiss() {
        val dir = Files.createTempDirectory("sessions").toFile()
        val crypto = FakeAesGcm()
        val store = storage(dir, crypto)
        store.commit(TAB_A, "ws-1", 1L, false, sanitizedState()) { true }
        crypto.keyLost = true
        assertTrue(store.load(TAB_A, "ws-1", 1L) is RecoveryStorage.LoadResult.Miss)
        crypto.keyLost = false
        crypto.rotateKey()
        assertTrue(store.load(TAB_A, "ws-1", 1L) is RecoveryStorage.LoadResult.Miss)
    }

    @Test
    fun privateWrite_rejectedBeforeFile() {
        val dir = Files.createTempDirectory("sessions").toFile()
        val store = storage(dir, FakeAesGcm())
        val result = store.commit(TAB_A, "ws-1", 1L, true, sanitizedState()) { true }
        assertTrue(result is RecoveryStorage.CommitResult.Rejected)
        assertTrue(!File(dir, "$TAB_A.state").exists())
        assertTrue(!File(dir, "$TAB_A.state.tmp").exists())
    }

    @Test
    fun privateLoad_neverRestoresAndDropsStrayFile() {
        val dir = Files.createTempDirectory("sessions").toFile()
        val crypto = FakeAesGcm()
        val store = storage(dir, crypto)
        store.commit(TAB_A, "ws-1", 1L, false, sanitizedState()) { true }
        assertTrue(File(dir, "$TAB_A.state").exists())
        val loaded = store.load(TAB_A, "ws-1", 1L, isPrivate = true)
        assertTrue(loaded is RecoveryStorage.LoadResult.Miss)
        assertTrue(!File(dir, "$TAB_A.state").exists())
    }

    @Test
    fun staleWrite_rejectedAndNoTempLeftBehind() {
        val dir = Files.createTempDirectory("sessions").toFile()
        val store = storage(dir, FakeAesGcm())
        val result = store.commit(TAB_A, "ws-1", 1L, false, sanitizedState()) { false }
        assertTrue(result is RecoveryStorage.CommitResult.Rejected)
        assertTrue(!File(dir, "$TAB_A.state").exists())
        assertTrue(!File(dir, "$TAB_A.state.tmp").exists())
    }

    @Test
    fun failureRetainsPriorCommit() {
        val dir = Files.createTempDirectory("sessions").toFile()
        val crypto = FakeAesGcm()
        val store = storage(dir, crypto)
        assertTrue(store.commit(TAB_A, "ws-1", 1L, false, sanitizedState()) { true } is RecoveryStorage.CommitResult.Committed)
        crypto.failEncrypt = true
        val failed = store.commit(TAB_A, "ws-1", 2L, false, sanitizedState()) { true }
        assertTrue(failed is RecoveryStorage.CommitResult.Failed)
        crypto.failEncrypt = false
        // Prior generation-1 commit still loads; generation-2 never replaced it.
        assertTrue(store.load(TAB_A, "ws-1", 1L) is RecoveryStorage.LoadResult.Hit)
        assertTrue(store.load(TAB_A, "ws-1", 2L) is RecoveryStorage.LoadResult.Miss)
    }

    @Test
    fun interruptedAuthorityPublicationRetainsAdvertisedRevisionAcrossRepeatedAttempts() {
        val store = storage(Files.createTempDirectory("sessions").toFile(), FakeAesGcm())
        store.commit(TAB_A, "ws", 1, false, sanitizedState())
        val old = store.stateFile(TAB_A).readBytes()
        store.commit(TAB_A, "ws", 2, false, sanitizedState(), previousRevision = 1)
        // Room still advertises 1 after injected publication failure.
        assertTrue(store.load(TAB_A, "ws", 1) is RecoveryStorage.LoadResult.Hit)
        store.commit(TAB_A, "ws", 3, false, sanitizedState(), previousRevision = 1)
        assertTrue(store.load(TAB_A, "ws", 1) is RecoveryStorage.LoadResult.Hit)
        assertTrue(store.load(TAB_A, "ws", 2) is RecoveryStorage.LoadResult.Miss)
        // After Room advertises 3, replay of an older authenticated file fails.
        store.stateFile(TAB_A).writeBytes(old)
        assertTrue(store.load(TAB_A, "ws", 3) is RecoveryStorage.LoadResult.Miss)
    }

    @Test
    fun authenticatedButUnsupportedPayloadIsRejected() {
        val store = storage(Files.createTempDirectory("sessions").toFile(), FakeAesGcm())
        assertTrue(store.commit(TAB_A, "ws", 1, false, """{"history":[{"url":"https://example.com/a"}]}""") is RecoveryStorage.CommitResult.Rejected)
        assertTrue(store.load(TAB_A, "ws", 1) is RecoveryStorage.LoadResult.Miss)
    }

    @Test
    fun corruptFile_discardedSafely() {
        val dir = Files.createTempDirectory("sessions").toFile()
        val store = storage(dir, FakeAesGcm())
        File(dir, "$TAB_A.state").writeText("{{{not-json")
        assertTrue(store.load(TAB_A, "ws-1", 1L) is RecoveryStorage.LoadResult.Miss)
        File(dir, "$TAB_A.state").writeText("e30=")
        assertTrue(store.load(TAB_A, "ws-1", 1L) is RecoveryStorage.LoadResult.Miss)
    }

    @Test
    fun invalidTabId_rejectedWithoutTouchingFiles() {
        val dir = Files.createTempDirectory("sessions").toFile()
        val store = storage(dir, FakeAesGcm())
        assertTrue(
            store.commit("../evil", "ws-1", 1L, false, sanitizedState()) { true } is
                RecoveryStorage.CommitResult.Rejected,
        )
        assertTrue(
            store.commit("not-a-uuid", "ws-1", 1L, false, sanitizedState()) { true } is
                RecoveryStorage.CommitResult.Rejected,
        )
        assertTrue(store.load("../evil", "ws-1", 1L) is RecoveryStorage.LoadResult.Miss)
        assertTrue(store.load("not-a-uuid", "ws-1", 1L) is RecoveryStorage.LoadResult.Miss)
        assertTrue(store.dir().listFiles()?.isEmpty() ?: true)
    }

    @Test
    fun oversizedFile_rejectedWithoutReading() {
        val dir = Files.createTempDirectory("sessions").toFile()
        val store = storage(dir, FakeAesGcm())
        File(dir, "$TAB_A.state").writeBytes(ByteArray((RecoveryStorage.MAX_FILE_BYTES + 1).toInt()))
        val loaded = store.load(TAB_A, "ws-1", 1L)
        assertTrue(loaded is RecoveryStorage.LoadResult.Miss)
        assertEquals("too-large", (loaded as RecoveryStorage.LoadResult.Miss).reason)
    }

    @Test
    fun noBackupPath_usesSessionsFilePerTab() {
        val noBackup = Files.createTempDirectory("no_backup").toFile()
        val sessionsDir = File(noBackup, "sessions")
        val store = RecoveryStorage(sessionsDir, FakeAesGcm())
        store.commit("550e8400-e29b-41d4-a716-446655440000", "ws-1", 1L, false, sanitizedState()) { true }
        val expected = File(sessionsDir, "550e8400-e29b-41d4-a716-446655440000.state")
        assertTrue(expected.isFile)
        assertEquals("sessions", store.dir().name)
        assertTrue(store.stateFile("550e8400-e29b-41d4-a716-446655440000").name.endsWith(".state"))
        // Ciphertext-only on disk: no plaintext URL visible.
        val raw = expected.readText()
        assertTrue(!raw.contains("https://example.com/a"))
    }
    @Test fun eligibleSearchIsEncryptedButFallbackRemainsQueryFreeAndOldPolicyMisses() {
        val dir = Files.createTempDirectory("search-recovery").toFile()
        val crypto = FakeAesGcm()
        val store = storage(dir, crypto)
        val destination = "https://www.google.com/search?q=compose%20tabs"
        val state = """{"history":{"entries":[{"url":"$destination"}],"index":1}}"""
        assertTrue(store.commit(TAB_A, "ws", 1, false, state) is RecoveryStorage.CommitResult.Committed)
        val hit = store.load(TAB_A, "ws", 1) as RecoveryStorage.LoadResult.Hit
        assertEquals(destination, hit.recoveryUrl)
        assertEquals("https://www.google.com/search", hit.safeFallbackUrl)
        val disk = store.stateFile(TAB_A).readText()
        for (payload in listOf(destination, "compose", "search?q", "formdata", "cookies")) assertFalse(disk.contains(payload))
        assertTrue(RecoveryStorage(dir, crypto, policyVersion = 1).load(TAB_A, "ws", 1) is RecoveryStorage.LoadResult.Miss)
        // Even valid GCM cannot authenticate a transplanted policy value.
        val envelope = RecoveryJson.parseObject(disk)!!
        store.stateFile(TAB_A).writeText(RecoveryJson.stringify(envelope + ("policy" to 1)))
        assertTrue(RecoveryStorage(dir, crypto, policyVersion = 1).load(TAB_A, "ws", 1) is RecoveryStorage.LoadResult.Miss)
    }

    @Test fun coldExplicitDefaultPortMetadataMatchesCanonicalEncryptedSearch() {
        val store = storage(Files.createTempDirectory("default-port").toFile(), FakeAesGcm())
        val destination = "https://www.google.com/search?q=compose"
        val state = """{"history":{"entries":[{"url":"$destination"}],"index":1}}"""
        assertTrue(store.commit(TAB_A, "ws", 1, false, state) is RecoveryStorage.CommitResult.Committed)
        val hydrated = StartupRecovery.hydrateTab(TAB_A, "https://www.google.com:443/search", true)!!
        val hit = store.load(TAB_A, "ws", 1) as RecoveryStorage.LoadResult.Hit
        assertTrue(RecoveryDestinationPolicy.matchesCheckpoint(hydrated.currentUrl, hit.recoveryUrl))
    }

    @Test fun writeAndReadIndependentlyRejectUnsafeOrNoncanonicalAuthenticatedState() {
        val dir = Files.createTempDirectory("search-validation").toFile()
        val crypto = FakeAesGcm()
        val store = storage(dir, crypto)
        for (destination in listOf(
            "https://www.google.com/search?q=compose+tabs",
            "https://www.google.com/search?q=Bearer%20synthetic",
            "https://www.google.com/search?q=compose&start=10",
            "https://custom.example/search?q=compose",
        )) {
            val state = """{"history":{"entries":[{"url":"$destination"}],"index":1}}"""
            assertTrue(store.commit(TAB_A, "ws", 1, false, state) is RecoveryStorage.CommitResult.Rejected)
            assertFalse(store.stateFile(TAB_A).exists())
            val payload = crypto.encrypt(state.toByteArray(), RecoveryStorage.aad(RecoveryStorage.ENVELOPE_VERSION,
                RecoveryDestinationPolicy.POLICY_VERSION, SessionCheckpointSanitizer.SUPPORTED_ENGINE_BUILD, TAB_A, "ws", 1))
            val envelope = linkedMapOf<String, Any?>(
                "v" to RecoveryStorage.ENVELOPE_VERSION, "policy" to RecoveryDestinationPolicy.POLICY_VERSION,
                "engine" to SessionCheckpointSanitizer.SUPPORTED_ENGINE_BUILD, "tab" to TAB_A, "ws" to "ws", "revision" to 1,
                "nonce" to java.util.Base64.getEncoder().encodeToString(payload.nonce),
                "data" to java.util.Base64.getEncoder().encodeToString(payload.ciphertext),
            )
            store.stateFile(TAB_A).writeText(RecoveryJson.stringify(envelope))
            assertTrue(store.load(TAB_A, "ws", 1) is RecoveryStorage.LoadResult.Miss)
            store.stateFile(TAB_A).delete()
        }
    }

    @Test fun deletionRequiresTemporaryAbsenceAndIsIdempotent() {
        val dir = Files.createTempDirectory("purge").toFile()
        val store = storage(dir, FakeAesGcm())
        assertTrue(store.delete(TAB_A))
        val temp = File(dir, "$TAB_A.state.tmp")
        temp.mkdir()
        File(temp, "blocked").writeText("structural fixture")
        assertFalse(store.delete(TAB_A))
        temp.deleteRecursively()
        File(dir, "$TAB_A.state").writeText("ciphertext fixture")
        temp.writeText("ciphertext fixture")
        assertTrue(store.delete(TAB_A))
        assertFalse(temp.exists())
        assertTrue(store.delete(TAB_A))
    }

    @Test fun structuralOwnershipHintsOnlyAuthorizeDeletionAndIncludeTemporaryArtifacts() {
        val dir = Files.createTempDirectory("purge").toFile()
        val store = storage(dir, FakeAesGcm())
        File(dir, "$TAB_A.state.tmp").writeText("""{"tab":"$TAB_A","ws":"owner"}""")
        assertEquals(setOf(TAB_A), store.ownedArtifactTabIds("owner"))
        assertTrue(store.ownedArtifactTabIds("other").isEmpty())
        assertTrue(store.load(TAB_A, "owner", 1) is RecoveryStorage.LoadResult.Miss)
    }

    @Test fun temporaryCleanupPreservesStateAndIncludesOwnedLegacyDirectory() {
        val dir = Files.createTempDirectory("temp-cleanup").toFile()
        val legacy = Files.createTempDirectory("legacy-cleanup").toFile()
        val store = storage(dir, FakeAesGcm())
        File(dir, "$TAB_A.state").writeText("committed fixture")
        File(dir, "$TAB_A.state.tmp").writeText("candidate fixture")
        val legacyOwner = File(legacy, TAB_A).apply { mkdirs() }
        File(legacyOwner, "old.state.tmp").writeText("candidate fixture")
        File(legacyOwner, "old.state").writeText("committed fixture")
        assertEquals(setOf(TAB_A), store.ownedArtifactTabIds("owner", mapOf(TAB_A to "owner"), listOf(legacy), temporaryOnly = true))
        assertTrue(store.deleteTemporaryArtifacts(TAB_A, listOf(legacy)))
        assertTrue(File(dir, "$TAB_A.state").exists())
        assertTrue(File(legacyOwner, "old.state").exists())
        assertFalse(File(dir, "$TAB_A.state.tmp").exists())
        assertFalse(File(legacyOwner, "old.state.tmp").exists())
    }

    @Test fun inventoryDistinguishesAbsentDirectoryFromInvalidDirectoryProbe() {
        val parent = Files.createTempDirectory("inventory").toFile()
        val missing = storage(File(parent, "absent"), FakeAesGcm())
        assertTrue(missing.ownedArtifactTabIds().isEmpty())
        val blocked = File(parent, "blocked").apply { writeText("not a directory") }
        assertTrue(runCatching { storage(blocked, FakeAesGcm()).ownedArtifactTabIds() }.isFailure)
    }

}
