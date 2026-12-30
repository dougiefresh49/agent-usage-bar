import XCTest
@testable import AgentUsageBar

/// The two file shapes were copied from T3 Code's cache on 2026-12-29, with the account
/// email replaced by a marker the snapshot test looks for.
@MainActor
final class T3CodeUsageTests: XCTestCase {
    private var directory: URL!
    private var defaults: UserDefaults!
    private var defaultsSuite: String!

    override func setUp() {
        super.setUp()
        directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("T3CodeUsageTests-\(UUID().uuidString)", isDirectory: true)
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defaultsSuite = "T3CodeUsageTests-\(UUID().uuidString)"
        defaults = UserDefaults(suiteName: defaultsSuite)!
    }

    override func tearDown() {
        try? FileManager.default.removeItem(at: directory)
        defaults.removePersistentDomain(forName: defaultsSuite)
        super.tearDown()
    }

    private static let grokJSON = """
    {"displayName": "Grok Build",
     "auth": {"status": "authenticated", "email": "ACCOUNT-MARKER", "label": "Grok Build account"},
     "usageLimits": {"checkedAt": "2026-12-29T22:49:39.635Z", "windows": [
      {"id": "autoPercentUsed", "kind": "monthly", "label": "Cursor Models", "usedPercent": 1.11,
       "resetsAt": "2026-12-30T18:45:45.846Z", "windowDurationMins": 10080},
      {"id": "totalPercentUsed", "kind": "monthly", "label": "Overall", "usedPercent": 2.23,
       "resetsAt": "2026-12-30T18:45:45.846Z", "windowDurationMins": 10080}]}}
    """

    private static let antigravityJSON = """
    {"displayName": "Antigravity",
     "auth": {"status": "authenticated", "email": "ACCOUNT-MARKER"},
     "usageLimits": {"checkedAt": "2026-12-29T22:53:47.101Z", "windows": [
      {"id": "gemini-5h", "label": "Gemini 5h", "usedPercent": 2,
       "resetsAt": "2026-12-30T01:10:00Z", "windowDurationMins": 300},
      {"id": "gemini-weekly", "label": "Gemini weekly", "usedPercent": 2.4,
       "resetsAt": "2027-01-04T01:10:00Z", "windowDurationMins": 10080},
      {"id": "3p-5h", "label": "Claude/GPT 5h", "usedPercent": 0, "windowDurationMins": 300},
      {"id": "3p-weekly", "label": "Claude/GPT weekly", "usedPercent": 0, "windowDurationMins": 10080}]}}
    """

    private func write(_ json: String, for source: T3CodeProvider) throws {
        try Data(json.utf8).write(to: directory.appendingPathComponent(source.fileName))
    }

    private func date(_ text: String) -> Date {
        ISO8601DateFormatter().date(from: text)!
    }

    private func unknownMessage(_ json: String) throws -> String? {
        try write(json, for: .grok)
        guard case .unknown(let message) = T3CodeUsage.load(.grok, from: directory) else { return nil }
        return message
    }

    func testGrokBuildShowsOneWeeklyWindowFromTotalPercentUsed() throws {
        try write(Self.grokJSON, for: .grok)

        guard case .known(let checkedAt, let windows) = T3CodeUsage.load(.grok, from: directory) else {
            return XCTFail("expected known usage")
        }
        XCTAssertEqual(checkedAt.timeIntervalSince(date("2026-12-29T22:49:39Z")), 0.635, accuracy: 0.001)
        XCTAssertEqual(windows.map(\.info.id), ["weekly"])
        XCTAssertEqual(windows.map(\.info.label), ["Weekly limit"])
        XCTAssertEqual(windows.first?.usedPercent, 2.23)
        XCTAssertEqual(windows.first?.duration, 7 * 86_400)
    }

    func testAntigravityShowsFourWindowsAndAllowsAMissingReset() throws {
        try write(Self.antigravityJSON, for: .antigravity)

        guard case .known(_, let windows) = T3CodeUsage.load(.antigravity, from: directory) else {
            return XCTFail("expected known usage")
        }
        XCTAssertEqual(windows.map(\.info.id), ["gemini-5h", "gemini-weekly", "3p-5h", "3p-weekly"])
        XCTAssertEqual(windows.map(\.usedPercent), [2, 2.4, 0, 0])
        XCTAssertEqual(windows[0].resetsAt, date("2026-12-30T01:10:00Z"))
        XCTAssertNil(windows[2].resetsAt)
        XCTAssertFalse(windows[2].hasReset(now: .distantFuture))
    }

    func testAProviderT3CodeHasNoFileForIsHidden() throws {
        let store = UsageSnapshotStore(
            directory: directory.appendingPathComponent("snapshot", isDirectory: true),
            defaults: defaults
        )
        let service = ConnectedUsageService(environment: [:], codexAuthLoader: { nil }, t3CodeDirectory: directory)
        service.snapshotStore = store
        try write(Self.grokJSON, for: .grok)
        service.refreshT3CodeUsage()
        XCTAssertTrue(service.hasSource(for: .grok))
        XCTAssertFalse(service.hasSource(for: .antigravity))
        XCTAssertTrue(service.hasSource(for: .claude))
        XCTAssertEqual(Array(store.currentSnapshot().providers.keys), ["grok"])

        try FileManager.default.removeItem(at: directory.appendingPathComponent(T3CodeProvider.grok.fileName))
        service.refreshT3CodeUsage()
        XCTAssertFalse(service.hasSource(for: .grok))
        XCTAssertTrue(store.currentSnapshot().providers.isEmpty)
    }

    func testEveryUsageFreeFileIsUnknownAndNamesT3Code() throws {
        let checked = #""checkedAt": "2026-12-29T22:49:39.635Z""#
        let files = [
            "unreadable": "{not json",
            "no usageLimits": #"{"displayName": "Grok Build"}"#,
            "empty windows": "{\"usageLimits\": {\(checked), \"windows\": []}}",
            "needs access": "{\"usageLimits\": {\(checked), \"windows\": [], \"needsUsageAccess\": true}}",
            "unavailable": "{\"usageLimits\": {\(checked), \"windows\": [], \"unavailable\": {\"reason\": \"x\"}}}",
            "needs access, old numbers": "{\"usageLimits\": {\(checked), \"windows\": [{\"id\": \"totalPercentUsed\", \"usedPercent\": 5}], \"needsUsageAccess\": true}}",
            "unavailable, old numbers": "{\"usageLimits\": {\(checked), \"windows\": [{\"id\": \"totalPercentUsed\", \"usedPercent\": 5}], \"unavailable\": {\"reason\": \"x\"}}}",
            "only other windows": "{\"usageLimits\": {\(checked), \"windows\": [{\"id\": \"autoPercentUsed\", \"usedPercent\": 5}]}}",
            "no percent": "{\"usageLimits\": {\(checked), \"windows\": [{\"id\": \"totalPercentUsed\"}]}}",
            "no checkedAt": #"{"usageLimits": {"windows": [{"id": "totalPercentUsed", "usedPercent": 5}]}}"#,
            "bad date": "{\"usageLimits\": {\(checked), \"windows\": [{\"id\": \"totalPercentUsed\", \"usedPercent\": 5, \"resetsAt\": \"soon\"}]}}"
        ]
        for (name, json) in files {
            let message = try XCTUnwrap(unknownMessage(json), name)
            XCTAssertTrue(message.hasPrefix("Unknown: T3 Code"), "\(name): \(message)")
        }
    }

    func testWindowThatResetSinceTheCheckIsNotCurrentUsage() throws {
        try write(Self.grokJSON, for: .grok)
        let usage = T3CodeUsage.load(.grok, from: directory)
        let before = date("2026-12-30T18:45:00Z")
        let after = date("2026-12-30T18:46:00Z")

        let current = try XCTUnwrap(UsagePresentationMetrics.t3CodeMetrics(.grok, usage: usage, now: before).first)
        XCTAssertEqual(current.kind, .percentage(2.23))
        XCTAssertNil(current.note)
        XCTAssertNotNil(current.geometry)

        let reset = try XCTUnwrap(UsagePresentationMetrics.t3CodeMetrics(.grok, usage: usage, now: after).first)
        XCTAssertEqual(reset.kind, .percentage(nil))
        XCTAssertNil(reset.geometry)
        XCTAssertNil(reset.resetDate)
        XCTAssertEqual(reset.note, "This window has reset since T3 Code last checked. Open T3 Code to update it.")

        guard case .known(_, let windows) = usage else { return XCTFail("expected known usage") }
        let snapshot = UsageSnapshotStore.t3CodeMetrics(for: windows, now: after)
        XCTAssertNil(try XCTUnwrap(snapshot.first).percentUsed)
        XCTAssertNotNil(snapshot.first?.resetsAt)
    }

    func testSnapshotCarriesTheCheckTimeAndNothingFromAuth() async throws {
        try write(Self.grokJSON, for: .grok)
        try write(#"{"auth": {"email": "ACCOUNT-MARKER"}}"#, for: .antigravity)
        let snapshotDirectory = directory.appendingPathComponent("snapshot", isDirectory: true)
        let store = UsageSnapshotStore(directory: snapshotDirectory, defaults: defaults)
        let service = ConnectedUsageService(
            credentialsStore: ConnectedServiceCredentialsStore(
                directoryURL: directory.appendingPathComponent("credentials", isDirectory: true)
            ),
            environment: [:],
            codexAuthLoader: { nil },
            t3CodeDirectory: directory
        )
        service.snapshotStore = store

        service.refreshT3CodeUsage(now: date("2026-12-30T00:00:00Z"))

        let text = try String(contentsOf: store.fileURL, encoding: .utf8)
        XCTAssertFalse(text.contains("ACCOUNT-MARKER"))
        let providers = store.currentSnapshot().providers
        XCTAssertEqual(
            try XCTUnwrap(providers["grok"]).updatedAt.timeIntervalSince(date("2026-12-29T22:49:39Z")),
            0.635,
            accuracy: 0.001
        )
        XCTAssertEqual(providers["grok"]?.metrics.map(\.percentUsed), [2.23])
        XCTAssertEqual(providers["antigravity"]?.metrics, [])
        XCTAssertEqual(providers["antigravity"]?.error?.contains("T3 Code"), true)
    }

    func testSnapshotDropsASavedCursorProviderAndPreference() throws {
        defaults.set("cursor", forKey: UsagePresentationDefaults.menuBarProviderKey)
        let old = UsageSnapshotStore(directory: directory, defaults: defaults)
        old.update(provider: "cursor", metrics: [
            UsageSnapshotMetric(id: "models", label: "First-party models", percentUsed: 10, resetsAt: nil)
        ])

        let store = UsageSnapshotStore(directory: directory, defaults: defaults)
        store.update(provider: "claude", metrics: [
            UsageSnapshotMetric(id: "five_hour", label: "5-hour window", percentUsed: 28, resetsAt: nil)
        ])

        let snapshot = store.currentSnapshot()
        XCTAssertEqual(Set(snapshot.providers.keys), ["claude"])
        XCTAssertEqual(snapshot.preferences?.preferredProvider, "claude")
    }

    func testThresholdAlertsOncePerWindowAndAgainAfterAReset() {
        var alerts = T3CodeAlerts()
        let thresholds = ["grok.weekly": 80]
        let now = date("2026-12-29T23:00:00Z")
        func window(_ percent: Double, resetsAt: Date) -> [T3CodeWindow] {
            [T3CodeWindow(
                info: T3CodeProvider.grok.windows[0], usedPercent: percent, resetsAt: resetsAt, duration: 604_800
            )]
        }
        let first = now.addingTimeInterval(3_600)
        let second = now.addingTimeInterval(8 * 86_400)

        XCTAssertEqual(
            alerts.crossed(.grok, windows: window(85, resetsAt: first), thresholds: thresholds, now: now),
            [ThresholdAlert(provider: "Grok Build", window: "Weekly limit", valueText: "85%")]
        )
        XCTAssertEqual(alerts.crossed(.grok, windows: window(88, resetsAt: first), thresholds: thresholds, now: now), [])
        // Past its reset the old 88% is not usage, so it neither alerts nor blocks the next window.
        let later = now.addingTimeInterval(7_200)
        XCTAssertEqual(alerts.crossed(.grok, windows: window(88, resetsAt: first), thresholds: thresholds, now: later), [])
        XCTAssertEqual(alerts.crossed(.grok, windows: window(90, resetsAt: second), thresholds: thresholds, now: later).count, 1)

        // The same when the Mac slept through the reset and never read the ended window.
        var slept = T3CodeAlerts()
        XCTAssertEqual(slept.crossed(.grok, windows: window(85, resetsAt: first), thresholds: thresholds, now: now).count, 1)
        XCTAssertEqual(slept.crossed(.grok, windows: window(90, resetsAt: second), thresholds: thresholds, now: later).count, 1)
    }

    func testRetiredProviderChoiceIsDroppedWithItsMetrics() {
        defaults.set("cursor", forKey: UsagePresentationDefaults.menuBarProviderKey)
        defaults.set("cursor.api", forKey: UsagePresentationDefaults.menuBarPrimaryMetricKey)
        UsagePresentationDefaults.removeRetiredProvider(from: defaults)
        XCTAssertNil(defaults.string(forKey: UsagePresentationDefaults.menuBarProviderKey))
        XCTAssertNil(defaults.string(forKey: UsagePresentationDefaults.menuBarPrimaryMetricKey))

        defaults.set("grok", forKey: UsagePresentationDefaults.menuBarProviderKey)
        UsagePresentationDefaults.removeRetiredProvider(from: defaults)
        XCTAssertEqual(defaults.string(forKey: UsagePresentationDefaults.menuBarProviderKey), "grok")
    }

    func testAgeLine() {
        let now = date("2026-12-29T23:00:00Z")
        XCTAssertEqual(
            UsageDetailRows.t3CodeCheckedLine(checkedAt: now.addingTimeInterval(-12 * 60), now: now),
            "Checked 12m ago by T3 Code"
        )
        XCTAssertEqual(UsageDetailRows.t3CodeAge(checkedAt: now.addingTimeInterval(-3 * 86_400), now: now), "3d ago")
        XCTAssertEqual(UsageDetailRows.t3CodeAge(checkedAt: now.addingTimeInterval(5), now: now), "just now")
    }
}
