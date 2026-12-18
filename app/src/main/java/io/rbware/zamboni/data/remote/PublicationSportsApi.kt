package io.rbware.zamboni.data.remote

import okhttp3.ResponseBody
import retrofit2.http.GET

/**
 * lnah.com, which runs on PublicationSports. It has no public API, but its schedule page carries
 * the season's games as JSON (see LnahMapper). The site's robots.txt asks automated clients to
 * stay off its game summary pages, so the app only uses the schedule.
 */
interface PublicationSportsApi {

    /** The schedule page of the season under way: about 540 KB, 40 KB gzipped. */
    @GET("fr/stats/horaire.html")
    suspend fun getSchedulePage(): ResponseBody

    companion object {
        const val LNAH_BASE_URL = "https://www.lnah.com/"
    }
}
