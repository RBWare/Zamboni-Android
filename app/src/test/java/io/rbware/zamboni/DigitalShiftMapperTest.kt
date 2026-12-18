package io.rbware.zamboni

import io.rbware.zamboni.data.leagues.Leagues
import io.rbware.zamboni.data.model.Decision
import io.rbware.zamboni.data.model.GameStatus
import io.rbware.zamboni.data.model.GoalStrength
import io.rbware.zamboni.data.model.TeamSide
import io.rbware.zamboni.data.model.shotsOnGoal
import io.rbware.zamboni.data.remote.DigitalShiftApi
import io.rbware.zamboni.data.remote.DigitalShiftFiltersResponse
import io.rbware.zamboni.data.remote.DigitalShiftPartial
import io.rbware.zamboni.data.remote.DigitalShiftScheduleResponse
import io.rbware.zamboni.data.scores.DigitalShiftLeague
import io.rbware.zamboni.data.scores.coveringDate
import io.rbware.zamboni.data.scores.games
import io.rbware.zamboni.data.scores.parseGameClock
import io.rbware.zamboni.data.scores.parseGoals
import io.rbware.zamboni.data.scores.seasonRecords
import io.rbware.zamboni.data.scores.toGame
import io.rbware.zamboni.data.scores.toGameDetails
import io.rbware.zamboni.data.scores.withRecords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/** Parses real web.api.digitalshift.ca responses (FPHL, December 2026) from src/test/resources. */
class DigitalShiftMapperTest {
    private val fphl = DigitalShiftLeague.FPHL

    private inline fun <reified T> load(name: String): T =
        DigitalShiftApi.json.decodeFromString(checkNotNull(javaClass.classLoader?.getResource(name)).readText())

    private val dtos = load<DigitalShiftScheduleResponse>("fphl_schedule.json").games().associateBy { it.gameId }

    private fun game(id: Long) = checkNotNull(dtos.getValue(id).toGame(fphl, SEASON))

    @Test
    fun schedule_finalGame() {
        val game = game(1309084)
        assertEquals("fphl-10958-1309084", game.id)
        assertEquals(Leagues.FPHL, game.league)
        assertEquals(GameStatus.Final(Decision.REGULATION), game.status)
        assertEquals("fphl-ocs", game.away.id)
        assertEquals("Oceanside Shock", game.away.name)
        assertEquals("fphl-frf", game.home.id)
        assertEquals("FRF", game.home.abbreviation)
        assertEquals(2, game.awayScore)
        assertEquals(7, game.homeScore)
        assertEquals("Selland Arena", game.venue)
        assertEquals(Instant.parse("2026-10-10T02:05:00Z"), game.startTime)
        assertTrue(game.home.logo!!.light.endsWith("-200.png"))
    }

    @Test
    fun schedule_statuses() {
        val upcoming = game(1309250)
        assertEquals(GameStatus.Scheduled, upcoming.status)
        // The feed says 0-0 before the game.
        assertNull(upcoming.awayScore)
        assertEquals(1, dtos.values.count { it.toGame(fphl, SEASON)?.status == GameStatus.Postponed })
        assertEquals(1, dtos.values.count { it.toGame(fphl, SEASON)?.status == GameStatus.Final(Decision.SHOOTOUT) })
        val live = dtos.getValue(1309250).copy(status = "In Progress")
        assertEquals(GameStatus.Live(period = null, clock = null), live.toGame(fphl, SEASON)?.status)
        assertNull(dtos.getValue(1309250).copy(startTime = null).toGame(fphl, SEASON))
        assertNull(dtos.getValue(1309250).copy(type = "practice").toGame(fphl, SEASON))
    }

    @Test
    fun firstPage_hasItsGamesInsideHtml() {
        assertEquals(listOf("g-1309084"), load<DigitalShiftScheduleResponse>("fphl_schedule_page.json").games().map { it.id })
        assertEquals(emptyList<Any>(), DigitalShiftScheduleResponse(content = "<p>Nothing</p>").games())
    }

    @Test
    fun seasons_byTheYearsInTheirNames() {
        val filter = checkNotNull(load<DigitalShiftFiltersResponse>("fphl_filters.json").season)
        assertEquals(SEASON, filter.selectedId)
        assertEquals(listOf(SEASON), filter.options.coveringDate(LocalDate.of(2026, 12, 18)).map { it.id })
        assertEquals(listOf(9071L), filter.options.coveringDate(LocalDate.of(2026, 4, 1)).map { it.id })
        assertEquals(listOf(746L), filter.options.coveringDate(LocalDate.of(2018, 1, 5)).map { it.id })
        assertTrue(723L in filter.options.coveringDate(LocalDate.of(2017, 4, 20)).map { it.id })
    }

    @Test
    fun goals_withStrengthsAndAssists() {
        val boxscore = load<DigitalShiftPartial>("fphl_boxscore_1383016.json").content
        val goals = parseGoals(boxscore, homeId = 684286)
        assertEquals(1, goals.count { it.side == TeamSide.AWAY })
        assertEquals(4, goals.count { it.side == TeamSide.HOME })
        assertEquals(1 to 4, goals.last().awayScore to goals.last().homeScore)
        assertTrue(goals.none { it.scorer.name.isBlank() || ',' in it.scorer.name || it.scorer.number == null })
        assertTrue(goals.all { it.assists!!.size <= 2 })
    }

    @Test
    fun goals_overtimeAndEmptyNet() {
        // Minnesota 7 at Oceanside 6, in overtime.
        val goals = parseGoals(load<DigitalShiftPartial>("fphl_boxscore_1309124.json").content, homeId = 684287)
        assertEquals(13, goals.size)
        val winner = goals.last()
        assertEquals(7 to 6, winner.awayScore to winner.homeScore)
        assertEquals(4, winner.period)
        assertTrue(winner.isOvertime)
        assertFalse(goals.first().isOvertime)
        assertTrue(goals.any { it.strength == GoalStrength.POWER_PLAY })
    }

    @Test
    fun details() {
        val dto = dtos.getValue(1383016)
        val details = dto.toGameDetails(game(1383016), load<DigitalShiftPartial>("fphl_boxscore_1383016.json").content, null)
        assertEquals(5, details.goals.size)
        assertEquals(dto.awayShots to dto.homeShots, details.shotsOnGoal)
        // Without the summary page, the rest still shows.
        assertEquals(emptyList<Any>(), dto.toGameDetails(game(1383016), null, null).goals)
    }

    /** Made up from how the website's script reads the clock; no live game was on to record. */
    @Test
    fun clock_countsDownFromWhenItStarted() {
        fun page(clock: String) =
            """<div game-clock="${clock.replace("\"", "&quot;")}" period-lengths="20,20,20" overtime-length="5" type="remaining"></div>"""

        val now = Instant.parse("2026-12-19T00:10:30Z")
        val running = parseGameClock(page("""{"period":"2","time":60,"running":true,"started_at":"2026-12-19 00:10:00"}"""), now)
        assertEquals(GameStatus.Live(2, "18:30", secondsRemaining = 1110, clockRunning = true, clockAsOf = now), running)
        val stopped = parseGameClock(page("""{"period":"OT1","time":"100","running":false,"started_at":null}"""), now)
        assertEquals(GameStatus.Live(4, "3:20", secondsRemaining = 200, clockAsOf = now), stopped)
        assertNull(parseGameClock("<div>Final</div>", now))
    }

    @Test
    fun records_countedFromTheSchedule() {
        val finals = listOf(game(1309084), game(1383016))
        val records = seasonRecords(finals + game(1309250))
        assertEquals("1-0-0", records["fphl-frf"])
        assertEquals("0-1-0", records["fphl-ocs"])
        assertNull(records["fphl-brb"])
        val overtime = finals.first().copy(status = GameStatus.Final(Decision.OVERTIME))
        assertEquals("0-0-1", seasonRecords(listOf(overtime))["fphl-ocs"])
        assertNull(finals.first().withRecords(records).homeRecord)
    }

    @Test
    fun gameIds() {
        assertEquals(10958L to 1309084L, fphl.parseGameId("fphl-10958-1309084"))
        assertTrue(fphl.ownsGameId("fphl-10958-1309084"))
        assertFalse(fphl.ownsGameId("fphl-1309084"))
        assertFalse(fphl.ownsGameId("nahl-10958-1309084"))
    }

    private companion object {
        const val SEASON = 10958L
    }
}
