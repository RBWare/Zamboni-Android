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
import io.rbware.zamboni.data.remote.GamesheetApi
import io.rbware.zamboni.data.remote.GamesheetLiveScoreboardClient
import io.rbware.zamboni.data.remote.GamesheetPlayerDto
import io.rbware.zamboni.data.remote.GamesheetScoreboardData
import io.rbware.zamboni.data.remote.GamesheetSeasonDto
import io.rbware.zamboni.data.remote.GamesheetUnifiedGameDto
import io.rbware.zamboni.data.stats.StatsNotAvailableException
import io.rbware.zamboni.data.stats.StatsRepository
import io.rbware.zamboni.data.stats.fullName
import io.rbware.zamboni.data.stats.gamesheetTeamStats
import io.rbware.zamboni.data.stats.toPlayerStats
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
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * NAHL scores, game details and teams from Gamesheet.
 *
 * Gamesheet organizes everything by season, and seasons are discovered through one club's
 * "myclub" page ([clubNid]); any NAHL club works, since they all play the same seasons. Game
 * IDs include the season (see [nahlGameId]) so details can be fetched directly.
 *
 * Every call needs a partner key from [apiKey]. Without one the NAHL is simply left out: no
 * league, no games and no teams, rather than errors.
 */
class GamesheetNahlRepository(
    private val api: GamesheetApi,
    private val apiKey: suspend () -> String?,
    private val liveScoreboard: GamesheetLiveScoreboardClient? = null,
    private val clubNid: String = LONE_STAR_BRAHMAS_NID,
    private val clock: Clock = Clock.system(ZoneId.of("America/Chicago")),
) : ScoresRepository, TeamRepository, StatsRepository {

    private val mutex = Mutex()
    private var seasons: Cached<List<GamesheetSeasonDto>>? = null
    private var teams: Cached<List<Team>>? = null
    /** Gamesheet's team IDs this season by app team ID, from the same team list. */
    private var seasonTeamIds: Map<String, Long> = emptyMap()

    /**
     * Games seen to be over, by Gamesheet game ID. Around the end of a game the sources
     * disagree from one request to the next: one REST response says final while the next still
     * says in progress, and the socket may be slow to answer. Without this the game would flip
     * between "Final" and "In progress" (and Live Updates would treat it as not yet started).
     */
    private val ended = mutableMapOf<Long, Ended>()

    /** What showed a game was over: a final REST listing, an over socket snapshot, or both. */
    private class Ended(
        val rest: GamesheetUnifiedGameDto? = null,
        val scoreboard: GamesheetScoreboardData? = null,
        val at: TimeSource.Monotonic.ValueTimeMark = TimeSource.Monotonic.markNow(),
    )

    /** Cached data is only reused with the key it was fetched with. */
    private class Cached<T>(
        val value: T,
        val key: String,
        val at: TimeSource.Monotonic.ValueTimeMark = TimeSource.Monotonic.markNow(),
    ) {
        fun isFreshFor(key: String, maxAge: Duration) = this.key == key && at.elapsedNow() < maxAge
    }

    override suspend fun getLeagues(): List<League> = if (apiKey() != null) listOf(Leagues.NAHL) else emptyList()

    override suspend fun getSchedule(date: LocalDate): Schedule = coroutineScope {
        val key = apiKey() ?: return@coroutineScope Schedule(date = date, games = emptyList())
        val dtos = seasons(key).coveringDate(date).map { season ->
            async {
                api.getUnifiedSchedule(key, season.id, start = date.toString(), end = date.plusDays(1).toString())
                    .data.orEmpty().map { season.id to it }
            }
        }.awaitAll().flatten().map { (seasonId, dto) -> seasonId to settled(dto) }
        val live = fetchLive(dtos.filter { gamesheetStatus(it.second) is GameStatus.Live }.map { it.second.gameId })
        val games = dtos.map { (seasonId, dto) -> dto.toGame(seasonId, live[dto.gameId]) }.sortedBy { it.startTime }
        Schedule(date = date, games = games, suggestedRefresh = refreshFor(games.any { it.status is GameStatus.Live }))
    }

    override suspend fun getGameDetails(gameId: String): GameDetails {
        val key = apiKey() ?: throw GameNotFoundException(gameId)
        val (seasonId, apiGameId) = parseNahlGameId(gameId) ?: throw GameNotFoundException(gameId)
        val game = api.getUnifiedSchedule(key, seasonId, gameId = apiGameId).data
            ?.firstOrNull { it.gameId == apiGameId }
            ?.let { settled(it) }
            ?: throw GameNotFoundException(gameId)
        val live = gamesheetStatus(game) is GameStatus.Live
        val liveData = if (live) scoreboard(apiGameId) else null
        val details = game.toGameDetails(seasonId, refreshFor(live), liveData)
        // Once the socket says it's over there's nothing left to follow closely.
        return if (details.game.status is GameStatus.Final) details.copy(suggestedRefresh = IDLE_REFRESH) else details
    }

    /** The live scoreboard for each in-progress [gameIds], keyed by game ID. Best-effort. */
    private suspend fun fetchLive(gameIds: List<Long>): Map<Long, GamesheetScoreboardData> = coroutineScope {
        gameIds.map { id -> async { scoreboard(id)?.let { id to it } } }
            .awaitAll()
            .filterNotNull()
            .toMap()
    }

    /**
     * [dto], or the final listing seen earlier if [dto] still says the game is in progress.
     * A final listing is remembered for next time.
     */
    private suspend fun settled(dto: GamesheetUnifiedGameDto): GamesheetUnifiedGameDto = mutex.withLock {
        when (gamesheetStatus(dto)) {
            is GameStatus.Final -> {
                remember(dto.gameId) { Ended(rest = dto, scoreboard = it?.scoreboard) }
                dto
            }
            is GameStatus.Live -> ended[dto.gameId]?.rest ?: dto
            else -> dto
        }
    }

    /**
     * The socket's scoreboard for [gameId], or the one that showed it over if one has. A game
     * that has ended isn't fetched again, so it can't fall back to "In progress" when the
     * socket is slow or still sending its last in-progress snapshot.
     */
    private suspend fun scoreboard(gameId: Long): GamesheetScoreboardData? {
        mutex.withLock { ended[gameId]?.scoreboard?.let { return it } }
        val data = liveScoreboard?.fetch(gameId) ?: return null
        if (data.isOver()) mutex.withLock { remember(gameId) { Ended(rest = it?.rest, scoreboard = data) } }
        return data
    }

    /** Records [gameId] as ended and drops entries old enough not to matter. Hold [mutex]. */
    private inline fun remember(gameId: Long, entry: (Ended?) -> Ended) {
        ended[gameId] = entry(ended[gameId])
        ended.values.removeAll { it.at.elapsedNow() > ENDED_MAX_AGE }
    }

    /** Teams in the current regular season, sorted by name. Empty without a key. */
    override suspend fun getTeams(): List<Team> {
        val key = apiKey() ?: return emptyList()
        mutex.withLock { teams?.takeIf { it.isFreshFor(key, TEAMS_MAX_AGE) }?.let { return it.value } }
        val season = seasons(key).currentRegularSeason(LocalDate.now(clock)) ?: return emptyList()
        val dtos = api.getTeams(key, season.id).data.orEmpty()
        val result = dtos
            .filter { !it.hidden && it.division?.title?.equals("GUEST", ignoreCase = true) != true }
            .map { it.toTeam() }
            .sortedBy { it.name }
        mutex.withLock {
            teams = Cached(result, key)
            seasonTeamIds = dtos.associate { nahlTeamId(it.title) to it.id }
        }
        return result
    }

    private suspend fun seasonTeamId(team: Team): Long? {
        getTeams()
        return mutex.withLock { seasonTeamIds[team.id] }
    }

    override suspend fun getTeamStats(team: Team): TeamStats = coroutineScope {
        val key = apiKey() ?: throw StatsNotAvailableException(team.name)
        val season = seasons(key).currentRegularSeason(LocalDate.now(clock)) ?: throw StatsNotAvailableException(team.name)
        val teamId = seasonTeamId(team) ?: throw StatsNotAvailableException(team.name)
        val standings = async { api.getStandings(key, season.id).data.orEmpty() }
        val skaters = async { api.getPlayers(key, season.id, teamId = teamId).data.orEmpty() }
        val goalies = async { api.getGoalies(key, season.id, teamId = teamId).data.orEmpty() }
        gamesheetTeamStats(teamId, season.title, standings.await(), skaters.await(), goalies.await())
    }

    /** Goals in live games only name the scorer, who is then looked for on the team. */
    override suspend fun getPlayerStats(team: Team, player: PlayerRef): PlayerStats = coroutineScope {
        val key = apiKey() ?: throw StatsNotAvailableException(player.name)
        val season = seasons(key).currentRegularSeason(LocalDate.now(clock)) ?: throw StatsNotAvailableException(player.name)
        val teamId = seasonTeamId(team)
        val filterTeam = if (player.id == null) teamId ?: throw StatsNotAvailableException(player.name) else null
        fun GamesheetPlayerDto.matches() =
            if (player.id != null) id == player.id else fullName().equals(player.name, ignoreCase = true)
        val skater = async { api.getPlayers(key, season.id, filterTeam, player.id).data?.firstOrNull { it.matches() } }
        val goalie = async { api.getGoalies(key, season.id, filterTeam, player.id).data?.firstOrNull { it.matches() } }
        skater.await()?.toPlayerStats(season.title, goalie = false, teamId)
            ?: goalie.await()?.toPlayerStats(season.title, goalie = true, teamId)
            ?: throw StatsNotAvailableException(player.name)
    }

    /** Checks [key] against the gateway without saving or caching anything. */
    suspend fun checkKey(key: String): ApiKeyCheck = try {
        val response = api.getMyClub(key.trim(), clubNid)
        if (response.status == "success") ApiKeyCheck.VALID else ApiKeyCheck.REJECTED
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        if (e.code() == 401 || e.code() == 403) ApiKeyCheck.REJECTED else ApiKeyCheck.FAILED
    } catch (e: Exception) {
        ApiKeyCheck.FAILED
    }

    private suspend fun seasons(key: String): List<GamesheetSeasonDto> {
        mutex.withLock { seasons?.takeIf { it.isFreshFor(key, SEASONS_MAX_AGE) }?.let { return it.value } }
        val result = api.getMyClub(key, clubNid).data?.seasons.orEmpty()
        mutex.withLock { seasons = Cached(result, key) }
        return result
    }

    private fun refreshFor(live: Boolean): Duration = if (live) LIVE_REFRESH else IDLE_REFRESH

    companion object {
        /** The club ID used to look up seasons. */
        const val LONE_STAR_BRAHMAS_NID = "4-605"

        private val LIVE_REFRESH = 30.seconds
        private val IDLE_REFRESH = 120.seconds
        private val SEASONS_MAX_AGE = 12.hours
        private val TEAMS_MAX_AGE = 12.hours
        private val ENDED_MAX_AGE = 12.hours
    }
}
