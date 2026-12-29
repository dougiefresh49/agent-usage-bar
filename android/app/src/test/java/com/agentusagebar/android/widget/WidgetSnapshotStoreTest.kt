package com.agentusagebar.android.widget

import com.agentusagebar.android.data.model.AppUsageSnapshot
import com.agentusagebar.android.data.model.ClaudeProfileAccount
import com.agentusagebar.android.data.model.ClaudeProfileOrganization
import com.agentusagebar.android.data.model.ClaudeProfileResponse
import com.agentusagebar.android.data.model.ProviderUsageState
import com.agentusagebar.android.data.model.UsageFillMode
import com.agentusagebar.android.data.model.UsageMetric
import com.agentusagebar.android.data.model.UsageMetricPreferences
import com.agentusagebar.android.data.model.UsageProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetSnapshotStoreTest {
    @Test
    fun snapshotRoundTripKeepsPlanLabelAndT3CodeMetrics() {
        val snapshot = AppUsageSnapshot(
            generatedAtEpochMs = 1_700_000_000_000L,
            providers = mapOf(UsageProvider.GROK to grokState(resetsAtEpochMs = RESETS_AT)),
            claudeProfile = ClaudeProfileResponse(
                account = ClaudeProfileAccount(hasClaudeMax = true, hasClaudePro = true),
                organization = ClaudeProfileOrganization(
                    rateLimitTier = "default_claude_max_20x",
                    subscriptionStatus = "active",
                ),
            ),
        )

        val loaded = roundTrip(snapshot)

        assertEquals("Max 20x", loaded.claudePlanLabel)
        assertEquals(
            grokState(resetsAtEpochMs = RESETS_AT),
            loaded.providers[UsageProvider.GROK],
        )
    }

    @Test
    fun snapshotRoundTripLeavesPlanLabelNullWhenAbsent() {
        assertNull(roundTrip(AppUsageSnapshot(generatedAtEpochMs = 1L)).claudePlanLabel)
    }

    @Test
    fun storedWindowLosesItsUsageOnceItsResetPasses() {
        val loaded = roundTrip(
            AppUsageSnapshot(
                providers = mapOf(UsageProvider.GROK to grokState(resetsAtEpochMs = RESETS_AT)),
            ),
        )
        val stored = loaded.providers.getValue(UsageProvider.GROK)

        val before = stored.asOf(RESETS_AT - 1)
        assertEquals("2%", valueFor(before))

        val after = stored.asOf(RESETS_AT)
        assertEquals("Reset", valueFor(after))
        assertNull(overviewMetricPair(after, UsageProvider.CLAUDE, "", "").single().percentUsed)
    }

    @Test
    fun unknownProviderReadsUnknownAfterRoundTrip() {
        val loaded = roundTrip(
            AppUsageSnapshot(
                providers = mapOf(
                    UsageProvider.GROK to ProviderUsageState(
                        provider = UsageProvider.GROK,
                        isConfigured = true,
                        error = "Unknown: Grok Build usage comes from T3 Code, a separate app, and T3 Code hasn't saved any on your Mac.",
                    ),
                ),
            ),
        )
        assertEquals("Unknown", valueFor(loaded.providers.getValue(UsageProvider.GROK)))
        assertEquals("Connect", valueFor(loaded.providers.getValue(UsageProvider.ANTIGRAVITY)))
    }

    @Test
    fun resetWindowGivesWayToTheOneStillCurrentAndNamesIt() {
        val state = ProviderUsageState(
            provider = UsageProvider.ANTIGRAVITY,
            isConfigured = true,
            metrics = listOf(
                UsageMetric(
                    UsageMetricPreferences.ANTIGRAVITY_GEMINI_FIVE_HOUR,
                    "Gemini (5 hour)",
                    percentUsed = 90.0,
                    resetsAtEpochMs = RESETS_AT,
                ),
                UsageMetric(
                    UsageMetricPreferences.ANTIGRAVITY_GEMINI_WEEKLY,
                    "Gemini (7 day)",
                    percentUsed = 12.0,
                    resetsAtEpochMs = RESETS_AT + 1_000_000L,
                ),
            ),
        )
        assertEquals("90% · 12%", valueFor(state.asOf(RESETS_AT - 1)))
        assertEquals("7d 12%", valueFor(state.asOf(RESETS_AT)))
        assertEquals("Reset", valueFor(state.asOf(RESETS_AT + 1_000_000L)))
    }

    @Test
    fun claudePlanRowJoinsLabelAndStatus() {
        assertEquals("Max 20x · active", formatClaudePlanRow("Max 20x", "active"))
        assertEquals("Max 20x", formatClaudePlanRow("Max 20x", null))
        assertNull(formatClaudePlanRow(null, null))
    }

    @Test
    fun snapshotSavedBeforeCursorWasRemovedStillDecodes() {
        val legacy = """
            {"generatedAtEpochMs":1,"cursorRenewsAtEpochMs":2,"cursorPlanName":"Pro",
             "claudePlanLabel":"Max 20x","providers":{
              "CURSOR":{"isConfigured":true,"metrics":[{"id":"cursor.models","label":"Models"}]},
              "CLAUDE":{"isConfigured":true,"metrics":[]}}}
        """.trimIndent()
        val loaded = loadedWidgetSnapshot(decodeWidgetSnapshotPayload(legacy))
        assertEquals("Max 20x", loaded.claudePlanLabel)
        assertEquals(UsageProvider.entries.toSet(), loaded.providers.keys)
        assertEquals(true, loaded.providers[UsageProvider.CLAUDE]?.isConfigured)
        assertEquals(false, loaded.providers[UsageProvider.GROK]?.isConfigured)
    }

    @Test
    fun veniceTextSurvivesTheWidgetStore() {
        val venice = ProviderUsageState(
            provider = UsageProvider.VENICE,
            isConfigured = true,
            metrics = listOf(
                UsageMetric("venice.balance", "Balance", detail = "$225.08", shortLabel = "Left"),
                UsageMetric("venice.spend", "Spent this month", shortLabel = "Spent"),
            ),
        )
        val loaded = roundTrip(AppUsageSnapshot(providers = mapOf(UsageProvider.VENICE to venice)))
            .providers.getValue(UsageProvider.VENICE)

        assertEquals("$225.08", loaded.metrics[0].displayValue)
        assertEquals("Spent —", secondaryTextLine(loaded.metrics[1]))
        assertEquals(
            "Spent: needs Admin key",
            secondaryTextLine(loaded.metrics[1].copy(detail = "Needs Admin key")),
        )
    }

    private fun roundTrip(snapshot: AppUsageSnapshot): LoadedWidgetSnapshot =
        loadedWidgetSnapshot(
            decodeWidgetSnapshotPayload(
                encodeWidgetSnapshotPayload(widgetSnapshotPayload(snapshot)),
            ),
        )

    private fun valueFor(state: ProviderUsageState): String {
        val pair = overviewMetricPair(state, UsageProvider.CLAUDE, "", "")
        return overviewValue(
            state = state,
            pair = pair,
            primary = pair.getOrNull(0),
            secondary = pair.getOrNull(1),
            fillMode = UsageFillMode.FILL,
        )
    }

    private fun grokState(resetsAtEpochMs: Long?) = ProviderUsageState(
        provider = UsageProvider.GROK,
        isConfigured = true,
        metrics = listOf(
            UsageMetric(
                id = UsageMetricPreferences.GROK_WEEKLY,
                label = "Weekly limit",
                percentUsed = 2.23,
                resetsAtEpochMs = resetsAtEpochMs,
                resetIntervalMs = 604_800_000L,
            ),
        ),
        updatedAtEpochMs = 1_700_000_000_100L,
    )

    private companion object {
        const val RESETS_AT = 1_790_439_879_000L
    }
}
