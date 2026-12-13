package com.example.idleminer

import java.math.BigDecimal

/** Bump when the persisted shape changes; [migrate] handles older saves. */
const val SAVE_VERSION: Int = 2

/**
 * The full persisted game state, in pure form. The ViewModel reads/writes
 * individual DataStore keys and funnels them through the parse/serialize
 * helpers here so every load path is crash-proof and unit-testable - a
 * partial, legacy, or corrupt save must never crash the app.
 */
data class SaveData(
    val version: Int = SAVE_VERSION,
    val hash: Big = BigDecimal.ZERO,
    val counts: Map<String, Int> = emptyMap(),
    val lastSaveWallMs: Long = 0L,
    val boostEndWallMs: Long = 0L,
    /** Hash earned since the last prestige - the basis for the next prestige reward. */
    val runEarned: Big = BigDecimal.ZERO,
    /** Owned prestige cores (permanent across prestiges). */
    val prestigeCoins: Long = 0L,
    val contracts: Set<ComputeContract> = emptySet(),
    val demo: DemoDay = DemoDay.BUY_MODEL,
    val career: Career = Career(),
)

/**
 * Parse the "id:count,id:count" upgrade-counts string defensively. Anything
 * malformed (missing colon, non-numeric count, negative count, blank id) is
 * dropped rather than throwing. Null/blank input yields an empty map.
 */
fun parseUpgradeCounts(raw: String?): Map<String, Int> {
    if (raw.isNullOrBlank()) return emptyMap()
    return raw.split(",").mapNotNull { token ->
        val parts = token.split(":")
        if (parts.size != 2) return@mapNotNull null
        val id = parts[0].trim()
        val count = parts[1].trim().toIntOrNull() ?: return@mapNotNull null
        if (id.isEmpty() || count < 0) null else id to count
    }.toMap()
}

/** Serialize upgrade counts back to the "id:count,id:count" string. */
fun serializeUpgradeCounts(counts: Map<String, Int>): String =
    counts.entries.joinToString(",") { "${it.key}:${it.value}" }

/** Parse a BigDecimal string defensively, falling back to [default] on garbage. */
fun parseBig(raw: String?, default: Big = BigDecimal.ZERO): Big {
    if (raw.isNullOrBlank()) return default
    return raw.toBigDecimalOrNull()?.takeIf {
        it.signum() >= 0 && it.scale() in -1_000_000..1_000_000
    } ?: default
}

/**
 * Build a [SaveData] from raw persisted values, crash-proof. Used on load.
 * [version] missing/garbage is treated as the current version (a fresh save).
 */
fun loadSave(
    version: Int?,
    hashRaw: String?,
    upgradesRaw: String?,
    lastSaveWallMs: Long?,
    boostEndWallMs: Long?,
    runEarnedRaw: String?,
    prestigeCoins: Long?,
    contractsRaw: String? = null,
    demoRaw: String? = null,
): SaveData {
    val raw = SaveData(
        version = version ?: SAVE_VERSION,
        hash = parseBig(hashRaw),
        counts = parseUpgradeCounts(upgradesRaw),
        lastSaveWallMs = (lastSaveWallMs ?: 0L).coerceAtLeast(0L),
        boostEndWallMs = (boostEndWallMs ?: 0L).coerceAtLeast(0L),
        runEarned = parseBig(runEarnedRaw),
        prestigeCoins = (prestigeCoins ?: 0L).coerceAtLeast(0L),
        contracts = decodeChoices<ComputeContract>(contractsRaw),
        demo = decodeChoice(demoRaw, DemoDay.BUY_MODEL),
    )
    return migrate(raw).advanceDemo()
}

fun migrate(save: SaveData): SaveData = when (save.version) {
    SAVE_VERSION -> save
    else -> save.copy(version = SAVE_VERSION)
}

internal inline fun <reified T : Enum<T>> decodeChoice(raw: String?, default: T): T =
    enumValues<T>().firstOrNull { it.name == raw } ?: default

internal inline fun <reified T : Enum<T>> decodeChoices(raw: String?): Set<T> {
    val names = raw.orEmpty().split(',').toSet()
    return enumValues<T>().filterTo(mutableSetOf()) { it.name in names }
}

internal fun Set<Enum<*>>.encodeChoices(): String = joinToString(",") { it.name }
