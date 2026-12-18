package io.rbware.zamboni.ui.stats

import androidx.annotation.StringRes
import io.rbware.zamboni.R
import io.rbware.zamboni.data.model.StatFormat
import io.rbware.zamboni.data.model.StatType
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

/** Column heading, e.g. "GP". */
@get:StringRes
internal val StatType.shortLabel: Int
    get() = when (this) {
        StatType.GAMES_PLAYED -> R.string.stat_short_games_played
        StatType.GOALS -> R.string.stat_short_goals
        StatType.ASSISTS -> R.string.stat_short_assists
        StatType.POINTS -> R.string.stat_short_points
        StatType.PLUS_MINUS -> R.string.stat_short_plus_minus
        StatType.PENALTY_MINUTES -> R.string.stat_short_penalty_minutes
        StatType.POWER_PLAY_GOALS -> R.string.stat_short_power_play_goals
        StatType.SHORTHANDED_GOALS -> R.string.stat_short_shorthanded_goals
        StatType.GAME_WINNING_GOALS -> R.string.stat_short_game_winning_goals
        StatType.SHOTS -> R.string.stat_short_shots
        StatType.SHOOTING_PERCENTAGE -> R.string.stat_short_shooting_percentage
        StatType.TIME_ON_ICE, StatType.SECONDS_PLAYED -> R.string.stat_short_time_on_ice
        StatType.FACEOFF_PERCENTAGE -> R.string.stat_short_faceoff_percentage
        StatType.WINS -> R.string.stat_short_wins
        StatType.LOSSES -> R.string.stat_short_losses
        StatType.OVERTIME_LOSSES -> R.string.stat_short_overtime_losses
        StatType.GOALS_AGAINST_AVERAGE -> R.string.stat_short_goals_against_average
        StatType.SAVE_PERCENTAGE -> R.string.stat_short_save_percentage
        StatType.SHUTOUTS -> R.string.stat_short_shutouts
        StatType.SHOTS_AGAINST -> R.string.stat_short_shots_against
        StatType.SAVES -> R.string.stat_short_saves
        StatType.POINT_PERCENTAGE -> R.string.stat_short_point_percentage
        StatType.GOALS_FOR -> R.string.stat_short_goals_for
        StatType.GOALS_AGAINST -> R.string.stat_short_goals_against
        StatType.GOAL_DIFFERENTIAL -> R.string.stat_short_goal_differential
        StatType.POWER_PLAY_PERCENTAGE -> R.string.stat_short_power_play_percentage
        StatType.PENALTY_KILL_PERCENTAGE -> R.string.stat_short_penalty_kill_percentage
    }

/** The stat's name in full, e.g. "Games played". */
@get:StringRes
internal val StatType.label: Int
    get() = when (this) {
        StatType.GAMES_PLAYED -> R.string.stat_games_played
        StatType.GOALS -> R.string.stat_goals
        StatType.ASSISTS -> R.string.stat_assists
        StatType.POINTS -> R.string.stat_points
        StatType.PLUS_MINUS -> R.string.stat_plus_minus
        StatType.PENALTY_MINUTES -> R.string.stat_penalty_minutes
        StatType.POWER_PLAY_GOALS -> R.string.stat_power_play_goals
        StatType.SHORTHANDED_GOALS -> R.string.stat_shorthanded_goals
        StatType.GAME_WINNING_GOALS -> R.string.stat_game_winning_goals
        StatType.SHOTS -> R.string.stat_shots_on_goal
        StatType.SHOOTING_PERCENTAGE -> R.string.stat_shooting_percentage
        StatType.TIME_ON_ICE, StatType.SECONDS_PLAYED -> R.string.stat_time_on_ice
        StatType.FACEOFF_PERCENTAGE -> R.string.stat_faceoff_percentage
        StatType.WINS -> R.string.stat_wins
        StatType.LOSSES -> R.string.stat_losses
        StatType.OVERTIME_LOSSES -> R.string.stat_overtime_losses
        StatType.GOALS_AGAINST_AVERAGE -> R.string.stat_goals_against_average
        StatType.SAVE_PERCENTAGE -> R.string.stat_save_percentage
        StatType.SHUTOUTS -> R.string.stat_shutouts
        StatType.SHOTS_AGAINST -> R.string.stat_shots_against
        StatType.SAVES -> R.string.stat_saves
        StatType.POINT_PERCENTAGE -> R.string.stat_point_percentage
        StatType.GOALS_FOR -> R.string.stat_goals_for
        StatType.GOALS_AGAINST -> R.string.stat_goals_against
        StatType.GOAL_DIFFERENTIAL -> R.string.stat_goal_differential
        StatType.POWER_PLAY_PERCENTAGE -> R.string.stat_power_play_percentage
        StatType.PENALTY_KILL_PERCENTAGE -> R.string.stat_penalty_kill_percentage
    }

internal fun formatStat(type: StatType, value: Double, locale: Locale): String = when (type.format) {
    StatFormat.COUNT -> NumberFormat.getIntegerInstance(locale).format(value.roundToInt())
    StatFormat.SIGNED -> value.roundToInt().let { if (it > 0) "+$it" else "$it" }
    StatFormat.PERCENT -> NumberFormat.getPercentInstance(locale).apply {
        minimumFractionDigits = 1
        maximumFractionDigits = 1
    }.format(value)
    StatFormat.FRACTION -> String.format(locale, "%.3f", value).let { if (value < 0.9995) it.removePrefix("0") else it }
    StatFormat.AVERAGE -> String.format(locale, "%.2f", value)
    StatFormat.TIME -> value.roundToInt().let { String.format(locale, "%d:%02d", it / 60, it % 60) }
}
