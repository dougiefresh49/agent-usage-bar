package com.agentusagebar.android.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity as actionStartActivityIntent
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.agentusagebar.android.MainActivity
import com.agentusagebar.android.R
import com.agentusagebar.android.data.credentials.SettingsStore
import com.agentusagebar.android.data.model.DetailVisualizationStyle
import com.agentusagebar.android.data.model.UsageFillMode
import com.agentusagebar.android.data.model.metricLabelForMode
import com.agentusagebar.android.data.model.ProviderUsageState
import com.agentusagebar.android.data.model.UsageMetric
import com.agentusagebar.android.data.model.UsageMetricPreferences
import com.agentusagebar.android.data.model.UsageProvider
import com.agentusagebar.android.data.model.visibleProviders
import com.agentusagebar.android.ui.components.checkedAge
import com.agentusagebar.android.ui.components.compactRemainingTime
import com.agentusagebar.android.ui.components.countdownProgress
import com.agentusagebar.android.ui.components.orbitLegendMetrics
import com.agentusagebar.android.ui.components.relativeTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.min

private val WidgetBg = Color(0xFF1C1B1F)
private val WidgetFg = Color(0xFFFFFFFF)
private val WidgetMuted = Color(0xFFB0AEC0)
private val Track = Color(0xFF3A3845)
private val Green = Color(0xFF34C759)
private val Yellow = Color(0xFFFFCC00)
private val Red = Color(0xFFFF3B30)
private val OrbitBlue = Color(0xFF5B8CFF)
private val OrbitOrange = Color(0xFFFF9F0A)

private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

internal enum class ResponsiveOverviewLayout {
    HORIZONTAL,
    VERTICAL,
    GRID,
}

/**
 * Every layout is [columns] cells wide with as many rows as the providers need. A short last row
 * keeps the same chart size and spreads its cells evenly.
 */
internal data class ResponsiveOverviewSpec(
    val layout: ResponsiveOverviewLayout,
    val columns: Int,
    val cellWidthDp: Float,
    val cellHeightDp: Float,
    val chartSizeDp: Float,
    val captionHeightDp: Float,
    val labelFontSizeSp: Float,
    /** Name and value on separate lines, for row cells too narrow to hold both on one. */
    val stackCaption: Boolean,
    /** There is height to spare under the chart for the T3 Code age line. */
    val showCheckedAge: Boolean,
    val showSecondaryMetrics: Boolean,
    val showActions: Boolean,
)

private const val OUTER_PADDING_DP = 6f
private const val CELL_GAP_DP = 2f
internal const val CHECKED_AGE_HEIGHT_DP = 12f

internal fun responsiveOverviewSpec(
    widthDp: Float,
    heightDp: Float,
    actionsAvailable: Boolean,
    providerCount: Int,
): ResponsiveOverviewSpec {
    val width = widthDp.coerceAtLeast(1f)
    val height = heightDp.coerceAtLeast(1f)
    val layout = when {
        height <= 105f || width / height >= 2.25f -> ResponsiveOverviewLayout.HORIZONTAL
        width <= 100f && height / width >= 1.35f -> ResponsiveOverviewLayout.VERTICAL
        else -> ResponsiveOverviewLayout.GRID
    }
    val showActions = actionsAvailable &&
        layout == ResponsiveOverviewLayout.GRID &&
        width >= 220f &&
        height >= 230f
    val actionSpace = if (showActions) 46f else 0f
    val contentWidth = (width - OUTER_PADDING_DP).coerceAtLeast(1f)
    val contentHeight = (height - OUTER_PADDING_DP - actionSpace).coerceAtLeast(1f)
    fun specFor(columns: Int) = overviewSpecForColumns(
        layout = layout,
        columns = columns,
        cellWidth = contentWidth / columns - CELL_GAP_DP,
        cellHeight = contentHeight / ((providerCount + columns - 1) / columns) - CELL_GAP_DP,
        showActions = showActions,
    )
    return when (layout) {
        ResponsiveOverviewLayout.HORIZONTAL -> specFor(providerCount)
        ResponsiveOverviewLayout.VERTICAL -> specFor(1)
        // Two or three columns, whichever leaves room for the bigger charts.
        ResponsiveOverviewLayout.GRID -> listOf(specFor(2), specFor(3)).maxBy { it.chartSizeDp }
    }
}

private fun overviewSpecForColumns(
    layout: ResponsiveOverviewLayout,
    columns: Int,
    cellWidth: Float,
    cellHeight: Float,
    showActions: Boolean,
): ResponsiveOverviewSpec {
    val stackCaption = layout == ResponsiveOverviewLayout.HORIZONTAL &&
        cellWidth < 72f &&
        cellHeight >= 64f
    val captionHeight = when {
        stackCaption -> 26f
        // Charts this small get the 7sp label, which needs less height.
        cellHeight < 48f -> 10f
        else -> 14f
    }
    val chartLimit = if (layout == ResponsiveOverviewLayout.GRID) 160f else 120f
    val chartSize = min(cellWidth, cellHeight - captionHeight)
        .coerceIn(20f, chartLimit)
    return ResponsiveOverviewSpec(
        layout = layout,
        columns = columns,
        cellWidthDp = cellWidth,
        cellHeightDp = cellHeight,
        chartSizeDp = chartSize,
        captionHeightDp = captionHeight,
        labelFontSizeSp = when {
            chartSize < 38f -> 7f
            // "Antigravity 100%" needs the smaller label to fit one line in a narrow cell.
            chartSize < 52f || (!stackCaption && cellWidth < 76f) -> 8f
            chartSize < 72f -> 9f
            else -> 10f
        },
        stackCaption = stackCaption,
        showCheckedAge = cellHeight - chartSize - captionHeight >= CHECKED_AGE_HEIGHT_DP,
        showSecondaryMetrics = layout == ResponsiveOverviewLayout.GRID && cellWidth >= 108f,
        showActions = showActions,
    )
}

/** A little over the average glyph width in Roboto, in em, so an estimate errs on the wide side. */
private const val GLYPH_WIDTH_EM = 0.6f
private const val MAX_AMOUNT_FONT_SP = 24f

/** The text line for a text-only metric below a cell's main value, such as "Spent $2.88". */
internal fun secondaryTextLine(metric: UsageMetric): String =
    metric.stateLine ?: "${metric.shortLabel ?: metric.label} ${metric.displayValue}"

private fun ResponsiveOverviewSpec.fitsOneLine(text: String): Boolean =
    text.length * GLYPH_WIDTH_EM * labelFontSizeSp <= cellWidthDp

/**
 * The main and second metric for a cell. A state in words, such as "Needs Admin key", is left out
 * where it would be cut off, and so is a dash. An amount always keeps its place, so spend never stands in for a
 * balance.
 */
internal fun ResponsiveOverviewSpec.metricsThatFit(
    pair: List<UsageMetric>,
): Pair<UsageMetric?, UsageMetric?> {
    val kept = pair.filter {
        !it.isTextOnly || it.isAmount || (it.hasValue && fitsOneLine(it.displayValue))
    }.ifEmpty { pair.take(1) }
    val second = kept.getOrNull(1)?.takeIf {
        !it.isTextOnly || fitsOneLine(secondaryTextLine(it))
    }
    return kept.firstOrNull() to second
}

/** The largest size that keeps an amount on one line in the space a chart would take. */
internal fun ResponsiveOverviewSpec.amountFontSizeSp(text: String): Float =
    minOf(
        cellWidthDp / (text.length.coerceAtLeast(1) * GLYPH_WIDTH_EM),
        chartSizeDp * 0.4f,
        MAX_AMOUNT_FONT_SP,
    ).coerceAtLeast(labelFontSizeSp)

abstract class SnapshotOverviewWidget(
    private val actionsAvailable: Boolean = false,
) : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // Always read the persisted snapshot so every provider renders even if
        // the activity process is cold.
        val loaded = WidgetSnapshotStore.load(context)
        val settings = SettingsStore(context).settings.first()
        val openAppAction = actionStartActivity<MainActivity>()
        val openSettingsAction = actionStartActivityIntent(
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true),
        )
        provideContent {
            GlanceTheme {
                OverviewWidgetContent(
                    providers = loaded.providers,
                    style = settings.detailStyle,
                    fillMode = settings.fillMode,
                    preferredProvider = settings.widgetProvider,
                    primaryMetric = settings.primaryMetric,
                    secondaryMetric = settings.secondaryMetric,
                    claudeOrbitCenterMetric = settings.claudeWidgetOrbitCenterMetric,
                    claudeDisplayMetric = settings.claudeWidgetDisplayMetric,
                    size = LocalSize.current,
                    actionsAvailable = actionsAvailable,
                    openAppAction = openAppAction,
                    openSettingsAction = openSettingsAction,
                )
            }
        }
    }
}

class OverviewWidget : SnapshotOverviewWidget()

class DashboardWidget : SnapshotOverviewWidget(actionsAvailable = true)

class HorizontalWidget : SnapshotOverviewWidget()

class VerticalWidget : SnapshotOverviewWidget()

class ProviderWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val settings = SettingsStore(context).settings.first()
        val loaded = WidgetSnapshotStore.load(context)
        val state = loaded.providers[settings.widgetProvider]
            ?: ProviderUsageState(settings.widgetProvider, false)
        val orderedState = state.copy(
            metrics = UsageMetricPreferences.orderedMetrics(
                provider = state.provider,
                primaryID = settings.primaryMetric,
                secondaryID = settings.secondaryMetric,
                available = state.metrics,
            ),
        )
        provideContent {
            GlanceTheme {
                ProviderWidgetContent(
                    storedState = orderedState,
                    style = settings.detailStyle,
                    fillMode = settings.fillMode,
                    claudeOrbitCenterMetric = settings.claudeWidgetOrbitCenterMetric,
                )
            }
        }
    }
}

@Composable
private fun OverviewWidgetContent(
    providers: Map<UsageProvider, ProviderUsageState>,
    style: DetailVisualizationStyle,
    fillMode: UsageFillMode,
    preferredProvider: UsageProvider,
    primaryMetric: String,
    secondaryMetric: String,
    claudeOrbitCenterMetric: String,
    claudeDisplayMetric: String,
    size: DpSize,
    actionsAvailable: Boolean,
    openAppAction: Action,
    openSettingsAction: Action,
) {
    val nowMs = System.currentTimeMillis()
    val states = visibleProviders(providers).map {
        (providers[it] ?: ProviderUsageState(it, false)).asOf(nowMs)
    }
    val spec = responsiveOverviewSpec(
        widthDp = size.width.value,
        heightDp = size.height.value,
        actionsAvailable = actionsAvailable,
        providerCount = states.size,
    )

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(20.dp)
            .background(ColorProvider(WidgetBg))
            .padding(3.dp)
            .clickable(openAppAction),
    ) {
        Column(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
            states.chunked(spec.columns).forEach { rowStates ->
                Row(
                    modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    rowStates.forEach { state ->
                        OverviewCell(
                            state = state,
                            style = style,
                            fillMode = fillMode,
                            preferredProvider = preferredProvider,
                            primaryMetric = primaryMetric,
                            secondaryMetric = secondaryMetric,
                            claudeOrbitCenterMetric = claudeOrbitCenterMetric,
                            claudeDisplayMetric = claudeDisplayMetric,
                            spec = spec,
                            nowMs = nowMs,
                            // Padding makes the gap: Glance drops a Row's children after the
                            // tenth, and six cells with spacers between them would be eleven.
                            modifier = GlanceModifier
                                .defaultWeight()
                                .fillMaxHeight()
                                .padding((CELL_GAP_DP / 2f).dp),
                        )
                    }
                }
            }
        }

        if (spec.showActions) {
            Spacer(GlanceModifier.height(4.dp))
            QuickActions(
                openSettingsAction = openSettingsAction,
                refreshAction = actionRunCallback<RefreshWidgetAction>(),
            )
        }
    }
}

@Composable
private fun OverviewCell(
    state: ProviderUsageState,
    style: DetailVisualizationStyle,
    fillMode: UsageFillMode,
    preferredProvider: UsageProvider,
    primaryMetric: String,
    secondaryMetric: String,
    claudeOrbitCenterMetric: String,
    claudeDisplayMetric: String,
    spec: ResponsiveOverviewSpec,
    nowMs: Long,
    modifier: GlanceModifier,
) {
    val pair = overviewMetricPair(
        state,
        preferredProvider,
        primaryMetric,
        secondaryMetric,
    )
    val (primary, secondary) = spec.metricsThatFit(pair)
    val orbitCenter = claudeWidgetMetric(
        state = state,
        metricID = claudeOrbitCenterMetric,
        fallback = primary,
    )
    val displayMetric = claudeWidgetMetric(
        state = state,
        metricID = claudeDisplayMetric,
        fallback = primary,
    )
    val isGrid = spec.layout == ResponsiveOverviewLayout.GRID
    // With no metrics, not connected or never refreshed, an empty bar would read as 0%.
    val hasUsageBar = state.metrics.isNotEmpty() && primary?.hasReset != true
    Column(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (primary?.isTextOnly == true) {
            AmountCell(
                name = state.provider.shortName,
                primary = primary,
                secondary = secondary?.takeIf { spec.showSecondaryMetrics },
                besideRings = style == DetailVisualizationStyle.ORBIT,
                fillMode = fillMode,
                spec = spec,
            )
        } else if (style == DetailVisualizationStyle.ORBIT && primary?.percentUsed != null) {
            val label = compactRemainingTime(orbitCenter?.resetsAtEpochMs, nowMs) ?: "—"
            val bitmap = OrbitBitmapRenderer.render(
                sizePx = orbitBitmapSize(spec.chartSizeDp),
                primaryPercent = primary.percentUsed,
                secondaryPercent = secondary?.percentUsed,
                centerLabel = label.take(if (isGrid) 7 else 6),
                countdownFraction = countdownProgress(
                    orbitCenter?.resetsAtEpochMs,
                    orbitCenter?.resetIntervalMs,
                    nowMs,
                ),
                fillMode = fillMode,
            )
            Image(
                provider = ImageProvider(bitmap),
                contentDescription = state.provider.shortName,
                modifier = GlanceModifier.size(spec.chartSizeDp.dp),
            )
            OverviewCaption(
                name = state.provider.shortName,
                value = overviewValue(
                    state = state,
                    pair = pair,
                    primary = displayMetric,
                    secondary = secondary?.takeIf {
                        spec.showSecondaryMetrics && it.id != displayMetric?.id
                    },
                    fillMode = fillMode,
                ),
                spec = spec,
            )
        } else {
            // A row or column cell leads with the bare value; a grid cell ends with the secondary.
            val value = overviewValue(
                state = state,
                pair = pair,
                primary = primary,
                secondary = secondary?.takeIf { spec.showSecondaryMetrics },
                fillMode = fillMode,
            )
            if (!isGrid && hasUsageBar) {
                Text(
                    text = value,
                    style = TextStyle(
                        color = ColorProvider(WidgetFg),
                        fontSize = spec.labelFontSizeSp.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.height(2.dp))
                UsageBarGlance(primary?.percentUsed, fillMode = fillMode)
                Spacer(GlanceModifier.height(2.dp))
            }
            OverviewCaption(name = state.provider.shortName, value = value, spec = spec)
            if (isGrid && hasUsageBar) {
                Spacer(GlanceModifier.height(2.dp))
                UsageBarGlance(primary?.percentUsed, fillMode = fillMode)
                secondary?.takeIf { spec.showSecondaryMetrics }?.let {
                    Spacer(GlanceModifier.height(2.dp))
                    Text(
                        text = it.displayValue(fillMode),
                        style = TextStyle(
                            color = ColorProvider(WidgetMuted),
                            fontSize = spec.labelFontSizeSp.sp,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
        if (spec.showCheckedAge) {
            // Blank for the other providers, so charts in a row stay level with each other.
            Text(
                text = checkedAge(state, nowMs).orEmpty(),
                style = TextStyle(color = ColorProvider(WidgetMuted), fontSize = 8.sp),
                maxLines = 1,
            )
        }
    }
}

/** A cell with no bar or ring: the main value large, with the provider's name under it. */
@Composable
private fun AmountCell(
    name: String,
    primary: UsageMetric,
    secondary: UsageMetric?,
    besideRings: Boolean,
    fillMode: UsageFillMode,
    spec: ResponsiveOverviewSpec,
) {
    val value = primary.displayValue(fillMode)
    val mutedStyle = TextStyle(
        color = ColorProvider(WidgetMuted),
        fontSize = spec.labelFontSizeSp.sp,
    )
    Column(
        // Beside rings the text takes a ring's height, so names in a row stay level.
        modifier = if (besideRings) GlanceModifier.height(spec.chartSizeDp.dp) else GlanceModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            style = TextStyle(
                color = ColorProvider(WidgetFg),
                fontSize = (if (primary.isAmount) spec.amountFontSizeSp(value) else spec.labelFontSizeSp).sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
        secondary?.let {
            Text(
                text = if (it.isTextOnly) secondaryTextLine(it) else it.displayValue(fillMode),
                style = mutedStyle,
                maxLines = 1,
            )
        }
    }
    Text(text = name, style = mutedStyle, maxLines = 1)
    // Ring cells this narrow have a second caption line.
    if (besideRings && spec.stackCaption) Text(text = "", style = mutedStyle, maxLines = 1)
}

/** Provider name and value: a compact centered group, or two lines in a narrow row cell. */
@Composable
private fun OverviewCaption(name: String, value: String, spec: ResponsiveOverviewSpec) {
    val mutedStyle = TextStyle(
        color = ColorProvider(WidgetMuted),
        fontSize = spec.labelFontSizeSp.sp,
    )
    if (spec.layout != ResponsiveOverviewLayout.GRID) {
        if (spec.stackCaption) {
            Text(text = name, style = mutedStyle, maxLines = 1)
            Text(text = value, style = mutedStyle, maxLines = 1)
        } else {
            Text(text = "$name $value", style = mutedStyle, maxLines = 1)
        }
        return
    }
    // Keep the name + value as a compact centered group under the chart.
    // Filling the cell width (and weighting the name) pushes values to the
    // outer edges as the widget grows, which clips on the right column.
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = name, style = mutedStyle, maxLines = 1)
        Spacer(GlanceModifier.width(4.dp))
        Text(
            text = value,
            style = TextStyle(
                color = ColorProvider(WidgetFg),
                fontSize = spec.labelFontSizeSp.sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

/** The usage text beside a provider's name in the overview widgets. */
internal fun overviewValue(
    state: ProviderUsageState,
    pair: List<UsageMetric>,
    primary: UsageMetric?,
    secondary: UsageMetric?,
    fillMode: UsageFillMode,
): String {
    if (!state.isConfigured) return "Connect"
    if (state.isUnknown) return "Unknown"
    if (primary == null) return "…"
    // When a reset dropped one window of the pair, name the one that is left.
    val window = UsageMetricPreferences.t3CodeShortLabel(primary.id)
        ?.takeIf { pair.size == 1 && state.metrics.size > 1 && !primary.hasReset }
    val value = listOfNotNull(
        primary,
        secondary?.takeIf { it.hasValue },
    ).joinToString(" · ") { it.displayValue(fillMode) }
    return listOfNotNull(window, value).joinToString(" ")
}

private fun orbitBitmapSize(chartSizeDp: Float): Int {
    return (chartSizeDp * 4f).toInt().coerceIn(128, 640)
}

/** The pair a cell draws. A window that has reset gives way to one that is still current. */
internal fun overviewMetricPair(
    state: ProviderUsageState,
    preferredProvider: UsageProvider,
    primaryMetric: String,
    secondaryMetric: String,
): List<UsageMetric> {
    val pair = UsageMetricPreferences.resolvedPair(
        provider = state.provider,
        primaryID = if (state.provider == preferredProvider) primaryMetric else "",
        secondaryID = if (state.provider == preferredProvider) secondaryMetric else "",
        available = state.metrics,
    )
    return pair.filterNot { it.hasReset }.ifEmpty { pair.take(1) }
}

internal fun claudeWidgetMetric(
    state: ProviderUsageState,
    metricID: String,
    fallback: UsageMetric?,
): UsageMetric? {
    if (state.provider != UsageProvider.CLAUDE) return fallback
    return UsageMetricPreferences.resolvedMetric(
        storedID = metricID,
        fallbackID = UsageMetricPreferences.CLAUDE_FIVE_HOUR,
        available = state.metrics,
    ) ?: fallback
}

@Composable
private fun QuickActions(
    openSettingsAction: Action,
    refreshAction: Action,
) {
    Row(
        modifier = GlanceModifier.fillMaxWidth().height(42.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QuickAction(
            icon = R.drawable.ic_widget_settings,
            label = "Settings",
            action = openSettingsAction,
            modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
        )
        Spacer(GlanceModifier.width(6.dp))
        QuickAction(
            icon = R.drawable.ic_widget_refresh,
            label = "Refresh",
            action = refreshAction,
            modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
        )
        // Keep two equal action slots open for future quick actions.
        Spacer(GlanceModifier.defaultWeight().fillMaxHeight())
        Spacer(GlanceModifier.defaultWeight().fillMaxHeight())
    }
}

@Composable
private fun QuickAction(
    icon: Int,
    label: String,
    action: Action,
    modifier: GlanceModifier,
) {
    Row(
        modifier = modifier
            .cornerRadius(12.dp)
            .background(ColorProvider(Track))
            .padding(horizontal = 6.dp)
            .clickable(action),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = null,
            modifier = GlanceModifier.size(16.dp),
        )
        Spacer(GlanceModifier.width(4.dp))
        Text(
            text = label,
            style = TextStyle(
                color = ColorProvider(WidgetFg),
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun ProviderWidgetContent(
    storedState: ProviderUsageState,
    style: DetailVisualizationStyle,
    fillMode: UsageFillMode,
    claudeOrbitCenterMetric: String,
) {
    val nowMs = System.currentTimeMillis()
    val state = storedState.asOf(nowMs)
    // T3 Code's windows arrive in pairs, so its rings stay on the chosen pair.
    val ringSource = if (state.provider.readsFromT3Code) state.metrics.take(2) else state.metrics
    val current = ringSource.filterNot { it.hasReset }
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(20.dp)
            .background(ColorProvider(WidgetBg))
            .padding(14.dp)
            .clickable(actionStartActivity<MainActivity>()),
    ) {
        Text(
            text = state.provider.displayName,
            style = TextStyle(
                color = ColorProvider(WidgetFg),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
            ),
        )
        checkedAge(state, nowMs)?.let { age ->
            Spacer(GlanceModifier.height(2.dp))
            Text(
                text = "Checked $age",
                style = TextStyle(color = ColorProvider(WidgetMuted), fontSize = 11.sp),
                maxLines = 1,
            )
        }
        Spacer(GlanceModifier.height(8.dp))
        when {
            !state.isConfigured -> {
                Text(
                    text = "Not connected",
                    style = TextStyle(color = ColorProvider(WidgetMuted), fontSize = 12.sp),
                )
            }
            state.isUnknown -> {
                Text(
                    text = "Unknown",
                    style = TextStyle(color = ColorProvider(WidgetMuted), fontSize = 12.sp),
                )
            }
            state.metrics.isEmpty() -> {
                Text(
                    text = state.error ?: "Loading…",
                    style = TextStyle(color = ColorProvider(WidgetMuted), fontSize = 12.sp),
                )
            }
            style == DetailVisualizationStyle.ORBIT && current.any { !it.isTextOnly } -> {
                val ringMetrics = current.filter { it.percentUsed != null }.take(2)
                val legendMetrics = orbitLegendMetrics(current)
                val primary = ringMetrics.getOrNull(0)
                val secondary = ringMetrics.getOrNull(1)
                val orbitCenter = claudeWidgetMetric(
                    state = state,
                    metricID = claudeOrbitCenterMetric,
                    fallback = primary,
                )
                val center = compactRemainingTime(orbitCenter?.resetsAtEpochMs) ?: "—"
                val countdown = countdownProgress(
                    orbitCenter?.resetsAtEpochMs,
                    orbitCenter?.resetIntervalMs,
                )
                val bitmap = OrbitBitmapRenderer.render(
                    sizePx = 320,
                    primaryPercent = primary?.percentUsed,
                    secondaryPercent = secondary?.percentUsed,
                    centerLabel = center.take(8),
                    countdownFraction = countdown,
                    fillMode = fillMode,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        provider = ImageProvider(bitmap),
                        contentDescription = "Orbit usage",
                        modifier = GlanceModifier.size(96.dp),
                    )
                    Spacer(GlanceModifier.width(10.dp))
                    Column {
                        legendMetrics.forEachIndexed { index, metric ->
                            val tint = when {
                                metric.countValue != null || metric.isTextOnly -> WidgetMuted
                                index == 0 -> OrbitBlue
                                else -> OrbitOrange
                            }
                            val value = if (metric.countValue != null) {
                                "${metric.displayValue(fillMode)} available"
                            } else {
                                metric.displayValue(fillMode)
                            }
                            Text(
                                text = "● ${shortMetricLabel(metric, fillMode)} $value",
                                style = TextStyle(color = ColorProvider(tint), fontSize = 11.sp),
                                maxLines = 1,
                            )
                            Spacer(GlanceModifier.height(4.dp))
                        }
                    }
                }
                val shownIds = (ringMetrics + legendMetrics).map { it.id }.toSet()
                state.metrics.filter { it.id !in shownIds }.take(2).forEach { metric ->
                    Spacer(GlanceModifier.height(6.dp))
                    MetricLine(metric, compact = false, fillMode = fillMode)
                }
            }
            else -> {
                state.metrics.take(3).forEach { metric ->
                    MetricLine(metric, compact = false, fillMode = fillMode)
                    Spacer(GlanceModifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun MetricLine(metric: UsageMetric, compact: Boolean, fillMode: UsageFillMode) {
    val label = if (compact) {
        shortMetricLabel(metric, fillMode)
    } else {
        metricLabelForMode(metric.id, metric.label, fillMode)
    }
    if (metric.isTextOnly) {
        TextMetricLine(label = label, metric = metric, fillMode = fillMode)
        return
    }
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            Text(
                text = label,
                style = TextStyle(
                    color = ColorProvider(if (compact) WidgetMuted else WidgetFg),
                    fontSize = if (compact) 11.sp else 12.sp,
                ),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
            // The detail line below already says the window reset.
            if (!metric.hasReset) {
                Text(
                    text = metric.displayValue(fillMode),
                    style = TextStyle(
                        color = ColorProvider(WidgetFg),
                        fontSize = if (compact) 11.sp else 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }
        }
        if (!metric.hasReset) {
            Spacer(GlanceModifier.height(3.dp))
            UsageBarGlance(metric.percentUsed, fillMode = fillMode)
        }
        if (!compact) {
            metric.resetsAtEpochMs?.let { reset ->
                Spacer(GlanceModifier.height(2.dp))
                Text(
                    text = "Resets ${relativeTime(reset)}",
                    style = TextStyle(color = ColorProvider(WidgetMuted), fontSize = 10.sp),
                )
            }
            metric.detail?.let { detail ->
                Text(
                    text = detail,
                    style = TextStyle(color = ColorProvider(WidgetMuted), fontSize = 10.sp),
                )
            }
        }
    }
}

/** Label above value, so a long state such as "Needs Admin key" wraps instead of being cut off. */
@Composable
private fun TextMetricLine(label: String, metric: UsageMetric, fillMode: UsageFillMode) {
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        Text(
            text = label,
            style = TextStyle(color = ColorProvider(WidgetMuted), fontSize = 11.sp),
            maxLines = 1,
        )
        Text(
            text = metric.displayValue(fillMode),
            style = TextStyle(
                color = ColorProvider(WidgetFg),
                fontSize = if (metric.isAmount) 20.sp else 12.sp,
                fontWeight = FontWeight.Medium,
            ),
        )
        metric.resetsAtEpochMs?.let { reset ->
            Text(
                text = "Resets ${relativeTime(reset)}",
                style = TextStyle(color = ColorProvider(WidgetMuted), fontSize = 10.sp),
            )
        }
    }
}

private fun shortMetricLabel(
    metric: UsageMetric,
    fillMode: UsageFillMode = UsageFillMode.DRAIN,
): String = when (metric.id) {
    UsageMetricPreferences.CLAUDE_FIVE_HOUR -> "5h"
    UsageMetricPreferences.CLAUDE_SEVEN_DAY -> "7d"
    UsageMetricPreferences.OPENAI_PRIMARY -> "Primary"
    UsageMetricPreferences.OPENAI_SECONDARY -> "Secondary"
    UsageMetricPreferences.OPENAI_RESET_CREDITS -> "Reset Credits"
    UsageMetricPreferences.ELEVENLABS_CREDITS ->
        if (fillMode == UsageFillMode.DRAIN) "Credits" else "Used"
    UsageMetricPreferences.ELEVENLABS_REMAINING -> "Left"
    else -> UsageMetricPreferences.t3CodeShortLabel(metric.id)
        ?: metric.shortLabel?.takeIf { metric.isTextOnly }
        ?: metricLabelForMode(metric.id, metric.label, fillMode)
            .replace(" Window", "")
            .replace(" (7 day)", "")
            .replace(" (session)", "")
            .take(14)
}

@Composable
private fun UsageBarGlance(percent: Double?, fillMode: UsageFillMode = UsageFillMode.DRAIN) {
    // Colour still keys off used percent; only the drawn length follows the mode.
    val usedFraction = ((percent ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f)
    val fraction = fillMode.barFraction(percent)
    val fill = when {
        usedFraction < 0.60f -> Green
        usedFraction < 0.80f -> Yellow
        else -> Red
    }
    LinearProgressIndicator(
        progress = fraction,
        modifier = GlanceModifier
            .fillMaxWidth()
            .height(4.dp)
            .cornerRadius(50.dp),
        color = ColorProvider(fill),
        backgroundColor = ColorProvider(Track),
    )
}

class OverviewWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = OverviewWidget()
}

class DashboardWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DashboardWidget()
}

class HorizontalWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HorizontalWidget()
}

class VerticalWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = VerticalWidget()
}

class ProviderWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ProviderWidget()
}

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        // refreshAll persists the new snapshot and asks every installed widget
        // instance to redraw when the provider requests complete.
        runCatching {
            com.agentusagebar.android.AgentUsageBarApp.instance.repository.refreshAll()
        }
    }
}

object WidgetUpdater {
    fun updateAll(context: Context) {
        val appContext = context.applicationContext
        widgetScope.launch {
            runCatching {
                val manager = GlanceAppWidgetManager(appContext)
                manager.getGlanceIds(OverviewWidget::class.java).forEach { id ->
                    OverviewWidget().update(appContext, id)
                }
                manager.getGlanceIds(DashboardWidget::class.java).forEach { id ->
                    DashboardWidget().update(appContext, id)
                }
                manager.getGlanceIds(HorizontalWidget::class.java).forEach { id ->
                    HorizontalWidget().update(appContext, id)
                }
                manager.getGlanceIds(VerticalWidget::class.java).forEach { id ->
                    VerticalWidget().update(appContext, id)
                }
                manager.getGlanceIds(ProviderWidget::class.java).forEach { id ->
                    ProviderWidget().update(appContext, id)
                }
            }
        }
    }
}
