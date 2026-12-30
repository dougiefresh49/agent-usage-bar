import Foundation
import WidgetKit

/// One usage metric (a rate-limit window or spend bucket) in the on-disk snapshot.
struct UsageSnapshotMetric: Codable, Equatable {
    let id: String
    let label: String
    let shortLabel: String?
    let percentUsed: Double?
    let count: Int?
    let valueText: String?
    let resetsAt: Date?
    let resetInterval: TimeInterval?

    init(
        id: String,
        label: String,
        shortLabel: String? = nil,
        percentUsed: Double?,
        count: Int? = nil,
        valueText: String? = nil,
        resetsAt: Date?,
        resetInterval: TimeInterval? = nil
    ) {
        self.id = id
        self.label = label
        self.shortLabel = shortLabel
        self.percentUsed = percentUsed
        self.count = count
        self.valueText = valueText
        self.resetsAt = resetsAt
        self.resetInterval = resetInterval
    }
}

struct UsageSnapshotPlan: Codable, Equatable {
    var label: String?
    var priceText: String?
    var renewsAt: Date?
    var includedAmountCents: Int?
    var usedAmountCents: Int?
    var status: String?

    init(
        label: String? = nil,
        priceText: String? = nil,
        renewsAt: Date? = nil,
        includedAmountCents: Int? = nil,
        usedAmountCents: Int? = nil,
        status: String? = nil
    ) {
        self.label = label
        self.priceText = priceText
        self.renewsAt = renewsAt
        self.includedAmountCents = includedAmountCents
        self.usedAmountCents = usedAmountCents
        self.status = status
    }
}

struct UsageSnapshotCreditItem: Codable, Equatable {
    let id: String
    let expiresAt: Date?
}

struct UsageSnapshotCredits: Codable, Equatable {
    let available: Int
    let items: [UsageSnapshotCreditItem]
}

struct UsageSnapshotProvider: Codable, Equatable {
    let updatedAt: Date
    let metrics: [UsageSnapshotMetric]
    let plan: UsageSnapshotPlan?
    let credits: UsageSnapshotCredits?
    let error: String?

    init(
        updatedAt: Date,
        metrics: [UsageSnapshotMetric],
        plan: UsageSnapshotPlan? = nil,
        credits: UsageSnapshotCredits? = nil,
        error: String? = nil
    ) {
        self.updatedAt = updatedAt
        self.metrics = metrics
        self.plan = plan
        self.credits = credits
        self.error = error
    }
}

struct UsageSnapshotPreferences: Codable, Equatable {
    let preferredProvider: String
    let detailStyle: String
}

struct UsageSnapshot: Codable, Equatable {
    var version = 3
    var generatedAt: Date
    var providers: [String: UsageSnapshotProvider]
    var preferences: UsageSnapshotPreferences?
}

/// Persists the latest usage numbers for every provider to a JSON file that
/// external tools (agent skills, scripts) can read without talking to the
/// provider APIs themselves. See skills/ai-usage in the repo.
@MainActor
final class UsageSnapshotStore {
    nonisolated static let defaultDirectory: URL = FileManager.default
        .urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        .appendingPathComponent("AgentUsageBar", isDirectory: true)

    nonisolated static let widgetBundleIdentifier = "com.local.AgentUsageBar.Widget"

    /// WidgetKit identifies each configured widget by its configuration kind.
    /// Reload the concrete kinds instead of relying on `reloadAllTimelines()`,
    /// which may not discover ad-hoc signed embedded extensions on macOS.
    nonisolated static let widgetKinds = [
        "com.local.AgentUsageBar.Widget.ProviderDetails",
        "com.local.AgentUsageBar.Widget.ProviderSnapshot",
        "com.local.AgentUsageBar.Widget.ProviderGrid",
        "com.local.AgentUsageBar.Widget.Overview",
    ]

    /// Widget extensions are sandboxed. The menu app is not, so it can mirror the
    /// snapshot into the extension's own Application Support container without
    /// requiring an App Group entitlement or a registered developer team.
    nonisolated static let defaultWidgetDirectory: URL = FileManager.default
        .homeDirectoryForCurrentUser
        .appendingPathComponent("Library/Containers", isDirectory: true)
        .appendingPathComponent(widgetBundleIdentifier, isDirectory: true)
        .appendingPathComponent("Data/Library/Application Support/AgentUsageBar", isDirectory: true)

    let fileURL: URL
    let widgetFileURL: URL?
    private var providers: [String: UsageSnapshotProvider] = [:]
    private var lastGeneratedAt: Date?
    private let now: () -> Date
    private let defaults: UserDefaults
    private let reloadWidgets: () -> Void

    init(
        directory: URL? = nil,
        widgetDirectory: URL? = nil,
        now: @escaping () -> Date = Date.init,
        defaults: UserDefaults = .standard,
        reloadWidgets: (() -> Void)? = nil
    ) {
        let resolvedDirectory = directory ?? UsageSnapshotStore.defaultDirectory
        let resolvedWidgetDirectory = widgetDirectory
            ?? (directory == nil ? UsageSnapshotStore.defaultWidgetDirectory : nil)
        self.fileURL = resolvedDirectory.appendingPathComponent("usage-snapshot.json")
        self.widgetFileURL = resolvedWidgetDirectory?
            .appendingPathComponent("usage-snapshot.json")
        self.now = now
        self.defaults = defaults
        self.reloadWidgets = reloadWidgets
            ?? (directory == nil
                ? {
                    for kind in UsageSnapshotStore.widgetKinds {
                        WidgetCenter.shared.reloadTimelines(ofKind: kind)
                    }
                }
                : {})
        if let data = try? Data(contentsOf: fileURL),
           let snapshot = try? Self.makeDecoder().decode(UsageSnapshot.self, from: data) {
            providers = snapshot.providers
            providers["cursor"] = nil // Written by versions that had a Cursor provider.
            lastGeneratedAt = snapshot.generatedAt
        }
    }

    func currentSnapshot() -> UsageSnapshot {
        if providers.isEmpty, lastGeneratedAt == nil {
            return UsageSnapshot(generatedAt: now(), providers: [:])
        }
        var snapshot = makeSnapshot()
        snapshot.generatedAt = lastGeneratedAt ?? snapshot.generatedAt
        return snapshot
    }

    func update(
        provider: String,
        metrics: [UsageSnapshotMetric] = [],
        plan: UsageSnapshotPlan? = nil,
        credits: UsageSnapshotCredits? = nil,
        error: String? = nil
    ) {
        if let error {
            let previous = providers[provider]
            providers[provider] = UsageSnapshotProvider(
                updatedAt: previous?.updatedAt ?? now(),
                metrics: previous?.metrics ?? [],
                plan: previous?.plan,
                credits: previous?.credits,
                error: error
            )
        } else {
            providers[provider] = UsageSnapshotProvider(
                updatedAt: now(),
                metrics: metrics,
                plan: plan,
                credits: credits,
                error: nil
            )
        }
        write()
    }

    /// `updatedAt` is when T3 Code checked the number, so every reader can show its real age.
    func updateFromT3Code(
        _ source: T3CodeProvider,
        metrics: [UsageSnapshotMetric],
        checkedAt: Date
    ) {
        replaceIfChanged(source, with: UsageSnapshotProvider(updatedAt: checkedAt, metrics: metrics))
    }

    /// Unknown usage drops the old numbers; the message says why.
    func updateFromT3Code(_ source: T3CodeProvider, unknown message: String) {
        let previous = providers[source.rawValue]
        replaceIfChanged(source, with: UsageSnapshotProvider(
            updatedAt: previous?.error == message ? previous?.updatedAt ?? now() : now(),
            metrics: [],
            error: message
        ))
    }

    /// The files are re-read far more often than T3 Code rewrites them, and each write
    /// reloads every widget.
    private func replaceIfChanged(_ source: T3CodeProvider, with entry: UsageSnapshotProvider) {
        guard providers[source.rawValue] != entry else { return }
        providers[source.rawValue] = entry
        write()
    }

    func remove(provider: String) {
        guard providers.removeValue(forKey: provider) != nil else { return }
        write()
    }

    func refreshPreferences() {
        write()
    }

    private func write() {
        let snapshot = makeSnapshot()
        lastGeneratedAt = snapshot.generatedAt
        guard let data = try? Self.makeEncoder().encode(snapshot) else { return }
        write(data, to: fileURL)
        if let widgetFileURL {
            write(data, to: widgetFileURL)
        }
        reloadWidgets()
    }

    private func makeSnapshot() -> UsageSnapshot {
        UsageSnapshot(
            generatedAt: now(),
            providers: providers,
            preferences: UsageSnapshotPreferences(
                preferredProvider: (defaults.string(
                    forKey: UsagePresentationDefaults.menuBarProviderKey
                ).flatMap(UsageProvider.init(rawValue:))
                    ?? UsagePresentationDefaults.menuBarProvider).rawValue,
                detailStyle: defaults.string(
                    forKey: UsagePresentationDefaults.detailStyleKey
                ) ?? UsagePresentationDefaults.detailStyle.rawValue
            )
        )
    }

    private func write(_ data: Data, to url: URL) {
        try? FileManager.default.createDirectory(
            at: url.deletingLastPathComponent(),
            withIntermediateDirectories: true
        )
        try? data.write(to: url, options: .atomic)
    }

    nonisolated static func makeEncoder() -> JSONEncoder {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        return encoder
    }

    nonisolated static func makeDecoder() -> JSONDecoder {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return decoder
    }
}

// MARK: - Metric builders

extension UsageSnapshotStore {
    nonisolated static func claudeMetrics(for usage: UsageResponse) -> [UsageSnapshotMetric] {
        var metrics = [
            UsageSnapshotMetric(
                id: "five_hour",
                label: "5-hour window",
                shortLabel: "5h",
                percentUsed: usage.fiveHour?.utilization,
                resetsAt: usage.fiveHour?.resetsAtDate,
                resetInterval: 5 * 60 * 60
            ),
            UsageSnapshotMetric(
                id: "seven_day",
                label: "7-day window",
                shortLabel: "7d",
                percentUsed: usage.sevenDay?.utilization,
                resetsAt: usage.sevenDay?.resetsAtDate,
                resetInterval: 7 * 24 * 60 * 60
            ),
        ]
        if let opus = usage.sevenDayOpus, opus.utilization != nil {
            metrics.append(UsageSnapshotMetric(
                id: "seven_day_opus",
                label: "Opus 7-day window",
                shortLabel: "Op",
                percentUsed: opus.utilization,
                resetsAt: opus.resetsAtDate,
                resetInterval: 7 * 24 * 60 * 60
            ))
        }
        if let sonnet = usage.sevenDaySonnet, sonnet.utilization != nil {
            metrics.append(UsageSnapshotMetric(
                id: "seven_day_sonnet",
                label: "Sonnet 7-day window",
                shortLabel: "Sn",
                percentUsed: sonnet.utilization,
                resetsAt: sonnet.resetsAtDate,
                resetInterval: 7 * 24 * 60 * 60
            ))
        }
        for limit in usage.scopedModelLimits {
            let modelName = limit.scope?.model?.displayName ?? "Model"
            let groupLabel: String
            switch limit.group {
            case "weekly": groupLabel = "7 day"
            case "session": groupLabel = "session"
            case let group?: groupLabel = group.replacingOccurrences(of: "_", with: " ")
            case nil: groupLabel = ""
            }
            metrics.append(UsageSnapshotMetric(
                id: "limit.\(limit.id)",
                label: groupLabel.isEmpty ? modelName : "\(modelName) (\(groupLabel))",
                shortLabel: String(modelName.prefix(2)),
                percentUsed: limit.percent,
                resetsAt: limit.resetsAtDate,
                resetInterval: limit.group == "session"
                    ? 5 * 60 * 60
                    : 7 * 24 * 60 * 60
            ))
        }
        if let extra = usage.extraUsage, extra.utilization != nil {
            let valueText: String?
            if let used = extra.usedCreditsAmount, let limit = extra.monthlyLimitAmount {
                valueText = "\(ExtraUsage.formatUSD(used)) / \(ExtraUsage.formatUSD(limit))"
            } else {
                valueText = extra.usedCreditsAmount.map(ExtraUsage.formatUSD)
            }
            metrics.append(UsageSnapshotMetric(
                id: "extra_usage",
                label: "Extra usage (monthly credits)",
                shortLabel: "Ex",
                percentUsed: extra.utilization,
                valueText: valueText,
                resetsAt: nil
            ))
        }
        return metrics
    }

    nonisolated static func openAIMetrics(
        for usage: OpenAIUsageResponse,
        resetCredits: OpenAIResetCreditsResponse? = nil
    ) -> [UsageSnapshotMetric] {
        var metrics: [UsageSnapshotMetric] = []
        if let primary = usage.rateLimit?.primaryWindow {
            metrics.append(UsageSnapshotMetric(
                id: "primary",
                label: windowLabel(primary.limitWindowSeconds, fallback: "Primary window"),
                shortLabel: compactWindowLabel(primary.limitWindowSeconds, fallback: "Wk"),
                percentUsed: primary.usedPercent,
                resetsAt: primary.resetDate,
                resetInterval: primary.limitWindowSeconds
            ))
        }
        if let secondary = usage.rateLimit?.secondaryWindow {
            metrics.append(UsageSnapshotMetric(
                id: "secondary",
                label: windowLabel(secondary.limitWindowSeconds, fallback: "Secondary window"),
                shortLabel: compactWindowLabel(secondary.limitWindowSeconds, fallback: "2nd"),
                percentUsed: secondary.usedPercent,
                resetsAt: secondary.resetDate,
                resetInterval: secondary.limitWindowSeconds
            ))
        }
        let availableResetCredits = resetCredits?.availableCount
            ?? resetCredits.map { $0.credits.filter(\.isAvailable).count }
            ?? usage.rateLimitResetCredits?.applicableAvailableCount
            ?? usage.rateLimitResetCredits?.availableCount
        metrics.append(UsageSnapshotMetric(
            id: "reset_credits",
            label: "Reset credits",
            shortLabel: "R",
            percentUsed: nil,
            count: availableResetCredits,
            resetsAt: nil
        ))
        return metrics
    }

    /// A window that has reset since T3 Code read it keeps its `resetsAt` and carries no percent.
    nonisolated static func t3CodeMetrics(
        for windows: [T3CodeWindow],
        now: Date
    ) -> [UsageSnapshotMetric] {
        windows.map { window in
            UsageSnapshotMetric(
                id: window.info.id,
                label: window.info.label,
                shortLabel: window.info.shortLabel,
                percentUsed: window.currentPercent(now: now),
                resetsAt: window.resetsAt,
                resetInterval: window.duration
            )
        }
    }

    nonisolated static func elevenLabsMetrics(
        for usage: ElevenLabsSubscriptionResponse
    ) -> [UsageSnapshotMetric] {
        [
            UsageSnapshotMetric(
                id: "credits",
                label: "Credits used",
                shortLabel: "Used",
                percentUsed: usage.utilization,
                resetsAt: usage.nextResetDate,
                resetInterval: 30 * 24 * 60 * 60
            ),
            UsageSnapshotMetric(
                id: "remaining",
                label: "Credits remaining",
                shortLabel: "Left",
                percentUsed: nil,
                count: usage.creditsRemaining,
                resetsAt: usage.nextResetDate,
                resetInterval: 30 * 24 * 60 * 60
            )
        ]
    }

    /// Money goes out as text: no percent, because Venice gives no total to measure against.
    nonisolated static func veniceMetrics(for usage: VeniceUsage) -> [UsageSnapshotMetric] {
        let spendText: String?
        switch usage.spend {
        case .monthToDate(let amount, _): spendText = ExtraUsage.formatUSD(amount)
        case .needsAdminKey: spendText = VeniceSpend.needsAdminKeyText
        case .unavailable: spendText = nil
        }
        var metrics = [
            UsageSnapshotMetric(
                id: "balance",
                label: "Balance",
                shortLabel: "Left",
                percentUsed: nil,
                valueText: ExtraUsage.formatUSD(usage.balance),
                resetsAt: nil
            ),
            UsageSnapshotMetric(
                id: "spend",
                label: usage.spend.label,
                shortLabel: "Spent",
                percentUsed: nil,
                valueText: spendText,
                resetsAt: nil
            )
        ]
        if usage.diem != 0 {
            metrics.append(UsageSnapshotMetric(
                id: "diem",
                label: "DIEM",
                shortLabel: "DIEM",
                percentUsed: nil,
                valueText: usage.diemText,
                resetsAt: nil
            ))
        }
        return metrics
    }

    nonisolated private static func windowLabel(_ seconds: Double?, fallback: String) -> String {
        guard let seconds else { return fallback }
        let hours = Int(seconds / 3_600)
        if hours > 0, hours % 24 == 0 {
            return "\(hours / 24)-day window"
        }
        if hours > 0 {
            return "\(hours)-hour window"
        }
        return fallback
    }

    nonisolated private static func compactWindowLabel(
        _ seconds: Double?,
        fallback: String
    ) -> String {
        guard let seconds else { return fallback }
        let hours = Int(seconds / 3_600)
        if hours > 0, hours % (24 * 7) == 0 {
            return "\(hours / (24 * 7))w"
        }
        if hours > 0, hours % 24 == 0 {
            return "\(hours / 24)d"
        }
        if hours > 0 {
            return "\(hours)h"
        }
        return fallback
    }
}
