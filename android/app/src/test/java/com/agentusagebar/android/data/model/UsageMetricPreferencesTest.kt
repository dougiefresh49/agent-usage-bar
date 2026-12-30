package com.agentusagebar.android.data.model

import com.agentusagebar.android.data.credentials.SettingsStore
import com.agentusagebar.android.data.credentials.SettingsStore.Companion.applySync
import com.agentusagebar.android.data.sync.DeviceSyncAppearance
import com.agentusagebar.android.data.sync.DeviceSyncPayload
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsageMetricPreferencesTest {
    @Test
    fun providerUsagePageUrls() {
        assertEquals(
            "https://claude.ai/new#settings/usage",
            UsageProvider.CLAUDE.usagePageUrl,
        )
        assertEquals(
            "https://chatgpt.com/#settings/Usage",
            UsageProvider.OPENAI.usagePageUrl,
        )
        assertNull(UsageProvider.GROK.usagePageUrl)
        assertNull(UsageProvider.ANTIGRAVITY.usagePageUrl)
        assertEquals(
            "https://elevenlabs.io/app/subscription/",
            UsageProvider.ELEVENLABS.usagePageUrl,
        )
        assertEquals("https://venice.ai/settings/api", UsageProvider.VENICE.usagePageUrl)
    }

    @Test
    fun resolvesStoredPairInPreferenceOrder() {
        val metrics = listOf(
            UsageMetric(UsageMetricPreferences.ANTIGRAVITY_GEMINI_FIVE_HOUR, "Gemini (5 hour)"),
            UsageMetric(UsageMetricPreferences.ANTIGRAVITY_GEMINI_WEEKLY, "Gemini (7 day)"),
            UsageMetric(UsageMetricPreferences.ANTIGRAVITY_CLAUDE_GPT_WEEKLY, "Claude and GPT (7 day)"),
        )

        val resolved = UsageMetricPreferences.resolvedPair(
            provider = UsageProvider.ANTIGRAVITY,
            primaryID = UsageMetricPreferences.ANTIGRAVITY_CLAUDE_GPT_WEEKLY,
            secondaryID = UsageMetricPreferences.ANTIGRAVITY_GEMINI_FIVE_HOUR,
            available = metrics,
        )

        assertEquals(
            listOf(
                UsageMetricPreferences.ANTIGRAVITY_CLAUDE_GPT_WEEKLY,
                UsageMetricPreferences.ANTIGRAVITY_GEMINI_FIVE_HOUR,
            ),
            resolved.map { it.id },
        )
    }

    @Test
    fun fallsBackToProviderDefaultsForSyncedUnavailableMetrics() {
        val metrics = listOf(
            UsageMetric(UsageMetricPreferences.OPENAI_PRIMARY, "Primary Window"),
            UsageMetric(UsageMetricPreferences.OPENAI_SECONDARY, "Secondary Window"),
        )

        val resolved = UsageMetricPreferences.resolvedPair(
            provider = UsageProvider.OPENAI,
            primaryID = "openai.resetCredits",
            secondaryID = "openai.missing",
            available = metrics,
        )

        assertEquals(
            listOf(
                UsageMetricPreferences.OPENAI_PRIMARY,
                UsageMetricPreferences.OPENAI_SECONDARY,
            ),
            resolved.map { it.id },
        )
    }

    @Test
    fun ordersSelectedMetricsBeforeRemainingWidgetMetrics() {
        val metrics = listOf(
            UsageMetric(UsageMetricPreferences.CLAUDE_FIVE_HOUR, "5-Hour Window"),
            UsageMetric(UsageMetricPreferences.CLAUDE_SEVEN_DAY, "7-Day Window"),
            UsageMetric(UsageMetricPreferences.CLAUDE_SONNET, "Sonnet (7 day)"),
        )

        val ordered = UsageMetricPreferences.orderedMetrics(
            provider = UsageProvider.CLAUDE,
            primaryID = UsageMetricPreferences.CLAUDE_SONNET,
            secondaryID = UsageMetricPreferences.CLAUDE_FIVE_HOUR,
            available = metrics,
        )

        assertEquals(
            listOf(
                UsageMetricPreferences.CLAUDE_SONNET,
                UsageMetricPreferences.CLAUDE_FIVE_HOUR,
                UsageMetricPreferences.CLAUDE_SEVEN_DAY,
            ),
            ordered.map { it.id },
        )
    }

    @Test
    fun claudeLimitMetricIdsAreStableAcrossResetWindows() {
        val first = UsageMetricPreferences.claudeLimitMetricId(
            kind = "model",
            modelDisplayName = "Fable",
            group = "weekly",
        )
        val second = UsageMetricPreferences.claudeLimitMetricId(
            kind = "model",
            modelDisplayName = "Fable",
            group = "weekly",
        )
        assertEquals("claude.limit.model:Fable:weekly", first)
        assertEquals(first, second)
    }

    @Test
    fun resolvesLegacyClaudeLimitIdsThatEmbeddedResetsAt() {
        val liveId = UsageMetricPreferences.claudeLimitMetricId(
            kind = "model",
            modelDisplayName = "Fable",
            group = "weekly",
        )
        val legacyStored = "claude.limit.model:Fable:2026-07-31T12:00:00Z"
        val metrics = listOf(
            UsageMetric(UsageMetricPreferences.CLAUDE_FIVE_HOUR, "5-Hour Window", percentUsed = 13.0),
            UsageMetric(UsageMetricPreferences.CLAUDE_SEVEN_DAY, "7-Day Window", percentUsed = 40.0),
            UsageMetric(liveId, "Fable (7 day)", percentUsed = 65.0),
        )

        val resolved = UsageMetricPreferences.resolvedPair(
            provider = UsageProvider.CLAUDE,
            primaryID = UsageMetricPreferences.CLAUDE_FIVE_HOUR,
            secondaryID = legacyStored,
            available = metrics,
        )

        assertEquals(
            listOf(UsageMetricPreferences.CLAUDE_FIVE_HOUR, liveId),
            resolved.map { it.id },
        )
    }

    @Test
    fun providersKeepTheirDisplayOrder() {
        assertEquals(
            listOf("CLAUDE", "OPENAI", "GROK", "ANTIGRAVITY", "ELEVENLABS", "VENICE"),
            UsageProvider.entries.map { it.name },
        )
    }

    @Test
    fun grokBuildResolvesToItsOneMetricWithoutASecondary() {
        val (primaryID, secondaryID) = UsageMetricPreferences.defaults(UsageProvider.GROK)
        val options = UsageMetricPreferences.options(UsageProvider.GROK, available = emptyList())

        val resolved = UsageMetricPreferences.resolvedPair(
            provider = UsageProvider.GROK,
            primaryID = primaryID,
            secondaryID = secondaryID,
            available = options,
        )

        assertEquals(listOf(UsageMetricPreferences.GROK_WEEKLY), resolved.map { it.id })
    }

    @Test
    fun savedCursorPreferenceFallsBackToClaudeAndItsDefaults() {
        val settings = SettingsStore.appSettings(
            mutablePreferencesOf(
                stringPreferencesKey("widget_provider") to "CURSOR",
                stringPreferencesKey("primary_metric") to "cursor.models",
                stringPreferencesKey("secondary_metric") to "cursor.api",
            ),
        )

        assertEquals(UsageProvider.CLAUDE, settings.widgetProvider)
        assertEquals(UsageMetricPreferences.CLAUDE_FIVE_HOUR, settings.primaryMetric)
        assertEquals(UsageMetricPreferences.CLAUDE_SEVEN_DAY, settings.secondaryMetric)
        assertEquals(
            UsageMetricPreferences.CLAUDE_FIVE_HOUR,
            settings.claudeWidgetOrbitCenterMetric,
        )
    }

    @Test
    fun syncedCursorPreferenceKeepsThePhonesOwnChoice() {
        val prefs = mutablePreferencesOf(
            stringPreferencesKey("widget_provider") to "OPENAI",
            stringPreferencesKey("primary_metric") to UsageMetricPreferences.OPENAI_SECONDARY,
            stringPreferencesKey("secondary_metric") to UsageMetricPreferences.OPENAI_PRIMARY,
        )
        prefs.applySync(appearanceSync("cursor", "cursor.total", "cursor.models"))
        val settings = SettingsStore.appSettings(prefs)

        assertEquals(UsageProvider.OPENAI, settings.widgetProvider)
        assertEquals(UsageMetricPreferences.OPENAI_SECONDARY, settings.primaryMetric)
        assertEquals(UsageMetricPreferences.OPENAI_PRIMARY, settings.secondaryMetric)
    }

    @Test
    fun syncedGrokBuildAndAntigravityPreferencesApply() {
        val prefs = mutablePreferencesOf(
            stringPreferencesKey("secondary_metric") to UsageMetricPreferences.CLAUDE_SEVEN_DAY,
        )
        prefs.applySync(appearanceSync("grok", UsageMetricPreferences.GROK_WEEKLY, ""))
        val grok = SettingsStore.appSettings(prefs)
        assertEquals(UsageProvider.GROK, grok.widgetProvider)
        assertEquals(UsageMetricPreferences.GROK_WEEKLY, grok.primaryMetric)
        assertEquals("", grok.secondaryMetric)

        prefs.applySync(
            appearanceSync(
                "antigravity",
                UsageMetricPreferences.ANTIGRAVITY_CLAUDE_GPT_FIVE_HOUR,
                UsageMetricPreferences.ANTIGRAVITY_CLAUDE_GPT_WEEKLY,
            ),
        )
        val antigravity = SettingsStore.appSettings(prefs)
        assertEquals(UsageProvider.ANTIGRAVITY, antigravity.widgetProvider)
        assertEquals(
            UsageMetricPreferences.ANTIGRAVITY_CLAUDE_GPT_FIVE_HOUR,
            antigravity.primaryMetric,
        )
    }

    @Test
    fun syncedVenicePreferenceAppliesAndDefaultsToBalanceThenSpend() {
        val prefs = mutablePreferencesOf()
        prefs.applySync(appearanceSync("venice", "", ""))
        val settings = SettingsStore.appSettings(prefs)

        assertEquals(UsageProvider.VENICE, settings.widgetProvider)
        assertEquals("venice.balance", settings.primaryMetric)
        assertEquals("venice.spend", settings.secondaryMetric)
    }

    private fun appearanceSync(provider: String, primary: String, secondary: String) =
        DeviceSyncPayload(
            version = 2,
            issuedAtEpochSeconds = 100,
            expiresAtEpochSeconds = 300,
            appearance = DeviceSyncAppearance(
                preferredProvider = provider,
                menuBarStyle = "bars",
                primaryMetric = primary,
                secondaryMetric = secondary,
                detailStyle = "orbit",
                textSize = "comfortable",
            ),
        )
}
