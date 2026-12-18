package com.lagradost.cloudstream3.utils.videoskip

import android.util.Log
import androidx.annotation.StringRes
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.LoadResponse.Companion.getAniListId
import com.lagradost.cloudstream3.LoadResponse.Companion.getImdbId
import com.lagradost.cloudstream3.LoadResponse.Companion.getKitsuId
import com.lagradost.cloudstream3.LoadResponse.Companion.getMalId
import com.lagradost.cloudstream3.LoadResponse.Companion.getTMDbId
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.mvvm.safeAsync
import com.lagradost.cloudstream3.ui.result.ResultEpisode
import com.lagradost.cloudstream3.ui.result.getId
import com.lagradost.cloudstream3.utils.FillerEpisodeCheck
import com.lagradost.cloudstream3.utils.txt
import java.util.concurrent.ConcurrentHashMap


private const val TAG = "VideoSkip"

enum class SkipType(@StringRes val res: Int) {
    Opening(R.string.skip_type_op),
    Ending(R.string.skip_type_ed),
    Recap(R.string.skip_type_recap),
    MixedOpening(R.string.skip_type_mixed_op),
    MixedEnding(R.string.skip_type_mixed_ed),
    Credits(R.string.skip_type_credits),
    Intro(R.string.skip_type_intro),
    Preview(R.string.skip_type_preview),
}

data class SkipStamp(
    val type: SkipType,
    /** Start position in milliseconds of the skip, where it should start showing up */
    val startMs: Long,
    /** End position in milliseconds of the skip, where it will skip to */
    val endMs: Long,
    /** Custom visual label instead of using the type. Only use this for content not covered by SkipType */
    val label: String? = null,
)

data class VideoSkipStamp(
    val timestamp: SkipStamp,
    val skipToNextEpisode: Boolean,
    val source: String,
) {
    val uiText =
        if (skipToNextEpisode) txt(R.string.next_episode) else
            txt(
                R.string.skip_type_format,
                timestamp.label?.let { txt(it) } ?: txt(timestamp.type.res)
            )
}

abstract class SkipAPI {
    open val name: String = "NONE"

    /** On what types SkipAPI should trigger on */
    abstract val supportedTypes: Set<TvType>

    /** Get all video skip stamps of the associated episode */
    @Throws
    open suspend fun stamps(
        data: LoadResponse,
        episode: ResultEpisode,
        episodeDurationMs: Long,
    ): List<SkipStamp>? {
        throw NotImplementedError()
    }

    companion object {
        private val skipApis: List<SkipAPI> = listOf(AniSkip(), TheIntroDBSkip(), IntroDbSkip(), AnimeSkip())
        private val cachedStamps = ConcurrentHashMap<Int, List<VideoSkipStamp>>()

        /** External ids usable for skip lookups, resolved from syncData + the anime mapping db */
        data class SkipIds(
            val malId: String?,
            val anilistId: String?,
            val kitsuId: String?,
            val imdbId: String?,
            val tmdbId: String?,
        )

        private val resolvedIdsCache = ConcurrentHashMap<Int, SkipIds>()

        /**
         * Resolve external ids for skip databases. Providers often only set AniList/Kitsu ids
         * for anime, so we cross-resolve through the bundled anime mapping db (same source as
         * filler detection). Non-anime only uses whatever syncData the provider set.
         */
        suspend fun resolveIds(data: LoadResponse): SkipIds {
            resolvedIdsCache[data.getId()]?.let { return it }

            val direct = SkipIds(
                malId = data.getMalId(),
                anilistId = data.getAniListId(),
                kitsuId = data.getKitsuId(),
                imdbId = data.getImdbId(),
                tmdbId = data.getTMDbId(),
            )

            val resolved = if (data.type == TvType.Anime || data.type == TvType.OVA) {
                safeAsync {
                    val mapping = FillerEpisodeCheck.findMedia(data)?.mapping ?: return@safeAsync direct
                    SkipIds(
                        malId = mapping.malId?.toString() ?: direct.malId,
                        anilistId = mapping.anilistId?.toString() ?: direct.anilistId,
                        kitsuId = mapping.kitsuId?.toString() ?: direct.kitsuId,
                        imdbId = mapping.imdbId ?: direct.imdbId,
                        tmdbId = mapping.season?.tmdb?.toString() ?: direct.tmdbId,
                    )
                } ?: direct
            } else {
                direct
            }

            resolvedIdsCache[data.getId()] = resolved
            return resolved
        }

        /** Get all video timestamps from an episode */
        suspend fun videoStamps(
            data: LoadResponse,
            episode: ResultEpisode,
            episodeDurationMs: Long,
            hasNextEpisode: Boolean,
        ): List<VideoSkipStamp> {
            cachedStamps[episode.id]?.let { list ->
                return list
            }

            // Collect stamps from every applicable api instead of stopping at the first hit,
            // so e.g. TheIntroDB's intro doesn't hide IntroDb's recap/outro.
            // Priority = order in skipApis: on overlap the earlier api wins.
            val collected = mutableListOf<Triple<SkipStamp, Int, String>>()
            skipApis.forEachIndexed { index, api ->
                /** Unsupported type, so we do not waste a get call */
                if (!api.supportedTypes.contains(data.type)) {
                    return@forEachIndexed
                }

                val stamps = safeAsync {
                    api.stamps(data, episode, episodeDurationMs)
                        ?.filter { it.endMs > it.startMs }
                }
                if (stamps.isNullOrEmpty()) {
                    return@forEachIndexed
                }
                Log.i(TAG, "[VIDSKIP][videoStamps] api=${api.name} stamps=${stamps.size}")
                stamps.forEach { collected += Triple(it, index, api.name) }
            }
            if (collected.isEmpty()) {
                Log.i(TAG, "[VIDSKIP][videoStamps] no stamps found")
                return emptyList()
            }

            // Drop lower-priority stamps that overlap a higher-priority one
            val merged = mutableListOf<Triple<SkipStamp, Int, String>>()
            for (candidate in collected.sortedWith(compareBy({ it.second }, { it.first.startMs }))) {
                val overlapsHigherPriority = merged.any { accepted ->
                    accepted.second < candidate.second &&
                            candidate.first.startMs < accepted.first.endMs &&
                            accepted.first.startMs < candidate.first.endMs
                }
                if (!overlapsHigherPriority) {
                    merged += candidate
                }
            }

            return merged
                .sortedBy { it.first.startMs }
                .map { (stamp, _, source) ->
                    VideoSkipStamp(
                        timestamp = stamp,
                        skipToNextEpisode = hasNextEpisode && episodeDurationMs - stamp.endMs < 20_000L,
                        source = source
                    )
                }.also { stamps ->
                    /** Put in cache, this is such small data, it should be fine to never clear it */
                    cachedStamps[episode.id] = stamps
                    Log.i(TAG, "[VIDSKIP][videoStamps] merged=${stamps.size} sources=${stamps.map { it.source }.distinct()}")
                }
        }
    }
}
