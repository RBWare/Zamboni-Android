package io.rbware.zamboni.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A skater (`GET /stats/players`) or goalie (`GET /stats/goalies`) in one season. Names are in capitals. */
@Serializable
data class GamesheetPlayerDto(
    val id: Long,
    val firstName: String = "",
    val lastName: String = "",
    val photoUrl: String? = null,
    /** `YYYY-MM-DD` */
    val birthdate: String? = null,
    val hometown: String? = null,
    /** `5'11` */
    val height: String? = null,
    val weight: String? = null,
    /** For the whole season, with every team. */
    val stats: GamesheetPlayerStatsDto = GamesheetPlayerStatsDto(),
    val teams: List<GamesheetPlayerTeamDto> = emptyList(),
)

@Serializable
data class GamesheetPlayerTeamDto(
    /** Season-specific, as in [GamesheetTeamDto]. */
    val id: Long,
    val title: String = "",
    val jersey: String? = null,
    /** "forward", "centre", "left_wing", "right_wing" or "defence"; may have empty entries. */
    val positions: List<String> = emptyList(),
    val stats: GamesheetPlayerStatsDto = GamesheetPlayerStatsDto(),
)

/** Skater and goalie stats; each kind only has its own. */
@Serializable
data class GamesheetPlayerStatsDto(
    @SerialName("gp") val gamesPlayed: Int? = null,
    @SerialName("g") val goals: Int? = null,
    @SerialName("a") val assists: Int? = null,
    @SerialName("pts") val points: Int? = null,
    @SerialName("pm") val plusMinus: Int? = null,
    @SerialName("pim") val penaltyMinutes: Int? = null,
    @SerialName("ppg") val powerPlayGoals: Int? = null,
    @SerialName("shg") val shorthandedGoals: Int? = null,
    @SerialName("gwg") val gameWinningGoals: Int? = null,
    val shots: Int? = null,
    val wins: Int? = null,
    val losses: Int? = null,
    /** Overtime losses, without shootouts. */
    @SerialName("otl") val overtimeLosses: Int? = null,
    @SerialName("sol") val shootoutLosses: Int? = null,
    @SerialName("gaa") val goalsAgainstAverage: Double? = null,
    @SerialName("svpct") val savePercentage: Double? = null,
    @SerialName("so") val shutouts: Int? = null,
    @SerialName("sa") val shotsAgainst: Int? = null,
    @SerialName("ga") val goalsAgainst: Int? = null,
)

/** One division's table (`GET /stats/standings`). */
@Serializable
data class GamesheetDivisionStandingsDto(val standings: List<GamesheetStandingDto> = emptyList())

@Serializable
data class GamesheetStandingDto(
    val team: GamesheetStandingTeamDto,
    val stats: GamesheetStandingStatsDto = GamesheetStandingStatsDto(),
)

@Serializable
data class GamesheetStandingTeamDto(val id: Long, val title: String = "")

@Serializable
data class GamesheetStandingStatsDto(
    @SerialName("GP") val gamesPlayed: Int? = null,
    @SerialName("PTS") val points: Int? = null,
    /** Share of the possible points, e.g. "0.8036". */
    @SerialName("PPCT") val pointPercentage: String? = null,
    @SerialName("GF") val goalsFor: Int? = null,
    @SerialName("GA") val goalsAgainst: Int? = null,
    @SerialName("DIFF") val goalDifferential: Int? = null,
    @SerialName("PPP") val powerPlayPercentage: String? = null,
    @SerialName("PKP") val penaltyKillPercentage: String? = null,
    @SerialName("PIM") val penaltyMinutes: Int? = null,
    /** "21-4-2-1" */
    @SerialName("GTYPEREC") val record: String? = null,
    @SerialName("HREC") val homeRecord: String? = null,
    @SerialName("VREC") val visitorRecord: String? = null,
    @SerialName("P10") val lastTenRecord: String? = null,
)
