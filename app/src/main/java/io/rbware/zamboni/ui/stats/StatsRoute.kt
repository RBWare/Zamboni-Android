package io.rbware.zamboni.ui.stats

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import io.rbware.zamboni.data.leagues.Leagues
import io.rbware.zamboni.data.model.PlayerRef
import io.rbware.zamboni.data.model.Team
import io.rbware.zamboni.data.model.TeamLogo

/** A statistics screen: [team]'s, or its [player]'s if there is one. */
data class StatsRoute(val team: Team, val player: PlayerRef? = null) {
    companion object {
        /** Saves the open screens, the top one last. Team colors aren't needed here and aren't kept. */
        val StackSaver: Saver<List<StatsRoute>, Any> = listSaver(
            save = { stack ->
                stack.flatMap { (team, player) ->
                    listOf(
                        team.id, team.name, team.abbreviation, team.league.id, team.logo?.light, team.logo?.dark,
                        player?.id?.toString(), player?.name,
                    )
                }
            },
            restore = { values -> values.chunked(FIELDS).mapNotNull(::restore) },
        )

        private const val FIELDS = 8

        private fun restore(v: List<String?>): StatsRoute? {
            val logoLight = v[4]
            val logoDark = v[5]
            return StatsRoute(
                team = Team(
                    id = v[0] ?: return null,
                    name = v[1] ?: return null,
                    abbreviation = v[2] ?: return null,
                    league = v[3]?.let(Leagues::byId) ?: return null,
                    logo = if (logoLight != null && logoDark != null) TeamLogo(logoLight, logoDark) else null,
                ),
                player = v[7]?.let { PlayerRef(v[6]?.toLongOrNull(), it) },
            )
        }
    }
}
