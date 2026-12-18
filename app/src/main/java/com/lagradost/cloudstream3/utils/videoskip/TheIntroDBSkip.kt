package com.lagradost.cloudstream3.utils.videoskip

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.LoadResponse.Companion.isMovie
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.ui.result.ResultEpisode
import com.lagradost.cloudstream3.app

/** https://theintrodb.org/docs */
class TheIntroDBSkip : SkipAPI() {
    override val name = "TheIntroDB"
    override val supportedTypes = setOf(
        TvType.TvSeries, TvType.Cartoon, TvType.Anime, TvType.Movie,
        TvType.AsianDrama, TvType.OVA
    )

    val mainUrl = "https://api.theintrodb.org"

    override suspend fun stamps(
        data: LoadResponse,
        episode: ResultEpisode,
        episodeDurationMs: Long
    ): List<SkipStamp>? {
        val ids = SkipAPI.resolveIds(data)
        val idSuffix =
            ids.tmdbId?.let { tmdbId -> "tmdb_id=$tmdbId" }
                ?: ids.imdbId?.let { imdbId -> "imdb_id=$imdbId" }
                ?: return null

        val url = if (data.isMovie()) {
            "$mainUrl/v2/media?$idSuffix"
        } else {
            val season = episode.season ?: return null
            "$mainUrl/v2/media?$idSuffix&season=$season&episode=${episode.episode}"
        }
        val root = app.get(url).parsed<Root>()
        return arrayOf(
            root.intro to SkipType.Intro,
            root.credits to SkipType.Credits,
            root.recap to SkipType.Recap,
            root.preview to SkipType.Preview
        ).flatMap { (list, type) ->
            list.orEmpty().mapNotNull { stamp ->
                // a null start would create a stamp from 0 -> end, skip those entirely
                val start = stamp.startMs ?: return@mapNotNull null
                // credits are open ended, everything else needs a real end
                val end = stamp.endMs
                    ?: if (type == SkipType.Credits) episodeDurationMs else return@mapNotNull null
                if (end <= start) return@mapNotNull null
                SkipStamp(type, start, end)
            }
        }
    }

    data class Root(
        @JsonProperty("tmdb_id")
        val tmdbId: Long? = null,
        @JsonProperty("type")
        val type: String? = null,
        @JsonProperty("intro")
        val intro: List<Stamp>? = null,
        @JsonProperty("recap")
        val recap: List<Stamp>? = null,
        @JsonProperty("credits")
        val credits: List<Stamp>? = null,
        @JsonProperty("preview")
        val preview: List<Stamp>? = null,
    )

    data class Stamp(
        @JsonProperty("start_ms")
        val startMs: Long?,
        @JsonProperty("end_ms")
        val endMs: Long?,
    )
}
