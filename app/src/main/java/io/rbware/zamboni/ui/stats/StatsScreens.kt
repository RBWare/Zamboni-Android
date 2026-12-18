package io.rbware.zamboni.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import io.rbware.zamboni.R
import io.rbware.zamboni.data.model.PlayerBio
import io.rbware.zamboni.data.model.PlayerLine
import io.rbware.zamboni.data.model.PlayerRef
import io.rbware.zamboni.data.model.PlayerStats
import io.rbware.zamboni.data.model.SeasonHistory
import io.rbware.zamboni.data.model.StatLine
import io.rbware.zamboni.data.model.StatType
import io.rbware.zamboni.data.model.Team
import io.rbware.zamboni.data.model.TeamStats
import io.rbware.zamboni.ui.components.MessageState
import io.rbware.zamboni.ui.components.TeamBadge
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val MaxContentWidth = 640.dp
private val HeaderImageSize = 72.dp

private val SKATER_COLUMNS = listOf(
    StatType.GAMES_PLAYED, StatType.GOALS, StatType.ASSISTS, StatType.POINTS, StatType.PLUS_MINUS,
    StatType.PENALTY_MINUTES, StatType.POWER_PLAY_GOALS, StatType.SHORTHANDED_GOALS,
    StatType.GAME_WINNING_GOALS, StatType.SHOTS, StatType.SHOOTING_PERCENTAGE, StatType.TIME_ON_ICE,
    StatType.FACEOFF_PERCENTAGE,
)
private val GOALIE_COLUMNS = listOf(
    StatType.GAMES_PLAYED, StatType.WINS, StatType.LOSSES, StatType.OVERTIME_LOSSES,
    StatType.GOALS_AGAINST_AVERAGE, StatType.SAVE_PERCENTAGE, StatType.SHUTOUTS, StatType.SHOTS_AGAINST,
    StatType.SAVES, StatType.GOALS_AGAINST,
)
private val SKATER_GAME_COLUMNS = listOf(
    StatType.GOALS, StatType.ASSISTS, StatType.POINTS, StatType.PLUS_MINUS, StatType.PENALTY_MINUTES,
    StatType.SHOTS, StatType.TIME_ON_ICE,
)
private val GOALIE_GAME_COLUMNS = listOf(
    StatType.SHOTS_AGAINST, StatType.GOALS_AGAINST, StatType.SAVE_PERCENTAGE, StatType.TIME_ON_ICE,
)
private val TEAM_TILES = listOf(
    StatType.GAMES_PLAYED, StatType.POINTS, StatType.POINT_PERCENTAGE, StatType.GOALS_FOR,
    StatType.GOALS_AGAINST, StatType.GOAL_DIFFERENTIAL, StatType.POWER_PLAY_PERCENTAGE,
    StatType.PENALTY_KILL_PERCENTAGE, StatType.PENALTY_MINUTES,
)

/** The statistics of the route's team, or of its player if it has one. */
@Composable
fun StatsScreen(
    route: StatsRoute,
    onBack: () -> Unit,
    onPlayerClick: (Team, PlayerRef) -> Unit,
    viewModel: StatsViewModel = viewModel(factory = StatsViewModel.Factory),
) {
    val player = route.player
    if (player == null) {
        LaunchedEffect(route.team) { viewModel.team.show(route.team) }
        val state by viewModel.team.state.collectAsStateWithLifecycle()
        StatsPage(
            title = route.team.name,
            // Never show the previous team's stats under this one's name.
            state = state.takeIf { it.key == route.team } ?: StatsUiState<Team, TeamStats>(),
            onBack = onBack,
            onRefresh = viewModel.team::refresh,
        ) { TeamStatsContent(route.team, it, onPlayerClick = { ref -> onPlayerClick(route.team, ref) }) }
    } else {
        val key = StatsViewModel.PlayerKey(route.team, player)
        LaunchedEffect(key) { viewModel.player.show(key) }
        val state by viewModel.player.state.collectAsStateWithLifecycle()
        val current = state.takeIf { it.key == key } ?: StatsUiState<StatsViewModel.PlayerKey, PlayerStats>()
        StatsPage(
            // Assists may only have an initial ("D. Pastrnak") until the stats load.
            title = current.stats?.name ?: player.name,
            state = current,
            onBack = onBack,
            onRefresh = viewModel.player::refresh,
        ) { PlayerStatsContent(route.team, it) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> StatsPage(
    title: String,
    state: StatsUiState<*, T>,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    content: @Composable (T) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            val stats = state.stats
            when {
                stats != null -> Box(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(Modifier.widthIn(max = MaxContentWidth).fillMaxWidth().padding(16.dp)) { content(stats) }
                }
                state.error == StatsError.NOT_AVAILABLE -> MessageState(stringResource(R.string.stats_not_available))
                state.error == StatsError.LOAD_FAILED -> MessageState(
                    message = stringResource(R.string.stats_load_failed),
                    actionLabel = stringResource(R.string.retry),
                    onAction = onRefresh,
                )
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 24.dp, bottom = 8.dp))
}

// region Team

@Composable
private fun TeamStatsContent(team: Team, stats: TeamStats, onPlayerClick: (PlayerRef) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TeamBadge(team, size = HeaderImageSize)
        Spacer(Modifier.width(16.dp))
        Column {
            stats.record?.let { Text(it, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) }
            Text(
                listOfNotNull(team.league.shortName, stats.season).joinToString(", "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Spacer(Modifier.size(16.dp))
    StatTiles(stats.stats, TEAM_TILES)
    val records = listOf(
        R.string.stats_home_record to stats.homeRecord,
        R.string.stats_road_record to stats.roadRecord,
        R.string.stats_last_ten to stats.lastTenRecord,
    ).mapNotNull { (label, record) -> record?.let { stringResource(label) to it } }
    if (records.isNotEmpty()) {
        Spacer(Modifier.size(8.dp))
        records.forEach { (label, record) -> InfoRow(label, record) }
    }
    if (stats.skaters.isNotEmpty()) {
        SectionTitle(stringResource(R.string.stats_skaters))
        StatTable(stringResource(R.string.stats_player), stats.skaters.toRows(onPlayerClick), SKATER_COLUMNS, sortable = true)
    }
    if (stats.goalies.isNotEmpty()) {
        SectionTitle(stringResource(R.string.stats_goalies))
        StatTable(stringResource(R.string.stats_player), stats.goalies.toRows(onPlayerClick), GOALIE_COLUMNS, sortable = true)
    }
    if (stats.skaters.isEmpty() && stats.goalies.isEmpty()) {
        Text(
            stringResource(R.string.stats_no_players),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 24.dp),
        )
    }
}

private fun List<PlayerLine>.toRows(onPlayerClick: (PlayerRef) -> Unit) = map { line ->
    StatTableRow(
        title = line.player.name,
        subtitle = playerSubtitle(line.number, line.position),
        stats = line.stats,
        onClick = { onPlayerClick(line.player) },
    )
}

/** "#22 C", or whichever part is known. */
private fun playerSubtitle(number: String?, position: String?): String? =
    listOfNotNull(number?.let { "#$it" }, position).joinToString(" ").ifEmpty { null }

// endregion

// region Player

@Composable
private fun PlayerStatsContent(team: Team, player: PlayerStats) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        PlayerPhoto(player.headshotUrl, team)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(player.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                listOfNotNull(playerSubtitle(player.number, player.position), player.teamName ?: team.name).joinToString(", "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val columns = if (player.isGoalie) GOALIE_COLUMNS else SKATER_COLUMNS
    SectionTitle(player.season?.let { stringResource(R.string.stats_season, it) } ?: stringResource(R.string.stats_this_season))
    if (player.current.isEmpty()) {
        Text(
            stringResource(R.string.stats_no_season),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        StatTiles(player.current, columns)
    }
    if (player.recentGames.isNotEmpty()) {
        SectionTitle(stringResource(R.string.stats_recent_games))
        val locale = LocalConfiguration.current.locales[0]
        val dates = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
        StatTable(
            heading = stringResource(R.string.stats_game),
            rows = player.recentGames.map { game ->
                StatTableRow(
                    title = listOfNotNull(game.matchup.ifEmpty { null }, game.decision).joinToString(", "),
                    subtitle = game.date?.format(dates),
                    stats = game.stats,
                )
            },
            columns = if (player.isGoalie) GOALIE_GAME_COLUMNS else SKATER_GAME_COLUMNS,
        )
    }
    SeasonsSection(stringResource(R.string.stats_regular_seasons), player.regularSeasons, columns)
    SeasonsSection(stringResource(R.string.stats_playoffs), player.playoffs, columns)
    BioSection(player.bio, player.isGoalie)
}

@Composable
private fun SeasonsSection(title: String, history: SeasonHistory, columns: List<StatType>) {
    if (history.seasons.isEmpty()) return
    SectionTitle(title)
    StatTable(
        heading = stringResource(R.string.stats_season_column),
        rows = history.seasons.map { StatTableRow(it.season, it.team, it.stats) },
        columns = columns,
        total = history.total.takeIf { it.isNotEmpty() && history.seasons.size > 1 }
            ?.let { StatTableRow(stringResource(R.string.stats_total), null, it) },
    )
}

@Composable
private fun BioSection(bio: PlayerBio, isGoalie: Boolean) {
    val locale = LocalConfiguration.current.locales[0]
    val rows = listOf(
        R.string.stats_born to bio.birthDate?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)),
        R.string.stats_from to bio.birthplace,
        R.string.stats_height to bio.height,
        R.string.stats_weight to bio.weight,
        (if (isGoalie) R.string.stats_catches else R.string.stats_shoots) to when (bio.hand) {
            "L" -> stringResource(R.string.stats_left)
            "R" -> stringResource(R.string.stats_right)
            else -> bio.hand
        },
    ).mapNotNull { (label, value) -> value?.let { stringResource(label) to it } }
    if (rows.isEmpty()) return
    SectionTitle(stringResource(R.string.stats_bio))
    rows.forEach { (label, value) -> InfoRow(label, value) }
}

/** The player's photo, or the team's logo without one. */
@Composable
private fun PlayerPhoto(url: String?, team: Team) {
    var failed by remember(url) { mutableStateOf(false) }
    if (url == null || failed) {
        TeamBadge(team, size = HeaderImageSize)
        return
    }
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        // Faces are near the top of portrait photos.
        alignment = Alignment.TopCenter,
        onState = { failed = it is AsyncImagePainter.State.Error },
        modifier = Modifier.size(HeaderImageSize).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
    )
}

// endregion

// region Shared

/** The [types] that [stats] has, three to a row. */
@Composable
private fun StatTiles(stats: StatLine, types: List<StatType>) {
    val locale = LocalConfiguration.current.locales[0]
    val tiles = types.mapNotNull { type -> stats[type]?.let { type to formatStat(type, it, locale) } }
    tiles.chunked(TILES_PER_ROW).forEach { row ->
        Row(Modifier.fillMaxWidth()) {
            row.forEach { (type, value) ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.weight(1f).padding(4.dp).semantics(mergeDescendants = true) {},
                ) {
                    Column(
                        Modifier.heightIn(min = 72.dp).padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            stringResource(type.label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            repeat(TILES_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) {}) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

private const val TILES_PER_ROW = 3

// endregion
