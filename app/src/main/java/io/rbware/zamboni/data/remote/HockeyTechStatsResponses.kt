package io.rbware.zamboni.data.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** A statistics table; responses are a list of them. Cells are strings or numbers by column key. */
@Serializable
data class HockeyTechTable(val sections: List<HockeyTechTableSection> = emptyList())

@Serializable
data class HockeyTechTableSection(val title: String = "", val data: List<HockeyTechTableRow> = emptyList())

@Serializable
data class HockeyTechTableRow(val row: JsonObject)

/** One player's page: bio, every season and this season's games. */
@Serializable
data class HockeyTechPlayerResponse(
    val info: HockeyTechPlayerInfoDto,
    /** Sections "Regular Season" and "Playoffs", newest first, each ending with a "Total" row. */
    val careerStats: List<HockeyTechTable> = emptyList(),
    /** Oldest first. */
    val gameByGame: List<HockeyTechTable> = emptyList(),
)

@Serializable
data class HockeyTechPlayerInfoDto(
    val firstName: String? = null,
    val lastName: String? = null,
    val jerseyNumber: String? = null,
    val position: String? = null,
    /** "skater" or "goalie". */
    val playerType: String? = null,
    val shoots: String? = null,
    val catches: String? = null,
    /** "6-1" */
    val height: String? = null,
    val weight: String? = null,
    /** `YYYY-MM-DD` */
    val birthDate: String? = null,
    val birthPlace: String? = null,
    val profileImage: String? = null,
    val teamName: String? = null,
)
