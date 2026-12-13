package com.example.idleminer

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.math.RoundingMode
import kotlinx.coroutines.delay

internal fun displayRate(value: Big): String = when {
    value.signum() <= 0 -> "0"
    value < big("0.01") -> "<0.01"
    value < big(1000) -> value.setScale(2, RoundingMode.DOWN).stripTrailingZeros().toPlainString()
    else -> formatBig(value)
}

@Composable
internal fun PromptStation(
    perPrompt: Big,
    modelsOwned: Long,
    rate: Big,
    target: ModelTarget?,
    onShowModel: (String) -> Unit,
    onPrompt: () -> Big,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 326.dp && LocalDensity.current.fontScale <= 1.25f) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PromptReactor(perPrompt, onPrompt, Modifier.width(148.dp))
                RackPanel(modelsOwned, rate, target, onShowModel, Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PromptReactor(perPrompt, onPrompt)
                RackPanel(modelsOwned, rate, target, onShowModel)
            }
        }
    }
}

@Composable
private fun PromptReactor(perPrompt: Big, onPrompt: () -> Big, modifier: Modifier = Modifier) {
    var receipt by remember { mutableStateOf(big(0)) }
    var pulse by remember { mutableIntStateOf(0) }
    LaunchedEffect(pulse) {
        if (receipt.signum() > 0) {
            delay(1200)
            receipt = big(0)
        }
    }
    Column(
        modifier = modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(LabViolet, DarkBackground)), RoundedCornerShape(24.dp))
            .border(1.dp, LabViolet.copy(alpha = 0.8f), RoundedCornerShape(24.dp))
            .padding(vertical = 14.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("PROMPT REACTOR", color = ForkCyan, style = MaterialTheme.typography.labelMedium)
        Box(
            Modifier.size(136.dp).clip(CircleShape).testTag("promptReactor")
                .clickable(role = Role.Button, onClickLabel = "Generate Tokens") {
                    val gain = onPrompt()
                    if (gain.signum() > 0) {
                        receipt = receipt.add(gain, MC)
                        pulse++
                    }
                }
                .semantics { contentDescription = "Prompt" },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(Brush.radialGradient(
                    listOf(Color(0xFF4E8E83), Color(0xFF243D4E), DarkBackground),
                    center = Offset(size.width * 0.40f, size.height * 0.29f),
                    radius = size.width * 0.72f,
                ))
                drawCircle(NeonGreen, radius = size.minDimension / 2 - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
                drawCircle(ForkCyan.copy(alpha = 0.33f), radius = size.minDimension * 0.44f, style = Stroke(1.dp.toPx()))
                drawCircle(NeonGreen.copy(alpha = 0.45f), radius = 4.dp.toPx(),
                    center = Offset(size.width * 0.34f, size.height * 0.23f))
            }
            Text("Prompt", color = LabText, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.heightIn(min = 30.dp), contentAlignment = Alignment.Center) {
            if (receipt.signum() > 0) {
                val unit = if (receipt.compareTo(big(1)) == 0) "Token" else "Tokens"
                Text("+${exactTokens(receipt)} $unit", color = NeonGreen, fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("promptReceipt"))
            } else {
                Text("+${displayRate(perPrompt)} per Prompt", color = LabMuted)
            }
        }
    }
}

@Composable
private fun RackPanel(
    modelsOwned: Long,
    rate: Big,
    target: ModelTarget?,
    onShowModel: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val online = modelsOwned > 0
    val secondBank = modelsOwned >= 10
    Surface(
        modifier.fillMaxWidth().testTag("rack"),
        shape = RoundedCornerShape(18.dp),
        color = LabViolet,
        border = BorderStroke(1.dp, if (online) NeonGreen.copy(alpha = 0.4f) else LabMuted.copy(alpha = 0.35f)),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (online) "Rack 01 · Online" else "Rack 01 · Standby",
                color = if (online) NeonGreen else LabMuted, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RackBank(if (online) NeonGreen else LabMuted.copy(alpha = 0.4f), Modifier.weight(1f))
                if (secondBank) RackBank(LabAmber, Modifier.weight(1f))
            }
            if (secondBank) Text("Bank 02 · Online", color = LabAmber,
                style = MaterialTheme.typography.labelMedium, modifier = Modifier.testTag("bank02"))
            Text("${displayRate(rate)} Tokens/sec", color = LabText, fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("rackRate"))
            if (!online) {
                Text("Train your first model to power up.", color = LabMuted)
            } else if (!secondBank) {
                Text("${modelsOwned}/10 models for Bank 02", color = LabMuted,
                    style = MaterialTheme.typography.labelMedium)
            }
            target?.let { RackTarget(it) { onShowModel(it.model.id) } }
        }
    }
}

@Composable
private fun RackBank(accent: Color, modifier: Modifier) {
    Canvas(modifier.height(35.dp).clip(RoundedCornerShape(7.dp)).background(DarkBackground)) {
        val inset = 7.dp.toPx()
        val rowHeight = 4.dp.toPx()
        val light = 2.dp.toPx()
        repeat(3) { row ->
            val y = size.height * (row + 1) / 4
            drawRoundRect(accent.copy(alpha = 0.20f),
                topLeft = Offset(inset, y - rowHeight / 2),
                size = Size((size.width - inset * 2).coerceAtLeast(0f), rowHeight),
                cornerRadius = CornerRadius(rowHeight / 2))
            drawCircle(accent, radius = light, center = Offset(size.width - inset - light, y))
        }
    }
}

@Composable
private fun RackTarget(target: ModelTarget, onShowModel: () -> Unit) {
    val (model, milestone) = target
    if (milestone.next <= model.count) return
    val remaining = milestone.next - model.count
    val multiplier = formatBig(milestoneMultiplier(milestone.next))
    Column(Modifier.testTag("nextMilestone"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Next milestone", color = ForkCyan, style = MaterialTheme.typography.labelMedium)
        Text("${model.name} · ${model.count}/${milestone.next} owned", color = LabText)
        Text("$remaining more for ×$multiplier model production", color = LabMuted)
        LinearProgressIndicator(
            progress = { (model.count - milestone.previous).toFloat() / (milestone.next - milestone.previous) },
            modifier = Modifier.fillMaxWidth(),
            color = ForkCyan,
        )
        TextButton(onClick = onShowModel) { Text("Go to model", color = ForkCyan) }
    }
}

internal data class ModelPurchaseNotice(val model: String, val rateGained: Big, val goal: Int?, val multiplier: Big?) {
    val milestone get() = goal != null
}

@Composable
internal fun PurchaseNotice(notice: ModelPurchaseNotice, modifier: Modifier = Modifier) {
    val accent = if (notice.milestone) LabAmber else NeonGreen
    Surface(modifier = modifier.fillMaxWidth().testTag("purchaseNotice")
        .semantics { liveRegion = LiveRegionMode.Polite },
        color = LabViolet, contentColor = LabText, shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, accent),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(if (notice.milestone) "Lab bulletin: GPUs request a corner office" else "Model trained",
                color = accent, fontWeight = FontWeight.Bold)
            if (notice.goal != null && notice.multiplier != null) {
                Text("${notice.model} · ${notice.goal} owned · ×${formatBig(notice.multiplier)} production")
            } else {
                Text(notice.model)
            }
            Text("+${exactTokens(notice.rateGained)} Tokens/sec", color = accent)
        }
    }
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
    Card(modifier.fillMaxWidth().padding(top = 12.dp),
        colors = CardDefaults.cardColors(containerColor = LabViolet, contentColor = LabText)) {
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
            val multiplier = formatBig(milestoneMultiplier(milestone.next))
            Text("${model.name}: ${model.count} / ${milestone.next} for ×$multiplier model production.")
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
