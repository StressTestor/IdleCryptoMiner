import Foundation

enum Mandate: String, CaseIterable, Codable, Identifiable {
    case standard, passive, contracts

    var id: Self { self }
    var title: String {
        switch self {
        case .standard: return "Independent"
        case .passive: return "Compute First"
        case .contracts: return "Lean Lab"
        }
    }
    var detail: String {
        switch self {
        case .standard: return "No changes to production or costs."
        case .passive: return "+25% passive production. Prompt rewards are unchanged."
        case .contracts: return "−25% Compute Contract prices."
        }
    }
    var passiveFactor: Decimal { self == .passive ? d("1.25") : 1 }
    var contractFactor: Decimal { self == .contracts ? d("0.75") : 1 }
}

enum ResearchBranch: String, CaseIterable, Codable, Identifiable {
    case edge, open, cluster

    var id: Self { self }
    var title: String {
        switch self {
        case .edge: return "Edge Models"
        case .open: return "Open Weights"
        case .cluster: return "Giant Clusters"
        }
    }
    var detail: String {
        switch self {
        case .edge: return "−20% model prices, −10% model production."
        case .open: return "+50% prompt rewards, −15% contract prices."
        case .cluster: return "+25% model production, +15% model prices."
        }
    }
    var modelCostFactor: Decimal {
        switch self {
        case .edge: return d("0.8")
        case .cluster: return d("1.15")
        case .open: return 1
        }
    }
    var productionFactor: Decimal {
        switch self {
        case .edge: return d("0.9")
        case .cluster: return d("1.25")
        case .open: return 1
        }
    }
    var tapFactor: Decimal { self == .open ? d("1.5") : 1 }
    var contractFactor: Decimal { self == .open ? d("0.85") : 1 }
}

enum ResearchTransition {
    case carry
    case select(ResearchBranch?)
}

enum ComputeContract: Hashable, Identifiable {
    case batch, quantization(String)

    var id: String {
        switch self {
        case .batch: return "batch"
        case .quantization(let tier): return "quantization.\(tier)"
        }
    }

    var tier: HardwareTier? {
        guard case .quantization(let id) = self else { return nil }
        return GameRules.hardware.first { $0.id == id }
    }

    var title: String {
        tier.map { "Quantization Pass: \($0.name)" } ?? "Batch Prompts"
    }

    var basePrice: Decimal { tier.map { $0.baseCost * 20 } ?? 100 }

    static let available: [Self] = [.batch] + GameRules.hardware.map { .quantization($0.id) }
}

enum PitchSlide: String, CaseIterable, Codable, Identifiable {
    case firstModel, milestone, million, funding, repeatFunding, ipo

    var id: Self { self }
    var title: String {
        switch self {
        case .firstModel: return "The Lab Has Wi-Fi"
        case .milestone: return "Capacity Is a Feeling"
        case .million: return "One Million Reasons"
        case .funding: return "Terms and Conditions Apply"
        case .repeatFunding: return "Recurring Conviction"
        case .ipo: return "Liquidity, Allegedly"
        }
    }
    var caption: String {
        switch self {
        case .firstModel: return "Our first deployment is now someone's production dependency."
        case .milestone: return "Ten copies later, the spreadsheet calls this horizontal scaling."
        case .million: return "The hockey stick has been promoted to the board."
        case .funding: return "The due diligence was a very thoughtful thumbs-up."
        case .repeatFunding: return "Our strongest product-market fit is with the fundraise."
        case .ipo: return "We rang a bell. The models continued generating tokens."
        }
    }
    var requirement: String {
        switch self {
        case .firstModel: return "Buy your first model"
        case .milestone: return "Own 10 of one model"
        case .million: return "Earn 1M Tokens in one run"
        case .funding: return "Complete a Funding Round"
        case .repeatFunding: return "Complete five Funding Rounds"
        case .ipo: return "Complete an IPO"
        }
    }
    var icon: String {
        switch self {
        case .firstModel: return "antenna.radiowaves.left.and.right"
        case .milestone: return "square.stack.3d.up.fill"
        case .million: return "chart.line.uptrend.xyaxis"
        case .funding: return "signature"
        case .repeatFunding: return "repeat.circle.fill"
        case .ipo: return "bell.badge.fill"
        }
    }
}

struct FundingRecap: Codable, Equatable {
    var gained: Int
    var total: Int
    var firstMillion: TimeInterval?
    var previous: TimeInterval?
    var best: TimeInterval?
    var mandate: Mandate?
}

struct RoadmapProgress: Codable {
    var contracts: Set<String> = []
    var mandate: Mandate = .standard
    var research: ResearchBranch?
    var fundingRounds = 0
    var charters = 0
    var runStarted: TimeInterval?
    var firstMillion: TimeInterval?
    var previousMillion: TimeInterval?
    var bestMillion: TimeInterval?
    var latestRecap: FundingRecap?
    var slides: Set<PitchSlide> = []
    var demoSkipped = false
    var demoCompleted = false
    var opsEnabled = false
    var opsReserve: Decimal = 0
    var winter: SideRun?
    var benchmark: SideRun?
    var benchmarkBest: Decimal?
}

enum SideMode: String, Identifiable {
    case winter, benchmark
    var id: Self { self }
    var title: String { self == .winter ? "AI Winter Lab" : "Benchmark Runs" }
    var startingTokens: Decimal { self == .winter ? 25 : 100 }
    func costFactor(_ tier: HardwareTier) -> Decimal {
        guard self == .winter else { return 1 }
        return tier.baseCost >= 18_000 ? d("2.25") : d("1.5")
    }
    var rateFactor: Decimal { self == .winter ? d("0.5") : 1 }
    static let benchmarkDecisions = 30
}

struct SideRun: Codable, Equatable {
    var tokens: Decimal
    var counts: [String: Int] = [:]
    var decisions = 0

    init(_ mode: SideMode) {
        tokens = mode.startingTokens
    }

    var models: [OwnedHardware] {
        GameRules.hardware.map { OwnedHardware(tier: $0, count: counts[$0.id, default: 0]) }
    }

    func isFinished(_ mode: SideMode) -> Bool {
        mode == .benchmark && decisions >= SideMode.benchmarkDecisions
    }

    func rate(_ mode: SideMode) -> Decimal {
        models.reduce(0) { $0 + $1.currentRate } * mode.rateFactor
    }

    mutating func prompt(_ mode: SideMode) -> Bool {
        guard !isFinished(mode) else { return false }
        tokens += max(1, rate(mode) * GameRules.tapFraction)
        if mode == .benchmark { decisions += 1 }
        return true
    }

    mutating func buy(_ mode: SideMode, tier: HardwareTier) -> Bool {
        guard !isFinished(mode) else { return false }
        let count = counts[tier.id, default: 0]
        let price = OwnedHardware(tier: tier, count: count).currentCost * mode.costFactor(tier)
        guard count < Int.max, !price.isNaN, tokens >= price else { return false }
        tokens -= price
        counts[tier.id] = count + 1
        if mode == .benchmark { decisions += 1 }
        return true
    }

    mutating func winterTick(seconds: Int) {
        tokens += accrue(rate: rate(.winter), seconds: seconds, boostedSeconds: 0)
    }
}

struct WelcomeBack {
    let earned: Decimal
    let model: OwnedHardware
    let target: Int
    let multiplier: Int
}
