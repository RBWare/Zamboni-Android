package io.rbware.zamboni.data.remote

import kotlinx.serialization.json.Json
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query

/**
 * DigitalShift's website API (web.api.digitalshift.ca), the data behind federalhockey.com's
 * schedule and game pages.
 *
 * There is no API key. Each visitor of a league's website gets a ticket from [login], using the
 * site's public ID, and sends it with every request (see [authorization]). An expired ticket
 * gets HTTP 401.
 *
 * Most responses are ready-made page parts (HTML in [DigitalShiftPartial.content]); see
 * DigitalShiftMapper for reading them.
 */
interface DigitalShiftApi {

    @POST("login")
    suspend fun login(@Body request: DigitalShiftLoginRequest): DigitalShiftLoginResponse

    /** The league's seasons, newest first. */
    @GET("partials/stats/filters")
    suspend fun getFilters(
        @Header("Authorization") authorization: String,
        @Query("id") leagueId: Int,
        @Query("type") type: String = "league",
    ): DigitalShiftFiltersResponse

    /**
     * Games of one season by start time.
     *
     * @param startId the game to start from ("g-1309084"), counting [offset] games on from it.
     *   With it the response has the games as JSON; without it (the start of the season) they
     *   come as a page part several times the size.
     */
    @GET("partials/stats/schedule/table")
    suspend fun getSchedule(
        @Header("Authorization") authorization: String,
        @Query("season_id") seasonId: Long,
        @Query("limit") limit: Int,
        @Query("start_id") startId: String? = null,
        @Query("offset") offset: Int = 0,
        @Query("order") order: String = "datetime",
        @Query("all") all: Boolean = true,
    ): DigitalShiftScheduleResponse

    /** The header of a game's page, which has the game clock while it's on. */
    @GET("partials/stats/game")
    suspend fun getGame(
        @Header("Authorization") authorization: String,
        @Query("league_id") leagueId: Int,
        @Query("game_id") gameId: Long,
    ): DigitalShiftPartial

    /** A game's summary page: goals, shots and penalties. */
    @GET("partials/stats/game/boxscore")
    suspend fun getBoxscore(
        @Header("Authorization") authorization: String,
        @Query("league_id") leagueId: Int,
        @Query("game_id") gameId: Long,
    ): DigitalShiftPartial

    /** The league table. */
    @GET("partials/stats/standings/table")
    suspend fun getStandings(
        @Header("Authorization") authorization: String,
        @Query("season_id") seasonId: Long,
    ): DigitalShiftPartial

    /** A team's skater and goalie stats. [teamId] is for one season. */
    @GET("partials/stats/team/stats")
    suspend fun getTeamStats(
        @Header("Authorization") authorization: String,
        @Query("league_id") leagueId: Int,
        @Query("team_id") teamId: Long,
    ): DigitalShiftPartial

    /** A player's page: bio, seasons and games. */
    @GET("partials/stats/player")
    suspend fun getPlayer(
        @Header("Authorization") authorization: String,
        @Query("player_id") playerId: Long,
    ): DigitalShiftPartial

    companion object {
        const val BASE_URL = "https://web.api.digitalshift.ca/"

        fun authorization(ticket: String): String = "ticket=\"$ticket\""

        /** Lenient so new fields added to the API don't break parsing. */
        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            explicitNulls = false
            isLenient = true
        }
    }
}
