package io.rbware.zamboni.data.scores

import io.rbware.zamboni.data.leagues.Leagues
import io.rbware.zamboni.data.model.League
import java.util.Locale

/**
 * A league whose website runs on DigitalShift (see DigitalShiftRepository).
 *
 * @param clientServiceId the website's public ID, sent by every visitor to get a ticket.
 * @param leagueId the league's number, as in the website's links ("/stats#/182/schedule").
 */
data class DigitalShiftLeague(
    val league: League,
    val clientServiceId: String,
    val leagueId: Int,
) {
    private val idPrefix get() = "${league.id}-"

    /** App-wide team ID from the team's code: "BBB" -> "fphl-bbb". The numeric IDs change every season. */
    fun teamId(code: String): String = idPrefix + code.lowercase(Locale.ROOT)

    /** App-wide game ID, e.g. "fphl-10958-1309084". A game can only be looked up with its season. */
    fun gameId(seasonId: Long, gameId: Long): String = "$idPrefix$seasonId-$gameId"

    /** The season and game IDs behind an app game ID, or null if it isn't one of this league's. */
    fun parseGameId(gameId: String): Pair<Long, Long>? {
        val parts = gameId.takeIf { it.startsWith(idPrefix) }?.removePrefix(idPrefix)?.split('-') ?: return null
        if (parts.size != 2) return null
        return (parts[0].toLongOrNull() ?: return null) to (parts[1].toLongOrNull() ?: return null)
    }

    fun ownsGameId(gameId: String): Boolean = parseGameId(gameId) != null

    companion object {
        val FPHL = DigitalShiftLeague(
            league = Leagues.FPHL,
            clientServiceId = "603c74d0-0ed2-4d3f-8171-b447f9398da4", // From federalhockey.com.
            leagueId = 182,
        )
    }
}
