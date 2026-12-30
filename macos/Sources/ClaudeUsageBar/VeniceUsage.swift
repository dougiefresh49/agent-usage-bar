import Foundation

/// What a Venice key can still spend, and what the account has spent this month.
struct VeniceUsage: Equatable {
    /// The plan's prepaid credits, in dollars. Venice shows 100 credits per dollar.
    /// Nil, like `usd`, when Venice left it out.
    let planCredits: Double?
    let usd: Double?
    let diem: Double
    var spend: VeniceSpend

    var balance: Double { (planCredits ?? 0) + (usd ?? 0) }
    var diemText: String { diem.formatted(.number.precision(.fractionLength(0...2))) }
}

enum VeniceSpend: Equatable {
    /// `month` is a name such as "December".
    case monthToDate(Double, month: String)
    /// Venice only gives spend to Admin keys; an ordinary key still reads its balance.
    case needsAdminKey
    case unavailable(String)

    static let needsAdminKeyText = "Needs Admin key"

    /// An amount names its month, so one left on a widget past the 1st is still true.
    var label: String {
        guard case .monthToDate(_, let month) = self else { return "Spent this month" }
        return "Spent in \(month)"
    }
}

/// `GET /api_keys/rate_limits`
struct VeniceRateLimitsResponse: Decodable {
    struct Payload: Decodable {
        let balances: Balances
    }

    struct Balances: Decodable {
        let usd: Double?
        let diem: Double?
        let bundledCredits: Double?

        enum CodingKeys: String, CodingKey {
            case usd = "USD"
            case diem = "DIEM"
            case bundledCredits = "BUNDLED_CREDITS"
        }
    }

    let data: Payload

    /// The balance, before the spend is fetched. Nil when Venice sent no dollar balance at all,
    /// which is unknown rather than $0.
    func usage() -> VeniceUsage? {
        let balances = data.balances
        guard balances.usd != nil || balances.bundledCredits != nil else { return nil }
        return VeniceUsage(
            planCredits: balances.bundledCredits,
            usd: balances.usd,
            diem: balances.diem ?? 0,
            spend: .unavailable("")
        )
    }
}

/// `GET /billing/usage-analytics`, in beta.
struct VeniceAnalyticsResponse: Decodable {
    struct Day: Decodable {
        let date: String
        let usd: Double

        enum CodingKeys: String, CodingKey {
            case date
            case usd = "USD"
        }
    }

    /// The range Venice used: "startDate:endDate", or "7d" when it ignored the dates.
    let lookback: String?
    let byDate: [Day]

    /// Nil when the answer isn't for the month asked, which would otherwise add up to a wrong
    /// amount. No days at all is a real $0.
    func total(in month: VeniceMonth) -> Double? {
        if let lookback, lookback.range(of: #"^\d+d$"#, options: .regularExpression) != nil { return nil }
        guard byDate.allSatisfy({
            $0.date.range(of: #"^\d{4}-\d{2}-\d{2}(T|$)"#, options: .regularExpression) != nil
        }) else { return nil }
        return byDate.filter { $0.date.hasPrefix(month.prefix) }.reduce(0) { $0 + $1.usd }
    }
}

/// The current month in UTC, as the dates Venice's analytics take.
struct VeniceMonth: Equatable {
    /// "2026-12"
    let prefix: String
    /// "December"
    let name: String
    let queryItems: [URLQueryItem]

    init(containing now: Date) {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(secondsFromGMT: 0)!
        calendar.locale = Locale(identifier: "en_US_POSIX")
        func day(_ date: Date) -> String {
            let parts = calendar.dateComponents([.year, .month, .day], from: date)
            return String(format: "%04d-%02d-%02d", parts.year!, parts.month!, parts.day!)
        }
        prefix = String(day(now).prefix(7))
        name = calendar.monthSymbols[calendar.component(.month, from: now) - 1]
        // Venice doesn't say whether `endDate` is included. Asking through tomorrow and keeping
        // only this month's days can't lose today's spend; Venice ignores a lone `startDate`.
        queryItems = [
            URLQueryItem(name: "startDate", value: prefix + "-01"),
            URLQueryItem(name: "endDate", value: day(now.addingTimeInterval(86_400)))
        ]
    }
}
