package io.rbware.zamboni.data.remote

import kotlinx.serialization.Serializable

/** `GET /v1/club-stats/{team}/now` */
@Serializable
data class NhlClubStatsResponse(
    /** "20262027" */
    val season: String = "",
    val skaters: List<NhlClubSkaterDto> = emptyList(),
    val goalies: List<NhlClubGoalieDto> = emptyList(),
)

@Serializable
data class NhlClubSkaterDto(
    val playerId: Long,
    val firstName: NhlText,
    val lastName: NhlText,
    val positionCode: String? = null,
    val gamesPlayed: Int? = null,
    val goals: Int? = null,
    val assists: Int? = null,
    val points: Int? = null,
    val plusMinus: Int? = null,
    val penaltyMinutes: Int? = null,
    val powerPlayGoals: Int? = null,
    val shorthandedGoals: Int? = null,
    val gameWinningGoals: Int? = null,
    val shots: Int? = null,
    val shootingPctg: Double? = null,
    /** In seconds. */
    val avgTimeOnIcePerGame: Double? = null,
    val faceoffWinPctg: Double? = null,
)

@Serializable
data class NhlClubGoalieDto(
    val playerId: Long,
    val firstName: NhlText,
    val lastName: NhlText,
    val gamesPlayed: Int? = null,
    val wins: Int? = null,
    val losses: Int? = null,
    val overtimeLosses: Int? = null,
    val goalsAgainstAverage: Double? = null,
    val savePercentage: Double? = null,
    val shotsAgainst: Int? = null,
    val saves: Int? = null,
    val goalsAgainst: Int? = null,
    val shutouts: Int? = null,
)

/** `GET /v1/player/{id}/landing` */
@Serializable
data class NhlPlayerResponse(
    val firstName: NhlText,
    val lastName: NhlText,
    val fullTeamName: NhlText? = null,
    val sweaterNumber: Int? = null,
    /** "C", "L", "R", "D" or "G". */
    val position: String? = null,
    val headshot: String? = null,
    val heightInInches: Int? = null,
    val weightInPounds: Int? = null,
    /** `YYYY-MM-DD` */
    val birthDate: String? = null,
    val birthCity: NhlText? = null,
    val birthStateProvince: NhlText? = null,
    val birthCountry: String? = null,
    val shootsCatches: String? = null,
    val featuredStats: NhlFeaturedStatsDto? = null,
    val careerTotals: NhlCareerTotalsDto? = null,
    val last5Games: List<NhlPlayerGameDto> = emptyList(),
    /** Every season in any league, oldest first. */
    val seasonTotals: List<NhlPlayerSeasonDto> = emptyList(),
)

@Serializable
data class NhlFeaturedStatsDto(val season: Int? = null, val regularSeason: NhlFeaturedSeasonDto? = null)

@Serializable
data class NhlFeaturedSeasonDto(val subSeason: NhlPlayerTotalsDto? = null)

/** NHL games only. */
@Serializable
data class NhlCareerTotalsDto(val regularSeason: NhlPlayerTotalsDto? = null, val playoffs: NhlPlayerTotalsDto? = null)

@Serializable
data class NhlPlayerTotalsDto(
    val gamesPlayed: Int? = null,
    val goals: Int? = null,
    val assists: Int? = null,
    val points: Int? = null,
    val plusMinus: Int? = null,
    val pim: Int? = null,
    val powerPlayGoals: Int? = null,
    val shorthandedGoals: Int? = null,
    val gameWinningGoals: Int? = null,
    val shots: Int? = null,
    val shootingPctg: Double? = null,
    /** "21:57" */
    val avgToi: String? = null,
    val faceoffWinningPctg: Double? = null,
    val wins: Int? = null,
    val losses: Int? = null,
    val otLosses: Int? = null,
    val goalsAgainstAvg: Double? = null,
    val savePctg: Double? = null,
    val shutouts: Int? = null,
    val shotsAgainst: Int? = null,
    val goalsAgainst: Int? = null,
)

@Serializable
data class NhlPlayerSeasonDto(
    /** 20262027 */
    val season: Int,
    /** 2 is the regular season, 3 the playoffs. */
    val gameTypeId: Int = 0,
    val leagueAbbrev: String = "",
    val teamName: NhlText? = null,
    val gamesPlayed: Int? = null,
    val goals: Int? = null,
    val assists: Int? = null,
    val points: Int? = null,
    val plusMinus: Int? = null,
    val pim: Int? = null,
    val powerPlayGoals: Int? = null,
    val shorthandedGoals: Int? = null,
    val gameWinningGoals: Int? = null,
    val shots: Int? = null,
    val shootingPctg: Double? = null,
    val avgToi: String? = null,
    val faceoffWinningPctg: Double? = null,
    val wins: Int? = null,
    val losses: Int? = null,
    val otLosses: Int? = null,
    val goalsAgainstAvg: Double? = null,
    val savePctg: Double? = null,
    val shutouts: Int? = null,
    val shotsAgainst: Int? = null,
    val goalsAgainst: Int? = null,
)

@Serializable
data class NhlPlayerGameDto(
    val gameDate: String? = null,
    /** "H" or "R". */
    val homeRoadFlag: String? = null,
    val opponentAbbrev: String = "",
    val goals: Int? = null,
    val assists: Int? = null,
    val points: Int? = null,
    val plusMinus: Int? = null,
    val pim: Int? = null,
    val shots: Int? = null,
    val toi: String? = null,
    /** "W", "L" or "O" (overtime loss); goalies only. */
    val decision: String? = null,
    val shotsAgainst: Int? = null,
    val goalsAgainst: Int? = null,
    val savePctg: Double? = null,
)
