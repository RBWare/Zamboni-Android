package io.rbware.zamboni.data.stats

import io.rbware.zamboni.data.model.GameLine
import io.rbware.zamboni.data.model.PlayerBio
import io.rbware.zamboni.data.model.PlayerLine
import io.rbware.zamboni.data.model.PlayerRef
import io.rbware.zamboni.data.model.PlayerStats
import io.rbware.zamboni.data.model.SeasonHistory
import io.rbware.zamboni.data.model.SeasonLine
import io.rbware.zamboni.data.model.StatLine
import io.rbware.zamboni.data.model.StatType
import io.rbware.zamboni.data.model.Team
import io.rbware.zamboni.data.model.TeamStats
import io.rbware.zamboni.data.remote.NhlApi
import io.rbware.zamboni.data.remote.NhlClubStatsResponse
import io.rbware.zamboni.data.remote.NhlPlayerResponse
import io.rbware.zamboni.data.remote.NhlPlayerSeasonDto
import io.rbware.zamboni.data.remote.NhlPlayerTotalsDto
import io.rbware.zamboni.data.remote.NhlStandingsResponse
import io.rbware.zamboni.data.scores.nhlTeamId
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import retrofit2.HttpException
import java.time.LocalDate

/** Season stats from the public NHL web API. It has no power play or penalty kill rates. */
class NhlStatsRepository(private val api: NhlApi) : StatsRepository {

    override suspend fun getTeamStats(team: Team): TeamStats = coroutineScope {
        val standings = async { api.getStandings("now") }
        val club = async { api.getClubStats(team.abbreviation) }
        nhlTeamStats(team.id, standings.await(), club.await())
    }

    override suspend fun getPlayerStats(team: Team, player: PlayerRef): PlayerStats {
        val id = player.id ?: throw StatsNotAvailableException(player.name)
        return try {
            api.getPlayer(id).toPlayerStats()
        } catch (e: HttpException) {
            throw if (e.code() == 404) StatsNotAvailableException(player.name) else e
        }
    }
}

internal fun nhlTeamStats(teamId: String, standings: NhlStandingsResponse, club: NhlClubStatsResponse): TeamStats {
    val standing = standings.standings.firstOrNull { nhlTeamId(it.teamAbbrev.default) == teamId }
    fun record(wins: Int?, losses: Int?, otLosses: Int?): String? =
        if (wins == null || losses == null || otLosses == null) null else "$wins-$losses-$otLosses"
    return TeamStats(
        season = nhlSeason(club.season),
        record = standing?.let { record(it.wins, it.losses, it.otLosses) },
        stats = statLine(
            StatType.GAMES_PLAYED to standing?.gamesPlayed,
            StatType.POINTS to standing?.points,
            StatType.POINT_PERCENTAGE to standing?.pointPctg,
            StatType.GOALS_FOR to standing?.goalFor,
            StatType.GOALS_AGAINST to standing?.goalAgainst,
            StatType.GOAL_DIFFERENTIAL to standing?.goalDifferential,
        ),
        homeRecord = standing?.let { record(it.homeWins, it.homeLosses, it.homeOtLosses) },
        roadRecord = standing?.let { record(it.roadWins, it.roadLosses, it.roadOtLosses) },
        lastTenRecord = standing?.let { record(it.l10Wins, it.l10Losses, it.l10OtLosses) },
        skaters = club.skaters.map {
            PlayerLine(
                player = PlayerRef(it.playerId, "${it.firstName.default} ${it.lastName.default}"),
                number = null,
                position = nhlPosition(it.positionCode),
                stats = statLine(
                    StatType.GAMES_PLAYED to it.gamesPlayed,
                    StatType.GOALS to it.goals,
                    StatType.ASSISTS to it.assists,
                    StatType.POINTS to it.points,
                    StatType.PLUS_MINUS to it.plusMinus,
                    StatType.PENALTY_MINUTES to it.penaltyMinutes,
                    StatType.POWER_PLAY_GOALS to it.powerPlayGoals,
                    StatType.SHORTHANDED_GOALS to it.shorthandedGoals,
                    StatType.GAME_WINNING_GOALS to it.gameWinningGoals,
                    StatType.SHOTS to it.shots,
                    StatType.SHOOTING_PERCENTAGE to it.shootingPctg,
                    StatType.TIME_ON_ICE to it.avgTimeOnIcePerGame,
                ),
            )
        }.bySkaterRank(),
        goalies = club.goalies.map {
            PlayerLine(
                player = PlayerRef(it.playerId, "${it.firstName.default} ${it.lastName.default}"),
                number = null,
                position = "G",
                stats = statLine(
                    StatType.GAMES_PLAYED to it.gamesPlayed,
                    StatType.WINS to it.wins,
                    StatType.LOSSES to it.losses,
                    StatType.OVERTIME_LOSSES to it.overtimeLosses,
                    StatType.GOALS_AGAINST_AVERAGE to it.goalsAgainstAverage,
                    StatType.SAVE_PERCENTAGE to it.savePercentage,
                    StatType.SHUTOUTS to it.shutouts,
                    StatType.SHOTS_AGAINST to it.shotsAgainst,
                    StatType.SAVES to it.saves,
                    StatType.GOALS_AGAINST to it.goalsAgainst,
                ),
            )
        }.byGamesPlayed(),
    )
}

internal fun List<PlayerLine>.bySkaterRank(): List<PlayerLine> = sortedWith(
    compareByDescending<PlayerLine> { it.stats[StatType.POINTS] ?: 0.0 }
        .thenByDescending { it.stats[StatType.GOALS] ?: 0.0 }
        .thenBy { it.stats[StatType.GAMES_PLAYED] ?: 0.0 },
)

internal fun List<PlayerLine>.byGamesPlayed(): List<PlayerLine> =
    sortedByDescending { it.stats[StatType.GAMES_PLAYED] ?: 0.0 }

internal fun NhlPlayerResponse.toPlayerStats(): PlayerStats {
    val goalie = position == "G"
    val season = featuredStats?.season
    val thisSeason = seasonTotals.filter {
        it.season == season && it.gameTypeId == REGULAR_SEASON && it.leagueAbbrev == NHL
    }
    return PlayerStats(
        name = "${firstName.default} ${lastName.default}",
        number = sweaterNumber?.toString(),
        position = nhlPosition(position),
        headshotUrl = headshot,
        teamName = fullTeamName?.default,
        isGoalie = goalie,
        bio = PlayerBio(
            birthDate = birthDate.toDateOrNull(),
            birthplace = listOfNotNull(birthCity?.default, birthStateProvince?.default, birthCountry)
                .joinToString(", ").ifEmpty { null },
            height = heightInInches?.let { "${it / 12}'${it % 12}\"" },
            weight = weightInPounds?.let { "$it lb" },
            hand = shootsCatches,
        ),
        season = season?.let { nhlSeason(it.toString()) },
        // The season's own line has more than the summary, but there is one per team.
        current = thisSeason.singleOrNull()?.toStatLine()
            ?: featuredStats?.regularSeason?.subSeason?.toStatLine().orEmpty(),
        recentGames = last5Games.map { game ->
            GameLine(
                date = game.gameDate.toDateOrNull(),
                matchup = (if (game.homeRoadFlag == "H") "vs " else "@ ") + game.opponentAbbrev,
                decision = if (game.decision == "O") "OTL" else game.decision,
                stats = if (goalie) {
                    statLine(
                        StatType.SHOTS_AGAINST to game.shotsAgainst,
                        StatType.GOALS_AGAINST to game.goalsAgainst,
                        StatType.SAVE_PERCENTAGE to game.savePctg,
                        StatType.TIME_ON_ICE to minutesToSeconds(game.toi),
                    )
                } else {
                    statLine(
                        StatType.GOALS to game.goals,
                        StatType.ASSISTS to game.assists,
                        StatType.POINTS to game.points,
                        StatType.PLUS_MINUS to game.plusMinus,
                        StatType.PENALTY_MINUTES to game.pim,
                        StatType.SHOTS to game.shots,
                        StatType.TIME_ON_ICE to minutesToSeconds(game.toi),
                    ) - StatType.SHOOTING_PERCENTAGE
                },
            )
        },
        regularSeasons = history(REGULAR_SEASON, careerTotals?.regularSeason),
        playoffs = history(PLAYOFFS, careerTotals?.playoffs),
    )
}

/** NHL seasons only, so they add up to the career [total] (the API also lists youth leagues). */
private fun NhlPlayerResponse.history(gameType: Int, total: NhlPlayerTotalsDto?) = SeasonHistory(
    seasons = seasonTotals
        .filter { it.gameTypeId == gameType && it.leagueAbbrev == NHL }
        .asReversed()
        .map { SeasonLine(nhlSeason(it.season.toString()).orEmpty(), it.teamName?.default, it.toStatLine()) },
    total = total?.toStatLine().orEmpty(),
)

private fun NhlPlayerTotalsDto.toStatLine(): StatLine = statLine(
    StatType.GAMES_PLAYED to gamesPlayed,
    StatType.GOALS to goals,
    StatType.ASSISTS to assists,
    StatType.POINTS to points,
    StatType.PLUS_MINUS to plusMinus,
    StatType.PENALTY_MINUTES to pim,
    StatType.POWER_PLAY_GOALS to powerPlayGoals,
    StatType.SHORTHANDED_GOALS to shorthandedGoals,
    StatType.GAME_WINNING_GOALS to gameWinningGoals,
    StatType.SHOTS to shots,
    StatType.SHOOTING_PERCENTAGE to shootingPctg,
    StatType.TIME_ON_ICE to minutesToSeconds(avgToi),
    StatType.FACEOFF_PERCENTAGE to faceoffWinningPctg?.takeIf { it > 0 },
    StatType.WINS to wins,
    StatType.LOSSES to losses,
    StatType.OVERTIME_LOSSES to otLosses,
    StatType.GOALS_AGAINST_AVERAGE to goalsAgainstAvg,
    StatType.SAVE_PERCENTAGE to savePctg,
    StatType.SHUTOUTS to shutouts,
    StatType.SHOTS_AGAINST to shotsAgainst,
    StatType.GOALS_AGAINST to goalsAgainst,
)

private fun NhlPlayerSeasonDto.toStatLine(): StatLine = NhlPlayerTotalsDto(
    gamesPlayed, goals, assists, points, plusMinus, pim, powerPlayGoals, shorthandedGoals, gameWinningGoals,
    shots, shootingPctg, avgToi, faceoffWinningPctg, wins, losses, otLosses, goalsAgainstAvg, savePctg,
    shutouts, shotsAgainst, goalsAgainst,
).toStatLine()

/** "20262027" -> "2026-27" */
private fun nhlSeason(id: String): String? = id.takeIf { it.length == 8 }?.let { "${it.take(4)}-${it.takeLast(2)}" }

private fun nhlPosition(code: String?): String? = when (code) {
    "L" -> "LW"
    "R" -> "RW"
    else -> code
}

internal fun String?.toDateOrNull(): LocalDate? = this?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

private const val NHL = "NHL"
private const val REGULAR_SEASON = 2
private const val PLAYOFFS = 3
