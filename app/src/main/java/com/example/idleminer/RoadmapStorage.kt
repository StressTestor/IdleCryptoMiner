package com.example.idleminer

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

private val mandateKey = stringPreferencesKey("investor_mandate")
private val opsEnabledKey = booleanPreferencesKey("ops_enabled")
private val opsReserveKey = stringPreferencesKey("ops_reserve")
private val deckKey = stringPreferencesKey("pitch_deck")
private val roundsKey = intPreferencesKey("funding_rounds")
private val runStartKey = longPreferencesKey("run_started_at")
private val firstMillionKey = longPreferencesKey("first_million_seconds")
private val lastMillionKey = longPreferencesKey("last_million_seconds")
private val bestMillionKey = longPreferencesKey("best_million_seconds")
private val winterBalanceKey = stringPreferencesKey("winter_balance")
private val winterCountsKey = stringPreferencesKey("winter_models")
private val researchKey = stringPreferencesKey("research_branch")
private val charterKey = booleanPreferencesKey("public_charter")
private val benchmarkBestKey = stringPreferencesKey("benchmark_best")

internal fun Preferences.readCareer(save: SaveData, now: Long): Career = Career(
    mandate = decodeChoice(this[mandateKey], Mandate.STANDARD),
    ops = OpsSettings(this[opsEnabledKey] ?: false, parseBig(this[opsReserveKey])),
    slides = decodeChoices(this[deckKey]),
    rounds = (this[roundsKey] ?: 0).coerceAtLeast(0),
    runStartedAt = this[runStartKey]?.coerceAtLeast(0L)
        ?: if (save.runEarned.signum() == 0 && save.counts.values.none { it > 0 }) now else 0L,
    firstMillionSeconds = this[firstMillionKey]?.takeIf { it >= 0L },
    lastMillionSeconds = this[lastMillionKey]?.takeIf { it >= 0L },
    bestMillionSeconds = this[bestMillionKey]?.takeIf { it >= 0L },
    research = ResearchBranch.entries.firstOrNull { it.name == this[researchKey] },
    chartered = this[charterKey] ?: false,
)

internal fun MutablePreferences.writeCareer(career: Career) {
    this[mandateKey] = career.mandate.name
    this[opsEnabledKey] = career.ops.enabled
    this[opsReserveKey] = career.ops.reserve.toString()
    this[deckKey] = career.slides.encodeChoices()
    this[roundsKey] = career.rounds
    this[runStartKey] = career.runStartedAt
    setOrRemove(firstMillionKey, career.firstMillionSeconds)
    setOrRemove(lastMillionKey, career.lastMillionSeconds)
    setOrRemove(bestMillionKey, career.bestMillionSeconds)
    setOrRemove(researchKey, career.research?.name)
    this[charterKey] = career.chartered
}

internal fun Preferences.readWinter(): WinterLab? = this[winterBalanceKey]?.let {
    WinterLab(parseBig(it, big(25)), parseUpgradeCounts(this[winterCountsKey]))
}

internal fun MutablePreferences.writeWinter(winter: WinterLab?) {
    setOrRemove(winterBalanceKey, winter?.balance?.toString())
    setOrRemove(winterCountsKey, winter?.let { serializeUpgradeCounts(it.counts) })
}

internal fun Preferences.readBenchmarkBest(): Big? = this[benchmarkBestKey]?.let { parseBig(it) }

internal fun MutablePreferences.writeBenchmarkBest(score: Big?) {
    setOrRemove(benchmarkBestKey, score?.toString())
}

private fun <T> MutablePreferences.setOrRemove(key: Preferences.Key<T>, value: T?) {
    if (value == null) remove(key) else this[key] = value
}
