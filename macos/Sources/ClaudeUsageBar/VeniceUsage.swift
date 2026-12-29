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
    case monthToDate(Double)
    /// Venice only gives spend to Admin keys; an ordinary key still reads its balance.
    case needsAdminKey
    case unavailable(String)

    static let needsAdminKeyText = "Needs Admin key"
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

    /// Nil when Venice sent no dollar balance at all, which is unknown rather than $0.
    func usage(spend: VeniceSpend) -> VeniceUsage? {
        let balances = data.balances
        guard balances.usd != nil || balances.bundledCredits != nil else { return nil }
        return VeniceUsage(
            planCredits: balances.bundledCredits,
            usd: balances.usd,
            diem: balances.diem ?? 0,
            spend: spend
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

    let byDate: [Day]

    func total(in month: VeniceMonth) -> Double {
        byDate.filter { $0.date.hasPrefix(month.prefix) }.reduce(0) { $0 + $1.usd }
    }
}

/// The current month in UTC, as the dates Venice's analytics take.
struct VeniceMonth: Equatable {
    /// "2026-12"
    let prefix: String
    let queryItems: [URLQueryItem]

    init(containing now: Date) {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(secondsFromGMT: 0)!
        func day(_ date: Date) -> String {
            let parts = calendar.dateComponents([.year, .month, .day], from: date)
            return String(format: "%04d-%02d-%02d", parts.year!, parts.month!, parts.day!)
        }
        prefix = String(day(now).prefix(7))
        // Venice doesn't say whether `endDate` is included. Asking through tomorrow and keeping
        // only this month's days can't lose today's spend; Venice ignores a lone `startDate`.
        queryItems = [
            URLQueryItem(name: "startDate", value: prefix + "-01"),
            URLQueryItem(name: "endDate", value: day(now.addingTimeInterval(86_400)))
        ]
    }
}
