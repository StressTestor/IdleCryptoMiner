package com.example.idleminer

import android.app.Application
import android.content.Context
import android.os.SystemClock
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.math.BigDecimal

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

    private val dataStore = application.dataStore
    private var foreground = false
    private var awaySinceWall = 0L
    private var lastCreditedElapsed = 0L
    private var lastSaveElapsed = 0L
    private var boostEndElapsed = 0L
    private var winterCreditedElapsed = 0L

    init {
        viewModelScope.launch {
            val prefs = dataStore.data.catch { emit(emptyPreferences()) }.first()
            val loaded = loadSave(
                prefs[versionKey], prefs[hashKey], prefs[countsKey], prefs[lastSaveKey],
                prefs[boostKey], prefs[earnedKey], prefs[coinsKey], prefs[contractsKey], prefs[demoKey],
            )
            _lab.value = loaded.copy(career = prefs.readCareer(loaded, System.currentTimeMillis())).unlockPitchSlides()
            _winter.value = prefs.readWinter()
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
        boostEndElapsed = if (save.boostEndWallMs > wall) {
            elapsed + (save.boostEndWallMs - wall).coerceAtMost(BOOST_DURATION_MS)
        } else 0L
        val awaySec = if (awaySinceWall > 0L) (wall - awaySinceWall) / 1000L else 0L
        if (awaySec > 0L) {
            val boosted = boostedSecondsIn(awaySinceWall, wall, save.boostEndWallMs)
            val earned = offlineEarnings(save.production(), awaySec, boosted)
            _lab.value = save.credit(earned, wall)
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
        val credited = save.credit(accrue(save.production(), seconds, boosted), System.currentTimeMillis())
        val next = if (reinvest) credited.autoReinvest() else credited
        _lab.value = next
        if (next.counts != credited.counts) saveGame()
        lastCreditedElapsed = end
    }

    fun onManualMine() {
        if (_isLoading.value) return
        creditForeground()
        val save = _lab.value
        val next = save.credit(save.promptValue(SystemClock.elapsedRealtime() < boostEndElapsed), System.currentTimeMillis())
        _lab.value = next
        if (next.career != save.career) saveGame()
    }

    fun buyUpgrade(upgradeId: String, quantity: Int = 1) {
        creditForeground()
        val save = _lab.value
        val model = GameCatalog.withCounts(save.counts).firstOrNull { it.id == upgradeId } ?: return
        changeLab { it.buyModels(model, quantity) }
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

    fun prestige(mandate: Mandate) {
        creditForeground()
        val (next, report) = _lab.value.fund(mandate, System.currentTimeMillis()) ?: return
        boostEndElapsed = 0L
        lastCreditedElapsed = SystemClock.elapsedRealtime()
        changeLab { next }
        _recap.value = report
    }

    fun dismissRecap() { _recap.value = null }

    fun setOps(settings: OpsSettings) = changeLab { it.copy(career = it.career.copy(ops = settings)) }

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
        _mode.value = LabMode.MAIN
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
        val muted = _muted.value
        viewModelScope.launch {
            runCatching {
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
                }
            }
        }
    }
}
