package io.rbware.zamboni.data.stats

import io.rbware.zamboni.data.model.PlayerRef
import io.rbware.zamboni.data.model.PlayerStats
import io.rbware.zamboni.data.model.Team
import io.rbware.zamboni.data.model.TeamStats

/** Season statistics for one league's teams and players. */
interface StatsRepository {
    /** @throws StatsNotAvailableException if the source has none for this team. */
    suspend fun getTeamStats(team: Team): TeamStats

    /**
     * @param team the team the player was seen with.
     * @throws StatsNotAvailableException if the source doesn't know the player.
     */
    suspend fun getPlayerStats(team: Team, player: PlayerRef): PlayerStats
}

class StatsNotAvailableException(what: String) : Exception("No stats for $what")

/** Sends each request to the team's league. [sources] are by league ID. */
class MultiLeagueStatsRepository(private val sources: Map<String, StatsRepository>) : StatsRepository {

    override suspend fun getTeamStats(team: Team): TeamStats = source(team).getTeamStats(team)

    override suspend fun getPlayerStats(team: Team, player: PlayerRef): PlayerStats =
        source(team).getPlayerStats(team, player)

    private fun source(team: Team): StatsRepository =
        sources[team.league.id] ?: throw StatsNotAvailableException(team.league.name)
}
