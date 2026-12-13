package com.example.idleminer

import java.math.BigDecimal

enum class LabMode { MAIN, WINTER, BENCHMARK, SANDBOX }

private val winterSurcharged = GameCatalog.defaultUpgrades.drop(3).mapTo(mutableSetOf()) { it.id }

data class WinterLab(val balance: Big = big(25), val counts: Map<String, Int> = emptyMap()) {
    val models: List<Upgrade> get() = GameCatalog.withCounts(counts)
    val rate: Big get() = passiveRate(models).multiply(big("0.5"), MC)
    val perPrompt: Big get() = tapValue(rate, BigDecimal.ONE, false)
    fun price(model: Upgrade): Big =
        model.bulkCost(1).multiply(if (model.id in winterSurcharged) big("2.25") else big("1.5"), MC)

    fun prompt(): WinterLab = copy(balance = balance.add(perPrompt, MC))

    fun tick(seconds: Long): WinterLab = copy(balance = balance.add(accrue(rate, seconds, 0), MC))

    fun buy(id: String): WinterLab {
        val model = models.firstOrNull { it.id == id } ?: return this
        if (model.count == Int.MAX_VALUE) return this
        val cost = price(model)
        if (balance < cost) return this
        return copy(balance = balance.subtract(cost, MC), counts = counts + (id to model.count + 1))
    }
}

const val BENCHMARK_DECISIONS = 30

data class Benchmark(
    val balance: Big = big(100),
    val counts: Map<String, Int> = emptyMap(),
    val decisions: Int = 0,
) {
    val models: List<Upgrade> get() = GameCatalog.withCounts(counts)
    val score: Big get() = passiveRate(models)
    val finished: Boolean get() = decisions >= BENCHMARK_DECISIONS
    val perPrompt: Big get() = tapValue(score, BigDecimal.ONE, false)

    fun prompt(): Benchmark =
        if (finished) this else copy(balance = balance.add(perPrompt, MC), decisions = decisions + 1)

    fun buy(id: String): Benchmark {
        if (finished) return this
        val model = models.firstOrNull { it.id == id } ?: return this
        val cost = model.bulkCost(1)
        if (cost > balance) return this
        return copy(balance = balance.subtract(cost, MC), counts = counts + (id to model.count + 1), decisions = decisions + 1)
    }
}

internal fun SaveData.sandboxCopy(): SaveData =
    copy(career = career.copy(ops = career.ops.copy(enabled = false)))
