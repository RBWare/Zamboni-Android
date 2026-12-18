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
import io.rbware.zamboni.data.remote.HockeyTechPlayerResponse
import io.rbware.zamboni.data.remote.HockeyTechTable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * Converts HockeyTech's statistics tables (AHL, ECHL, SPHL). Their columns differ a little by
 * league, and values may be strings or numbers.
 */

private fun JsonObject.text(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonObject.number(vararg keys: String): Double? = keys.firstNotNullOfOrNull { text(it)?.toDoubleOrNull() }

private fun JsonObject.count(vararg keys: String): Int? = number(*keys)?.toInt()

private fun List<HockeyTechTable>.rows(): List<JsonObject> = flatMap { it.sections }.flatMap { it.data }.map { it.row }

/** @param code the team's code in the tables. */
internal fun hockeyTechTeamStats(
    code: String,
    season: String,
    shootoutLossesInRecord: Boolean,
    standings: List<HockeyTechTable>,
    specialTeams: List<HockeyTechTable>,
    skaters: List<HockeyTechTable>,
    goalies: List<HockeyTechTable>,
): TeamStats {
    fun List<HockeyTechTable>.team() = rows().firstOrNull { it.text("team_code").equals(code, ignoreCase = true) }
    val standing = standings.team()
    val special = specialTeams.team()
    val goalsFor = standing?.count("goals_for")
    val goalsAgainst = standing?.count("goals_against")
    return TeamStats(
        season = shortSeason(season),
        record = standing?.record(shootoutLossesInRecord),
        stats = statLine(
            StatType.GAMES_PLAYED to standing?.number("games_played"),
            StatType.POINTS to standing?.number("points"),
            StatType.POINT_PERCENTAGE to standing?.number("percentage"),
            StatType.GOALS_FOR to goalsFor,
            StatType.GOALS_AGAINST to goalsAgainst,
            StatType.GOAL_DIFFERENTIAL to if (goalsFor != null && goalsAgainst != null) goalsFor - goalsAgainst else null,
            StatType.POWER_PLAY_PERCENTAGE to percentToFraction(special?.text("power_play_pct")),
            StatType.PENALTY_KILL_PERCENTAGE to percentToFraction(special?.text("penalty_kill_pct")),
            StatType.PENALTY_MINUTES to standing?.number("penalty_minutes"),
        ),
        lastTenRecord = standing?.lastTen(),
        // The skater list has the goalies too.
        skaters = skaters.rows().filter { it.text("position") != "G" }.mapNotNull { it.playerLine(it.skaterLine()) }.bySkaterRank(),
        goalies = goalies.rows().mapNotNull { it.playerLine(it.goalieLine()) }.byGamesPlayed(),
    )
}

/** The wins aren't listed for every league, but follow from the games played. */
private fun JsonObject.record(shootoutLossesInRecord: Boolean): String? {
    val losses = count("losses") ?: return null
    val shootoutLosses = count("shootout_losses") ?: 0
    // The SPHL has one number for both overtime and shootout losses.
    val overtimeLosses = count("ot_losses", "non_reg_losses") ?: 0
    val wins = count("wins") ?: ((count("games_played") ?: return null) - losses - overtimeLosses - shootoutLosses)
    return if (shootoutLossesInRecord) {
        "$wins-$losses-$overtimeLosses-$shootoutLosses"
    } else {
        "$wins-$losses-${overtimeLosses + shootoutLosses}"
    }
}

/**
 * Leagues that count extra-time results together (SPHL) list them as regulation wins, other wins,
 * other losses and regulation losses; it's put in the same order as the record.
 */
private fun JsonObject.lastTen(): String? {
    val record = text("past_10") ?: return null
    if ("non_reg_losses" !in this) return record
    val parts = record.split('-').mapNotNull { it.toIntOrNull() }
    if (parts.size != 4) return null
    val (wins, otherWins, otherLosses, losses) = parts
    return "${wins + otherWins}-$losses-$otherLosses"
}

private fun JsonObject.playerLine(stats: StatLine): PlayerLine? {
    val name = text("name") ?: return null
    return PlayerLine(PlayerRef(text("player_id")?.toLongOrNull(), name), number = null, position = text("position"), stats = stats)
}

private fun JsonObject.skaterLine(): StatLine = statLine(
    StatType.GAMES_PLAYED to number("games_played"),
    StatType.GOALS to number("goals"),
    StatType.ASSISTS to number("assists"),
    StatType.POINTS to number("points"),
    StatType.PLUS_MINUS to number("plus_minus", "plusminus"),
    StatType.PENALTY_MINUTES to number("penalty_minutes"),
    StatType.POWER_PLAY_GOALS to number("power_play_goals"),
    StatType.SHORTHANDED_GOALS to number("short_handed_goals"),
    StatType.GAME_WINNING_GOALS to number("game_winning_goals"),
    StatType.SHOTS to number("shots"),
)

private fun JsonObject.goalieLine(): StatLine {
    val shots = count("shots_against", "shots")
    val against = count("goals_against")
    val overtime = listOfNotNull(count("ot_losses"), count("shootout_losses"))
    return statLine(
        StatType.GAMES_PLAYED to number("games_played"),
        StatType.WINS to number("wins"),
        StatType.LOSSES to number("losses"),
        StatType.OVERTIME_LOSSES to if (overtime.isEmpty()) null else overtime.sum(),
        StatType.GOALS_AGAINST_AVERAGE to number("goals_against_average"),
        StatType.SAVE_PERCENTAGE to number("save_percentage", "savepct"),
        StatType.SHUTOUTS to number("shutouts"),
        StatType.SHOTS_AGAINST to shots,
        StatType.SAVES to (count("saves") ?: if (shots != null && against != null) shots - against else null),
        StatType.GOALS_AGAINST to against,
        StatType.SECONDS_PLAYED to minutesToSeconds(text("minutes_played")),
    )
}

internal fun HockeyTechPlayerResponse.toPlayerStats(): PlayerStats {
    val goalie = info.playerType == "goalie" || info.position == "G"
    fun line(row: JsonObject) = if (goalie) row.goalieLine() else row.skaterLine()
    fun history(title: String): SeasonHistory {
        val rows = careerStats.flatMap { it.sections }.filter { it.title == title }.flatMap { it.data }.map { it.row }
        return SeasonHistory(
            seasons = rows.filter { it.text("season_name") != "Total" }
                .map { SeasonLine(shortSeason(it.text("season_name").orEmpty()), it.text("team_name"), line(it)) },
            total = rows.firstOrNull { it.text("season_name") == "Total" }?.let(::line).orEmpty(),
        )
    }
    val regular = history("Regular Season")
    val latest = regular.seasons.firstOrNull()?.season
    return PlayerStats(
        name = listOfNotNull(info.firstName, info.lastName).joinToString(" ").trim(),
        number = info.jerseyNumber?.takeIf { it.isNotBlank() && it != "0" },
        position = info.position?.takeIf { it.isNotBlank() },
        headshotUrl = info.profileImage?.takeIf { it.startsWith("https://") },
        teamName = info.teamName?.takeIf { it.isNotBlank() },
        isGoalie = goalie,
        bio = PlayerBio(
            birthDate = info.birthDate.toDateOrNull(),
            birthplace = info.birthPlace?.trim(' ', ',')?.takeIf { it.isNotEmpty() },
            height = feetAndInches(info.height),
            weight = info.weight?.takeIf { (it.toIntOrNull() ?: 0) > 0 }?.let { "$it lb" },
            hand = (if (goalie) info.catches else info.shoots)?.takeIf { it.isNotBlank() },
        ),
        season = latest,
        current = regular.seasons.filter { it.season == latest }.map { it.stats }.combined(),
        recentGames = gameByGame.rows()
            .map { it.gameLine(goalie) }
            .sortedByDescending { it.date }
            .take(RECENT_GAMES),
        regularSeasons = regular,
        playoffs = history("Playoffs"),
    )
}

private fun JsonObject.gameLine(goalie: Boolean): GameLine {
    fun flag(key: String) = text(key) == "1"
    return GameLine(
        date = text("date_played").toDateOrNull(),
        matchup = text("game").orEmpty(),
        decision = when {
            flag("win") -> "W"
            flag("ot_loss") || flag("shootout_loss") -> "OTL"
            flag("loss") -> "L"
            else -> null
        },
        stats = if (goalie) {
            statLine(
                StatType.SHOTS_AGAINST to number("shots_against"),
                StatType.GOALS_AGAINST to number("goals_against"),
                StatType.SAVE_PERCENTAGE to number("svpct"),
                StatType.TIME_ON_ICE to minutesToSeconds(text("minutes")),
            )
        } else {
            skaterLine() - StatType.SHOOTING_PERCENTAGE
        },
    )
}

/** "6-1" -> 6'1" */
internal fun feetAndInches(height: String?): String? {
    val (feet, inches) = height?.split('-')?.map { it.trim().toIntOrNull() }?.takeIf { it.size == 2 } ?: return null
    return if (feet == null || inches == null || feet == 0) null else "$feet'$inches\""
}

internal const val RECENT_GAMES = 5
