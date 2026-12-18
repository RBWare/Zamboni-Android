package io.rbware.zamboni.data.scores

import io.rbware.zamboni.data.model.Game
import io.rbware.zamboni.data.model.GameDetails
import io.rbware.zamboni.data.model.GameStatus
import io.rbware.zamboni.data.model.League
import io.rbware.zamboni.data.model.PlayerRef
import io.rbware.zamboni.data.model.PlayerStats
import io.rbware.zamboni.data.model.Schedule
import io.rbware.zamboni.data.model.Team
import io.rbware.zamboni.data.model.TeamStats
import io.rbware.zamboni.data.remote.DigitalShiftApi
import io.rbware.zamboni.data.remote.DigitalShiftFiltersResponse
import io.rbware.zamboni.data.remote.DigitalShiftGameDto
import io.rbware.zamboni.data.remote.DigitalShiftLoginRequest
import io.rbware.zamboni.data.stats.StatsNotAvailableException
import io.rbware.zamboni.data.stats.StatsRepository
import io.rbware.zamboni.data.stats.digitalShiftPlayerStats
import io.rbware.zamboni.data.stats.digitalShiftTeamStats
import io.rbware.zamboni.data.teams.TeamRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Scores, game details and teams for one DigitalShift [league] (FPHL) from its website's data
 * (see [DigitalShiftApi]).
 *
 * The season's whole schedule is kept for a while: it has the teams, the records and where each
 * day's games start. Days around today are then fetched fresh, as just those few games.
 */
class DigitalShiftRepository(
    private val league: DigitalShiftLeague,
    private val api: DigitalShiftApi,
    private val clock: Clock = Clock.system(ZoneId.of("America/New_York")),
) : ScoresRepository, TeamRepository, StatsRepository {

    private val mutex = Mutex()
    private var ticket: String? = null
    private var filters: Cached<DigitalShiftFiltersResponse>? = null
    private val seasons = mutableMapOf<Long, Cached<List<DigitalShiftGameDto>>>()

    private class Cached<T>(val value: T, val at: TimeSource.Monotonic.ValueTimeMark = TimeSource.Monotonic.markNow()) {
        fun isFresh(maxAge: Duration) = at.elapsedNow() < maxAge
    }

    override suspend fun getLeagues(): List<League> = listOf(league.league)

    override suspend fun getSchedule(date: LocalDate): Schedule = coroutineScope {
        val today = LocalDate.now(clock)
        val nearToday = date in today.minusDays(1)..today.plusDays(1)
        val games = filters().season?.options.orEmpty().coveringDate(date).map { season ->
            async {
                val all = seasonGames(season.id)
                val day = (if (nearToday) freshGames(season.id, all, date) else all).filter { it.date == date.toString() }
                val records = seasonRecords(all.mapNotNull { it.toGame(league, season.id) })
                day.map { dto -> async { dto.toGame(league, season.id, liveClock(dto))?.withRecords(records) } }.awaitAll()
            }
        }.awaitAll().flatten().filterNotNull().sortedBy { it.startTime }
        Schedule(date = date, games = games, suggestedRefresh = refreshFor(games.any { it.status is GameStatus.Live }))
    }

    override suspend fun getGameDetails(gameId: String): GameDetails = coroutineScope {
        val (seasonId, apiGameId) = league.parseGameId(gameId) ?: throw GameNotFoundException(gameId)
        val dto = try {
            withTicket { api.getSchedule(it, seasonId, limit = 1, startId = "g-$apiGameId") }
                .games().firstOrNull { it.gameId == apiGameId }
        } catch (e: HttpException) {
            if (e.code() == 400 || e.code() == 404) null else throw e
        } ?: throw GameNotFoundException(gameId)
        val clock = async { liveClock(dto) }
        // Without the summary the game still shows, just without its goals.
        val boxscore = async {
            if (dto.status == "Not Started") {
                null
            } else {
                bestEffort { withTicket { api.getBoxscore(it, league.leagueId, apiGameId) }.content }
            }
        }
        val game: Game = dto.toGame(league, seasonId, clock.await()) ?: throw GameNotFoundException(gameId)
        dto.toGameDetails(game, boxscore.await(), refreshFor(game.status is GameStatus.Live))
    }

    /** Teams in the current season's schedule, sorted by name. */
    override suspend fun getTeams(): List<Team> {
        val season = filters().season?.selectedId ?: return emptyList()
        return seasonGames(season)
            .mapNotNull { it.toGame(league, season) }
            .flatMap { listOf(it.away, it.home) }
            .distinctBy { it.id }
            .sortedBy { it.name }
    }

    override suspend fun getTeamStats(team: Team): TeamStats = coroutineScope {
        val seasons = filters().season
        val seasonId = seasons?.selectedId ?: throw StatsNotAvailableException(team.name)
        val teamId = seasonGames(seasonId).firstNotNullOfOrNull { game ->
            when (team.id) {
                game.homeCode?.let(league::teamId) -> game.homeId
                game.awayCode?.let(league::teamId) -> game.awayId
                else -> null
            }
        } ?: throw StatsNotAvailableException(team.name)
        val standings = async { withTicket { api.getStandings(it, seasonId) }.content }
        val players = async { withTicket { api.getTeamStats(it, league.leagueId, teamId) }.content }
        val name = seasons.options.firstOrNull { it.id == seasonId }?.name
        digitalShiftTeamStats(teamId, name, standings.await(), players.await())
    }

    override suspend fun getPlayerStats(team: Team, player: PlayerRef): PlayerStats {
        val id = player.id ?: throw StatsNotAvailableException(player.name)
        val page = try {
            withTicket { api.getPlayer(it, id) }.content
        } catch (e: HttpException) {
            throw if (e.code() == 400 || e.code() == 404) StatsNotAvailableException(player.name) else e
        }
        return digitalShiftPlayerStats(page) ?: throw StatsNotAvailableException(player.name)
    }

    /** The period and clock of a game in progress. Null otherwise, or if its page has none. */
    private suspend fun liveClock(dto: DigitalShiftGameDto): GameStatus.Live? {
        val id = dto.gameId?.takeIf { dto.status == "In Progress" } ?: return null
        return bestEffort { parseGameClock(withTicket { api.getGame(it, league.leagueId, id) }.content, clock.instant()) }
    }

    private suspend fun filters(): DigitalShiftFiltersResponse {
        mutex.withLock { filters?.takeIf { it.isFresh(FILTERS_MAX_AGE) }?.let { return it.value } }
        val result = withTicket { api.getFilters(it, league.leagueId) }
        mutex.withLock { filters = Cached(result) }
        return result
    }

    /** Every game of a season, in order, at most [SEASON_MAX_AGE] old. */
    private suspend fun seasonGames(seasonId: Long): List<DigitalShiftGameDto> {
        mutex.withLock { seasons[seasonId]?.takeIf { it.isFresh(SEASON_MAX_AGE) }?.let { return it.value } }
        // Starting from a game's ID gets a much smaller response, so find the first one's.
        val first = withTicket { api.getSchedule(it, seasonId, limit = 1) }.games().firstOrNull()
        val games = if (first == null) {
            emptyList()
        } else {
            withTicket { api.getSchedule(it, seasonId, limit = SEASON_LIMIT, startId = first.id) }.games()
        }
        mutex.withLock { seasons[seasonId] = Cached(games) }
        return games
    }

    /** The games around [date] as they are now, located through the [known] season schedule. */
    private suspend fun freshGames(seasonId: Long, known: List<DigitalShiftGameDto>, date: LocalDate): List<DigitalShiftGameDto> {
        val day = date.toString()
        val before = known.lastOrNull { it.date != null && it.date < day }
        val start = before ?: known.firstOrNull() ?: return emptyList()
        val limit = known.count { it.date == day } + EXTRA_GAMES
        return try {
            withTicket {
                api.getSchedule(it, seasonId, limit = limit, startId = start.id, offset = if (before != null) 1 else 0)
            }.games()
        } catch (e: HttpException) {
            // The game to start from may have been removed; load the season again next time.
            if (e.code() == 400) mutex.withLock { seasons.remove(seasonId) }
            throw e
        }
    }

    /** Runs [call] with the visitor ticket, getting a new one if there is none or it has expired. */
    private suspend fun <T> withTicket(call: suspend (authorization: String) -> T): T {
        val current = ticket(expired = null)
        return try {
            call(DigitalShiftApi.authorization(current))
        } catch (e: HttpException) {
            if (e.code() != 401) throw e
            call(DigitalShiftApi.authorization(ticket(expired = current)))
        }
    }

    private val loginMutex = Mutex()

    /** Parallel requests share one login. */
    private suspend fun ticket(expired: String?): String = loginMutex.withLock {
        ticket?.takeIf { it != expired }
            ?: api.login(DigitalShiftLoginRequest(league.clientServiceId)).ticket.hash.also { ticket = it }
    }

    private suspend fun <T> bestEffort(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private fun refreshFor(live: Boolean): Duration = if (live) LIVE_REFRESH else IDLE_REFRESH

    private companion object {
        val LIVE_REFRESH = 30.seconds
        val IDLE_REFRESH = 120.seconds
        val FILTERS_MAX_AGE = 12.hours
        val SEASON_MAX_AGE = 30.minutes
        /** More than any season has (about 480 games). */
        const val SEASON_LIMIT = 1000
        /** Allows for games added or moved to the day since the season schedule was loaded. */
        const val EXTRA_GAMES = 5
    }
}
