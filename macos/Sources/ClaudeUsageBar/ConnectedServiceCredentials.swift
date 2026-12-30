import Foundation

struct ConnectedServiceCredentials: Codable, Equatable {
    var openAISessionToken: String?
    var elevenLabsAPIKey: String?
    var veniceAPIKey: String?

    var isEmpty: Bool {
        openAISessionToken?.isEmpty != false
            && elevenLabsAPIKey?.isEmpty != false
            && veniceAPIKey?.isEmpty != false
    }
}

struct ConnectedServiceCredentialsStore {
    private let fileManager: FileManager
    let directoryURL: URL
    let credentialsFileURL: URL

    init(
        directoryURL: URL = FileManager.default.homeDirectoryForCurrentUser
            .appendingPathComponent(".config/claude-usage-bar", isDirectory: true),
        fileManager: FileManager = .default
    ) {
        self.fileManager = fileManager
        self.directoryURL = directoryURL
        self.credentialsFileURL = directoryURL.appendingPathComponent("service-credentials.json")
    }

    func save(_ credentials: ConnectedServiceCredentials) throws {
        if credentials.isEmpty {
            delete()
            return
        }

        try fileManager.createDirectory(at: directoryURL, withIntermediateDirectories: true)
        try fileManager.setAttributes([.posixPermissions: 0o700], ofItemAtPath: directoryURL.path)
        let data = try JSONEncoder().encode(credentials)
        try data.write(to: credentialsFileURL, options: .atomic)
        try fileManager.setAttributes([.posixPermissions: 0o600], ofItemAtPath: credentialsFileURL.path)
    }

    func load() -> ConnectedServiceCredentials {
        guard let data = try? Data(contentsOf: credentialsFileURL),
              let credentials = try? JSONDecoder().decode(ConnectedServiceCredentials.self, from: data) else {
            return ConnectedServiceCredentials()
        }
        return credentials
    }

    /// Rewrites a file that still holds the Cursor token earlier versions saved, since no
    /// screen can clear it any more.
    func removeRetiredCredentials() {
        guard let data = try? Data(contentsOf: credentialsFileURL),
              let stored = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              stored["cursorSessionToken"] != nil,
              // `load()` reads a file it can't decode as empty, and saving that deletes every login.
              let credentials = try? JSONDecoder().decode(ConnectedServiceCredentials.self, from: data)
        else { return }
        try? save(credentials)
    }

    func delete() {
        try? fileManager.removeItem(at: credentialsFileURL)
    }
}

enum ConnectedTokenNormalizer {
    static func openAI(_ input: String) -> String? {
        let trimmed = input.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }

        if let token = firstMatch(
            in: trimmed,
            pattern: #"(?i)authorization:\s*(?:bearer\s+)?([^'"\s\\]+)"#
        ) {
            return token
        }

        return trimmed.replacingOccurrences(
            of: #"(?i)^bearer\s+"#,
            with: "",
            options: .regularExpression
        )
    }

    static func elevenLabs(_ input: String) -> String? {
        let trimmed = input.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }

        if let key = firstMatch(
            in: trimmed,
            pattern: #"(?i)xi-api-key:\s*([^'"\s\\]+)"#
        ) {
            return key
        }

        if let key = firstMatch(
            in: trimmed,
            pattern: #"(?i)ELEVENLABS_API_KEY\s*=\s*['"]?([^'"\s\\]+)"#
        ) {
            return key
        }

        return trimmed
    }

    static func venice(_ input: String) -> String? {
        let trimmed = input.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        return firstMatch(
            in: trimmed,
            pattern: #"(?i)(?:bearer\s+|VENICE_API_KEY\s*=\s*)['"]?([^'"\s\\]+)"#
        ) ?? trimmed
    }

    private static func firstMatch(in input: String, pattern: String) -> String? {
        guard let expression = try? NSRegularExpression(pattern: pattern),
              let match = expression.firstMatch(
                in: input,
                range: NSRange(input.startIndex..., in: input)
              ),
              match.numberOfRanges > 1,
              let range = Range(match.range(at: 1), in: input) else {
            return nil
        }
        return String(input[range])
    }
}
