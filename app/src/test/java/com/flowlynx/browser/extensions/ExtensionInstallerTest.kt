package com.flowlynx.browser.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files

class ExtensionInstallerTest {

    /** Zero-yielding stream of [remaining] bytes without holding them in RAM. */
    private class RepeatingZeroStream(private var remaining: Long) : InputStream() {
        override fun read(): Int = if (remaining-- > 0) 0 else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val n = minOf(len.toLong(), remaining).toInt()
            b.fill(0, off, off + n)
            remaining -= n
            return n
        }
    }

    @Test
    fun acceptsDirectHttpsXpi() {
        assertEquals(
            "https://example.com/addon.xpi",
            ExtensionInstaller.validateRemoteXpiUrl("https://example.com/addon.xpi"),
        )
        assertEquals(
            "https://example.com:8443/dir/tool.XPI",
            ExtensionInstaller.validateRemoteXpiUrl("  https://example.com:8443/dir/tool.XPI  "),
        )
    }

    @Test
    fun rejectsHttpAndUnsupportedSchemes() {
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("http://example.com/addon.xpi"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("ftp://example.com/addon.xpi"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("file:///tmp/addon.xpi"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("about:config"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("data:text/plain,hi"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("javascript:alert(1)"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("example.com/addon.xpi"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl(null))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("   "))
    }

    @Test
    fun rejectsNonXpiPaths() {
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://example.com/addon.zip"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://example.com/"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://example.com"))
    }

    @Test
    fun rejectsUnsafeUriParts() {
        // userinfo
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://user:pass@example.com/a.xpi"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://user@example.com/a.xpi"))
        // query / fragment never ride along
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://example.com/a.xpi?x=1"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://example.com/a.xpi#sig"))
        // traversal
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://example.com/../a.xpi"))
        // whitespace
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://example.com/a b.xpi"))
    }

    @Test
    fun stagingName_blocksTraversal() {
        assertEquals("evil.xpi", ExtensionInstaller.sanitizeStagingName("../../evil.xpi"))
        assertEquals("evil.xpi", ExtensionInstaller.sanitizeStagingName("C:\\tmp\\evil.xpi"))
        assertEquals("extension.xpi", ExtensionInstaller.sanitizeStagingName(null))
        assertEquals("extension.xpi", ExtensionInstaller.sanitizeStagingName(""))
        val suffixed = ExtensionInstaller.sanitizeStagingName("addon")
        assertTrue(suffixed.endsWith(".xpi"))
        assertFalse('/' in suffixed)
        assertFalse('\\' in suffixed)
        assertFalse(".." in suffixed)
    }

    @Test
    fun stagingFile_staysInsideStagingDir() {
        val cache = Files.createTempDirectory("ext-cache").toFile()
        try {
            val staged = ExtensionInstaller.stagingFile(cache, "../../evil.xpi")
            assertEquals(File(cache, ExtensionInstaller.STAGING_DIR_NAME), staged.parentFile)
            assertEquals("evil.xpi", staged.name)
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun copyBounded_successAndCleanup() {
        val cache = Files.createTempDirectory("ext-copy").toFile()
        try {
            val dest = ExtensionInstaller.stagingFile(cache, "tool.xpi")
            val payload = ByteArray(4096) { it.toByte() }
            val result = ExtensionInstaller.copyBounded(ByteArrayInputStream(payload), dest, 8192)
            assertTrue(result is ExtensionInstaller.CopyResult.Success)
            assertEquals(4096L, (result as ExtensionInstaller.CopyResult.Success).bytesCopied)
            assertTrue(dest.isFile)
            ExtensionInstaller.deleteStaging(dest)
            assertFalse(dest.exists())
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun copyBounded_tooLargeDeletesPartial() {
        val cache = Files.createTempDirectory("ext-large").toFile()
        try {
            val dest = ExtensionInstaller.stagingFile(cache, "big.xpi")
            val payload = ByteArray(4096) { 1 }
            val result = ExtensionInstaller.copyBounded(ByteArrayInputStream(payload), dest, 16)
            assertTrue(result is ExtensionInstaller.CopyResult.TooLarge)
            assertFalse(dest.exists())
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun singlePromptGuard_resolvesExactlyOnce() {
        val guard = ExtensionInstaller.SinglePromptGuard()
        assertTrue(guard.tryResolve())
        assertFalse(guard.tryResolve())
        assertFalse(guard.tryResolve())
        assertTrue(guard.isResolved())
        guard.reset()
        assertFalse(guard.isResolved())
        assertTrue(guard.tryResolve())
    }

    @Test
    fun outcomeCodes_coverFailureMatrix() {
        assertEquals(
            ExtensionInstaller.OUTCOME_DOWNLOAD_FAILED,
            ExtensionInstaller.outcomeForInstallCode(-1),
        )
        assertEquals(
            ExtensionInstaller.OUTCOME_INVALID_XPI,
            ExtensionInstaller.outcomeForInstallCode(-3),
        )
        assertEquals(
            ExtensionInstaller.OUTCOME_UNSUPPORTED,
            ExtensionInstaller.outcomeForInstallCode(-11),
        )
        assertEquals(
            ExtensionInstaller.OUTCOME_UNSUPPORTED,
            ExtensionInstaller.outcomeForInstallCode(-12),
        )
        assertEquals(
            ExtensionInstaller.OUTCOME_CANCELLED,
            ExtensionInstaller.outcomeForInstallCode(-100),
        )
        assertEquals(
            ExtensionInstaller.OUTCOME_INSTALL_FAILED,
            ExtensionInstaller.outcomeForInstallCode(-999),
        )
    }

    @Test
    fun scopes_areDedupedAndBounded() {
        val scopes = ExtensionInstaller.sanitizeScopes(
            arrayOf("tabs", "tabs", "  "),
            arrayOf("*://*.example.com/*"),
            arrayOf("technicalAndInteraction"),
        )
        assertEquals(listOf("tabs", "*://*.example.com/*", "technicalAndInteraction"), scopes)
        val many = Array(100) { "perm$it" }
        assertTrue((ExtensionInstaller.sanitizeScopes(many, null, null).size) <= 50)
        val long = "p".repeat(250)
        assertEquals(
            listOf("p".repeat(ExtensionInstaller.MAX_SCOPE_LENGTH)),
            ExtensionInstaller.sanitizeScopes(arrayOf(long), null, null),
        )
    }

    @Test
    fun installedRow_labelsActiveAndDisabled() {
        assertEquals(
            "uBlock Origin (active)",
            ExtensionInstaller.formatInstalledRow("uBlock Origin", "ublock@example.com", true),
        )
        assertEquals(
            "Dark Reader (disabled)",
            ExtensionInstaller.formatInstalledRow("Dark Reader", "dark@example.com", false),
        )
    }

    @Test
    fun installedRow_fallsBackToId() {
        assertEquals(
            "my-id (active)",
            ExtensionInstaller.formatInstalledRow(null, "my-id", true),
        )
        assertEquals(
            "my-id (disabled)",
            ExtensionInstaller.formatInstalledRow("   ", "my-id", false),
        )
        assertEquals(
            "my-id (active)",
            ExtensionInstaller.formatInstalledRow("", "  my-id  ", true),
        )
    }

    @Test
    fun installedRow_truncatesToEightyChars() {
        val exact = "e".repeat(80)
        assertEquals(
            "$exact (disabled)",
            ExtensionInstaller.formatInstalledRow(exact, "id", false),
        )
        assertEquals(
            "n".repeat(80) + " (active)",
            ExtensionInstaller.formatInstalledRow("n".repeat(100), "id", true),
        )
    }

    @Test
    fun installedRow_rejectsBlank() {
        assertNull(ExtensionInstaller.formatInstalledRow(null, null, true))
        assertNull(ExtensionInstaller.formatInstalledRow(null, "   ", false))
        assertNull(ExtensionInstaller.formatInstalledRow("  ", "", true))
    }

    @Test
    fun installedRow_flattensNewlineControls() {
        assertEquals(
            "Evil Fake (active)",
            ExtensionInstaller.formatInstalledRow("Evil\nFake", "id", true),
        )
        assertEquals(
            "a  b (disabled)",
            ExtensionInstaller.formatInstalledRow("a\r\nb", "id", false),
        )
        assertEquals(
            "id (active)",
            ExtensionInstaller.formatInstalledRow("\n", "id", true),
        )
    }

    @Test
    fun ublockId_matchesOfficialIdOnly() {
        assertTrue(ExtensionInstaller.isUblockId("uBlock0@raymondhill.net"))
        assertTrue(ExtensionInstaller.isUblockId("  uBlock0@raymondhill.net  "))
        assertFalse(ExtensionInstaller.isUblockId("ublock@example.com"))
        assertFalse(ExtensionInstaller.isUblockId("ublock0@raymondhill.net"))
        assertFalse(ExtensionInstaller.isUblockId(null))
        assertFalse(ExtensionInstaller.isUblockId("   "))
    }

    @Test
    fun containsUblockId_skipsDuplicates() {
        assertTrue(
            ExtensionInstaller.containsUblockId(
                listOf("other@id", "uBlock0@raymondhill.net"),
            ),
        )
        assertFalse(
            ExtensionInstaller.containsUblockId(
                listOf("other@id", "dark@example.com"),
            ),
        )
        assertFalse(ExtensionInstaller.containsUblockId(emptyList()))
        assertFalse(ExtensionInstaller.containsUblockId(listOf(null, "  ")))
    }

    @Test
    fun bundledStagingFile_staysInsideStagingDir() {
        val cache = Files.createTempDirectory("ext-ublock").toFile()
        try {
            val staged = ExtensionInstaller.bundledStagingFile(cache)
            assertEquals(File(cache, ExtensionInstaller.STAGING_DIR_NAME), staged.parentFile)
            assertEquals(ExtensionInstaller.UBLOCK_STAGED_NAME, staged.name)
            assertEquals("ublock.xpi", staged.name)
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun copyAssetBounded_success() {
        val cache = Files.createTempDirectory("ext-asset-ok").toFile()
        try {
            val dest = ExtensionInstaller.bundledStagingFile(cache)
            val payload = ByteArray(2048) { it.toByte() }
            val result = ExtensionInstaller.copyAssetBounded(ByteArrayInputStream(payload), dest)
            assertTrue(result is ExtensionInstaller.CopyResult.Success)
            assertEquals(2048L, (result as ExtensionInstaller.CopyResult.Success).bytesCopied)
            assertTrue(dest.isFile)
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun copyAssetBounded_emptyLeavesNothing() {
        val cache = Files.createTempDirectory("ext-asset-empty").toFile()
        try {
            val dest = ExtensionInstaller.bundledStagingFile(cache)
            val result = ExtensionInstaller.copyAssetBounded(ByteArrayInputStream(ByteArray(0)), dest)
            assertTrue(result is ExtensionInstaller.CopyResult.IoError)
            assertFalse(dest.exists())
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun copyAssetBounded_oversizedLeavesNothing() {
        val cache = Files.createTempDirectory("ext-asset-big").toFile()
        try {
            val dest = ExtensionInstaller.bundledStagingFile(cache)
            // Exercise the wrapper itself: one byte over its delegated cap
            // must report TooLarge through copyAssetBounded, not copyBounded.
            val result = ExtensionInstaller.copyAssetBounded(
                RepeatingZeroStream(ExtensionInstaller.MAX_STAGING_BYTES + 1),
                dest,
            )
            assertTrue(result is ExtensionInstaller.CopyResult.TooLarge)
            assertFalse(dest.exists())
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun bundledOutcomeCodes_areSanitized() {
        assertEquals("already_installed", ExtensionInstaller.OUTCOME_ALREADY_INSTALLED)
        assertEquals("missing_asset", ExtensionInstaller.OUTCOME_MISSING_ASSET)
        assertEquals("extensions/ublock.xpi", ExtensionInstaller.UBLOCK_ASSET_PATH)
        assertEquals("uBlock0@raymondhill.net", ExtensionInstaller.UBLOCK_EXTENSION_ID)
    }

    @Test
    fun shouldSkipBundledInstall_skipsOnlyWhenUblockListed() {
        assertTrue(
            ExtensionInstaller.shouldSkipBundledInstall(
                listOf("other@id", "uBlock0@raymondhill.net"),
            ),
        )
        assertTrue(
            ExtensionInstaller.shouldSkipBundledInstall(
                listOf("  uBlock0@raymondhill.net  "),
            ),
        )
        assertFalse(
            ExtensionInstaller.shouldSkipBundledInstall(
                listOf("other@id", "dark@example.com"),
            ),
        )
        assertFalse(ExtensionInstaller.shouldSkipBundledInstall(emptyList()))
        assertFalse(ExtensionInstaller.shouldSkipBundledInstall(listOf(null, "  ")))
    }

    @Test
    fun outcomeForBundledCopy_mapsCallerOutcomes() {
        assertNull(
            ExtensionInstaller.outcomeForBundledCopy(
                ExtensionInstaller.CopyResult.Success(8L),
            ),
        )
        assertEquals(
            ExtensionInstaller.OUTCOME_OVERSIZED,
            ExtensionInstaller.outcomeForBundledCopy(
                ExtensionInstaller.CopyResult.TooLarge,
            ),
        )
        assertEquals(
            ExtensionInstaller.OUTCOME_INVALID_XPI,
            ExtensionInstaller.outcomeForBundledCopy(
                ExtensionInstaller.CopyResult.IoError,
            ),
        )
    }

    @Test
    fun bundledAsset_isVendoredPerSpec() {
        // Pinned Mozilla-signed uBlock Origin binary (uBO 1.78.2):
        // present in the APK source tree and within the staging cap.
        val asset = File("src/main/assets/extensions/ublock.xpi")
        assertTrue(asset.isFile)
        assertEquals(4_650_809L, asset.length())
        assertTrue(asset.length() <= ExtensionInstaller.MAX_STAGING_BYTES)
    }

    @Test
    fun bundledAutoApproveAndPrivateGuards_onlyAllowPinnedUblockWhenArmed() {
        assertTrue(
            ExtensionInstaller.shouldAutoApprovePrompt(
                bundledAutoApprovePending = true,
                extensionId = ExtensionInstaller.UBLOCK_EXTENSION_ID,
            ),
        )
        assertFalse(
            ExtensionInstaller.shouldAutoApprovePrompt(
                bundledAutoApprovePending = false,
                extensionId = ExtensionInstaller.UBLOCK_EXTENSION_ID,
            ),
        )
        assertFalse(
            ExtensionInstaller.shouldAutoApprovePrompt(
                bundledAutoApprovePending = true,
                extensionId = "evil@example.org",
            ),
        )
        assertFalse(
            ExtensionInstaller.shouldAutoApprovePrompt(
                bundledAutoApprovePending = true,
                extensionId = null,
            ),
        )

        assertTrue(
            ExtensionInstaller.shouldAllowPrivateOnInstall(
                allowPrivateRequested = true,
                extensionId = ExtensionInstaller.UBLOCK_EXTENSION_ID,
            ),
        )
        assertFalse(
            ExtensionInstaller.shouldAllowPrivateOnInstall(
                allowPrivateRequested = false,
                extensionId = ExtensionInstaller.UBLOCK_EXTENSION_ID,
            ),
        )
        assertFalse(
            ExtensionInstaller.shouldAllowPrivateOnInstall(
                allowPrivateRequested = true,
                extensionId = "other@example.org",
            ),
        )
    }
}
