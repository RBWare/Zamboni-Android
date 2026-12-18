package io.rbware.zamboni.data.model

import java.time.LocalDate

/** How a [StatType]'s value is written. Percentages are kept as 0-1 fractions. */
enum class StatFormat {
    COUNT,
    /** With a plus sign when positive: "+12". */
    SIGNED,
    /** "23.7%" */
    PERCENT,
    /** Three decimals without the leading zero, as hockey writes it: ".920". */
    FRACTION,
    /** "2.13" */
    AVERAGE,
    /** Seconds, as "21:57". */
    TIME,
}

/**
 * A season statistic of a player or team.
 *
 * @param lowerIsBetter sorts ascending first.
 */
enum class StatType(val format: StatFormat = StatFormat.COUNT, val lowerIsBetter: Boolean = false) {
    GAMES_PLAYED,

    // Skaters
    GOALS,
    ASSISTS,
    POINTS,
    PLUS_MINUS(StatFormat.SIGNED),
    PENALTY_MINUTES,
    POWER_PLAY_GOALS,
    SHORTHANDED_GOALS,
    GAME_WINNING_GOALS,
    SHOTS,
    SHOOTING_PERCENTAGE(StatFormat.PERCENT),
    TIME_ON_ICE(StatFormat.TIME),
    FACEOFF_PERCENTAGE(StatFormat.PERCENT),

    // Goalies and teams
    WINS,
    LOSSES,
    /** Includes shootout losses. */
    OVERTIME_LOSSES,

    // Goalies
    GOALS_AGAINST_AVERAGE(StatFormat.AVERAGE, lowerIsBetter = true),
    SAVE_PERCENTAGE(StatFormat.FRACTION),
    SHUTOUTS,
    SHOTS_AGAINST,
    SAVES,
    /** Total time played, in seconds. Used to combine seasons; not shown. */
    SECONDS_PLAYED(StatFormat.TIME),

    // Teams
    POINT_PERCENTAGE(StatFormat.FRACTION),
    GOALS_FOR,
    GOALS_AGAINST(lowerIsBetter = true),
    GOAL_DIFFERENTIAL(StatFormat.SIGNED),
    POWER_PLAY_PERCENTAGE(StatFormat.PERCENT),
    PENALTY_KILL_PERCENTAGE(StatFormat.PERCENT),
}

/** Values by type. A stat the source doesn't have is left out rather than shown as 0. */
typealias StatLine = Map<StatType, Double>

/**
 * Points to a player in their league's data.
 *
 * @param id the source's player ID; null when only the name is known (live NAHL goals).
 */
data class PlayerRef(val id: Long?, val name: String)

/** A team's season: where it stands and what its players have done. */
data class TeamStats(
    /** e.g. "2026-27", if the source says. */
    val season: String?,
    /** e.g. "21-4-3". */
    val record: String?,
    val stats: StatLine,
    val homeRecord: String? = null,
    val roadRecord: String? = null,
    val lastTenRecord: String? = null,
    /** Best first (by points). Empty if the source has no player stats. */
    val skaters: List<PlayerLine> = emptyList(),
    /** Most games first. */
    val goalies: List<PlayerLine> = emptyList(),
)

/** One player in a team's list. */
data class PlayerLine(
    val player: PlayerRef,
    val number: String?,
    /** As the source writes it: "C", "LW", "F"... */
    val position: String?,
    val stats: StatLine,
)

data class PlayerStats(
    val name: String,
    val number: String?,
    val position: String?,
    val headshotUrl: String?,
    val teamName: String?,
    val isGoalie: Boolean,
    val bio: PlayerBio,
    /** The season [current] is for, e.g. "2026-27". */
    val season: String?,
    /** Regular season totals, with every team played for. Empty if there are none yet. */
    val current: StatLine,
    /** Newest first. */
    val recentGames: List<GameLine> = emptyList(),
    val regularSeasons: SeasonHistory = SeasonHistory(),
    val playoffs: SeasonHistory = SeasonHistory(),
)

data class PlayerBio(
    val birthDate: LocalDate? = null,
    val birthplace: String? = null,
    val height: String? = null,
    val weight: String? = null,
    /** "L" or "R": the hand a skater shoots or a goalie catches with. */
    val hand: String? = null,
)

/** Past and current seasons, newest first, and their [total] if the source has one. */
data class SeasonHistory(val seasons: List<SeasonLine> = emptyList(), val total: StatLine = emptyMap())

data class SeasonLine(val season: String, val team: String?, val stats: StatLine)

/** @param decision a goalie's "W", "L" or "OTL". */
data class GameLine(val date: LocalDate?, val matchup: String, val stats: StatLine, val decision: String? = null)
