package io.rbware.zamboni.data.stats

import io.rbware.zamboni.data.model.StatLine
import io.rbware.zamboni.data.model.StatType

/** Builds a [StatLine] from whatever the source has; nulls are left out. */
internal fun statLine(vararg stats: Pair<StatType, Number?>): StatLine = buildMap {
    for ((type, value) in stats) if (value != null) put(type, value.toDouble())
    derive(StatType.SHOOTING_PERCENTAGE, StatType.GOALS, StatType.SHOTS)
}

/** Sets [target] to [part] / [whole], unless the source gave it or there is nothing to divide by. */
private fun MutableMap<StatType, Double>.derive(target: StatType, part: StatType, whole: StatType) {
    val p = this[part] ?: return
    val w = this[whole] ?: return
    if (w > 0) getOrPut(target) { p / w }
}

/** Stats that add up over seasons and teams. The others are worked out again from these. */
private val ADDITIVE = setOf(
    StatType.GAMES_PLAYED, StatType.GOALS, StatType.ASSISTS, StatType.POINTS, StatType.PLUS_MINUS,
    StatType.PENALTY_MINUTES, StatType.POWER_PLAY_GOALS, StatType.SHORTHANDED_GOALS,
    StatType.GAME_WINNING_GOALS, StatType.SHOTS, StatType.WINS, StatType.LOSSES,
    StatType.OVERTIME_LOSSES, StatType.SHUTOUTS, StatType.SHOTS_AGAINST, StatType.SAVES,
    StatType.SECONDS_PLAYED, StatType.GOALS_AGAINST,
)

/** One line for a season split between teams. Only has stats that every line has. */
internal fun List<StatLine>.combined(): StatLine {
    if (size <= 1) return firstOrNull().orEmpty()
    val lines = this
    return buildMap {
        for (type in ADDITIVE) {
            if (lines.all { type in it }) put(type, lines.sumOf { it.getValue(type) })
        }
        derive(StatType.SHOOTING_PERCENTAGE, StatType.GOALS, StatType.SHOTS)
        derive(StatType.SAVE_PERCENTAGE, StatType.SAVES, StatType.SHOTS_AGAINST)
        val against = this[StatType.GOALS_AGAINST]
        val seconds = this[StatType.SECONDS_PLAYED]
        if (against != null && seconds != null && seconds > 0) {
            put(StatType.GOALS_AGAINST_AVERAGE, against * 3600 / seconds)
        }
    }
}

/** "605:41" or "417" (minutes) -> seconds. */
internal fun minutesToSeconds(time: String?): Int? {
    val parts = time?.trim()?.split(':') ?: return null
    val minutes = parts[0].toIntOrNull() ?: return null
    return minutes * 60 + (parts.getOrNull(1)?.toIntOrNull() ?: 0)
}

/** "23.7%" -> 0.237 */
internal fun percentToFraction(percent: String?): Double? = percent?.trim()?.removeSuffix("%")?.toDoubleOrNull()?.div(100)

private val SEASON_YEARS = Regex("""(\d{4})\s*[-/]\s*(?:\d{2})?(\d{2})\b""")

/** "2026-27 Regular Season" and "FPHL 2026-2027" -> "2026-27". Other names stay as they are. */
internal fun shortSeason(name: String): String =
    SEASON_YEARS.find(name)?.let { "${it.groupValues[1]}-${it.groupValues[2]}" } ?: name.trim()
