import SwiftUI

struct PopoverView: View {
    @ObservedObject var service: UsageService
    @ObservedObject var historyService: UsageHistoryService
    @ObservedObject var notificationService: NotificationService
    @ObservedObject var appUpdater: AppUpdater
    @ObservedObject var connectedService: ConnectedUsageService
    @AppStorage("setupComplete") private var setupComplete = false
    @AppStorage(UsagePresentationDefaults.detailStyleKey)
    private var detailStyleRaw = UsagePresentationDefaults.detailStyle.rawValue
    @AppStorage(UsagePresentationDefaults.textSizeKey)
    private var usageTextSizeRaw = UsagePresentationDefaults.textSize.rawValue
    @AppStorage(UsagePresentationDefaults.fillModeKey)
    private var fillModeRaw = UsagePresentationDefaults.fillMode.rawValue
    @State private var selectedProvider: UsageProvider = .claude
    @State private var detailContentHeight: CGFloat = 0
    @State private var overviewHeight: CGFloat = 0
    /// Presented from the popover root so an outside click that dismisses the
    /// MenuBarExtra cannot leave a pending confirm dialog for the next open.
    @State private var isConfirmingReset = false

    private static let maxHeight: CGFloat = 720
    private static let maxDetailHeight: CGFloat = 460
    /// Title, divider, footer, spacing and padding at the largest text size.
    private static let chromeHeight: CGFloat = 165

    /// The details scroll in whatever the provider cards leave, so the title and footer always fit.
    private var detailHeight: CGFloat {
        let available = Self.maxHeight - Self.chromeHeight - overviewHeight
        return min(max(detailContentHeight, 1), Self.maxDetailHeight, max(available, 160))
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if !setupComplete && !service.isAuthenticated {
                SetupView(
                    service: service,
                    notificationService: notificationService,
                    connectedService: connectedService,
                    onComplete: { setupComplete = true }
                )
            } else {
                HStack {
                    Text("AI Usage")
                        .usageFont(.pageTitle)
                    Spacer()
                    Text("Overview")
                        .usageFont(.sectionEyebrow)
                        .foregroundStyle(.tertiary)
                        .textCase(.uppercase)
                        .tracking(0.5)
                }

                ProviderOverview(
                    service: service,
                    connectedService: connectedService,
                    selectedProvider: $selectedProvider,
                    textSize: usageTextSize
                )
                .background(
                    GeometryReader { proxy in
                        Color.clear.preference(
                            key: OverviewHeightKey.self,
                            value: proxy.size.height
                        )
                    }
                )
                .onPreferenceChange(OverviewHeightKey.self) { overviewHeight = $0 }

                Divider()

                ScrollView {
                    VStack(alignment: .leading, spacing: 10) {
                        switch selectedProvider {
                        case .claude:
                            claudeView
                        case .openAI:
                            OpenAIUsageView(
                                service: connectedService,
                                style: detailStyle,
                                metrics: presentationMetrics(for: .openAI)
                                    + UsagePresentationMetrics.openAIAdditionalLimitMetrics(
                                        usage: connectedService.openAIUsage
                                    ),
                                isConfirmingReset: $isConfirmingReset
                            )
                        case .grok:
                            T3CodeUsageView(
                                source: .grok,
                                usage: connectedService.t3CodeUsage[.grok],
                                style: detailStyle,
                                metrics: presentationMetrics(for: .grok)
                            )
                        case .antigravity:
                            T3CodeUsageView(
                                source: .antigravity,
                                usage: connectedService.t3CodeUsage[.antigravity],
                                style: detailStyle,
                                metrics: presentationMetrics(for: .antigravity)
                            )
                        case .elevenLabs:
                            ElevenLabsUsageView(
                                service: connectedService,
                                style: detailStyle,
                                metrics: presentationMetrics(for: .elevenLabs)
                            )
                        case .venice:
                            VeniceUsageView(service: connectedService)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(
                        GeometryReader { proxy in
                            Color.clear.preference(
                                key: DetailContentHeightKey.self,
                                value: proxy.size.height
                            )
                        }
                    )
                }
                .scrollIndicators(.automatic)
                .onPreferenceChange(DetailContentHeightKey.self) { detailContentHeight = $0 }
                // MenuBarExtra's window measures content at its minimum size, and a
                // ScrollView's minimum height is 0 — an explicit height keeps it from
                // collapsing while still scrolling once content exceeds the cap.
                .frame(height: detailHeight)

                footer
            }
        }
        .padding()
        .frame(width: 390)
        .frame(maxHeight: Self.maxHeight)
        .environment(\.usageTextSize, usageTextSize)
        .environment(\.usageFillMode, usageFillMode)
        .dynamicTypeSize(usageTextSize.dynamicTypeSize)
        .onAppear {
            // Refresh when any provider's last update is older than that service's
            // effective polling interval (doubled in Low Power Mode). Polling options
            // are all >= 5 minutes, so this also sits above the app's 2-minute refresh
            // throttle (RefreshRequestListener).
            Task {
                async let claude: Void = service.refreshIfStale(
                    olderThan: service.effectivePollingInterval
                )
                async let connected: Void = connectedService.refreshIfStale(
                    olderThan: connectedService.effectivePollingInterval
                )
                _ = await (claude, connected)
            }
        }
        .onChange(of: connectedService.isElevenLabsConfigured) { _, isConfigured in
            if !isConfigured && selectedProvider == .elevenLabs {
                selectedProvider = .claude
            }
        }
        .onChange(of: connectedService.isVeniceConfigured) { _, isConfigured in
            if !isConfigured && selectedProvider == .venice {
                selectedProvider = .claude
            }
        }
        .onChange(of: connectedService.t3CodeUsage) {
            if !connectedService.hasSource(for: selectedProvider) {
                selectedProvider = .claude
            }
        }
        .confirmationDialog(
            "Use a reset credit?",
            isPresented: $isConfirmingReset,
            titleVisibility: .visible
        ) {
            Button("Use credit", role: .destructive) {
                Task { await connectedService.redeemNextResetCredit() }
            }
            .accessibilityLabel("Use credit")
            Button("Cancel", role: .cancel) {}
            .accessibilityLabel("Cancel")
        } message: {
            Text(
                "This redeems one credit on your account and clears the current rate-limit windows. It cannot be undone."
            )
        }
        .onDisappear {
            isConfirmingReset = false
        }
    }

    @ViewBuilder
    private var claudeView: some View {
        ProviderHeader(provider: .claude)

        if service.isAuthenticated {
            let metrics = presentationMetrics(for: .claude)
            let summaryMetrics = UsagePresentationMetrics.detailPair(
                for: .claude,
                available: metrics
            )
            DetailUsageVisualization(
                style: detailStyle,
                metrics: summaryMetrics
            )

            ForEach(remainingMetrics(metrics, excluding: summaryMetrics)) { metric in
                if metric.id != UsagePresentationMetrics.claudeExtraID {
                    UsageMetricRow(metric: metric)
                }
            }

            PaceLegend(metrics: metrics)

            if let extra = service.usage?.extraUsage,
               extra.usedCredits != nil || extra.monthlyLimit != nil {
                ExtraUsageRow(extra: extra)
            }

            if let plan = UsageDetailRows.claudePlanLine(
                planLabel: service.profile?.planLabel,
                subscriptionStatus: service.profile?.organization?.subscriptionStatus
            ) {
                providerDetailRow(plan)
            }

            DisclosureGroup("Usage history") {
                UsageChartView(historyService: historyService)
                    .padding(.top, 4)
            }
            .usageFont(.supporting)
        } else {
            if service.isAwaitingCode {
                CodeEntryView(service: service)
            } else {
                Text("Connect Claude to view account limits.")
                    .usageFont(.supporting)
                    .foregroundStyle(.secondary)

                Button("Sign in with Claude") {
                    service.startOAuthFlow()
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
            }
        }

        if let error = service.lastError {
            Label(error, systemImage: "exclamationmark.triangle")
                .foregroundStyle(.red)
                .usageFont(.supporting)
        }
    }

    private var footer: some View {
        VStack(alignment: .leading, spacing: 6) {
            Divider()

            if let updaterError = appUpdater.lastError {
                Label(updaterError, systemImage: "arrow.triangle.2.circlepath.circle")
                    .foregroundStyle(.red)
                    .font(.caption)
            }

            HStack(spacing: 12) {
                if let latestUpdated {
                    Text("Updated \(latestUpdated, style: .relative) ago")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
                Spacer()
            }

            HStack(spacing: 12) {
                settingsButton
                Spacer()
                Button("Refresh") {
                    Task {
                        async let claude: Void = service.isAuthenticated
                            ? service.fetchUsage()
                            : ()
                        async let connected: Void = connectedService.fetchAll()
                        _ = await (claude, connected)
                    }
                }
                .buttonStyle(.borderless)
                .font(.caption)
                if appUpdater.isConfigured {
                    Button("Check for Updates…") {
                        appUpdater.checkForUpdates()
                    }
                    .buttonStyle(.borderless)
                    .font(.caption)
                    .disabled(!appUpdater.canCheckForUpdates)
                }
                Button("Quit") { NSApplication.shared.terminate(nil) }
                    .buttonStyle(.borderless)
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
    }

    private var latestUpdated: Date? {
        [
            service.lastUpdated,
            connectedService.openAILastUpdated,
            connectedService.elevenLabsLastUpdated,
            connectedService.veniceLastUpdated
        ]
        .compactMap { $0 }
        .max()
    }

    private var detailStyle: DetailVisualizationStyle {
        DetailVisualizationStyle(rawValue: detailStyleRaw)
            ?? UsagePresentationDefaults.detailStyle
    }

    private var usageTextSize: UsageTextSize {
        UsageTextSize(rawValue: usageTextSizeRaw)
            ?? UsagePresentationDefaults.textSize
    }

    private var usageFillMode: UsageFillMode {
        UsageFillMode(rawValue: fillModeRaw)
            ?? UsagePresentationDefaults.fillMode
    }

    private func presentationMetrics(
        for provider: UsageProvider
    ) -> [UsagePresentationMetric] {
        UsagePresentationMetrics.metrics(
            for: provider,
            claude: service,
            connectedService: connectedService
        )
    }

    private func remainingMetrics(
        _ metrics: [UsagePresentationMetric],
        excluding summary: [UsagePresentationMetric]
    ) -> [UsagePresentationMetric] {
        let summaryIDs = Set(summary.map(\.id))
        return metrics.filter { !summaryIDs.contains($0.id) }
    }

    private var settingsButton: some View {
        SettingsLink {
            Text("Settings…")
        }
        .buttonStyle(.borderless)
        .font(.caption)
    }
}

private struct DetailContentHeightKey: PreferenceKey {
    static var defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) {
        value = max(value, nextValue())
    }
}

private struct OverviewHeightKey: PreferenceKey {
    static var defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) {
        value = max(value, nextValue())
    }
}

private struct ProviderSummary {
    let provider: UsageProvider
    let isConfigured: Bool
    let metrics: [UsagePresentationMetric]
    let error: String?
    /// Set for the providers read from T3 Code; nil for the ones this app fetches itself.
    var t3CodeUsage: T3CodeUsage?
}

private struct ProviderOverview: View {
    @ObservedObject var service: UsageService
    @ObservedObject var connectedService: ConnectedUsageService
    @Binding var selectedProvider: UsageProvider
    let textSize: UsageTextSize

    var body: some View {
        LazyVGrid(
            columns: Array(
                repeating: GridItem(.flexible(minimum: 0), spacing: 7),
                count: overviewColumnCount
            ),
            spacing: 7
        ) {
            ForEach(summaries, id: \.provider) { summary in
                ProviderSummaryCard(
                    summary: summary,
                    isSelected: selectedProvider == summary.provider
                ) {
                    withAnimation(.easeOut(duration: 0.16)) {
                        selectedProvider = summary.provider
                    }
                }
            }
        }
    }

    private var summaries: [ProviderSummary] {
        var values = [
            ProviderSummary(
                provider: .claude,
                isConfigured: service.isAuthenticated,
                metrics: summaryMetrics(for: .claude),
                error: service.lastError
            ),
            ProviderSummary(
                provider: .openAI,
                isConfigured: connectedService.isOpenAIConfigured,
                metrics: summaryMetrics(for: .openAI),
                error: connectedService.openAIError
            )
        ]
        values += T3CodeProvider.allCases.compactMap { source in
            guard let usage = connectedService.t3CodeUsage[source] else { return nil }
            return ProviderSummary(
                provider: source.provider,
                isConfigured: true,
                metrics: summaryMetrics(for: source.provider),
                error: nil,
                t3CodeUsage: usage
            )
        }
        if connectedService.isElevenLabsConfigured {
            values.append(
                ProviderSummary(
                    provider: .elevenLabs,
                    isConfigured: true,
                    metrics: summaryMetrics(for: .elevenLabs),
                    error: connectedService.elevenLabsError
                )
            )
        }
        if connectedService.isVeniceConfigured {
            values.append(
                ProviderSummary(
                    provider: .venice,
                    isConfigured: true,
                    metrics: summaryMetrics(for: .venice),
                    error: connectedService.veniceError
                )
            )
        }
        return values
    }

    private var overviewColumnCount: Int {
        if textSize == .large || summaries.count == 2 || summaries.count == 4 {
            return 2
        }
        return textSize.overviewColumnCount
    }

    private func summaryMetrics(
        for provider: UsageProvider
    ) -> [UsagePresentationMetric] {
        let available = UsagePresentationMetrics.metrics(
            for: provider,
            claude: service,
            connectedService: connectedService
        )
        return UsagePresentationMetrics.detailPair(
            for: provider,
            available: available
        )
    }
}

private struct ProviderSummaryCard: View {
    let summary: ProviderSummary
    let isSelected: Bool
    let action: () -> Void
    @Environment(\.usageFillMode) private var fillMode

    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 5) {
                    Image(systemName: summary.provider.systemImage)
                        .usageFont(.overviewTitle)
                        .foregroundStyle(isSelected ? Color.accentColor : .secondary)
                    Text(summary.provider.shortName)
                        .usageFont(.overviewTitle)
                        .lineLimit(1)
                    Spacer(minLength: 0)
                }

                if !summary.isConfigured {
                    statusLabel("Connect", color: .secondary)
                } else if summary.metrics.allSatisfy({ !$0.hasDisplayValue }) {
                    if case .unknown? = summary.t3CodeUsage {
                        statusLabel("Unknown", color: .secondary)
                    } else if summary.metrics.contains(where: { $0.note != nil }) {
                        statusLabel("Window reset", color: .secondary)
                    } else if summary.error != nil {
                        statusLabel("Check account", color: .red)
                    } else {
                        statusLabel("Loading…", color: .secondary)
                    }
                } else {
                    OverviewMetricRows(metrics: summary.metrics)
                }

                if case .known(let checkedAt, _)? = summary.t3CodeUsage {
                    TimelineView(.periodic(from: .now, by: 60)) { context in
                        Text(UsageDetailRows.t3CodeAge(checkedAt: checkedAt, now: context.date))
                            .usageFont(.supporting)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                            .frame(maxWidth: .infinity)
                    }
                }
            }
            .padding(8)
            .frame(maxWidth: .infinity, minHeight: 72, maxHeight: .infinity, alignment: .topLeading)
            .background(
                RoundedRectangle(cornerRadius: 8, style: .continuous)
                    .fill(isSelected ? Color.accentColor.opacity(0.11) : Color.primary.opacity(0.045))
            )
            .overlay(
                RoundedRectangle(cornerRadius: 8, style: .continuous)
                    .stroke(
                        isSelected ? Color.accentColor.opacity(0.75) : Color.primary.opacity(0.09),
                        lineWidth: isSelected ? 1.25 : 1
                    )
            )
            .contentShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(summaryAccessibilityLabel)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }

    private func statusLabel(_ text: String, color: Color) -> some View {
        HStack(spacing: 5) {
            Circle()
                .fill(color)
                .frame(width: 5, height: 5)
            Text(text)
                .usageFont(.overviewLabel)
                .foregroundStyle(color)
                .lineLimit(1)
        }
        .frame(height: 27, alignment: .center)
    }

    private var summaryAccessibilityLabel: String {
        let values = summary.metrics
            .map { "\($0.label(mode: fillMode)) \($0.accessibilityValue(mode: fillMode))" }
            .joined(separator: ", ")
        return values.isEmpty
            ? "\(summary.provider.shortName) usage details"
            : "\(summary.provider.shortName), \(values)"
    }
}

/// One full-width row per window. Side by side in a 100-point card, the numbers and bars were
/// too small to read and longer values were cut off.
private struct OverviewMetricRows: View {
    let metrics: [UsagePresentationMetric]

    var body: some View {
        VStack(spacing: 7) {
            ForEach(metrics.prefix(2)) { metric in
                OverviewMetricRow(metric: metric)
            }
        }
    }
}

private struct OverviewMetricRow: View {
    let metric: UsagePresentationMetric
    @Environment(\.usageFillMode) private var fillMode
    private let barHeight: CGFloat = 5

    var body: some View {
        if let stateLine = metric.stateLine {
            Text(stateLine)
                .usageFont(.overviewLabel)
                .foregroundStyle(.secondary)
                .lineLimit(2)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
        } else {
            valueRow
        }
    }

    private var valueRow: some View {
        VStack(spacing: 3) {
            HStack(alignment: .firstTextBaseline, spacing: 4) {
                Text(metric.shortLabel(mode: fillMode))
                    .usageFont(.overviewLabel)
                    .foregroundStyle(.secondary)
                Spacer(minLength: 0)
                Text(metric.compactValueText(mode: fillMode))
                    .usageFont(.overviewMetric)
                    .monospacedDigit()
            }
            .lineLimit(1)
            .minimumScaleFactor(0.85)

            // A count has no share to draw, so it gets no bar.
            if let used = metric.normalizedProgress {
                let drawn = metric.displayedProgress(mode: fillMode) ?? used
                GeometryReader { proxy in
                    ZStack(alignment: .leading) {
                        Capsule()
                            .fill(Color.primary.opacity(0.18))
                        if drawn > 0 {
                            Capsule()
                                .fill(colorForPct(used))
                                .frame(width: max(barHeight, proxy.size.width * drawn))
                        }
                    }
                }
                .frame(height: barHeight)
            }
        }
    }
}

private struct DetailUsageVisualization: View {
    let style: DetailVisualizationStyle
    let metrics: [UsagePresentationMetric]

    @ViewBuilder
    var body: some View {
        switch style {
        case .bars:
            ForEach(metrics) { metric in
                UsageMetricRow(metric: metric)
            }
        case .capsule:
            DetailMetricCapsule(metrics: metrics)
        case .orbit:
            UsageOrbitView(metrics: metrics)
        }
    }
}

/// The pace glyph next to a headline (arrow up, dash, arrow down) with a plain-words tooltip.
/// Hidden from accessibility because the row's accessibility value already speaks the pace.
private struct PaceGlyph: View {
    let metric: UsagePresentationMetric
    let now: Date

    var body: some View {
        if let paceImage = metric.paceSystemImage(now: now) {
            Image(systemName: paceImage)
                .foregroundStyle(.secondary)
                .accessibilityHidden(true)
                .modifier(OptionalHelpModifier(text: metric.paceHelpText(now: now)))
        }
    }
}

/// One-line key for the pace glyphs, shown under a provider's details when any window has a pace.
private struct PaceLegend: View {
    let metrics: [UsagePresentationMetric]

    var body: some View {
        if metrics.contains(where: { $0.pace() != nil }) {
            legend
        }
    }

    private var legend: some View {
        HStack(spacing: 10) {
            legendItem("arrow.up.right", "ahead of pace")
            legendItem("minus", "on pace")
            legendItem("arrow.down.right", "under pace")
        }
        .usageFont(.supporting)
        .foregroundStyle(.secondary)
        .help("Pace compares the share of quota used with the share of the window elapsed. Ahead means used is more than 5 points above elapsed; under means more than 5 points below.")
    }

    private func legendItem(_ systemImage: String, _ text: String) -> some View {
        HStack(spacing: 3) {
            Image(systemName: systemImage)
            Text(text)
        }
    }
}

private struct UsageMetricRow: View {
    let metric: UsagePresentationMetric
    @Environment(\.usageFillMode) private var fillMode

    var body: some View {
        TimelineView(.periodic(from: .now, by: 60)) { context in
            metricContent(now: context.date)
        }
    }

    private func metricContent(now: Date) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 4) {
                Text(metric.label(mode: fillMode))
                    .usageFont(.metric)
                Spacer(minLength: 4)
                PaceGlyph(metric: metric, now: now)
                    .usageFont(.supporting)
                Text(headlineText)
                    .usageFont(.metric)
                    .monospacedDigit()
            }

            if let progress = metric.normalizedProgress {
                PaceUsageBar(
                    usedShare: progress,
                    elapsedShare: metric.elapsedShare(now: now),
                    fillMode: fillMode,
                    showsRestoreHatch: metric.geometry?.resetsAt != nil,
                    tint: colorForPct(progress),
                    resetHelp: absoluteResetHelp
                )
            }

            if let restores = metric.restoresLine(now: now) {
                Text(restores)
                    .usageFont(.supporting)
                    .foregroundStyle(.secondary)
            } else if let note = metric.note {
                Text(note)
                    .usageFont(.supporting)
                    .foregroundStyle(.secondary)
            } else if metric.showsLegacyResetLine, let resetDate = metric.resetDate {
                Text("Resets \(resetDate, style: .relative)")
                    .usageFont(.supporting)
                    .foregroundStyle(.secondary)
            } else if metric.count != nil {
                Text("Available")
                    .usageFont(.supporting)
                    .foregroundStyle(.secondary)
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityValue(metric.popoverAccessibilityValue(mode: fillMode, now: now))
    }

    private var headlineText: String {
        metric.headlineText(mode: fillMode) ?? metric.valueText
    }

    private var absoluteResetHelp: String? {
        guard let resetDate = metric.resetDate else { return nil }
        return resetDate.formatted(date: .abbreviated, time: .shortened)
    }
}

/// Used or remaining fill with an optional elapsed hairline and a hatched restore region.
private struct PaceUsageBar: View {
    let usedShare: Double
    let elapsedShare: Double?
    let fillMode: UsageFillMode
    let showsRestoreHatch: Bool
    let tint: Color
    let resetHelp: String?

    var body: some View {
        GeometryReader { proxy in
            let width = proxy.size.width
            let height = proxy.size.height
            let drawnWidth = fillMode.drawnShare(used: usedShare) * width
            ZStack(alignment: .leading) {
                Capsule()
                    .fill(Color.primary.opacity(0.10))

                Capsule()
                    .fill(tint)
                    .frame(width: drawnWidth)

                if showsRestoreHatch {
                    switch fillMode {
                    case .fill:
                        if drawnWidth > 0 {
                            HatchedBarOverlay()
                                .frame(width: drawnWidth, height: height)
                                .clipShape(Capsule())
                                .allowsHitTesting(false)
                        }
                    case .drain:
                        let hatchWidth = width - drawnWidth
                        if hatchWidth > 0 {
                            HatchedBarOverlay()
                                .frame(width: hatchWidth, height: height)
                                .offset(x: drawnWidth)
                                .allowsHitTesting(false)
                        }
                    }
                }

                if let elapsedShare {
                    let rawX = fillMode.hairlinePosition(elapsed: elapsedShare) * width
                    let x = min(max(rawX, 0.5), max(0.5, width - 1))
                    Rectangle()
                        .fill(Color.primary.opacity(0.85))
                        .frame(width: 1, height: height)
                        .offset(x: x - 0.5)
                        .allowsHitTesting(false)
                }
            }
            .clipShape(Capsule())
        }
        .frame(height: 6)
        .modifier(OptionalHelpModifier(text: resetHelp))
    }
}

private struct OptionalHelpModifier: ViewModifier {
    let text: String?

    func body(content: Content) -> some View {
        if let text, !text.isEmpty {
            content.help(text)
        } else {
            content
        }
    }
}

private struct HatchedBarOverlay: View {
    var body: some View {
        Canvas { context, size in
            let spacing: CGFloat = 3.5
            var x: CGFloat = -size.height
            while x < size.width + size.height {
                var path = Path()
                path.move(to: CGPoint(x: x, y: size.height))
                path.addLine(to: CGPoint(x: x + size.height, y: 0))
                context.stroke(
                    path,
                    with: .color(Color.primary.opacity(0.28)),
                    lineWidth: 1
                )
                x += spacing
            }
        }
        .opacity(0.9)
    }
}

private struct DetailMetricCapsule: View {
    let metrics: [UsagePresentationMetric]

    var body: some View {
        HStack(spacing: 0) {
            ForEach(Array(normalizedMetrics.enumerated()), id: \.offset) { index, metric in
                DetailMetricCapsuleCell(metric: metric)
                if index < normalizedMetrics.count - 1 {
                    Rectangle()
                        .fill(Color.primary.opacity(0.14))
                        .frame(width: 1, height: 34)
                }
            }
        }
        .padding(.vertical, 7)
        .frame(minHeight: 52)
        .background(Color.primary.opacity(0.045), in: Capsule())
        .overlay(
            Capsule()
                .stroke(Color.primary.opacity(0.12), lineWidth: 1)
        )
        .clipShape(Capsule())
        .accessibilityElement(children: .combine)
    }

    private var normalizedMetrics: [UsagePresentationMetric?] {
        // One window fills the capsule; only an empty provider shows placeholders.
        metrics.isEmpty ? [nil, nil] : Array(metrics.prefix(2))
    }
}

private struct DetailMetricCapsuleCell: View {
    let metric: UsagePresentationMetric?
    @Environment(\.usageFillMode) private var fillMode

    var body: some View {
        TimelineView(.periodic(from: .now, by: 60)) { context in
            cellContent(now: context.date)
        }
    }

    private func headline(_ label: String, now: Date) -> some View {
        HStack(spacing: 4) {
            Text(label)
                .lineLimit(1)
            Spacer(minLength: 4)
            if let metric {
                PaceGlyph(metric: metric, now: now)
            }
            Text(metric?.headlineText(mode: fillMode) ?? metric?.valueText ?? "—")
                .monospacedDigit()
        }
    }

    private func cellContent(now: Date) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            // Half a capsule can't hold "Gemini (5 hour)", and cutting it off hides which window it is.
            ViewThatFits(in: .horizontal) {
                headline(metric?.label(mode: fillMode) ?? "Unavailable", now: now)
                headline(metric?.shortLabel(mode: fillMode) ?? "Unavailable", now: now)
            }
            .usageFont(.legend)

            if let progress = metric?.normalizedProgress {
                PaceUsageBar(
                    usedShare: progress,
                    elapsedShare: metric?.elapsedShare(now: now),
                    fillMode: fillMode,
                    showsRestoreHatch: metric?.geometry?.resetsAt != nil,
                    tint: colorForPct(progress),
                    resetHelp: metric?.resetDate?.formatted(date: .abbreviated, time: .shortened)
                )
            } else {
                Capsule()
                    .stroke(
                        Color.primary.opacity(0.18),
                        style: StrokeStyle(lineWidth: 1, dash: [3, 2])
                    )
                    .frame(height: 4)
            }

            if let restores = metric?.restoresLine(now: now) {
                Text(restores)
                    .usageFont(.supporting)
                    .foregroundStyle(.secondary)
            } else if let note = metric?.note {
                Text(note)
                    .usageFont(.supporting)
                    .foregroundStyle(.secondary)
            } else if let metric, metric.showsLegacyResetLine, let resetDate = metric.resetDate {
                Text("Resets \(resetDate, style: .relative)")
                    .usageFont(.supporting)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(.horizontal, 12)
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .combine)
        .accessibilityValue(metric?.popoverAccessibilityValue(mode: fillMode, now: now) ?? "Unavailable")
    }
}

private struct UsageOrbitView: View {
    let metrics: [UsagePresentationMetric]
    @Environment(\.usageFillMode) private var fillMode

    var body: some View {
        TimelineView(.periodic(from: .now, by: 60)) { context in
            HStack(spacing: 16) {
                orbit(now: context.date)
                legend(now: context.date)
            }
            .frame(maxWidth: .infinity, alignment: .center)
            .padding(.vertical, 2)
        }
    }

    private func orbit(now: Date) -> some View {
        let percentages = percentageMetrics
        let countdownMetric = percentages.first
        let countdown = UsagePresentationMetrics.countdownProgress(
            resetDate: countdownMetric?.resetDate,
            interval: countdownMetric?.resetInterval,
            now: now
        ) ?? 0
        let time = UsagePresentationMetrics.compactRemainingTime(
            until: countdownMetric?.resetDate,
            now: now
        ) ?? "—"

        return ZStack {
            if percentages.count > 1 {
                orbitRing(
                    metric: percentages[1],
                    color: .orange,
                    diameter: 112
                )
                orbitRing(
                    metric: percentages[0],
                    color: .blue,
                    diameter: 84
                )
            } else if let metric = percentages.first {
                orbitRing(
                    metric: metric,
                    color: metric.id == metrics.first?.id ? .blue : .orange,
                    diameter: 106
                )
            }

            ZStack {
                Circle()
                    .fill(Color.primary.opacity(0.08))

                GeometryReader { proxy in
                    VStack(spacing: 0) {
                        Spacer(minLength: 0)
                        Rectangle()
                            .fill(Color.accentColor)
                            .frame(height: proxy.size.height * countdown)
                    }
                }
                .clipShape(Circle())

                Text(time)
                    .usageFont(.orbitTime)
                    .monospacedDigit()
                    .foregroundStyle(Color.primary)
            }
            .frame(width: 58, height: 58)
        }
        .frame(width: 120, height: 120)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(orbitAccessibilityLabel(time: time, countdown: countdown, now: now))
    }

    private func orbitRing(
        metric: UsagePresentationMetric,
        color: Color,
        diameter: CGFloat
    ) -> some View {
        ZStack {
            Circle()
                .stroke(Color.primary.opacity(0.10), lineWidth: 8)
            Circle()
                .trim(from: 0, to: metric.displayedProgress(mode: fillMode) ?? 0)
                .stroke(color, style: StrokeStyle(lineWidth: 8, lineCap: .round))
                .rotationEffect(.degrees(-90))
        }
        .frame(width: diameter, height: diameter)
    }

    private func legend(now: Date) -> some View {
        VStack(alignment: .leading, spacing: 9) {
            ForEach(Array(metrics.prefix(2).enumerated()), id: \.element.id) { index, metric in
                HStack(spacing: 7) {
                    legendMark(for: metric, index: index)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(metric.label(mode: fillMode))
                            .usageFont(.legend)
                            .lineLimit(1)
                        HStack(spacing: 4) {
                            if !metric.isCount {
                                PaceGlyph(metric: metric, now: now)
                                    .usageFont(.supporting)
                            }
                            Text(metric.isCount
                                ? "\(metric.valueText) available"
                                : (metric.headlineText(mode: fillMode) ?? metric.valueText))
                                .usageFont(.legendEmphasized)
                                .monospacedDigit()
                        }
                        if let line = metric.restoresLine(now: now) ?? metric.note {
                            Text(line)
                                .usageFont(.supporting)
                                .foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    @ViewBuilder
    private func legendMark(
        for metric: UsagePresentationMetric,
        index: Int
    ) -> some View {
        if metric.isCount {
            Image(systemName: "arrow.counterclockwise.circle")
                .usageFont(.legend)
                .foregroundStyle(.secondary)
                .frame(width: 10)
        } else {
            Circle()
                .fill(index == 0 ? Color.blue : Color.orange)
                .frame(width: 8, height: 8)
        }
    }

    private var percentageMetrics: [UsagePresentationMetric] {
        metrics.filter { $0.normalizedProgress != nil }
    }

    private func orbitAccessibilityLabel(
        time: String,
        countdown: Double,
        now: Date
    ) -> String {
        let values = metrics.map { metric in
            "\(metric.label(mode: fillMode)) \(metric.popoverAccessibilityValue(mode: fillMode, now: now))"
        }
        .joined(separator: ", ")
        return "\(values), \(Int(round(countdown * 100))) percent of reset time remaining, \(time)"
    }
}

private struct ProviderHeader: View {
    let provider: UsageProvider

    var body: some View {
        HStack {
            Label(provider.settingsName, systemImage: provider.systemImage)
                .usageFont(.detailHeader)
            Spacer()
            if let usagePageURL = provider.usagePageURL {
                Link(destination: usagePageURL) {
                    HStack(spacing: 3) {
                        Text("Details")
                            .underline()
                        Image(systemName: "arrow.up.right")
                            .font(.system(size: 8, weight: .semibold))
                    }
                    .usageFont(.supporting)
                }
                .foregroundStyle(.secondary)
                .help("Open \(provider.settingsName) usage page")
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

private struct OpenAIUsageView: View {
    @ObservedObject var service: ConnectedUsageService
    let style: DetailVisualizationStyle
    let metrics: [UsagePresentationMetric]
    @Binding var isConfirmingReset: Bool

    var body: some View {
        ProviderHeader(provider: .openAI)

        if !service.isOpenAIConfigured {
            configurePrompt("Add a ChatGPT session token in Settings.")
        } else {
            // Reset credits and credential source are known independently of a
            // successful usage fetch; keep plan and bars gated on usage.
            if service.openAIUsage != nil {
                let popoverMetrics = UsagePresentationMetrics.openAIPopoverMetrics(metrics)
                let summaryMetrics = UsagePresentationMetrics.detailPair(
                    for: .openAI,
                    available: popoverMetrics
                )
                let summaryIDs = Set(summaryMetrics.map(\.id))

                DetailUsageVisualization(
                    style: style,
                    metrics: summaryMetrics
                )

                ForEach(popoverMetrics.filter { !summaryIDs.contains($0.id) }) { metric in
                    UsageMetricRow(metric: metric)
                }

                PaceLegend(metrics: popoverMetrics)

                if let plan = UsageDetailRows.codexPlanLine(planType: service.openAIUsage?.planType) {
                    providerDetailRow(plan)
                }
            } else {
                loadingOrError(service.openAIError)
            }

            resetCreditsRow

            if let outcome = service.resetCreditOutcome {
                Text(outcome.message)
                    .usageFont(.supporting)
                    .foregroundStyle(.secondary)
                    .task(id: outcome.at) {
                        try? await Task.sleep(for: .seconds(6))
                        if service.resetCreditOutcome?.at == outcome.at {
                            service.resetCreditOutcome = nil
                        }
                    }
            }

            if let source = UsageDetailRows.codexSourceLine(
                source: service.openAICredentialSource,
                tokenExpiry: service.openAITokenExpiry
            ) {
                providerDetailRow(source)
            }
        }

        if let error = service.openAIError, service.openAIUsage != nil {
            errorLabel(error)
        }
    }

    /// "3 banked · next expires in 10d 22h" plus the Use reset button; hidden at zero credits.
    @ViewBuilder
    private var resetCreditsRow: some View {
        let credits = service.availableResetCredits
        if let line = UsageDetailRows.resetCreditsLine(
            count: credits.count,
            nextExpiry: credits.first?.expiresAtDate
        ) {
            HStack {
                Text(line)
                    .usageFont(.legend)
                Spacer()
                Button("Use reset") {
                    isConfirmingReset = true
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
                .disabled(service.resetCreditRedeemer.isRedeeming)
            }
            .help(creditsTooltip(credits))
        }
    }

    /// The per-credit title and description, one credit per line.
    private func creditsTooltip(_ credits: [OpenAIResetCredit]) -> String {
        credits.map { credit in
            let title = credit.title ?? "Available reset"
            guard let description = credit.description, !description.isEmpty else { return title }
            return "\(title): \(description)"
        }
        .joined(separator: "\n")
    }
}

/// Grok Build and Antigravity: numbers T3 Code saved, with their age.
private struct T3CodeUsageView: View {
    let source: T3CodeProvider
    let usage: T3CodeUsage?
    let style: DetailVisualizationStyle
    let metrics: [UsagePresentationMetric]

    var body: some View {
        ProviderHeader(provider: source.provider)

        switch usage {
        case .known(let checkedAt, _):
            let summaryMetrics = UsagePresentationMetrics.detailPair(
                for: source.provider,
                available: metrics
            )

            DetailUsageVisualization(style: style, metrics: summaryMetrics)

            ForEach(metrics.dropFirst(summaryMetrics.count)) { metric in
                UsageMetricRow(metric: metric)
            }

            PaceLegend(metrics: metrics)

            TimelineView(.periodic(from: .now, by: 60)) { context in
                providerDetailRow(
                    UsageDetailRows.t3CodeCheckedLine(checkedAt: checkedAt, now: context.date)
                )
            }
        case .unknown(let message):
            providerDetailRow(message)
        case nil:
            loadingOrError(nil)
        }
    }
}

private struct ElevenLabsUsageView: View {
    @ObservedObject var service: ConnectedUsageService
    let style: DetailVisualizationStyle
    let metrics: [UsagePresentationMetric]

    var body: some View {
        ProviderHeader(provider: .elevenLabs)

        if !service.isElevenLabsConfigured {
            configurePrompt("Add an ElevenLabs API key in Settings.")
        } else if let usage = service.elevenLabsUsage {
            let summaryMetrics = UsagePresentationMetrics.detailPair(
                for: .elevenLabs,
                available: metrics
            )

            DetailUsageVisualization(
                style: style,
                metrics: summaryMetrics
            )

            VStack(alignment: .leading, spacing: 7) {
                HStack {
                    Text("Subscription")
                        .usageFont(.legendEmphasized)
                    Spacer()
                    if let status = usage.status {
                        Text(displayName(status))
                            .usageFont(.supporting)
                            .foregroundStyle(
                                status.lowercased() == "active" ? .green : .secondary
                            )
                    }
                }

                Divider()

                providerValueRow(
                    "Plan",
                    value: usage.tier.map(displayName) ?? "—"
                )
                providerValueRow(
                    "Total credits",
                    value: formattedCredits(usage.characterLimit)
                )
                providerValueRow(
                    "Credits used",
                    value: formattedCredits(usage.characterCount)
                )
                providerValueRow(
                    "Credits remaining",
                    value: formattedCredits(usage.creditsRemaining)
                )

                if let billingPeriod = usage.billingPeriod {
                    providerValueRow(
                        "Billing cycle",
                        value: displayName(
                            billingPeriod.replacingOccurrences(
                                of: "_period",
                                with: ""
                            )
                        )
                    )
                }

                if let used = usage.voiceSlotsUsed, let limit = usage.voiceLimit {
                    providerValueRow(
                        "Voice slots",
                        value: "\(used.formatted()) of \(limit.formatted())"
                    )
                }

                if let used = usage.professionalVoiceSlotsUsedInWorkspace,
                   let limit = usage.professionalVoiceLimit {
                    providerValueRow(
                        "Professional voices",
                        value: "\(used.formatted()) of \(limit.formatted())"
                    )
                }

                if let resetDate = usage.nextResetDate {
                    providerValueRow(
                        "Next reset",
                        value: resetDate.formatted(
                            date: .abbreviated,
                            time: .shortened
                        )
                    )
                }
            }
            .modifier(ProviderDetailBox())
        } else {
            loadingOrError(service.elevenLabsError)
        }

        if let error = service.elevenLabsError, service.elevenLabsUsage != nil {
            errorLabel(error)
        }
    }

    private func formattedCredits(_ value: Int?) -> String {
        value?.formatted(.number.grouping(.automatic)) ?? "—"
    }

    private func displayName(_ rawValue: String) -> String {
        rawValue
            .replacingOccurrences(of: "_", with: " ")
            .capitalized
    }
}

private struct VeniceUsageView: View {
    @ObservedObject var service: ConnectedUsageService

    var body: some View {
        ProviderHeader(provider: .venice)

        if !service.isVeniceConfigured {
            configurePrompt("Add a Venice API key in Settings.")
        } else if let usage = service.veniceUsage {
            VStack(alignment: .leading, spacing: 7) {
                HStack(alignment: .firstTextBaseline) {
                    Text("Balance")
                        .usageFont(.legendEmphasized)
                    Spacer()
                    Text(ExtraUsage.formatUSD(usage.balance))
                        .usageFont(.moneyHeadline)
                        .monospacedDigit()
                }
                if let planCredits = usage.planCredits {
                    providerValueRow("Plan credits", value: ExtraUsage.formatUSD(planCredits))
                }
                if let usd = usage.usd {
                    providerValueRow("USD balance", value: ExtraUsage.formatUSD(usd))
                }
                if usage.diem != 0 {
                    providerValueRow("DIEM", value: usage.diemText)
                }

                Divider()

                switch usage.spend {
                case .monthToDate(let amount, _):
                    providerValueRow(usage.spend.label, value: ExtraUsage.formatUSD(amount))
                case .needsAdminKey:
                    providerValueRow(usage.spend.label, value: VeniceSpend.needsAdminKeyText)
                    providerDetailRow("Venice only shows spend to an Admin key, which has full access to your account. If you want this figure, save one in Settings.")
                case .unavailable(let reason):
                    providerValueRow(usage.spend.label, value: "—")
                    providerDetailRow(reason)
                }
            }
            .modifier(ProviderDetailBox())
        } else {
            loadingOrError(service.veniceError)
        }

        if let error = service.veniceError, service.veniceUsage != nil {
            errorLabel(error)
        }
    }
}

private struct ProviderDetailBox: ViewModifier {
    func body(content: Content) -> some View {
        content
            .padding(10)
            .background(
                RoundedRectangle(cornerRadius: 8, style: .continuous)
                    .fill(Color.primary.opacity(0.04))
            )
            .overlay(
                RoundedRectangle(cornerRadius: 8, style: .continuous)
                    .stroke(Color.primary.opacity(0.09), lineWidth: 1)
            )
    }
}

private func providerValueRow(_ label: String, value: String) -> some View {
    HStack {
        Text(label)
            .usageFont(.supporting)
            .foregroundStyle(.secondary)
        Spacer()
        Text(value)
            .usageFont(.legendEmphasized)
            .monospacedDigit()
    }
    .accessibilityElement(children: .combine)
}

private func configurePrompt(_ text: String) -> some View {
    HStack {
        Text(text)
            .usageFont(.supporting)
            .foregroundStyle(.secondary)
        Spacer()
        SettingsLink {
            Text("Configure")
        }
        .usageFont(.supporting)
        .buttonStyle(.borderless)
    }
}

@ViewBuilder
private func loadingOrError(_ error: String?) -> some View {
    if let error {
        errorLabel(error)
    } else {
        HStack(spacing: 6) {
            ProgressView()
                .controlSize(.small)
            Text("Loading…")
                .usageFont(.supporting)
                .foregroundStyle(.secondary)
        }
    }
}

private func errorLabel(_ error: String) -> some View {
    Label(error, systemImage: "exclamationmark.triangle")
        .usageFont(.supporting)
        .foregroundStyle(.red)
}

/// One plan, renewal, or credential-source line under a provider's bars.
private func providerDetailRow(_ text: String) -> some View {
    Text(text)
        .usageFont(.supporting)
        .foregroundStyle(.secondary)
        .frame(maxWidth: .infinity, alignment: .leading)
}

// MARK: - Setup (first launch)

private struct SetupView: View {
    @ObservedObject var service: UsageService
    @ObservedObject var notificationService: NotificationService
    @ObservedObject var connectedService: ConnectedUsageService
    var onComplete: () -> Void

    var body: some View {
        Text("Welcome")
            .font(.headline)
        Text("Configure your preferences to get started.")
            .font(.subheadline)
            .foregroundStyle(.secondary)

        Divider()

        LaunchAtLoginToggle(controlSize: .small, useSwitchStyle: true)

        Divider()

        VStack(alignment: .leading, spacing: 8) {
            Text("Notifications")
                .font(.subheadline)
                .foregroundStyle(.secondary)

            SetupThresholdSlider(
                label: "Session usage",
                value: notificationService.claudeSessionThreshold,
                onChange: { notificationService.setClaudeSessionThreshold($0) }
            )
            SetupThresholdSlider(
                label: "Seven-day usage",
                value: notificationService.claudeSevenDayThreshold,
                onChange: { notificationService.setClaudeSevenDayThreshold($0) }
            )
            SetupThresholdSlider(
                label: "Fable usage",
                value: notificationService.claudeFableThreshold,
                onChange: { notificationService.setClaudeFableThreshold($0) }
            )
        }

        Divider()

        VStack(alignment: .leading, spacing: 6) {
            Text("Polling Interval")
                .font(.subheadline)
                .foregroundStyle(.secondary)

            Picker("", selection: Binding(
                get: { service.pollingMinutes },
                set: {
                    service.updatePollingInterval($0)
                    connectedService.updatePollingInterval($0)
                }
            )) {
                ForEach(UsageService.pollingOptions, id: \.self) { mins in
                    Text(localizedPollingInterval(for: mins, locale: .autoupdatingCurrent))
                        .tag(mins)
                }
            }
            .pickerStyle(.segmented)
            .labelsHidden()

            if isDiscouragedPollingOption(service.pollingMinutes) {
                Text("Frequent polling may cause rate limiting")
                    .font(.caption2)
                    .foregroundStyle(.orange)
            }
        }

        Divider()

        Button("Get Started") {
            onComplete()
        }
        .buttonStyle(.borderedProminent)
        .frame(maxWidth: .infinity)

        HStack {
            Spacer()
            Button("Quit") { NSApplication.shared.terminate(nil) }
                .buttonStyle(.borderless)
                .font(.caption)
                .foregroundStyle(.secondary)
        }
    }
}

// MARK: - Subviews

struct CodeEntryView: View {
    @ObservedObject var service: UsageService
    @State private var code = ""

    var body: some View {
        Text("Paste the code from your browser:")
            .font(.subheadline)
            .foregroundStyle(.secondary)

        HStack(spacing: 4) {
            TextField("code#state", text: $code)
                .textFieldStyle(.roundedBorder)
                .font(.system(.body, design: .monospaced))
                .onSubmit { submit() }
            Button {
                if let str = NSPasteboard.general.string(forType: .string) {
                    code = str.trimmingCharacters(in: .whitespacesAndNewlines)
                }
            } label: {
                Image(systemName: "doc.on.clipboard")
            }
            .buttonStyle(.borderless)
        }

        HStack {
            Button("Cancel") {
                service.isAwaitingCode = false
            }
            .buttonStyle(.borderless)
            Spacer()
            Button("Submit") { submit() }
                .buttonStyle(.borderedProminent)
                .disabled(code.isEmpty)
        }
    }

    private func submit() {
        let value = code
        Task { await service.submitOAuthCode(value) }
    }
}

private struct ExtraUsageRow: View {
    let extra: ExtraUsage
    @Environment(\.usageFillMode) private var fillMode

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("Extra Usage")
                .usageFont(.metric)
            if let used = extra.usedCreditsAmount, let limit = extra.monthlyLimitAmount {
                HStack {
                    Text("\(ExtraUsage.formatUSD(used)) / \(ExtraUsage.formatUSD(limit))")
                        .usageFont(.legend)
                        .monospacedDigit()
                    Spacer()
                    if let pct = extra.utilization {
                        Text(fillMode == .drain
                            ? "\(UsagePace.remainingPercent(pct))% left"
                            : "\(Int(round(pct)))% used")
                            .usageFont(.legend)
                            .monospacedDigit()
                    }
                }
                ProgressView(value: fillMode.drawnShare(used: (extra.utilization ?? 0) / 100.0), total: 1.0)
                    .tint(.blue)
            }
        }
    }
}

private struct SetupThresholdSlider: View {
    let label: String
    let value: Int
    let onChange: (Int) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            HStack {
                Text(label)
                    .font(.callout)
                Spacer()
                Text(value > 0 ? "\(value)%" : "Off")
                    .font(.callout)
                    .foregroundStyle(.secondary)
            }
            Slider(
                value: Binding(
                    get: { Double(value) },
                    set: { onChange(Int($0)) }
                ),
                in: 0...100,
                step: 5
            )
            .controlSize(.small)
        }
    }
}

private func colorForPct(_ pct: Double) -> Color {
    switch pct {
    case ..<0.60: return .green
    case 0.60..<0.80: return .yellow
    default: return .red
    }
}

private struct UsageTextSizeEnvironmentKey: EnvironmentKey {
    static let defaultValue = UsagePresentationDefaults.textSize
}

private struct UsageFillModeEnvironmentKey: EnvironmentKey {
    static let defaultValue = UsagePresentationDefaults.fillMode
}

private extension EnvironmentValues {
    var usageTextSize: UsageTextSize {
        get { self[UsageTextSizeEnvironmentKey.self] }
        set { self[UsageTextSizeEnvironmentKey.self] = newValue }
    }

    var usageFillMode: UsageFillMode {
        get { self[UsageFillModeEnvironmentKey.self] }
        set { self[UsageFillModeEnvironmentKey.self] = newValue }
    }
}

private enum UsageFontRole {
    case pageTitle
    case sectionEyebrow
    case overviewTitle
    case overviewLabel
    case overviewMetric
    case detailHeader
    case metric
    case supporting
    case legend
    case legendEmphasized
    case orbitTime
    case moneyHeadline

    func font(for size: UsageTextSize) -> Font {
        switch (self, size) {
        case (.pageTitle, .compact): return .headline
        case (.pageTitle, .comfortable): return .title3.weight(.semibold)
        case (.pageTitle, .large): return .title2.weight(.semibold)

        case (.sectionEyebrow, .compact): return .caption2.weight(.medium)
        case (.sectionEyebrow, .comfortable): return .caption.weight(.medium)
        case (.sectionEyebrow, .large): return .callout.weight(.medium)

        case (.overviewTitle, .compact): return .caption.weight(.semibold)
        case (.overviewTitle, .comfortable): return .callout.weight(.semibold)
        case (.overviewTitle, .large): return .body.weight(.semibold)

        case (.overviewLabel, .compact): return .caption
        case (.overviewLabel, .comfortable): return .subheadline
        case (.overviewLabel, .large): return .body

        case (.overviewMetric, .compact): return .callout.weight(.semibold)
        case (.overviewMetric, .comfortable): return .body.weight(.semibold)
        case (.overviewMetric, .large): return .title3.weight(.semibold)

        case (.moneyHeadline, .compact): return .title3.weight(.semibold)
        case (.moneyHeadline, .comfortable): return .title2.weight(.semibold)
        case (.moneyHeadline, .large): return .title.weight(.semibold)

        case (.detailHeader, .compact): return .subheadline.weight(.semibold)
        case (.detailHeader, .comfortable): return .headline
        case (.detailHeader, .large): return .title3.weight(.semibold)

        case (.metric, .compact): return .subheadline
        case (.metric, .comfortable): return .body
        case (.metric, .large): return .title3

        case (.supporting, .compact): return .caption2
        case (.supporting, .comfortable): return .caption
        case (.supporting, .large): return .callout

        case (.legend, .compact): return .caption
        case (.legend, .comfortable): return .callout
        case (.legend, .large): return .body

        case (.legendEmphasized, .compact): return .caption.weight(.medium)
        case (.legendEmphasized, .comfortable): return .callout.weight(.semibold)
        case (.legendEmphasized, .large): return .body.weight(.semibold)

        case (.orbitTime, .compact): return .caption.weight(.medium)
        case (.orbitTime, .comfortable): return .callout.weight(.medium)
        case (.orbitTime, .large): return .body.weight(.medium)
        }
    }
}

private struct UsageFontModifier: ViewModifier {
    @Environment(\.usageTextSize) private var textSize
    let role: UsageFontRole

    func body(content: Content) -> some View {
        content.font(role.font(for: textSize))
    }
}

private extension View {
    func usageFont(_ role: UsageFontRole) -> some View {
        modifier(UsageFontModifier(role: role))
    }
}

private extension UsageTextSize {
    var dynamicTypeSize: DynamicTypeSize {
        switch self {
        case .compact: return .large
        case .comfortable: return .xxLarge
        case .large: return .accessibility1
        }
    }
}
