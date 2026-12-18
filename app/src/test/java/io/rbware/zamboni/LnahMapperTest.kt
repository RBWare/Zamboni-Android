package io.rbware.zamboni

import io.rbware.zamboni.data.leagues.Leagues
import io.rbware.zamboni.data.model.Decision
import io.rbware.zamboni.data.model.GameStatus
import io.rbware.zamboni.data.remote.LnahGameDto
import io.rbware.zamboni.data.scores.isLnahGameId
import io.rbware.zamboni.data.scores.jsonAt
import io.rbware.zamboni.data.scores.lnahAbbreviation
import io.rbware.zamboni.data.scores.lnahStatus
import io.rbware.zamboni.data.scores.parseLnahGames
import io.rbware.zamboni.data.scores.parseLnahLogos
import io.rbware.zamboni.data.scores.unescapeHtml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.time.LocalDate

/** Parses a cut-down copy of lnah.com's schedule page (December 2026) from src/test/resources. */
class LnahMapperTest {
    private val page = checkNotNull(javaClass.classLoader?.getResource("lnah_horaire.html")).readText()
    private val logos = parseLnahLogos(page)
    private val games = parseLnahGames(page, logos).associateBy { it.game.id }

    @Test
    fun finalGame() {
        val (date, game) = games.getValue("lnah-1905023")
        assertEquals(LocalDate.of(2026, 10, 2), date)
        assertEquals(Leagues.LNAH, game.league)
        assertEquals("lnah-92924", game.away.id)
        assertEquals("Cool FM St-Georges", game.away.name)
        assertEquals("STG", game.away.abbreviation)
        assertEquals("lnah-173236", game.home.id)
        assertEquals("QUE", game.home.abbreviation)
        assertEquals(5, game.awayScore)
        assertEquals(3, game.homeScore)
        assertEquals(GameStatus.Final(Decision.REGULATION), game.status)
        assertEquals(Instant.parse("2026-10-03T00:00:00Z"), game.startTime)
        assertEquals("Complexe sportif l'Ancienne-Lorette", game.venue)
    }

    @Test
    fun overtimeShootoutAndUpcoming() {
        assertEquals(GameStatus.Final(Decision.OVERTIME), games.getValue("lnah-1905025").game.status)
        assertEquals(GameStatus.Final(Decision.SHOOTOUT), games.getValue("lnah-1905060").game.status)
        val upcoming = games.getValue("lnah-1905095").game
        assertEquals(GameStatus.Scheduled, upcoming.status)
        assertNull(upcoming.homeScore)
        // After the clocks went back.
        assertEquals(Instant.parse("2026-12-19T01:00:00Z"), upcoming.startTime)
    }

    @Test
    fun logosComeFromTheScoreboard() {
        assertEquals(2, logos.size)
        assertTrue(logos.values.all { it.startsWith("https://www.publicationsports.com/") })
        val upcoming = games.getValue("lnah-1905095").game
        assertEquals(logos["198682"], upcoming.away.logo?.light)
        // Two logos, each with its own team.
        assertEquals(2, logos.values.toSet().size)
    }

    @Test
    fun otherStatuses() {
        val game = LnahGameDto(gameId = "1", gameLocalId = "2", localTeamName = "A", gameVisitorId = "3", awayTeamName = "B")
        assertEquals(GameStatus.Live(period = 2, clock = null), game.copy(gameIsLive = "1", gameCurrentPeriod = "2").lnahStatus())
        assertEquals(GameStatus.Live(period = null, clock = null), game.copy(gameIsLive = "1", gameCurrentPeriod = "0").lnahStatus())
        assertEquals(GameStatus.Postponed, game.copy(gameStatus = "5").lnahStatus())
    }

    @Test
    fun emptyAndBrokenPages() {
        val empty = """x({"eventsInfo":[],"locationsInfo":[],"teamsInfo":[],"gamesInfo":[]}, 1)"""
        assertEquals(emptyList<Any>(), parseLnahGames(empty, emptyMap()))
        assertThrows(IOException::class.java) { parseLnahGames("<html>Maintenance</html>", emptyMap()) }
    }

    @Test
    fun helpers() {
        assertEquals("SOR", lnahAbbreviation("SOREL-TRACY"))
        assertEquals("""{"a":"}\\\"{","b":[1]}""", """x = {"a":"}\\\"{","b":[1]}; y""".jsonAt(4))
        assertNull("""{"a":1""".jsonAt(0))
        assertEquals("O'Brien & \"Co\"", "O&#39;Brien &amp; &quot;Co&quot;".unescapeHtml())
        assertEquals("&bogus; &#xFFFFFF;", "&bogus; &#xFFFFFF;".unescapeHtml())
        assertTrue(isLnahGameId("lnah-1905023"))
        assertFalse(isLnahGameId("nahl-1-2"))
    }
}
