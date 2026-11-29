package io.rbware.zamboni.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import kotlin.coroutines.resume
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Live NAHL scores and clock from Gamesheet's real-time scoreboard socket
 * (wss://sb.rte.gamesheet.io/scoreboard/{gameId}), the same feed nahl.com's game center uses.
 *
 * The REST schedule ([GamesheetApi]) reports a game as in progress but keeps every score, shot
 * and clock at zero until the game is over, so the live state is only available here. The
 * socket pushes a full "scoreboard-load" snapshot the instant it connects, then a stream of
 * "clock-tick" and "scoreboard-update" messages. One snapshot carries everything the app shows,
 * so this client reads the first usable one and disconnects; the UI counts the clock down on its
 * own between refreshes.
 */
class GamesheetLiveScoreboardClient(
    private val client: OkHttpClient,
    private val host: String = DEFAULT_HOST,
) {
    /**
     * The current live state of [gameId], or null if the socket doesn't answer in time or sends
     * nothing usable. Best-effort by design: the caller falls back to the REST snapshot, so a
     * change or outage on this undocumented feed only costs the live clock, not the whole game.
     */
    // Runs on the IO dispatcher so the timeout and the socket's resumption never wait on the
    // main thread: the caller (viewModelScope) runs on Dispatchers.Main.immediate, and tying the
    // wait to the main thread let a slow fetch stall the UI's refresh loop into a busy-spin.
    suspend fun fetch(gameId: Long): GamesheetScoreboardData? = withContext(Dispatchers.IO) {
        withTimeoutOrNull(TIMEOUT) {
            suspendCancellableCoroutine { continuation ->
                val request = Request.Builder()
                    .url("wss://$host/scoreboard/$gameId")
                    // The feed is served to the league's own website.
                    .header("Origin", ORIGIN)
                    .build()
                val socket = client.newWebSocket(
                    request,
                    object : WebSocketListener() {
                        override fun onMessage(webSocket: WebSocket, text: String) {
                            val data = runCatching {
                                GamesheetApi.json.decodeFromString<GamesheetScoreboardMessage>(text)
                            }.getOrNull()
                                ?.takeIf { it.type == LOAD || it.type == UPDATE }
                                ?.data
                            // Ignore clock-ticks and anything without a scoreboard; wait for a snapshot.
                            if (data?.scoreboard != null && continuation.isActive) {
                                // Drop the connection outright rather than close() it: the server
                                // never answers a close frame, so OkHttp would hold the socket for
                                // a minute, taking one of the shared client's 64 concurrent call
                                // slots. A list refresh opens one socket per live game, so after a
                                // few refreshes new sockets (and API calls) queued, timed out, and
                                // the games fell back to "In progress" with no clock or score.
                                webSocket.cancel()
                                continuation.resume(data)
                            }
                        }

                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                            if (continuation.isActive) continuation.resume(null)
                        }
                    },
                )
                continuation.invokeOnCancellation { socket.cancel() }
            }
        }
    }

    companion object {
        const val DEFAULT_HOST = "sb.rte.gamesheet.io"
        private const val ORIGIN = "https://nahl.com"
        private const val LOAD = "scoreboard-load"
        private const val UPDATE = "scoreboard-update"
        private val TIMEOUT: Duration = 6.seconds
    }
}

/*
 * Messages of the scoreboard socket. Field names match the JSON; only the fields the app uses
 * are modeled. Parsed with the lenient [GamesheetApi.json].
 */

@Serializable
data class GamesheetScoreboardMessage(
    /** "scoreboard-load", "scoreboard-update" or "clock-tick". */
    val type: String,
    val data: GamesheetScoreboardData? = null,
)

@Serializable
data class GamesheetScoreboardData(
    val scoreboard: GamesheetScoreboardTotals? = null,
    val totalHomeShots: Int? = null,
    val totalVisitorShots: Int? = null,
    val homeGoalDetails: List<GamesheetLiveGoalDto> = emptyList(),
    val visitorGoalDetails: List<GamesheetLiveGoalDto> = emptyList(),
    val hasShootout: Boolean = false,
    /** "in progress", "unofficial" (game over, not yet confirmed) or "final". */
    val status: String? = null,
    val clock: GamesheetClockDto? = null,
)

@Serializable
data class GamesheetScoreboardTotals(
    /** Running score; per-period keys ("01".."04", "so") are also present but unused. */
    val total: GamesheetSideScore? = null,
)

@Serializable
data class GamesheetSideScore(
    val home: Int = 0,
    val visitor: Int = 0,
)

@Serializable
data class GamesheetLiveGoalDto(
    @SerialName("photoURL") val photoUrl: String? = null,
    /** Upper case, e.g. "VINCENZO". */
    val firstName: String = "",
    val lastName: String = "",
    /** "P1".."P3", "P4" for overtime. */
    val period: String = "",
    /** Time left in the period when it was scored, "MM:SS". */
    val time: String = "",
)

@Serializable
data class GamesheetClockDto(
    /** "P1".."P4", "SO", or "FINAL" once the game ends. */
    val period: String? = null,
    val time: GamesheetClockTimeDto? = null,
    @SerialName("_rawPeriod") val rawPeriod: Int? = null,
)

@Serializable
data class GamesheetClockTimeDto(
    /** Time left in the period, "MM:SS". */
    val clock: String? = null,
    /** The clock was running (not stopped for a whistle) when the message was sent. */
    val running: Boolean = false,
)
