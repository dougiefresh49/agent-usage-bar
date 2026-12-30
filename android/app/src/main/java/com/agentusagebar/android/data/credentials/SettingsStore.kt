package com.agentusagebar.android.data.credentials

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.agentusagebar.android.data.model.DetailVisualizationStyle
import com.agentusagebar.android.data.model.UsageFillMode
import com.agentusagebar.android.data.model.UsageMetricPreferences
import com.agentusagebar.android.data.model.UsageProvider
import com.agentusagebar.android.data.model.UsageTextSize
import com.agentusagebar.android.data.sync.DeviceSyncPayload
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "agent_usage_bar_settings",
)

data class AppSettings(
    val pollingMinutes: Int = 30,
    val setupComplete: Boolean = false,
    val widgetProvider: UsageProvider = UsageProvider.CLAUDE,
    val primaryMetric: String = UsageMetricPreferences.CLAUDE_FIVE_HOUR,
    val secondaryMetric: String = UsageMetricPreferences.CLAUDE_SEVEN_DAY,
    val claudeWidgetOrbitCenterMetric: String = UsageMetricPreferences.CLAUDE_FIVE_HOUR,
    val claudeWidgetDisplayMetric: String = UsageMetricPreferences.CLAUDE_FIVE_HOUR,
    val detailStyle: DetailVisualizationStyle = DetailVisualizationStyle.BARS,
    val fillMode: UsageFillMode = UsageFillMode.DRAIN,
    val textSize: UsageTextSize = UsageTextSize.COMFORTABLE,
    val claudeSessionThreshold: Int = 80,
    val claudeSevenDayThreshold: Int = 0,
    val claudeFableThreshold: Int = 0,
    val openAIWeeklyThreshold: Int = 0,
    val openAIResetCreditsThreshold: Int = 0,
    val grokWeeklyThreshold: Int = 0,
    val antigravityGeminiSessionThreshold: Int = 0,
    val antigravityGeminiWeeklyThreshold: Int = 0,
    val antigravityClaudeGPTSessionThreshold: Int = 0,
    val antigravityClaudeGPTWeeklyThreshold: Int = 0,
)

class SettingsStore(private val context: Context) {
    val settings: Flow<AppSettings> = context.settingsDataStore.data.map(::appSettings)

    suspend fun wipeLegacyCredentialsOnce() {
        val already = context.settingsDataStore.data.map { prefs ->
            prefs[KEY_LEGACY_CREDENTIALS_WIPED] == true
        }.first()
        if (already) return
        CredentialsStore(context).wipeLegacyProviderCredentials()
        context.settingsDataStore.edit { it[KEY_LEGACY_CREDENTIALS_WIPED] = true }
    }

    suspend fun setPollingMinutes(minutes: Int) {
        context.settingsDataStore.edit { it[KEY_POLLING] = minutes }
    }

    suspend fun setSetupComplete(complete: Boolean) {
        context.settingsDataStore.edit { it[KEY_SETUP] = complete }
    }

    suspend fun setWidgetProvider(provider: UsageProvider) {
        val defaults = UsageMetricPreferences.defaults(provider)
        context.settingsDataStore.edit {
            it[KEY_WIDGET_PROVIDER] = provider.name
            it[KEY_PRIMARY_METRIC] = defaults.first
            it[KEY_SECONDARY_METRIC] = defaults.second
        }
    }

    suspend fun setPrimaryMetric(metricID: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_PRIMARY_METRIC] = metricID
            if (prefs[KEY_SECONDARY_METRIC] == metricID) {
                val provider = prefs[KEY_WIDGET_PROVIDER]
                    ?.let { enumValueOrNull<UsageProvider>(it) }
                    ?: UsageProvider.CLAUDE
                prefs[KEY_SECONDARY_METRIC] = UsageMetricPreferences.defaults(provider)
                    .let { defaults ->
                        if (defaults.second != metricID) defaults.second else defaults.first
                    }
            }
        }
    }

    suspend fun setSecondaryMetric(metricID: String) {
        context.settingsDataStore.edit { it[KEY_SECONDARY_METRIC] = metricID }
    }

    suspend fun setClaudeWidgetOrbitCenterMetric(metricID: String) {
        context.settingsDataStore.edit { it[KEY_CLAUDE_WIDGET_ORBIT_CENTER] = metricID }
    }

    suspend fun setClaudeWidgetDisplayMetric(metricID: String) {
        context.settingsDataStore.edit { it[KEY_CLAUDE_WIDGET_DISPLAY] = metricID }
    }

    suspend fun setDetailStyle(style: DetailVisualizationStyle) {
        context.settingsDataStore.edit { it[KEY_DETAIL_STYLE] = style.name }
    }

    suspend fun setFillMode(mode: UsageFillMode) {
        context.settingsDataStore.edit { it[KEY_FILL_MODE] = mode.name }
    }

    suspend fun setTextSize(size: UsageTextSize) {
        context.settingsDataStore.edit { it[KEY_TEXT_SIZE] = size.name }
    }

    suspend fun setClaudeSessionThreshold(value: Int) {
        context.settingsDataStore.edit { it[KEY_CLAUDE_SESSION] = value }
    }

    suspend fun setClaudeSevenDayThreshold(value: Int) {
        context.settingsDataStore.edit { it[KEY_CLAUDE_SEVEN_DAY] = value }
    }

    suspend fun setClaudeFableThreshold(value: Int) {
        context.settingsDataStore.edit { it[KEY_CLAUDE_FABLE] = value }
    }

    suspend fun setOpenAIWeeklyThreshold(value: Int) {
        context.settingsDataStore.edit { it[KEY_OPENAI_WEEKLY] = value }
    }

    suspend fun setOpenAIResetCreditsThreshold(value: Int) {
        context.settingsDataStore.edit { it[KEY_OPENAI_RESET_CREDITS] = value }
    }

    suspend fun setGrokWeeklyThreshold(value: Int) {
        context.settingsDataStore.edit { it[KEY_GROK_WEEKLY] = value }
    }

    suspend fun setAntigravityGeminiSessionThreshold(value: Int) {
        context.settingsDataStore.edit { it[KEY_ANTIGRAVITY_GEMINI_SESSION] = value }
    }

    suspend fun setAntigravityGeminiWeeklyThreshold(value: Int) {
        context.settingsDataStore.edit { it[KEY_ANTIGRAVITY_GEMINI_WEEKLY] = value }
    }

    suspend fun setAntigravityClaudeGPTSessionThreshold(value: Int) {
        context.settingsDataStore.edit { it[KEY_ANTIGRAVITY_CLAUDE_GPT_SESSION] = value }
    }

    suspend fun setAntigravityClaudeGPTWeeklyThreshold(value: Int) {
        context.settingsDataStore.edit { it[KEY_ANTIGRAVITY_CLAUDE_GPT_WEEKLY] = value }
    }

    suspend fun applyDeviceSync(payload: DeviceSyncPayload) {
        context.settingsDataStore.edit { it.applySync(payload) }
    }

    companion object {
        val POLLING_OPTIONS = listOf(5, 15, 30, 60)
        private val KEY_POLLING = intPreferencesKey("polling_minutes")
        private val KEY_SETUP = booleanPreferencesKey("setup_complete")
        private val KEY_WIDGET_PROVIDER = stringPreferencesKey("widget_provider")
        private val KEY_PRIMARY_METRIC = stringPreferencesKey("primary_metric")
        private val KEY_SECONDARY_METRIC = stringPreferencesKey("secondary_metric")
        private val KEY_CLAUDE_WIDGET_ORBIT_CENTER =
            stringPreferencesKey("claude_widget_orbit_center_metric")
        private val KEY_CLAUDE_WIDGET_DISPLAY =
            stringPreferencesKey("claude_widget_display_metric")
        private val KEY_DETAIL_STYLE = stringPreferencesKey("detail_style")
        private val KEY_FILL_MODE = stringPreferencesKey("usage_fill_mode")
        private val KEY_TEXT_SIZE = stringPreferencesKey("text_size")
        private val KEY_CLAUDE_SESSION = intPreferencesKey("threshold_claude_session")
        private val KEY_CLAUDE_SEVEN_DAY = intPreferencesKey("threshold_claude_seven_day")
        private val KEY_CLAUDE_FABLE = intPreferencesKey("threshold_claude_fable")
        private val KEY_OPENAI_WEEKLY = intPreferencesKey("threshold_openai_weekly")
        private val KEY_OPENAI_RESET_CREDITS = intPreferencesKey("threshold_openai_reset_credits")
        private val KEY_GROK_WEEKLY =
            intPreferencesKey("threshold_grok_weekly")
        private val KEY_ANTIGRAVITY_GEMINI_SESSION =
            intPreferencesKey("threshold_antigravity_gemini_session")
        private val KEY_ANTIGRAVITY_GEMINI_WEEKLY =
            intPreferencesKey("threshold_antigravity_gemini_weekly")
        private val KEY_ANTIGRAVITY_CLAUDE_GPT_SESSION =
            intPreferencesKey("threshold_antigravity_claude_gpt_session")
        private val KEY_ANTIGRAVITY_CLAUDE_GPT_WEEKLY =
            intPreferencesKey("threshold_antigravity_claude_gpt_weekly")
        private val KEY_LEGACY_5H = intPreferencesKey("threshold_5h")
        private val KEY_LEGACY_7D = intPreferencesKey("threshold_7d")
        private val KEY_LEGACY_CREDENTIALS_WIPED =
            booleanPreferencesKey("legacy_credentials_wiped_v3")

        internal fun appSettings(prefs: Preferences): AppSettings {
            val widgetProvider = prefs[KEY_WIDGET_PROVIDER]
                ?.let { enumValueOrNull<UsageProvider>(it) }
                ?: UsageProvider.CLAUDE
            val metricDefaults = UsageMetricPreferences.defaults(widgetProvider)
            // A metric saved for a removed provider (Cursor) falls back with the provider.
            val primaryMetric = prefs[KEY_PRIMARY_METRIC]
                ?.takeIf { UsageMetricPreferences.belongsTo(widgetProvider, it) }
                ?: metricDefaults.first
            return AppSettings(
                pollingMinutes = prefs[KEY_POLLING]?.takeIf { it in POLLING_OPTIONS } ?: 30,
                setupComplete = prefs[KEY_SETUP] ?: false,
                widgetProvider = widgetProvider,
                primaryMetric = primaryMetric,
                secondaryMetric = prefs[KEY_SECONDARY_METRIC]
                    ?.takeIf { UsageMetricPreferences.belongsTo(widgetProvider, it) }
                    ?: metricDefaults.second,
                claudeWidgetOrbitCenterMetric = prefs[KEY_CLAUDE_WIDGET_ORBIT_CENTER]
                    ?: primaryMetric,
                claudeWidgetDisplayMetric = prefs[KEY_CLAUDE_WIDGET_DISPLAY]
                    ?: primaryMetric,
                detailStyle = prefs[KEY_DETAIL_STYLE]
                    ?.let { enumValueOrNull<DetailVisualizationStyle>(it) }
                    ?: DetailVisualizationStyle.BARS,
                fillMode = prefs[KEY_FILL_MODE]
                    ?.let { enumValueOrNull<UsageFillMode>(it) }
                    ?: UsageFillMode.DRAIN,
                textSize = prefs[KEY_TEXT_SIZE]
                    ?.let { enumValueOrNull<UsageTextSize>(it) }
                    ?: UsageTextSize.COMFORTABLE,
                claudeSessionThreshold = prefs[KEY_CLAUDE_SESSION] ?: prefs[KEY_LEGACY_5H] ?: 80,
                claudeSevenDayThreshold = prefs[KEY_CLAUDE_SEVEN_DAY] ?: prefs[KEY_LEGACY_7D] ?: 0,
                claudeFableThreshold = prefs[KEY_CLAUDE_FABLE] ?: 0,
                openAIWeeklyThreshold = prefs[KEY_OPENAI_WEEKLY] ?: 0,
                openAIResetCreditsThreshold = prefs[KEY_OPENAI_RESET_CREDITS] ?: 0,
                grokWeeklyThreshold = prefs[KEY_GROK_WEEKLY] ?: 0,
                antigravityGeminiSessionThreshold = prefs[KEY_ANTIGRAVITY_GEMINI_SESSION] ?: 0,
                antigravityGeminiWeeklyThreshold = prefs[KEY_ANTIGRAVITY_GEMINI_WEEKLY] ?: 0,
                antigravityClaudeGPTSessionThreshold = prefs[KEY_ANTIGRAVITY_CLAUDE_GPT_SESSION] ?: 0,
                antigravityClaudeGPTWeeklyThreshold = prefs[KEY_ANTIGRAVITY_CLAUDE_GPT_WEEKLY] ?: 0,
            )
        }

        internal fun MutablePreferences.applySync(payload: DeviceSyncPayload) {
            val prefs = this
            payload.general?.let { general ->
                if (general.pollingMinutes in POLLING_OPTIONS) {
                    prefs[KEY_POLLING] = general.pollingMinutes
                }
            }
            payload.appearance?.let { appearance ->
                // An older Mac can still send "cursor". Keep this phone's provider and stats then.
                providerFromMacValue(appearance.preferredProvider)?.let { provider ->
                    prefs[KEY_WIDGET_PROVIDER] = provider.name
                    appearance.primaryMetric.takeIf(String::isNotBlank)?.let {
                        prefs[KEY_PRIMARY_METRIC] = it
                    }
                    appearance.secondaryMetric
                        .takeIf { it.isNotBlank() && it != appearance.primaryMetric }
                        ?.let { prefs[KEY_SECONDARY_METRIC] = it }
                }
                enumValueOrNull<DetailVisualizationStyle>(appearance.detailStyle)?.let {
                    prefs[KEY_DETAIL_STYLE] = it.name
                }
                appearance.fillMode?.let { raw ->
                    enumValueOrNull<UsageFillMode>(raw)?.let {
                        prefs[KEY_FILL_MODE] = it.name
                    }
                }
                enumValueOrNull<UsageTextSize>(appearance.textSize)?.let {
                    prefs[KEY_TEXT_SIZE] = it.name
                }
            }
            payload.notifications?.let { notifications ->
                prefs[KEY_CLAUDE_SESSION] = notifications.claudeSession.coerceIn(0, 100)
                prefs[KEY_CLAUDE_SEVEN_DAY] = notifications.claudeSevenDay.coerceIn(0, 100)
                prefs[KEY_CLAUDE_FABLE] = notifications.claudeFable.coerceIn(0, 100)
                prefs[KEY_OPENAI_WEEKLY] = notifications.openAIWeekly.coerceIn(0, 100)
                prefs[KEY_OPENAI_RESET_CREDITS] =
                    notifications.openAIResetCredits.coerceIn(0, 10)
                notifications.grokWeekly?.let { prefs[KEY_GROK_WEEKLY] = it.coerceIn(0, 100) }
                notifications.antigravityGeminiSession?.let { prefs[KEY_ANTIGRAVITY_GEMINI_SESSION] = it.coerceIn(0, 100) }
                notifications.antigravityGeminiWeekly?.let { prefs[KEY_ANTIGRAVITY_GEMINI_WEEKLY] = it.coerceIn(0, 100) }
                notifications.antigravityClaudeGPTSession?.let { prefs[KEY_ANTIGRAVITY_CLAUDE_GPT_SESSION] = it.coerceIn(0, 100) }
                notifications.antigravityClaudeGPTWeekly?.let { prefs[KEY_ANTIGRAVITY_CLAUDE_GPT_WEEKLY] = it.coerceIn(0, 100) }
            }
            prefs[KEY_SETUP] = true
        }

        private inline fun <reified T : Enum<T>> enumValueOrNull(rawValue: String): T? =
            enumValues<T>().firstOrNull { it.name.equals(rawValue, ignoreCase = true) }

        private fun providerFromMacValue(rawValue: String): UsageProvider? = when (rawValue) {
            "claude" -> UsageProvider.CLAUDE
            "openAI" -> UsageProvider.OPENAI
            "grok" -> UsageProvider.GROK
            "antigravity" -> UsageProvider.ANTIGRAVITY
            "elevenLabs" -> UsageProvider.ELEVENLABS
            "venice" -> UsageProvider.VENICE
            else -> null
        }
    }
}
