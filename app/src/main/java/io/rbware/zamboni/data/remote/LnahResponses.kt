package io.rbware.zamboni.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The data inside lnah.com's schedule page (see LnahMapper). Only the fields the app uses.
 */

/** When and where a game is played. */
@Serializable
data class LnahEventDto(
    val gameId: String? = null,
    /** Game day, `YYYY-MM-DD`. */
    val rawDate: String = "",
    /** "20:00", Quebec time. */
    val beginTime: String = "",
    val locationId: String? = null,
)

@Serializable
data class LnahLocationDto(val locationName: String? = null)

/** A game's teams and result. "Local" is the home team. */
@Serializable
data class LnahGameDto(
    val gameId: String,
    val gameLocalId: String,
    val localTeamName: String,
    /** The team's city in capitals, e.g. "SOREL-TRACY". */
    @SerialName("AbbreviationLoc") val localCity: String? = null,
    val gameLocalScore: String? = null,
    val gameVisitorId: String,
    val awayTeamName: String,
    @SerialName("AbbreviationVis") val visitorCity: String? = null,
    val gameVisitorScore: String? = null,
    /** "1" not played, "3" played, "4" and "5" cancelled or postponed, "10" suspended. */
    val gameStatus: String = "1",
    /** Flags are 0 or 1. */
    val gameIsLive: String = "0",
    val gameIsPlayed: String = "0",
    val gameCurrentPeriod: String? = null,
    /** "REGULAR", "OVERTIME" or "SHOOTOUT" once played. */
    val gameEndType: String? = null,
)
