package com.example.idleminer

import java.math.BigDecimal

enum class ComputeContract(val title: String, val modelId: String? = null) {
    BATCH("Batch Prompts"),
    CPU("Quantization Pass", "cpu"),
    GPU1("Quantization Pass", "gpu1"),
    GPU2("Quantization Pass", "gpu2"),
    ASIC("Quantization Pass", "asic"),
    RIG("Quantization Pass", "rig"),
    RACK("Quantization Pass", "rack"),
    DATACENTER("Quantization Pass", "datacenter"),
    QUANTUM("Quantization Pass", "quantum"),
}

enum class DemoDay(val headline: String, val nextAction: String) {
    BUY_MODEL("Lab files for pre-revenue greatness", "Buy your first model with Tokens from Prompt."),
    MILESTONE("Ten models share one office chair", "Own 10 copies of any model for its first production milestone."),
    FUNDING("Investors request a demo of the demo", "Earn 1 million Tokens this run, then review a Funding Round."),
    COMPLETE("Demo Day wrapped", ""),
    SKIPPED("Demo Day skipped", ""),
}

data class ModelTarget(val model: Upgrade, val milestone: MilestoneProgress)
data class WelcomeBack(val earned: Big, val target: ModelTarget?)

internal fun SaveData.advanceDemo(): SaveData {
    if (demo == DemoDay.SKIPPED || demo == DemoDay.COMPLETE) return this
    val reached = when {
        prestigeCoins > 0L -> DemoDay.COMPLETE
        counts.values.any { it >= 10 } -> DemoDay.FUNDING
        counts.values.any { it > 0 } -> DemoDay.MILESTONE
        else -> DemoDay.BUY_MODEL
    }
    return copy(demo = maxOf(demo, reached))
}

internal fun SaveData.nextModelTarget(): ModelTarget? =
    GameCatalog.withCounts(counts).asSequence().filter { it.count > 0 }
        .map { ModelTarget(it, milestoneProgress(it.count)) }
        .filter { it.milestone.next > it.model.count }
        .minWithOrNull(compareBy<ModelTarget> { it.milestone.next - it.model.count }
            .thenByDescending { it.model.currentRate })

internal fun SaveData.modelRate(upgrade: Upgrade): Big = upgrade.currentRate.multiply(
    if (contracts.any { it.modelId == upgrade.id }) big(2) else BigDecimal.ONE, MC,
).multiply(career.research?.rate ?: BigDecimal.ONE, MC)

internal fun SaveData.pricedModels(): List<Upgrade> {
    val factor = career.research?.modelCost ?: BigDecimal.ONE
    return GameCatalog.withCounts(counts).map { it.copy(baseCost = it.baseCost.multiply(factor, MC)) }
}

internal fun SaveData.basePassive(): Big =
    GameCatalog.withCounts(counts).fold(BigDecimal.ZERO) { total, model -> total.add(modelRate(model), MC) }

internal fun SaveData.production(): Big =
    basePassive().multiply(prestigeMultiplier(prestigeCoins), MC).multiply(career.mandate.passive, MC)

internal fun SaveData.promptValue(boosted: Boolean): Big =
    tapValue(basePassive(), prestigeMultiplier(prestigeCoins), boosted)
        .multiply(if (ComputeContract.BATCH in contracts) big(2) else BigDecimal.ONE, MC)
        .multiply(career.research?.prompt ?: BigDecimal.ONE, MC)

internal fun SaveData.contractCost(contract: ComputeContract): Big = (contract.modelId?.let { id ->
    GameCatalog.defaultUpgrades.first { it.id == id }.baseCost.multiply(big(20), MC)
} ?: big(100)).multiply(career.mandate.contractCost, MC)
    .multiply(career.research?.contractCost ?: BigDecimal.ONE, MC)

internal fun SaveData.canBuyContract(contract: ComputeContract): Boolean =
    contract !in contracts && (contract.modelId == null || (counts[contract.modelId] ?: 0) > 0) &&
        hash >= contractCost(contract)

internal fun SaveData.buyContract(contract: ComputeContract): SaveData =
    if (canBuyContract(contract)) copy(hash = hash.subtract(contractCost(contract), MC), contracts = contracts + contract)
    else this

internal fun SaveData.buyModels(model: Upgrade, quantity: Int): SaveData {
    if (model.count != (counts[model.id] ?: 0) || quantity <= 0 || quantity > Int.MAX_VALUE - model.count) return this
    val price = model.bulkCost(quantity)
    if (hash < price) return this
    return copy(hash = hash.subtract(price, MC), counts = counts + (model.id to model.count + quantity))
        .advanceDemo().unlockPitchSlides()
}

internal fun SaveData.credit(amount: Big, now: Long): SaveData =
    if (amount.signum() <= 0) this
    else copy(hash = hash.add(amount, MC), runEarned = runEarned.add(amount, MC))
        .recordFirstMillion(now).unlockPitchSlides()

internal fun SaveData.creditWindow(rate: Big, startWallMs: Long, seconds: Long, boostedSeconds: Long): SaveData {
    val amount = accrue(rate, seconds, boostedSeconds)
    val threshold = big(PRESTIGE_THRESHOLD)
    val end = startWallMs + seconds * 1000L
    if (career.runStartedAt == 0L || career.firstMillionSeconds != null || runEarned >= threshold ||
        runEarned.add(amount, MC) < threshold) return credit(amount, end)
    var low = 1L
    var high = seconds
    while (low < high) {
        val mid = low + (high - low) / 2
        if (runEarned.add(accrue(rate, mid, boostedSeconds), MC) >= threshold) high = mid else low = mid + 1
    }
    return credit(amount, (startWallMs + low * 1000L).coerceAtLeast(career.runStartedAt))
}

enum class Mandate(val title: String, val detail: String, val passive: Big = big(1), val contractCost: Big = big(1)) {
    STANDARD("Independent", "No production or cost changes."),
    PASSIVE("Capacity First", "+25% passive production. Prompt value is unchanged.", passive = big("1.25")),
    CONTRACTS("Lean Compute", "−25% Compute Contract prices.", contractCost = big("0.75")),
}

enum class ResearchBranch(
    val title: String,
    val detail: String,
    val modelCost: Big = big(1),
    val rate: Big = big(1),
    val prompt: Big = big(1),
    val contractCost: Big = big(1),
) {
    EDGE("Edge Models", "Models cost 20% less but produce 10% fewer Tokens.",
        modelCost = big("0.8"), rate = big("0.9")),
    OPEN("Open Weights", "Prompts earn 50% more and Contracts cost 15% less.",
        prompt = big("1.5"), contractCost = big("0.85")),
    CLUSTER("Giant Clusters", "Models produce 25% more but cost 15% more.",
        modelCost = big("1.15"), rate = big("1.25")),
}

enum class PitchSlide(val title: String, val unlock: String, val line: String, val art: String) {
    FIRST_MODEL("The Prototype", "Buy a model", "A competent demo is a strategic surprise.", "·──◇──·"),
    MILESTONE("The Replication Study", "Own 10 copies of one model", "Our first reproducible result: ten invoices.", "◇◇◇◇◇"),
    FIRST_FUNDING("The Term Sheet", "Complete a Funding Round", "The lab has successfully raised more runway.", "▁▂▃▅▇"),
    MILLION("The Token Slide", "Earn 1 million Tokens in one run", "A million Tokens. Context available on request.", "◎ · ◎ · ◎"),
    FIVE_ROUNDS("The Board Packet", "Complete five Funding Rounds", "Five pivots and counting. We call it direction.", "▱ ▰ ▱ ▰"),
    IPO("The Opening Bell", "Complete an IPO", "Our new ticker is a legally distinct sound.", "╲│╱ ◇ ╲│╱"),
}

data class OpsSettings(val enabled: Boolean = false, val reserve: Big = BigDecimal.ZERO)

data class Career(
    val mandate: Mandate = Mandate.STANDARD,
    val ops: OpsSettings = OpsSettings(),
    val slides: Set<PitchSlide> = emptySet(),
    val rounds: Int = 0,
    val runStartedAt: Long = 0L,
    val firstMillionSeconds: Long? = null,
    val lastMillionSeconds: Long? = null,
    val bestMillionSeconds: Long? = null,
    val research: ResearchBranch? = null,
    val chartered: Boolean = false,
)

data class FundingRecap(
    val gained: Long,
    val totalCoins: Long,
    val mandate: Mandate,
    val thisRunSeconds: Long?,
    val previousRunSeconds: Long?,
    val bestSeconds: Long?,
)

internal fun SaveData.unlockPitchSlides(): SaveData {
    val unlocked = buildSet {
        if (counts.values.any { it > 0 } || prestigeCoins > 0L || career.rounds > 0) add(PitchSlide.FIRST_MODEL)
        if (counts.values.any { it >= 10 }) add(PitchSlide.MILESTONE)
        if (prestigeCoins > 0L || career.rounds > 0) add(PitchSlide.FIRST_FUNDING)
        if (runEarned >= big(PRESTIGE_THRESHOLD) || prestigeCoins > 0L || career.rounds > 0) add(PitchSlide.MILLION)
        if (career.rounds >= 5) add(PitchSlide.FIVE_ROUNDS)
        if (career.chartered) add(PitchSlide.IPO)
    }
    if (career.slides.containsAll(unlocked)) return this
    return copy(career = career.copy(slides = career.slides + unlocked))
}

internal fun SaveData.recordFirstMillion(now: Long): SaveData {
    val start = career.runStartedAt
    if (runEarned < big(PRESTIGE_THRESHOLD) || career.firstMillionSeconds != null || start <= 0 || now < start) return this
    val seconds = (now - start) / 1000
    return copy(career = career.copy(firstMillionSeconds = seconds,
        bestMillionSeconds = minOf(seconds, career.bestMillionSeconds ?: seconds)))
}

internal fun SaveData.fund(
    mandate: Mandate,
    now: Long,
    nextResearch: ResearchBranch? = career.research,
): Pair<SaveData, FundingRecap>? {
    val gained = prestigeCoinsFor(runEarned).coerceAtMost(Long.MAX_VALUE - prestigeCoins)
    if (gained <= 0L) return null
    val bank = prestigeCoins + gained
    val run = recordFirstMillion(now).unlockPitchSlides()
    val previous = run.career
    val recap = FundingRecap(gained, bank, mandate, previous.firstMillionSeconds,
        previous.lastMillionSeconds, previous.bestMillionSeconds)
    val next = SaveData(
        prestigeCoins = bank,
        demo = if (demo == DemoDay.SKIPPED) demo else DemoDay.COMPLETE,
        career = previous.copy(mandate = mandate, rounds = previous.rounds.coerceAtMost(Int.MAX_VALUE - 1) + 1,
            runStartedAt = now, firstMillionSeconds = null, lastMillionSeconds = previous.firstMillionSeconds,
            research = nextResearch.takeIf { previous.chartered }),
    ).unlockPitchSlides()
    return next to recap
}

internal fun SaveData.autoReinvest(): SaveData {
    if (!career.ops.enabled || hash <= career.ops.reserve) return this
    val spendable = hash.subtract(career.ops.reserve)
    var best: Upgrade? = null
    var bestPrice = BigDecimal.ONE
    var bestGain = BigDecimal.ZERO
    for (model in pricedModels()) {
        if (model.count == Int.MAX_VALUE) continue
        val price = model.bulkCost(1)
        if (price > spendable) continue
        val gain = modelRate(model.copy(count = model.count + 1)).subtract(modelRate(model))
        if (gain.multiply(bestPrice) > bestGain.multiply(price)) {
            best = model
            bestPrice = price
            bestGain = gain
        }
    }
    return best?.let { buyModels(it, 1) } ?: this
}

internal val SaveData.researchUnlocked: Boolean
    get() = career.rounds > 0 || prestigeCoins > 0L || PitchSlide.FIRST_FUNDING in career.slides

internal const val IPO_ROUNDS = 5
internal const val IPO_COINS = 25L
internal val IPO_EARNED: Big = big(10_000_000)

internal val SaveData.ipoAvailable: Boolean
    get() = !career.chartered && career.rounds >= IPO_ROUNDS && prestigeCoins >= IPO_COINS && runEarned >= IPO_EARNED

internal fun SaveData.goPublic(now: Long): SaveData? {
    if (!ipoAvailable) return null
    val preserved = unlockPitchSlides().career
    return SaveData(
        demo = demo,
        career = preserved.copy(chartered = true, runStartedAt = now, firstMillionSeconds = null,
            lastMillionSeconds = preserved.firstMillionSeconds),
    ).unlockPitchSlides()
}
