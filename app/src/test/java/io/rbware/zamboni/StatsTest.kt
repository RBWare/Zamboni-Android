package io.rbware.zamboni

import io.rbware.zamboni.data.leagues.Leagues
import io.rbware.zamboni.data.model.Decision
import io.rbware.zamboni.data.model.Game
import io.rbware.zamboni.data.model.GameStatus
import io.rbware.zamboni.data.model.PlayerRef
import io.rbware.zamboni.data.model.StatType
import io.rbware.zamboni.data.model.Team
import io.rbware.zamboni.data.remote.DigitalShiftApi
import io.rbware.zamboni.data.remote.DigitalShiftPartial
import io.rbware.zamboni.data.remote.GamesheetApi
import io.rbware.zamboni.data.remote.GamesheetDivisionStandingsDto
import io.rbware.zamboni.data.remote.GamesheetPlayerDto
import io.rbware.zamboni.data.remote.GamesheetResponse
import io.rbware.zamboni.data.remote.HockeyTechPlayerResponse
import io.rbware.zamboni.data.remote.HockeyTechTable
import io.rbware.zamboni.data.remote.NhlApi
import io.rbware.zamboni.data.remote.NhlPlayerResponse
import io.rbware.zamboni.data.remote.decodeHockeyTech
import io.rbware.zamboni.data.stats.combined
import io.rbware.zamboni.data.stats.digitalShiftPlayerStats
import io.rbware.zamboni.data.stats.digitalShiftTeamStats
import io.rbware.zamboni.data.stats.gamesheetTeamStats
import io.rbware.zamboni.data.stats.hockeyTechTeamStats
import io.rbware.zamboni.data.stats.nhlTeamStats
import io.rbware.zamboni.data.stats.shortSeason
import io.rbware.zamboni.data.stats.statLine
import io.rbware.zamboni.data.stats.teamStatsFromResults
import io.rbware.zamboni.data.stats.toPlayerStats
import io.rbware.zamboni.ui.stats.StatTableRow
import io.rbware.zamboni.ui.stats.formatStat
import io.rbware.zamboni.ui.stats.sortRows
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

/** Parses real statistics responses of every league (December 2026) from src/test/resources. */
class StatsTest {
    private fun text(name: String) = checkNotNull(javaClass.classLoader?.getResource(name)).readText()
    private inline fun <reified T> hockeyTech(name: String): T = text(name).toResponseBody().decodeHockeyTech()
    private fun table(name: String) = hockeyTech<List<HockeyTechTable>>(name)
    private fun page(name: String) = DigitalShiftApi.json.decodeFromString<DigitalShiftPartial>(text(name)).content

    @Test
    fun nhlTeam() {
        val stats = nhlTeamStats(
            "nhl-dal",
            NhlApi.json.decodeFromString(text("nhl_standings_stats.json")),
            NhlApi.json.decodeFromString(text("nhl_club_stats.json")),
        )
        assertEquals("2026-27", stats.season)
        assertEquals("20-11-2", stats.record)
        assertEquals("12-7-0", stats.homeRecord)
        assertEquals(42.0, stats.stats[StatType.POINTS])
        val benn = stats.skaters.first { it.player.name == "Jamie Benn" }
        assertEquals(8473994L, benn.player.id)
        assertEquals("LW", benn.position)
        assertEquals(759.0, benn.stats.getValue(StatType.TIME_ON_ICE), 0.1)
        assertTrue(stats.goalies.isNotEmpty())
    }

    @Test
    fun nhlPlayers() {
        val skater = NhlApi.json.decodeFromString<NhlPlayerResponse>(text("nhl_stats_player.json")).toPlayerStats()
        assertEquals("Connor McDavid", skater.name)
        assertFalse(skater.isGoalie)
        assertEquals("2026-27", skater.season)
        assertEquals(78.0, skater.current[StatType.POINTS])
        assertEquals("6'2\"", skater.bio.height)
        assertEquals("vs DAL", skater.recentGames.first().matchup)
        // NHL seasons only, newest first, and they add up to the total.
        assertEquals("2026-27", skater.regularSeasons.seasons.first().season)
        assertEquals(1298.0, skater.regularSeasons.seasons.sumOf { it.stats.getValue(StatType.POINTS) }, 0.0)
        assertEquals(1298.0, skater.regularSeasons.total[StatType.POINTS])

        val goalie = NhlApi.json.decodeFromString<NhlPlayerResponse>(text("nhl_stats_goalie.json")).toPlayerStats()
        assertTrue(goalie.isGoalie)
        assertEquals(18.0, goalie.current[StatType.WINS])
        assertEquals(588.0, goalie.current[StatType.SHOTS_AGAINST])
        assertEquals("L", goalie.recentGames.first().decision)
    }

    @Test
    fun hockeyTechTeams() {
        fun team(league: String, code: String, shootoutLosses: Boolean) = hockeyTechTeamStats(
            code, "2026-27 Regular Season", shootoutLosses,
            table("${league}_stats_teams.json"), table("${league}_stats_special.json"),
            table("${league}_stats_skaters.json"), table("${league}_stats_goalies.json"),
        )
        val echl = team("echl", "RC", shootoutLosses = true)
        assertEquals("2026-27", echl.season)
        assertEquals("15-10-0-0", echl.record)
        assertEquals("5-5-0-0", echl.lastTenRecord)
        assertEquals(0.184, echl.stats.getValue(StatType.POWER_PLAY_PERCENTAGE), 1e-9)
        assertEquals(19.0, echl.stats[StatType.GOAL_DIFFERENTIAL])
        assertEquals(PlayerRef(5546, "Logan Nelson"), echl.skaters.first().player)
        assertEquals(11.0 / 80, echl.skaters.first().stats.getValue(StatType.SHOOTING_PERCENTAGE), 1e-9)
        assertEquals(245.0, echl.goalies.first { it.player.name == "Arsenii Sergeev" }.stats[StatType.SAVES])

        // No wins column, and one for all extra-time losses.
        val sphl = team("sphl", "ATH", shootoutLosses = false)
        assertEquals("5-11-3", sphl.record)
        assertEquals("1-7-2", sphl.lastTenRecord)
        assertTrue(sphl.skaters.none { it.position == "G" })
    }

    @Test
    fun hockeyTechPlayers() {
        val skater = hockeyTech<HockeyTechPlayerResponse>("echl_player_skater.json").toPlayerStats()
        assertEquals("Logan Nelson", skater.name)
        assertEquals("28", skater.number)
        assertEquals(LocalDate.of(1993, 9, 9), skater.bio.birthDate)
        assertEquals("6'1\"", skater.bio.height)
        assertEquals("2026-27", skater.season)
        assertEquals(23.0, skater.current[StatType.POINTS])
        assertEquals(18, skater.regularSeasons.seasons.size)
        assertEquals(652.0, skater.regularSeasons.total[StatType.GAMES_PLAYED])
        assertEquals(5, skater.playoffs.seasons.size)
        assertEquals(LocalDate.of(2026, 12, 16), skater.recentGames.first().date)
        assertEquals(3.0, skater.recentGames.first().stats[StatType.PLUS_MINUS])

        val goalie = hockeyTech<HockeyTechPlayerResponse>("echl_player_goalie.json").toPlayerStats()
        assertTrue(goalie.isGoalie)
        assertEquals(0.95, goalie.current.getValue(StatType.SAVE_PERCENTAGE), 1e-9)
        assertEquals(1.87, goalie.current.getValue(StatType.GOALS_AGAINST_AVERAGE), 1e-9)
        assertEquals("W", goalie.recentGames.first().decision)
        assertTrue(goalie.playoffs.seasons.isEmpty())
    }

    @Test
    fun digitalShiftTeam() {
        val stats = digitalShiftTeamStats(684207, "FPHL 2026-2027", page("fphl_standings.json"), page("fphl_team_stats.json"))
        assertEquals("2026-27", stats.season)
        assertEquals("16-2-1", stats.record)
        assertEquals("8-1-1", stats.lastTenRecord)
        assertEquals(65.0, stats.stats[StatType.GOAL_DIFFERENTIAL])
        // The page has each table twice, and extra rows splitting traded players' seasons by team.
        assertEquals(17, stats.skaters.size)
        val first = stats.skaters.first()
        assertEquals(PlayerRef(3507446, "James Spaargaren"), first.player)
        assertEquals("51", first.number)
        assertEquals(-5.0, first.stats[StatType.PLUS_MINUS])
        assertEquals(listOf("Christopher O'Shaughnessy", "Logan Gorbitz"), stats.goalies.map { it.player.name })
        assertEquals(0.868, stats.goalies.first().stats.getValue(StatType.SAVE_PERCENTAGE), 1e-9)

        // A traded player's line is only what they did for this team.
        val oceanside = digitalShiftTeamStats(684287, null, page("fphl_standings.json"), page("fphl_team_stats.json"))
        val traded = oceanside.skaters.first { it.player.id == 1007633L }
        assertEquals("Marquis Grant-Mentis", traded.player.name)
        assertEquals(12.0, traded.stats[StatType.GAMES_PLAYED])
    }

    @Test
    fun digitalShiftPlayers() {
        val skater = checkNotNull(digitalShiftPlayerStats(page("fphl_player_skater.json")))
        assertEquals("Kylow Monkman", skater.name)
        assertEquals("22", skater.number)
        assertEquals("Forward", skater.position)
        assertEquals("Minnesota Northern Lights", skater.teamName)
        assertEquals(LocalDate.of(2004, 8, 10), skater.bio.birthDate)
        assertEquals("6'2\"", skater.bio.height)
        assertEquals("2026-27", skater.season)
        assertEquals(16.0, skater.current[StatType.POINTS])
        assertEquals(listOf("2026-27", "2025-26"), skater.regularSeasons.seasons.map { it.season })
        assertEquals(14.0, skater.regularSeasons.total[StatType.GAMES_PLAYED])
        assertEquals(LocalDate.of(2026, 11, 28), skater.recentGames.first().date)

        val goalie = checkNotNull(digitalShiftPlayerStats(page("fphl_player_goalie.json")))
        assertTrue(goalie.isGoalie)
        assertEquals(505.0, goalie.current[StatType.SAVES])
        assertEquals("L", goalie.recentGames.first().decision)

        assertNull(digitalShiftPlayerStats("<p>No player</p>"))
    }

    @Test
    fun gamesheet() {
        val standings = GamesheetApi.json
            .decodeFromString<GamesheetResponse<List<GamesheetDivisionStandingsDto>>>(text("gamesheet_standings.json")).data.orEmpty()
        val skaters = GamesheetApi.json
            .decodeFromString<GamesheetResponse<List<GamesheetPlayerDto>>>(text("gamesheet_players.json")).data.orEmpty()
        val goalies = GamesheetApi.json
            .decodeFromString<GamesheetResponse<List<GamesheetPlayerDto>>>(text("gamesheet_goalies.json")).data.orEmpty()
        val team = gamesheetTeamStats(523289, "2026-27 NAHL", standings, skaters, emptyList())
        assertEquals("17-7-1-2", team.record)
        assertEquals("10-2-1-2", team.roadRecord)
        assertEquals(0.1978, team.stats.getValue(StatType.POWER_PLAY_PERCENTAGE), 1e-9)
        assertEquals("Logan Poulin", team.skaters.first().player.name)
        assertEquals("42", team.skaters.first().number)
        assertEquals("F", team.skaters.first().position)

        val player = skaters.first().toPlayerStats("2026-27 NAHL", goalie = false, teamId = 523289)
        assertEquals("Northeast Generals", player.teamName)
        assertEquals(41.0, player.current[StatType.POINTS])
        assertEquals("5'11\"", player.bio.height)

        val goalie = goalies.first { it.id == 8387900L }.toPlayerStats("2026-27 NAHL", goalie = true, teamId = null)
        assertEquals(3.0, goalie.current[StatType.OVERTIME_LOSSES])
        assertEquals(387.0, goalie.current[StatType.SAVES])
    }

    @Test
    fun recordFromResults() {
        val a = Team("lnah-1", "A", "A", Leagues.LNAH)
        val b = Team("lnah-2", "B", "B", Leagues.LNAH)
        fun game(n: Int, away: Team, home: Team, score: Pair<Int, Int>?, decision: Decision = Decision.REGULATION) = Game(
            id = "lnah-$n", league = Leagues.LNAH, startTime = Instant.ofEpochSecond(n * 86_400L),
            status = if (score == null) GameStatus.Scheduled else GameStatus.Final(decision),
            away = away, home = home, awayScore = score?.first, homeScore = score?.second, venue = null,
        )
        val games = listOf(game(1, a, b, 4 to 1), game(2, b, a, 3 to 2, Decision.SHOOTOUT), game(3, a, b, 0 to 2), game(4, a, b, null))
        val stats = checkNotNull(teamStatsFromResults("lnah-1", games))
        assertEquals("1-1-1", stats.record)
        assertEquals("0-0-1", stats.homeRecord)
        assertEquals("1-1-0", stats.roadRecord)
        assertEquals(6.0, stats.stats[StatType.GOALS_FOR])
        assertEquals(0.0, stats.stats[StatType.GOAL_DIFFERENTIAL])
        assertNull(teamStatsFromResults("lnah-9", games))
    }

    @Test
    fun combinesASeasonWithSeveralTeams() {
        fun line(minutes: Int, against: Int, shots: Int) = statLine(
            StatType.GAMES_PLAYED to minutes / 60, StatType.SECONDS_PLAYED to minutes * 60,
            StatType.GOALS_AGAINST to against, StatType.SHOTS_AGAINST to shots, StatType.SAVES to shots - against,
        )
        val total = listOf(line(60, 2, 20), line(180, 6, 80)).combined()
        assertEquals(4.0, total[StatType.GAMES_PLAYED])
        assertEquals(2.0, total.getValue(StatType.GOALS_AGAINST_AVERAGE), 1e-9)
        assertEquals(0.92, total.getValue(StatType.SAVE_PERCENTAGE), 1e-9)
    }

    @Test
    fun seasonsAndFormats() {
        assertEquals("2026-27", shortSeason("FPHL 2026-2027"))
        assertEquals("2017-18", shortSeason("FHL 2017/2018"))
        assertEquals("2026 Kelly Cup Playoffs", shortSeason("2026 Kelly Cup Playoffs"))
        fun f(type: StatType, value: Double) = formatStat(type, value, Locale.US)
        assertEquals("+12", f(StatType.PLUS_MINUS, 12.0))
        assertEquals(".920", f(StatType.SAVE_PERCENTAGE, 0.92))
        assertEquals("1.000", f(StatType.SAVE_PERCENTAGE, 1.0))
        assertEquals("23.7%", f(StatType.POWER_PLAY_PERCENTAGE, 0.237))
        assertEquals("21:57", f(StatType.TIME_ON_ICE, 1317.0))
    }

    @Test
    fun sortsBestFirst() {
        fun row(name: String, vararg stats: Pair<StatType, Number?>) = StatTableRow(name, null, statLine(*stats))
        val rows = listOf(
            row("a", StatType.GOALS_AGAINST_AVERAGE to 3.1),
            row("b"),
            row("c", StatType.GOALS_AGAINST_AVERAGE to 2.1),
        )
        fun order(by: StatType?, reversed: Boolean) = sortRows(rows, by, reversed).joinToString("") { it.title }
        assertEquals("abc", order(null, false))
        assertEquals("cab", order(StatType.GOALS_AGAINST_AVERAGE, false))
        assertEquals("acb", order(StatType.GOALS_AGAINST_AVERAGE, true))
    }
}
