package io.rbware.zamboni.data.stats

import io.rbware.zamboni.data.model.Decision
import io.rbware.zamboni.data.model.Game
import io.rbware.zamboni.data.model.GameStatus
import io.rbware.zamboni.data.model.StatType
import io.rbware.zamboni.data.model.TeamStats

/**
 * A team's record and goals counted from a season's [games], for sources that only have results
 * (LNAH). Shootout losses count as overtime losses. Points are left out, as how many a win is
 * worth depends on the league.
 */
internal fun teamStatsFromResults(teamId: String, games: List<Game>): TeamStats? {
    val played = games
        .filter { (it.away.id == teamId || it.home.id == teamId) && it.status is GameStatus.Final && it.winner != null }
        .sortedBy { it.startTime }
    if (played.isEmpty()) return null
    val goalsFor = played.sumOf { (if (it.home.id == teamId) it.homeScore else it.awayScore) ?: 0 }
    val goalsAgainst = played.sumOf { (if (it.home.id == teamId) it.awayScore else it.homeScore) ?: 0 }
    return TeamStats(
        season = null,
        record = record(teamId, played),
        stats = statLine(
            StatType.GAMES_PLAYED to played.size,
            StatType.GOALS_FOR to goalsFor,
            StatType.GOALS_AGAINST to goalsAgainst,
            StatType.GOAL_DIFFERENTIAL to goalsFor - goalsAgainst,
        ),
        homeRecord = record(teamId, played.filter { it.home.id == teamId }),
        roadRecord = record(teamId, played.filter { it.away.id == teamId }),
        lastTenRecord = record(teamId, played.takeLast(10)),
    )
}

private fun record(teamId: String, games: List<Game>): String {
    val (won, lost) = games.partition { it.winner?.id == teamId }
    val regulation = lost.count { (it.status as? GameStatus.Final)?.decision == Decision.REGULATION }
    return "${won.size}-$regulation-${lost.size - regulation}"
}
