package com.agentusagebar.android.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

@Serializable
data class ClaudeProfileResponse(
    val account: ClaudeProfileAccount? = null,
    val organization: ClaudeProfileOrganization? = null,
) {
    /**
     * Maps organization.rate_limit_tier to a short plan label.
     * Shared contract with macOS (#48) and tracking #58.
     */
    val planLabel: String
        get() {
            when (organization?.rateLimitTier) {
                "default_claude_max_20x" -> return "Max 20x"
                "default_claude_max_5x" -> return "Max 5x"
                "claude_pro" -> return "Pro"
            }
            if (account?.hasClaudePro == true && account.hasClaudeMax != true) {
                return "Pro"
            }
            val type = organization?.organizationType
            if (!type.isNullOrBlank()) {
                return type.split('_')
                    .filter { it.isNotBlank() }
                    .joinToString(" ") { part ->
                        part.replaceFirstChar { ch ->
                            if (ch.isLowerCase()) ch.titlecase() else ch.toString()
                        }
                    }
            }
            return when {
                account?.hasClaudeMax == true -> "Max"
                account?.hasClaudePro == true -> "Pro"
                else -> "Claude"
            }
        }
}

@Serializable
data class ClaudeProfileAccount(
    @SerialName("has_claude_max") val hasClaudeMax: Boolean? = null,
    @SerialName("has_claude_pro") val hasClaudePro: Boolean? = null,
)

@Serializable
data class ClaudeProfileOrganization(
    @SerialName("organization_type") val organizationType: String? = null,
    @SerialName("billing_type") val billingType: String? = null,
    /** Live JSON key is singular rate_limit_tier (verified 2026-09-09). */
    @SerialName("rate_limit_tier") val rateLimitTier: String? = null,
    @SerialName("subscription_status") val subscriptionStatus: String? = null,
    @SerialName("subscription_created_at") val subscriptionCreatedAt: String? = null,
    @SerialName("has_extra_usage_enabled") val hasExtraUsageEnabled: Boolean? = null,
)

enum class UsageProvider(
    val displayName: String,
    val shortName: String,
    /** Null when the provider has no verified public usage page. */
    val usagePageUrl: String?,
    /** The Mac reads this provider from T3 Code's saved usage, so its numbers can be old. */
    val readsFromT3Code: Boolean = false,
) {
    CLAUDE("Claude", "Claude", "https://claude.ai/new#settings/usage"),
    OPENAI("OpenAI / Codex", "Codex", "https://chatgpt.com/#settings/Usage"),
    GROK("Grok Build", "Grok Build", null, readsFromT3Code = true),
    ANTIGRAVITY("Antigravity", "Antigravity", null, readsFromT3Code = true),
    ELEVENLABS("ElevenLabs", "11Labs", "https://elevenlabs.io/app/subscription/"),
    VENICE("Venice AI", "Venice", "https://venice.ai/settings/api"),
}

enum class DetailVisualizationStyle(val displayName: String) {
    BARS("Bars"),
    CAPSULE("Capsule"),
    ORBIT("Orbit"),
}

enum class UsageTextSize(val displayName: String, val overviewColumns: Int) {
    COMPACT("Compact", 2),
    COMFORTABLE("Comfortable", 2),
    LARGE("Large", 2),
}

enum class UsageFillMode(val displayName: String) {
    FILL("Fill"),
    DRAIN("Drain");

    /**
     * Bar/ring fill fraction for a used percent (0..100): used share in Fill, remaining in Drain.
     * A missing percent draws nothing in both modes, matching the Mac.
     */
    fun barFraction(percentUsed: Double?): Float {
        if (percentUsed == null) return 0f
        val used = (percentUsed / 100.0).coerceIn(0.0, 1.0)
        return when (this) {
            FILL -> used.toFloat()
            DRAIN -> (1.0 - used).toFloat()
        }
    }
}

enum class UsagePace {
    AHEAD,
    ON_PACE,
    UNDER;

    val glyph: String
        get() = when (this) {
            AHEAD -> "↗"
            ON_PACE -> "—"
            UNDER -> "↘"
        }

    companion object {
        /**
         * Elapsed share of the window, 0..1, or null when reset/interval is missing
         * or interval is not positive.
         */
        fun elapsedFraction(
            resetsAtEpochMs: Long?,
            resetIntervalMs: Long?,
            nowMs: Long = System.currentTimeMillis(),
        ): Double? {
            if (resetsAtEpochMs == null || resetIntervalMs == null || resetIntervalMs <= 0L) {
                return null
            }
            val remaining = resetsAtEpochMs - nowMs
            val raw = (resetIntervalMs - remaining).toDouble() / resetIntervalMs.toDouble()
            return raw.coerceIn(0.0, 1.0)
        }

        /**
         * Spending versus even pace. Gap of usedPercent minus elapsed*100:
         * above +5 is ahead, below -5 is under, else on pace.
         */
        fun evaluate(
            percentUsed: Double?,
            resetsAtEpochMs: Long?,
            resetIntervalMs: Long?,
            nowMs: Long = System.currentTimeMillis(),
        ): UsagePace? {
            val used = percentUsed ?: return null
            val elapsed = elapsedFraction(resetsAtEpochMs, resetIntervalMs, nowMs) ?: return null
            val gap = used - elapsed * 100.0
            return when {
                gap > 5.0 -> AHEAD
                gap < -5.0 -> UNDER
                else -> ON_PACE
            }
        }
    }
}

/** Drain renames for metrics whose Fill label names the used share. */
fun metricLabelForMode(metricId: String, label: String, mode: UsageFillMode): String {
    if (mode != UsageFillMode.DRAIN) return label
    return when (metricId) {
        UsageMetricPreferences.ELEVENLABS_CREDITS -> "Credits"
        else -> label
    }
}

object UsageMetricPreferences {
    const val CLAUDE_FIVE_HOUR = "claude.5h"
    const val CLAUDE_SEVEN_DAY = "claude.7d"
    const val CLAUDE_OPUS = "claude.opus"
    const val CLAUDE_SONNET = "claude.sonnet"
    const val CLAUDE_EXTRA = "claude.extra"
    const val OPENAI_PRIMARY = "openai.primary"
    const val OPENAI_SECONDARY = "openai.secondary"
    const val OPENAI_RESET_CREDITS = "openai.resetCredits"
    const val GROK_WEEKLY = "grok.weekly"
    const val ANTIGRAVITY_GEMINI_FIVE_HOUR = "antigravity.gemini-5h"
    const val ANTIGRAVITY_GEMINI_WEEKLY = "antigravity.gemini-weekly"
    const val ANTIGRAVITY_CLAUDE_GPT_FIVE_HOUR = "antigravity.3p-5h"
    const val ANTIGRAVITY_CLAUDE_GPT_WEEKLY = "antigravity.3p-weekly"
    const val ELEVENLABS_CREDITS = "elevenlabs.credits"
    const val ELEVENLABS_REMAINING = "elevenlabs.remaining"
    const val VENICE_BALANCE = "venice.balance"
    const val VENICE_SPEND = "venice.spend"
    const val VENICE_DIEM = "venice.diem"

    /** Default primary and secondary ids; the secondary is blank for a one-metric provider. */
    fun defaults(provider: UsageProvider): Pair<String, String> = when (provider) {
        UsageProvider.CLAUDE -> CLAUDE_FIVE_HOUR to CLAUDE_SEVEN_DAY
        UsageProvider.OPENAI -> OPENAI_PRIMARY to OPENAI_SECONDARY
        UsageProvider.GROK -> GROK_WEEKLY to ""
        UsageProvider.ANTIGRAVITY -> ANTIGRAVITY_GEMINI_FIVE_HOUR to ANTIGRAVITY_GEMINI_WEEKLY
        UsageProvider.ELEVENLABS -> ELEVENLABS_CREDITS to ELEVENLABS_REMAINING
        UsageProvider.VENICE -> VENICE_BALANCE to VENICE_SPEND
    }

    fun options(
        provider: UsageProvider,
        available: List<UsageMetric>,
    ): List<UsageMetric> = available.ifEmpty {
        when (provider) {
            UsageProvider.CLAUDE -> listOf(
                UsageMetric(CLAUDE_FIVE_HOUR, "5-Hour Window"),
                UsageMetric(CLAUDE_SEVEN_DAY, "7-Day Window"),
            )
            UsageProvider.OPENAI -> listOf(
                UsageMetric(OPENAI_PRIMARY, "Primary Window"),
                UsageMetric(OPENAI_SECONDARY, "Secondary Window"),
                UsageMetric(OPENAI_RESET_CREDITS, "Reset Credits"),
            )
            UsageProvider.GROK -> listOf(
                UsageMetric(GROK_WEEKLY, "Weekly limit"),
            )
            UsageProvider.ANTIGRAVITY -> listOf(
                UsageMetric(ANTIGRAVITY_GEMINI_FIVE_HOUR, "Gemini (5 hour)"),
                UsageMetric(ANTIGRAVITY_GEMINI_WEEKLY, "Gemini (7 day)"),
                UsageMetric(ANTIGRAVITY_CLAUDE_GPT_FIVE_HOUR, "Claude and GPT (5 hour)"),
                UsageMetric(ANTIGRAVITY_CLAUDE_GPT_WEEKLY, "Claude and GPT (7 day)"),
            )
            UsageProvider.ELEVENLABS -> listOf(
                UsageMetric(ELEVENLABS_CREDITS, "Credits Used"),
                UsageMetric(ELEVENLABS_REMAINING, "Credits Remaining"),
            )
            UsageProvider.VENICE -> listOf(
                UsageMetric(VENICE_BALANCE, "Balance"),
                UsageMetric(VENICE_SPEND, "Spent this month"),
            )
        }
    }

    /** Compact labels for the T3 Code windows, for rows too narrow for the full label. */
    fun t3CodeShortLabel(metricID: String): String? = when (metricID) {
        GROK_WEEKLY, ANTIGRAVITY_GEMINI_WEEKLY -> "7d"
        ANTIGRAVITY_GEMINI_FIVE_HOUR -> "5h"
        ANTIGRAVITY_CLAUDE_GPT_FIVE_HOUR -> "C+G 5h"
        ANTIGRAVITY_CLAUDE_GPT_WEEKLY -> "C+G 7d"
        else -> null
    }

    /** Every metric id starts with its provider, so an id saved for another provider is stale. */
    fun belongsTo(provider: UsageProvider, metricID: String): Boolean =
        metricID.startsWith("${provider.name.lowercase()}.")

    fun resolvedPair(
        provider: UsageProvider,
        primaryID: String,
        secondaryID: String,
        available: List<UsageMetric>,
    ): List<UsageMetric> {
        if (available.isEmpty()) return emptyList()
        val defaults = defaults(provider)
        val primary = available.firstOrNull { metricIdMatches(primaryID, it.id) }
            ?: available.firstOrNull { it.id == defaults.first }
            ?: available.first()
        val secondary = available.firstOrNull {
            metricIdMatches(secondaryID, it.id) && it.id != primary.id
        } ?: available.firstOrNull {
            it.id == defaults.second && it.id != primary.id
        } ?: available.firstOrNull { it.id != primary.id }
        return listOfNotNull(primary, secondary)
    }

    fun resolvedMetric(
        storedID: String,
        fallbackID: String,
        available: List<UsageMetric>,
    ): UsageMetric? {
        return available.firstOrNull { metricIdMatches(storedID, it.id) }
            ?: available.firstOrNull { it.id == fallbackID }
            ?: available.firstOrNull()
    }

    fun orderedMetrics(
        provider: UsageProvider,
        primaryID: String,
        secondaryID: String,
        available: List<UsageMetric>,
    ): List<UsageMetric> {
        val pair = resolvedPair(provider, primaryID, secondaryID, available)
        val selectedIDs = pair.mapTo(mutableSetOf()) { it.id }
        return pair + available.filterNot { it.id in selectedIDs }
    }

    /**
     * Stable id for Claude scoped model limits (e.g. Fable). Must not include
     * a reset timestamp — that changes every window and would make saved
     * primary/secondary preferences look like they reset to defaults.
     */
    fun claudeLimitMetricId(kind: String, modelDisplayName: String, group: String?): String {
        val safeGroup = group?.takeIf { it.isNotBlank() } ?: "ungrouped"
        return "claude.limit.$kind:$modelDisplayName:$safeGroup"
    }

    /**
     * Match stored preference ids to live metrics. Legacy Claude limit ids appended
     * `resetsAt` as the final segment; treat kind+model as the stable identity.
     */
    fun metricIdMatches(storedID: String, metricID: String): Boolean {
        if (storedID.isBlank()) return false
        if (storedID == metricID) return true
        val prefix = "claude.limit."
        if (!storedID.startsWith(prefix) || !metricID.startsWith(prefix)) return false
        val storedParts = storedID.removePrefix(prefix).split(':')
        val metricParts = metricID.removePrefix(prefix).split(':')
        return storedParts.size >= 2 &&
            metricParts.size >= 2 &&
            storedParts[0] == metricParts[0] &&
            storedParts[1] == metricParts[1]
    }
}

data class UsageMetric(
    val id: String,
    val label: String,
    val percentUsed: Double? = null,
    val resetsAtEpochMs: Long? = null,
    /** Window length in ms; used for orbit center countdown drain fill. */
    val resetIntervalMs: Long? = null,
    val detail: String? = null,
    val countValue: Int? = null,
    /** The Mac's own short label, drawn for metrics that are [isTextOnly]. */
    val shortLabel: String? = null,
    /** Set by [ProviderUsageState.asOf]: the window reset after T3 Code last checked it. */
    val hasReset: Boolean = false,
) {
    /**
     * Nothing here can fill a bar or ring: an amount ("$225.08"), a plain state ("Needs Admin
     * key"), or a value the Mac couldn't get. [detail] is then the value itself, not a caption.
     */
    val isTextOnly: Boolean
        get() = percentUsed == null && countValue == null && !hasReset &&
            (detail != null || id.startsWith("venice."))

    /** Text with a number in it, which is drawn large. A state in words is not. */
    val isAmount: Boolean
        get() = isTextOnly && detail?.any(Char::isDigit) == true

    /**
     * A state in words as a line of its own, "Spent: needs Admin key", for places too narrow to
     * set it beside its label. Null for a value or a dash.
     */
    val stateLine: String?
        get() = detail?.takeIf { isTextOnly && !isAmount }
            ?.let { "${shortLabel ?: label}: ${it.replaceFirstChar(Char::lowercase)}" }

    /** False when [displayValue] is only a dash or "Reset". */
    val hasValue: Boolean
        get() = percentUsed != null || countValue != null || (isTextOnly && detail != null)

    /** Fill-mode value (used percent / count). Kept so missed call sites still compile. */
    val displayValue: String
        get() = displayValue(UsageFillMode.FILL)

    fun displayValue(mode: UsageFillMode): String {
        // Count metrics are never inverted (OpenAI reset credits, etc.).
        if (countValue != null) {
            return "%,d".format(countValue)
        }
        if (hasReset) return "Reset"
        if (isTextOnly) return detail ?: "—"
        val used = percentUsed ?: return "—"
        // roundToInt rounds halves up like the Mac; kotlin.math.round would round them to even.
        return when (mode) {
            UsageFillMode.FILL -> "${used.roundToInt()}%"
            UsageFillMode.DRAIN -> "${(100.0 - used.coerceIn(0.0, 100.0)).roundToInt()}%"
        }
    }

    fun pace(nowMs: Long = System.currentTimeMillis()): UsagePace? =
        UsagePace.evaluate(percentUsed, resetsAtEpochMs, resetIntervalMs, nowMs)
}

/**
 * The providers to list. The Mac leaves Grok Build and Antigravity out of its snapshot when T3 Code
 * has saved nothing for them, and then they are hidden here too.
 */
fun visibleProviders(states: Map<UsageProvider, ProviderUsageState>): List<UsageProvider> =
    UsageProvider.entries.filter { !it.readsFromT3Code || states[it]?.isConfigured == true }

data class ProviderUsageState(
    val provider: UsageProvider,
    val isConfigured: Boolean,
    val metrics: List<UsageMetric> = emptyList(),
    val error: String? = null,
    val updatedAtEpochMs: Long? = null,
) {
    /** T3 Code has no saved usage. A plain state, never loading, a failure, or 0%. */
    val isUnknown: Boolean
        get() = isConfigured && provider.readsFromT3Code && metrics.isEmpty()

    /**
     * The state as it should be drawn at [nowMs]. T3 Code's numbers only move while it runs, so
     * a window whose reset time has passed loses its percentage, countdown and pace.
     */
    fun asOf(nowMs: Long = System.currentTimeMillis()): ProviderUsageState {
        if (!provider.readsFromT3Code) return this
        return copy(
            metrics = metrics.map { metric ->
                // The Mac sends no percentage once a window has reset, whatever this phone's clock says.
                val hasReset = metric.percentUsed == null ||
                    (metric.resetsAtEpochMs != null && metric.resetsAtEpochMs <= nowMs)
                if (!hasReset) {
                    metric
                } else {
                    metric.copy(
                        percentUsed = null,
                        resetsAtEpochMs = null,
                        detail = "This window has reset since T3 Code last checked. Open T3 Code to update it.",
                        hasReset = true,
                    )
                }
            },
        )
    }
}

data class SnapshotCreditItem(
    val id: String,
    val expiresAtEpochMs: Long? = null,
)

data class AppUsageSnapshot(
    val generatedAtEpochMs: Long = 0L,
    val providers: Map<UsageProvider, ProviderUsageState> = emptyMap(),
    val claudeProfile: ClaudeProfileResponse? = null,
    /** Codex plan type from the Mac snapshot; null when absent or not configured. */
    val openAIPlanType: String? = null,
    val openAICreditsAvailable: Int = 0,
    val openAICreditItems: List<SnapshotCreditItem> = emptyList(),
    val sourceDesktopName: String? = null,
    val pairedDesktopCount: Int = 0,
    val lastSuccessfulPullEpochMs: Long? = null,
    val macUnreachable: Boolean = false,
)
