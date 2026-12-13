import Combine
import SwiftUI

struct SideLabView: View {
    @ObservedObject var store: GameStore
    let mode: SideMode

    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @State private var winterTickStart: Date?
    @State private var confirmRetry = false

    private let ticker = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    var body: some View {
        Form {
            Section {
                Text(mode == .winter
                     ? "Start with 25 Tokens. Models produce half as much. Smaller models cost 50% more; larger models cost 125% more. Nothing carries into the main lab."
                     : "Start with 100 Tokens. Each prompt or model purchase uses one decision. No passive accrual, Hype or main-lab bonuses. Your final production rate is your score.")
                    .foregroundStyle(.secondary)
                if mode == .benchmark, let best = store.roadmap.benchmarkBest {
                    LabeledContent("Local personal best", value: "\(readableTokens(best)) Tokens/sec")
                        .accessibilityIdentifier("benchmarkBest")
                }
            }
            if let run = store.sideRun(mode) {
                Section(mode == .winter ? "Winter balance" : "Run in progress") {
                    LabeledContent("Tokens", value: readableTokens(run.tokens))
                        .accessibilityIdentifier("sideTokens")
                    LabeledContent(mode == .winter ? "Production" : "Score preview",
                                   value: "\(readableTokens(run.rate(mode))) Tokens/sec")
                    if mode == .benchmark {
                        LabeledContent("Decisions remaining", value: "\(max(0, SideMode.benchmarkDecisions - run.decisions))")
                            .accessibilityIdentifier("benchmarkRemaining")
                    }
                    if run.isFinished(mode) {
                        Label("Final score: \(readableTokens(run.rate(mode))) Tokens/sec", systemImage: "flag.checkered")
                            .accessibilityIdentifier("benchmarkResult")
                        Button("Run Again") { begin() }
                            .accessibilityIdentifier("startSideLab")
                    } else {
                        Button("Send Prompt") { store.sidePrompt(mode) }
                            .accessibilityIdentifier("sidePrompt")
                    }
                }

                if !run.isFinished(mode) {
                    Section("Model shop") {
                        ForEach(run.models) { model in
                            let cost = model.currentCost * mode.costFactor(model.tier)
                            Button {
                                store.buySideModel(model.tier, mode: mode)
                            } label: {
                                LabModelLabel(model: model, cost: cost, rate: model.currentRate * mode.rateFactor)
                            }
                            .disabled(cost.isNaN || cost > run.tokens)
                            .accessibilityIdentifier("sideModel.\(model.id)")
                        }
                    }
                }

                if mode == .winter {
                    Section {
                        Button("Pause Winter Lab") { dismiss() }
                            .accessibilityIdentifier("pauseWinter")
                    } footer: {
                        Text("Winter progress is saved separately. The lab earns only while this screen is active.")
                    }
                } else if !run.isFinished(mode) {
                    Section {
                        Button("Restart Run", role: .destructive) { confirmRetry = true }
                    } footer: {
                        Text("You can leave and resume this run any time. Scores stay on this device.")
                    }
                }
            } else {
                Section {
                    Button(mode == .winter ? "Start AI Winter Lab" : "Start Benchmark") { begin() }
                        .accessibilityIdentifier("startSideLab")
                }
            }
        }
        .navigationTitle(mode.title)
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { resumeClock() }
        .onDisappear {
            winterTickStart = nil
            store.save()
        }
        .onChange(of: scenePhase) { phase in
            if phase == .active { resumeClock() } else { winterTickStart = nil }
        }
        .onReceive(ticker) { now in
            guard mode == .winter, scenePhase == .active, let start = winterTickStart else { return }
            let elapsed = Int(now.timeIntervalSince(start))
            guard elapsed > 0 else { return }
            winterTickStart = start.addingTimeInterval(TimeInterval(elapsed))
            store.tickWinter(seconds: elapsed)
        }
        .confirmationDialog("Restart this benchmark?", isPresented: $confirmRetry, titleVisibility: .visible) {
            Button("Discard and Restart", role: .destructive) { begin() }
        } message: {
            Text("Your local personal best is kept.")
        }
    }

    private func begin() {
        store.startSideRun(mode)
        resumeClock()
    }

    private func resumeClock() {
        if mode == .winter, store.sideRun(.winter) != nil, scenePhase == .active {
            winterTickStart = Date()
        }
    }
}

struct SandboxEntryView: View {
    @ObservedObject var main: GameStore
    @State private var sandbox: GameStore?

    var body: some View {
        if let sandbox {
            SandboxView(store: sandbox) { self.sandbox = nil }
        } else {
            Form {
                Section("No changes to your save") {
                    Text("Copy your main lab and compare models, Compute Contracts and Mandates. Ops Crew is off in the copy. Everything you do here is discarded when you leave.")
                    Button("Copy Main Lab") { sandbox = main.makeSandbox() }
                        .accessibilityIdentifier("startSandbox")
                }
            }
            .navigationTitle("Sandbox Lab")
        }
    }
}

private struct SandboxView: View {
    @ObservedObject var store: GameStore
    let discard: () -> Void
    @Environment(\.scenePhase) private var scenePhase
    @State private var now = Date()
    private let ticker = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    var body: some View {
        Form {
            Section("Disposable copy") {
                Text("Changes here never apply to your main lab.")
                LabeledContent("Sandbox Tokens", value: readableTokens(store.hash))
                    .accessibilityIdentifier("sandboxTokens")
                LabeledContent("Production", value: "\(readableTokens(store.productionRate(at: now))) Tokens/sec")
                Button("Send Prompt (+\(readableTokens(store.promptReward(at: now))))") { store.manualMine(at: now) }
                    .accessibilityIdentifier("sandboxPrompt")
                Button("Discard Copy", role: .destructive, action: discard)
                    .accessibilityIdentifier("discardSandbox")
            }

            Section("Investor Mandate") {
                MandateChoices(selection: Binding(
                    get: { store.roadmap.mandate },
                    set: { store.selectSandboxMandate($0) }
                ))
            }

            Section("Research Branches") {
                ResearchChoices(store: store)
            }

            Section("Compute Contracts") {
                ContractRows(store: store)
            }

            Section("Model shop") {
                ForEach(store.ownedHardware) { model in
                    let cost = store.modelCost(model, quantity: 1)
                    Button {
                        _ = store.buy(model, at: now)
                    } label: {
                        LabModelLabel(model: model, cost: cost, rate: store.modelRate(model))
                    }
                    .disabled(cost.isNaN || cost > store.hash)
                    .accessibilityIdentifier("sandboxModel.\(model.id)")
                }
            }
        }
        .navigationTitle("Sandbox Lab")
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: scenePhase) { phase in
            if phase == .background {
                store.suspend()
            } else if phase == .active {
                now = Date()
                store.resume(at: now, creditEarnings: false)
            }
        }
        .onReceive(ticker) { date in
            guard scenePhase == .active else { return }
            now = date
            store.tick(at: date)
        }
    }
}

private struct LabModelLabel: View {
    let model: OwnedHardware
    let cost: Decimal
    let rate: Decimal

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(model.name).foregroundStyle(.primary)
            Text("Owned: \(model.count) · \(readableTokens(rate)) Tokens/sec")
                .font(.footnote)
                .foregroundStyle(.secondary)
            Text(cost.isNaN ? "Price exceeds the lab limit" : "Buy for \(readableTokens(cost)) Tokens")
                .font(.subheadline)
        }
        .padding(.vertical, 4)
        .accessibilityElement(children: .combine)
    }
}
