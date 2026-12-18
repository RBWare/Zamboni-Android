package io.rbware.zamboni.data.scores

import io.rbware.zamboni.data.model.Decision
import io.rbware.zamboni.data.model.Game
import io.rbware.zamboni.data.model.GameStatus

/**
 * Each team's "W-L-OTL" record by team ID, counted from a season's [games], for sources that
 * list the games but not the records. Shootout losses count as overtime losses.
 */
internal fun seasonRecords(games: List<Game>): Map<String, String> {
    class Record(var wins: Int = 0, var losses: Int = 0, var otLosses: Int = 0)

    val records = mutableMapOf<String, Record>()
    for (game in games) {
        val final = game.status as? GameStatus.Final ?: continue
        val winner = game.winner ?: continue
        val loser = if (winner == game.home) game.away else game.home
        records.getOrPut(winner.id, ::Record).wins++
        val record = records.getOrPut(loser.id, ::Record)
        if (final.decision == Decision.REGULATION) record.losses++ else record.otLosses++
    }
    return records.mapValues { (_, r) -> "${r.wins}-${r.losses}-${r.otLosses}" }
}

/** This game with its teams' current [records], which are only right for games not yet over. */
internal fun Game.withRecords(records: Map<String, String>): Game =
    if (status is GameStatus.Final) this else copy(awayRecord = records[away.id], homeRecord = records[home.id])
