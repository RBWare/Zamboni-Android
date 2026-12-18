package io.rbware.zamboni.data.stats

import io.rbware.zamboni.data.model.PlayerBio
import io.rbware.zamboni.data.model.PlayerLine
import io.rbware.zamboni.data.model.PlayerRef
import io.rbware.zamboni.data.model.PlayerStats
import io.rbware.zamboni.data.model.SeasonHistory
import io.rbware.zamboni.data.model.SeasonLine
import io.rbware.zamboni.data.model.StatLine
import io.rbware.zamboni.data.model.StatType
import io.rbware.zamboni.data.model.TeamStats
import io.rbware.zamboni.data.remote.GamesheetDivisionStandingsDto
import io.rbware.zamboni.data.remote.GamesheetPlayerDto
import io.rbware.zamboni.data.remote.GamesheetPlayerStatsDto
import io.rbware.zamboni.data.remote.GamesheetPlayerTeamDto
import io.rbware.zamboni.data.scores.titleCase
import io.rbware.zamboni.data.scores.withImageVariant

/** NAHL team and player stats from Gamesheet, which covers one season at a time. */
internal fun gamesheetTeamStats(
    teamId: Long,
    season: String,
    standings: List<GamesheetDivisionStandingsDto>,
    skaters: List<GamesheetPlayerDto>,
    goalies: List<GamesheetPlayerDto>,
): TeamStats {
    val standing = standings.flatMap { it.standings }.firstOrNull { it.team.id == teamId }?.stats
    fun lines(players: List<GamesheetPlayerDto>, goalie: Boolean) = players.mapNotNull { player ->
        // Only what the player did for this team.
        val team = player.teams.firstOrNull { it.id == teamId } ?: return@mapNotNull null
        if ((team.stats.gamesPlayed ?: 0) == 0) return@mapNotNull null
        PlayerLine(
            player = PlayerRef(player.id, player.fullName()),
            number = team.jersey?.takeIf { it.isNotBlank() },
            position = if (goalie) "G" else team.position(),
            stats = team.stats.toStatLine(goalie),
        )
    }
    return TeamStats(
        season = shortSeason(season),
        record = standing?.record,
        stats = statLine(
            StatType.GAMES_PLAYED to standing?.gamesPlayed,
            StatType.POINTS to standing?.points,
            StatType.POINT_PERCENTAGE to standing?.pointPercentage?.toDoubleOrNull(),
            StatType.GOALS_FOR to standing?.goalsFor,
            StatType.GOALS_AGAINST to standing?.goalsAgainst,
            StatType.GOAL_DIFFERENTIAL to standing?.goalDifferential,
            StatType.POWER_PLAY_PERCENTAGE to standing?.powerPlayPercentage?.toDoubleOrNull(),
            StatType.PENALTY_KILL_PERCENTAGE to standing?.penaltyKillPercentage?.toDoubleOrNull(),
            StatType.PENALTY_MINUTES to standing?.penaltyMinutes,
        ),
        homeRecord = standing?.homeRecord,
        roadRecord = standing?.visitorRecord,
        lastTenRecord = standing?.lastTenRecord,
        skaters = lines(skaters, goalie = false).bySkaterRank(),
        goalies = lines(goalies, goalie = true).byGamesPlayed(),
    )
}

internal fun GamesheetPlayerDto.fullName(): String = "${titleCase(firstName)} ${titleCase(lastName)}".trim()

/** The most specific one listed. */
private fun GamesheetPlayerTeamDto.position(): String? = when {
    "centre" in positions -> "C"
    "left_wing" in positions -> "LW"
    "right_wing" in positions -> "RW"
    "defence" in positions -> "D"
    "forward" in positions -> "F"
    else -> null
}

/** @param teamId the team to show the player with, if they have played for several. */
internal fun GamesheetPlayerDto.toPlayerStats(season: String, goalie: Boolean, teamId: Long?): PlayerStats {
    val team = teams.firstOrNull { it.id == teamId } ?: teams.firstOrNull()
    val label = shortSeason(season)
    return PlayerStats(
        name = fullName(),
        number = team?.jersey?.takeIf { it.isNotBlank() },
        position = if (goalie) "G" else team?.position(),
        headshotUrl = photoUrl?.takeIf { it.startsWith("https://") }?.let(::withImageVariant),
        teamName = team?.title,
        isGoalie = goalie,
        bio = PlayerBio(
            birthDate = birthdate.toDateOrNull(),
            birthplace = hometown?.trim()?.takeIf { it.isNotEmpty() },
            height = height?.trim()?.takeIf { it.isNotEmpty() && it != "0" }?.let { if (it.endsWith('"')) it else "$it\"" },
            weight = weight?.takeIf { (it.toIntOrNull() ?: 0) > 0 }?.let { "$it lb" },
        ),
        season = label,
        current = stats.toStatLine(goalie),
        // Worth a table only when it splits the season between teams.
        regularSeasons = SeasonHistory(
            teams.takeIf { it.size > 1 }.orEmpty()
                .filter { (it.stats.gamesPlayed ?: 0) > 0 }
                .map { SeasonLine(label, it.title, it.stats.toStatLine(goalie)) },
        ),
    )
}

private fun GamesheetPlayerStatsDto.toStatLine(goalie: Boolean): StatLine = if (goalie) {
    statLine(
        StatType.GAMES_PLAYED to gamesPlayed,
        StatType.WINS to wins,
        StatType.LOSSES to losses,
        StatType.OVERTIME_LOSSES to listOfNotNull(overtimeLosses, shootoutLosses).takeIf { it.isNotEmpty() }?.sum(),
        StatType.GOALS_AGAINST_AVERAGE to goalsAgainstAverage,
        StatType.SAVE_PERCENTAGE to savePercentage,
        StatType.SHUTOUTS to shutouts,
        StatType.SHOTS_AGAINST to shotsAgainst,
        StatType.SAVES to if (shotsAgainst != null && goalsAgainst != null) shotsAgainst - goalsAgainst else null,
        StatType.GOALS_AGAINST to goalsAgainst,
    )
} else {
    statLine(
        StatType.GAMES_PLAYED to gamesPlayed,
        StatType.GOALS to goals,
        StatType.ASSISTS to assists,
        StatType.POINTS to points,
        StatType.PLUS_MINUS to plusMinus,
        StatType.PENALTY_MINUTES to penaltyMinutes,
        StatType.POWER_PLAY_GOALS to powerPlayGoals,
        StatType.SHORTHANDED_GOALS to shorthandedGoals,
        StatType.GAME_WINNING_GOALS to gameWinningGoals,
        StatType.SHOTS to shots,
    )
}
