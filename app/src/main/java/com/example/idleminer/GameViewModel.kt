package com.example.idleminer

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.IOException

val Context.dataStore by preferencesDataStore(name = "game_settings")

const val BOOST_DURATION_MS = 300_000L
const val BOOST_COOLDOWN_MS = 300_000L
private const val SAVE_INTERVAL_MS = 20_000L
private const val WELCOME_MIN_SECONDS = 60L

private val versionKey = intPreferencesKey("save_version")
private val hashKey = stringPreferencesKey("hash")
private val countsKey = stringPreferencesKey("upgrades")
private val lastSaveKey = longPreferencesKey("last_save")
private val boostKey = longPreferencesKey("boost_end")
private val earnedKey = stringPreferencesKey("run_earned")
private val coinsKey = longPreferencesKey("prestige_coins")
private val mutedKey = booleanPreferencesKey("muted")
private val contractsKey = stringPreferencesKey("compute_contracts")
private val demoKey = stringPreferencesKey("demo_day")
private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

class GameViewModel(application: Application) : AndroidViewModel(application) {
    private val _lab = MutableStateFlow(SaveData())
    val lab = _lab.asStateFlow()
    private val _welcome = MutableStateFlow<WelcomeBack?>(null)
    val welcome = _welcome.asStateFlow()
    private val _muted = MutableStateFlow(false)
    val muted = _muted.asStateFlow()
    private val _isLoading = MutableStateFlow(true)
    val isLoading = _isLoading.asStateFlow()
    private val _recap = MutableStateFlow<FundingRecap?>(null)
    val recap = _recap.asStateFlow()
    private val _winter = MutableStateFlow<WinterLab?>(null)
    val winter = _winter.asStateFlow()
    private val _mode = MutableStateFlow(LabMode.MAIN)
    val mode = _mode.asStateFlow()
    private val _benchmark = MutableStateFlow(Benchmark())
    val benchmark = _benchmark.asStateFlow()
    private val _benchmarkBest = MutableStateFlow<Big?>(null)
    val benchmarkBest = _benchmarkBest.asStateFlow()
    private val _sandbox = MutableStateFlow<SaveData?>(null)
    val sandbox = _sandbox.asStateFlow()

    private val dataStore = application.dataStore
    private var foreground = false
    private var awaySinceWall = 0L
    private var lastCreditedElapsed = 0L
    private var lastSaveElapsed = 0L
    private var boostEndElapsed = 0L
    private var winterCreditedElapsed = 0L
    private var sandboxCreditedElapsed = 0L
    private var sandboxBoostEndElapsed = 0L

    init {
        viewModelScope.launch {
            val prefs = dataStore.data.catch {
                if (it is IOException) emit(emptyPreferences()) else throw it
            }.first()
            val loaded = loadSave(
                prefs[versionKey], prefs[hashKey], prefs[countsKey], prefs[lastSaveKey],
                prefs[boostKey], prefs[earnedKey], prefs[coinsKey], prefs[contractsKey], prefs[demoKey],
            )
            _lab.value = loaded.copy(career = prefs.readCareer(loaded, System.currentTimeMillis())).unlockPitchSlides()
            _winter.value = prefs.readWinter()
            _benchmarkBest.value = prefs.readBenchmarkBest()
            _muted.value = prefs[mutedKey] ?: false
            awaySinceWall = _lab.value.lastSaveWallMs
            _isLoading.value = false
            if (foreground) resumeClock()
            while (true) {
                delay(1000)
                if (!foreground) continue
                val now = SystemClock.elapsedRealtime()
                creditForeground(now, reinvest = true)
                creditWinter(now)
                creditSandbox(now)
                if (now - lastSaveElapsed >= SAVE_INTERVAL_MS) saveGame()
            }
        }
    }

    fun onStart() {
        if (foreground) return
        foreground = true
        if (!_isLoading.value) resumeClock()
    }

    fun onStop() {
        if (!foreground) return
        if (!_isLoading.value) {
            creditForeground()
            creditWinter()
            creditSandbox()
            awaySinceWall = System.currentTimeMillis()
            saveGame(awaySinceWall)
        }
        foreground = false
    }

    private fun resumeClock() {
        val wall = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        val save = _lab.value
        lastCreditedElapsed = elapsed
        winterCreditedElapsed = elapsed
        sandboxCreditedElapsed = elapsed
        boostEndElapsed = if (save.boostEndWallMs > wall) {
            elapsed + (save.boostEndWallMs - wall).coerceAtMost(BOOST_DURATION_MS)
        } else 0L
        val awaySec = if (awaySinceWall > 0L) (wall - awaySinceWall) / 1000L else 0L
        if (awaySec > 0L) {
            val boosted = boostedSecondsIn(awaySinceWall, wall, save.boostEndWallMs)
            val earned = offlineEarnings(save.production(), awaySec, boosted)
            val cappedSeconds = awaySec.coerceAtMost(OFFLINE_CAP_SECONDS)
            _lab.value = save.creditWindow(save.production(), awaySinceWall, cappedSeconds, boosted)
            if (awaySec >= WELCOME_MIN_SECONDS && earned.signum() > 0) {
                _welcome.value = WelcomeBack(earned, save.nextModelTarget())
            }
        }
        awaySinceWall = 0L
        saveGame(wall)
    }

    private fun creditForeground(now: Long = SystemClock.elapsedRealtime(), reinvest: Boolean = false) {
        if (!foreground || _isLoading.value) return
        val seconds = (now - lastCreditedElapsed) / 1000L
        if (seconds <= 0L) return
        val end = lastCreditedElapsed + seconds * 1000L
        val boosted = boostedSecondsIn(lastCreditedElapsed, end, boostEndElapsed)
        val save = _lab.value
        val credited = save.creditWindow(save.production(), System.currentTimeMillis() - seconds * 1000L, seconds, boosted)
        val next = if (reinvest) credited.autoReinvest() else credited
        _lab.value = next
        if (next.counts != credited.counts) saveGame()
        lastCreditedElapsed = end
    }

    fun onManualMine(): Big {
        if (_isLoading.value) return big(0)
        creditForeground()
        val save = _lab.value
        val next = save.credit(save.promptValue(SystemClock.elapsedRealtime() < boostEndElapsed), System.currentTimeMillis())
        _lab.value = next
        if (next.career != save.career) saveGame()
        return next.hash.subtract(save.hash)
    }

    internal data class Purchase(val count: Int, val rateGained: Big)

    internal fun buyUpgrade(upgradeId: String, quantity: Int = 1): Purchase? {
        if (_isLoading.value) return null
        creditForeground()
        val save = _lab.value
        val model = save.pricedModels().firstOrNull { it.id == upgradeId } ?: return null
        val next = save.buyModels(model, quantity)
        if (next == save) return null
        val boost = if (SystemClock.elapsedRealtime() < boostEndElapsed) big(BOOST_MULTIPLIER) else big(1)
        changeLab { next }
        return Purchase(next.counts.getValue(upgradeId), next.production().subtract(save.production()).multiply(boost, MC))
    }

    fun buyContract(contract: ComputeContract) {
        creditForeground()
        changeLab { it.buyContract(contract) }
    }

    fun skipDemo() = changeLab { it.copy(demo = DemoDay.SKIPPED) }

    fun reviewFunding() = changeLab {
        if (it.demo == DemoDay.FUNDING && prestigeCoinsFor(it.runEarned) > 0) it.copy(demo = DemoDay.COMPLETE)
        else it
    }

    fun activateBoost() {
        creditForeground()
        val wall = System.currentTimeMillis()
        val save = _lab.value
        if (save.boostEndWallMs != 0L && wall - save.boostEndWallMs < BOOST_COOLDOWN_MS) return
        boostEndElapsed = SystemClock.elapsedRealtime() + BOOST_DURATION_MS
        changeLab { it.copy(boostEndWallMs = wall + BOOST_DURATION_MS) }
    }

    fun prestige(mandate: Mandate, research: ResearchBranch?) {
        creditForeground()
        val (next, report) = _lab.value.fund(mandate, System.currentTimeMillis(), research) ?: return
        boostEndElapsed = 0L
        lastCreditedElapsed = SystemClock.elapsedRealtime()
        changeLab { next }
        _recap.value = report
    }

    fun dismissRecap() { _recap.value = null }

    fun setOps(settings: OpsSettings) = changeLab { it.copy(career = it.career.copy(ops = settings)) }

    fun chooseResearch(branch: ResearchBranch) {
        creditForeground()
        changeLab {
            if (!it.researchUnlocked || it.career.research != null) it
            else it.copy(career = it.career.copy(research = branch))
        }
    }

    fun ipo() {
        creditForeground()
        val now = System.currentTimeMillis()
        val listed = _lab.value.goPublic(now) ?: return
        boostEndElapsed = 0L
        lastCreditedElapsed = SystemClock.elapsedRealtime()
        changeLab { listed }
    }

    fun openWinter() {
        if (_winter.value == null) _winter.value = WinterLab()
        winterCreditedElapsed = SystemClock.elapsedRealtime()
        _mode.value = LabMode.WINTER
        saveGame()
    }

    private fun creditWinter(now: Long = SystemClock.elapsedRealtime()) {
        if (!foreground || _mode.value != LabMode.WINTER) return
        val seconds = (now - winterCreditedElapsed) / 1000L
        if (seconds <= 0L) return
        _winter.value = _winter.value?.tick(seconds)
        winterCreditedElapsed += seconds * 1000L
    }

    fun promptWinter() {
        if (_mode.value != LabMode.WINTER) return
        creditWinter()
        _winter.value = _winter.value?.prompt()
    }

    fun buyWinter(id: String) {
        if (_mode.value != LabMode.WINTER) return
        creditWinter()
        val before = _winter.value
        val after = before?.buy(id)
        if (after == before) return
        _winter.value = after
        saveGame()
    }

    fun closeSideLab() {
        if (_mode.value == LabMode.WINTER) {
            creditWinter()
            saveGame()
        }
        if (_mode.value == LabMode.SANDBOX) _sandbox.value = null
        _mode.value = LabMode.MAIN
    }

    fun openBenchmark() {
        _benchmark.value = Benchmark()
        _mode.value = LabMode.BENCHMARK
    }

    fun promptBenchmark() = changeBenchmark { it.prompt() }

    fun buyBenchmark(id: String) = changeBenchmark { it.buy(id) }

    private inline fun changeBenchmark(action: (Benchmark) -> Benchmark) {
        if (_mode.value != LabMode.BENCHMARK) return
        val before = _benchmark.value
        val after = action(before)
        _benchmark.value = after
        if (!before.finished && after.finished) {
            val best = _benchmarkBest.value
            if (best == null || after.score > best) {
                _benchmarkBest.value = after.score
                saveGame()
            }
        }
    }

    fun openSandbox() {
        if (!_lab.value.researchUnlocked) return
        creditForeground()
        val now = SystemClock.elapsedRealtime()
        sandboxCreditedElapsed = now
        sandboxBoostEndElapsed = boostEndElapsed
        _sandbox.value = _lab.value.sandboxCopy()
        _mode.value = LabMode.SANDBOX
    }

    private fun creditSandbox(now: Long = SystemClock.elapsedRealtime()) {
        if (!foreground || _mode.value != LabMode.SANDBOX) return
        val save = _sandbox.value ?: return
        val seconds = (now - sandboxCreditedElapsed) / 1000L
        if (seconds <= 0L) return
        val end = sandboxCreditedElapsed + seconds * 1000L
        val boosted = boostedSecondsIn(sandboxCreditedElapsed, end, sandboxBoostEndElapsed)
        _sandbox.value = save.credit(accrue(save.production(), seconds, boosted), System.currentTimeMillis())
        sandboxCreditedElapsed = end
    }

    fun sandboxPrompt() = changeSandbox {
        it.credit(it.promptValue(SystemClock.elapsedRealtime() < sandboxBoostEndElapsed), System.currentTimeMillis())
    }

    fun sandboxBuyModel(id: String) = changeSandbox { save ->
        val model = save.pricedModels().firstOrNull { it.id == id } ?: return@changeSandbox save
        save.buyModels(model, 1)
    }

    fun sandboxBuyContract(contract: ComputeContract) = changeSandbox { it.buyContract(contract) }

    fun sandboxMandate(mandate: Mandate) = changeSandbox { it.copy(career = it.career.copy(mandate = mandate)) }

    fun sandboxResearch(research: ResearchBranch?) = changeSandbox { it.copy(career = it.career.copy(research = research)) }

    private inline fun changeSandbox(action: (SaveData) -> SaveData) {
        if (_mode.value != LabMode.SANDBOX) return
        creditSandbox()
        _sandbox.value = _sandbox.value?.let(action)
    }

    fun dismissWelcome() {
        _welcome.value = null
    }

    fun setMuted(value: Boolean) {
        _muted.value = value
        saveGame()
    }

    fun resetProgress() {
        if (_isLoading.value) return
        _lab.value = SaveData(career = Career(runStartedAt = System.currentTimeMillis()))
        _winter.value = null
        _benchmarkBest.value = null
        _benchmark.value = Benchmark()
        _sandbox.value = null
        _mode.value = LabMode.MAIN
        _recap.value = null
        _welcome.value = null
        boostEndElapsed = 0L
        lastCreditedElapsed = SystemClock.elapsedRealtime()
        saveGame(clear = true)
    }

    private inline fun changeLab(change: (SaveData) -> SaveData) {
        if (_isLoading.value) return
        val next = change(_lab.value)
        if (next == _lab.value) return
        _lab.value = next
        saveGame()
    }

    private fun saveGame(wall: Long = System.currentTimeMillis(), clear: Boolean = false) {
        if (_isLoading.value) return
        lastSaveElapsed = SystemClock.elapsedRealtime()
        val save = _lab.value
        val winter = _winter.value
        val benchmarkBest = _benchmarkBest.value
        val muted = _muted.value
        saveScope.launch {
            try {
                dataStore.edit { prefs ->
                    if (clear) prefs.clear()
                    prefs[versionKey] = SAVE_VERSION
                    prefs[hashKey] = save.hash.toString()
                    prefs[countsKey] = serializeUpgradeCounts(save.counts)
                    prefs[lastSaveKey] = wall
                    prefs[boostKey] = save.boostEndWallMs
                    prefs[earnedKey] = save.runEarned.toString()
                    prefs[coinsKey] = save.prestigeCoins
                    prefs[mutedKey] = muted
                    prefs[contractsKey] = save.contracts.encodeChoices()
                    prefs[demoKey] = save.demo.name
                    prefs.writeCareer(save.career)
                    prefs.writeWinter(winter)
                    prefs.writeBenchmarkBest(benchmarkBest)
                }
            } catch (failure: IOException) {
                Log.w("GameSave", "Could not save lab progress", failure)
            }
        }
    }
}
