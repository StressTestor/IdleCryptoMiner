package com.example.idleminer

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

@Composable
internal fun ResearchChoices(
    selected: ResearchBranch?,
    includeNone: Boolean = true,
    onSelect: (ResearchBranch?) -> Unit,
) {
    Column(Modifier.selectableGroup()) {
        if (includeNone) ChoiceRow("No specialization", "Use standard model and Contract rules.", selected == null) { onSelect(null) }
        ResearchBranch.entries.forEach { branch ->
            ChoiceRow(branch.title, branch.detail, selected == branch) { onSelect(branch) }
        }
    }
}

@Composable
internal fun ResearchDialog(lab: SaveData, onClose: () -> Unit, onSelect: (ResearchBranch) -> Unit) {
    val current = lab.career.research
    var pending by rememberSaveable { mutableStateOf<ResearchBranch?>(null) }
    LabDialog("Research Branches", onClose) {
        when {
            !lab.researchUnlocked -> Text("Finish a Funding Round to choose a lab strategy.")
            current != null -> {
                Text("${current.title} is active for the rest of this run.")
                Text(current.detail)
            }
            else -> {
                Text("Choose a strategy. It stays active until the next Funding Round or IPO.")
                ResearchChoices(pending, includeNone = false) { pending = it }
                Button(onClick = { pending?.let(onSelect) }, enabled = pending != null, modifier = Modifier.fillMaxWidth()) {
                    Text("Commit to this branch")
                }
            }
        }
    }
}

@Composable
internal fun IpoDialog(lab: SaveData, onClose: () -> Unit, onList: () -> Unit) {
    val confirm: (@Composable () -> Unit)? = if (lab.ipoAvailable) {
        { Button(onClick = onList, modifier = Modifier.testTag("confirmIpo")) { Text("List the lab") } }
    } else null
    LabDialog("IPO", onClose, confirm = confirm) {
        if (lab.career.chartered) {
            Text("Your public charter is active. You can carry, switch, or clear your Research Branch at every Funding Round.")
        } else {
            Text("List the lab to unlock a public charter. At each Funding Round, choose whether to carry, switch, or clear your Research Branch.")
            Text("Requirements", style = MaterialTheme.typography.titleSmall)
            Text("Funding Rounds: ${lab.career.rounds} / $IPO_ROUNDS")
            Text("Banked VC Billions: ${lab.prestigeCoins} / $IPO_COINS")
            Text("Tokens earned this run: ${formatBig(lab.runEarned)} / ${formatBig(IPO_EARNED)}")
            Text("Listing clears all ${lab.prestigeCoins} banked VC Billions, unbanked funding, Tokens, models, Contracts, and Hype Cycle.")
            Text("Your current Research Branch, Mandate, Pitch Deck, Ops settings, and side-lab progress stay.")
        }
    }
}

@Composable
internal fun BenchmarkScreen(
    run: Benchmark,
    best: Big?,
    onExit: () -> Unit,
    onPrompt: () -> Unit,
    onBuy: (String) -> Unit,
    onRetry: () -> Unit,
) {
    SideLabScreen("Benchmark Runs", onExit) {
        Text("Start with 100 Tokens. Each Prompt or model purchase uses one decision. There’s no timer or passive income; the final score is the models’ base Tokens/sec.")
        Text("${run.decisions} / $BENCHMARK_DECISIONS decisions · ${displayRate(run.balance)} Tokens")
        Text(if (run.finished) "Final score: ${exactTokens(run.score)} Tokens/sec" else "Current score: ${exactTokens(run.score)} Tokens/sec",
            modifier = Modifier.testTag("benchmarkScore"))
        Text("Local best: ${best?.let(::exactTokens) ?: "not set"}")
        if (!run.finished) {
            Button(onClick = onPrompt, modifier = Modifier.fillMaxWidth().testTag("benchmarkPrompt")) {
                Text("Prompt · +${displayRate(run.perPrompt)}")
            }
            run.models.forEach { model ->
                val cost = model.bulkCost(1)
                UpgradeItem(model, run.balance >= cost, cost = cost) { onBuy(model.id) }
            }
        } else {
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("Retry benchmark") }
        }
    }
}

@Composable
internal fun SandboxScreen(
    lab: SaveData,
    now: Long,
    onExit: () -> Unit,
    onPrompt: () -> Unit,
    onBuy: (String) -> Unit,
    onContract: (ComputeContract) -> Unit,
    onMandate: (Mandate) -> Unit,
    onResearch: (ResearchBranch?) -> Unit,
) {
    var showContracts by rememberSaveable { mutableStateOf(false) }
    var showStrategy by rememberSaveable { mutableStateOf(false) }
    val boosted = now < lab.boostEndWallMs
    val rate = lab.production().multiply(if (boosted) big(BOOST_MULTIPLIER) else big(1), MC)
    SideLabScreen("Sandbox Lab", onExit) {
        Text("You’re playing a copy. Ops is off here, and leaving discards every change to this copy.")
        Text("${displayRate(lab.hash)} Tokens · ${displayRate(rate)}/sec")
        Text("${lab.career.mandate.title} · ${lab.career.research?.title ?: "No specialization"}")
        Button(onClick = onPrompt, modifier = Modifier.fillMaxWidth()) { Text("Prompt · +${displayRate(lab.promptValue(boosted))}") }
        OutlinedButton(onClick = { showStrategy = true }, modifier = Modifier.fillMaxWidth()) { Text("Try a strategy") }
        OutlinedButton(onClick = { showContracts = true }, modifier = Modifier.fillMaxWidth()) { Text("Compute Contracts") }
        lab.pricedModels().forEach { model ->
            val cost = model.bulkCost(1)
            UpgradeItem(model, lab.hash >= cost && model.count < Int.MAX_VALUE, cost = cost,
                ownedRate = lab.modelRate(model).multiply(prestigeMultiplier(lab.prestigeCoins), MC)
                    .multiply(lab.career.mandate.passive, MC)) { onBuy(model.id) }
        }
    }
    if (showContracts) ContractsDialog(lab, now, { showContracts = false }, onContract)
    if (showStrategy) {
        LabDialog("Sandbox strategy", { showStrategy = false }) {
            Text("These changes only apply to this temporary lab.")
            Text("Investor Mandate", style = MaterialTheme.typography.titleSmall)
            Column(Modifier.selectableGroup()) {
                Mandate.entries.forEach { mandate ->
                    ChoiceRow(mandate.title, mandate.detail, lab.career.mandate == mandate) { onMandate(mandate) }
                }
            }
            Text("Research Branch", style = MaterialTheme.typography.titleSmall)
            ResearchChoices(lab.career.research, onSelect = onResearch)
        }
    }
}
