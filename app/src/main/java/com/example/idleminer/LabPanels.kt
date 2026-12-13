package com.example.idleminer

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.math.RoundingMode

internal fun displayRate(value: Big): String = when {
    value.signum() <= 0 -> "0"
    value < big("0.01") -> "<0.01"
    value < big(1000) -> value.setScale(2, RoundingMode.DOWN).stripTrailingZeros().toPlainString()
    else -> formatBig(value)
}

@Composable
internal fun LabMenuButton(title: String, detail: String, enabled: Boolean = true, onClick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(title) }
        Text(detail, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun FundingDialog(lab: SaveData, onClose: () -> Unit, onFund: (Mandate, ResearchBranch?) -> Unit) {
    var choice by rememberSaveable { mutableStateOf(lab.career.mandate) }
    var research by rememberSaveable { mutableStateOf(lab.career.research) }
    val gain = prestigeCoinsFor(lab.runEarned).coerceAtMost(Long.MAX_VALUE - lab.prestigeCoins)
    LabDialog("Funding Round", onClose, confirm = {
        Button(onClick = { onFund(choice, research) }, enabled = gain > 0) { Text("Start Funding Round") }
    }) {
        Text("Bank ${vcBillions(gain)} for a total ×${exactTokens(prestigeMultiplier(lab.prestigeCoins + gain))} production from VC.")
        Text("This resets Tokens, models, Contracts, and Hype Cycle. Your Pitch Deck and Ops settings stay.")
        Text("Investor Mandate", style = MaterialTheme.typography.titleSmall)
        Text("Pick one for the next run. Change it at another Funding Round at no VC cost.")
        Column(Modifier.selectableGroup()) {
            Mandate.entries.forEach { mandate ->
                ChoiceRow(mandate.title, mandate.detail, choice == mandate) { choice = mandate }
            }
        }
        if (lab.career.chartered) {
            Text("Research for the next run", style = MaterialTheme.typography.titleSmall)
            ResearchChoices(research, onSelect = { research = it })
        } else if (lab.career.research != null) {
            Text("This run’s Research Branch will reset.")
        }
    }
}

@Composable
internal fun ChoiceRow(title: String, detail: String, selected: Boolean, onSelect: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RadioButton(selected, onClick = null)
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun duration(seconds: Long?): String = when {
    seconds == null -> "not recorded"
    seconds < 60 -> "${seconds}s"
    seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s"
    else -> "${seconds / 3600}h ${seconds / 60 % 60}m"
}

@Composable
internal fun FundingRecapDialog(recap: FundingRecap, onClose: () -> Unit) {
    LabDialog("Funding Recap", onClose) {
        Text("+${vcBillions(recap.gained)} banked. You now have ${vcBillions(recap.totalCoins)}.")
        Text("Total VC multiplier: ×${exactTokens(prestigeMultiplier(recap.totalCoins))}")
        Text("Mandate: ${recap.mandate.title}")
        HorizontalDivider()
        Text("Time to first million", style = MaterialTheme.typography.titleSmall)
        Text("This run: ${duration(recap.thisRunSeconds)}")
        Text("Previous run: ${duration(recap.previousRunSeconds)}")
        Text("Personal best: ${duration(recap.bestSeconds)}")
    }
}

@Composable
internal fun PitchDeckDialog(slides: Set<PitchSlide>, onClose: () -> Unit) {
    LabDialog("Pitch Deck", onClose) {
        Text("${slides.size} of ${PitchSlide.entries.size} slides · cosmetics only")
        PitchSlide.entries.forEach { slide ->
            HorizontalDivider()
            Text(slide.title, style = MaterialTheme.typography.titleSmall)
            if (slide in slides) {
                Text(slide.art, style = MaterialTheme.typography.headlineSmall, color = ForkCyan)
                Text(slide.line)
            } else Text("Locked · ${slide.unlock}")
        }
    }
}

@Composable
internal fun OpsDialog(settings: OpsSettings, onClose: () -> Unit, onSave: (OpsSettings) -> Unit) {
    var enabled by rememberSaveable { mutableStateOf(settings.enabled) }
    var input by rememberSaveable { mutableStateOf(settings.reserve.toString()) }
    val reserve = input.trim().toBigDecimalOrNull()
        ?.takeIf { it.signum() >= 0 && it.scale() in -1_000..1_000 }
    LabDialog("Ops Crew", onClose) {
        Text("When enabled, Ops buys at most one model per live production tick, never spending your reserved Tokens. Models earn on their own either way.")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("Auto-reinvest", Modifier.weight(1f))
            Switch(enabled, onCheckedChange = { enabled = it }, modifier = Modifier.testTag("opsSwitch"))
        }
        OutlinedTextField(value = input, onValueChange = { if (it.length <= 64) input = it },
            label = { Text("Token reserve") }, singleLine = true, isError = reserve == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
        if (reserve == null) Text("Enter a non-negative number.", color = MaterialTheme.colorScheme.error)
        Button(onClick = { reserve?.let { onSave(OpsSettings(enabled, it)) } }, enabled = reserve != null,
            modifier = Modifier.fillMaxWidth()) { Text("Save Ops settings") }
    }
}

@Composable
internal fun SideLabScreen(title: String, onExit: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.windowInsetsPadding(WindowInsets.systemBars)) {
            TextButton(onClick = onExit, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Back to main lab") }
            HorizontalDivider()
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, style = MaterialTheme.typography.headlineMedium, color = ForkCyan)
                content()
            }
        }
    }
}

@Composable
internal fun WinterScreen(winter: WinterLab, onExit: () -> Unit, onPrompt: () -> Unit, onBuy: (String) -> Unit) {
    SideLabScreen("AI Winter Lab", onExit) {
        Text("The compute budget froze: models produce half as much. The first three tiers cost ×1.5 and higher tiers cost ×2.25, favoring smaller models. This lab pauses when you leave.")
        Text("${displayRate(winter.balance)} Tokens · ${displayRate(winter.rate)}/sec")
        Button(onClick = onPrompt, modifier = Modifier.fillMaxWidth()) { Text("Prompt · +${displayRate(winter.perPrompt)}") }
        winter.models.forEach { model ->
            val cost = winter.price(model)
            UpgradeItem(model, winter.balance >= cost && model.count < Int.MAX_VALUE, cost = cost,
                ownedRate = model.currentRate.multiply(big("0.5"), MC)) { onBuy(model.id) }
        }
    }
}

internal fun exactTokens(value: Big): String =
    value.stripTrailingZeros().let { if (it.scale() in -15..12) it.toPlainString() else it.toEngineeringString() }

@Composable
internal fun LabCard(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = ForkCyan)
            content()
        }
    }
}

@Composable
internal fun WelcomeCard(report: WelcomeBack, onDismiss: () -> Unit, onShowModel: (String) -> Unit) {
    LabCard("Welcome back", Modifier.testTag("welcomeBack")) {
        Text("You earned ${exactTokens(report.earned)} Tokens while away. They’re already in your lab.")
        report.target?.let { (model, milestone) ->
            Text("${model.name}: ${model.count} / ${milestone.next} toward ×${milestone.factor} production.")
            OutlinedButton(onClick = { onShowModel(model.id) }) { Text("Show model") }
        }
        TextButton(onClick = onDismiss) { Text("Dismiss") }
    }
}

@Composable
internal fun DemoCard(step: DemoDay, onSkip: () -> Unit, onGo: () -> Unit) {
    LabCard("Demo Day · ${step.ordinal + 1} of 3", Modifier.testTag("demoDay")) {
        Text(step.headline, style = MaterialTheme.typography.titleSmall)
        Text(step.nextAction)
        OutlinedButton(onClick = onGo) {
            Text(if (step == DemoDay.FUNDING) "See Funding Round" else "Go to model shop")
        }
        TextButton(onClick = onSkip) { Text("Skip Demo Day") }
    }
}

@Composable
internal fun LabDialog(
    title: String,
    onClose: () -> Unit,
    confirm: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dismiss: (@Composable () -> Unit)? = if (confirm != null) {
        { TextButton(onClick = onClose) { Text("Cancel") } }
    } else null
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        },
        confirmButton = { if (confirm != null) confirm() else TextButton(onClick = onClose) { Text("Close") } },
        dismissButton = dismiss,
    )
}

@Composable
internal fun ContractsDialog(lab: SaveData, now: Long, onClose: () -> Unit, onBuy: (ComputeContract) -> Unit) {
    val boosted = now < lab.boostEndWallMs
    LabDialog("Compute Contracts", onClose) {
        Text("One-time upgrades for this run. A Funding Round clears them.")
        val models = GameCatalog.withCounts(lab.counts).associateBy { it.id }
        ComputeContract.entries.filter { it.modelId == null || (lab.counts[it.modelId] ?: 0) > 0 }.forEach { contract ->
            val model = models[contract.modelId]
            val owned = contract in lab.contracts
            val preview = lab.copy(contracts = lab.contracts + contract)
            val boost = if (boosted) big(BOOST_MULTIPLIER) else big(1)
            val gain = if (model == null) preview.promptValue(boosted).subtract(lab.promptValue(boosted), MC)
                else preview.production().subtract(lab.production(), MC).multiply(boost, MC)
            val unit = if (model == null) "Tokens per Prompt" else "Tokens/sec"
            HorizontalDivider()
            Text(if (model == null) contract.title else "${contract.title} · ${model.name}",
                style = MaterialTheme.typography.titleSmall)
            Text(if (owned) "Active this run" else "+${exactTokens(gain)} $unit at current production")
            if (!owned) {
                OutlinedButton(onClick = { onBuy(contract) }, enabled = lab.canBuyContract(contract),
                    modifier = Modifier.testTag("contract.${contract.name}")) {
                    Text("Buy · ${exactTokens(lab.contractCost(contract))} Tokens")
                }
            }
        }
    }
}
