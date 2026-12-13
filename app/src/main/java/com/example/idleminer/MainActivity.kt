package com.example.idleminer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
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

val NeonGreen = Color(0xFF00FF00)
val DarkBackground = Color(0xFF050505)
val ErrorRed = Color(0xFFFF0000)
val ForkCyan = Color(0xFF00BFFF)

@Composable
fun IdleMinerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = DarkBackground,
            surface = Color(0xFF101010),
            primary = NeonGreen,
            error = ErrorRed,
            onBackground = NeonGreen,
            onSurface = NeonGreen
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
    val shopAnchor = remember { BringIntoViewRequester() }
    var destination by remember { mutableStateOf<BringIntoViewRequester?>(null) }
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
                        colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("RESET PROGRESS") }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("AI Bubble v$version", color = Color.Gray, fontSize = 12.sp)
                    Text(
                        "Simulation game. No real AI was harmed. Not affiliated with any actual AI company. No backend, real money, or gambling.",
                        color = Color.Gray,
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
            containerColor = Color(0xFF101010),
            titleContentColor = NeonGreen,
            textContentColor = Color.White,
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
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = Color.White),
                ) { Text("RESET") }
            },
            dismissButton = {
                Button(
                    onClick = { showResetConfirm = false },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.DarkGray, contentColor = NeonGreen),
                ) { Text("CANCEL") }
            },
            containerColor = Color(0xFF101010),
            titleContentColor = NeonGreen,
            textContentColor = Color.White,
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DarkBackground)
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

        // Clicker (Fan)
        FanButton(onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            sound.tap()
            viewModel.onManualMine()
        })
        Text("+${displayRate(lab.promptValue(now < boostEndTime))} per Prompt", color = Color.LightGray)

        if (lab.demo < DemoDay.COMPLETE) {
            DemoCard(lab.demo, onSkip = viewModel::skipDemo) {
                if (lab.demo == DemoDay.FUNDING && pendingCores > 0) {
                    viewModel.reviewFunding()
                    showPrestigeDialog = true
                } else {
                    destination = if (lab.demo == DemoDay.FUNDING) fundingAnchor else shopAnchor
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Hype Cycle: free, cooldown-gated boost (no ad). State derived from now.
        val boostActiveLeft = ((boostEndTime - now).coerceAtLeast(0) + 999) / 1000
        val cooldownLeft = ((boostEndTime - now + BOOST_COOLDOWN_MS).coerceAtLeast(0) + 999) / 1000
        val isBoostActive = boostActiveLeft > 0
        val onCooldown = !isBoostActive && cooldownLeft > 0

        Button(
            onClick = {
                if (!isBoostActive && !onCooldown) viewModel.activateBoost()
            },
            enabled = !isBoostActive && !onCooldown,
            colors = ButtonDefaults.buttonColors(
                containerColor = NeonGreen,
                contentColor = Color.Black,
                disabledContainerColor = Color.DarkGray,
                disabledContentColor = NeonGreen
            ),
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
        Row(Modifier.bringIntoViewRequester(shopAnchor)) {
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
                        sound.buy()
                        viewModel.buyUpgrade(upgrade.id, quantity)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        TextButton(onClick = { showSettings = true }) {
            Text("SETTINGS", color = Color.Gray)
        }
    }
}

@Composable
fun FanButton(onClick: () -> Unit) {
    var isSpinning by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val scale by animateFloatAsState(if (isSpinning) 0.95f else 1f, label = "scale")

    LaunchedEffect(isSpinning) {
        if (isSpinning) {
            delay(500)
            isSpinning = false
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(170.dp)
            .scale(scale)
            .semantics {
                contentDescription = "Prompt"
                role = Role.Button
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClickLabel = "tap to prompt",
            ) {
                onClick()
                isSpinning = true
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRoundRect(
                color = NeonGreen,
                topLeft = androidx.compose.ui.geometry.Offset(12.dp.toPx(), 30.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(size.width - 24.dp.toPx(), size.height - 60.dp.toPx()),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(24.dp.toPx()),
                style = Stroke(width = 3.dp.toPx())
            )
            drawLine(
                color = NeonGreen,
                start = androidx.compose.ui.geometry.Offset(45.dp.toPx(), size.height - 30.dp.toPx()),
                end = androidx.compose.ui.geometry.Offset(30.dp.toPx(), size.height - 15.dp.toPx()),
                strokeWidth = 3.dp.toPx()
            )
        }
        
        Text("Prompt", color = Color.Gray, fontSize = 24.sp, fontWeight = FontWeight.Bold)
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("model.${upgrade.id}")
            .background(Color(0xFF101010), RoundedCornerShape(8.dp))
            .clickable(enabled = canAfford, role = Role.Button, onClickLabel = "Buy ${upgrade.name}", onClick = onBuy)
            .semantics {
                contentDescription = "${upgrade.name}, " +
                    (if (canAfford) "affordable" else "locked") +
                    ", cost ${displayRate(cost)}, owned ${upgrade.count}, " +
                    (maxQuantity?.let { "Max quantity $it, " } ?: "") +
                    "${upgrade.count}/${progress.next}, next x${progress.factor}, multiplier x${formatBig(milestoneMultiplier(upgrade.count))}"
            }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(upgrade.name, color = Color.White, fontWeight = FontWeight.Bold)
            Text(if (upgrade.count == 0) "Not yet trained" else "+${displayRate(ownedRate)} Tokens/sec",
                color = Color.LightGray, fontSize = 12.sp)
            Text("Owned: ${upgrade.count}", color = NeonGreen, fontSize = 12.sp)
            Text("${upgrade.count}/${progress.next} · next x${progress.factor} · x${formatBig(milestoneMultiplier(upgrade.count))}", color = NeonGreen, fontSize = 12.sp)
            LinearProgressIndicator(progress = { (upgrade.count - progress.previous).toFloat() / (progress.next - progress.previous) },
                modifier = Modifier.fillMaxWidth().widthIn(max = 200.dp).testTag("milestone.${upgrade.id}"))
        }

        Text(
            text = label + displayRate(cost),
            color = if (canAfford) NeonGreen else Color.LightGray,
            fontWeight = FontWeight.Bold
        )
    }
}
