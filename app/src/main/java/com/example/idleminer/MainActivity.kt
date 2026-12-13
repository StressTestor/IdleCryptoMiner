package com.example.idleminer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val viewModel: GameViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IdleMinerTheme {
                GameScreen(viewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onStart()
    }

    override fun onStop() {
        viewModel.onStop()
        super.onStop()
    }
}

val NeonGreen = Color(0xFF75F5C4)
val DarkBackground = Color(0xFF0B1020)
val ErrorRed = Color(0xFFFF8A95)
val ForkCyan = Color(0xFF68D8FF)
internal val LabViolet = Color(0xFF191637)
internal val LabAmber = Color(0xFFFFC66E)
internal val LabText = Color(0xFFE7EAFE)
internal val LabMuted = Color(0xFFBBC2DD)

@Composable
fun IdleMinerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = DarkBackground,
            surface = LabViolet,
            primary = NeonGreen,
            onPrimary = DarkBackground,
            secondary = ForkCyan,
            error = ErrorRed,
            onError = DarkBackground,
            onBackground = LabText,
            onSurface = LabText,
            onSurfaceVariant = LabMuted,
        ),
        typography = Typography(
            bodyLarge = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace),
            titleLarge = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace)
        ),
        content = content
    )
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun GameScreen(viewModel: GameViewModel) {
    val lab by viewModel.lab.collectAsStateWithLifecycle()
    val welcome by viewModel.welcome.collectAsStateWithLifecycle()
    val recap by viewModel.recap.collectAsStateWithLifecycle()
    val winter by viewModel.winter.collectAsStateWithLifecycle()
    val benchmark by viewModel.benchmark.collectAsStateWithLifecycle()
    val benchmarkBest by viewModel.benchmarkBest.collectAsStateWithLifecycle()
    val sandbox by viewModel.sandbox.collectAsStateWithLifecycle()
    val mode by viewModel.mode.collectAsStateWithLifecycle()
    val hash = lab.hash
    val upgrades = remember(lab.counts, lab.career.research) { lab.pricedModels() }
    val boostEndTime = lab.boostEndWallMs
    val nextTarget = remember(lab.counts) { lab.nextModelTarget() }
    val prestigeCoins = lab.prestigeCoins
    val runEarned = lab.runEarned
    val muted by viewModel.muted.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()

    val pendingCores = prestigeCoinsFor(runEarned)
    val multiplier = prestigeMultiplier(prestigeCoins)
    var showPrestigeDialog by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showResetConfirm by rememberSaveable { mutableStateOf(false) }
    var showContracts by rememberSaveable { mutableStateOf(false) }
    var showLabMenu by rememberSaveable { mutableStateOf(false) }
    var showDeck by rememberSaveable { mutableStateOf(false) }
    var showOps by rememberSaveable { mutableStateOf(false) }
    var showResearch by rememberSaveable { mutableStateOf(false) }
    var showIpo by rememberSaveable { mutableStateOf(false) }
    val mainScroll = rememberScrollState()
    val modelAnchors = remember { GameCatalog.defaultUpgrades.associate { it.id to BringIntoViewRequester() } }
    val fundingAnchor = remember { BringIntoViewRequester() }
    var destination by remember { mutableStateOf<BringIntoViewRequester?>(null) }
    var purchaseNotice by remember { mutableStateOf<ModelPurchaseNotice?>(null) }
    var purchaseEvent by remember { mutableIntStateOf(0) }
    LaunchedEffect(purchaseEvent, mode) {
        val notice = purchaseNotice ?: return@LaunchedEffect
        if (mode == LabMode.MAIN) delay(if (notice.milestone) 5000 else 2500)
        purchaseNotice = null
    }
    LaunchedEffect(destination) {
        destination?.bringIntoView()
        destination = null
    }
    LaunchedEffect(welcome, mode) {
        if (welcome != null && mode == LabMode.MAIN) mainScroll.scrollTo(0)
    }

    val context = LocalContext.current
    val sound = remember { SoundManager(context) }
    DisposableEffect(Unit) { onDispose { sound.release() } }
    sound.muted = muted

    val haptic = LocalHapticFeedback.current
    // Drives the boost countdown so it ticks once a second instead of freezing.
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }

    if (isLoading) {
        Box(
            modifier = Modifier.fillMaxSize().background(DarkBackground),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(color = NeonGreen)
        }
        return
    }

    if (mode != LabMode.MAIN) {
        BackHandler { viewModel.closeSideLab() }
        when (mode) {
            LabMode.WINTER -> winter?.let {
                WinterScreen(it, viewModel::closeSideLab, viewModel::promptWinter, viewModel::buyWinter)
            }
            LabMode.BENCHMARK -> BenchmarkScreen(benchmark, benchmarkBest, viewModel::closeSideLab,
                viewModel::promptBenchmark, viewModel::buyBenchmark, viewModel::openBenchmark)
            LabMode.SANDBOX -> sandbox?.let {
                SandboxScreen(it, now, viewModel::closeSideLab, viewModel::sandboxPrompt, viewModel::sandboxBuyModel,
                    viewModel::sandboxBuyContract, viewModel::sandboxMandate, viewModel::sandboxResearch)
            }
            LabMode.MAIN -> Unit
        }
        return
    }

    if (showSettings) {
        val version = remember {
            runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
                .getOrNull() ?: "1.0"
        }
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("SETTINGS") },
            text = {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Sound", color = Color.White)
                        Switch(checked = !muted, onCheckedChange = { viewModel.setMuted(!it) })
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { showSettings = false; showResetConfirm = true },
                        colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = DarkBackground),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("RESET PROGRESS") }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("AI Bubble v$version", color = LabMuted, fontSize = 12.sp)
                    Text(
                        "Simulation game. No real AI was harmed. Not affiliated with any actual AI company. No backend, real money, or gambling.",
                        color = LabMuted,
                        fontSize = 11.sp,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { showSettings = false },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonGreen, contentColor = Color.Black),
                ) { Text("CLOSE") }
            },
            containerColor = LabViolet,
            titleContentColor = NeonGreen,
            textContentColor = LabText,
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("RESET PROGRESS") },
            text = { Text("This wipes the main lab, Pitch Deck and side-lab progress. This cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = { viewModel.resetProgress(); showResetConfirm = false },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = DarkBackground),
                ) { Text("RESET") }
            },
            dismissButton = {
                Button(
                    onClick = { showResetConfirm = false },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.DarkGray, contentColor = NeonGreen),
                ) { Text("CANCEL") }
            },
            containerColor = LabViolet,
            titleContentColor = NeonGreen,
            textContentColor = LabText,
        )
    }

    if (showPrestigeDialog) {
        FundingDialog(lab, onClose = { showPrestigeDialog = false }, onFund = { mandate, research ->
            viewModel.prestige(mandate, research)
            sound.fork()
            showPrestigeDialog = false
        })
    }
    if (showContracts) {
        ContractsDialog(lab, now, onClose = { showContracts = false }, onBuy = viewModel::buyContract)
    }
    recap?.let { FundingRecapDialog(it, viewModel::dismissRecap) }
    if (showDeck) PitchDeckDialog(lab.career.slides) { showDeck = false }
    if (showOps) OpsDialog(lab.career.ops, onClose = { showOps = false }, onSave = {
        viewModel.setOps(it)
        showOps = false
    })
    if (showResearch) ResearchDialog(lab, onClose = { showResearch = false }, onSelect = {
        viewModel.chooseResearch(it)
        showResearch = false
    })
    if (showIpo) IpoDialog(lab, onClose = { showIpo = false }, onList = {
        viewModel.ipo()
        sound.fork()
        showIpo = false
    })
    if (showLabMenu) {
        LabDialog("Lab tools", onClose = { showLabMenu = false }) {
            LabMenuButton("Pitch Deck", "Collect cosmetic slides as you play.") {
                showLabMenu = false
                showDeck = true
            }
            LabMenuButton("Ops Crew", if (lab.career.ops.enabled) "On · reserve ${exactTokens(lab.career.ops.reserve)} Tokens."
                else "Off · optional automatic reinvestment.") {
                showLabMenu = false
                showOps = true
            }
            LabMenuButton("AI Winter Lab", if (winter == null) "Start a separate lab with limited compute."
                else "Resume your separate lab. It pauses when you leave.") {
                showLabMenu = false
                viewModel.openWinter()
            }
            LabMenuButton("Benchmark Runs", "A fixed 30-decision lab. Only your local best is saved.") {
                showLabMenu = false
                viewModel.openBenchmark()
            }
            LabMenuButton("Research Branches", lab.career.research?.title
                ?: if (lab.researchUnlocked) "Choose a strategy for this run." else "Unlocks after your first Funding Round.") {
                showLabMenu = false
                showResearch = true
            }
            LabMenuButton("IPO", if (lab.career.chartered) "Public charter active."
                else "Preview what listing will reset and what it unlocks.") {
                showLabMenu = false
                showIpo = true
            }
            LabMenuButton("Sandbox Lab", if (lab.researchUnlocked) "Experiment on a temporary copy of your lab."
                else "Unlocks after your first Funding Round.", enabled = lab.researchUnlocked) {
                showLabMenu = false
                viewModel.openSandbox()
            }
        }
    }

    Box(Modifier.fillMaxSize().background(DarkBackground)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .verticalScroll(mainScroll)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("AI BUBBLE · MAIN LAB", style = MaterialTheme.typography.labelLarge, color = ForkCyan)
            Text(
                text = "${displayRate(hash)} TOKENS",
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                color = NeonGreen
            )

            val rate = lab.production().multiply(if (now < boostEndTime) big(BOOST_MULTIPLIER) else big(1), MC)
            Text(
                text = "+${displayRate(rate)} Tokens/sec",
                fontSize = 16.sp,
                color = Color.LightGray
            )

            if (prestigeCoins > 0) {
                Text(
                    text = "VC ×${multiplier.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()} (${vcBillions(prestigeCoins)})",
                    fontSize = 14.sp,
                    color = ForkCyan
                )
            }
            if (lab.career.chartered) Text("Public charter active", color = ForkCyan)
            val strategy = listOfNotNull(lab.career.mandate.title.takeIf { lab.career.mandate != Mandate.STANDARD },
                lab.career.research?.title)
            if (strategy.isNotEmpty()) Text(strategy.joinToString(" · "), color = Color.LightGray)

            welcome?.let { report ->
                WelcomeCard(report, onDismiss = viewModel::dismissWelcome, onShowModel = { id ->
                    destination = modelAnchors.getValue(id)
                    viewModel.dismissWelcome()
                })
            }

            Spacer(modifier = Modifier.height(12.dp))

            PromptReactor(lab.promptValue(now < boostEndTime)) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                sound.tap()
                viewModel.onManualMine()
            }

            nextTarget?.let { target ->
                NextMilestoneCard(target) { destination = modelAnchors.getValue(target.model.id) }
            }

            if (lab.demo < DemoDay.COMPLETE) {
                DemoCard(lab.demo, onSkip = viewModel::skipDemo) {
                    if (lab.demo == DemoDay.FUNDING && pendingCores > 0) {
                        viewModel.reviewFunding()
                        showPrestigeDialog = true
                    } else {
                        destination = if (lab.demo == DemoDay.FUNDING) fundingAnchor
                        else modelAnchors.getValue(nextTarget?.model?.id ?: upgrades.first().id)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Hype Cycle: free, cooldown-gated boost (no ad). State derived from now.
            val boostActiveLeft = ((boostEndTime - now).coerceAtLeast(0) + 999) / 1000
            val cooldownLeft = ((boostEndTime - now + BOOST_COOLDOWN_MS).coerceAtLeast(0) + 999) / 1000
            val isBoostActive = boostActiveLeft > 0
            val onCooldown = !isBoostActive && cooldownLeft > 0

            OutlinedButton(
                onClick = {
                    if (!isBoostActive && !onCooldown) viewModel.activateBoost()
                },
                enabled = !isBoostActive && !onCooldown,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ForkCyan, disabledContentColor = LabMuted),
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    when {
                        isBoostActive -> "HYPE CYCLE ACTIVE: ${boostActiveLeft}s"
                        onCooldown -> "COOLDOWN: ${cooldownLeft}s"
                        else -> "HYPE CYCLE (2x FOR 5 MIN)"
                    }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Prestige (Funding Round)
            val canFork = pendingCores >= 1 && prestigeCoins < Long.MAX_VALUE
            Button(
                onClick = { if (canFork) { viewModel.reviewFunding(); showPrestigeDialog = true } },
                enabled = canFork,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ForkCyan,
                    contentColor = Color.Black,
                    disabledContainerColor = Color(0xFF202020),
                    disabledContentColor = Color.Gray
                ),
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).bringIntoViewRequester(fundingAnchor),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(if (canFork) "FUNDING ROUND (+$pendingCores)" else "FUNDING ROUND (LOCKED)")
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(prestigePreview(runEarned, hasFunded = lab.researchUnlocked), color = ForkCyan,
                modifier = Modifier.testTag("fundingPreview"))
            OutlinedButton(onClick = { showContracts = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Compute Contracts")
            }
            OutlinedButton(onClick = { showLabMenu = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Lab tools")
            }
            var bulk by rememberSaveable { mutableStateOf(1) }
            Row {
                listOf(1, 10, 100, 0).forEach { amount ->
                    TextButton(onClick = { bulk = amount }, modifier = Modifier.testTag("bulk.$amount")) {
                        Text(if (amount == 0) "Max" else "x$amount", color = if (bulk == amount) NeonGreen else Color.LightGray)
                    }
                }
            }
            // Shop
            Text("MODEL SHOP", fontSize = 20.sp, color = NeonGreen, modifier = Modifier.align(Alignment.Start))
            Spacer(modifier = Modifier.height(8.dp))

            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                upgrades.forEach { upgrade ->
                    val quantity = if (bulk == 0) upgrade.maxAffordable(hash) else bulk.coerceAtMost(Int.MAX_VALUE - upgrade.count)
                    val cost = upgrade.bulkCost(quantity.coerceAtLeast(1))
                    Box(Modifier.bringIntoViewRequester(modelAnchors.getValue(upgrade.id))) {
                        UpgradeItem(upgrade = upgrade, canAfford = quantity > 0 && hash >= cost, cost = cost,
                            label = if (bulk == 0) (if (quantity > 0) "Max ($quantity) " else "Max ") else "",
                            maxQuantity = if (bulk == 0) quantity else null,
                            ownedRate = lab.modelRate(upgrade).multiply(multiplier, MC).multiply(lab.career.mandate.passive, MC)) {
                            val purchase = viewModel.buyUpgrade(upgrade.id, quantity)
                            if (purchase != null) {
                                sound.buy()
                                val goal = milestoneProgress(purchase.count).previous
                                val milestone = goal.takeIf { it > upgrade.count }
                                purchaseNotice = ModelPurchaseNotice(
                                    upgrade.name, purchase.rateGained, milestone,
                                    milestone?.let { milestoneMultiplier(purchase.count) },
                                )
                                purchaseEvent++
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            TextButton(onClick = { showSettings = true }) {
                Text("SETTINGS", color = LabMuted)
            }
        }
        purchaseNotice?.let {
            PurchaseNotice(it, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.systemBars).padding(16.dp))
        }
    }
}

@Composable
fun UpgradeItem(
    upgrade: Upgrade,
    canAfford: Boolean,
    cost: Big = upgrade.currentCost,
    label: String = "",
    maxQuantity: Int? = null,
    ownedRate: Big = upgrade.currentRate,
    onBuy: () -> Unit,
) {
    val progress = milestoneProgress(upgrade.count)
    val goalMultiplier = if (progress.next > upgrade.count) formatBig(milestoneMultiplier(progress.next)) else null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("model.${upgrade.id}")
            .background(LabViolet, RoundedCornerShape(14.dp))
            .clickable(enabled = canAfford, role = Role.Button, onClickLabel = "Buy ${upgrade.name}", onClick = onBuy)
            .semantics {
                contentDescription = "${upgrade.name}, " +
                    (if (canAfford) "affordable" else "locked") +
                    ", cost ${displayRate(cost)}, owned ${upgrade.count}, " +
                    (maxQuantity?.let { "Max quantity $it, " } ?: "") +
                    (goalMultiplier?.let { "${upgrade.count}/${progress.next}, x$it at goal, " } ?: "") +
                    "current multiplier x${formatBig(milestoneMultiplier(upgrade.count))}"
            }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(upgrade.name, color = LabText, fontWeight = FontWeight.Bold)
            Text(if (upgrade.count == 0) "Not yet trained" else "+${displayRate(ownedRate)} Tokens/sec",
                color = LabMuted, fontSize = 12.sp)
            Text("Owned: ${upgrade.count}", color = NeonGreen, fontSize = 12.sp)
            if (goalMultiplier != null) {
                Text("${upgrade.count}/${progress.next} · ×$goalMultiplier at goal", color = ForkCyan, fontSize = 12.sp)
                LinearProgressIndicator(progress = { (upgrade.count - progress.previous).toFloat() / (progress.next - progress.previous) },
                    modifier = Modifier.fillMaxWidth().widthIn(max = 200.dp).testTag("milestone.${upgrade.id}"),
                    color = ForkCyan)
            }
        }

        Text(
            text = label + displayRate(cost),
            color = if (canAfford) NeonGreen else LabMuted,
            fontWeight = FontWeight.Bold
        )
    }
}
