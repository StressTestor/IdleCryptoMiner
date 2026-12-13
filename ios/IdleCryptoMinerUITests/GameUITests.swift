import XCTest

final class GameUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUpWithError() throws {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    private func launch(seed: Bool = false) {
        app.launchArguments = ["--uitesting", "--fresh-save"] + (seed ? ["--seed-save"] : [])
        app.launch()
    }

    private func reveal(_ element: XCUIElement) {
        for _ in 0..<8 {
            if element.isHittable { return }
            app.swipeUp()
        }
        XCTAssertTrue(element.isHittable)
    }

    func testPrompt() {
        launch()
        XCTAssertEqual(app.staticTexts["tokenBalance"].label, "0 TOKENS")
        app.buttons["prompt"].tap()
        XCTAssertEqual(app.staticTexts["tokenBalance"].label, "1 TOKEN")
        XCTAssertEqual(app.staticTexts["promptReceipt"].label, "+1 Token")
    }

    func testMilestoneShortcutAndPurchaseReceipts() {
        launch(seed: true)
        let goal = app.buttons["nextMilestone"]
        XCTAssertEqual(goal.label, "Next milestone: ChatGTP-2")
        XCTAssertEqual(goal.value as? String, "0 of 10, 10 more for 2 times model output")
        goal.tap()

        let buy = app.buttons["model.cpu"]
        XCTAssertTrue(buy.isHittable)
        buy.tap()
        let gain = app.descendants(matching: .any)["purchaseGain"].firstMatch
        XCTAssertEqual(gain.label, "Purchase added 0.1 Tokens per second")
        XCTAssertFalse(app.staticTexts["milestoneHeadline"].exists)

        let selector = app.segmentedControls["bulkSelector"]
        for _ in 0..<4 where !selector.isHittable { app.swipeDown() }
        selector.buttons["x10"].tap()
        reveal(buy)
        buy.tap()
        XCTAssertEqual(gain.label, "Purchase added 2.1 Tokens per second")
        XCTAssertEqual(app.staticTexts["milestoneHeadline"].label, "Lab bulletin: GPUs request a corner office")
    }

    func testRackPowersUpAndMixedFleetUnlocksSecondBankAcrossRelaunch() {
        launch(seed: true)
        let rack = app.staticTexts["rack01State"]
        let rate = app.staticTexts["rackRate"]
        let progress = app.staticTexts["rackBankProgress"]
        let bank = app.staticTexts["rackBank02"]
        let goal = app.buttons["nextMilestone"]
        let cpu = app.buttons["model.cpu"]
        let gpu = app.buttons["model.gpu1"]

        func showRack() {
            for _ in 0..<8 where !rack.isHittable { app.swipeDown() }
            XCTAssertTrue(rack.isHittable)
        }

        XCTAssertEqual(rack.label, "Rack 01 standby")
        XCTAssertEqual(rate.label, "0 Tokens per second")
        XCTAssertEqual(progress.label, "Bank 02: 0 of 10 models")
        XCTAssertFalse(bank.exists)
        reveal(cpu)
        cpu.tap()
        XCTAssertTrue(cpu.label.contains("owned 1"))

        showRack()
        XCTAssertEqual(rack.label, "Rack 01 online")
        XCTAssertEqual(rate.label, "0.1 Tokens per second")
        XCTAssertEqual(progress.label, "Bank 02: 1 of 10 models")
        reveal(cpu)
        for _ in 0..<8 { cpu.tap() }
        XCTAssertTrue(cpu.label.contains("owned 9"))
        showRack()
        XCTAssertEqual(progress.label, "Bank 02: 9 of 10 models")
        XCTAssertFalse(bank.exists)

        reveal(gpu)
        gpu.tap()
        XCTAssertTrue(gpu.label.contains("owned 1"))
        XCTAssertFalse(app.staticTexts["milestoneHeadline"].exists)
        showRack()
        XCTAssertEqual(bank.label, "Bank 02 online")
        XCTAssertEqual(rate.label, "2.4 Tokens per second")
        XCTAssertEqual(goal.value as? String, "9 of 10, 1 more for 2 times model output")

        app.terminate()
        app.launchArguments = ["--uitesting"]
        app.launch()
        XCTAssertTrue(bank.waitForExistence(timeout: 5))
        XCTAssertEqual(bank.label, "Bank 02 online")
        XCTAssertEqual(rate.label, "2.4 Tokens per second")
        let hype = app.buttons["hypeCycle"]
        reveal(hype)
        hype.tap()
        showRack()
        XCTAssertEqual(rate.label, "4.8 Tokens per second")
    }

    func testUnaffordableModelRetainsAccessibleStats() {
        launch()
        app.buttons["nextMilestone"].tap()
        let stats = app.descendants(matching: .any)["modelStats.cpu"].firstMatch
        XCTAssertTrue(stats.isHittable)
        XCTAssertTrue(stats.label.contains("Tokens/sec"))
        XCTAssertTrue(stats.label.contains("0/10"))
        XCTAssertFalse(app.buttons["model.cpu"].isEnabled)
    }

    func testBulkBuyAndPreview() {
        launch(seed: true)
        XCTAssertEqual(app.staticTexts["fundingPreview"].label, "Pivot now: +1 VC Billion (+10%)\nNext VC Billion in 3.00M run Tokens")
        let selector = app.segmentedControls["bulkSelector"]
        reveal(selector)
        selector.buttons["x10"].tap()
        let row = app.buttons["model.cpu"]
        reveal(row)
        row.tap()
        XCTAssertTrue(row.label.contains("owned 10"))
        XCTAssertEqual(row.value as? String, "10/25, next x2, multiplier x2")
        reveal(selector)
        selector.buttons["Max"].tap()
        reveal(row)
        XCTAssertTrue(row.label.contains("Max quantity "))
        row.tap()
        let owned = Int(row.label.components(separatedBy: "owned ").last ?? "") ?? 0
        XCTAssertGreaterThan(owned, 11)
        XCTAssertTrue(row.label.contains("Max quantity 0"))
        XCTAssertFalse(row.isEnabled)
    }

    func testFreshFundingPreview() {
        launch()
        XCTAssertEqual(app.staticTexts["fundingPreview"].label, "1.00M run Tokens to your first VC Billion")
    }

    func testBuyModelAndOfflineRelaunch() {
        launch(seed: true)
        let row = app.buttons["model.gpu1"]
        reveal(row)
        row.tap()
        XCTAssertTrue(row.label.contains("owned 1"))
        app.swipeDown()
        XCTAssertEqual(app.staticTexts["productionRate"].label, "+1.5 Tokens/sec")
        app.terminate()
        app.launchArguments = ["--uitesting", "--offline-save"]
        app.launch()
        let message = app.staticTexts["offlineAmount"]
        XCTAssertTrue(message.waitForExistence(timeout: 5))
        let tokenText = message.label.dropFirst().split(separator: " ").first.map(String.init) ?? ""
        let earned = Decimal(string: tokenText, locale: .current) ?? 0
        XCTAssertGreaterThanOrEqual(earned, 180)
        XCTAssertLessThan(earned, 200)
        app.buttons["welcomeModel"].tap()
        XCTAssertFalse(message.exists)
        XCTAssertTrue(row.isHittable)
    }

    func testHypeCycleCountdown() {
        launch()
        let boost = app.buttons["hypeCycle"]
        boost.tap()
        XCTAssertTrue(boost.label.hasPrefix("HYPE CYCLE ACTIVE:"))
        let initial = boost.label
        expectation(for: NSPredicate(format: "label != %@", initial), evaluatedWith: boost)
        waitForExpectations(timeout: 5)
        XCTAssertFalse(boost.isEnabled)
    }

    func testWelcomeCardCanBeDismissed() {
        launch(seed: true)
        let buy = app.buttons["model.gpu1"]
        reveal(buy)
        buy.tap()
        XCTAssertTrue(buy.label.contains("owned 1"))
        app.terminate()
        app.launchArguments = ["--uitesting", "--offline-save"]
        app.launch()
        let dismiss = app.buttons["dismissWelcome"]
        XCTAssertTrue(dismiss.waitForExistence(timeout: 5))
        XCTAssertEqual(dismiss.label, "Dismiss welcome-back card")
        dismiss.tap()
        XCTAssertFalse(app.staticTexts["offlineAmount"].exists)
        XCTAssertTrue(app.buttons["prompt"].isHittable)
    }

    func testFundingRound() {
        launch(seed: true)
        app.buttons["fundingRound"].tap()
        let mandate = app.buttons["mandate.passive"]
        reveal(mandate)
        mandate.tap()
        let confirm = app.buttons["confirmFunding"]
        reveal(confirm)
        confirm.tap()
        XCTAssertTrue(app.navigationBars["Funding Recap"].waitForExistence(timeout: 5))
        app.buttons["closeFunding"].tap()
        XCTAssertEqual(app.staticTexts["tokenBalance"].label, "0 TOKENS")
        XCTAssertEqual(app.staticTexts["vcBillions"].label, "1 VC Billion")
        XCTAssertEqual(app.staticTexts["fundingPreview"].label, "1.00M run Tokens to your next VC Billion")
        XCTAssertEqual(app.staticTexts["productionRate"].label, "+0 Tokens/sec")
        XCTAssertFalse(app.buttons["fundingRound"].isEnabled)
    }

    private func openDesk(_ destination: String) {
        let desk = app.buttons["labDesk"]
        reveal(desk)
        desk.tap()
        let link = app.buttons[destination]
        reveal(link)
        link.tap()
    }

    func testDemoDayMilestoneAndKeepBuilding() {
        launch(seed: true)
        let ten = app.segmentedControls["bulkSelector"].buttons["x10"]
        reveal(ten)
        ten.tap()
        XCTAssertTrue(ten.isSelected)
        let cpu = app.buttons["model.cpu"]
        reveal(cpu)
        cpu.tap()
        XCTAssertTrue(cpu.label.contains("owned 10"))
        let review = app.buttons["Review Funding"]
        for _ in 0..<4 where !review.isHittable { app.swipeDown() }
        review.tap()
        let keepBuilding = app.buttons["keepBuilding"]
        reveal(keepBuilding)
        keepBuilding.tap()
        XCTAssertFalse(review.exists)
        XCTAssertTrue(app.buttons["fundingRound"].isEnabled)
    }

    func testContractsShowGainAndCanOnlyBeBoughtOnce() {
        launch(seed: true)
        openDesk("openContracts")
        XCTAssertTrue(app.staticTexts["+1 Tokens per prompt, before Hype"].exists)
        let batch = app.buttons["contract.batch"]
        batch.tap()
        XCTAssertTrue(app.staticTexts["Purchased this run"].exists)
        XCTAssertFalse(batch.exists)
    }

    func testSandboxDiscardAndBenchmarkResume() {
        launch()
        openDesk("openSandbox")
        app.buttons["startSandbox"].tap()
        XCTAssertTrue(app.buttons["sandboxPrompt"].waitForExistence(timeout: 5))
        app.buttons["sandboxPrompt"].tap()
        app.buttons["discardSandbox"].tap()
        XCTAssertTrue(app.buttons["startSandbox"].waitForExistence(timeout: 5))
        app.navigationBars.buttons["Lab Desk"].tap()
        app.buttons["closeLabDesk"].tap()
        for _ in 0..<3 where !app.staticTexts["tokenBalance"].isHittable { app.swipeDown() }
        XCTAssertEqual(app.staticTexts["tokenBalance"].label, "0 TOKENS")
        openDesk("openBenchmark")
        app.buttons["startSideLab"].tap()
        app.buttons["sidePrompt"].tap()
        let back = app.navigationBars.buttons["Lab Desk"]
        back.tap()
        let benchmark = app.buttons["openBenchmark"]
        reveal(benchmark)
        benchmark.tap()
        let decisions = app.descendants(matching: .any)["benchmarkRemaining"].firstMatch
        XCTAssertTrue(decisions.waitForExistence(timeout: 5))
        let value = "\(decisions.label) \(decisions.value as? String ?? "")"
        XCTAssertNotNil(value.range(of: #"\b29\b"#, options: .regularExpression), app.debugDescription)
    }

    func testWinterCanPauseAndResumeWithItsOwnModels() {
        launch()
        openDesk("openWinter")
        app.buttons["startSideLab"].tap()
        let firstModel = app.buttons["sideModel.cpu"]
        reveal(firstModel)
        firstModel.tap()
        let pause = app.buttons["pauseWinter"]
        reveal(pause)
        pause.tap()
        let winter = app.buttons["openWinter"]
        reveal(winter)
        winter.tap()
        reveal(firstModel)
        XCTAssertTrue(firstModel.label.contains("Owned: 1"))
    }

    func testIPOShowsVCLossAndCharter() {
        app.launchArguments = ["--uitesting", "--fresh-save", "--ipo-save"]
        app.launch()
        openDesk("openIPO")
        let start = app.buttons["openIPOConfirmation"]
        reveal(start)
        start.tap()
        app.buttons["Confirm IPO"].tap()
        XCTAssertTrue(app.alerts["Charter granted"].waitForExistence(timeout: 5))
        app.alerts.buttons["Done"].tap()
        XCTAssertTrue(app.staticTexts["Already listed"].exists)
        XCTAssertTrue(app.staticTexts["Charter active"].exists)
        XCTAssertFalse(app.staticTexts["What resets"].exists)
    }

    func testResetProgress() {
        launch(seed: true)
        let row = app.buttons["model.gpu1"]
        reveal(row)
        row.tap()
        let settings = app.buttons["settings"]
        reveal(settings)
        settings.tap()
        app.buttons["resetProgress"].tap()
        app.alerts.buttons["Reset"].tap()
        for _ in 0..<6 { app.swipeDown() }
        XCTAssertEqual(app.staticTexts["tokenBalance"].label, "0 TOKENS")
        XCTAssertEqual(app.staticTexts["productionRate"].label, "+0 Tokens/sec")
        XCTAssertEqual(app.staticTexts["vcBillions"].label, "0 VC Billions")
        reveal(row)
        XCTAssertTrue(row.label.contains("owned 0"))
    }
}
