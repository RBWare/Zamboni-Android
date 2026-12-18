package io.rbware.zamboni.data.scores

import io.rbware.zamboni.data.leagues.Leagues
import io.rbware.zamboni.data.model.Decision
import io.rbware.zamboni.data.model.Game
import io.rbware.zamboni.data.model.GameStatus
import io.rbware.zamboni.data.model.Team
import io.rbware.zamboni.data.model.TeamLogo
import io.rbware.zamboni.data.remote.LnahEventDto
import io.rbware.zamboni.data.remote.LnahGameDto
import io.rbware.zamboni.data.remote.LnahLocationDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import java.io.IOException
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/*
 * Reads lnah.com's schedule page into app models for the LNAH.
 */

private const val LNAH_GAME_ID_PREFIX = "lnah-"

/** App-wide team ID, e.g. "lnah-92931". The site keeps a team's number from season to season. */
fun lnahTeamId(id: String): String = "${Leagues.LNAH.id}-$id"

fun lnahGameId(id: String): String = LNAH_GAME_ID_PREFIX + id

fun isLnahGameId(gameId: String): Boolean =
    gameId.startsWith(LNAH_GAME_ID_PREFIX) && gameId.removePrefix(LNAH_GAME_ID_PREFIX).toLongOrNull() != null

/** A game and its game day (the local date at the rink). */
data class LnahGame(val date: LocalDate, val game: Game)

private val json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    isLenient = true
}

private val QUEBEC: ZoneId = ZoneId.of("America/Toronto")

/** The start of the page's data: `{"eventsInfo": {...}, "locationsInfo": {...}, "gamesInfo": {...}}`. */
private val DATA_START = Regex("""\{\s*"eventsInfo"\s*:""")

/** A team's logo on the page's scoreboard, after its number. */
private val TEAM_LOGO = Regex(
    """data-id="(\d+)"(?:(?!data-id=).)*?<img class="logo"[^>]*?\ssrc="(https://[^"]+)"""",
    RegexOption.DOT_MATCHES_ALL,
)

/**
 * Logo URLs by team number from the page's scoreboard, which only shows games around today, so
 * a team may be missing.
 */
fun parseLnahLogos(page: String): Map<String, String> =
    TEAM_LOGO.findAll(page).associate { it.groupValues[1] to it.groupValues[2] }

/**
 * Every game of the season in a schedule [page], by start time. Games without a time yet are
 * left out.
 *
 * @throws IOException if the page has no schedule data, e.g. because the site changed.
 */
fun parseLnahGames(page: String, logos: Map<String, String>): List<LnahGame> {
    val data = DATA_START.find(page)?.let { page.jsonAt(it.range.first) }
        ?: throw IOException("No schedule data in the LNAH page")
    val root = json.decodeFromString<JsonObject>(data)
    val locations = root["locationsInfo"].asMap().mapValues { json.decodeFromJsonElement<LnahLocationDto>(it.value) }
    val events = root["eventsInfo"].values()
        .flatMap { it.values() }
        .map { json.decodeFromJsonElement<LnahEventDto>(it) }
        .associateBy { it.gameId }
    return root["gamesInfo"].values().mapNotNull { element ->
        val dto = json.decodeFromJsonElement<LnahGameDto>(element)
        val event = events[dto.gameId] ?: return@mapNotNull null
        val date = runCatching { LocalDate.parse(event.rawDate) }.getOrNull() ?: return@mapNotNull null
        val time = runCatching { LocalTime.parse(event.beginTime) }.getOrNull() ?: return@mapNotNull null
        val status = dto.lnahStatus()
        val started = status is GameStatus.Live || status is GameStatus.Final
        LnahGame(
            date = date,
            game = Game(
                id = lnahGameId(dto.gameId),
                league = Leagues.LNAH,
                startTime = date.atTime(time).atZone(QUEBEC).toInstant(),
                status = status,
                away = lnahTeam(dto.gameVisitorId, dto.awayTeamName, dto.visitorCity, logos),
                home = lnahTeam(dto.gameLocalId, dto.localTeamName, dto.localCity, logos),
                awayScore = if (started) dto.gameVisitorScore?.toIntOrNull() else null,
                homeScore = if (started) dto.gameLocalScore?.toIntOrNull() else null,
                venue = locations[event.locationId]?.locationName?.trim()?.takeIf { it.isNotEmpty() },
            ),
        )
    }.sortedBy { it.game.startTime }
}

/** The site writes an empty map as `[]`. */
private fun JsonElement?.asMap(): Map<String, JsonElement> = (this as? JsonObject).orEmpty()

private fun JsonElement?.values(): List<JsonElement> = when (this) {
    is JsonObject -> values.toList()
    is JsonArray -> this
    else -> emptyList()
}

internal fun LnahGameDto.lnahStatus(): GameStatus = when {
    // The site doesn't tell cancelled from postponed ("Annule/Remis").
    gameStatus == "4" || gameStatus == "5" || gameStatus == "10" -> GameStatus.Postponed
    gameIsPlayed == "1" -> GameStatus.Final(
        when (gameEndType) {
            "SHOOTOUT" -> Decision.SHOOTOUT
            "OVERTIME" -> Decision.OVERTIME
            else -> Decision.REGULATION
        },
    )
    gameIsLive == "1" -> GameStatus.Live(period = gameCurrentPeriod?.toIntOrNull()?.takeIf { it > 0 }, clock = null)
    else -> GameStatus.Scheduled
}

private fun lnahTeam(id: String, name: String, city: String?, logos: Map<String, String>): Team = Team(
    id = lnahTeamId(id),
    name = name.trim(),
    abbreviation = lnahAbbreviation(city?.takeIf { it.isNotBlank() } ?: name),
    league = Leagues.LNAH,
    logo = logos[id]?.let { TeamLogo(light = it, dark = it) },
)

private val ACCENTS = Regex("""\p{M}""")
private val NOT_LETTERS = Regex("[^A-Z]")

/** Three letters from the city, as the site has no short codes: "ST-GEORGES" -> "STG". */
internal fun lnahAbbreviation(city: String): String =
    Normalizer.normalize(city, Normalizer.Form.NFD)
        .replace(ACCENTS, "")
        .uppercase(Locale.ROOT)
        .replace(NOT_LETTERS, "")
        .take(3)
