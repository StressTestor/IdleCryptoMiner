import SwiftUI

enum LabRoute: String, Identifiable {
    case desk, funding, settings
    var id: Self { self }
}

struct WelcomeCard: View {
    let welcome: WelcomeBack
    let dismiss: () -> Void
    let openModel: () -> Void

    var body: some View {
        LabCard(title: "Welcome back", icon: "moon.stars.fill") {
            Text("+\(localizedDecimal(welcome.earned)) Tokens while you were away.")
                .font(.headline)
                .accessibilityIdentifier("offlineAmount")
            Text("\(welcome.target - welcome.model.count) more \(welcome.model.name) to reach ×\(welcome.multiplier) production at \(welcome.target) owned.")
                .foregroundStyle(Color.consoleSecondary)
            ViewThatFits(in: .horizontal) {
                HStack { actions }
                VStack(alignment: .leading) { actions }
            }
            .buttonStyle(.bordered)
            .tint(.forkCyan)
        }
    }

    @ViewBuilder private var actions: some View {
        Button(action: openModel) {
            Text("View Model").frame(minHeight: 44)
        }
        .accessibilityIdentifier("welcomeModel")
        Button(action: dismiss) {
            Text("Dismiss").frame(minHeight: 44)
        }
        .accessibilityLabel("Dismiss welcome-back card")
        .accessibilityIdentifier("dismissWelcome")
    }
}

struct DemoDayCard: View {
    let step: Int
    let openModel: () -> Void
    let openFunding: () -> Void
    let skip: () -> Void

    private var headline: String {
        switch step {
        case 1: return "Lab finds viable use for 10 Tokens"
        case 2: return "Ten identical models now called a fleet"
        default: return "Investors request a second slide"
        }
    }
    private var instruction: String {
        switch step {
        case 1: return "Send prompts to earn Tokens, then buy your first model."
        case 2: return "Own 10 of any one model to double that model’s production."
        default: return "Read the Funding Round terms. You can keep growing instead of resetting."
        }
    }

    var body: some View {
        LabCard(title: "Demo Day · \(step) of 3", icon: "sparkles.tv") {
            Text(headline).font(.headline)
            Text(instruction).foregroundStyle(Color.consoleSecondary)
            ViewThatFits(in: .horizontal) {
                HStack { actions }
                VStack(alignment: .leading) { actions }
            }
            .buttonStyle(.bordered)
            .tint(.terminalGreen)
        }
    }

    @ViewBuilder private var actions: some View {
        if step == 3 {
            Button("Review Funding", action: openFunding)
        } else {
            Button("View Models", action: openModel)
        }
        Button("Skip Demo Day", action: skip).tint(.secondary)
            .accessibilityIdentifier("skipDemoDay")
    }
}

private struct LabCard<Content: View>: View {
    let title: String
    let icon: String
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Label(title, systemImage: icon)
                .font(.caption.weight(.semibold).monospaced())
                .foregroundStyle(Color.forkCyan)
                .accessibilityAddTraits(.isHeader)
            content
                .foregroundStyle(.primary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(Color.panel, in: RoundedRectangle(cornerRadius: 12))
    }
}

struct FundingView: View {
    @ObservedObject var store: GameStore
    @Environment(\.dismiss) private var dismiss
    @State private var mandate = Mandate.standard
    @State private var research: ResearchBranch?
    @State private var recap: FundingRecap?

    var body: some View {
        NavigationStack {
            Form {
                if let recap {
                    FundingRecapSections(recap: recap)
                } else {
                    Section("The terms") {
                        Text(prestigePreview(store.runEarned, previouslyFunded: store.canResearch))
                        Text("Funding resets Tokens, models, Compute Contracts and Hype. Each VC Billion adds 10% to production and prompts until an IPO.")
                        Text(store.roadmap.charters > 0
                             ? "Your charter keeps your Research selection."
                             : "Research selections reset without a charter.")
                    }
                    Section {
                        MandateChoices(selection: $mandate)
                    } header: {
                        Text("Investor Mandate")
                    } footer: {
                        Text("Pick a play style for the next run. You can change it next round without paying VC.")
                    }
                    if store.roadmap.charters > 0 {
                        Section("Research for the next run") {
                            ResearchOptionRows(selection: $research)
                        }
                    }
                    Section {
                        Button("Keep Building") {
                            store.endDemo(skipped: false)
                            dismiss()
                        }
                        .accessibilityIdentifier("keepBuilding")
                        Button("Pivot to AGI", role: .destructive) {
                            if store.prestige(mandate: mandate, research: .select(research)) {
                                feedback(.heavy, muted: store.effectsMuted)
                                recap = store.roadmap.latestRecap
                            }
                        }
                        .disabled(store.pendingCores == 0)
                        .accessibilityIdentifier("confirmFunding")
                    }
                }
            }
            .navigationTitle(recap == nil ? "Funding Round" : "Funding Recap")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(recap == nil ? "Close" : "Done") { dismiss() }
                        .accessibilityIdentifier("closeFunding")
                }
            }
        }
        .onAppear {
            mandate = store.roadmap.mandate
            research = store.roadmap.research
        }
    }
}

struct MandateChoices: View {
    @Binding var selection: Mandate

    var body: some View {
        ForEach(Mandate.allCases) { mandate in
            ChoiceRow(title: mandate.title, detail: mandate.detail, selected: selection == mandate) {
                selection = mandate
            }
            .accessibilityIdentifier("mandate.\(mandate.rawValue)")
        }
    }
}

private struct ChoiceRow: View {
    let title: String
    let detail: String
    let selected: Bool
    let choose: () -> Void

    var body: some View {
        Button(action: choose) {
            HStack(alignment: .firstTextBaseline) {
                VStack(alignment: .leading, spacing: 5) {
                    Text(title).fontWeight(.semibold).foregroundStyle(.primary)
                    Text(detail).font(.footnote).foregroundStyle(.secondary)
                }
                Spacer()
                Image(systemName: selected ? "checkmark.circle.fill" : "circle")
                    .foregroundStyle(selected ? Color.terminalGreen : Color.secondary)
                    .accessibilityHidden(true)
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

struct FundingRecapSections: View {
    let recap: FundingRecap

    var body: some View {
        Section("The deal") {
            if recap.gained > 0 {
                LabeledContent("VC Billions banked", value: "+\(recap.gained)")
            } else {
                Text("No new VC Billions: your balance is already at its limit.")
            }
            LabeledContent("Total VC Billions", value: "\(recap.total)")
                .accessibilityIdentifier("recapVC")
            LabeledContent("Permanent production boost", value: "+\(readableTokens(Decimal(recap.total) * 10))%")
            if let mandate = recap.mandate {
                LabeledContent("New Mandate", value: mandate.title)
            }
        }
        Section("Time to first million") {
            LabeledContent("This run", value: runDuration(recap.firstMillion))
            LabeledContent("Previous run", value: runDuration(recap.previous))
            LabeledContent("Personal best", value: runDuration(recap.best))
            if let current = recap.firstMillion, let previous = recap.previous {
                let difference = abs(current - previous)
                Text(difference < 1 ? "Matched your previous run."
                     : "\(runDuration(difference)) \(current < previous ? "faster" : "slower") than your previous run.")
                    .foregroundStyle(.secondary)
            }
        }
    }
}

struct LabDeskView: View {
    @ObservedObject var store: GameStore
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                Section("Run the lab") {
                    NavigationLink {
                        ContractsView(store: store)
                    } label: { deskLabel("Compute Contracts", "Trade Tokens for run upgrades", "cpu") }
                    .accessibilityIdentifier("openContracts")
                    NavigationLink {
                        OpsView(store: store)
                    } label: { deskLabel("Ops Crew", store.roadmap.opsEnabled ? "Auto-reinvestment on" : "Auto-reinvestment off", "wrench.and.screwdriver") }
                    .accessibilityIdentifier("openOps")
                    NavigationLink {
                        ResearchView(store: store)
                    } label: {
                        deskLabel("Research Branches",
                                  store.canResearch ? store.roadmap.research?.title ?? "Choose a strategy" : "Unlocks after first funding",
                                  "point.3.connected.trianglepath.dotted")
                    }
                    .disabled(!store.canResearch)
                    .accessibilityIdentifier("openResearch")
                }

                Section("Investor relations") {
                    NavigationLink {
                        PitchDeckView(store: store)
                    } label: { deskLabel("Pitch Deck", "\(store.roadmap.slides.count) of \(PitchSlide.allCases.count) slides", "rectangle.on.rectangle") }
                    .accessibilityIdentifier("openPitchDeck")
                    if let recap = store.roadmap.latestRecap {
                        NavigationLink {
                            Form { FundingRecapSections(recap: recap) }
                                .navigationTitle("Funding Recap")
                        } label: { deskLabel("Last Funding Recap", "Review your previous round", "doc.text") }
                    }
                    NavigationLink {
                        IPOView(store: store)
                    } label: { deskLabel("IPO", "Preview the next prestige tier", "bell") }
                    .accessibilityIdentifier("openIPO")
                }

                Section("Separate labs") {
                    NavigationLink {
                        SideLabView(store: store, mode: .winter)
                    } label: { deskLabel("AI Winter Lab", "A separate lab with tight compute", "snowflake") }
                    .accessibilityIdentifier("openWinter")
                    NavigationLink {
                        SideLabView(store: store, mode: .benchmark)
                    } label: { deskLabel("Benchmark Runs", "30 decisions · personal scores only", "flag.checkered") }
                    .accessibilityIdentifier("openBenchmark")
                    NavigationLink {
                        SandboxEntryView(main: store)
                    } label: { deskLabel("Sandbox Lab", "Test on a disposable copy", "flask") }
                    .accessibilityIdentifier("openSandbox")
                }
            }
            .navigationTitle("Lab Desk")
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                        .accessibilityIdentifier("closeLabDesk")
                }
            }
        }
    }

    private func deskLabel(_ title: String, _ detail: String, _ icon: String) -> some View {
        Label {
            VStack(alignment: .leading, spacing: 3) {
                Text(title).font(.body.weight(.semibold)).foregroundStyle(.primary)
                Text(detail).font(.footnote).foregroundStyle(.secondary)
            }
            .padding(.vertical, 3)
        } icon: {
            Image(systemName: icon).foregroundStyle(Color.forkCyan)
        }
    }
}

struct ContractsView: View {
    @ObservedObject var store: GameStore

    var body: some View {
        Form {
            Section {
                LabeledContent("Tokens available", value: readableTokens(store.hash))
            } footer: {
                Text("Buy each contract once per run. Funding or an IPO clears these upgrades.")
            }
            Section("Available contracts") {
                ContractRows(store: store)
            }
        }
        .navigationTitle("Compute Contracts")
    }
}

struct ContractRows: View {
    @ObservedObject var store: GameStore

    var body: some View {
        ForEach(ComputeContract.available) { contract in
            let owned = store.owns(contract)
            let gain = localizedDecimal(store.contractGain(contract))
            let canPurchase = store.canBuy(contract)
            VStack(alignment: .leading, spacing: 7) {
                Text(contract.title).fontWeight(.semibold)
                if owned {
                    Label("Purchased this run", systemImage: "checkmark.circle.fill")
                        .foregroundStyle(Color.terminalGreen)
                } else if let tier = contract.tier {
                    if store.counts[tier.id, default: 0] == 0 {
                        Text("Own this model to unlock its ×2 production upgrade.")
                    } else {
                        Text("+\(gain) Tokens/sec, before Hype")
                    }
                } else {
                    Text("+\(gain) Tokens per prompt, before Hype")
                }
                if !owned {
                    Button {
                        if store.buy(contract) { feedback(.light, muted: store.effectsMuted) }
                    } label: {
                        Text("Buy for \(localizedDecimal(store.contractPrice(contract))) Tokens")
                            .frame(minHeight: 44)
                    }
                    .buttonStyle(.borderless)
                    .disabled(!canPurchase)
                    .accessibilityHint(contract.title)
                    .accessibilityIdentifier("contract.\(contract.id)")
                }
            }
            .font(.subheadline)
            .padding(.vertical, 4)
        }
    }
}

private struct OpsView: View {
    @ObservedObject var store: GameStore
    @State private var reserveText = ""
    @FocusState private var editingReserve: Bool

    private var reserve: Decimal? {
        let raw = reserveText.trimmingCharacters(in: .whitespacesAndNewlines)
        let separators = Locale.current.decimalSeparator ?? "."
        let parts = raw.components(separatedBy: separators)
        let digits = parts.joined()
        guard (1...2).contains(parts.count), !digits.isEmpty, digits.count <= 120,
              digits.utf8.allSatisfy({ (48...57).contains($0) }),
              let amount = Decimal(string: parts.joined(separator: "."), locale: Locale(identifier: "en_US_POSIX")),
              !amount.isNaN else { return nil }
        return amount
    }

    var body: some View {
        Form {
            Section {
                Toggle("Auto-reinvest", isOn: Binding(
                    get: { store.roadmap.opsEnabled },
                    set: { store.setOps(enabled: $0, reserve: store.roadmap.opsReserve) }
                ))
                .accessibilityIdentifier("opsEnabled")
                LabeledContent("Saved reserve", value: "\(readableTokens(store.roadmap.opsReserve)) Tokens")
            } footer: {
                Text("The crew buys one model at most per live tick, choosing the best production gain for the price. It never spends your reserve or runs while you’re away.")
            }
            Section("Set a Token reserve") {
                TextField("Reserve in Tokens", text: $reserveText)
                    .keyboardType(.decimalPad)
                    .focused($editingReserve)
                    .accessibilityIdentifier("opsReserveInput")
                Button("Save Reserve") {
                    if let reserve {
                        store.setOps(enabled: store.roadmap.opsEnabled, reserve: reserve)
                        editingReserve = false
                    }
                }
                .disabled(reserve == nil || reserve == store.roadmap.opsReserve)
                .accessibilityIdentifier("saveOpsReserve")
                if reserve == nil && !reserveText.isEmpty {
                    Text("Enter a number of Tokens, zero or higher.").foregroundStyle(.secondary)
                }
            }
        }
        .navigationTitle("Ops Crew")
        .onAppear {
            reserveText = localizedDecimal(store.roadmap.opsReserve)
        }
    }
}

struct ResearchView: View {
    @ObservedObject var store: GameStore

    var body: some View {
        Form {
            Section {
                ResearchChoices(store: store)
            } footer: {
                Text(store.roadmap.charters > 0
                     ? "Pick one branch for this run. A charter lets you carry or change it at Funding."
                     : "Pick one branch for this run. It resets at your next Funding Round. Use the Sandbox to compare first.")
            }
        }
        .navigationTitle("Research Branches")
    }
}

struct ResearchChoices: View {
    @ObservedObject var store: GameStore

    var body: some View {
        if store.canResearch {
            if store.canChooseResearch {
                ChoiceRow(title: "No specialization", detail: "Keep baseline costs and production.",
                          selected: store.roadmap.research == nil) { store.selectResearch(nil) }
                    .accessibilityIdentifier("research.none")
            }
            ForEach(ResearchBranch.allCases) { branch in
                ChoiceRow(title: branch.title, detail: branch.detail,
                          selected: store.roadmap.research == branch) { store.selectResearch(branch) }
                .disabled(!store.canChooseResearch && store.roadmap.research != branch)
                .accessibilityIdentifier("research.\(branch.rawValue)")
            }
        } else {
            Text("Available after your first Funding Round.").foregroundStyle(.secondary)
        }
    }
}

private struct ResearchOptionRows: View {
    @Binding var selection: ResearchBranch?

    var body: some View {
        ChoiceRow(title: "No specialization", detail: "Start with baseline costs and production.", selected: selection == nil) {
            selection = nil
        }
        ForEach(ResearchBranch.allCases) { branch in
            ChoiceRow(title: branch.title, detail: branch.detail, selected: selection == branch) {
                selection = branch
            }
            .accessibilityIdentifier("nextResearch.\(branch.rawValue)")
        }
    }
}

private struct PitchDeckView: View {
    @ObservedObject var store: GameStore

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 14) {
                Text("\(store.roadmap.slides.count) of \(PitchSlide.allCases.count) collected · Cosmetic only")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                ForEach(Array(PitchSlide.allCases.enumerated()), id: \.element.id) { index, slide in
                    let unlocked = store.roadmap.slides.contains(slide)
                    VStack(alignment: .leading, spacing: 10) {
                        HStack {
                            Text("SLIDE \(index + 1) · \(unlocked ? "IN THE DECK" : "LOCKED")")
                                .font(.caption.weight(.semibold).monospaced())
                            Spacer()
                            Image(systemName: unlocked ? slide.icon : "lock")
                                .font(.title2)
                                .accessibilityHidden(true)
                        }
                        Text(unlocked ? slide.title : slide.requirement).font(.title3.bold())
                        if unlocked {
                            Text(slide.caption).foregroundStyle(.secondary)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(16)
                    .background {
                        let accent = index.isMultiple(of: 2) ? Color.terminalGreen : Color.forkCyan
                        RoundedRectangle(cornerRadius: 14)
                            .fill(LinearGradient(colors: [unlocked ? accent.opacity(0.23) : .panel,
                                                         .panel], startPoint: .topTrailing, endPoint: .bottomLeading))
                    }
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("slide.\(slide.rawValue)")
                }
            }
            .padding(16)
        }
        .background(Color.minerBackground)
        .navigationTitle("Pitch Deck")
    }
}

private struct IPOView: View {
    @ObservedObject var store: GameStore
    @State private var confirm = false
    @State private var finished = false

    var body: some View {
        Form {
            if store.roadmap.charters > 0 {
                Section("Charter active") {
                    Label("Already listed", systemImage: "checkmark.circle.fill")
                    Text("At each future Funding Round, you can keep your Research Branch or choose a new one.")
                }
            } else {
                Section("Requirements") {
                    LabeledContent("Funding Rounds", value: "\(store.roadmap.fundingRounds) / 5")
                    LabeledContent("VC Billions", value: "\(store.prestigeCores) / 25")
                    LabeledContent("Current run earnings", value: "\(formatHash(store.runEarned)) / 10M")
                }
                Section("What carries forward") {
                    Text("Gain one charter. A charter lets your chosen Research Branch survive every future Funding Round.")
                    Text("Keep your Pitch Deck, side labs, records, funding history and Ops settings.")
                }
                Section("What resets") {
                    Text("Lose all \(vcBillionsLabel(store.prestigeCores)) and the VC boost. Tokens, models, contracts, Hype and the Investor Mandate also reset.")
                    Button("Take the Lab Public", role: .destructive) { confirm = true }
                        .disabled(!store.canIPO)
                        .accessibilityIdentifier("openIPOConfirmation")
                }
            }
        }
        .navigationTitle(store.roadmap.charters > 0 ? "IPO" : "IPO Preview")
        .confirmationDialog("Start an IPO?", isPresented: $confirm, titleVisibility: .visible) {
            Button("Confirm IPO", role: .destructive) { finished = store.incorporate() }
        } message: {
            Text("Trade your current run and all \(vcBillionsLabel(store.prestigeCores)) for a charter.")
        }
        .alert("Charter granted", isPresented: $finished) {
            Button("Done", role: .cancel) {}
        } message: {
            Text("Your chosen Research Branch now survives Funding Rounds.")
        }
    }
}

func localizedDecimal(_ value: Decimal) -> String {
    NSDecimalNumber(decimal: value).description(withLocale: Locale.current)
}

func readableTokens(_ value: Decimal) -> String {
    if value >= 1_000 { return formatHash(value) }
    return localizedDecimal(value)
}

private func runDuration(_ interval: TimeInterval?) -> String {
    guard let interval else { return "Not measured" }
    if interval < 1 { return "Under 1s" }
    let formatter = DateComponentsFormatter()
    formatter.allowedUnits = [.day, .hour, .minute, .second]
    formatter.unitsStyle = .abbreviated
    formatter.maximumUnitCount = 2
    return formatter.string(from: interval) ?? "Not measured"
}
