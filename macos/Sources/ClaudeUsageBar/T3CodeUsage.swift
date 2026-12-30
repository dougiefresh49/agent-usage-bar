import Foundation

/// A provider whose usage comes from the file T3 Code saves on this Mac.
/// The app makes no network call for these and holds no credentials.
enum T3CodeProvider: String, CaseIterable, Identifiable {
    case grok
    case antigravity

    var id: Self { self }

    /// T3 Code kept the old driver name "cursor" for the Grok Build CLI. Its `grok.json`
    /// belongs to a different provider.
    var fileName: String {
        switch self {
        case .grok: return "cursor.json"
        case .antigravity: return "antigravity.json"
        }
    }

    var provider: UsageProvider {
        switch self {
        case .grok: return .grok
        case .antigravity: return .antigravity
        }
    }

    /// The windows this app shows, in display order. Labels live here because T3 Code's
    /// own label and kind for Grok Build are leftovers from Cursor.
    var windows: [T3CodeWindowInfo] {
        switch self {
        case .grok:
            return [
                T3CodeWindowInfo(sourceID: "totalPercentUsed", id: "weekly", label: "Weekly limit", shortLabel: "7d")
            ]
        case .antigravity:
            return [
                T3CodeWindowInfo(sourceID: "gemini-5h", id: "gemini-5h", label: "Gemini (5 hour)", shortLabel: "5h"),
                T3CodeWindowInfo(sourceID: "gemini-weekly", id: "gemini-weekly", label: "Gemini (7 day)", shortLabel: "7d"),
                T3CodeWindowInfo(sourceID: "3p-5h", id: "3p-5h", label: "Claude and GPT (5 hour)", shortLabel: "C5h"),
                T3CodeWindowInfo(sourceID: "3p-weekly", id: "3p-weekly", label: "Claude and GPT (7 day)", shortLabel: "C7d")
            ]
        }
    }

    func metricID(_ window: T3CodeWindowInfo) -> String {
        "\(rawValue).\(window.id)"
    }
}

struct T3CodeWindowInfo: Equatable {
    /// The window's id in T3 Code's file.
    let sourceID: String
    /// The window's id in this app's snapshot, and the suffix of its metric id.
    let id: String
    let label: String
    let shortLabel: String
}

struct T3CodeWindow: Equatable {
    let info: T3CodeWindowInfo
    let usedPercent: Double
    let resetsAt: Date?
    let duration: TimeInterval?

    /// The window rolled over after T3 Code read it, so `usedPercent` is not current usage.
    func hasReset(now: Date) -> Bool {
        resetsAt.map { $0 <= now } ?? false
    }

    func currentPercent(now: Date) -> Double? {
        hasReset(now: now) ? nil : usedPercent
    }
}

enum T3CodeUsage: Equatable {
    case known(checkedAt: Date, windows: [T3CodeWindow])
    /// The message says why, and names T3 Code. Unknown is never 0%.
    case unknown(String)

    static let defaultDirectory = FileManager.default.homeDirectoryForCurrentUser
        .appendingPathComponent(".t3/caches", isDirectory: true)

    /// Nil when T3 Code has no file for the provider, which is every Mac without T3 Code.
    /// The provider is then left out of the overview, the snapshot, the widgets and the phone.
    static func load(
        _ source: T3CodeProvider,
        from directory: URL = defaultDirectory
    ) -> T3CodeUsage? {
        let name = source.provider.settingsName
        let url = directory.appendingPathComponent(source.fileName)
        guard FileManager.default.fileExists(atPath: url.path) else {
            return nil
        }
        guard let data = try? Data(contentsOf: url),
              let file = try? JSONDecoder().decode(T3CodeCacheFile.self, from: data) else {
            return .unknown("Unknown: T3 Code's saved usage for \(name) can't be read.")
        }

        let limits = file.usageLimits
        if limits?.needsUsageAccess == true {
            return .unknown("Unknown: T3 Code hasn't been allowed to read \(name) usage.")
        }
        if limits?.unavailable == true {
            return .unknown("Unknown: T3 Code can't read \(name) usage with its current sign-in.")
        }
        let windows = source.windows.compactMap { info -> T3CodeWindow? in
            guard let saved = limits?.windows?.first(where: { $0.id == info.sourceID }),
                  let usedPercent = saved.usedPercent else { return nil }
            return T3CodeWindow(
                info: info,
                usedPercent: usedPercent,
                resetsAt: saved.resetsAt,
                duration: saved.windowDurationMins.map { $0 * 60 }
            )
        }
        if let checkedAt = limits?.checkedAt, !windows.isEmpty {
            return .known(checkedAt: checkedAt, windows: windows)
        }
        return .unknown("Unknown: T3 Code reports no usage for \(name).")
    }
}

/// The part of T3 Code's cache file this app reads. The file also holds an account email
/// under `auth`; leaving it out here keeps it out of everything downstream.
private struct T3CodeCacheFile: Decodable {
    struct Limits: Decodable {
        let checkedAt: Date?
        let windows: [Window]?
        let needsUsageAccess: Bool
        let unavailable: Bool

        enum CodingKeys: String, CodingKey {
            case checkedAt, windows, needsUsageAccess, unavailable
        }

        init(from decoder: Decoder) throws {
            let container = try decoder.container(keyedBy: CodingKeys.self)
            checkedAt = try container.decodeT3Date(forKey: .checkedAt)
            windows = try container.decodeIfPresent([Window].self, forKey: .windows)
            needsUsageAccess = container.isSet(.needsUsageAccess)
            unavailable = container.isSet(.unavailable)
        }
    }

    struct Window: Decodable {
        let id: String
        let usedPercent: Double?
        let resetsAt: Date?
        let windowDurationMins: Double?

        enum CodingKeys: String, CodingKey {
            case id, usedPercent, resetsAt, windowDurationMins
        }

        init(from decoder: Decoder) throws {
            let container = try decoder.container(keyedBy: CodingKeys.self)
            id = try container.decode(String.self, forKey: .id)
            usedPercent = try container.decodeIfPresent(Double.self, forKey: .usedPercent)
            resetsAt = try container.decodeT3Date(forKey: .resetsAt)
            windowDurationMins = try container.decodeIfPresent(Double.self, forKey: .windowDurationMins)
        }
    }

    let usageLimits: Limits?
}

private extension KeyedDecodingContainer {
    /// Nil when absent; throws on a date it can't parse, so a changed format reads as
    /// unreadable instead of as a window that never resets.
    func decodeT3Date(forKey key: Key) throws -> Date? {
        guard let text = try decodeIfPresent(String.self, forKey: key) else { return nil }
        let formatter = ISO8601DateFormatter()
        for options: ISO8601DateFormatter.Options in [
            [.withInternetDateTime, .withFractionalSeconds],
            [.withInternetDateTime]
        ] {
            formatter.formatOptions = options
            if let date = formatter.date(from: text) { return date }
        }
        throw DecodingError.dataCorruptedError(forKey: key, in: self, debugDescription: "Not an ISO 8601 date")
    }

    /// True for `true` or any other value that isn't null or `false`.
    func isSet(_ key: Key) -> Bool {
        if let flag = try? decode(Bool.self, forKey: key) { return flag }
        return contains(key) && (try? decodeNil(forKey: key)) == false
    }
}
