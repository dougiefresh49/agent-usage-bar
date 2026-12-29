package com.agentusagebar.android.widget

import android.content.Context
import com.agentusagebar.android.data.model.AppUsageSnapshot
import com.agentusagebar.android.data.model.ProviderUsageState
import com.agentusagebar.android.data.model.UsageMetric
import com.agentusagebar.android.data.model.UsageProvider
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Shared encode/decode for prefs and unit-test helpers. */
internal val widgetSnapshotJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/**
 * Widgets run in a separate process lifecycle from the UI. Persist the last
 * usage snapshot so Glance can render every provider even when the activity
 * process is not warm.
 */
object WidgetSnapshotStore {
    private const val PREFS = "agent_usage_bar_widget_snapshot"
    private const val KEY = "snapshot_json"

    fun save(context: Context, snapshot: AppUsageSnapshot) {
        val payload = widgetSnapshotPayload(snapshot)
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, widgetSnapshotJson.encodeToString(payload))
            .apply()
    }

    fun load(context: Context): LoadedWidgetSnapshot {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null)
            ?: return LoadedWidgetSnapshot()

        val payload = runCatching {
            widgetSnapshotJson.decodeFromString<WidgetSnapshotPayload>(raw)
        }.getOrNull()
            ?: return LoadedWidgetSnapshot()

        return loadedWidgetSnapshot(payload)
    }
}

/** In-memory shape Glance widgets read after [WidgetSnapshotStore.load]. */
data class LoadedWidgetSnapshot(
    val providers: Map<UsageProvider, ProviderUsageState> = UsageProvider.entries
        .associateWith { ProviderUsageState(it, false) },
    val claudePlanLabel: String? = null,
)

@Serializable
internal data class WidgetSnapshotPayload(
    val generatedAtEpochMs: Long = 0L,
    val providers: Map<String, WidgetProviderSnapshot> = emptyMap(),
    val claudePlanLabel: String? = null,
)

@Serializable
internal data class WidgetProviderSnapshot(
    val isConfigured: Boolean = false,
    val error: String? = null,
    val updatedAtEpochMs: Long? = null,
    val metrics: List<WidgetMetricSnapshot> = emptyList(),
)

@Serializable
internal data class WidgetMetricSnapshot(
    val id: String,
    val label: String,
    val percentUsed: Double? = null,
    val resetsAtEpochMs: Long? = null,
    val resetIntervalMs: Long? = null,
    val detail: String? = null,
    val countValue: Int? = null,
    val shortLabel: String? = null,
)

internal fun widgetSnapshotPayload(snapshot: AppUsageSnapshot): WidgetSnapshotPayload {
    return WidgetSnapshotPayload(
        generatedAtEpochMs = snapshot.generatedAtEpochMs,
        providers = UsageProvider.entries.associate { provider ->
            val state = snapshot.providers[provider] ?: ProviderUsageState(provider, false)
            provider.name to WidgetProviderSnapshot(
                isConfigured = state.isConfigured,
                error = state.error,
                updatedAtEpochMs = state.updatedAtEpochMs,
                metrics = state.metrics.map {
                    WidgetMetricSnapshot(
                        id = it.id,
                        label = it.label,
                        percentUsed = it.percentUsed,
                        resetsAtEpochMs = it.resetsAtEpochMs,
                        resetIntervalMs = it.resetIntervalMs,
                        detail = it.detail,
                        countValue = it.countValue,
                        shortLabel = it.shortLabel,
                    )
                },
            )
        },
        claudePlanLabel = snapshot.claudeProfile?.planLabel?.takeIf { it.isNotBlank() },
    )
}

internal fun loadedWidgetSnapshot(payload: WidgetSnapshotPayload): LoadedWidgetSnapshot {
    val providers = UsageProvider.entries.associateWith { provider ->
        val entry = payload.providers[provider.name]
        if (entry == null) {
            ProviderUsageState(provider, false)
        } else {
            ProviderUsageState(
                provider = provider,
                isConfigured = entry.isConfigured,
                error = entry.error,
                updatedAtEpochMs = entry.updatedAtEpochMs,
                metrics = entry.metrics.map {
                    UsageMetric(
                        id = it.id,
                        label = it.label,
                        percentUsed = it.percentUsed,
                        resetsAtEpochMs = it.resetsAtEpochMs,
                        resetIntervalMs = it.resetIntervalMs,
                        detail = it.detail,
                        countValue = it.countValue,
                        shortLabel = it.shortLabel,
                    )
                },
            )
        }
    }
    return LoadedWidgetSnapshot(
        providers = providers,
        claudePlanLabel = payload.claudePlanLabel,
    )
}

/** JSON round-trip for unit tests; same [widgetSnapshotJson] as prefs. */
internal fun encodeWidgetSnapshotPayload(payload: WidgetSnapshotPayload): String =
    widgetSnapshotJson.encodeToString(payload)

internal fun decodeWidgetSnapshotPayload(raw: String): WidgetSnapshotPayload =
    widgetSnapshotJson.decodeFromString(raw)

/** Claude tier line: "Max 20x · active". Null when both parts are absent. */
internal fun formatClaudePlanRow(
    planLabel: String?,
    subscriptionStatus: String?,
): String? {
    val parts = listOfNotNull(
        planLabel?.takeIf { it.isNotBlank() },
        subscriptionStatus?.takeIf { it.isNotBlank() },
    )
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}
