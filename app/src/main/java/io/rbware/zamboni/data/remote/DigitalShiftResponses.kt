package io.rbware.zamboni.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Responses of the DigitalShift website API (see DigitalShiftApi). Only the fields the app uses.
 */

@Serializable
data class DigitalShiftLoginRequest(@SerialName("client_service_id") val clientServiceId: String)

@Serializable
data class DigitalShiftLoginResponse(val ticket: DigitalShiftTicket)

@Serializable
data class DigitalShiftTicket(val hash: String)

/** A ready-made part of a web page. */
@Serializable
data class DigitalShiftPartial(val content: String = "")

@Serializable
data class DigitalShiftFiltersResponse(val season: DigitalShiftSeasonFilter? = null)

@Serializable
data class DigitalShiftSeasonFilter(
    /** The current season. */
    @SerialName("selected_id") val selectedId: Long? = null,
    val options: List<DigitalShiftSeasonDto> = emptyList(),
)

@Serializable
data class DigitalShiftSeasonDto(
    val id: Long,
    /** e.g. "FPHL 2026-2027", "FHL 2017/2018", "FHL Playoffs 2017". */
    val name: String = "",
)

/** Games in [schedule], or, for the first page of a season, inside the page part [content]. */
@Serializable
data class DigitalShiftScheduleResponse(
    val schedule: List<DigitalShiftGameDto>? = null,
    val content: String? = null,
)

@Serializable
data class DigitalShiftGameDto(
    /** "g-1309084"; what paging starts from. */
    val id: String,
    /** "game", or "practice" and "schedule_event" for other entries. */
    val type: String = "game",
    @SerialName("game_id") val gameId: Long? = null,
    /** Game day at the rink, `YYYY-MM-DD`; null while undecided. */
    val date: String? = null,
    /** Start time with offset, e.g. "2026-12-19T00:00:00+00:00"; null while undecided. */
    @SerialName("datetime_tz") val startTime: String? = null,
    @SerialName("home_team_id") val homeId: Long? = null,
    @SerialName("home_team") val homeName: String? = null,
    @SerialName("home_team_short") val homeCode: String? = null,
    /** Logo URLs by size ("full", "small", "200"...). */
    @SerialName("home_team_logo_url") val homeLogo: Map<String, String?>? = null,
    @SerialName("away_team_id") val awayId: Long? = null,
    @SerialName("away_team") val awayName: String? = null,
    @SerialName("away_team_short") val awayCode: String? = null,
    @SerialName("away_team_logo_url") val awayLogo: Map<String, String?>? = null,
    @SerialName("home_score") val homeScore: Int? = null,
    @SerialName("away_score") val awayScore: Int? = null,
    @SerialName("home_shots") val homeShots: Int? = null,
    @SerialName("away_shots") val awayShots: Int? = null,
    @SerialName("home_penalty_minutes") val homePenaltyMinutes: Int? = null,
    @SerialName("away_penalty_minutes") val awayPenaltyMinutes: Int? = null,
    val facility: String? = null,
    /** "Not Started", "In Progress", "Final", "Forfeit", "Delayed", "Postponed" or "Cancelled". */
    val status: String = "",
    val overtime: Boolean = false,
    val shootout: Boolean = false,
)

/** The game clock on a live game's page. */
@Serializable
data class DigitalShiftClockDto(
    /** "1"-"3", then "OT1", "OT2"... */
    val period: String? = null,
    /** Seconds played in the period when the clock last started or stopped. */
    val time: Double? = null,
    val running: Boolean = false,
    /** When the clock last started, in UTC: "2026-12-19 00:07:31". */
    @SerialName("started_at") val startedAt: String? = null,
)
