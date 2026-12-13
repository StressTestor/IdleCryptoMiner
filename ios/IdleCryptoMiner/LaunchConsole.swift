import SwiftUI

struct PromptReceipt {
    private(set) var tokens: Decimal = 0
    private var lastTap: TimeInterval?

    mutating func add(_ amount: Decimal, at uptime: TimeInterval) {
        if let lastTap, uptime - lastTap < 1.2 {
            tokens += amount
        } else {
            tokens = amount
        }
        lastTap = uptime
    }
}

struct ModelPurchaseReceipt {
    let modelID: String
    let rateGain: Decimal
    let milestone: Int?
    let multiplier: Decimal
}

struct PromptConsole: View {
    let reward: Decimal
    let receipt: PromptReceipt
    let onTap: () -> Void

    var body: some View {
        VStack(spacing: 10) {
            Button(action: onTap) {
                VStack(spacing: 5) {
                    reactor
                        .accessibilityHidden(true)
                    Text("Prompt")
                        .font(.title2.monospaced().bold())
                    Text("+\(readableTokens(reward)) per tap")
                        .font(.footnote.monospaced())
                        .foregroundStyle(Color.terminalGreen)
                }
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .contentShape(Rectangle())
            }
            .buttonStyle(ReactorButtonStyle())
            .accessibilityLabel("Prompt")
            .accessibilityHint("Earns \(tokenAmount(reward))")
            .accessibilityIdentifier("prompt")

            Text(receipt.tokens > 0 ? "+\(tokenAmount(receipt.tokens))" : "Prompt receipt")
                .font(.caption.monospaced().weight(.semibold))
                .foregroundStyle(receipt.tokens > 0 ? Color.terminalGreen : .consoleSecondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 12)
                .padding(.vertical, 5)
                .background(Color.minerBackground, in: Capsule())
                .accessibilityIdentifier("promptReceipt")
        }
        .foregroundStyle(.white)
        .padding(14)
        .background {
            RoundedRectangle(cornerRadius: 22)
                .fill(RadialGradient(colors: [.terminalGreen.opacity(0.11), .panel],
                                     center: .top, startRadius: 4, endRadius: 225))
        }
        .overlay {
            RoundedRectangle(cornerRadius: 22).strokeBorder(Color.terminalGreen.opacity(0.24))
                .allowsHitTesting(false)
        }
    }

    private func tokenAmount(_ amount: Decimal) -> String {
        "\(readableTokens(amount)) \(amount == 1 ? "Token" : "Tokens")"
    }

    private var reactor: some View {
        ZStack {
            Circle().strokeBorder(Color.forkCyan.opacity(0.24), style: StrokeStyle(dash: [2, 5]))
            Circle()
                .fill(RadialGradient(colors: [.forkCyan.opacity(0.68), .panel, .minerBackground],
                                     center: .topLeading, startRadius: 2, endRadius: 116))
                .overlay {
                    Circle().strokeBorder(
                        LinearGradient(colors: [.white.opacity(0.85), .terminalGreen, .forkCyan.opacity(0.35)],
                                       startPoint: .topLeading, endPoint: .bottomTrailing), lineWidth: 2
                    )
                }
                .shadow(color: .forkCyan.opacity(0.35), radius: 12)
                .padding(8)
            Image(systemName: "bubble.left.and.bubble.right")
                .font(.system(size: 38, weight: .light))
                .foregroundStyle(Color.terminalGreen)
                .shadow(color: .terminalGreen.opacity(0.6), radius: 8)
            Image(systemName: "sparkle")
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(Color.forkCyan)
                .offset(x: 38, y: -41)
        }
        .frame(width: 118, height: 118)
    }
}

private struct ReactorButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed && !reduceMotion ? 0.97 : 1)
            .opacity(configuration.isPressed ? 0.78 : 1)
            .animation(reduceMotion ? nil : .easeOut(duration: 0.12), value: configuration.isPressed)
    }
}

struct MilestoneShortcut: View {
    let model: OwnedHardware
    let openModel: () -> Void

    var body: some View {
        let goal = milestoneProgress(model.count)
        let multiplier = formatHash(milestoneMultiplier(goal.next))
        Button(action: openModel) {
            VStack(alignment: .leading, spacing: 5) {
                HStack {
                    Label("NEXT MILESTONE", systemImage: "scope")
                        .font(.caption.monospaced().weight(.semibold))
                    Spacer()
                    Image(systemName: "chevron.right").font(.caption.weight(.semibold))
                }
                .foregroundStyle(Color.forkCyan)
                Text("\(model.name)  ·  \(model.count)/\(goal.next)")
                    .font(.subheadline.monospaced().bold())
                    .foregroundStyle(.white)
                ProgressView(value: Double(model.count - goal.previous), total: Double(goal.next - goal.previous))
                    .tint(.forkCyan)
                Text("\(goal.next - model.count) more for ×\(multiplier) model output")
                    .font(.caption.monospaced())
                    .foregroundStyle(Color.consoleSecondary)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(12)
            .background(Color.panel, in: RoundedRectangle(cornerRadius: 14))
            .overlay { RoundedRectangle(cornerRadius: 14).strokeBorder(Color.forkCyan.opacity(0.22)) }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Next milestone: \(model.name)")
        .accessibilityValue("\(model.count) of \(goal.next), \(goal.next - model.count) more for \(multiplier) times model output")
        .accessibilityHint("Shows this model in the shop")
        .accessibilityIdentifier("nextMilestone")
    }
}

struct PurchaseReceiptView: View {
    let receipt: ModelPurchaseReceipt

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            Label("+\(readableTokens(receipt.rateGain)) Tokens/sec", systemImage: "arrow.up.right")
                .font(.footnote.monospaced().bold())
                .foregroundStyle(Color.terminalGreen)
                .accessibilityLabel("Purchase added \(readableTokens(receipt.rateGain)) Tokens per second")
                .accessibilityIdentifier("purchaseGain")

            if let milestone = receipt.milestone {
                Text("Lab bulletin: GPUs request a corner office")
                    .font(.footnote.weight(.semibold))
                    .accessibilityIdentifier("milestoneHeadline")
                Text("\(milestone) owned · ×\(formatHash(receipt.multiplier)) model output")
                    .font(.caption.monospaced())
            }
        }
        .foregroundStyle(Color.milestoneAmber)
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(10)
        .background((receipt.milestone == nil ? Color.terminalGreen : .milestoneAmber).opacity(0.10),
                    in: RoundedRectangle(cornerRadius: 10))
    }
}
