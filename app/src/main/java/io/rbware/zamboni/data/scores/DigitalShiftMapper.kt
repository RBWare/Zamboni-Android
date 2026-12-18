package io.rbware.zamboni.data.scores

import io.rbware.zamboni.data.model.Decision
import io.rbware.zamboni.data.model.Game
import io.rbware.zamboni.data.model.GameDetails
import io.rbware.zamboni.data.model.GameStatus
import io.rbware.zamboni.data.model.Goal
import io.rbware.zamboni.data.model.GoalPlayer
import io.rbware.zamboni.data.model.GoalStrength
import io.rbware.zamboni.data.model.StatValue
import io.rbware.zamboni.data.model.Team
import io.rbware.zamboni.data.model.TeamLogo
import io.rbware.zamboni.data.model.TeamSide
import io.rbware.zamboni.data.model.TeamStat
import io.rbware.zamboni.data.model.TeamStatType
import io.rbware.zamboni.data.remote.DigitalShiftApi
import io.rbware.zamboni.data.remote.DigitalShiftClockDto
import io.rbware.zamboni.data.remote.DigitalShiftGameDto
import io.rbware.zamboni.data.remote.DigitalShiftScheduleResponse
import io.rbware.zamboni.data.remote.DigitalShiftSeasonDto
import java.time.Duration as JavaDuration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Locale
import kotlin.time.Duration

/*
 * Converts DigitalShift website responses into app models for one DigitalShiftLeague (FPHL).
 */

private val SEASON_YEARS = Regex("""(\d{4})[-/](\d{4})""")
private val PLAYOFF_YEAR = Regex("""Playoffs (\d{4})""")

/**
 * Seasons whose games may fall on [date]. Seasons come without dates, so this goes by the years
 * in their names; a season named any other way is skipped.
 */
fun List<DigitalShiftSeasonDto>.coveringDate(date: LocalDate): List<DigitalShiftSeasonDto> = filter { season ->
    val years = SEASON_YEARS.find(season.name)
    val playoffs = PLAYOFF_YEAR.find(season.name)
    when {
        years != null -> {
            val (start, end) = years.destructured
            date >= LocalDate.of(start.toInt(), 8, 1) && date < LocalDate.of(end.toInt(), 8, 1)
        }
        playoffs != null -> date.year == playoffs.groupValues[1].toInt() && date.monthValue in 3..7
        else -> false
    }
}

/** The response's games, from its JSON or from the data in its page part. */
internal fun DigitalShiftScheduleResponse.games(): List<DigitalShiftGameDto> {
    schedule?.let { return it }
    val attribute = content?.substringAfter("ctrl.schedule=", "")?.substringBefore('"').orEmpty()
    val json = attribute.unescapeHtml().jsonAt(0) ?: return emptyList()
    return DigitalShiftApi.json.decodeFromString(json)
}

/** Null for entries that aren't games, and games without a time or teams yet. */
fun DigitalShiftGameDto.toGame(league: DigitalShiftLeague, seasonId: Long, clock: GameStatus.Live? = null): Game? {
    if (type != "game") return null
    val id = gameId ?: return null
    val start = startTime?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() } ?: return null
    val status = digitalShiftStatus(clock)
    val started = status is GameStatus.Live || status is GameStatus.Final
    return Game(
        id = league.gameId(seasonId, id),
        league = league.league,
        startTime = start,
        status = status,
        away = league.team(awayCode, awayName, awayLogo) ?: return null,
        home = league.team(homeCode, homeName, homeLogo) ?: return null,
        awayScore = if (started) awayScore else null,
        homeScore = if (started) homeScore else null,
        venue = facility?.takeIf { it.isNotBlank() },
    )
}

private fun DigitalShiftLeague.team(code: String?, name: String?, logos: Map<String, String?>?): Team? {
    if (code.isNullOrBlank() || name.isNullOrBlank()) return null
    val logo = logos?.let { it["200"] ?: it["full"] }
    return Team(
        id = teamId(code),
        name = name,
        abbreviation = code,
        league = league,
        logo = logo?.let { TeamLogo(light = it, dark = it) },
    )
}

/** @param clock the live state from the game's page, when it could be read (the schedule has none). */
internal fun DigitalShiftGameDto.digitalShiftStatus(clock: GameStatus.Live? = null): GameStatus = when (status) {
    "Final", "Forfeit" -> GameStatus.Final(
        when {
            shootout -> Decision.SHOOTOUT
            overtime -> Decision.OVERTIME
            else -> Decision.REGULATION
        },
    )
    "In Progress" -> clock ?: GameStatus.Live(period = null, clock = null)
    "Postponed" -> GameStatus.Postponed
    "Cancelled" -> GameStatus.Cancelled
    else -> GameStatus.Scheduled // "Not Started" and "Delayed".
}

private val GAME_CLOCK = Regex("""game-clock="(\{[^"]*\})"""")
private val PERIOD_LENGTHS = Regex("""period-lengths="([0-9.,\s]+)"""")
private val OVERTIME_LENGTH = Regex("""overtime-length="([0-9.]+)"""")
private val CLOCK_OVERTIME = Regex("""OT(\d*)""")

/** The live state from a game page's clock as of [now], or null if the page has no usable clock. */
internal fun parseGameClock(page: String, now: Instant): GameStatus.Live? {
    val json = GAME_CLOCK.find(page)?.groupValues?.get(1)?.unescapeHtml() ?: return null
    val dto = runCatching { DigitalShiftApi.json.decodeFromString<DigitalShiftClockDto>(json) }.getOrNull() ?: return null
    val period = dto.period?.let(::digitalShiftPeriod) ?: return null
    val minutes = if (period <= REGULATION_PERIODS) {
        PERIOD_LENGTHS.find(page)?.groupValues?.get(1)?.split(',')?.getOrNull(period - 1)?.trim()?.toDoubleOrNull() ?: 20.0
    } else {
        OVERTIME_LENGTH.find(page)?.groupValues?.get(1)?.toDoubleOrNull()
    }
    // The clock counts up from when it last started; the app shows time remaining.
    val sinceStart = if (dto.running) dto.startedAt?.let { secondsSince(it, now) } ?: 0.0 else 0.0
    val remaining = if (minutes != null && dto.time != null) {
        val length = minutes * 60
        (length - dto.time - sinceStart).coerceIn(0.0, length).toInt()
    } else {
        null
    }
    return GameStatus.Live(
        period = period,
        clock = remaining?.let { String.format(Locale.ROOT, "%d:%02d", it / 60, it % 60) },
        secondsRemaining = remaining,
        clockRunning = dto.running && remaining != null && remaining > 0,
        clockAsOf = now,
    )
}

private fun secondsSince(utc: String, now: Instant): Double? =
    runCatching { LocalDateTime.parse(utc.trim().replace(' ', 'T')).toInstant(ZoneOffset.UTC) }.getOrNull()
        ?.let { JavaDuration.between(it, now).toMillis() / 1000.0 }
        ?.coerceAtLeast(0.0)

/** "2" or "2nd" -> 2, "OT1" -> 4, "OT2" -> 5; null for a shootout or anything else. */
private fun digitalShiftPeriod(label: String): Int? {
    val text = label.trim()
    CLOCK_OVERTIME.matchEntire(text)?.let { return REGULATION_PERIODS + (it.groupValues[1].toIntOrNull() ?: 1) }
    return text.takeWhile(Char::isDigit).toIntOrNull()?.takeIf { it > 0 }
}

/** @param boxscore the game's summary page, if the game has started and it could be loaded. */
fun DigitalShiftGameDto.toGameDetails(game: Game, boxscore: String?, suggestedRefresh: Duration?): GameDetails {
    val started = game.status is GameStatus.Live || game.status is GameStatus.Final
    return GameDetails(
        game = game,
        goals = if (started && boxscore != null && homeId != null) parseGoals(boxscore, homeId) else emptyList(),
        teamStats = if (started) teamStats() else emptyList(),
        suggestedRefresh = suggestedRefresh,
    )
}

private fun DigitalShiftGameDto.teamStats(): List<TeamStat> = buildList {
    fun add(type: TeamStatType, away: Int?, home: Int?) {
        if (away != null && home != null) {
            add(TeamStat(type, StatValue.Number(away.toDouble()), StatValue.Number(home.toDouble())))
        }
    }
    add(TeamStatType.SHOTS_ON_GOAL, awayShots, homeShots)
    add(TeamStatType.PENALTY_MINUTES, awayPenaltyMinutes, homePenaltyMinutes)
}

/*
 * One goal in the summary page's "Scoring Summary" table, as cells:
 * 2nd | 00:58 | Ev (EN) | team link | #94 scorer (#11 assist, #93 assist) | 0 - 1 FRF
 */
private val GOAL_ROW = Regex(
    """<tr>\s*<td class="center">\s*([^<]*?)\s*</td>\s*<td class="center">\s*(\d+:\d\d)\s*</td>\s*""" +
        """<td class="center">(.*?)</td>\s*<td>(.*?)</td>\s*<td>(.*?)</td>""",
    RegexOption.DOT_MATCHES_ALL,
)
private val TEAM_LINK = Regex("""/team/(\d+)""")
private val PLAYER_LINK = Regex("""(?:#(\d+)\s*)?<a class="person-inline" href="[^"]*/player/(\d+)"[^>]*>([^<]*)</a>""")

/** Both teams' goals in the order scored, with the running score. Shootout goals aren't included. */
internal fun parseGoals(boxscore: String, homeId: Long): List<Goal> {
    val table = boxscore.substringAfter("Scoring Summary</h3>", "").substringBefore("<h3")
    var away = 0
    var home = 0
    // The page may repeat the table for another screen size.
    return GOAL_ROW.findAll(table).distinctBy { it.value }.mapIndexedNotNull { index, row ->
        val (periodLabel, time, strength, team, players) = row.destructured
        val period = digitalShiftPeriod(periodLabel) ?: return@mapIndexedNotNull null
        val teamId = TEAM_LINK.find(team)?.groupValues?.get(1)?.toLongOrNull() ?: return@mapIndexedNotNull null
        val people = PLAYER_LINK.findAll(players).map { player ->
            val (number, id, name) = player.destructured
            GoalPlayer(
                id = id.toLongOrNull() ?: 0L,
                name = firstNameFirst(name.unescapeHtml()),
                number = number.toIntOrNull(),
                headshotUrl = null,
                seasonTotal = null,
            )
        }.toList()
        val side = if (teamId == homeId) TeamSide.HOME else TeamSide.AWAY
        if (side == TeamSide.HOME) home++ else away++
        Goal(
            id = index.toLong(),
            side = side,
            period = period,
            isOvertime = period > REGULATION_PERIODS,
            timeInPeriod = time.removePrefix("0"),
            awayScore = away,
            homeScore = home,
            strength = when {
                "Power Play" in strength -> GoalStrength.POWER_PLAY
                "Short Handed" in strength -> GoalStrength.SHORTHANDED
                else -> GoalStrength.EVEN
            },
            emptyNet = "Empty net" in strength,
            scorer = people.firstOrNull() ?: GoalPlayer(0L, "", null, null, null),
            assists = people.drop(1),
        )
    }.toList()
}

/** "Acosta, Khristian" -> "Khristian Acosta". */
internal fun firstNameFirst(name: String): String {
    val parts = name.split(',', limit = 2).map { it.trim() }
    return if (parts.size == 2) "${parts[1]} ${parts[0]}" else name.trim()
}

private const val REGULATION_PERIODS = 3
