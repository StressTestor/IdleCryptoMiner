import Foundation
import Combine
import SwiftUI

#if canImport(UIKit)
import UIKit
#endif

@main
struct IdleCryptoMinerApp: App {
    init() {
        let selector = UISegmentedControl.appearance()
        selector.setTitleTextAttributes([.foregroundColor: UIColor(Color.consoleSecondary)], for: .normal)
        selector.setTitleTextAttributes([.foregroundColor: UIColor(Color.minerBackground)], for: .selected)
        selector.selectedSegmentTintColor = UIColor(Color.terminalGreen)
    }

    var body: some Scene {
        WindowGroup {
            GameView()
        }
    }
}

struct HardwareTier: Identifiable, Hashable {
    let id: String
    let name: String
    let baseCost: Decimal
    let baseRate: Decimal
}

struct OwnedHardware: Identifiable, Hashable {
    let tier: HardwareTier
    let count: Int

    var id: String { tier.id }
    var name: String { tier.name }
    var baseRate: Decimal { tier.baseRate }

    var currentCost: Decimal {
        tier.baseCost * powDecimal(GameRules.costGrowth, count)
    }

    var currentRate: Decimal {
        tier.baseRate * Decimal(count) * milestoneMultiplier(count)
    }

    func bulkCost(_ quantity: Int) -> Decimal {
        guard quantity > 0 else { return 0 }
        let growth = powDecimal(GameRules.costGrowth, quantity)
        guard !growth.isNaN else { return .nan }
        return currentCost * (growth - 1) / (GameRules.costGrowth - 1)
    }

    func maxAffordable(_ balance: Decimal, costFactor: Decimal = 1) -> Int {
        var low = 0
        let limit = Int.max - count
        var high = min(1, limit)
        func affordable(_ n: Int) -> Bool {
            let cost = bulkCost(n) * costFactor
            return !cost.isNaN && cost <= balance
        }
        while high < limit && affordable(high) {
            low = high
            high = high > limit / 2 ? limit : high * 2
        }
        while low < high {
            let mid = low + (high - low) / 2 + (high - low) % 2
            if affordable(mid) { low = mid } else { high = mid - 1 }
        }
        return low
    }
}

enum GameRules {
    static let hardware: [HardwareTier] = [
        HardwareTier(id: "cpu", name: "ChatGTP-2", baseCost: d("10"), baseRate: d("0.1")),
        HardwareTier(id: "gpu1", name: "Lame-a 3 8B", baseCost: d("120"), baseRate: d("1.5")),
        HardwareTier(id: "gpu2", name: "Mistrial Medium", baseCost: d("1500"), baseRate: d("24")),
        HardwareTier(id: "asic", name: "Jeminai Ultra", baseCost: d("18000"), baseRate: d("360")),
        HardwareTier(id: "rig", name: "Clawd Opus", baseCost: d("220000"), baseRate: d("5500")),
        HardwareTier(id: "rack", name: "DeepSeekr R1", baseCost: d("2600000"), baseRate: d("83000")),
        HardwareTier(id: "datacenter", name: "Grock 4 Heavy", baseCost: d("32000000"), baseRate: d("1300000")),
        HardwareTier(id: "quantum", name: "GPT-∞ (Totally AGI)", baseCost: d("400000000"), baseRate: d("20000000"))
    ]

    static let costGrowth = d("1.15")
    static let tapFraction = d("0.10")
    static let prestigeThreshold = d("1000000")
    static let coreBonus = d("0.10")
    static let boostMultiplier = d("2")
    static let boostDuration: TimeInterval = 5 * 60
    static let boostCooldown: TimeInterval = 5 * 60
    static let offlineCap: TimeInterval = 8 * 60 * 60
    static let offlineDialogMin: TimeInterval = 60
    static let autoSaveEvery: TimeInterval = 20
}

private struct SaveGame: Codable {
    var version: Int
    var hash: Decimal
    var counts: [String: Int]
    var runEarned: Decimal
    var prestigeCores: Int
    var boostEnd: TimeInterval
    var lastSave: TimeInterval
    var effectsMuted: Bool
    var roadmap: RoadmapProgress? = nil
    var pendingWelcome: Decimal? = nil
}

@MainActor
final class GameStore: ObservableObject {
    @Published private(set) var hash: Decimal = 0
    @Published private(set) var counts: [String: Int] = [:]
    @Published private(set) var runEarned: Decimal = 0
    @Published private(set) var prestigeCores: Int = 0
    @Published private(set) var boostEnd: Date = .distantPast
    @Published private(set) var offlineEarnings: Decimal = 0
    @Published private(set) var effectsMuted: Bool = false
    @Published private(set) var roadmap = RoadmapProgress()

    private let defaults: UserDefaults?
    private var suspendedAt: Date?
    private let saveKey = "idleCryptoMiner.save.v1"
    private var lastTick = Date()
    private var lastAutoSave = Date()

    init(defaults: UserDefaults = .standard, now: Date = Date()) {
        self.defaults = defaults
        #if DEBUG
        let arguments = ProcessInfo.processInfo.arguments
        if arguments.contains("--uitesting") {
            if arguments.contains("--fresh-save") { defaults.removeObject(forKey: saveKey) }
            if arguments.contains("--seed-save") || arguments.contains("--ipo-save") {
                let forIPO = arguments.contains("--ipo-save")
                let tokens: Decimal = forIPO ? 10_000_000 : 1_000_000
                var progress = RoadmapProgress()
                if forIPO {
                    progress.fundingRounds = 5
                    progress.demoCompleted = true
                    progress.research = .edge
                }
                let seed = SaveGame(version: 1, hash: tokens, counts: [:], runEarned: tokens,
                                    prestigeCores: forIPO ? 25 : 0, boostEnd: 0,
                                    lastSave: now.timeIntervalSince1970, effectsMuted: true,
                                    roadmap: forIPO ? progress : nil)
                defaults.set(try? JSONEncoder().encode(seed), forKey: saveKey)
            }
            if arguments.contains("--offline-save"),
               let data = defaults.data(forKey: saveKey),
               var state = try? JSONDecoder().decode(SaveGame.self, from: data) {
                state.lastSave -= 120
                defaults.set(try? JSONEncoder().encode(state), forKey: saveKey)
            }
        }
        #endif
        load(at: now)
    }

    private init(sandbox snapshot: SaveGame, at now: Date) {
        defaults = nil
        restore(snapshot, at: now)
        roadmap.opsEnabled = false
        offlineEarnings = 0
    }

    func makeSandbox(at now: Date = Date()) -> GameStore {
        GameStore(sandbox: snapshot(at: now), at: now)
    }

    var ownedHardware: [OwnedHardware] {
        GameRules.hardware.map { tier in
            OwnedHardware(tier: tier, count: counts[tier.id, default: 0])
        }
    }

    var passiveRate: Decimal {
        ownedHardware.reduce(0) { $0 + modelRate($1) }
    }

    func modelRate(_ hardware: OwnedHardware) -> Decimal {
        let contractFactor: Decimal = owns(.quantization(hardware.id)) ? 2 : 1
        return hardware.currentRate * contractFactor * (roadmap.research?.productionFactor ?? 1)
    }

    var prestigeMultiplier: Decimal {
        Decimal(1) + (Decimal(prestigeCores) * GameRules.coreBonus)
    }

    var effectiveRate: Decimal {
        passiveRate * prestigeMultiplier * roadmap.mandate.passiveFactor
    }

    func productionRate(at now: Date) -> Decimal {
        effectiveRate * (isBoostActive(at: now) ? GameRules.boostMultiplier : 1)
    }

    var pendingCores: Int {
        prestigeCoresFor(runEarned)
    }

    func tick(at now: Date = Date()) {
        guard suspendedAt == nil else { return }
        let elapsed = max(0, Int(now.timeIntervalSince(lastTick)))
        guard elapsed > 0 else { return }

        let end = lastTick.addingTimeInterval(TimeInterval(elapsed))
        let boosted = boostedSeconds(from: lastTick, to: end, boostEnd: boostEnd)
        creditProduction(from: lastTick, seconds: elapsed, boosted: boosted)
        lastTick = end
        if roadmap.opsEnabled {
            reinvest(at: end)
        }

        if now.timeIntervalSince(lastAutoSave) >= GameRules.autoSaveEvery {
            save(at: now)
            lastAutoSave = now
        }
    }

    func promptReward(at now: Date = Date()) -> Decimal {
        let passiveTap = passiveRate * GameRules.tapFraction
        var amount = passiveTap > 1 ? passiveTap : 1
        amount *= prestigeMultiplier
        if isBoostActive(at: now) {
            amount *= GameRules.boostMultiplier
        }
        return amount * (owns(.batch) ? 2 : 1) * (roadmap.research?.tapFactor ?? 1)
    }

    func manualMine(at now: Date = Date()) {
        let hadFirstMillion = roadmap.firstMillion != nil
        addHash(promptReward(at: now), at: now)
        if !hadFirstMillion && roadmap.firstMillion != nil { save(at: now) }
    }

    var modelCostFactor: Decimal { roadmap.research?.modelCostFactor ?? 1 }

    func modelCost(_ hardware: OwnedHardware, quantity: Int) -> Decimal {
        hardware.bulkCost(quantity) * modelCostFactor
    }

    @discardableResult
    func buy(_ hardware: OwnedHardware, quantity: Int = 1, at now: Date = Date()) -> Bool {
        let current = OwnedHardware(tier: hardware.tier, count: counts[hardware.id, default: 0])
        let cost = modelCost(current, quantity: quantity)
        guard quantity > 0, quantity <= Int.max - current.count, !cost.isNaN, hash >= cost else { return false }
        hash -= cost
        counts[hardware.id, default: 0] += quantity
        updateSlides()
        save(at: now)
        return true
    }

    @discardableResult
    func activateBoost(at now: Date = Date()) -> Bool {
        guard !isBoostActive(at: now), cooldownRemaining(at: now) == 0 else {
            return false
        }
        boostEnd = now.addingTimeInterval(GameRules.boostDuration)
        save(at: now)
        return true
    }

    @discardableResult
    func prestige(mandate: Mandate? = nil, research: ResearchTransition = .carry, at now: Date = Date()) -> Bool {
        let gained = min(pendingCores, Int.max - prestigeCores)
        guard pendingCores > 0 else { return false }
        prestigeCores += gained
        if roadmap.fundingRounds < Int.max { roadmap.fundingRounds += 1 }
        if let mandate { roadmap.mandate = mandate }
        roadmap.demoCompleted = true
        if let time = roadmap.firstMillion {
            roadmap.bestMillion = min(time, roadmap.bestMillion ?? time)
        }
        roadmap.latestRecap = FundingRecap(gained: gained, total: prestigeCores,
            firstMillion: roadmap.firstMillion, previous: roadmap.previousMillion, best: roadmap.bestMillion,
            mandate: roadmap.mandate)
        roadmap.previousMillion = roadmap.firstMillion
        updateSlides()
        resetRun(at: now, retainResearch: roadmap.charters > 0)
        if roadmap.charters > 0, case .select(let branch) = research { roadmap.research = branch }
        save(at: now)
        return true
    }

    private func resetRun(at now: Date, retainResearch: Bool = false) {
        hash = 0
        counts = [:]
        runEarned = 0
        boostEnd = .distantPast
        offlineEarnings = 0
        roadmap.contracts = []
        if !retainResearch { roadmap.research = nil }
        roadmap.runStarted = now.timeIntervalSince1970
        roadmap.firstMillion = nil
        lastTick = now
        lastAutoSave = now
    }

    func resetProgress() {
        prestigeCores = 0
        roadmap = RoadmapProgress()
        resetRun(at: Date())
        save()
    }

    func setEffectsMuted(_ muted: Bool) {
        effectsMuted = muted
        save()
    }

    func clearOfflineEarnings() {
        offlineEarnings = 0
        save()
    }

    func isBoostActive(at now: Date = Date()) -> Bool {
        now < boostEnd
    }

    func boostRemaining(at now: Date = Date()) -> Int {
        max(0, Int(ceil(boostEnd.timeIntervalSince(now))))
    }

    func cooldownRemaining(at now: Date = Date()) -> Int {
        guard !isBoostActive(at: now) else { return 0 }
        let cooldownEnd = boostEnd.addingTimeInterval(GameRules.boostCooldown)
        return max(0, Int(ceil(cooldownEnd.timeIntervalSince(now))))
    }

    func save(at now: Date = Date()) {
        guard let defaults, suspendedAt == nil,
              let data = try? JSONEncoder().encode(snapshot(at: now)) else { return }
        defaults.set(data, forKey: saveKey)
    }

    private func snapshot(at now: Date) -> SaveGame {
        SaveGame(
            version: 1,
            hash: hash,
            counts: counts,
            runEarned: runEarned,
            prestigeCores: prestigeCores,
            boostEnd: boostEnd.timeIntervalSince1970,
            lastSave: now.timeIntervalSince1970,
            effectsMuted: effectsMuted,
            roadmap: roadmap,
            pendingWelcome: offlineEarnings > 0 ? offlineEarnings : nil
        )
    }

    private func load(at now: Date) {
        guard
            let data = defaults?.data(forKey: saveKey),
            let loaded = try? JSONDecoder().decode(SaveGame.self, from: data)
        else {
            lastTick = now
            lastAutoSave = now
            roadmap.runStarted = now.timeIntervalSince1970
            save(at: now)
            return
        }

        restore(loaded, at: now)
        creditOffline(from: Date(timeIntervalSince1970: loaded.lastSave), to: now)
        save(at: now)
    }

    private func restore(_ loaded: SaveGame, at now: Date) {
        hash = max(loaded.hash, 0)
        counts = loaded.counts.filter { !$0.key.isEmpty && $0.value >= 0 }
        runEarned = max(loaded.runEarned, 0)
        prestigeCores = max(loaded.prestigeCores, 0)
        boostEnd = Date(timeIntervalSince1970: loaded.boostEnd)
        effectsMuted = loaded.effectsMuted
        roadmap = loaded.roadmap ?? RoadmapProgress()
        offlineEarnings = max(0, loaded.pendingWelcome ?? 0)
        if loaded.roadmap == nil && prestigeCores > 0 {
            roadmap.fundingRounds = 1
            roadmap.demoCompleted = true
            roadmap.slides.insert(.million)
        }
        if roadmap.runStarted == nil && runEarned == 0 {
            roadmap.runStarted = now.timeIntervalSince1970
        }
        updateSlides()
        lastTick = now
        lastAutoSave = now
    }

    private func creditOffline(from start: Date, to now: Date) {
        let away = max(0, now.timeIntervalSince(start))
        if away > 0 {
            let creditedSeconds = min(away, GameRules.offlineCap)
            let cappedEnd = start.addingTimeInterval(creditedSeconds)
            let boosted = boostedSeconds(from: start, to: cappedEnd, boostEnd: boostEnd)
            let earned = creditProduction(from: start, seconds: Int(creditedSeconds), boosted: boosted)
            if away >= GameRules.offlineDialogMin, earned > 0 {
                offlineEarnings += earned
            }
        }
    }

    func suspend() {
        guard suspendedAt == nil else { return }
        save(at: lastTick)
        suspendedAt = lastTick
    }

    func resume(at now: Date = Date(), creditEarnings: Bool = true) {
        guard let start = suspendedAt else { return }
        suspendedAt = nil
        if creditEarnings { creditOffline(from: start, to: now) }
        lastTick = now
        lastAutoSave = now
        save(at: now)
    }

    private func addHash(_ amount: Decimal, at now: Date) {
        guard amount > 0, !amount.isNaN else { return }
        if !(hash + amount).isNaN { hash += amount }
        if !(runEarned + amount).isNaN { runEarned += amount }
        if runEarned >= GameRules.prestigeThreshold && !roadmap.slides.contains(.million) {
            updateSlides()
        }
        if roadmap.firstMillion == nil, runEarned >= GameRules.prestigeThreshold,
           let start = roadmap.runStarted {
            roadmap.firstMillion = max(0, now.timeIntervalSince1970 - start)
        }
    }

    @discardableResult
    private func creditProduction(from start: Date, seconds: Int, boosted: Int) -> Decimal {
        let rate = effectiveRate
        let amount = accrue(rate: rate, seconds: seconds, boostedSeconds: boosted)
        guard !amount.isNaN, amount > 0 else { return 0 }
        var observedAt = start.addingTimeInterval(TimeInterval(seconds))
        if roadmap.firstMillion == nil, roadmap.runStarted != nil,
           runEarned < GameRules.prestigeThreshold, runEarned + amount >= GameRules.prestigeThreshold {
            let remaining = GameRules.prestigeThreshold - runEarned
            let boostRate = rate * GameRules.boostMultiplier
            let boostCredit = boostRate * Decimal(boosted)
            let crossing = remaining <= boostCredit
                ? remaining / boostRate
                : Decimal(boosted) + (remaining - boostCredit) / rate
            let time = NSDecimalNumber(decimal: crossing).doubleValue.rounded(.up)
            if time.isFinite { observedAt = start.addingTimeInterval(min(TimeInterval(seconds), time)) }
        }
        let balanceBefore = hash
        addHash(amount, at: observedAt)
        return hash - balanceBefore
    }

    private func updateSlides() {
        var slides = roadmap.slides
        if counts.values.contains(where: { $0 > 0 }) { slides.insert(.firstModel) }
        if counts.values.contains(where: { $0 >= 10 }) { slides.insert(.milestone) }
        if runEarned >= GameRules.prestigeThreshold { slides.insert(.million) }
        if roadmap.fundingRounds > 0 { slides.insert(.funding) }
        if roadmap.fundingRounds >= 5 { slides.insert(.repeatFunding) }
        if roadmap.charters > 0 { slides.insert(.ipo) }
        if slides != roadmap.slides { roadmap.slides = slides }
    }

    var welcomeBack: WelcomeBack? {
        guard offlineEarnings > 0 else { return nil }
        let choices = ownedHardware.filter { $0.count > 0 }
        guard let model = choices.min(by: {
            milestoneProgress($0.count).next - $0.count < milestoneProgress($1.count).next - $1.count
        }) else { return nil }
        let milestone = milestoneProgress(model.count)
        return WelcomeBack(earned: offlineEarnings, model: model, target: milestone.next, multiplier: milestone.factor)
    }

    var demoStep: Int? {
        guard !roadmap.demoSkipped, !roadmap.demoCompleted else { return nil }
        if roadmap.slides.contains(.milestone) { return 3 }
        if roadmap.slides.contains(.firstModel) { return 2 }
        return 1
    }

    func endDemo(skipped: Bool) {
        if skipped { roadmap.demoSkipped = true }
        else if demoStep == 3 { roadmap.demoCompleted = true }
        save()
    }

    func owns(_ contract: ComputeContract) -> Bool {
        roadmap.contracts.contains(contract.id)
    }

    func contractPrice(_ contract: ComputeContract) -> Decimal {
        contract.basePrice * roadmap.mandate.contractFactor * (roadmap.research?.contractFactor ?? 1)
    }

    func contractGain(_ contract: ComputeContract) -> Decimal {
        if case .batch = contract { return promptReward(at: .distantFuture) / (owns(contract) ? 2 : 1) }
        guard let model = ownedHardware.first(where: { $0.id == contract.tier?.id }) else { return 0 }
        return modelRate(model) * prestigeMultiplier * roadmap.mandate.passiveFactor / (owns(contract) ? 2 : 1)
    }

    func canBuy(_ contract: ComputeContract) -> Bool {
        guard !owns(contract), hash >= contractPrice(contract) else { return false }
        if case .quantization(let id) = contract {
            return contract.tier != nil && counts[id, default: 0] > 0
        }
        return true
    }

    @discardableResult
    func buy(_ contract: ComputeContract) -> Bool {
        guard canBuy(contract) else { return false }
        hash -= contractPrice(contract)
        roadmap.contracts.insert(contract.id)
        save()
        return true
    }

    func setOps(enabled: Bool, reserve: Decimal) {
        guard !reserve.isNaN, reserve >= 0 else { return }
        roadmap.opsEnabled = enabled
        roadmap.opsReserve = reserve
        save()
    }

    private func reinvest(at now: Date) {
        let available = hash - roadmap.opsReserve
        guard available > 0 else { return }
        var best: OwnedHardware?
        var bestValue: Decimal = 0
        for model in ownedHardware where model.count < Int.max {
            let cost = modelCost(model, quantity: 1)
            guard !cost.isNaN, cost > 0, cost <= available else { continue }
            let next = OwnedHardware(tier: model.tier, count: model.count + 1)
            let value = (modelRate(next) - modelRate(model)) / cost
            if !value.isNaN, value > bestValue {
                best = model
                bestValue = value
            }
        }
        if let best { _ = buy(best, at: now) }
    }

    var canResearch: Bool { roadmap.fundingRounds > 0 }
    var canChooseResearch: Bool { canResearch && (roadmap.research == nil || defaults == nil) }

    func selectResearch(_ branch: ResearchBranch?) {
        guard canChooseResearch else { return }
        roadmap.research = branch
        save()
    }

    func selectSandboxMandate(_ mandate: Mandate) {
        guard defaults == nil else { return }
        roadmap.mandate = mandate
    }

    var canIPO: Bool {
        roadmap.charters == 0 && roadmap.fundingRounds >= 5 && prestigeCores >= 25 && runEarned >= 10_000_000
    }

    @discardableResult
    func incorporate(at now: Date = Date()) -> Bool {
        guard canIPO else { return false }
        roadmap.charters += 1
        prestigeCores = 0
        roadmap.mandate = .standard
        resetRun(at: now, retainResearch: true)
        updateSlides()
        save(at: now)
        return true
    }

    func sideRun(_ mode: SideMode) -> SideRun? {
        mode == .winter ? roadmap.winter : roadmap.benchmark
    }

    func startSideRun(_ mode: SideMode) {
        replaceSideRun(SideRun(mode), mode: mode)
    }

    func sidePrompt(_ mode: SideMode) {
        guard var run = sideRun(mode), run.prompt(mode) else { return }
        replaceSideRun(run, mode: mode)
    }

    func buySideModel(_ model: HardwareTier, mode: SideMode) {
        guard var run = sideRun(mode), run.buy(mode, tier: model) else { return }
        replaceSideRun(run, mode: mode)
    }

    func tickWinter(seconds: Int) {
        guard var run = roadmap.winter else { return }
        run.winterTick(seconds: seconds)
        if run != roadmap.winter { replaceSideRun(run, mode: .winter) }
    }

    private func replaceSideRun(_ run: SideRun, mode: SideMode) {
        if mode == .winter {
            roadmap.winter = run
        } else {
            roadmap.benchmark = run
            if run.isFinished(mode) {
                let score = run.rate(mode)
                roadmap.benchmarkBest = max(score, roadmap.benchmarkBest ?? 0)
            }
        }
        save()
    }
}

struct GameView: View {
    @StateObject private var store = GameStore()
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @AccessibilityFocusState private var focusedModel: String?

    @State private var now = Date()
    @State private var route: LabRoute?
    @State private var promptReceipt = PromptReceipt()
    @State private var purchaseReceipt: ModelPurchaseReceipt?

    private let ticker = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    var body: some View {
        ScrollViewReader { scroll in
            ScrollView {
                VStack(spacing: 18) {
                    header

                    if let welcome = store.welcomeBack {
                        WelcomeCard(welcome: welcome, dismiss: store.clearOfflineEarnings) {
                            store.clearOfflineEarnings()
                            showModel(welcome.model.id, in: scroll)
                        }
                    }

                    PromptConsole(
                        reward: store.promptReward(at: now),
                        receipt: promptReceipt,
                        rack: LabRackProgress(ownedCounts: store.ownedHardware.map(\.count)),
                        rate: store.productionRate(at: now),
                        milestone: nextMilestoneModel,
                        onTap: sendPrompt
                    ) { model in
                        showModel(model.id, in: scroll)
                    }

                    actionButtons

                    if let step = store.demoStep {
                        DemoDayCard(step: step, openModel: {
                            let model = store.ownedHardware.max(by: { $0.count < $1.count })
                            showModel(model?.id ?? "cpu", in: scroll)
                        }, openFunding: { route = .funding }, skip: { store.endDemo(skipped: true) })
                    }

                    Button {
                        route = .desk
                    } label: {
                        Label("Lab Desk", systemImage: "square.grid.2x2")
                            .font(.headline.monospaced())
                            .frame(maxWidth: .infinity, minHeight: 48)
                    }
                    .buttonStyle(.bordered)
                    .tint(.terminalGreen)
                    .accessibilityIdentifier("labDesk")

                    hardwareShop

                    Button("Settings") { route = .settings }
                        .font(.footnote.monospaced())
                        .foregroundStyle(.secondary)
                        .frame(minHeight: 44)
                        .accessibilityIdentifier("settings")
                }
                .padding(16)
            }
        }
        .background {
            LinearGradient(colors: [.panel, .minerBackground, .minerBackground],
                           startPoint: .topTrailing, endPoint: .bottomLeading)
                .ignoresSafeArea()
        }
        .foregroundStyle(Color.terminalGreen)
        .preferredColorScheme(.dark)
        .onReceive(ticker) { date in
            guard scenePhase == .active else { return }
            now = date
            store.tick(at: date)
        }
        .onChange(of: scenePhase) { phase in
            if phase == .active {
                now = Date()
                store.resume(at: now)
            } else if phase == .background {
                store.suspend()
            }
        }
        .onChange(of: store.roadmap.runStarted) { _ in
            promptReceipt = PromptReceipt()
            purchaseReceipt = nil
        }
        .sheet(item: $route) { sheet in
            switch sheet {
            case .settings: SettingsView(store: store)
            case .desk: LabDeskView(store: store)
            case .funding: FundingView(store: store)
            }
        }
    }

    private func showModel(_ id: String, in scroll: ScrollViewProxy) {
        withAnimation(reduceMotion ? nil : .default) { scroll.scrollTo(id, anchor: .center) }
        focusedModel = id
    }

    private func sendPrompt() {
        let before = store.hash
        store.manualMine(at: now)
        let credited = store.hash - before
        if credited > 0 {
            promptReceipt.add(credited, at: ProcessInfo.processInfo.systemUptime)
        }
        feedback(.light, muted: store.effectsMuted)
    }

    private var nextMilestoneModel: OwnedHardware? {
        let models = store.ownedHardware
        return models.filter { $0.count > 0 }.min {
            milestoneProgress($0.count).next - $0.count < milestoneProgress($1.count).next - $1.count
        } ?? models.first
    }

    private func buyModel(_ hardware: OwnedHardware, quantity: Int) {
        let before = store.productionRate(at: now)
        guard store.buy(hardware, quantity: quantity, at: now) else { return }
        let newCount = hardware.count + quantity
        let reached = milestoneProgress(newCount).previous
        let crossed = reached > milestoneProgress(hardware.count).previous
        purchaseReceipt = ModelPurchaseReceipt(
            modelID: hardware.id, rateGain: store.productionRate(at: now) - before,
            milestone: crossed ? reached : nil, multiplier: milestoneMultiplier(newCount)
        )
        feedback(crossed ? .medium : .light, muted: store.effectsMuted)
    }

    private var header: some View {
        VStack(spacing: 8) {
            ViewThatFits(in: .horizontal) {
                HStack {
                    balance.fixedSize(horizontal: true, vertical: false)
                    Spacer()
                    rates.fixedSize(horizontal: true, vertical: false)
                }
                VStack(alignment: .leading, spacing: 8) { balance; rates }
                    .frame(maxWidth: .infinity, alignment: .leading)
            }

            if store.prestigeCores > 0 {
                HStack {
                    Text("VC MULTIPLIER")
                    Spacer()
                    Text("x\(formatMultiplier(store.prestigeMultiplier))")
                }
                .font(.caption.monospaced())
                .foregroundStyle(Color.forkCyan)
                .padding(10)
                .background(Color.panel, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            }
        }
        .padding(14)
        .background(Color.minerBackground.opacity(0.56), in: RoundedRectangle(cornerRadius: 16))
        .overlay { RoundedRectangle(cornerRadius: 16).strokeBorder(Color.forkCyan.opacity(0.18)) }
    }

    private var balance: some View {
        let amount = formatHash(store.hash)
        let unit = amount == "1" ? "TOKEN" : "TOKENS"
        return VStack(alignment: .leading, spacing: 4) {
            Label("AI BUBBLE", systemImage: "circle.hexagongrid.fill")
                .font(.caption.monospaced().weight(.semibold))
                .foregroundStyle(Color.forkCyan)
                .accessibilityLabel("AI Bubble")
                .accessibilityAddTraits(.isHeader)
            Text("\(amount) \(unit)")
                .accessibilityIdentifier("tokenBalance")
                .font(.largeTitle.monospaced().bold())
                .monospacedDigit()
        }
    }

    private var rates: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("+\(readableTokens(store.productionRate(at: now))) Tokens/sec")
                .accessibilityIdentifier("productionRate")
                .font(.callout.monospaced())
            Text(vcBillionsLabel(store.prestigeCores))
                .accessibilityIdentifier("vcBillions")
                .font(.caption.monospaced())
                .foregroundStyle(Color.forkCyan)
        }
    }

    private var actionButtons: some View {
        VStack(spacing: 10) {
            let boostActive = store.isBoostActive(at: now)
            let cooldown = store.cooldownRemaining(at: now)
            let title = boostTitle(active: boostActive, cooldown: cooldown)
            Button {
                if store.activateBoost(at: now) {
                    feedback(.medium, muted: store.effectsMuted)
                }
            } label: {
                Label(title, systemImage: boostActive ? "bolt.fill" : cooldown > 0 ? "timer" : "bolt")
                    .font(.headline.monospaced())
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
                    .frame(minHeight: 50)
                    .multilineTextAlignment(.center)
            }
            .buttonStyle(FilledTerminalButtonStyle(color: boostActive ? .milestoneAmber : .terminalGreen,
                                                  disabled: boostActive || cooldown > 0))
            .disabled(boostActive || cooldown > 0)
            .accessibilityLabel(title)
            .accessibilityIdentifier("hypeCycle")

            Button {
                route = .funding
            } label: {
                Text(store.pendingCores > 0 ? "FUNDING ROUND (+\(store.pendingCores))" : "FUNDING ROUND (LOCKED)")
                    .font(.headline.monospaced())
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
                    .frame(minHeight: 50)
                    .multilineTextAlignment(.center)
            }
            .buttonStyle(FilledTerminalButtonStyle(color: .forkCyan, disabled: store.pendingCores == 0))
            .disabled(store.pendingCores == 0)
            .accessibilityIdentifier("fundingRound")
            Text(prestigePreview(store.runEarned, previouslyFunded: store.canResearch))
                .font(.caption.monospaced())
                .accessibilityIdentifier("fundingPreview")
        }
    }

    @State private var bulk = 1

    private var hardwareShop: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("MODEL SHOP")
                .font(.headline.monospaced())
                .accessibilityAddTraits(.isHeader)

            Picker("Buy quantity", selection: $bulk) {
                Text("x1").tag(1).accessibilityIdentifier("bulk.1")
                Text("x10").tag(10).accessibilityIdentifier("bulk.10")
                Text("x100").tag(100).accessibilityIdentifier("bulk.100")
                Text("Max").tag(0).accessibilityIdentifier("bulk.0")
            }
            .pickerStyle(.segmented)
            .accessibilityIdentifier("bulkSelector")

            ForEach(store.ownedHardware) { hardware in
                let quantity = bulk == 0 ? hardware.maxAffordable(store.hash, costFactor: store.modelCostFactor) : bulk
                let cost = store.modelCost(hardware, quantity: max(1, quantity))
                HardwareRow(
                    hardware: hardware,
                    canAfford: quantity > 0 && !cost.isNaN && store.hash >= cost,
                    cost: cost,
                    rate: store.modelRate(hardware),
                    buyLabel: bulk == 0 ? (quantity > 0 ? "Max (\(quantity)) " : "Max ") : "",
                    maxQuantity: bulk == 0 ? quantity : nil,
                    focus: $focusedModel,
                    receipt: purchaseReceipt?.modelID == hardware.id ? purchaseReceipt : nil
                ) {
                    buyModel(hardware, quantity: quantity)
                }
                .id(hardware.id)
            }
        }
    }

    private func boostTitle(active: Bool, cooldown: Int) -> String {
        if active {
            return "HYPE CYCLE ACTIVE: \(store.boostRemaining(at: now))s"
        }
        if cooldown > 0 {
            return "COOLDOWN: \(cooldown)s"
        }
        return "HYPE CYCLE (2x FOR 5 MIN)"
    }
}

struct HardwareRow: View {
    let hardware: OwnedHardware
    let canAfford: Bool
    let cost: Decimal
    let rate: Decimal
    let buyLabel: String
    let maxQuantity: Int?
    let focus: AccessibilityFocusState<String?>.Binding
    let receipt: ModelPurchaseReceipt?
    let onBuy: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 12) {
                    stats
                    Spacer(minLength: 0)
                    buyButton
                }
                VStack(alignment: .leading, spacing: 10) {
                    stats
                    buyButton
                }
            }
            if let receipt {
                PurchaseReceiptView(receipt: receipt)
            }
        }
        .padding(14)
        .background(Color.panel, in: RoundedRectangle(cornerRadius: 14))
        .overlay {
            RoundedRectangle(cornerRadius: 14).strokeBorder(Color.forkCyan.opacity(0.18))
                .allowsHitTesting(false)
        }
    }

    private var stats: some View {
        let goal = milestoneProgress(hardware.count)
        return VStack(alignment: .leading, spacing: 5) {
            Text(hardware.name)
                .font(.body.monospaced().weight(.semibold))
                .foregroundStyle(.white)
            Text(hardware.count == 0
                 ? "+\(readableTokens(hardware.baseRate)) Tokens/sec · base rate"
                 : "\(readableTokens(rate)) Tokens/sec · model rate")
                .font(.caption.monospaced())
                .foregroundStyle(Color.consoleSecondary)
            Text("Owned: \(hardware.count) · \(hardware.count)/\(goal.next)")
                .font(.caption.monospaced())
                .foregroundStyle(Color.forkCyan)
            ProgressView(value: Double(hardware.count - goal.previous), total: Double(goal.next - goal.previous))
                .tint(.forkCyan)
                .accessibilityHidden(true)
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("modelStats.\(hardware.id)")
        .accessibilityFocused(focus, equals: hardware.id)
    }

    private var buyButton: some View {
        Button(action: onBuy) {
            VStack(spacing: 4) {
                Label(canAfford ? "Buy" : "Can't buy", systemImage: canAfford ? "plus" : "lock.fill")
                    .font(.caption.monospaced().weight(.semibold))
                Text(buyLabel + formatHash(cost))
                    .font(.footnote.monospaced().bold())
            }
            .multilineTextAlignment(.center)
            .foregroundStyle(canAfford ? Color.minerBackground : Color.consoleSecondary)
            .padding(8)
            .frame(minWidth: 82, minHeight: 44)
            .background(canAfford ? Color.terminalGreen : Color.minerBackground,
                        in: RoundedRectangle(cornerRadius: 10))
        }
        .buttonStyle(ShopBuyButtonStyle())
        .disabled(!canAfford)
        .accessibilityLabel("Buy \(hardware.name), \(maxQuantity.map { "Max quantity \($0), " } ?? "")cost \(formatHash(cost)), owned \(hardware.count)")
        .accessibilityValue("\(hardware.count)/\(milestoneProgress(hardware.count).next), next x\(milestoneProgress(hardware.count).factor), multiplier x\(formatHash(milestoneMultiplier(hardware.count)))")
        .accessibilityIdentifier("model.\(hardware.id)")
    }
}

private struct ShopBuyButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.opacity(configuration.isPressed ? 0.82 : 1)
    }
}

struct SettingsView: View {
    @ObservedObject var store: GameStore
    @Environment(\.dismiss) private var dismiss
    @State private var confirmReset = false

    var body: some View {
        NavigationStack {
            Form {
                Section("Effects") {
                    Toggle(
                        "Haptics",
                        isOn: Binding(
                            get: { !store.effectsMuted },
                            set: { store.setEffectsMuted(!$0) }
                        )
                    )
                }

                Section("Save") {
                    Button("Reset Progress", role: .destructive) {
                        confirmReset = true
                    }
                    .accessibilityIdentifier("resetProgress")
                }

                Section("Disclosure") {
                    Text("Simulation game. No real AI was harmed. Not affiliated with any actual AI company. No backend, real money, investing, gambling, or financial advice.")
                        .font(.footnote)
                }
            }
            .navigationTitle("Settings")
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button("Done") {
                        dismiss()
                    }
                }
            }
            .alert("Reset Progress?", isPresented: $confirmReset) {
                Button("Cancel", role: .cancel) {}
                Button("Reset", role: .destructive) {
                    store.resetProgress()
                    dismiss()
                }
            } message: {
                Text("This wipes your main lab, side labs, records and Pitch Deck collection. It cannot be undone.")
            }
        }
    }
}

struct FilledTerminalButtonStyle: ButtonStyle {
    let color: Color
    let disabled: Bool

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .foregroundStyle(disabled ? color : .black)
            .background(disabled ? Color.panelBright : color, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            .opacity(configuration.isPressed ? 0.78 : 1)
    }
}

extension Color {
    static let terminalGreen = Color(red: 117/255, green: 245/255, blue: 196/255)
    static let minerBackground = Color(red: 11/255, green: 16/255, blue: 32/255)
    static let panel = Color(red: 25/255, green: 22/255, blue: 55/255)
    static let panelBright = Color(red: 43/255, green: 41/255, blue: 75/255)
    static let forkCyan = Color(red: 104/255, green: 216/255, blue: 255/255)
    static let milestoneAmber = Color(red: 255/255, green: 198/255, blue: 110/255)
    static let consoleSecondary = Color(red: 205/255, green: 211/255, blue: 232/255)
}

func d(_ value: String) -> Decimal {
    Decimal(string: value, locale: Locale(identifier: "en_US_POSIX")) ?? 0
}

func powDecimal(_ base: Decimal, _ exponent: Int) -> Decimal {
    guard exponent > 0 else { return 1 }
    var power = exponent
    var factor = base
    var result: Decimal = 1
    while power > 0 {
        if power % 2 == 1 { result *= factor }
        power /= 2
        if power > 0 { factor *= factor }
        if result.isNaN || factor.isNaN { return .nan }
    }
    return result
}

func milestoneProgress(_ count: Int) -> (previous: Int, next: Int, factor: Int) {
    if count < 10 { return (0, 10, 2) }
    if count < 25 { return (10, 25, 2) }
    if count < 50 { return (25, 50, 2) }
    if count < 100 { return (50, 100, 3) }
    return (count / 100 * 100, (count / 100 + 1) * 100, 3)
}

func milestoneMultiplier(_ count: Int) -> Decimal {
    let doubles = [10, 25, 50].filter { count >= $0 }.count
    return powDecimal(2, doubles) * powDecimal(3, count / 100)
}

func nextPrestigeThreshold(_ earned: Decimal) -> Decimal {
    let next = Decimal(prestigeCoresFor(earned)) + 1
    return next * next * GameRules.prestigeThreshold
}

func vcBillionsLabel(_ count: Int) -> String {
    "\(count) VC Billion\(count == 1 ? "" : "s")"
}

func prestigePreview(_ earned: Decimal, previouslyFunded: Bool = false) -> String {
    let coins = prestigeCoresFor(earned)
    if coins == 0 {
        let milestone = previouslyFunded ? "next" : "first"
        return "\(formatHash(max(0, GameRules.prestigeThreshold - earned))) run Tokens to your \(milestone) VC Billion"
    }
    return "Pivot now: +\(vcBillionsLabel(coins)) (+\(NSDecimalNumber(decimal: Decimal(coins) * 10).stringValue)%)\n" +
        "Next VC Billion in \(formatHash(max(0, nextPrestigeThreshold(earned) - earned))) run Tokens"
}

func accrue(rate: Decimal, seconds: Int, boostedSeconds: Int) -> Decimal {
    guard seconds > 0, rate > 0 else { return 0 }
    let clampedBoost = min(max(boostedSeconds, 0), seconds)
    let normalSeconds = Decimal(seconds)
    let extraBoostSeconds = Decimal(clampedBoost) * (GameRules.boostMultiplier - 1)
    return rate * (normalSeconds + extraBoostSeconds)
}

func boostedSeconds(from start: Date, to end: Date, boostEnd: Date) -> Int {
    let overlapEnd = min(end, boostEnd)
    guard overlapEnd > start else { return 0 }
    return max(0, Int(overlapEnd.timeIntervalSince(start)))
}

func prestigeCoresFor(_ earned: Decimal) -> Int {
    guard earned >= GameRules.prestigeThreshold else { return 0 }
    var low = 0
    var high = Int.max
    while low < high {
        let mid = low + (high - low) / 2 + (high - low) % 2
        let threshold = Decimal(mid) * Decimal(mid) * GameRules.prestigeThreshold
        if threshold <= earned { low = mid } else { high = mid - 1 }
    }
    return low
}

func formatHash(_ value: Decimal) -> String {
    let double = NSDecimalNumber(decimal: max(value, 0)).doubleValue
    guard double.isFinite else { return "MAX" }
    if double < 1_000 {
        return "\(Int(floor(double)))"
    }

    let suffixes = ["", "K", "M", "B", "T", "Qa", "Qi", "Sx", "Sp", "Oc", "No", "Dc"]
    var scaled = value
    var group = 0
    while scaled >= 1_000, group < suffixes.count - 1 {
        scaled /= 1_000
        group += 1
    }

    var exponent = 0
    var magnitude = value
    while magnitude >= 10 {
        magnitude /= 10
        exponent += 1
    }
    let scientific = exponent >= suffixes.count * 3
    var mantissa = value / powDecimal(10, scientific ? exponent : group * 3)
    var rounded = Decimal()
    NSDecimalRound(&rounded, &mantissa, 2, .down)
    let formatter = NumberFormatter()
    formatter.locale = Locale(identifier: "en_US_POSIX")
    formatter.minimumFractionDigits = 2
    formatter.maximumFractionDigits = 2
    formatter.usesGroupingSeparator = false
    let text = formatter.string(from: NSDecimalNumber(decimal: rounded)) ?? "0.00"
    return text + (scientific ? "e\(exponent)" : suffixes[group])
}

func formatMultiplier(_ value: Decimal) -> String {
    let double = NSDecimalNumber(decimal: value).doubleValue
    guard double.isFinite else { return "MAX" }
    return String(format: "%.2f", double)
}

func feedback(_ style: UIImpactFeedbackGenerator.FeedbackStyle, muted: Bool) {
    #if canImport(UIKit)
    guard !muted else { return }
    UIImpactFeedbackGenerator(style: style).impactOccurred()
    #endif
}
