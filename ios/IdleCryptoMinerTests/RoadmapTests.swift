import XCTest
@testable import IdleCryptoMiner

@MainActor
final class RoadmapTests: XCTestCase {
    private let epoch = Date(timeIntervalSince1970: 1_800_000_000)

    private func withSave(
        tokens: Decimal,
        earned: Decimal = 0,
        vc: Int = 0,
        counts: [String: Int] = [:],
        _ test: (GameStore, UserDefaults) throws -> Void
    ) throws {
        let suite = "RoadmapTests.\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let data = try JSONSerialization.data(withJSONObject: [
            "version": 1, "hash": NSDecimalNumber(decimal: tokens),
            "runEarned": NSDecimalNumber(decimal: earned), "counts": counts,
            "prestigeCores": vc, "boostEnd": 0, "lastSave": epoch.timeIntervalSince1970,
            "effectsMuted": false
        ])
        defaults.set(data, forKey: "idleCryptoMiner.save.v1")
        try test(GameStore(defaults: defaults, now: epoch), defaults)
    }

    func testLegacyMigrationWelcomeAndDemoPersistence() throws {
        try withSave(tokens: 500, counts: ["cpu": 9, "gpu1": 1]) { store, defaults in
            let returnTime = epoch.addingTimeInterval(120)
            let restored = GameStore(defaults: defaults, now: returnTime)
            let welcome = try XCTUnwrap(restored.welcomeBack)
            XCTAssertEqual(welcome.earned, 288)
            XCTAssertEqual(welcome.model.id, "cpu")
            XCTAssertEqual(welcome.target, 10)
            XCTAssertEqual(restored.demoStep, 2)
            XCTAssertTrue(restored.buy(restored.ownedHardware[0], at: returnTime))
            XCTAssertEqual(restored.demoStep, 3)
            restored.endDemo(skipped: true)
            restored.clearOfflineEarnings()
            restored.save(at: returnTime)
            let again = GameStore(defaults: defaults, now: returnTime)
            XCTAssertNil(again.welcomeBack)
            XCTAssertNil(again.demoStep)
            XCTAssertTrue(again.roadmap.slides.contains(.milestone))
            XCTAssertEqual(again.counts["cpu"], 10)
            XCTAssertEqual(store.counts["cpu"], 9)
        }
    }

    func testComputeContractsPricingGainAndFundingReset() throws {
        try withSave(tokens: 1_000_000, earned: 1_000_000, vc: 1, counts: ["cpu": 10]) { store, defaults in
            XCTAssertTrue(store.canResearch)
            XCTAssertFalse(store.roadmap.slides.contains(.repeatFunding))
            store.selectResearch(.open)
            store.selectResearch(.edge)
            XCTAssertEqual(store.roadmap.research, .open)
            let quant = ComputeContract.quantization("cpu")
            XCTAssertEqual(store.contractPrice(quant), 170)
            XCTAssertEqual(store.contractGain(quant), d("2.2"))
            XCTAssertFalse(store.buy(.quantization("gpu1")))
            XCTAssertTrue(store.buy(quant))
            XCTAssertEqual(store.effectiveRate, d("4.4"))
            XCTAssertTrue(store.buy(.batch))
            XCTAssertFalse(store.buy(.batch))
            XCTAssertEqual(store.promptReward(at: epoch), d("3.3"))
            store.save(at: epoch)
            XCTAssertEqual(GameStore(defaults: defaults, now: epoch).roadmap.contracts, [quant.id, "batch"])
            XCTAssertTrue(store.prestige(mandate: .contracts, at: epoch))
            XCTAssertEqual(store.contractPrice(quant), 150)
            XCTAssertFalse(store.owns(.batch))
            XCTAssertNil(store.roadmap.research)
            XCTAssertEqual(store.roadmap.latestRecap?.total, 2)
            XCTAssertNil(store.roadmap.latestRecap?.firstMillion)
            XCTAssertTrue(store.roadmap.slides.contains(.funding))
        }
    }

    func testEveryResearchTradeoffAndPassiveMandate() throws {
        try withSave(tokens: 500, vc: 1, counts: ["gpu1": 10]) { store, _ in
            let copy = store.makeSandbox(at: epoch)
            let cpu = copy.ownedHardware[0]
            let basePrompt = copy.promptReward(at: epoch)
            let baseRate = copy.effectiveRate
            copy.selectSandboxMandate(.passive)
            XCTAssertEqual(copy.effectiveRate, baseRate * d("1.25"))
            XCTAssertEqual(copy.promptReward(at: epoch), basePrompt)
            copy.selectResearch(.edge)
            XCTAssertEqual(copy.modelCost(cpu, quantity: 1), 8)
            XCTAssertEqual(copy.effectiveRate, baseRate * d("1.25") * d("0.9"))
            copy.selectResearch(.open)
            XCTAssertEqual(copy.promptReward(at: epoch), basePrompt * d("1.5"))
            XCTAssertEqual(copy.contractPrice(.batch), 85)
            copy.selectResearch(.cluster)
            XCTAssertEqual(copy.modelCost(cpu, quantity: 1), d("11.5"))
            XCTAssertEqual(copy.effectiveRate, baseRate * d("1.25") * d("1.25"))
            XCTAssertNil(store.roadmap.research)
            XCTAssertEqual(store.roadmap.mandate, .standard)
        }
    }

    func testOpsBuysAtMostOneAndNeverWhileAway() throws {
        try withSave(tokens: 20_000, counts: ["cpu": 1]) { store, defaults in
            store.setOps(enabled: true, reserve: 9_000)
            store.tick(at: epoch.addingTimeInterval(10))
            XCTAssertEqual(store.counts.values.reduce(0, +), 2)
            XCTAssertEqual(store.counts["gpu2"], 1)
            XCTAssertGreaterThanOrEqual(store.hash, 9_000)
            store.suspend()
            store.resume(at: epoch.addingTimeInterval(120))
            XCTAssertEqual(store.counts.values.reduce(0, +), 2)
            XCTAssertTrue(store.roadmap.opsEnabled)
            store.setOps(enabled: true, reserve: store.hash + 100_000)
            store.tick(at: epoch.addingTimeInterval(121))
            XCTAssertEqual(store.counts.values.reduce(0, +), 2)
            store.save(at: epoch.addingTimeInterval(121))
            XCTAssertEqual(GameStore(defaults: defaults, now: epoch.addingTimeInterval(300)).counts, store.counts)
        }
    }

    func testRecapMeasuresCrossingAndKeepsPersonalBest() throws {
        try withSave(tokens: 1_000, counts: ["gpu1": 1]) { store, defaults in
            let first = epoch.addingTimeInterval(700_000)
            store.tick(at: first)
            XCTAssertTrue(store.prestige(at: first))
            XCTAssertEqual(store.roadmap.latestRecap?.firstMillion, 666_667)
            XCTAssertNil(store.roadmap.latestRecap?.previous)
            for _ in 0..<10 { store.manualMine(at: first) }
            XCTAssertTrue(store.buy(store.ownedHardware[0], at: first))
            let next = first.addingTimeInterval(10_000_000)
            store.tick(at: next)
            XCTAssertTrue(store.prestige(at: next))
            let recap = try XCTUnwrap(store.roadmap.latestRecap)
            XCTAssertEqual(recap.previous, 666_667)
            XCTAssertEqual(recap.best, 666_667)
            XCTAssertGreaterThan(try XCTUnwrap(recap.firstMillion), 666_667)
            XCTAssertEqual(GameStore(defaults: defaults, now: next).roadmap.latestRecap, recap)
        }
    }

    func testIPOResetsVCOnceAndUnlocksResearchCarry() throws {
        try withSave(tokens: 1, vc: 25) { store, _ in
            XCTAssertFalse(store.canIPO)
            var now = epoch
            for _ in 0..<4 {
                for _ in 0..<10 { store.manualMine(at: now) }
                XCTAssertTrue(store.buy(store.ownedHardware[0], at: now))
                now.addTimeInterval(4_000_000)
                store.tick(at: now)
                XCTAssertTrue(store.prestige(at: now))
            }
            store.selectResearch(.edge)
            for _ in 0..<10 { store.manualMine(at: now) }
            XCTAssertTrue(store.buy(store.ownedHardware[0], at: now))
            now.addTimeInterval(40_000_000)
            store.tick(at: now)
            XCTAssertTrue(store.canIPO)
            XCTAssertTrue(store.incorporate(at: now))
            XCTAssertEqual(store.prestigeCores, 0)
            XCTAssertEqual(store.hash, 0)
            XCTAssertEqual(store.roadmap.charters, 1)
            XCTAssertEqual(store.roadmap.research, .edge)
            XCTAssertEqual(store.roadmap.fundingRounds, 5)
            XCTAssertTrue(store.roadmap.slides.contains(.ipo))
            for _ in 0..<10 { store.manualMine(at: now) }
            XCTAssertTrue(store.buy(store.ownedHardware[0], at: now))
            now.addTimeInterval(120_000_000)
            store.tick(at: now)
            XCTAssertTrue(store.prestige(at: now))
            XCTAssertEqual(store.roadmap.research, .edge)
            XCTAssertFalse(store.incorporate(at: now))
        }
    }

    func testWinterBenchmarkAndSandboxStayIsolated() throws {
        try withSave(tokens: 200) { store, defaults in
            store.startSideRun(.winter)
            let tier = GameRules.hardware[0]
            store.buySideModel(tier, mode: .winter)
            XCTAssertEqual(store.sideRun(.winter)?.tokens, 10)
            XCTAssertEqual(SideMode.winter.costFactor(GameRules.hardware[3]), d("2.25"))
            store.tickWinter(seconds: 20)
            XCTAssertEqual(store.sideRun(.winter)?.tokens, 11)
            store.startSideRun(.benchmark)
            store.buySideModel(GameRules.hardware[1], mode: .benchmark)
            XCTAssertEqual(store.sideRun(.benchmark)?.decisions, 0)
            store.buySideModel(tier, mode: .benchmark)
            for _ in 0..<35 { store.sidePrompt(.benchmark) }
            XCTAssertEqual(store.sideRun(.benchmark)?.decisions, 30)
            XCTAssertEqual(store.roadmap.benchmarkBest, d("0.1"))
            store.startSideRun(.benchmark)
            XCTAssertEqual(store.sideRun(.benchmark)?.tokens, 100)
            XCTAssertEqual(store.roadmap.benchmarkBest, d("0.1"))
            let copy = store.makeSandbox(at: epoch)
            XCTAssertTrue(copy.buy(.batch))
            XCTAssertTrue(copy.buy(copy.ownedHardware[0], at: epoch))
            store.save(at: epoch)
            let loaded = GameStore(defaults: defaults, now: epoch.addingTimeInterval(120))
            XCTAssertEqual(loaded.sideRun(.winter)?.tokens, 11)
            XCTAssertEqual(loaded.roadmap.benchmarkBest, d("0.1"))
            XCTAssertEqual(loaded.hash, 200)
            XCTAssertTrue(loaded.counts.isEmpty)
            XCTAssertTrue(loaded.roadmap.slides.isEmpty)
            XCTAssertFalse(loaded.owns(.batch))
        }
    }
}
