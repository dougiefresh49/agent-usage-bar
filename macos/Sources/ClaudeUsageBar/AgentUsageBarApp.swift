import AppKit
import SwiftUI

@main
struct AgentUsageBarApp: App {
    @StateObject private var service = UsageService()
    @StateObject private var historyService = UsageHistoryService()
    @StateObject private var notificationService = NotificationService()
    @StateObject private var appUpdater = AppUpdater()
    @StateObject private var connectedService = ConnectedUsageService()
    @StateObject private var deviceSyncManager = DeviceSyncManager()
    @State private var snapshotStore: UsageSnapshotStore?
    @State private var refreshListener: RefreshRequestListener?
    @State private var workspaceObservers: [NSObjectProtocol] = []
    @AppStorage(UsagePresentationDefaults.menuBarProviderKey)
    private var menuBarProviderRaw = UsagePresentationDefaults.menuBarProvider.rawValue
    @AppStorage(UsagePresentationDefaults.menuBarStyleKey)
    private var menuBarStyleRaw = UsagePresentationDefaults.menuBarStyle.rawValue
    @AppStorage(UsagePresentationDefaults.menuBarPrimaryMetricKey)
    private var menuBarPrimaryMetricID = UsagePresentationMetrics.claudeFiveHourID
    @AppStorage(UsagePresentationDefaults.menuBarSecondaryMetricKey)
    private var menuBarSecondaryMetricID = UsagePresentationMetrics.claudeSevenDayID
    @AppStorage(UsagePresentationDefaults.detailStyleKey)
    private var detailStyleRaw = UsagePresentationDefaults.detailStyle.rawValue

    init() {
        UsagePresentationDefaults.removeRetiredProvider()
    }

    var body: some Scene {
        MenuBarExtra {
            PopoverView(
                service: service,
                historyService: historyService,
                notificationService: notificationService,
                appUpdater: appUpdater,
                connectedService: connectedService
            )
        } label: {
            Image(nsImage: menuBarIcon)
                .accessibilityLabel(menuBarAccessibilityLabel)
                .onChange(of: menuBarProviderRaw) { _, _ in
                    snapshotStore?.refreshPreferences()
                }
                .onChange(of: detailStyleRaw) { _, _ in
                    snapshotStore?.refreshPreferences()
                }
                .task {
                    // Auto-mark existing users as setup-complete
                    if service.isAuthenticated && !UserDefaults.standard.bool(forKey: "setupComplete") {
                        UserDefaults.standard.set(true, forKey: "setupComplete")
                    }
                    historyService.loadHistory()
                    service.historyService = historyService
                    service.notificationService = notificationService
                    connectedService.notificationService = notificationService
                    deviceSyncManager.startServer()

                    let store = snapshotStore ?? UsageSnapshotStore()
                    snapshotStore = store
                    service.snapshotStore = store
                    connectedService.snapshotStore = store

                    if refreshListener == nil {
                        let listener = RefreshRequestListener { [weak service, weak connectedService] in
                            Task { @MainActor in
                                if let service, service.isAuthenticated {
                                    await service.fetchUsage(trigger: .automatic)
                                }
                                await connectedService?.fetchAll(trigger: .automatic)
                            }
                        }
                        listener.start()
                        refreshListener = listener
                    }

                    installWorkspaceObserversIfNeeded()

                    deviceSyncManager.snapshotProvider = { store.currentSnapshot() }
                    deviceSyncManager.redeemer = { creditID in
                        await connectedService.redeemResetCredit(id: creditID)
                    }

                    service.startPolling()
                    connectedService.startPolling()
                }
        }
        .menuBarExtraStyle(.window)

        Settings {
            SettingsWindowContent(
                service: service,
                notificationService: notificationService,
                connectedService: connectedService,
                deviceSyncManager: deviceSyncManager
            )
        }
        .windowResizability(.contentSize)
        .windowStyle(.titleBar)
    }

    private func installWorkspaceObserversIfNeeded() {
        guard workspaceObservers.isEmpty else { return }
        let center = NSWorkspace.shared.notificationCenter
        let sleep = center.addObserver(
            forName: NSWorkspace.willSleepNotification,
            object: nil,
            queue: .main
        ) { [weak service, weak connectedService] _ in
            MainActor.assumeIsolated {
                service?.pausePolling()
                connectedService?.pausePolling()
            }
        }
        let wakeHandler: (Notification) -> Void = { [weak service, weak connectedService] _ in
            MainActor.assumeIsolated {
                service?.handleWake()
                connectedService?.handleWake()
            }
        }
        let didWake = center.addObserver(
            forName: NSWorkspace.didWakeNotification,
            object: nil,
            queue: .main,
            using: wakeHandler
        )
        let screensWake = center.addObserver(
            forName: NSWorkspace.screensDidWakeNotification,
            object: nil,
            queue: .main,
            using: wakeHandler
        )
        let power = NotificationCenter.default.addObserver(
            forName: .NSProcessInfoPowerStateDidChange,
            object: nil,
            queue: .main
        ) { [weak service, weak connectedService] _ in
            MainActor.assumeIsolated {
                service?.rescheduleForPowerState()
                connectedService?.rescheduleForPowerState()
            }
        }
        workspaceObservers = [sleep, didWake, screensWake, power]
    }

    private var menuBarIcon: NSImage {
        renderMenuBarIcon(
            provider: menuBarProvider,
            metrics: menuBarMetrics,
            style: menuBarStyle,
            isConfigured: isMenuBarProviderConfigured
        )
    }

    private var menuBarProvider: UsageProvider {
        UsageProvider(rawValue: menuBarProviderRaw)
            ?? UsagePresentationDefaults.menuBarProvider
    }

    private var menuBarStyle: MenuBarVisualizationStyle {
        MenuBarVisualizationStyle(rawValue: menuBarStyleRaw)
            ?? UsagePresentationDefaults.menuBarStyle
    }

    private var menuBarMetrics: [UsagePresentationMetric] {
        let available = UsagePresentationMetrics.metrics(
            for: menuBarProvider,
            claude: service,
            connectedService: connectedService
        )
        return UsagePresentationMetrics.resolvedPair(
            provider: menuBarProvider,
            primaryID: menuBarPrimaryMetricID,
            secondaryID: menuBarSecondaryMetricID,
            available: available
        )
    }

    private var isMenuBarProviderConfigured: Bool {
        switch menuBarProvider {
        case .claude: return service.isAuthenticated
        case .openAI: return connectedService.isOpenAIConfigured
        case .grok, .antigravity: return connectedService.hasSource(for: menuBarProvider)
        case .elevenLabs: return connectedService.isElevenLabsConfigured
        case .venice: return connectedService.isVeniceConfigured
        }
    }

    private var menuBarAccessibilityLabel: String {
        let values = menuBarMetrics
            .map { "\($0.label) \($0.accessibilityValue)" }
            .joined(separator: ", ")
        return values.isEmpty
            ? "\(menuBarProvider.settingsName) usage unavailable"
            : "\(menuBarProvider.settingsName), \(values)"
    }
}
