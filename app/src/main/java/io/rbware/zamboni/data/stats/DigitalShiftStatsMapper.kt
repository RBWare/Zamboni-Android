package io.rbware.zamboni.data.stats

import io.rbware.zamboni.data.model.GameLine
import io.rbware.zamboni.data.model.PlayerBio
import io.rbware.zamboni.data.model.PlayerLine
import io.rbware.zamboni.data.model.PlayerRef
import io.rbware.zamboni.data.model.PlayerStats
import io.rbware.zamboni.data.model.SeasonHistory
import io.rbware.zamboni.data.model.SeasonLine
import io.rbware.zamboni.data.model.StatLine
import io.rbware.zamboni.data.model.StatType
import io.rbware.zamboni.data.model.TeamStats
import io.rbware.zamboni.data.scores.firstNameFirst
import io.rbware.zamboni.data.scores.unescapeHtml
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Reads statistics from the tables in DigitalShift's page parts (FPHL). Cells are found by their
 * column heading, so a new or moved column does no harm.
 */

/** A table's rows as cell text by heading. [html] is the whole row, for its links. */
private class HtmlRow(val cells: Map<String, String>, val html: String) {
    operator fun get(heading: String): String? = cells[heading]?.takeIf { it.isNotEmpty() }
    fun number(heading: String): Double? = get(heading)?.removePrefix("+")?.toDoubleOrNull()
    fun count(heading: String): Int? = number(heading)?.toInt()
}

private class HtmlTable(val attributes: String, val rows: List<HtmlRow>)

private val TABLE = Regex("""<table([^>]*)>(.*?)</table>""", RegexOption.DOT_MATCHES_ALL)
private val ROW = Regex("""<tr[^>]*>(.*?)</tr>""", RegexOption.DOT_MATCHES_ALL)
private val CELL = Regex("""<t[hd]([^>]*)>(.*?)</t[hd]>""", RegexOption.DOT_MATCHES_ALL)
private val COLUMNS = Regex("""colspan="(\d+)"""")
private val TAG = Regex("""<[^>]+>""")
private val SPACES = Regex("""\s+""")

private fun String.htmlText(): String = replace(TAG, " ").unescapeHtml().replace(SPACES, " ").trim()

/** Every table with [cssClass]. The page repeats each one for small screens. */
private fun tables(page: String, cssClass: String): List<HtmlTable> = TABLE.findAll(page)
    .filter { Regex("""\b$cssClass\b""").containsMatchIn(it.groupValues[1]) }
    .map { table ->
        val rows = ROW.findAll(table.groupValues[2]).map { it.groupValues[1] }.toList()
        val headings = rows.firstOrNull()?.let { row -> CELL.findAll(row).map { it.groupValues[2].htmlText() }.toList() }.orEmpty()
        HtmlTable(table.groupValues[1], rows.drop(1).map { HtmlRow(cells(it, headings), it) })
    }
    .toList()

private fun cells(row: String, headings: List<String>): Map<String, String> = buildMap {
    var column = 0
    for (cell in CELL.findAll(row)) {
        headings.getOrNull(column)?.let { put(it, cell.groupValues[2].htmlText()) }
        column += COLUMNS.find(cell.groupValues[1])?.groupValues?.get(1)?.toIntOrNull() ?: 1
    }
}

private val PERSON = Regex("""<a class="person-inline" href="[^"]*/player/(\d+)[^"]*"[^>]*>([^<]*)</a>""")

/**
 * @param teamId the team's number this season.
 * @param standings the league table page.
 * @param players the team's stats page.
 */
internal fun digitalShiftTeamStats(teamId: Long, season: String?, standings: String, players: String): TeamStats {
    val link = Regex("""/team/$teamId\b""")
    val standing = tables(standings, "standings").flatMap { it.rows }.firstOrNull { link.containsMatchIn(it.html) }
    fun lines(cssClass: String, stats: (HtmlRow) -> StatLine): List<PlayerLine> {
        val rows = tables(players, cssClass).firstOrNull()?.rows.orEmpty()
        return rows.mapIndexedNotNull { index, row ->
            val (id, name) = PERSON.find(row.html)?.destructured ?: return@mapIndexedNotNull null
            // A player who changed teams has the whole season here, then a row for each team.
            val forTeam = rows.drop(index + 1).takeWhile { PERSON.find(it.html) == null }
                .firstOrNull { link.containsMatchIn(it.html) }
            PlayerLine(
                player = PlayerRef(id.toLongOrNull(), firstNameFirst(name.unescapeHtml())),
                number = row["#"],
                position = row["Pos"],
                stats = stats(forTeam ?: row),
            )
        }
    }
    return TeamStats(
        season = season?.let(::shortSeason),
        record = standing?.let { s ->
            listOf(s["W"], s["L"], s["OT"]).takeIf { parts -> parts.all { it != null } }?.joinToString("-")
        },
        stats = statLine(
            StatType.GAMES_PLAYED to standing?.number("GP"),
            StatType.POINTS to standing?.number("Pts"),
            StatType.POINT_PERCENTAGE to standing?.number("W%"),
            StatType.GOALS_FOR to standing?.number("GF"),
            StatType.GOALS_AGAINST to standing?.number("GA"),
            StatType.GOAL_DIFFERENTIAL to standing?.number("Diff"),
            StatType.PENALTY_MINUTES to standing?.number("PIM"),
        ),
        // "8 &hyphen; 1 &hyphen; 1"
        lastTenRecord = standing?.get("L10")?.let { Regex("""\d+""").findAll(it).joinToString("-") { n -> n.value } }
            ?.takeIf { it.isNotEmpty() },
        skaters = lines("team_players") { it.skaterLine() }.bySkaterRank(),
        // Backups are listed before they play.
        goalies = lines("team_goalies") { it.goalieLine() }
            .filter { (it.stats[StatType.GAMES_PLAYED] ?: 0.0) > 0 }
            .byGamesPlayed(),
    )
}

private fun HtmlRow.skaterLine(): StatLine = statLine(
    StatType.GAMES_PLAYED to number("GP"),
    StatType.GOALS to number("G"),
    StatType.ASSISTS to number("A"),
    StatType.POINTS to number("Pts"),
    StatType.PLUS_MINUS to number("+/-"),
    StatType.PENALTY_MINUTES to number("PIM"),
    StatType.POWER_PLAY_GOALS to number("PPG"),
    StatType.SHORTHANDED_GOALS to number("SHG"),
    StatType.GAME_WINNING_GOALS to number("GWG"),
    StatType.SHOTS to number("SOG"),
)

private fun HtmlRow.goalieLine(): StatLine = statLine(
    StatType.GAMES_PLAYED to number("GP"),
    StatType.WINS to number("W"),
    StatType.LOSSES to number("L"),
    StatType.OVERTIME_LOSSES to number("OTL"),
    StatType.GOALS_AGAINST_AVERAGE to number("GAA"),
    StatType.SAVE_PERCENTAGE to number("Sv%"),
    StatType.SHUTOUTS to number("SO"),
    StatType.SHOTS_AGAINST to number("SA"),
    StatType.SAVES to number("Sv"),
    StatType.GOALS_AGAINST to number("GA"),
    StatType.SECONDS_PLAYED to minutesToSeconds(this["MP"]),
)

private val HEADER = Regex("""<header class="hero player.*?</header>""", RegexOption.DOT_MATCHES_ALL)
private val NAME = Regex("""<h1 class="title">([^<]*)</h1>""")
private val SUBTITLE = Regex("""<div class="subtitle">([^<]*)</div>""")
private val PHOTO = Regex("""<div class="photo"><img src="(https://[^"]+)"""")
private val TEAM = Regex("""aria-label="([^"]*) team page"""")
private val DETAIL = Regex("""<strong>([^<:]+):</strong>(?:\s|&nbsp;)*<span>([^<]*)</span>""")
private val LONG_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)

/** A player's page, or null if there is no player on it. */
internal fun digitalShiftPlayerStats(page: String): PlayerStats? {
    val header = HEADER.find(page)?.value ?: return null
    val name = NAME.find(header)?.groupValues?.get(1)?.unescapeHtml()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    // "#22 Forward"
    val subtitle = SUBTITLE.find(header)?.groupValues?.get(1)?.trim().orEmpty()
    val number = subtitle.takeIf { it.startsWith("#") }?.drop(1)?.substringBefore(' ')
    val position = if (number != null) subtitle.substringAfter(' ', "") else subtitle
    val goalie = position.startsWith("Goal", ignoreCase = true)
    val details = DETAIL.findAll(page).associate { it.groupValues[1].trim() to it.groupValues[2].unescapeHtml().trim() }
    fun history(type: String): SeasonHistory {
        val rows = tables(page, if (goalie) "career_goalies" else "career_players")
            .firstOrNull { type in it.attributes }?.rows.orEmpty()
        fun line(row: HtmlRow) = if (goalie) row.goalieLine() else row.skaterLine()
        val (seasons, totals) = rows.partition { it["Season"] != null }
        return SeasonHistory(
            seasons = seasons.map { SeasonLine(shortSeason(it["Season"].orEmpty()), it["Team"], line(it)) },
            total = totals.firstOrNull()?.let(::line).orEmpty(),
        )
    }
    val regular = history("Regular")
    val latest = regular.seasons.firstOrNull()?.season
    return PlayerStats(
        name = name,
        number = number,
        position = position.takeIf { it.isNotBlank() },
        headshotUrl = PHOTO.find(header)?.groupValues?.get(1)?.unescapeHtml(),
        teamName = TEAM.find(header)?.groupValues?.get(1)?.unescapeHtml(),
        isGoalie = goalie,
        bio = PlayerBio(
            birthDate = (details["Birthdate"] ?: details["Birthday"])?.toLongDateOrNull(),
            birthplace = details["Hometown"]?.takeIf { it.isNotEmpty() },
            height = details["Height"]?.replace("' ", "'")?.takeIf { it.isNotEmpty() },
            weight = details["Weight"]?.replace("lbs", "lb")?.takeIf { it.isNotEmpty() },
            hand = (details["Catches"] ?: details["Shoots"])?.takeIf { it.isNotEmpty() },
        ),
        season = latest,
        current = regular.seasons.filter { it.season == latest }.map { it.stats }.combined(),
        recentGames = tables(page, if (goalie) "game_logs_goalies" else "game_logs_players").firstOrNull()?.rows.orEmpty()
            .filter { !goalie || minutesToSeconds(it["MP"]) != 0 }
            .map { it.gameLine(goalie) }
            .take(RECENT_GAMES),
        regularSeasons = regular,
        playoffs = history("Playoff"),
    )
}

private fun HtmlRow.gameLine(goalie: Boolean) = GameLine(
    date = this["Date"]?.toLongDateOrNull(),
    matchup = this["Game"].orEmpty(),
    decision = this["DEC"],
    stats = if (goalie) {
        statLine(
            StatType.SHOTS_AGAINST to number("SA"),
            StatType.GOALS_AGAINST to number("GA"),
            StatType.SAVE_PERCENTAGE to number("Sv%"),
            StatType.TIME_ON_ICE to minutesToSeconds(this["MP"]),
        )
    } else {
        skaterLine()
    },
)

/** "November 28, 2026" */
private fun String.toLongDateOrNull(): LocalDate? = runCatching { LocalDate.parse(trim(), LONG_DATE) }.getOrNull()
