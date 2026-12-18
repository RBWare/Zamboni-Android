package io.rbware.zamboni.data.leagues

import io.rbware.zamboni.data.model.League
import io.rbware.zamboni.data.model.LeagueCategory

/** Leagues the app knows about. IDs are stored in user preferences, so don't change them. */
object Leagues {
    val NHL = League(id = "nhl", shortName = "NHL", name = "National Hockey League", category = LeagueCategory.PROFESSIONAL)
    val AHL = League(id = "ahl", shortName = "AHL", name = "American Hockey League", category = LeagueCategory.PROFESSIONAL)
    val ECHL = League(id = "echl", shortName = "ECHL", name = "ECHL", category = LeagueCategory.PROFESSIONAL)
    val SPHL = League(
        id = "sphl",
        shortName = "SPHL",
        name = "Southern Professional Hockey League",
        category = LeagueCategory.PROFESSIONAL,
    )
    val FPHL = League(
        id = "fphl",
        shortName = "FPHL",
        name = "Federal Prospects Hockey League",
        category = LeagueCategory.PROFESSIONAL,
    )
    val LNAH = League(
        id = "lnah",
        shortName = "LNAH",
        name = "Ligue Nord-Américaine de Hockey",
        category = LeagueCategory.SEMI_PROFESSIONAL,
    )
    val NAHL = League(id = "nahl", shortName = "NAHL", name = "North American Hockey League", category = LeagueCategory.JUNIOR)

    /**
     * Every league, in display order (league picker, scores filter, team lists). A new league
     * goes here, with a scores source in AppContainer.
     */
    val all: List<League> = listOf(NHL, AHL, ECHL, SPHL, FPHL, LNAH, NAHL)

    /** [all] by level of play, for the league picker. */
    val byCategory: Map<LeagueCategory, List<League>> = all.groupBy { it.category }.toSortedMap()

    /** Leagues turned on for new users. */
    val defaultEnabledIds: Set<String> = setOf(NHL.id)

    fun byId(id: String): League? = all.firstOrNull { it.id == id }
}

/**
 * The league of an app-wide team ID ("ahl-bel" -> "ahl"), or null if the prefix isn't a known
 * league. All team IDs are "<league id>-<team>".
 */
fun leagueIdOfTeam(teamId: String): String? = teamId.substringBefore('-', "").takeIf { Leagues.byId(it) != null }
