package com.agentusagebar.android.ui.settings

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.agentusagebar.android.BuildConfig
import com.agentusagebar.android.data.credentials.SettingsStore
import com.agentusagebar.android.data.model.DetailVisualizationStyle
import com.agentusagebar.android.data.model.UsageFillMode
import com.agentusagebar.android.data.model.UsageMetricPreferences
import com.agentusagebar.android.data.model.UsageProvider
import com.agentusagebar.android.data.model.visibleProviders
import com.agentusagebar.android.data.model.UsageTextSize
import com.agentusagebar.android.data.sync.TrustedDesktopDevice
import com.agentusagebar.android.ui.usage.DeviceActionPhase
import com.agentusagebar.android.ui.usage.ThresholdSlider
import com.agentusagebar.android.ui.usage.UsageViewModel
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private enum class SettingsTab(val title: String, val icon: ImageVector) {
    General("Polling", Icons.Outlined.Settings),
    Appearance("Appearance", Icons.Outlined.Palette),
    Notifications("Notifications", Icons.Outlined.Notifications),
    Devices("Devices", Icons.Outlined.Devices),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: UsageViewModel,
    onBack: () -> Unit,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val devicePairing by viewModel.devicePairing.collectAsStateWithLifecycle()
    val trustedDevices by viewModel.trustedDevices.collectAsStateWithLifecycle()
    val deviceActions by viewModel.deviceActions.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var selectedTab by remember { mutableIntStateOf(0) }

    var pendingUnlink by remember { mutableStateOf<TrustedDesktopDevice?>(null) }
    val activity = LocalContext.current as? Activity
    val scanner = remember(activity) {
        activity?.let {
            val options = GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .enableAutoZoom()
                .build()
            GmsBarcodeScanning.getClient(it, options)
        }
    }

    val claudeConnected = snapshot.providers[UsageProvider.CLAUDE]?.isConfigured == true
    val openAIConnected = snapshot.providers[UsageProvider.OPENAI]?.isConfigured == true
    val grokConnected = snapshot.providers[UsageProvider.GROK]?.isConfigured == true
    val antigravityConnected =
        snapshot.providers[UsageProvider.ANTIGRAVITY]?.isConfigured == true
    val elevenConnected = snapshot.providers[UsageProvider.ELEVENLABS]?.isConfigured == true
    val veniceConnected = snapshot.providers[UsageProvider.VENICE]?.isConfigured == true
    val metricOptions = UsageMetricPreferences.options(
        provider = settings.widgetProvider,
        available = snapshot.providers[settings.widgetProvider]?.metrics.orEmpty(),
    )
    val selectedMetrics = UsageMetricPreferences.resolvedPair(
        provider = settings.widgetProvider,
        primaryID = settings.primaryMetric,
        secondaryID = settings.secondaryMetric,
        available = metricOptions,
    )
    val selectedPrimaryMetric = selectedMetrics.getOrNull(0)?.id
    val selectedSecondaryMetric = selectedMetrics.getOrNull(1)?.id
    val claudeOrbitCenterOptions = metricOptions.filter {
        it.resetsAtEpochMs != null ||
            it.id == UsageMetricPreferences.CLAUDE_FIVE_HOUR ||
            it.id == UsageMetricPreferences.CLAUDE_SEVEN_DAY
    }
    val claudeDisplayOptions = metricOptions.filter { it.percentUsed != null }
        .ifEmpty { metricOptions }
    val selectedClaudeOrbitCenterMetric = UsageMetricPreferences.resolvedMetric(
        storedID = settings.claudeWidgetOrbitCenterMetric,
        fallbackID = UsageMetricPreferences.CLAUDE_FIVE_HOUR,
        available = claudeOrbitCenterOptions,
    )?.id
    val selectedClaudeDisplayMetric = UsageMetricPreferences.resolvedMetric(
        storedID = settings.claudeWidgetDisplayMetric,
        fallbackID = UsageMetricPreferences.CLAUDE_FIVE_HOUR,
        available = claudeDisplayOptions,
    )?.id

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    pendingUnlink?.let { device ->
        AlertDialog(
            onDismissRequest = { pendingUnlink = null },
            title = { Text("Unlink ${device.desktopName}?") },
            text = {
                Text(
                    "Android will forget this Mac and drop its cached snapshot. If the Mac is reachable, it will also remove this phone.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.unlinkMac(device.desktopID, device.desktopName)
                        pendingUnlink = null
                    },
                ) { Text("Unlink Mac") }
            },
            dismissButton = {
                TextButton(onClick = { pendingUnlink = null }) { Text("Cancel") }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 16.dp) {
                SettingsTab.entries.forEachIndexed { index, tab ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = {
                            Icon(
                                tab.icon,
                                contentDescription = tab.title,
                            )
                        },
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Spacer(modifier = Modifier.height(8.dp))
                when (SettingsTab.entries[selectedTab]) {
                    SettingsTab.General -> {
                        Text("Polling Interval", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "The open app pulls the Mac snapshot every 60 seconds. Background refresh is every 15 minutes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SettingsStore.POLLING_OPTIONS.forEach { mins ->
                                FilterChip(
                                    selected = settings.pollingMinutes == mins,
                                    onClick = { viewModel.setPollingMinutes(mins) },
                                    label = { Text(if (mins == 60) "1h" else "${mins}m") },
                                )
                            }
                        }

                        HorizontalDivider()
                        Text("About", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Version ${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    SettingsTab.Appearance -> {
                        Text("Provider Details", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Bars, capsule, or orbit visualization in the provider detail section and widgets.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DetailVisualizationStyle.entries.forEach { style ->
                                FilterChip(
                                    selected = settings.detailStyle == style,
                                    onClick = { viewModel.setDetailStyle(style) },
                                    label = { Text(style.displayName) },
                                )
                            }
                        }

                        HorizontalDivider()
                        Text("Usage Display", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Fill shows what you have used: bars grow and the headline reads \"31% used\". Drain shows what is left: bars shrink and the headline reads \"69% left\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            UsageFillMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = settings.fillMode == mode,
                                    onClick = { viewModel.setFillMode(mode) },
                                    label = { Text(mode.displayName) },
                                )
                            }
                        }

                        HorizontalDivider()
                        Text("Usage Text Size", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Large / Comfortable use a 2-column overview so every provider stays readable.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            UsageTextSize.entries.forEach { size ->
                                FilterChip(
                                    selected = settings.textSize == size,
                                    onClick = { viewModel.setTextSize(size) },
                                    label = { Text(size.displayName) },
                                )
                            }
                        }

                        HorizontalDivider()
                        Text("Provider Widget", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Choose which provider the smaller home-screen widget focuses on.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            UsageProvider.entries.filter {
                                it in visibleProviders(snapshot.providers) || it == settings.widgetProvider
                            }.forEach { provider ->
                                FilterChip(
                                    selected = settings.widgetProvider == provider,
                                    onClick = { viewModel.setWidgetProvider(provider) },
                                    label = { Text(provider.shortName) },
                                )
                            }
                        }

                        HorizontalDivider()
                        Text("Primary Stat", style = MaterialTheme.typography.titleMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            metricOptions.forEach { metric ->
                                FilterChip(
                                    selected = selectedPrimaryMetric == metric.id,
                                    onClick = { viewModel.setPrimaryMetric(metric.id) },
                                    label = { Text(metric.label) },
                                )
                            }
                        }

                        if (metricOptions.size > 1) {
                            HorizontalDivider()
                            Text("Secondary Stat", style = MaterialTheme.typography.titleMedium)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                metricOptions
                                    .filter { it.id != selectedPrimaryMetric }
                                    .forEach { metric ->
                                        FilterChip(
                                            selected = selectedSecondaryMetric == metric.id,
                                            onClick = { viewModel.setSecondaryMetric(metric.id) },
                                            label = { Text(metric.label) },
                                        )
                                    }
                            }
                        }
                        Text(
                            "These stats drive the preferred provider’s overview card, detail chart orbits, and widget rings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        if (settings.widgetProvider == UsageProvider.CLAUDE) {
                            HorizontalDivider()
                            Text(
                                "Claude Widget Orbit Center",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                "Choose which Claude reset countdown appears in the center of widget orbits.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                claudeOrbitCenterOptions.forEach { metric ->
                                    FilterChip(
                                        selected = selectedClaudeOrbitCenterMetric == metric.id,
                                        onClick = {
                                            viewModel.setClaudeWidgetOrbitCenterMetric(metric.id)
                                        },
                                        label = { Text(metric.label) },
                                    )
                                }
                            }

                            HorizontalDivider()
                            Text(
                                "Claude Widget Percentage",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                "Choose which Claude usage percentage appears beneath its widget orbit.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                claudeDisplayOptions.forEach { metric ->
                                    FilterChip(
                                        selected = selectedClaudeDisplayMetric == metric.id,
                                        onClick = {
                                            viewModel.setClaudeWidgetDisplayMetric(metric.id)
                                        },
                                        label = { Text(metric.label) },
                                    )
                                }
                            }
                        }
                    }

                    SettingsTab.Notifications -> {
                        Text(
                            "Thresholds appear for providers configured on the Mac. 0% means Off.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        if (
                            !claudeConnected && !openAIConnected && !grokConnected &&
                            !antigravityConnected && !elevenConnected && !veniceConnected
                        ) {
                            Text(
                                "Pair with your Mac and wait for a snapshot. Thresholds show up once a provider is configured there.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        if (claudeConnected) {
                            Text("Claude", style = MaterialTheme.typography.titleMedium)
                            ThresholdSlider(
                                "Session usage",
                                settings.claudeSessionThreshold,
                                viewModel::setClaudeSessionThreshold,
                            )
                            ThresholdSlider(
                                "Seven-day usage",
                                settings.claudeSevenDayThreshold,
                                viewModel::setClaudeSevenDayThreshold,
                            )
                            ThresholdSlider(
                                "Fable usage",
                                settings.claudeFableThreshold,
                                viewModel::setClaudeFableThreshold,
                            )
                        }

                        if (openAIConnected) {
                            if (claudeConnected) HorizontalDivider()
                            Text("Codex", style = MaterialTheme.typography.titleMedium)
                            ThresholdSlider(
                                "Weekly usage limits",
                                settings.openAIWeeklyThreshold,
                                viewModel::setOpenAIWeeklyThreshold,
                            )
                            ThresholdSlider(
                                "Reset credits (remaining count)",
                                settings.openAIResetCreditsThreshold,
                                viewModel::setOpenAIResetCreditsThreshold,
                            )
                        }

                        if (grokConnected) {
                            if (claudeConnected || openAIConnected) HorizontalDivider()
                            Text("Grok Build", style = MaterialTheme.typography.titleMedium)
                            ThresholdSlider(
                                "Weekly limit",
                                settings.grokWeeklyThreshold,
                                viewModel::setGrokWeeklyThreshold,
                            )
                        }

                        if (antigravityConnected) {
                            if (claudeConnected || openAIConnected || grokConnected) {
                                HorizontalDivider()
                            }
                            Text("Antigravity", style = MaterialTheme.typography.titleMedium)
                            ThresholdSlider(
                                "Gemini (5 hour)",
                                settings.antigravityGeminiSessionThreshold,
                                viewModel::setAntigravityGeminiSessionThreshold,
                            )
                            ThresholdSlider(
                                "Gemini (7 day)",
                                settings.antigravityGeminiWeeklyThreshold,
                                viewModel::setAntigravityGeminiWeeklyThreshold,
                            )
                            ThresholdSlider(
                                "Claude and GPT (5 hour)",
                                settings.antigravityClaudeGPTSessionThreshold,
                                viewModel::setAntigravityClaudeGPTSessionThreshold,
                            )
                            ThresholdSlider(
                                "Claude and GPT (7 day)",
                                settings.antigravityClaudeGPTWeeklyThreshold,
                                viewModel::setAntigravityClaudeGPTWeeklyThreshold,
                            )
                        }
                    }

                    SettingsTab.Devices -> {
                        Icon(
                            Icons.Outlined.Devices,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text("Pair with your Mac", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "On the Mac, open Settings → Devices → Add Device, then scan the QR code here. The phone shows the Mac’s usage snapshot over the tailnet. Provider logins stay on the Mac.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = {
                                scanner?.startScan()
                                    ?.addOnSuccessListener { barcode ->
                                        barcode.rawValue?.let(viewModel::startDevicePairing)
                                    }
                                    ?.addOnFailureListener {
                                        viewModel.showMessage(
                                            it.message ?: "Could not scan the QR code.",
                                        )
                                    }
                            },
                            enabled = scanner != null && !devicePairing.isPairing,
                        ) {
                            Text("Scan QR Code")
                        }
                        if (devicePairing.isPairing) {
                            HorizontalDivider()
                            CircularProgressIndicator()
                            devicePairing.desktopName?.let {
                                Text("Waiting for approval on $it")
                            }
                            devicePairing.confirmationCode?.let { code ->
                                Text(
                                    "Confirm this code matches the Mac:",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    "${code.take(3)} ${code.takeLast(3)}",
                                    style = MaterialTheme.typography.headlineMedium,
                                )
                            }
                            TextButton(onClick = viewModel::cancelDevicePairing) {
                                Text("Cancel Pairing")
                            }
                        }
                        Text(
                            "Only scan a code you just generated on a Mac you trust. Codes expire after 10 minutes.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        HorizontalDivider()
                        Text("Trusted Macs", style = MaterialTheme.typography.titleMedium)
                        if (trustedDevices.isEmpty()) {
                            Text(
                                "No Macs are paired yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            trustedDevices.forEach { device ->
                                val action = deviceActions[device.desktopID]
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                device.desktopName,
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                            Text(
                                                "Paired",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                        Text(
                                            "Last successful contact: ${formatDeviceTime(device.lastCheckedAtEpochMs)}",
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                        Text(
                                            "Last settings sync: ${formatDeviceTime(device.lastSettingsSyncAtEpochMs)}",
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                        action?.message?.let { status ->
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                if (
                                                    action.phase == DeviceActionPhase.CHECKING ||
                                                    action.phase == DeviceActionPhase.UNLINKING
                                                ) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(18.dp),
                                                        strokeWidth = 2.dp,
                                                    )
                                                }
                                                Text(
                                                    status,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = when (action.phase) {
                                                        DeviceActionPhase.ERROR ->
                                                            MaterialTheme.colorScheme.error
                                                        DeviceActionPhase.SUCCESS ->
                                                            MaterialTheme.colorScheme.primary
                                                        else ->
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                )
                                            }
                                        }
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Button(
                                                onClick = {
                                                    viewModel.checkForSync(
                                                        device.desktopID,
                                                        device.desktopName,
                                                    )
                                                },
                                                enabled = action?.phase !in setOf(
                                                    DeviceActionPhase.CHECKING,
                                                    DeviceActionPhase.UNLINKING,
                                                ),
                                            ) { Text("Check for Sync") }
                                            OutlinedButton(
                                                onClick = { pendingUnlink = device },
                                                enabled = action?.phase !in setOf(
                                                    DeviceActionPhase.CHECKING,
                                                    DeviceActionPhase.UNLINKING,
                                                ),
                                            ) { Text("Unlink Mac") }
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider()
                        Text("Lost device?", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Removing a phone on the Mac queues a wipe. The next check forgets this Mac and clears the cached snapshot.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

private val deviceTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

private fun formatDeviceTime(epochMs: Long?): String {
    if (epochMs == null) return "Never"
    return deviceTimeFormatter.format(
        Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()),
    )
}
