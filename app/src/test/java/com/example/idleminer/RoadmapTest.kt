package com.example.idleminer

import org.junit.Assert.*
import org.junit.Test

class RoadmapTest {
    private fun amount(expected: String, actual: Big) {
        assertEquals(0, big(expected).compareTo(actual))
    }

    @Test fun welcomeTargetsTheNearestOwnedMilestoneAndCreditsOnlyCappedEarnings() {
        val lab = SaveData(counts = mapOf("cpu" to 8, "gpu1" to 24))
        val target = lab.nextModelTarget()!!
        assertEquals("gpu1", target.model.id)
        assertEquals(25, target.milestone.next)
        val capped = offlineEarnings(lab.production(), 90_000, 15)
        val after = lab.creditWindow(lab.production(), 1000, OFFLINE_CAP_SECONDS, 15)
        assertEquals(capped, after.hash)
        assertEquals(after.hash, after.runEarned)
        assertEquals(lab.counts, after.counts)
    }

    @Test fun demoAndDeckAdvanceOnActualPurchasesAndSkipStaysSkipped() {
        val lab = SaveData(hash = big(1_000))
        val tier = lab.pricedModels().first()
        val first = lab.buyModels(tier, 1)
        assertEquals(DemoDay.MILESTONE, first.demo)
        assertEquals(setOf(PitchSlide.FIRST_MODEL), first.career.slides)
        val tenth = first.buyModels(first.pricedModels().first(), 9)
        assertEquals(DemoDay.FUNDING, tenth.demo)
        assertTrue(PitchSlide.MILESTONE in tenth.career.slides)
        val skipped = tenth.copy(demo = DemoDay.SKIPPED).credit(big(1_000_000), 2000)
        val reset = skipped.fund(Mandate.STANDARD, 3000)!!.first
        assertEquals(DemoDay.SKIPPED, reset.demo)
        assertTrue(reset.career.slides.containsAll(setOf(PitchSlide.MILESTONE, PitchSlide.FIRST_FUNDING, PitchSlide.MILLION)))
    }

    @Test fun contractsHaveExactEffectsAndMandateOnlyModifiesItsAdvertisedDimension() {
        val lab = SaveData(hash = big(500), counts = mapOf("cpu" to 1), prestigeCoins = 5)
        assertFalse(lab.canBuyContract(ComputeContract.GPU1))
        val quantized = lab.buyContract(ComputeContract.CPU)
        amount("300", quantized.hash)
        amount("0.3", quantized.production())
        assertSame(quantized, quantized.buyContract(ComputeContract.CPU))
        amount("3", quantized.buyContract(ComputeContract.BATCH).promptValue(false))

        val passive = quantized.copy(career = Career(mandate = Mandate.PASSIVE))
        amount("0.375", passive.production())
        assertEquals(quantized.promptValue(false), passive.promptValue(false))
        val lean = quantized.copy(career = Career(mandate = Mandate.CONTRACTS, research = ResearchBranch.OPEN))
        amount("63.75", lean.contractCost(ComputeContract.BATCH))
    }

    @Test fun recapBanksActualGainAndMeasuresTheFirstMillionInsideAnAwayWindow() {
        val initial = SaveData(runEarned = big(999_970), prestigeCoins = 4, contracts = setOf(ComputeContract.BATCH),
            career = Career(runStartedAt = 1000, lastMillionSeconds = 20, bestMillionSeconds = 18))
        val earned = initial.creditWindow(big(10), 31_000, 120, 2)
        assertEquals(32L, earned.career.firstMillionSeconds)
        val (reset, recap) = earned.fund(Mandate.PASSIVE, 200_000)!!
        assertEquals(FundingRecap(1, 5, Mandate.PASSIVE, 32, 20, 18), recap)
        assertEquals(5L, reset.prestigeCoins)
        assertEquals(Mandate.PASSIVE, reset.career.mandate)
        assertEquals(32L, reset.career.lastMillionSeconds)
        assertNull(reset.career.firstMillionSeconds)
        assertTrue(reset.contracts.isEmpty())
        amount("0", reset.hash)
    }

    @Test fun opsChoosesMarginalProductionAndRespectsTheReserve() {
        val lab = SaveData(hash = big(270), counts = mapOf("cpu" to 9), career = Career(ops = OpsSettings(true, big(150))))
        val next = lab.autoReinvest()
        assertEquals(10, next.counts["cpu"])
        assertNull(next.counts["gpu1"])
        assertTrue(next.hash >= big(150))
        val reserved = lab.copy(career = lab.career.copy(ops = OpsSettings(true, big(260))))
        assertSame(reserved, reserved.autoReinvest())
        val off = lab.copy(career = Career())
        assertSame(off, off.autoReinvest())
    }

    @Test fun winterKeepsItsOwnBalanceAndChangesLargerTierPriorities() {
        val main = SaveData(hash = big(500))
        val winter = WinterLab()
        amount("15", winter.price(winter.models[0]))
        amount("40500", winter.price(winter.models[3]))
        val active = winter.buy("cpu").tick(10)
        amount("10.5", active.balance)
        assertEquals(mapOf("cpu" to 1), active.counts)
        amount("500", main.hash)
    }

    @Test fun benchmarkIsDeterministicAndOnlyValidActionsConsumeDecisions() {
        val started = Benchmark()
        assertSame(started, started.buy("gpu1"))
        var run = started.buy("cpu")
        repeat(29) { run = run.prompt() }
        assertTrue(run.finished)
        amount("0.1", run.score)
        assertSame(run, run.prompt())
        assertSame(run, run.buy("cpu"))
        amount("100", Benchmark().balance)
    }

    @Test fun researchAndIpoResetOnlyTheIntendedProgress() {
        val career = Career(research = ResearchBranch.EDGE, rounds = 5, ops = OpsSettings(true, big(42)))
        val lab = SaveData(hash = big(100), counts = mapOf("cpu" to 1), runEarned = IPO_EARNED,
            prestigeCoins = 25, career = career)
        amount("9.2", lab.pricedModels().first().currentCost)
        amount("0.315", lab.production())
        assertNull(lab.copy(prestigeCoins = 24).goPublic(1000))
        val beforeListing = lab.fund(Mandate.STANDARD, 1000)!!.first
        assertNull(beforeListing.career.research)
        val listed = lab.goPublic(1000)!!
        assertTrue(listed.researchUnlocked)
        assertTrue(PitchSlide.IPO in listed.career.slides)
        assertEquals(ResearchBranch.EDGE, listed.career.research)
        assertEquals(0L, listed.prestigeCoins)
        assertEquals(career.ops, listed.career.ops)
        assertFalse(listed.ipoAvailable)
        val next = listed.copy(runEarned = IPO_EARNED).fund(Mandate.CONTRACTS, 2000, ResearchBranch.CLUSTER)!!.first
        assertEquals(ResearchBranch.CLUSTER, next.career.research)
        assertEquals(Mandate.CONTRACTS, next.career.mandate)
    }

    @Test fun sandboxStartsWithTheRealEconomyButChangesNeverTouchIt() {
        val real = SaveData(hash = big(500), contracts = setOf(ComputeContract.BATCH), prestigeCoins = 7,
            counts = mapOf("cpu" to 3), boostEndWallMs = 80_000,
            career = Career(ops = OpsSettings(true, big(12)), mandate = Mandate.CONTRACTS, research = ResearchBranch.OPEN))
        val copy = real.sandboxCopy()
        assertEquals(real.production(), copy.production())
        assertEquals(real.promptValue(true), copy.promptValue(true))
        assertFalse(copy.career.ops.enabled)
        assertTrue(real.career.ops.enabled)
        val changed = copy.buyContract(ComputeContract.CPU)
        assertTrue(ComputeContract.CPU in changed.contracts)
        assertFalse(ComputeContract.CPU in real.contracts)
        amount("500", real.hash)
    }
}
