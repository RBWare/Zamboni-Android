package io.rbware.zamboni.notifications

import android.util.Log
import io.rbware.zamboni.data.model.Game
import io.rbware.zamboni.data.model.GoalPlayer
import io.rbware.zamboni.data.model.NewsArticle
import io.rbware.zamboni.data.model.NotificationType
import io.rbware.zamboni.data.model.goalAtScore
import io.rbware.zamboni.data.news.NewsRepository
import io.rbware.zamboni.data.news.NewsSourceRepository
import io.rbware.zamboni.data.preferences.UserPreferences
import io.rbware.zamboni.data.preferences.UserPreferencesRepository
import io.rbware.zamboni.data.scores.ScoresRepository
import io.rbware.zamboni.data.teams.TeamRepository
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One background check: fetches the favorite teams' games (and news, when due), compares them
 * with what was seen last time, posts notifications for anything new, and says when to look again.
 */
class NotificationChecker(
    private val userPreferencesRepository: UserPreferencesRepository,
    private val scoresRepository: ScoresRepository,
    private val teamRepository: TeamRepository,
    private val newsSourceRepository: NewsSourceRepository,
    private val newsRepository: NewsRepository,
    private val stateStore: NotificationStateStore,
    private val notifier: Notifier,
    private val liveUpdates: LiveUpdateHost = LiveUpdateHost.None,
    private val clock: () -> Instant = Instant::now,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    /** The periodic and the chained worker can overlap; run one check at a time. */
    private val mutex = Mutex()

    /**
     * @return how soon to check again, or null when nothing needs watching more closely than the
     *   periodic check provides.
     */
    suspend fun check(): Duration? = mutex.withLock {
        val prefs = userPreferencesRepository.userPreferences.first()
        val now = clock()
        val state = stateStore.load()
        val canPost = notifier.canPost()

        val muted = state.mutedGames.keys
        val games = checkGames(prefs, state, muted, now)
        val news = checkNews(prefs, state, now)

        // Saving and posting must not be split by cancellation, or an event could be marked
        // as seen without ever being shown.
        // Forget mutes for games that are long gone.
        val keptMutes = state.mutedGames.filter { (id, at) ->
            id in games.snapshots || Duration.between(Instant.ofEpochMilli(at), now) < SNAPSHOT_RETENTION
        }
        withContext(NonCancellable) {
            stateStore.save(state.copy(games = games.snapshots, mutedGames = keptMutes).let(news.applyTo))
            if (canPost) {
                games.alerts.forEach { notifier.postGameEvent(it.event, it.scorer) }
                news.alerts.forEach(notifier::postArticle)
            }
        }
        val liveOn = canPost && NotificationType.LIVE_UPDATES in prefs.notificationTypes
        val wanted = if (liveOn) games.games.filter { wantsLiveUpdate(it, now) && it.id !in muted } else emptyList()
        // The live service keeps these current; if Android won't start it from here, show them
        // from this check (updated as often as the checks run) until it can.
        if (wanted.isEmpty() || !liveUpdates.startService()) liveUpdates.showFromCheck(wanted, prefs.favoriteTeamIds)
        liveUpdates.scheduleStart(
            games.games
                .filter { liveOn && it.phase == GamePhase.SCHEDULED && it.id !in muted && it.startTime > now }
                .minOfOrNull { it.startTime }
                ?.takeIf { Duration.between(now, it) <= LOOKAHEAD },
        )
        if (canPost) games.nextPoll else null
    }

    /**
     * Favorite teams' games today (and yesterday's in the early hours), with whether any day
     * failed to load. For the live service.
     */
    suspend fun favoriteGames(): Pair<List<Game>, Boolean> {
        val prefs = userPreferencesRepository.userPreferences.first()
        if (prefs.favoriteTeamIds.isEmpty()) return emptyList<Game>() to false
        return fetchFavoriteGames(prefs.favoriteTeamIds, clock())
    }

    /** Games the user muted. */
    val mutedGameIds: Flow<Set<String>> = stateStore.states.map { it.mutedGames.keys }.distinctUntilChanged()

    /**
     * Mutes or unmutes [gameId]: no alerts and no Live Update for it while muted. Takes effect
     * right away (the Live Update disappears or comes back).
     */
    suspend fun setGameMuted(gameId: String, muted: Boolean) {
        mutex.withLock {
            val state = stateStore.load()
            val games = if (muted) state.mutedGames + (gameId to clock().toEpochMilli()) else state.mutedGames - gameId
            withContext(NonCancellable) { stateStore.save(state.copy(mutedGames = games)) }
        }
        liveUpdates.refresh()
        try {
            check()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Check after muting failed: $e")
        }
    }

    private class GameAlert(val event: GameEvent, val scorer: GoalPlayer?)

    private class GameResult(
        val games: List<Game>,
        val snapshots: Map<String, GameSnapshot>,
        val alerts: List<GameAlert>,
        val nextPoll: Duration?,
    )

    private suspend fun checkGames(prefs: UserPreferences, state: NotificationState, muted: Set<String>, now: Instant): GameResult {
        val enabled = prefs.notificationTypes.intersect(GAME_TYPES)
        if (enabled.isEmpty() || prefs.favoriteTeamIds.isEmpty()) {
            // Forget everything, so turning alerts back on starts fresh instead of replaying.
            return GameResult(emptyList(), emptyMap(), emptyList(), null)
        }

        val (games, anyFailed) = fetchFavoriteGames(prefs.favoriteTeamIds, now)
        val snapshots = state.games.filterValues { snapshot ->
            Duration.between(Instant.ofEpochMilli(snapshot.observedAt), now) < SNAPSHOT_RETENTION
        }.toMutableMap()
        val alerts = mutableListOf<GameAlert>()

        for (game in games) {
            val previous = snapshots[game.id]
            val events = GameEventDetector.detect(previous, game, now)
            val reminded = previous?.reminded == true || events.any { it is GameEvent.Upcoming }
            snapshots[game.id] = game.snapshot(now, reminded)
            // Still tracked, so unmuting doesn't replay what happened meanwhile.
            if (game.id in muted) continue
            for (event in events) {
                val type = when (event) {
                    is GameEvent.Upcoming -> NotificationType.GAME_REMINDER
                    is GameEvent.Started -> NotificationType.GAME_START
                    is GameEvent.Scored -> NotificationType.GOALS
                    is GameEvent.Ended -> NotificationType.FINAL_SCORE
                }
                if (type !in enabled) continue
                val scorer = (event as? GameEvent.Scored)?.let { latestScorer(it) }
                alerts += GameAlert(event, scorer)
            }
        }

        val reminderLead = GameEventDetector.REMINDER_LEAD.takeIf { NotificationType.GAME_REMINDER in enabled }
        val nextPoll = nextGamePoll(games, now, reminderLead)
            // A failed fetch during a live game shouldn't wait for the periodic check.
            ?: RETRY_DELAY.takeIf { anyFailed && state.games.values.any { it.phase == GamePhase.LIVE } }
        return GameResult(games, snapshots, alerts, nextPoll)
    }

    /**
     * Today's games, plus yesterday's in the early hours, since late West Coast games are
     * still on the previous game day after midnight.
     */
    private suspend fun fetchFavoriteGames(favorites: Set<String>, now: Instant): Pair<List<Game>, Boolean> {
        val local = ZonedDateTime.ofInstant(now, zone())
        val today = local.toLocalDate()
        val dates = buildList {
            if (local.hour < LATE_GAME_CUTOFF_HOUR) add(today.minusDays(1))
            add(today)
        }
        var anyFailed = false
        val games = dates.flatMap { date: LocalDate ->
            try {
                scoresRepository.getSchedule(date).games
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't load schedule for $date: $e")
                anyFailed = true
                emptyList()
            }
        }
        return games.filter { it.involvesAny(favorites) }.distinctBy { it.id } to anyFailed
    }

    /**
     * Who scored the goal that made the game's current score, if the source reports it. The
     * details can lag the score by a few seconds, so the goal is matched by the score it made
     * (not just the newest goal, which may be an earlier one) and the details are fetched again
     * briefly if it's missing. If it still isn't there, the alert goes out without a name rather
     * than with the wrong one.
     */
    private suspend fun latestScorer(event: GameEvent.Scored): GoalPlayer? {
        val side = event.side ?: return null
        val away = event.game.awayScore ?: return null
        val home = event.game.homeScore ?: return null
        repeat(SCORER_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(SCORER_RETRY_DELAY.toMillis())
            try {
                val goal = scoresRepository.getGameDetails(event.game.id).goals.goalAtScore(away, home)
                if (goal != null) return goal.scorer.takeIf { goal.side == side }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The alert still goes out, just without the scorer's name.
                Log.w(TAG, "Couldn't load goal details for ${event.game.id}: $e")
                return null
            }
        }
        Log.i(TAG, "Goal details for ${event.game.id} don't have the $away-$home goal yet")
        return null
    }

    private class NewsResult(val alerts: List<NewsArticle>, val applyTo: (NotificationState) -> NotificationState)

    private suspend fun checkNews(prefs: UserPreferences, state: NotificationState, now: Instant): NewsResult {
        if (NotificationType.BREAKING_NEWS !in prefs.notificationTypes) {
            return NewsResult(emptyList()) {
                it.copy(seenArticleIds = emptySet(), newsSourceIds = emptySet(), lastNewsCheck = null)
            }
        }
        val unchanged = NewsResult(emptyList()) { it }
        val lastCheck = state.lastNewsCheck?.let(Instant::ofEpochMilli)
        if (lastCheck != null && Duration.between(lastCheck, now) < NEWS_INTERVAL) return unchanged

        val sources = try {
            newsSourceRepository.getSources().filter { it.id in prefs.newsSourceIds }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't load news sources: $e")
            return unchanged
        }
        if (sources.isEmpty()) return unchanged

        val feed = try {
            newsRepository.getArticles(sources)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't load news: $e")
            return unchanged
        }
        val loadedSourceIds = (sources - feed.failedSources.toSet()).map { it.id }.toSet()
        if (loadedSourceIds.isEmpty()) return unchanged

        // Articles from a source that wasn't part of the last check are all "new"; take them as
        // the starting point rather than alerting about the whole feed.
        val alerts = if (lastCheck == null) {
            emptyList()
        } else {
            val matcher = NewsAlertMatcher(favoriteTeams(prefs.favoriteTeamIds))
            matcher.select(
                articles = feed.articles.filter { it.source.id in state.newsSourceIds },
                seenIds = state.seenArticleIds,
                now = now,
            )
        }
        val currentIds = feed.articles.mapTo(mutableSetOf()) { it.id }
        // Keep old IDs only while some source failed, so its articles aren't alerted when it recovers.
        val seen = if (feed.failedSources.isEmpty()) currentIds else (currentIds + state.seenArticleIds)
        return NewsResult(alerts) {
            it.copy(
                seenArticleIds = seen.take(MAX_SEEN_ARTICLES).toSet(),
                newsSourceIds = state.newsSourceIds.intersect(prefs.newsSourceIds) + loadedSourceIds,
                lastNewsCheck = now.toEpochMilli(),
            )
        }
    }

    private suspend fun favoriteTeams(ids: Set<String>) = try {
        teamRepository.getTeams().filter { it.id in ids }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Without team names, only "breaking" headlines match.
        Log.w(TAG, "Couldn't load teams: $e")
        emptyList()
    }

    companion object {
        private const val TAG = "NotificationChecker"

        /** Tries at loading the goal's details (the first and two retries): about 10 seconds, the details' cache time. */
        private const val SCORER_ATTEMPTS = 3
        private val SCORER_RETRY_DELAY: Duration = Duration.ofSeconds(5)

        private val GAME_TYPES = setOf(
            NotificationType.GAME_START,
            NotificationType.GAME_REMINDER,
            NotificationType.GOALS,
            NotificationType.FINAL_SCORE,
            NotificationType.LIVE_UPDATES,
        )

        /** How early before puck drop a Live Update appears. */
        val LIVE_UPDATE_LEAD: Duration = Duration.ofMinutes(5)

        /** How long a game still listed as scheduled after its start time keeps its Live Update. */
        val LIVE_UPDATE_LATE_START: Duration = Duration.ofMinutes(30)

        /** Live, or about to start (or just past its start time without being marked live yet). */
        fun wantsLiveUpdate(game: Game, now: Instant): Boolean = when (game.phase) {
            GamePhase.LIVE -> true
            GamePhase.SCHEDULED ->
                Duration.between(now, game.startTime) <= LIVE_UPDATE_LEAD &&
                    Duration.between(game.startTime, now) < LIVE_UPDATE_LATE_START
            else -> false
        }

        /** Poll interval while a favorite team is playing. */
        val LIVE_POLL: Duration = Duration.ofMinutes(2)

        /** Schedule a wake-up for puck drop when it is at most this far away. */
        val LOOKAHEAD: Duration = Duration.ofHours(12)

        /**
         * A game still listed as scheduled this long after its start time is assumed to be
         * delayed indefinitely (or a stale listing) and no longer polled for.
         */
        val OVERDUE_LIMIT: Duration = Duration.ofHours(3)

        val RETRY_DELAY: Duration = Duration.ofMinutes(5)
        val NEWS_INTERVAL: Duration = Duration.ofMinutes(30)
        private val SNAPSHOT_RETENTION: Duration = Duration.ofDays(2)
        private const val LATE_GAME_CUTOFF_HOUR = 6
        private const val MAX_SEEN_ARTICLES = 2000

        /**
         * How soon to check [games] again: often while one is live or about to start (leagues
         * usually mark a game live a few minutes after its listed time), at puck drop when the
         * next game is later today, otherwise null.
         *
         * @param reminderLead when reminders are on, also wake this long before each puck drop.
         */
        fun nextGamePoll(games: List<Game>, now: Instant, reminderLead: Duration? = null): Duration? {
            if (games.any { it.phase == GamePhase.LIVE }) return LIVE_POLL
            val scheduled = games.filter {
                it.phase == GamePhase.SCHEDULED && Duration.between(it.startTime, now) < OVERDUE_LIMIT
            }
            val nextStart = scheduled.minOfOrNull { it.startTime } ?: return null
            if (Duration.between(now, nextStart) <= LIVE_POLL) return LIVE_POLL
            // Every game's start and reminder time, so a later game's reminder isn't skipped
            // while waiting for an earlier game's puck drop.
            val untilNext = scheduled
                .flatMap { listOfNotNull(it.startTime, reminderLead?.let(it.startTime::minus)) }
                .map { Duration.between(now, it) }
                .filter { it > Duration.ZERO }
                .min()
            return untilNext.takeIf { it <= LOOKAHEAD }
        }
    }
}
