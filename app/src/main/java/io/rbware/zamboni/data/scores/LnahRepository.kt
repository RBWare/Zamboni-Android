package io.rbware.zamboni.data.scores

import io.rbware.zamboni.data.leagues.Leagues
import io.rbware.zamboni.data.model.GameDetails
import io.rbware.zamboni.data.model.GameStatus
import io.rbware.zamboni.data.model.League
import io.rbware.zamboni.data.model.PlayerRef
import io.rbware.zamboni.data.model.PlayerStats
import io.rbware.zamboni.data.model.Schedule
import io.rbware.zamboni.data.model.Team
import io.rbware.zamboni.data.model.TeamStats
import io.rbware.zamboni.data.remote.PublicationSportsApi
import io.rbware.zamboni.data.stats.StatsNotAvailableException
import io.rbware.zamboni.data.stats.StatsRepository
import io.rbware.zamboni.data.stats.teamStatsFromResults
import io.rbware.zamboni.data.teams.TeamRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * LNAH scores and teams from lnah.com's schedule page (see [PublicationSportsApi]).
 *
 * One page has the whole season, so everything comes from the same copy of it, loaded again when
 * it's too old for what is asked. Only the season under way is available, and game details have
 * the score but no goals or team stats.
 */
class LnahRepository(
    private val api: PublicationSportsApi,
    private val clock: Clock = Clock.system(ZoneId.of("America/Toronto")),
) : ScoresRepository, TeamRepository, StatsRepository {

    private class Season(val games: List<LnahGame>, val records: Map<String, String>) {
        val at = TimeSource.Monotonic.markNow()
    }

    /** Held while loading, so parallel callers share one download. */
    private val mutex = Mutex()
    private var season: Season? = null
    /** Kept between loads, since each page only has the logos of teams playing soon. */
    private val logos = mutableMapOf<String, String>()

    override suspend fun getLeagues(): List<League> = listOf(Leagues.LNAH)

    override suspend fun getSchedule(date: LocalDate): Schedule {
        val today = LocalDate.now(clock)
        val nearToday = date in today.minusDays(1)..today.plusDays(1)
        val season = season(if (nearToday) CURRENT_MAX_AGE else OTHER_DAYS_MAX_AGE)
        val games = season.games.filter { it.date == date }.map { it.game.withRecords(season.records) }
        return Schedule(date = date, games = games, suggestedRefresh = refreshFor(games.any { it.status is GameStatus.Live }))
    }

    override suspend fun getGameDetails(gameId: String): GameDetails {
        val game = season(CURRENT_MAX_AGE).games.firstOrNull { it.game.id == gameId }?.game
            ?: throw GameNotFoundException(gameId)
        return GameDetails(
            game = game,
            goals = emptyList(),
            teamStats = emptyList(),
            suggestedRefresh = refreshFor(game.status is GameStatus.Live),
        )
    }

    /** Teams in this season's schedule, sorted by name. */
    override suspend fun getTeams(): List<Team> = season(OTHER_DAYS_MAX_AGE).games
        .flatMap { listOf(it.game.away, it.game.home) }
        .distinctBy { it.id }
        .sortedBy { it.name }

    /** Only what the results tell; the page has no player stats. */
    override suspend fun getTeamStats(team: Team): TeamStats =
        teamStatsFromResults(team.id, season(OTHER_DAYS_MAX_AGE).games.map { it.game })
            ?: throw StatsNotAvailableException(team.name)

    override suspend fun getPlayerStats(team: Team, player: PlayerRef): PlayerStats =
        throw StatsNotAvailableException(player.name)

    private suspend fun season(maxAge: Duration): Season = mutex.withLock {
        season?.takeIf { it.at.elapsedNow() < maxAge }?.let { return it }
        val page = api.getSchedulePage()
        withContext(Dispatchers.IO) {
            val html = page.use { it.string() }
            logos += parseLnahLogos(html)
            val games = parseLnahGames(html, logos)
            Season(games, seasonRecords(games.map { it.game }))
        }.also { season = it }
    }

    private fun refreshFor(live: Boolean): Duration = if (live) LIVE_REFRESH else IDLE_REFRESH

    private companion object {
        /** Slower than other leagues: each refresh loads the whole page. */
        val LIVE_REFRESH = 60.seconds
        val IDLE_REFRESH = 120.seconds
        /** A bit under [LIVE_REFRESH], so a refresh on schedule always gets a new copy. */
        val CURRENT_MAX_AGE = 50.seconds
        val OTHER_DAYS_MAX_AGE = 30.minutes
    }
}
