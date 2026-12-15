package com.example.flowlynx

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.flowlynx.browser.recovery.RecoveryDestinationPolicy
import com.flowlynx.browser.recovery.RecoveryJson
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecoveryDestinationPolicyDeviceTest {
    @Test fun sharedEligibilityCorpusOnAndroid() {
        val text = requireNotNull(javaClass.classLoader!!.getResourceAsStream("recovery-destination-fixtures.json")).bufferedReader().use { it.readText() }
        val corpus = requireNotNull(RecoveryJson.parseObject(text))
        (corpus["fixtures"] as List<*>).forEachIndexed { index, raw ->
            val row = raw as Map<*, *>
            assertEquals("Eligibility fixture $index", row["expected"], RecoveryDestinationPolicy.eligibleSearch(row["input"] as String))
        }
        for (raw in corpus["coldMatches"] as List<*>) {
            val row = raw as Map<*, *>
            assertEquals(row["matches"], RecoveryDestinationPolicy.matchesCheckpoint(row["current"] as String, row["checkpoint"] as String))
        }
        for (raw in corpus["invalidations"] as List<*>) {
            val row = raw as Map<*, *>
            assertEquals(row["invalidate"], RecoveryDestinationPolicy.requiresAuthorityInvalidation(row["previous"] as String, row["current"] as String))
        }
    }
}
