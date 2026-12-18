package io.rbware.zamboni.data.model

import androidx.annotation.StringRes
import io.rbware.zamboni.R

/** A hockey league, e.g. NHL or AHL. [id] is the stable key stored in the Scores league filter. */
data class League(
    val id: String,
    val shortName: String,
    val name: String,
    val category: LeagueCategory,
)

/** The level of play a league is listed under in the league picker, in display order. */
enum class LeagueCategory(@param:StringRes val label: Int) {
    PROFESSIONAL(R.string.league_category_professional),
    SEMI_PROFESSIONAL(R.string.league_category_semi_professional),
    JUNIOR(R.string.league_category_junior),
}
