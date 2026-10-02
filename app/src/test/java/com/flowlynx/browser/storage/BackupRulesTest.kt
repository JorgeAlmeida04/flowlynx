package com.flowlynx.browser.storage

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards the I/O matrix backup row: database, preferences, DataStore,
 * recovery/session files, and the Gecko profile must stay excluded from
 * both backup formats (pre-31 full-backup-content plus 31+ cloud-backup
 * and device-transfer).
 */
class BackupRulesTest {

    private fun readResXml(name: String): String {
        val candidates = listOf(
            File("src/main/res/xml/$name"),
            File("app/src/main/res/xml/$name"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("missing res xml: $name (tried ${candidates.map { it.path }})")
        return file.readText()
    }

    private fun readManifest(): String {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("missing manifest (tried ${candidates.map { it.path }})")
        return file.readText()
    }

    @Test
    fun pre31Rules_excludeBrowsingState() {
        val xml = readResXml("backup_rules.xml")
        assertTrue(xml.contains("<full-backup-content>"))
        for (needle in requiredExcludes) {
            assertTrue("backup_rules.xml missing: $needle", xml.contains(needle))
        }
    }

    @Test
    fun api31Rules_excludeBrowsingStateInBothSections() {        val xml = readResXml("data_extraction_rules.xml")
        for (section in listOf("<cloud-backup>", "<device-transfer>")) {
            assertTrue("data_extraction_rules.xml missing $section", xml.contains(section))
        }
        for (needle in requiredExcludes) {
            val occurrences = needle.toRegex().findAll(xml).count()
            assertTrue(
                "data_extraction_rules.xml needs $needle in both sections (found $occurrences)",
                occurrences >= 2,
            )
        }
    }

    @Test
    fun manifest_referencesBothBackupRules() {
        val manifest = readManifest()
        assertTrue(
            "manifest must reference pre-31 backup rules",
            manifest.contains("@xml/backup_rules"),
        )
        assertTrue(
            "manifest must reference 31+ data extraction rules",
            manifest.contains("@xml/data_extraction_rules"),
        )
    }

    companion object {
        private val requiredExcludes = listOf(
            "<exclude domain=\"database\"",
            "<exclude domain=\"sharedpref\"",
            "datastore/",
            "sessions/",
            "no_backup/",
            "mozilla/",
            "gecko/",
        )
    }
}
