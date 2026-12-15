package com.flowlynx.browser.recovery

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64
import java.util.UUID

/**
 * Ciphertext-only durable checkpoint store.
 *
 * Pure-JVM apart from [File]: crypto goes through [CryptoProvider] so unit
 * tests inject a fake while production uses Android Keystore AES-GCM. Files
 * live under `noBackupFilesDir/sessions/<tab-UUID>.state` (never backup,
 * never Room, never logs).
 *
 * Guarantees:
 * - Private writes rejected before serialization/crypto/file work.
 * - AES-GCM over UTF-8 sanitized state with fresh nonce; AAD binds
 *   envelope version, policy version, exact engine build, tab, workspace,
 *   and revision.
 * - Temp-file flush + atomic replace; the final rename runs only when the
 *   caller's liveness check (owner/revision, same serialized gate as
 *   timeout/deletion) still passes. Failures retain the prior commit and
 *   reject late writes; timeouts are never labeled success.
 */
class RecoveryStorage(
    private val sessionsDir: File,
    private val crypto: CryptoProvider,
    private val policyVersion: Int = RecoveryDestinationPolicy.POLICY_VERSION,
    private val engineBuild: String = SessionCheckpointSanitizer.SUPPORTED_ENGINE_BUILD,
) {

    interface CryptoProvider {
        data class Payload(val nonce: ByteArray, val ciphertext: ByteArray)

        fun encrypt(plaintext: ByteArray, aad: ByteArray): Payload

        /** Returns null on any failure (corrupt, tamper, lost key). */
        fun decrypt(nonce: ByteArray, ciphertext: ByteArray, aad: ByteArray): ByteArray?
    }

    sealed interface CommitResult {
        data object Committed : CommitResult
        data class Rejected(val reason: String) : CommitResult
        data class Failed(val reason: String) : CommitResult
    }

    sealed interface LoadResult {
        data class Hit(
            val sanitizedState: String,
            val safeFallbackUrl: String,
            val recoveryUrl: String,
            val tabId: String,
            val workspaceId: String,
            val revision: Long,
        ) : LoadResult

        data class Miss(val reason: String) : LoadResult
    }

    companion object {
        const val ENVELOPE_VERSION: Int = 2
        const val STATE_SUFFIX: String = ".state"
        const val TEMP_SUFFIX: String = ".tmp"

        /** Reject oversized state files instead of reading them unbounded. */
        const val MAX_FILE_BYTES: Long = 2L * 1024 * 1024

        fun stateFileName(tabId: String): String = "$tabId$STATE_SUFFIX"

        /** Tab ids are(UUID) stable identities; anything else is never a state file. */
        fun isValidTabId(tabId: String): Boolean {
            if (tabId.isEmpty()) return false
            return try {
                UUID.fromString(tabId)
                true
            } catch (_: Exception) {
                false
            }
        }

        fun aad(
            envelopeVersion: Int,
            policyVersion: Int,
            engineBuild: String,
            tabId: String,
            workspaceId: String,
            revision: Long,
        ): ByteArray =
            "$envelopeVersion|$policyVersion|$engineBuild|$tabId|$workspaceId|$revision"
                .toByteArray(Charsets.UTF_8)
    }

    fun dir(): File = sessionsDir

    fun stateFile(tabId: String): File = File(sessionsDir, stateFileName(tabId))

    fun commit(
        tabId: String,
        workspaceId: String,
        revision: Long,
        isPrivate: Boolean,
        sanitizedState: String,
        previousRevision: Long? = null,
        isLive: () -> Boolean = { true },
    ): CommitResult {
        // Private or empty payloads are rejected before serialization/crypto/file.
        if (isPrivate) return CommitResult.Rejected("private")
        if (tabId.isBlank() || workspaceId.isBlank()) return CommitResult.Rejected("context")
        if (!isValidTabId(tabId)) return CommitResult.Rejected("bad-tab-id")
        if (sanitizedState.isBlank()) return CommitResult.Rejected("empty-state")
        if (!isLive()) return CommitResult.Rejected("stale")
        // No caller can bypass the allowlist, even with an authenticated envelope.
        val root = RecoveryJson.parseObject(sanitizedState) ?: return CommitResult.Rejected("schema")
        val validated = SessionCheckpointSanitizer.sanitizeParsed(root) as? SessionCheckpointSanitizer.Result.Allowed
            ?: return CommitResult.Rejected("schema")
        if (validated.checkpoint.sanitizedState != sanitizedState) return CommitResult.Rejected("unsafe-state")

        val aadBytes = aad(ENVELOPE_VERSION, policyVersion, engineBuild, tabId, workspaceId, revision)
        val payload = try {
            crypto.encrypt(sanitizedState.toByteArray(Charsets.UTF_8), aadBytes)
        } catch (_: Exception) {
            return CommitResult.Failed("encrypt-failed")
        }

        return try {
            if (!sessionsDir.exists()) sessionsDir.mkdirs()
            val target = stateFile(tabId)
            val temp = File(sessionsDir, stateFileName(tabId) + TEMP_SUFFIX)
            // Retain the exact advertised revision across interrupted file/Room publication.
            // The unadvertised candidate is never accepted by load(expectedRevision).
            val previous = previousRevision?.let { revision ->
                val prior = if (target.isFile && target.length() <= MAX_FILE_BYTES) {
                    RecoveryJson.parseObject(target.readText(Charsets.UTF_8))
                } else null
                selectEnvelope(prior, revision)?.filterKeys { it != "previous" }
            }
            val envelope = linkedMapOf<String, Any?>(
                "data" to Base64.getEncoder().encodeToString(payload.ciphertext),
                "engine" to engineBuild,
                "revision" to revision,
                "nonce" to Base64.getEncoder().encodeToString(payload.nonce),
                "policy" to policyVersion,
                "tab" to tabId,
                "v" to ENVELOPE_VERSION,
                "ws" to workspaceId,
                "previous" to previous,
            )
            FileOutputStream(temp).use { out ->
                out.write(RecoveryJson.stringify(envelope).toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            // Owner/revision gate: reject late writes before replacing.
            if (!isLive()) {
                try {
                    temp.delete()
                } catch (_: Exception) {
                }
                return CommitResult.Rejected("stale")
            }
            val replaced = try {
                // Atomic replace: the prior commit survives unless the move succeeds.
                try {
                    Files.move(
                        temp.toPath(),
                        target.toPath(),
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                } catch (_: Exception) {
                    Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
                true
            } catch (_: Exception) {
                false
            }
            if (!replaced) {
                try {
                    temp.delete()
                } catch (_: Exception) {
                }
                CommitResult.Failed("replace-failed")
            } else {
                CommitResult.Committed
            }
        } catch (_: Exception) {
            CommitResult.Failed("io-failed")
        }
    }

    fun load(
        tabId: String,
        workspaceId: String,
        revision: Long,
        engineBuild: String = this.engineBuild,
        isPrivate: Boolean = false,
    ): LoadResult {
        if (isPrivate) {
            // Defensive: private contexts never restore opaque state; drop stray files.
            try {
                stateFile(tabId).delete()
            } catch (_: Exception) {
            }
            return LoadResult.Miss("private")
        }
        if (!isValidTabId(tabId)) return LoadResult.Miss("bad-tab-id")
        val file = stateFile(tabId)
        if (!file.isFile) return LoadResult.Miss("none")
        if (file.length() > MAX_FILE_BYTES) return LoadResult.Miss("too-large")
        val envelopeText = try {
            file.readText(Charsets.UTF_8)
        } catch (_: Exception) {
            return LoadResult.Miss("unreadable")
        }
        val container = RecoveryJson.parseObject(envelopeText) ?: return LoadResult.Miss("corrupt")
        val envelope = selectEnvelope(container, revision) ?: return LoadResult.Miss("revision")
        val version = exactLong(envelope["v"])?.takeIf { it in 0..Int.MAX_VALUE.toLong() }?.toInt() ?: return LoadResult.Miss("corrupt")
        if (version != ENVELOPE_VERSION) return LoadResult.Miss("version")
        val policy = exactLong(envelope["policy"])?.takeIf { it in 0..Int.MAX_VALUE.toLong() }?.toInt() ?: return LoadResult.Miss("corrupt")
        if (policy != policyVersion) return LoadResult.Miss("policy")
        val storedEngine = envelope["engine"] as? String ?: return LoadResult.Miss("corrupt")
        if (storedEngine != engineBuild) return LoadResult.Miss("engine")
        val storedTab = envelope["tab"] as? String ?: return LoadResult.Miss("corrupt")
        val storedWs = envelope["ws"] as? String ?: return LoadResult.Miss("corrupt")
        val storedGen = exactLong(envelope["revision"]) ?: return LoadResult.Miss("corrupt")
        if (storedTab != tabId || storedWs != workspaceId || storedGen != revision) {
            return LoadResult.Miss("context-mismatch")
        }
        val nonceB64 = envelope["nonce"] as? String ?: return LoadResult.Miss("corrupt")
        val dataB64 = envelope["data"] as? String ?: return LoadResult.Miss("corrupt")
        val nonce = try {
            Base64.getDecoder().decode(nonceB64)
        } catch (_: Exception) {
            return LoadResult.Miss("corrupt")
        }
        val ciphertext = try {
            Base64.getDecoder().decode(dataB64)
        } catch (_: Exception) {
            return LoadResult.Miss("corrupt")
        }
        val aadBytes = aad(version, policy, storedEngine, storedTab, storedWs, storedGen)
        val plaintext = try {
            crypto.decrypt(nonce, ciphertext, aadBytes)
        } catch (_: Exception) {
            null
        } ?: return LoadResult.Miss("decrypt-failed")

        val sanitizedState = try {
            plaintext.toString(Charsets.UTF_8)
        } catch (_: Exception) {
            return LoadResult.Miss("corrupt")
        }
        // Re-derive the safe fallback from the decrypted checkpoint; the
        // only encrypted history can carry approved search terms.
        val root = RecoveryJson.parseObject(sanitizedState) ?: return LoadResult.Miss("corrupt")
        val sanitized = SessionCheckpointSanitizer.sanitizeParsed(root) as? SessionCheckpointSanitizer.Result.Allowed
            ?: return LoadResult.Miss("schema")
        // Authenticate an allowlisted engine-compatible payload, not just valid JSON.
        if (sanitized.checkpoint.sanitizedState != sanitizedState) return LoadResult.Miss("unsafe-state")
        val fallback = sanitized.checkpoint.safeFallbackUrl
        return LoadResult.Hit(
            sanitizedState = sanitizedState,
            safeFallbackUrl = fallback,
            recoveryUrl = sanitized.checkpoint.recoveryUrl,
            tabId = storedTab,
            workspaceId = storedWs,
            revision = storedGen,
        )
    }

    private fun exactLong(value: Any?): Long? = (value as? Number)?.toString()?.toLongOrNull()

    private fun selectEnvelope(container: Map<String, Any?>?, revision: Long): Map<String, Any?>? {
        if (container == null) return null
        if (exactLong(container["revision"]) == revision) return container
        @Suppress("UNCHECKED_CAST")
        val previous = container["previous"] as? Map<String, Any?> ?: return null
        return previous.takeIf { exactLong(it["revision"]) == revision }
    }

    private fun attributesOrAbsent(file: File): java.nio.file.attribute.BasicFileAttributes? = try {
        Files.readAttributes(file.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java,
            java.nio.file.LinkOption.NOFOLLOW_LINKS)
    } catch (_: java.nio.file.NoSuchFileException) { null }

    /** Bounded structural hints authorize cleanup only; load still requires authenticated authority. */
    internal fun ownedArtifactTabIds(workspaceId: String? = null, knownOwners: Map<String, String> = emptyMap(),
                            additionalDirectories: List<File> = emptyList(), temporaryOnly: Boolean = false): Set<String> {
        return buildSet {
            for (directory in (listOf(sessionsDir) + additionalDirectories).distinct()) {
                val attributes = attributesOrAbsent(directory) ?: continue
                check(attributes.isDirectory) { "Checkpoint directory inaccessible" }
                val files = checkNotNull(directory.listFiles()) { "Checkpoint inventory failed" }
                for (file in files) {
                    val tabId = file.name.removeSuffix(TEMP_SUFFIX).removeSuffix(STATE_SUFFIX)
                    val legacyDirectory = isValidTabId(file.name) && file.isDirectory
                    if (!isValidTabId(tabId) || !legacyDirectory && !file.name.endsWith(STATE_SUFFIX) &&
                        !file.name.endsWith(STATE_SUFFIX + TEMP_SUFFIX)) continue
                    if (workspaceId != null && tabId in knownOwners && knownOwners[tabId] != workspaceId) continue
                    if (temporaryOnly && !file.name.endsWith(TEMP_SUFFIX)) {
                        if (!legacyDirectory) continue
                        val hasTemps = Files.walk(file.toPath()).use { paths -> paths.anyMatch { it.fileName.toString().endsWith(TEMP_SUFFIX) } }
                        if (!hasTemps) continue
                    }
                    if (workspaceId == null || knownOwners[tabId] == workspaceId) { add(tabId); continue }
                    val hintFile = if (legacyDirectory) File(file, stateFileName(tabId)) else file
                    check(hintFile.isFile && hintFile.length() <= MAX_FILE_BYTES) { "Checkpoint ownership unreadable" }
                    val hint = RecoveryJson.parseObject(hintFile.readText(Charsets.UTF_8))
                    check(hint?.get("tab") == tabId && hint["ws"] is String) { "Checkpoint ownership unknown" }
                    if (hint["ws"] == workspaceId) add(tabId)
                }
            }
        }
    }

    /** Cache/site-data work removes only owned temporary candidates, preserving committed history. */
    internal fun deleteTemporaryArtifacts(tabId: String, additionalDirectories: List<File> = emptyList()): Boolean {
        if (!isValidTabId(tabId)) return false
        return (listOf(sessionsDir) + additionalDirectories).distinct().map { directory ->
            runCatching {
                if (attributesOrAbsent(directory) != null) {
                    Files.deleteIfExists(File(directory, stateFileName(tabId) + TEMP_SUFFIX).toPath())
                    val legacy = File(directory, tabId)
                    if (attributesOrAbsent(legacy)?.isDirectory == true) {
                        Files.walk(legacy.toPath()).use { paths ->
                            paths.filter { it.fileName.toString().endsWith(TEMP_SUFFIX) }
                                .sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
                        }
                    }
                }
                true
            }.getOrDefault(false)
        }.all { it }
    }

    /** Idempotent success requires both artifacts to be absent, including temporary files. */
    fun delete(tabId: String): Boolean {
        if (!isValidTabId(tabId)) return false
        return listOf(stateFile(tabId), File(sessionsDir, stateFileName(tabId) + TEMP_SUFFIX)).map { file ->
            runCatching {
                // deleteIfExists distinguishes absence from an inaccessible path; File.exists does not.
                Files.deleteIfExists(file.toPath())
                !Files.exists(file.toPath())
            }.getOrDefault(false)
        }.all { it }
    }
}
