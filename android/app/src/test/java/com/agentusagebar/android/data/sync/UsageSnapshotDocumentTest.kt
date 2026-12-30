package com.agentusagebar.android.data.sync

import com.agentusagebar.android.data.model.ProviderUsageState
import com.agentusagebar.android.data.model.UsageFillMode
import com.agentusagebar.android.data.model.UsageMetric
import com.agentusagebar.android.data.model.UsageMetricPreferences
import com.agentusagebar.android.data.model.UsageProvider
import com.agentusagebar.android.data.model.visibleProviders
import com.agentusagebar.android.ui.components.checkedAge
import com.agentusagebar.android.ui.components.compactWindowLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class UsageSnapshotDocumentTest {
    private val json = DeviceSyncCodec.json

    @Test
    fun v3MacFixtureMapsPlanCreditsUpdatedAtAndMetrics() {
        val document = json.decodeFromString<UsageSnapshotDocument>(MAC_V3_SAMPLE)
        val snapshot = document.toAppUsageSnapshot(
            desktopName = "Doug's MacBook",
            pairedDesktopCount = 1,
            lastSuccessfulPullEpochMs = 1_757_521_026_000L,
        )

        assertEquals(3, document.version)
        val openai = snapshot.providers.getValue(UsageProvider.OPENAI)
        assertTrue(openai.isConfigured)
        assertEquals("plus", snapshot.openAIPlanType)
        assertEquals(2, snapshot.openAICreditsAvailable)
        assertEquals("crd_1", snapshot.openAICreditItems.single().id)
        assertEquals(
            Instant.parse("2026-09-20T00:00:00Z").toEpochMilli(),
            snapshot.openAICreditItems.single().expiresAtEpochMs,
        )
        assertNull(openai.error)
        assertEquals(Instant.parse("2026-09-10T16:53:44Z").toEpochMilli(), openai.updatedAtEpochMs)
        assertEquals(Instant.parse("2026-09-10T16:53:46Z").toEpochMilli(), snapshot.generatedAtEpochMs)
        val primary = openai.metrics.single()
        assertEquals(UsageMetricPreferences.OPENAI_PRIMARY, primary.id)
        assertEquals("7-day window", primary.label)
        assertEquals(43.0, primary.percentUsed)
        assertFalse(snapshot.providers.getValue(UsageProvider.CLAUDE).isConfigured)
        assertFalse(snapshot.providers.getValue(UsageProvider.GROK).isConfigured)
        assertFalse(snapshot.providers.getValue(UsageProvider.ANTIGRAVITY).isConfigured)
        assertFalse(snapshot.providers.getValue(UsageProvider.ELEVENLABS).isConfigured)
    }

    @Test
    fun v2DocumentMapsMissingPlanCreditsAndErrorAsNull() {
        val document = json.decodeFromString<UsageSnapshotDocument>(V2_CLAUDE)
        val snapshot = document.toAppUsageSnapshot(
            desktopName = null,
            pairedDesktopCount = 1,
            lastSuccessfulPullEpochMs = 1L,
        )

        assertEquals(2, document.version)
        val claude = snapshot.providers.getValue(UsageProvider.CLAUDE)
        assertTrue(claude.isConfigured)
        assertNull(document.providers["claude"]?.plan)
        assertNull(document.providers["claude"]?.credits)
        assertNull(document.providers["claude"]?.error)
        assertNull(snapshot.claudeProfile)
        assertNull(claude.error)
        assertEquals(UsageMetricPreferences.CLAUDE_FIVE_HOUR, claude.metrics.single().id)
        assertEquals(28.0, claude.metrics.single().percentUsed)
        assertFalse(snapshot.providers.getValue(UsageProvider.OPENAI).isConfigured)
    }

    @Test
    fun unconfiguredProviderIsNotConfigured() {
        val document = json.decodeFromString<UsageSnapshotDocument>(
            """{"version":3,"generatedAt":"2026-09-10T16:53:46Z","providers":{}}""",
        )
        val snapshot = document.toAppUsageSnapshot(
            desktopName = null,
            pairedDesktopCount = 1,
            lastSuccessfulPullEpochMs = 1L,
        )

        UsageProvider.entries.forEach { provider ->
            assertFalse(snapshot.providers.getValue(provider).isConfigured)
        }
    }

    @Test
    fun v3MapsErrorAndClaudePlanAndIgnoresAnOlderMacsCursorEntry() {
        val document = json.decodeFromString<UsageSnapshotDocument>(V3_RICH)
        val snapshot = document.toAppUsageSnapshot(
            desktopName = "Studio",
            pairedDesktopCount = 2,
            lastSuccessfulPullEpochMs = 2L,
        )

        assertEquals(
            "On the Mac: OpenAI session expired — update it in Settings",
            snapshot.providers.getValue(UsageProvider.OPENAI).error,
        )
        assertEquals("Max 20x", snapshot.claudeProfile?.planLabel)
        assertEquals("active", snapshot.claudeProfile?.organization?.subscriptionStatus)
        assertEquals("Studio", snapshot.sourceDesktopName)
        assertEquals(2, snapshot.pairedDesktopCount)
        assertEquals(
            UsageMetricPreferences.CLAUDE_SEVEN_DAY,
            snapshot.providers.getValue(UsageProvider.CLAUDE).metrics[1].id,
        )
        assertEquals(
            5L * 60 * 60 * 1000,
            snapshot.providers.getValue(UsageProvider.CLAUDE).metrics[0].resetIntervalMs,
        )
        assertEquals(UsageProvider.entries.toSet(), snapshot.providers.keys)
        assertFalse(snapshot.providers.getValue(UsageProvider.GROK).isConfigured)
    }

    @Test
    fun grokBuildAndAntigravityMapTheirWindows() {
        val snapshot = t3Snapshot(T3_CODE)

        val grok = snapshot.providers.getValue(UsageProvider.GROK)
        assertEquals(Instant.parse("2026-12-29T22:49:39Z").toEpochMilli(), grok.updatedAtEpochMs)
        val weekly = grok.metrics.single()
        assertEquals(UsageMetricPreferences.GROK_WEEKLY, weekly.id)
        assertEquals(2.23, weekly.percentUsed)
        assertEquals(WEEKLY_RESET, weekly.resetsAtEpochMs)
        assertEquals(604_800_000L, weekly.resetIntervalMs)

        val antigravity = snapshot.providers.getValue(UsageProvider.ANTIGRAVITY)
        assertEquals(
            listOf(
                UsageMetricPreferences.ANTIGRAVITY_GEMINI_FIVE_HOUR,
                UsageMetricPreferences.ANTIGRAVITY_GEMINI_WEEKLY,
                UsageMetricPreferences.ANTIGRAVITY_CLAUDE_GPT_FIVE_HOUR,
                UsageMetricPreferences.ANTIGRAVITY_CLAUDE_GPT_WEEKLY,
            ),
            antigravity.metrics.map { it.id },
        )
        assertEquals(
            listOf("5h", "7d", "C+G 5h", "C+G 7d"),
            antigravity.metrics.map { UsageMetricPreferences.t3CodeShortLabel(it.id) },
        )
    }

    @Test
    fun unknownUsageIsAPlainStateWithoutTheMacPrefix() {
        val snapshot = t3Snapshot(
            """
            {"version":3,"generatedAt":"2026-12-29T22:55:00Z","providers":{
              "grok":{"updatedAt":"2026-12-29T22:55:00Z","metrics":[],
                "error":"Unknown: T3 Code reports no usage for Grok Build."}}}
            """,
        )
        val grok = snapshot.providers.getValue(UsageProvider.GROK)

        assertTrue(grok.isUnknown)
        assertEquals("Unknown: T3 Code reports no usage for Grok Build.", grok.error)
        assertNull(checkedAge(grok))
        assertFalse(snapshot.providers.getValue(UsageProvider.ANTIGRAVITY).isUnknown)
        // The Mac sent Grok Build but left Antigravity out, so only Antigravity is hidden.
        assertEquals(
            UsageProvider.entries - UsageProvider.ANTIGRAVITY,
            visibleProviders(snapshot.providers),
        )
    }

    @Test
    fun windowThatResetsAfterThePullStopsCountingAsCurrent() {
        val antigravity = t3Snapshot(T3_CODE).providers.getValue(UsageProvider.ANTIGRAVITY)
        assertEquals(2.0, antigravity.asOf(SESSION_RESET - 1).metrics[0].percentUsed)

        val drawn = antigravity.asOf(SESSION_RESET)

        val session = drawn.metrics[0]
        assertTrue(session.hasReset)
        assertNull(session.percentUsed)
        assertNull(session.resetsAtEpochMs)
        assertNull(session.pace(SESSION_RESET))
        assertEquals("This window has reset since T3 Code last checked. Open T3 Code to update it.", session.detail)
        // The weekly window is still running, and a missing resetsAt never counts as passed.
        assertEquals(antigravity.metrics.drop(1), drawn.metrics.drop(1))
    }

    @Test
    fun windowTheMacAlreadyClearedReadsAsReset() {
        val snapshot = t3Snapshot(
            """
            {"version":3,"generatedAt":"2026-12-31T00:00:00Z","providers":{
              "grok":{"updatedAt":"2026-12-29T22:49:39Z","metrics":[
                {"id":"weekly","label":"Weekly limit","resetsAt":"2026-12-30T18:45:45Z",
                 "resetInterval":604800}]}}}
            """,
        )
        val grok = snapshot.providers.getValue(UsageProvider.GROK).asOf(WEEKLY_RESET + 1)
        assertTrue(grok.metrics.single().hasReset)
        assertFalse(grok.isUnknown)
        // The same when this phone's clock runs behind the Mac's.
        val behind = snapshot.providers.getValue(UsageProvider.GROK).asOf(WEEKLY_RESET - 1_000)
        assertTrue(behind.metrics.single().hasReset)
    }

    @Test
    fun passedResetLeavesOtherProvidersAlone() {
        val claude = ProviderUsageState(
            provider = UsageProvider.CLAUDE,
            isConfigured = true,
            metrics = listOf(
                UsageMetric(
                    UsageMetricPreferences.CLAUDE_FIVE_HOUR,
                    "5-hour window",
                    percentUsed = 28.0,
                    resetsAtEpochMs = 1L,
                ),
            ),
            updatedAtEpochMs = 1L,
        )
        assertEquals(claude, claude.asOf(SESSION_RESET))
        assertNull(checkedAge(claude, SESSION_RESET))
    }

    @Test
    fun checkedAgeCountsFromT3CodesCheck() {
        val grok = t3Snapshot(T3_CODE).providers.getValue(UsageProvider.GROK)
        val checkedAt = grok.updatedAtEpochMs!!
        assertEquals("12m ago", checkedAge(grok, checkedAt + 12 * 60_000L))
        // The Mac's clock running ahead of the phone's is not a check in the future.
        assertEquals("moments ago", checkedAge(grok, checkedAt - 5 * 60_000L))
    }

    @Test
    fun veniceAmountsReadAsTextInBothFillModes() {
        val venice = venice(
            """{"id": "spend", "label": "Spent this month", "shortLabel": "Spent", "valueText": "$2.88"},
               {"id": "diem", "label": "DIEM", "shortLabel": "DIEM", "valueText": "12.5"}""",
        )
        assertEquals(
            listOf("venice.balance", "venice.spend", "venice.diem"),
            venice.metrics.map { it.id },
        )
        for (mode in UsageFillMode.entries) {
            assertEquals(
                listOf("$225.08", "$2.88", "12.5"),
                venice.metrics.map { it.displayValue(mode) },
            )
        }
        assertTrue(venice.metrics.all { it.isAmount && it.pace() == null })
    }

    @Test
    fun veniceSpendWithoutAnAdminKeyIsAStateAndMissingSpendIsADash() {
        val needsKey = venice(
            """{"id": "spend", "label": "Spent this month", "shortLabel": "Spent", "valueText": "Needs Admin key"}""",
        )
        assertEquals("Needs Admin key", needsKey.metrics[1].displayValue)
        assertFalse(needsKey.metrics[1].isAmount)
        assertNull(needsKey.error)

        val missing = venice(
            """{"id": "spend", "label": "Spent this month", "shortLabel": "Spent"}""",
        ).metrics[1]
        assertEquals("—", missing.displayValue)
        // Text only, so no view draws an empty bar for it.
        assertTrue(missing.isTextOnly)
    }

    @Test
    fun codexResetCreditsWithoutACountAreNotText() {
        val credits = t3Snapshot(
            """
            {"version":3,"generatedAt":"2026-12-30T01:00:00Z","providers":{
              "openai":{"updatedAt":"2026-12-30T01:00:00Z","metrics":[
                {"id":"reset_credits","label":"Reset credits","shortLabel":"R"}]}}}
            """,
        ).providers.getValue(UsageProvider.OPENAI).metrics.single()

        assertFalse(credits.isTextOnly)
        assertEquals("—", credits.displayValue)
    }

    @Test
    fun claudeExtraUsageStillLeadsWithItsPercentage() {
        val extra = t3Snapshot(
            """
            {"version":3,"generatedAt":"2026-12-30T01:00:00Z","providers":{
              "claude":{"updatedAt":"2026-12-30T01:00:00Z","metrics":[
                {"id":"extra_usage","label":"Extra usage (monthly credits)","shortLabel":"Ex",
                 "percentUsed":25,"valueText":"$5.00 / $20.00"}]}}}
            """,
        ).providers.getValue(UsageProvider.CLAUDE).metrics.single()

        assertEquals("25%", extra.displayValue(UsageFillMode.FILL))
        assertEquals("75%", extra.displayValue(UsageFillMode.DRAIN))
        assertEquals("$5.00 / $20.00", extra.detail)
        assertFalse(extra.isTextOnly)
    }

    private fun venice(otherMetrics: String): ProviderUsageState = t3Snapshot(
        """
        {"version": 3, "generatedAt": "2026-12-30T01:00:00Z", "providers": {
          "venice": {"updatedAt": "2026-12-30T01:00:00Z", "metrics": [
            {"id": "balance", "label": "Balance", "shortLabel": "Left", "valueText": "$225.08"},
            $otherMetrics]}}}
        """,
    ).providers.getValue(UsageProvider.VENICE)

    private fun t3Snapshot(raw: String) =
        json.decodeFromString<UsageSnapshotDocument>(raw.trimIndent()).toAppUsageSnapshot(
            desktopName = null,
            pairedDesktopCount = 1,
            lastSuccessfulPullEpochMs = 1L,
        )

    companion object {
        val SESSION_RESET = Instant.parse("2026-12-30T01:10:00Z").toEpochMilli()
        val WEEKLY_RESET = Instant.parse("2026-12-30T18:45:45Z").toEpochMilli()

        const val T3_CODE = """
        {
          "version": 3,
          "generatedAt": "2026-12-29T22:55:00Z",
          "providers": {
            "grok": {"updatedAt": "2026-12-29T22:49:39Z", "metrics": [
              {"id": "weekly", "label": "Weekly limit", "shortLabel": "7d", "percentUsed": 2.23, "resetsAt": "2026-12-30T18:45:45Z", "resetInterval": 604800}]},
            "antigravity": {"updatedAt": "2026-12-29T22:53:47Z", "metrics": [
              {"id": "gemini-5h", "label": "Gemini (5 hour)", "shortLabel": "5h", "percentUsed": 2.0, "resetsAt": "2026-12-30T01:10:00Z", "resetInterval": 18000},
              {"id": "gemini-weekly", "label": "Gemini (7 day)", "shortLabel": "7d", "percentUsed": 2.4, "resetsAt": "2027-01-04T10:00:00Z", "resetInterval": 604800},
              {"id": "3p-5h", "label": "Claude and GPT (5 hour)", "shortLabel": "C5h", "percentUsed": 0, "resetInterval": 18000},
              {"id": "3p-weekly", "label": "Claude and GPT (7 day)", "shortLabel": "C7d", "percentUsed": 0, "resetInterval": 604800}]}
          }
        }
        """

        // Compact sorted-keys JSON from macos DeviceSyncManagerTests.sampleSnapshotJSON.
        const val MAC_V3_SAMPLE =
            """{"generatedAt":"2026-09-10T16:53:46Z","providers":{"openai":{"credits":{"available":2,"items":[{"expiresAt":"2026-09-20T00:00:00Z","id":"crd_1"}]},"metrics":[{"id":"primary","label":"7-day window","percentUsed":43}],"plan":{"label":"plus"},"updatedAt":"2026-09-10T16:53:44Z"}},"version":3}"""

        const val V2_CLAUDE = """
        {
          "version": 2,
          "generatedAt": "2026-09-10T16:53:46Z",
          "providers": {
            "claude": {
              "updatedAt": "2026-09-10T16:53:44Z",
              "metrics": [
                {"id": "five_hour", "label": "5-hour window", "percentUsed": 28}
              ]
            }
          }
        }
        """

        const val V3_RICH = """
        {
          "version": 3,
          "generatedAt": "2026-09-10T16:53:46Z",
          "providers": {
            "claude": {
              "updatedAt": "2026-09-10T16:53:44Z",
              "plan": {"label": "Max 20x", "status": "active"},
              "metrics": [
                {"id": "five_hour", "label": "5-hour window", "percentUsed": 28, "resetInterval": 18000},
                {"id": "seven_day", "label": "7-day window", "percentUsed": 21, "resetInterval": 604800}
              ]
            },
            "openai": {
              "updatedAt": "2026-09-10T16:50:00Z",
              "error": "OpenAI session expired — update it in Settings",
              "plan": {"label": "plus"},
              "metrics": [{"id": "primary", "label": "7-day window", "percentUsed": 70}]
            },
            "cursor": {
              "updatedAt": "2026-09-10T16:53:44Z",
              "plan": {
                "label": "Pro",
                "priceText": "${'$'}20/mo",
                "renewsAt": "2026-09-26T16:24:39Z",
                "includedAmountCents": 2000,
                "usedAmountCents": 406
              },
              "metrics": [
                {"id": "grok_bot", "label": "Grok Bot", "shortLabel": "Grok", "percentUsed": 0.059292, "resetsAt": "2026-09-16T18:11:18Z", "resetInterval": 604800}
              ]
            }
          }
        }
        """
    }
}

class CompactWindowLabelTest {
    @Test
    fun compactWindowLabelDerivesHoursAndDays() {
        assertEquals("5h", compactWindowLabel(5L * 60L * 60L * 1000L))
        assertEquals("7d", compactWindowLabel(7L * 24L * 60L * 60L * 1000L))
        assertNull(compactWindowLabel(null))
        assertNull(compactWindowLabel(0L))
    }
}
