package com.example.idleminer

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoadmapUiTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun seed(
        tokens: String = "500",
        counts: String = "",
        runEarned: String = tokens,
        vc: Long = 0,
        lastSave: Long = System.currentTimeMillis(),
        completedRounds: Int? = null,
    ) = runBlocking {
        context.dataStore.edit { prefs ->
            prefs.clear()
            prefs[intPreferencesKey("save_version")] = if (completedRounds == null) 1 else 2
            prefs[stringPreferencesKey("hash")] = tokens
            prefs[stringPreferencesKey("upgrades")] = counts
            prefs[stringPreferencesKey("run_earned")] = runEarned
            prefs[longPreferencesKey("prestige_coins")] = vc
            prefs[longPreferencesKey("last_save")] = lastSave
            if (completedRounds != null) prefs[intPreferencesKey("funding_rounds")] = completedRounds
        }
    }

    private fun withGame(flow: () -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            ui.waitUntil(10_000) { ui.onAllNodesWithText("AI BUBBLE · MAIN LAB").fetchSemanticsNodes().isNotEmpty() }
            flow()
        }
    }

    @Test fun freshPromptsCombineAndDemoDayJumpsToTheFirstModel() {
        seed(tokens = "0")
        withGame {
            ui.onNodeWithText("Rack 01 · Standby").assertIsDisplayed()
            ui.onNodeWithTag("rackRate").assertTextEquals("0 Tokens/sec")
            ui.onNodeWithTag("bank02").assertDoesNotExist()
            ui.mainClock.autoAdvance = false
            try {
                ui.onNodeWithTag("promptReactor").performTouchInput {
                    repeat(10) {
                        down(center)
                        advanceEventTime(70)
                        up()
                        advanceEventTime(120)
                    }
                }
                ui.mainClock.advanceTimeByFrame()
                ui.onNodeWithTag("promptReceipt").assertTextEquals("+10 Tokens")
                ui.mainClock.advanceTimeBy(1400)
                ui.onNodeWithTag("promptReceipt").assertDoesNotExist()
            } finally {
                ui.mainClock.autoAdvance = true
            }
            ui.onNodeWithText("Go to model shop").performScrollTo().performClick()
            ui.waitUntil(5_000) { ui.onNodeWithTag("model.cpu").isDisplayed() }
            ui.onNodeWithTag("model.cpu").performClick()
            ui.onNodeWithTag("purchaseNotice").onChildren().filterToOne(hasText("+0.1 Tokens/sec"))
                .assertIsDisplayed()
            ui.onNodeWithTag("nextMilestone").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("9 more for ×2 model production").assertIsDisplayed()
            ui.onNodeWithText("Rack 01 · Online").performScrollTo().assertIsDisplayed()
            ui.onNodeWithTag("rackRate").assertTextEquals("0.1 Tokens/sec")
            ui.onNodeWithText("1/10 models for Bank 02").assertIsDisplayed()
        }
    }

    @Test fun aMixedFleetPowersBankTwoAndRestoresItAfterRelaunch() {
        seed(tokens = "1000", counts = "cpu:9")
        withGame {
            ui.onNodeWithText("9/10 models for Bank 02").performScrollTo().assertIsDisplayed()
            ui.onNodeWithTag("bank02").assertDoesNotExist()
            ui.onNodeWithTag("model.gpu1").performScrollTo().performClick()
            ui.onNodeWithTag("bank02").performScrollTo().assertTextEquals("Bank 02 · Online")
            ui.onNodeWithText("ChatGTP-2 · 9/10 owned").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("Lab bulletin: GPUs request a corner office").assertDoesNotExist()
        }
        withGame {
            ui.onNodeWithTag("bank02").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("ChatGTP-2 · 9/10 owned").assertIsDisplayed()
        }
    }

    @Test fun actualMilestonePurchaseShowsTheHeadlineAndRateGain() {
        seed(counts = "cpu:9")
        withGame {
            ui.onNodeWithTag("model.cpu").performScrollTo().performClick()
            ui.onNodeWithText("Lab bulletin: GPUs request a corner office").assertIsDisplayed()
            ui.onNodeWithText("ChatGTP-2 · 10 owned · ×2 production").assertIsDisplayed()
            ui.onNodeWithText("+1.1 Tokens/sec").assertIsDisplayed()
            ui.onNodeWithText("10/25 · ×4 at goal").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("15 more for ×4 model production").performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun onePromptUsesSingularAndHypeShowsAnExplicitActiveState() {
        seed(tokens = "0")
        withGame {
            ui.onNodeWithTag("promptReactor").performTouchInput { click() }
            ui.onNodeWithTag("promptReceipt").assertTextEquals("+1 Token")
            ui.onNodeWithText("HYPE CYCLE (2x FOR 5 MIN)").performScrollTo().performClick()
            ui.onNodeWithText("HYPE CYCLE ACTIVE:", substring = true).assertIsDisplayed().assertIsNotEnabled()
        }
    }

    private fun tap(label: String) = ui.onNodeWithText(label).performScrollTo().performClick()

    private fun tools(label: String) {
        tap("Lab tools")
        tap(label)
    }

    @Test fun legacyWelcomeReportsActualCappedTokensAndJumpsToTheModel() {
        seed(counts = "cpu:8", lastSave = System.currentTimeMillis() - 9 * 3600_000L)
        withGame {
            ui.onNodeWithTag("welcomeBack").assertIsDisplayed()
            ui.onNodeWithText("You earned 23040 Tokens while away.", substring = true).assertIsDisplayed()
            ui.onNodeWithText("ChatGTP-2: 8 / 10 for ×2 model production.").assertIsDisplayed()
            tap("Show model")
            ui.onNodeWithTag("welcomeBack").assertDoesNotExist()
            ui.onNodeWithTag("model.cpu").assertIsDisplayed()
        }
    }

    @Test fun contractsAndDemoDayPreviewTheGainAndSkipWithoutAReward() {
        seed(counts = "cpu:8")
        withGame {
            ui.onNodeWithText("Demo Day · 2 of 3").assertIsDisplayed()
            tap("Skip Demo Day")
            ui.onNodeWithTag("demoDay").assertDoesNotExist()
            tap("Compute Contracts")
            ui.onNodeWithText("+1 Tokens per Prompt", substring = true).assertIsDisplayed()
            ui.onNodeWithTag("contract.BATCH").performScrollTo().performClick()
            ui.onNodeWithText("Active this run").assertIsDisplayed()
            ui.onNodeWithText("Close").performClick()
            ui.onNodeWithText("+2 per Prompt").performScrollTo().assertIsDisplayed()
        }
        withGame { ui.onNodeWithTag("demoDay").assertDoesNotExist() }
    }

    @Test fun fundingCarriesTheChosenMandateAndShowsTheActualRecap() {
        seed(counts = "cpu:10", runEarned = "1000000")
        withGame {
            ui.onNodeWithText("FUNDING ROUND (+1)").performScrollTo().performClick()
            tap("Lean Compute")
            ui.onNodeWithText("Start Funding Round").performClick()
            ui.onNodeWithText("Funding Recap").assertIsDisplayed()
            ui.onNodeWithText("+1 VC Billion banked. You now have 1 VC Billion.").assertIsDisplayed()
            ui.onNodeWithText("Mandate: Lean Compute").assertIsDisplayed()
            ui.onNodeWithText("Close").performClick()
            ui.onNodeWithText("Lean Compute").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("VC ×1.10 (1 VC Billion)").assertIsDisplayed()
            ui.onNodeWithTag("fundingPreview").performScrollTo()
                .assertTextEquals("1.00M run Tokens to your next VC Billion")
        }
    }

    @Test fun deckAndOpsPreserveACosmeticUnlockAndTheConfiguredReserve() {
        seed(counts = "cpu:1")
        withGame {
            tools("Pitch Deck")
            ui.onNodeWithText("1 of 6 slides · cosmetics only").assertIsDisplayed()
            ui.onNodeWithText("Close").performClick()
            tools("Ops Crew")
            ui.onNodeWithTag("opsSwitch").performScrollTo().performClick()
            ui.onNodeWithText("Token reserve").performScrollTo().performTextReplacement("1000")
            tap("Save Ops settings")
            tap("Lab tools")
            ui.onNodeWithText("On · reserve 1000 Tokens.").performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun winterPersistsAndBenchmarkIsUntimedAndRetryable() {
        seed()
        withGame {
            tools("AI Winter Lab")
            ui.onNodeWithTag("model.cpu").performScrollTo().performClick()
            ui.onNodeWithText("Back to main lab").performClick()
            ui.onNodeWithText("500 TOKENS").assertExists()
            tools("AI Winter Lab")
            ui.onNodeWithText("Owned: 1").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("Back to main lab").performClick()
            tools("Benchmark Runs")
            ui.onNodeWithTag("model.cpu").performScrollTo().performClick()
            ui.onNodeWithTag("benchmarkPrompt").performScrollTo()
            repeat(29) { ui.onNodeWithTag("benchmarkPrompt").performClick() }
            ui.onNodeWithTag("benchmarkScore").assertTextEquals("Final score: 0.1 Tokens/sec")
            tap("Retry benchmark")
            ui.onNodeWithTag("benchmarkScore").assertTextEquals("Current score: 0 Tokens/sec")
            ui.onNodeWithText("Local best: 0.1").assertIsDisplayed()
        }
        withGame {
            tools("AI Winter Lab")
            ui.onNodeWithText("Owned: 1").performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun sandboxSpendingAndMandateChangesLeaveTheRealLabUntouched() {
        seed(vc = 1)
        withGame {
            tools("Sandbox Lab")
            tap("Try a strategy")
            tap("Lean Compute")
            ui.onNodeWithText("Close").performClick()
            tap("Compute Contracts")
            tap("Buy · 75 Tokens")
            ui.onNodeWithText("Active this run").assertIsDisplayed()
            ui.onNodeWithText("Close").performClick()
            ui.onNodeWithText("Back to main lab").performClick()
            tap("Compute Contracts")
            ui.onNodeWithText("Buy · 100 Tokens").assertIsDisplayed()
            ui.onNodeWithText("Active this run").assertDoesNotExist()
        }
    }

    @Test fun listingClearsBankedVcAndKeepsTheCommittedResearchBranch() {
        seed(runEarned = "10000000", vc = 25, completedRounds = 5)
        withGame {
            tools("Research Branches")
            tap("Edge Models")
            tap("Commit to this branch")
            tools("IPO")
            ui.onNodeWithText("Listing clears all 25 banked VC Billions", substring = true).performScrollTo().assertIsDisplayed()
            ui.onNodeWithTag("confirmIpo").performClick()
            ui.onNodeWithText("Public charter active").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("Edge Models").assertExists()
            ui.onNodeWithText("25 VC Billions", substring = true).assertDoesNotExist()
        }
    }
}
