package com.example.idleminer

import java.math.BigDecimal

enum class LabMode { MAIN, WINTER, BENCHMARK, SANDBOX }

data class WinterLab(val balance: Big = big(25), val counts: Map<String, Int> = emptyMap()) {
    val models: List<Upgrade> get() = GameCatalog.withCounts(counts)
    val rate: Big get() = passiveRate(models).multiply(big("0.5"), MC)
    val perPrompt: Big get() = tapValue(rate, BigDecimal.ONE, false)
    fun price(model: Upgrade): Big = model.bulkCost(1).multiply(big("1.5"), MC)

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
