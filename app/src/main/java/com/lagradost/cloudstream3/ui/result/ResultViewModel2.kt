package com.lagradost.cloudstream3.ui.result

import android.app.Activity
import android.content.*
import android.util.Log
import android.widget.Toast
import androidx.annotation.MainThread
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.EPISODE_PARENT_INDEX
import com.lagradost.cloudstream3.actions.AlwaysAskAction
import com.lagradost.cloudstream3.actions.VideoClickActionHolder
import com.lagradost.cloudstream3.APIHolder.apis
import com.lagradost.cloudstream3.APIHolder.getApiFromNameNull
import com.lagradost.cloudstream3.APIHolder.getApiFromUrlNull
import com.lagradost.cloudstream3.APIHolder.unixTime
import com.lagradost.cloudstream3.APIHolder.unixTimeMS
import com.lagradost.cloudstream3.CloudStreamApp.Companion.context
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKeys
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.CommonActivity.activity
import com.lagradost.cloudstream3.CommonActivity.getCastSession
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.LoadResponse.Companion.getAniListId
import com.lagradost.cloudstream3.LoadResponse.Companion.getKitsuId
import com.lagradost.cloudstream3.LoadResponse.Companion.getMalId
import com.lagradost.cloudstream3.LoadResponse.Companion.isMovie
import com.lagradost.cloudstream3.LoadResponse.Companion.readIdFromString
import com.lagradost.cloudstream3.metaproviders.SyncRedirector
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.debugAssert
import com.lagradost.cloudstream3.mvvm.debugException
import com.lagradost.cloudstream3.mvvm.launchSafe
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.mvvm.safe
import com.lagradost.cloudstream3.mvvm.safeApiCall
import com.lagradost.cloudstream3.runAllAsync
import com.lagradost.cloudstream3.sortUrls
import com.lagradost.cloudstream3.syncproviders.AccountManager
import com.lagradost.cloudstream3.syncproviders.AccountManager.Companion.secondsToReadable
import com.lagradost.cloudstream3.syncproviders.SyncAPI
import com.lagradost.cloudstream3.syncproviders.providers.Kitsu
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.WatchType
import com.lagradost.cloudstream3.utils.downloader.DownloadQueueManager
import com.lagradost.cloudstream3.ui.player.GeneratorPlayer
import com.lagradost.cloudstream3.ui.player.IGenerator
import com.lagradost.cloudstream3.ui.player.LOADTYPE_ALL
import com.lagradost.cloudstream3.ui.player.LOADTYPE_CHROMECAST
import com.lagradost.cloudstream3.ui.player.LOADTYPE_INAPP
import com.lagradost.cloudstream3.ui.player.LOADTYPE_INAPP_DOWNLOAD
import com.lagradost.cloudstream3.ui.player.RepoLinkGenerator
import com.lagradost.cloudstream3.ui.player.SubtitleData
import com.lagradost.cloudstream3.ui.result.EpisodeAdapter.Companion.getPlayerAction
import com.lagradost.cloudstream3.ui.result.EpisodeClickEvent
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.DownloadedFileInfoResult
import com.lagradost.cloudstream3.ui.result.START_ACTION_LOAD_EP
import com.lagradost.cloudstream3.ui.result.START_ACTION_RESUME_LATEST
import com.lagradost.cloudstream3.ui.result.getWatchProgress
import com.lagradost.cloudstream3.utils.AppContextUtils.getNameFull
import com.lagradost.cloudstream3.utils.AppContextUtils.isConnectedToChromecast
import com.lagradost.cloudstream3.utils.AppContextUtils.setDefaultFocus
import com.lagradost.cloudstream3.utils.AppContextUtils.sortSubs
import com.lagradost.cloudstream3.utils.CastHelper.startCast
import com.lagradost.cloudstream3.utils.Coroutines.ioSafe
import com.lagradost.cloudstream3.utils.Coroutines.ioWork
import com.lagradost.cloudstream3.utils.Coroutines.ioWorkSafe
import com.lagradost.cloudstream3.utils.Coroutines.main
import com.lagradost.cloudstream3.utils.DOWNLOAD_EPISODE_CACHE
import com.lagradost.cloudstream3.utils.DOWNLOAD_HEADER_CACHE
import com.lagradost.cloudstream3.utils.DataStore
import com.lagradost.cloudstream3.utils.DataStore.editor
import com.lagradost.cloudstream3.utils.DataStore.getFolderName
import com.lagradost.cloudstream3.utils.DataStore.setKey
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.getAiredLatestEpisodes
import com.lagradost.cloudstream3.utils.DataStoreHelper.currentAccount
import com.lagradost.cloudstream3.utils.DataStoreHelper.deleteBookmarkedData
import com.lagradost.cloudstream3.utils.DataStoreHelper.getAllBookmarkedData
import com.lagradost.cloudstream3.utils.DataStoreHelper.getAllFavorites
import com.lagradost.cloudstream3.utils.DataStoreHelper.getAllSubscriptions
import com.lagradost.cloudstream3.utils.DataStoreHelper.getBookmarkedData
import com.lagradost.cloudstream3.utils.DataStoreHelper.getDub
import com.lagradost.cloudstream3.utils.DataStoreHelper.getFavoritesData
import com.lagradost.cloudstream3.utils.DataStoreHelper.getLastWatched
import com.lagradost.cloudstream3.utils.DataStoreHelper.getResultEpisode
import com.lagradost.cloudstream3.utils.DataStoreHelper.getResultSeason
import com.lagradost.cloudstream3.utils.DataStoreHelper.getResultWatchState
import com.lagradost.cloudstream3.utils.DataStoreHelper.getSubscribedData
import com.lagradost.cloudstream3.utils.DataStoreHelper.getVideoWatchState
import com.lagradost.cloudstream3.utils.DataStoreHelper.getViewPos
import com.lagradost.cloudstream3.utils.DataStoreHelper.removeFavoritesData
import com.lagradost.cloudstream3.utils.DataStoreHelper.removeSubscribedData
import com.lagradost.cloudstream3.utils.DataStoreHelper.setBookmarkedData
import com.lagradost.cloudstream3.utils.DataStoreHelper.setDub
import com.lagradost.cloudstream3.utils.DataStoreHelper.setFavoritesData
import com.lagradost.cloudstream3.utils.DataStoreHelper.setResultEpisode
import com.lagradost.cloudstream3.utils.DataStoreHelper.setResultSeason
import com.lagradost.cloudstream3.utils.DataStoreHelper.setResultWatchState
import com.lagradost.cloudstream3.utils.DataStoreHelper.setSubscribedData
import com.lagradost.cloudstream3.utils.DataStoreHelper.setVideoWatchState
import com.lagradost.cloudstream3.utils.DataStoreHelper.updateSubscribedData
import com.lagradost.cloudstream3.utils.RESULT_EPISODE
import com.lagradost.cloudstream3.utils.RESULT_SEASON
import com.lagradost.cloudstream3.utils.Editor
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.FillerEpisodeCheck
import com.lagradost.cloudstream3.utils.INFER_TYPE
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.UIHelper.navigate
import com.lagradost.cloudstream3.utils.UiText
import com.lagradost.cloudstream3.utils.VIDEO_WATCH_STATE
import com.lagradost.cloudstream3.utils.downloader.DownloadFileManagement.sanitizeFilename
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.getDownloadEpisodeMetadata
import com.lagradost.cloudstream3.ui.download.DOWNLOAD_ACTION_PLAY_FILE
import com.lagradost.cloudstream3.ui.download.DownloadButtonSetup
import com.lagradost.cloudstream3.ui.download.DownloadClickEvent
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects
import com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager
import com.lagradost.cloudstream3.utils.downloader.DownloadUtils.downloadSubtitle
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.lagradost.cloudstream3.utils.txt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** This starts at 1 */
data class EpisodeRange(
    // used to index data
    val startIndex: Int,
    val length: Int,
    // used to display data
    val startEpisode: Int,
    val endEpisode: Int,
)

enum class MetadataField(val displayName: String) {
    PLOT("Plot"),
    POSTER("Poster"),
    BANNER("Banner"),
    ACTORS("Actors"),
    SCORE("Score"),
    STATUS("Status"),
    YEAR("Year"),
    LOGO("Logo")
}

enum class RefreshableField(val displayName: String) {
    SCORE("Score"),
    STATUS("Status"),
    POSTER("Poster"),
    BANNER("Banner"),
    LOGO("Logo")
}

data class AutoResume(
    val season: Int?,
    val episode: Int?,
    val id: Int?,
    val startAction: Int,
)

data class ResultData(
    val url: String,
    val tags: List<String>,
    val actors: List<ActorData>?,
    val actorsText: UiText?,

    val comingSoon: Boolean,
    val backgroundPosterUrl: String?,
    val title: String,
    var syncData: Map<String, String>,

    val posterImage: String?,
    val posterBackgroundImage: String?,
    val logoUrl: String?,
    val plotText: UiText,
    val apiName: UiText,
    val ratingText: UiText?,
    val contentRatingText: UiText?,
    val vpnText: UiText?,
    val metaText: UiText?,
    val durationText: UiText?,
    val onGoingText: UiText?,
    val noEpisodesFoundText: UiText?,
    val titleText: UiText,
    val typeText: UiText,
    val yearText: UiText?,
    val nextAiringDate: UiText?,
    val nextAiringEpisode: UiText?,
    val plotHeaderText: UiText,
    val posterHeaders: Map<String, String>? = null,
)

data class CheckDuplicateData(
    val name: String,
    val year: Int?,
    val syncData: Map<String, String>?
)

enum class LibraryListType {
    BOOKMARKS,
    FAVORITES,
    SUBSCRIPTIONS
}

enum class EpisodeSortType {
    NUMBER_ASC,
    NUMBER_DESC,
    RATING_HIGH_LOW,
    RATING_LOW_HIGH,
    DATE_NEWEST,
    DATE_OLDEST
}

fun txt(status: DubStatus?): UiText? {
    return txt(
        when (status) {
            DubStatus.Dubbed -> R.string.app_dubbed_text
            DubStatus.Subbed -> R.string.app_subbed_text
            else -> null
        }
    )
}

fun LoadResponse.toResultData(repo: APIRepository): ResultData {
    debugAssert({ repo.name != apiName }) {
        "Api returned wrong apiName"
    }

    val actorsList = actors
    val hasActorImages = actorsList?.isNotEmpty() == true && actorsList.firstOrNull()?.actor?.image?.isNotBlank() == true

    var nextAiringEpisode: UiText? = null
    var nextAiringDate: UiText? = null

    if (this is EpisodeResponse) {
        val airing = this.nextAiring
        if (airing != null && airing.unixTime > unixTime) {
            val seconds = airing.unixTime - unixTime
            val days = TimeUnit.SECONDS.toDays(seconds)
            val hours: Long = TimeUnit.SECONDS.toHours(seconds) - days * 24
            val minute =
                TimeUnit.SECONDS.toMinutes(seconds) - TimeUnit.SECONDS.toHours(seconds) * 60
            nextAiringDate = when {
                days > 0 -> {
                    txt(
                        R.string.next_episode_time_day_format,
                        days,
                        hours,
                        minute
                    )
                }

                hours > 0 -> txt(
                    R.string.next_episode_time_hour_format,
                    hours,
                    minute
                )

                minute > 0 -> txt(
                    R.string.next_episode_time_min_format,
                    minute
                )

                else -> null
            }?.also {
                nextAiringEpisode = when (airing.season) {

                    null -> txt(R.string.next_episode_format, airing.episode)
                    else -> txt(R.string.next_season_episode_format, airing.season, airing.episode)
                }
            }
        }
    }
    val dur = duration
    return ResultData(
        syncData = syncData,
        plotHeaderText = txt(
            when (this.type) {
                TvType.Torrent -> R.string.torrent_plot
                else -> R.string.result_plot
            }
        ),
        nextAiringDate = nextAiringDate,
        nextAiringEpisode = nextAiringEpisode,
        posterImage = posterUrl ?: backgroundPosterUrl,
        posterHeaders = posterHeaders,
        posterBackgroundImage = backgroundPosterUrl ?: posterUrl,
        titleText = txt(name),
        url = url,
        tags = tags ?: emptyList(),
        comingSoon = comingSoon,
        actors = if (actorsList.isNullOrEmpty()) null else actorsList,
        actorsText = if (hasActorImages) null else if (actorsList.isNullOrEmpty()) null else txt(
            R.string.cast_format,
            actorsList?.joinToString { it.actor.name }),
        plotText =
            if (plot.isNullOrBlank()) txt(if (this is TorrentLoadResponse) R.string.torrent_no_plot else R.string.normal_no_plot) else txt(
                plot!!
            ),
        backgroundPosterUrl = backgroundPosterUrl,
        logoUrl = logoUrl,
        title = name,
        typeText = txt(
            when (type) {
                TvType.TvSeries -> R.string.tv_series_singular
                TvType.Anime -> R.string.anime_singular
                TvType.OVA -> R.string.ova_singular
                TvType.AnimeMovie -> R.string.movies_singular
                TvType.Cartoon -> R.string.cartoons_singular
                TvType.Documentary -> R.string.documentaries_singular
                TvType.Movie -> R.string.movies_singular
                TvType.Torrent -> R.string.torrent_singular
                TvType.AsianDrama -> R.string.asian_drama_singular
                TvType.Live -> R.string.live_singular
                TvType.Others -> R.string.other_singular
                TvType.NSFW -> R.string.nsfw_singular
                TvType.Music -> R.string.music_singular
                TvType.AudioBook -> R.string.audio_book_singular
                TvType.CustomMedia -> R.string.custom_media_singular
                TvType.Audio -> R.string.audio_singular
                TvType.Podcast -> R.string.podcast_singular
                TvType.Video -> R.string.video_singular
            }
        ),
        yearText = txt(year?.toString()),
        apiName = txt(apiName),
        ratingText = score?.toStringNull(0.1, 10, 1, false, '.')
            ?.let { txt(R.string.rating_format, it) },
        contentRatingText = txt(contentRating),
        vpnText = txt(
            when (repo.vpnStatus) {
                VPNStatus.None -> null
                VPNStatus.Torrent -> R.string.vpn_torrent
                VPNStatus.MightBeNeeded -> R.string.vpn_might_be_needed
            }
        ),
        metaText =
            if (repo.providerType == ProviderType.MetaProvider) txt(R.string.provider_info_meta) else null,
        durationText = if (dur == null || dur <= 0) null else txt(
            secondsToReadable(dur * 60, "0 mins")
        ),
        onGoingText = if (this is EpisodeResponse) {
            txt(
                when (showStatus) {
                    ShowStatus.Ongoing -> R.string.status_ongoing
                    ShowStatus.Completed -> R.string.status_completed
                    else -> null
                }
            )
        } else if (this is ResultViewModel2.LoadResponseFromSearch) {
            txt(
                when (showStatus) {
                    ShowStatus.Ongoing -> R.string.status_ongoing
                    ShowStatus.Completed -> R.string.status_completed
                    else -> null
                }
            )
        } else null,
        noEpisodesFoundText =
            if ((this is TvSeriesLoadResponse && this.episodes.isEmpty()) || (this is AnimeLoadResponse && !this.episodes.any { it.value.isNotEmpty() })) txt(
                R.string.no_episodes_found
            ) else null
    )
}

data class ExtractorSubtitleLink(
    val name: String,
    override val url: String,
    override val referer: String,
    override val headers: Map<String, String> = mapOf()
) : IDownloadableMinimum

fun LoadResponse.getId(): Int {
    // this fixes an issue with outdated api as getLoadResponseIdFromUrl might be fucked
    return (if (this is ResultViewModel2.LoadResponseFromSearch) this.id else null)
        ?: getLoadResponseIdFromUrl(uniqueUrl, apiName)
}

private fun getLoadResponseIdFromUrl(url: String, apiName: String): Int {
    return url.replace(getApiFromNameNull(apiName)?.mainUrl ?: "", "").replace("/", "")
        .hashCode()
}

data class LinkProgress(
    val linksLoaded: Int,
    val subsLoaded: Int,
)

data class ResumeProgress(
    val progress: Int,
    val maxProgress: Int,
    val progressLeft: UiText,
)

data class ResumeWatchingStatus(
    val progress: ResumeProgress?,
    val isMovie: Boolean,
    val result: ResultEpisode,
)

data class LinkLoadingResult(
    val links: List<ExtractorLink>,
    val subs: List<SubtitleData>,
    val syncData: HashMap<String, String>
)

sealed class SelectPopup {
    data class SelectText(
        val text: UiText,
        val options: List<UiText>,
        val callback: (Int?) -> Unit
    ) : SelectPopup()

    data class SelectArray(
        val text: UiText,
        val options: List<Pair<UiText, Int>>,
        val callback: (Int?) -> Unit
    ) : SelectPopup()
}

fun SelectPopup.callback(index: Int?) {
    val ret = transformResult(index)
    return when (this) {
        is SelectPopup.SelectArray -> callback(ret)
        is SelectPopup.SelectText -> callback(ret)
    }
}

fun SelectPopup.transformResult(input: Int?): Int? {
    if (input == null) return null
    return when (this) {
        is SelectPopup.SelectArray -> options.getOrNull(input)?.second
        is SelectPopup.SelectText -> input
    }
}

fun SelectPopup.getTitle(context: Context): String {
    return when (this) {
        is SelectPopup.SelectArray -> text.asString(context)
        is SelectPopup.SelectText -> text.asString(context)
    }
}

fun SelectPopup.getOptions(context: Context): List<String> {
    return when (this) {
        is SelectPopup.SelectArray -> {
            this.options.map { it.first.asString(context) }
        }

        is SelectPopup.SelectText -> options.map { it.asString(context) }
    }
}

data class ExtractedTrailerData(
    var mirros: List<Pair<ExtractorLink,String>>,//Pair of extracted trailer link and original trailer link
    var subtitles: List<SubtitleFile> = emptyList(),
)

class ResultViewModel2 : ViewModel() {
    var currentResponse: LoadResponse? = null
    var originalResponse: LoadResponse? = null
    private val _isMetadataSwapMode = MutableLiveData(false)
    val isMetadataSwapMode: LiveData<Boolean> = _isMetadataSwapMode
    var EPISODE_RANGE_SIZE: Int = 20

    fun clear() {
        android.util.Log.d("[SUBSCRIBE_DEBUG]", "clear() called - clearing currentResponse")
        android.util.Log.d("[SUBSCRIBE_DEBUG]", "clear() - currentResponse before clear: ${currentResponse?.name}, type: ${currentResponse?.javaClass?.simpleName}")
        android.util.Log.d("[SUBSCRIBE_DEBUG]", "clear() - _subscribeStatus.value before clear: ${_subscribeStatus.value}")
        android.util.Log.d("[SUBSCRIBE_DEBUG]", "clear() - justUnsubscribedId before clear: $justUnsubscribedId (NOT clearing to preserve across reload)")
        currentResponse = null
        originalResponse = null
        currentMeta = null
        currentSync = null
        // Don't clear justUnsubscribedId here - it needs to persist across the reload cycle
        _isMetadataSwapMode.postValue(false)
        _recommendations.postValue(emptyList())
        _page.postValue(null)
    }

    fun setMetadataSwapMode(enabled: Boolean) {
        _isMetadataSwapMode.postValue(enabled)
    }

    fun swapAllMetadata(target: LoadResponse, source: LoadResponse, fieldsToSwap: Set<MetadataField> = setOf(*MetadataField.values())): LoadResponse {
        android.util.Log.d("MetadataSwap", "swapAllMetadata called - target: ${target.name}, source: ${source.name}, fieldsToSwap: $fieldsToSwap")
        android.util.Log.d("MetadataSwap", "swapAllMetadata - target actors: ${target.actors?.size}, source actors: ${source.actors?.size}")
        android.util.Log.d("MetadataSwap", "swapAllMetadata - target plot: ${target.plot?.take(30)}, source plot: ${source.plot?.take(30)}")
        val result = mergeMetadataFromLoadResponse(target, source, fieldsToMerge = fieldsToSwap)
        android.util.Log.d("MetadataSwap", "swapAllMetadata - result actors: ${result.actors?.size}, result plot: ${result.plot?.take(30)}")
        return result
    }

    fun hasLoaded(): Boolean {
        return _page.value != null
    }

    
    data class EpisodeIndexer(
        val dubStatus: DubStatus,
        val season: Int,
    )

    data class EpisodeCacheInfo(val id: Int, val episode: Int, val season: Int?, val dubStatus: String)

    /** map<dub, map<season, List<episode>>> */
    private var currentEpisodes: Map<EpisodeIndexer, List<ResultEpisode>> = mapOf()
    private var currentRanges: Map<EpisodeIndexer, List<EpisodeRange>> = mapOf()
    private var currentSeasons: List<Int> = listOf()
    private var currentDubStatus: List<DubStatus> = listOf()
    private var currentMeta: SyncAPI.SyncResult? = null
    private var currentSync: Map<String, String>? = null
    private var currentIndex: EpisodeIndexer? = null
    private var currentSorting: EpisodeSortType? = null
    private var currentRange: EpisodeRange? = null
    private var currentShowFillers: Boolean = false
    var currentRepo: APIRepository? = null
    
    // Track attempted fetches to prevent infinite loops
    private val attemptedFetches = mutableSetOf<Pair<EpisodeIndexer, EpisodeRange>>()
    
    fun loadMoreEpisodes() {
        val indexer = currentIndex ?: return
        val currentEpisodesForIndexer = currentEpisodes[indexer] ?: return

        // Don't load if already fetching
        if (_apiFetchInProgress.value == true) return

        // Calculate next range based on current episodes
        val maxEpisode = currentEpisodesForIndexer.maxOfOrNull { it.episode } ?: return
        val nextStart = maxEpisode + 1
        val nextEnd = nextStart + 19 // Load 20 more episodes

        android.util.Log.d("ApiLoadOnDemand", "loadMoreEpisodes - Loading more episodes for indexer $indexer, range $nextStart-$nextEnd")

        val nextRange = EpisodeRange(
            startIndex = currentEpisodesForIndexer.size,
            length = 20,
            startEpisode = nextStart,
            endEpisode = nextEnd
        )

        // If we already have episodes covering this range (e.g. the full list was
        // loaded upfront), just advance the displayed range without any network call
        if (maxEpisode >= nextRange.startEpisode) {
            android.util.Log.d("ApiLoadOnDemand", "loadMoreEpisodes - episodes already available, advancing display")
            advanceToNextRange(indexer)
            return
        }

        viewModelScope.launchSafe {
            _apiFetchInProgress.postValue(true)
            val success = fetchEpisodesFromApiForRange(indexer, nextRange)
            _apiFetchInProgress.postValue(false)

            if (success) {
                android.util.Log.d("ApiLoadOnDemand", "loadMoreEpisodes - Successfully loaded more episodes, updating UI")
                // Recompute ranges so the newly loaded episodes belong to a range,
                // then display the range containing them
                currentRanges = getRanges(currentEpisodes, EPISODE_RANGE_SIZE)
                val containingRange = currentRanges[indexer]
                    ?.lastOrNull { it.startEpisode <= nextRange.startEpisode }
                    ?: currentRanges[indexer]?.lastOrNull()
                if (containingRange != null) {
                    postEpisodeRange(indexer, containingRange, currentSorting)
                } else {
                    postEpisodeRange(indexer, currentRange, currentSorting)
                }
            } else {
                // Nothing more to fetch — advance to the next already-known range
                advanceToNextRange(indexer)
            }
        }
    }

    /**
     * Advances the displayed episode range to the next one for this indexer, if any.
     */
    private fun advanceToNextRange(indexer: EpisodeIndexer) {
        val next = currentRanges[indexer]?.lastOrNull {
            it.startEpisode > (currentRange?.startEpisode ?: 0)
        }
        if (next != null) {
            android.util.Log.d("ApiLoadOnDemand", "advanceToNextRange - advancing to $next")
            postEpisodeRange(indexer, next, currentSorting)
        }
    }
    // FIX: Made currentId internal to allow access from ResultFragmentPhone for cache updates
    internal var currentId: Int? = null
    private var fillers: HashSet<Int> = hashSetOf()
    private var generator: IGenerator? = null
    private var preferDubStatus: DubStatus? = null
    private var preferStartEpisode: Int? = null
    private var preferStartSeason: Int? = null
    //private val currentIsMovie get() = currentResponse?.isEpisodeBased() == false
    //private val currentHeaderName get() = currentResponse?.name


    private val _page: MutableLiveData<Resource<ResultData>?> =
        MutableLiveData(null)
    val page: LiveData<Resource<ResultData>?> = _page

    private val _episodes: MutableLiveData<Resource<List<ResultEpisode>>?> =
        MutableLiveData(Resource.Loading())

    val _metadataLoading: MutableLiveData<Boolean> = MutableLiveData(false)
    val metadataLoading: LiveData<Boolean> = _metadataLoading

    private val _refreshError: MutableLiveData<String?> = MutableLiveData(null)
    val refreshError: LiveData<String?> = _refreshError

    val episodes: LiveData<Resource<List<ResultEpisode>>?> = _episodes

    private val _movie: MutableLiveData<Resource<Pair<UiText, ResultEpisode>>?> =
        MutableLiveData(null)
    val movie: LiveData<Resource<Pair<UiText, ResultEpisode>>?> = _movie

    private val _episodesCountText: MutableLiveData<UiText?> =
        MutableLiveData(null)
    val episodesCountText: LiveData<UiText?> = _episodesCountText

    private val _trailers: MutableLiveData<List<ExtractedTrailerData>> =
        MutableLiveData(mutableListOf())
    val trailers: LiveData<List<ExtractedTrailerData>> = _trailers

    private val _dubSubSelections: MutableLiveData<List<Pair<UiText?, DubStatus>>> =
        MutableLiveData(emptyList())
    val dubSubSelections: LiveData<List<Pair<UiText?, DubStatus>>> = _dubSubSelections

    private val _rangeSelections: MutableLiveData<List<Pair<UiText?, EpisodeRange>>> =
        MutableLiveData(emptyList())
    val rangeSelections: LiveData<List<Pair<UiText?, EpisodeRange>>> = _rangeSelections

    private val _seasonSelections: MutableLiveData<List<Pair<UiText?, Int>>> =
        MutableLiveData(emptyList())
    val seasonSelections: LiveData<List<Pair<UiText?, Int>>> = _seasonSelections

    // Store all episode IDs for UI selector metadata extraction without loading all episode data
    private var allEpisodeIdsForMetadata: List<String>? = null
    
    // Store lightweight metadata for UI selectors (season, episode, dubStatus) - extracted from all episodes
    private var selectorMetadata: List<EpisodeSelectorMetadata>? = null
    
    // Lightweight metadata structure for UI selectors
    data class EpisodeSelectorMetadata(
        val id: Int,
        val season: Int?,
        val episode: Int,
        val dubStatus: String?
    )

    private val _recommendations: MutableLiveData<List<SearchResponse>> =
        MutableLiveData(emptyList())
    val recommendations: LiveData<List<SearchResponse>> = _recommendations

    private val _selectedRange: MutableLiveData<UiText?> =
        MutableLiveData(null)
    val selectedRange: LiveData<UiText?> = _selectedRange

    private val _selectedSorting: MutableLiveData<UiText?> =
        MutableLiveData(null)
    val selectedSorting: LiveData<UiText?> = _selectedSorting

    private val _selectedSortingIndex: MutableLiveData<Int> =
        MutableLiveData(-1)
    val selectedSortingIndex: LiveData<Int> = _selectedSortingIndex

    private val _sortSelections: MutableLiveData<List<Pair<UiText, EpisodeSortType>>> =
        MutableLiveData(emptyList())
    val sortSelections: LiveData<List<Pair<UiText, EpisodeSortType>>> = _sortSelections

    private val _selectedSeason: MutableLiveData<UiText?> =
        MutableLiveData(null)
    val selectedSeason: LiveData<UiText?> = _selectedSeason

    private val _selectedDubStatus: MutableLiveData<UiText?> = MutableLiveData(null)
    val selectedDubStatus: LiveData<UiText?> = _selectedDubStatus

    private val _selectedRangeIndex: MutableLiveData<Int> =
        MutableLiveData(-1)
    val selectedRangeIndex: LiveData<Int> = _selectedRangeIndex

    private val _selectedSeasonIndex: MutableLiveData<Int> =
        MutableLiveData(-1)
    val selectedSeasonIndex: LiveData<Int> = _selectedSeasonIndex

    private val _selectedDubStatusIndex: MutableLiveData<Int> = MutableLiveData(-1)
    val selectedDubStatusIndex: LiveData<Int> = _selectedDubStatusIndex

    private val _apiFetchInProgress: MutableLiveData<Boolean> = MutableLiveData(false)
    val apiFetchInProgress: LiveData<Boolean> = _apiFetchInProgress

    private val _loadedLinks: MutableLiveData<LinkProgress?> = MutableLiveData(null)
    val loadedLinks: LiveData<LinkProgress?> = _loadedLinks

    private val _resumeWatching: MutableLiveData<ResumeWatchingStatus?> =
        MutableLiveData(null)
    val resumeWatching: LiveData<ResumeWatchingStatus?> = _resumeWatching

    private val _episodeSynopsis: MutableLiveData<String?> = MutableLiveData(null)
    val episodeSynopsis: LiveData<String?> = _episodeSynopsis

    private val _subscribeStatus: MutableLiveData<Boolean?> = MutableLiveData(null)
    val subscribeStatus: LiveData<Boolean?> = _subscribeStatus

    private val _favoriteStatus: MutableLiveData<Boolean?> = MutableLiveData(null)
    val favoriteStatus: LiveData<Boolean?> = _favoriteStatus

    companion object {
        const val TAG = "RVM2"
        private const val CACHE_DEBUG_TAG = "cacheDataDebug"
        // Track if user just unsubscribed to preserve false status across ViewModel recreation
        // This survives clear() and ViewModel recreation caused by reloadLibraryEvent
        private var justUnsubscribedId: Int? = null
        private var justUnsubscribedTime: Long = 0
        private const val UNSUBSCRIBE_WINDOW_MS = 5000 // 5 second window
        
        /**
         * Updates the parent index for O(1) episode lookup
         * Maps parentId -> Set of episode IDs belonging to that parent
         */
        private fun updateParentIndex(parentId: Int, episodeId: String) {
            try {
                val indexKey = "${EPISODE_PARENT_INDEX}_${parentId}"
                val currentIds = getKey<Set<String>>(indexKey) ?: emptySet()
                val updatedIds = currentIds + episodeId
                setKey(indexKey, updatedIds)
                android.util.Log.d("CacheFlow", "updateParentIndex - parentId: $parentId, episodeId: $episodeId, indexKey: $indexKey, currentIds: ${currentIds.size}, updatedIds: ${updatedIds.size}")
            } catch (e: Exception) {
                android.util.Log.e("CacheFlow", "Error updating parent index: ${e.message}", e)
            }
        }
        
        /**
         * Gets episode IDs for a specific parent using the index for O(1) lookup
         * Falls back to full scan if index is missing
         */
        private fun getEpisodesByParentId(parentId: Int): Set<String>? {
            try {
                val indexKey = "${EPISODE_PARENT_INDEX}_${parentId}"
                val episodeIds = getKey<Set<String>>(indexKey)
                android.util.Log.d("CacheFlow", "getEpisodesByParentId - parentId: $parentId, indexKey: $indexKey, episodeIds: ${episodeIds?.size ?: "null"}")
                if (episodeIds != null) {
                    return episodeIds
                }
                return null
            } catch (e: Exception) {
                android.util.Log.e("CacheFlow", "Error getting parent index: ${e.message}", e)
                return null
            }
        }
        
        var sharedOriginalResponse: LoadResponse? = null
        var sharedSwappedResponse: LoadResponse? = null
        var sharedFieldsToSwap: Set<MetadataField>? = null
        var isMetadataSwapActive: Boolean = false
        var selectedProvidersForSwap: Set<String>? = null
        //private const val EPISODE_RANGE_SIZE = 20
        //private const val EPISODE_RANGE_OVERLOAD = 30

        private fun List<SeasonData>?.getSeason(season: Int?): SeasonData? {
            if (season == null) return null
            return this?.firstOrNull { it.season == season }
        }

        fun seasonToTxt(seasonData: SeasonData?, season: Int?): UiText? {
            if (season == 0) {
                return txt(R.string.no_season)
            }

            // If displaySeason is null then only show the name!
            return if (seasonData?.name != null && seasonData.displaySeason == null) {
                txt(seasonData.name)
            } else {
                val suffix = seasonData?.name?.let { " $it" } ?: ""
                txt(
                    R.string.season_format,
                    txt(R.string.season),
                    seasonData?.displaySeason ?: season,
                    suffix
                )
            }
        }

        private fun List<SeasonData>?.getSeasonTxt(season: Int?): UiText? =
            seasonToTxt(getSeason(season), season)


        private fun filterName(name: String?): String? {
            if (name == null) return null
            Regex("^[eE]pisode [0-9]*(.*)").find(name)?.groupValues?.get(1)?.let {
                if (it.isEmpty())
                    return null
            }
            return name
        }

        fun singleMap(ep: ResultEpisode): Map<EpisodeIndexer, List<ResultEpisode>> =
            mapOf(
                EpisodeIndexer(DubStatus.None, 0) to listOf(
                    ep
                )
            )

        private fun getRanges(
            allEpisodes: Map<EpisodeIndexer, List<ResultEpisode>>,
            EPISODE_RANGE_SIZE: Int
        ): Map<EpisodeIndexer, List<EpisodeRange>> {
            return allEpisodes.keys.mapNotNull { index ->
                val episodes =
                    allEpisodes[index] ?: return@mapNotNull null // this should never happened

                // fast case
                val EPISODE_RANGE_OVERLOAD = EPISODE_RANGE_SIZE + 10
                if (episodes.size <= EPISODE_RANGE_OVERLOAD) {
                    return@mapNotNull index to listOf(
                        EpisodeRange(
                            0,
                            episodes.size,
                            episodes.minOf { it.episode },
                            episodes.maxOf { it.episode })
                    )
                }

                if (episodes.isEmpty()) {
                    return@mapNotNull null
                }

                val list = mutableListOf<EpisodeRange>()

                val currentEpisode = episodes.first()
                var currentIndex = 0
                val maxIndex = episodes.size
                var targetEpisode = 0
                var currentMin = currentEpisode.episode
                var currentMax = currentEpisode.episode

                while (currentIndex < maxIndex) {
                    val startIndex = currentIndex
                    targetEpisode += EPISODE_RANGE_SIZE
                    while (currentIndex < maxIndex && episodes[currentIndex].episode <= targetEpisode) {
                        val episodeNumber = episodes[currentIndex].episode
                        if (episodeNumber < currentMin) {
                            currentMin = episodeNumber
                        }
                        if (episodeNumber > currentMax) {
                            currentMax = episodeNumber
                        }
                        ++currentIndex
                    }

                    val length = currentIndex - startIndex
                    if (length <= 0) continue
                    list.add(
                        EpisodeRange(
                            startIndex,
                            length,
                            currentMin,
                            currentMax
                        )
                    )
                    currentMin = Int.MAX_VALUE
                    currentMax = Int.MIN_VALUE
                }

                /*var currentMin = Int.MAX_VALUE
                var currentMax = Int.MIN_VALUE
                var currentStartIndex = 0
                var currentLength = 0
                for (ep in episodes) {
                    val episodeNumber = ep.episode
                    if (episodeNumber < currentMin) {
                        currentMin = episodeNumber
                    } else if (episodeNumber > currentMax) {
                        currentMax = episodeNumber
                    }

                    if (++currentLength >= EPISODE_RANGE_SIZE) {
                        list.add(
                            EpisodeRange(
                                currentStartIndex,
                                currentLength,
                                currentMin,
                                currentMax
                            )
                        )
                        currentMin = Int.MAX_VALUE
                        currentMax = Int.MIN_VALUE
                        currentStartIndex += currentLength
                        currentLength = 0
                    }
                }
                if (currentLength > 0) {
                    list.add(
                        EpisodeRange(
                            currentStartIndex,
                            currentLength,
                            currentMin,
                            currentMax
                        )
                    )
                }*/

                index to list
            }.toMap()
        }
    }

    private val _watchStatus: MutableLiveData<WatchType> = MutableLiveData(WatchType.NONE)
    val watchStatus: LiveData<WatchType> get() = _watchStatus

    private val _selectPopup: MutableLiveData<SelectPopup?> = MutableLiveData(null)
    val selectPopup: LiveData<SelectPopup?> = _selectPopup

    fun updateWatchStatus(
        status: WatchType,
        context: Context?,
        loadResponse: LoadResponse? = null,
        statusChangedCallback: ((statusChanged: Boolean) -> Unit)? = null
    ) {
        val (response, currentId) = loadResponse?.let { load ->
            (load to load.getId())
        } ?: ((currentResponse ?: return) to (currentId ?: return))

        val currentStatus = getResultWatchState(currentId)

        // If the current status is "NONE" and the new status is not "NONE",
        // fetch the bookmarked data to check for duplicates, otherwise set this
        // to an empty list, so that we don't show the duplicate warning dialog,
        // but we still want to update the current bookmark and refresh the data anyway.
        val bookmarkedData = if (currentStatus == WatchType.NONE && status != WatchType.NONE) {
            getAllBookmarkedData()
        } else emptyList()

        checkAndWarnDuplicates(
            context,
            LibraryListType.BOOKMARKS,
            CheckDuplicateData(
                name = response.name,
                year = response.year,
                syncData = response.syncData,
            ),
            bookmarkedData
        ) { shouldContinue: Boolean, duplicateIds: List<Int?> ->
            if (!shouldContinue) return@checkAndWarnDuplicates

            if (duplicateIds.isNotEmpty()) {
                duplicateIds.forEach { duplicateId ->
                    deleteBookmarkedData(duplicateId)
                }
            }

            setResultWatchState(currentId, status.internalId)

            // We don't need to store if WatchType.NONE.
            // The key is removed in setResultWatchState, we don't want to
            // re-add it again here if it was just removed.
            if (status != WatchType.NONE) {
                val current = getBookmarkedData(currentId)
                // Keep keys the existing bookmark has but the response lost (full-map
                // replace would silently drop them); session response wins on conflict
                val mergedSyncData =
                    (current?.syncData ?: emptyMap()) + response.syncData

                setBookmarkedData(
                    currentId,
                    DataStoreHelper.BookmarkedData(
                        current?.bookmarkedTime ?: unixTimeMS,
                        currentId,
                        unixTimeMS,
                        response.name,
                        response.url,
                        response.apiName,
                        response.type,
                        response.posterUrl,
                        response.year,
                        mergedSyncData,
                        plot = response.plot,
                        tags = response.tags,
                        score = response.score
                    )
                )
            }

            if (currentStatus != status) {
                MainActivity.bookmarksUpdatedEvent(true)
                MainActivity.reloadLibraryEvent(true)
            }

            _watchStatus.postValue(status)

            statusChangedCallback?.invoke(true)
        }
    }

    private fun startChromecast(
        activity: Activity?,
        result: ResultEpisode,
        isVisible: Boolean = true
    ) {
        if (activity == null) return
        loadLinks(
            result,
            isVisible = isVisible,
            sourceTypes = LOADTYPE_CHROMECAST,
            isCasting = true
        ) { data ->
            startChromecast(activity, result, data.links, data.subs, 0)
        }
    }

    /**
     * Toggles the subscription status of an item.
     *
     * @param context The context to use for operations.
     * @param statusChangedCallback A callback that is invoked when the subscription status changes.
     *        It provides the new subscription status (true if subscribed, false if unsubscribed, null if action was canceled).
     */
    fun toggleSubscriptionStatus(
        context: Context?,
        statusChangedCallback: ((newStatus: Boolean?) -> Unit)? = null
    ) {
        val isSubscribed = _subscribeStatus.value ?: false
        val response = currentResponse ?: return
        val currentId = currentId ?: return

        android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus ENTRY - isSubscribed: $isSubscribed, response type: ${response::class.simpleName}, currentId: $currentId, response.isEpisodeBased: ${response.isEpisodeBased()}")
        android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus ENTRY - currentResponse: ${currentResponse?.name}, currentResponse type: ${currentResponse?.javaClass?.simpleName}")
        android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus ENTRY - CALL STACK: ${Thread.currentThread().stackTrace.take(10).joinToString("\n") { "    at ${it.className}.${it.methodName}(${it.fileName}:${it.lineNumber})" }}")

        // This might be a bit confusing, but even if the loadresponse is not a EpisodeResponse
        // _subscribeStatus might be true.

        if (isSubscribed) {
            android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus - UNSUBSCRIBE path - removing data for id: $currentId")
            removeSubscribedData(currentId)
            statusChangedCallback?.invoke(false)
            // Always set false on unsubscribe, regardless of response type
            // This ensures the button remains visible for re-subscription
            val newStatus = false
            android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus - UNSUBSCRIBE - posting new status: $newStatus (response type: ${response::class.simpleName})")
            android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus - UNSUBSCRIBE - _subscribeStatus.value before postValue: ${_subscribeStatus.value}")
            android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus - UNSUBSCRIBE - setting companion justUnsubscribedId to: $currentId")
            ResultViewModel2.justUnsubscribedId = currentId
            ResultViewModel2.justUnsubscribedTime = System.currentTimeMillis()
            _subscribeStatus.postValue(newStatus)
            android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus - UNSUBSCRIBE - _subscribeStatus.value after postValue: ${_subscribeStatus.value}")
            MainActivity.reloadLibraryEvent(true)
        } else {
            android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus - SUBSCRIBE path - checking if response is EpisodeResponse")
            if (response !is EpisodeResponse) {
                android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus - SUBSCRIBE - response is NOT EpisodeResponse, returning early")
                return
            }
            android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus - SUBSCRIBE - checking for duplicates")
            checkAndWarnDuplicates(
                context,
                LibraryListType.SUBSCRIPTIONS,
                CheckDuplicateData(
                    name = response.name,
                    year = response.year,
                    syncData = response.syncData,
                ),
                getAllSubscriptions(),
            ) { shouldContinue: Boolean, duplicateIds: List<Int?> ->
                android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus - SUBSCRIBE - duplicate check callback - shouldContinue: $shouldContinue, duplicateIds: $duplicateIds")
                if (!shouldContinue) {
                    android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus - SUBSCRIBE - user cancelled, invoking callback with null")
                    statusChangedCallback?.invoke(null)
                    return@checkAndWarnDuplicates
                }

                if (duplicateIds.isNotEmpty()) {
                    android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus - SUBSCRIBE - removing duplicate entries: $duplicateIds")
                    duplicateIds.forEach { duplicateId ->
                        removeSubscribedData(duplicateId)
                    }
                }

                val current = getSubscribedData(currentId)
                android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus - SUBSCRIBE - existing data for currentId: ${current != null}")

                android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus - SUBSCRIBE - setting subscribed data for id: $currentId, name: ${response.name}")
                setSubscribedData(
                    currentId,
                    DataStoreHelper.SubscribedData(
                        current?.subscribedTime ?: unixTimeMS,
                        response.getAiredLatestEpisodes(),
                        currentId,
                        unixTimeMS,
                        response.name,
                        response.url,
                        response.apiName,
                        response.type,
                        response.posterUrl,
                        response.year,
                        (current?.syncData ?: emptyMap()) + response.syncData,
                        posterHeaders = response.posterHeaders,
                        plot = response.plot,
                        score = response.score,
                        tags = response.tags
                    )
                )

                android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus - SUBSCRIBE - clearing companion justUnsubscribedId (user subscribed again)")
                ResultViewModel2.justUnsubscribedId = null
                ResultViewModel2.justUnsubscribedTime = 0
                android.util.Log.d("[SUBSCRIBE_DEBUG]", "toggleSubscriptionStatus - SUBSCRIBE - posting status: true, invoking callback with true")
                _subscribeStatus.postValue(true)
                statusChangedCallback?.invoke(true)
                MainActivity.reloadLibraryEvent(true)
            }
        }
    }

    private fun getMeta(
        episode: ResultEpisode,
        titleName: String,
        apiName: String,
        currentPoster: String?,
        currentIsMovie: Boolean,
        tvType: TvType,
    ): DownloadObjects.DownloadEpisodeMetadata {
        return DownloadObjects.DownloadEpisodeMetadata(
            episode.id,
            episode.parentId,
            sanitizeFilename(titleName),
            apiName,
            episode.poster ?: currentPoster,
            episode.name,
            if (currentIsMovie) null else episode.season,
            if (currentIsMovie) null else episode.episode,
            tvType,
        )
    }


    /**
     * Toggles the favorite status of an item.
     *
     * @param context The context to use.
     * @param statusChangedCallback A callback that is invoked when the favorite status changes.
     *        It provides the new favorite status (true if added to favorites, false if removed, null if action was canceled).
     */
    fun toggleFavoriteStatus(
        context: Context?,
        statusChangedCallback: ((newStatus: Boolean?) -> Unit)? = null
    ) {
        val isFavorite = _favoriteStatus.value ?: return
        val response = currentResponse ?: return

        val currentId = currentId ?: return

        if (isFavorite) {
            removeFavoritesData(currentId)
            statusChangedCallback?.invoke(false)
            _favoriteStatus.postValue(false)
            MainActivity.reloadLibraryEvent(true)
        } else {
            checkAndWarnDuplicates(
                context,
                LibraryListType.FAVORITES,
                CheckDuplicateData(
                    name = response.name,
                    year = response.year,
                    syncData = response.syncData,
                ),
                getAllFavorites(),
            ) { shouldContinue: Boolean, duplicateIds: List<Int?> ->
                if (!shouldContinue) {
                    statusChangedCallback?.invoke(null)
                    return@checkAndWarnDuplicates
                }

                if (duplicateIds.isNotEmpty()) {
                    duplicateIds.forEach { duplicateId ->
                        removeFavoritesData(duplicateId)
                    }
                }

                val current = getFavoritesData(currentId)

                setFavoritesData(
                    currentId,
                    DataStoreHelper.FavoritesData(
                        current?.favoritesTime ?: unixTimeMS,
                        currentId,
                        unixTimeMS,
                        response.name,
                        response.url,
                        response.apiName,
                        response.type,
                        response.posterUrl,
                        response.year,
                        (current?.syncData ?: emptyMap()) + response.syncData,
                        plot = response.plot,
                        score = response.score,
                        tags = response.tags
                    )
                )

                _favoriteStatus.postValue(true)
                statusChangedCallback?.invoke(true)
                MainActivity.reloadLibraryEvent(true)
            }
        }
    }

    @MainThread
    private fun checkAndWarnDuplicates(
        context: Context?,
        listType: LibraryListType,
        checkDuplicateData: CheckDuplicateData,
        data: List<DataStoreHelper.LibrarySearchResponse>,
        checkDuplicatesCallback: (shouldContinue: Boolean, duplicateIds: List<Int?>) -> Unit
    ) {
        val whitespaceRegex = "\\s+".toRegex()
        fun normalizeString(input: String): String {
            /**
             * Trim the input string and replace consecutive spaces with a single space.
             * This covers some edge-cases where the title does not match exactly across providers,
             * and one provider has the title with an extra whitespace. This is minor enough that
             * it should still match in this case.
             */
            return input.trim().replace(whitespaceRegex, " ")
        }

        val syncData = checkDuplicateData.syncData

        val imdbId = getImdbIdFromSyncData(syncData)
        val tmdbId = getTMDbIdFromSyncData(syncData)
        val malId = syncData?.get(AccountManager.malApi.idPrefix)
        val aniListId = syncData?.get(AccountManager.aniListApi.idPrefix)
        val normalizedName = normalizeString(checkDuplicateData.name)
        val year = checkDuplicateData.year

        val duplicateEntries = data.filter { it: DataStoreHelper.LibrarySearchResponse ->
            val librarySyncData = it.syncData
            val yearCheck = year == it.year || year == null || it.year == null

            val checks = listOf(
                { imdbId != null && getImdbIdFromSyncData(librarySyncData) == imdbId },
                { tmdbId != null && getTMDbIdFromSyncData(librarySyncData) == tmdbId },
                { malId != null && librarySyncData?.get(AccountManager.malApi.idPrefix) == malId },
                { aniListId != null && librarySyncData?.get(AccountManager.aniListApi.idPrefix) == aniListId },
                { normalizedName == normalizeString(it.name) && yearCheck }
            )

            checks.any { it() }
        }

        if (duplicateEntries.isEmpty() || context == null) {
            checkDuplicatesCallback.invoke(true, emptyList())
            return
        }

        val replaceMessage = if (duplicateEntries.size > 1) {
            R.string.duplicate_replace_all
        } else R.string.duplicate_replace

        val message = if (duplicateEntries.size == 1) {
            val list = when (listType) {
                LibraryListType.BOOKMARKS -> getResultWatchState(
                    duplicateEntries[0].id ?: 0
                ).stringRes

                LibraryListType.FAVORITES -> R.string.favorites_list_name
                LibraryListType.SUBSCRIPTIONS -> R.string.subscription_list_name
            }

            context.getString(
                R.string.duplicate_message_single,
                "${normalizeString(duplicateEntries[0].name)} (${context.getString(list)}) — ${duplicateEntries[0].apiName}"
            )
        } else {
            val bulletPoints = duplicateEntries.joinToString("\n") {
                val list = when (listType) {
                    LibraryListType.BOOKMARKS -> getResultWatchState(it.id ?: 0).stringRes
                    LibraryListType.FAVORITES -> R.string.favorites_list_name
                    LibraryListType.SUBSCRIPTIONS -> R.string.subscription_list_name
                }

                "• ${it.apiName}: ${normalizeString(it.name)} (${context.getString(list)})"
            }

            context.getString(R.string.duplicate_message_multiple, bulletPoints)
        }

        val builder: AlertDialog.Builder = AlertDialog.Builder(context)

        val dialogClickListener =
            DialogInterface.OnClickListener { _, which ->
                when (which) {
                    DialogInterface.BUTTON_POSITIVE -> {
                        checkDuplicatesCallback.invoke(true, emptyList())
                    }

                    DialogInterface.BUTTON_NEGATIVE -> {
                        checkDuplicatesCallback.invoke(false, emptyList())
                    }

                    DialogInterface.BUTTON_NEUTRAL -> {
                        checkDuplicatesCallback.invoke(true, duplicateEntries.map { it.id })
                    }
                }
            }

        builder.setTitle(R.string.duplicate_title)
            .setMessage(message)
            .setPositiveButton(R.string.duplicate_add, dialogClickListener)
            .setNegativeButton(R.string.duplicate_cancel, dialogClickListener)
            .setNeutralButton(replaceMessage, dialogClickListener)
            .show().setDefaultFocus()
    }

    private fun getImdbIdFromSyncData(syncData: Map<String, String>?): String? {
        return safe {
            val imdbId = readIdFromString(
                syncData?.get(AccountManager.simklApi.idPrefix)
            )[SimklSyncServices.Imdb]
            if (imdbId == "null") null else imdbId
        }
    }

    private fun getTMDbIdFromSyncData(syncData: Map<String, String>?): String? {
        return safe {
            val tmdbId = readIdFromString(
                syncData?.get(AccountManager.simklApi.idPrefix)
            )[SimklSyncServices.Tmdb]
            if (tmdbId == "null") null else tmdbId
        }
    }

    private fun startChromecast(
        activity: Activity?,
        result: ResultEpisode,
        links: List<ExtractorLink>,
        subs: List<SubtitleData>,
        startIndex: Int,
    ) {
        if (activity == null) return
        val response = currentResponse ?: return
        val eps = currentEpisodes[currentIndex ?: return] ?: return
        // ResultEpisode.index spans all seasons; Cast indexes this season's list.
        val castEpisodeIndex = eps.indexOfFirst { it.id == result.id }
        if (castEpisodeIndex < 0) return

        // Main needed because getCastSession needs to be on main thread
        main {
            activity.getCastSession()?.startCast(
                response.apiName,
                response.isMovie(),
                response.name,
                response.posterUrl,
                castEpisodeIndex,
                eps,
                links,
                subs,
                startTime = result.getRealPosition(),
                startIndex = startIndex
            )
        }
    }

    fun cancelLinks() {
        currentLoadLinkJob?.cancel()
        currentLoadLinkJob = null
        _loadedLinks.postValue(null)
    }

    fun postPopup(text: UiText, options: List<UiText>, callback: suspend (Int?) -> Unit) {
        _selectPopup.postValue(
            SelectPopup.SelectText(
                text,
                options
            ) { value ->
                viewModelScope.launchSafe {
                    _selectPopup.postValue(null)
                    callback.invoke(value)
                }
            }
        )
    }

    @JvmName("postPopupArray")
    private fun postPopup(
        text: UiText,
        options: List<Pair<UiText, Int>>,
        callback: suspend (Int?) -> Unit
    ) {
        _selectPopup.postValue(
            SelectPopup.SelectArray(
                text,
                options,
            ) { value ->
                viewModelScope.launchSafe {
                    _selectPopup.postValue(null)
                    callback.invoke(value)
                }
            }
        )
    }

    private fun loadLinks(
        result: ResultEpisode,
        isVisible: Boolean,
        sourceTypes: Set<ExtractorLinkType> = LOADTYPE_ALL,
        clearCache: Boolean = false,
        isCasting: Boolean = false,
        work: suspend (CoroutineScope.(LinkLoadingResult) -> Unit)
    ) {
        currentLoadLinkJob?.cancel()
        currentLoadLinkJob = ioSafe {
            val parentJob = this.coroutineContext.job
            launch {
                val links = loadLinks(
                    result,
                    isVisible = isVisible,
                    sourceTypes = sourceTypes,
                    clearCache = clearCache,
                    isCasting = isCasting
                )
                // Cancel child = skip link loading
                // Cancel parent = dismiss dialog
                if (parentJob.isCancelled) {
                    return@launch
                }
                work(links)
            }
        }
    }

    private var currentLoadLinkJob: Job? = null
    private fun acquireSingleLink(
        result: ResultEpisode,
        sourceTypes: Set<ExtractorLinkType>,
        text: UiText,
        isCasting: Boolean = false,
        callback: (Pair<LinkLoadingResult, Int>) -> Unit
    ) {
        // TODO Add skip loading here
        loadLinks(result, isVisible = true, sourceTypes, isCasting = isCasting) { links ->
            // Could not find a better way to do this
            //val context = CloudStreamApp.context
            postPopup(
                text,
                links.links.map { txt("${it.name} ${Qualities.getStringByInt(it.quality)}") }
                /*.amap {
                val size =
                    it.getVideoSize()?.let { size -> " " + formatFileSize(context, size) } ?: ""
                txt("${it.name} ${Qualities.getStringByInt(it.quality)}$size")
                }*/) {
                callback.invoke(links to (it ?: return@postPopup))
            }
        }
    }

    private fun acquireSingleSubtitle(
        result: ResultEpisode,
        text: UiText,
        callback: (Pair<LinkLoadingResult, Int>) -> Unit,
    ) {
        loadLinks(result, isVisible = true) { links ->
            postPopup(
                text,
                links.subs.map { txt(it.name) })
            {
                callback.invoke(links to (it ?: return@postPopup))
            }
        }
    }

    fun skipLoading() {
        currentLoadLinkJob?.cancelChildren()
        currentLoadLinkJob = null
    }

    private suspend fun CoroutineScope.loadLinks(
        result: ResultEpisode,
        isVisible: Boolean,
        sourceTypes: Set<ExtractorLinkType> = LOADTYPE_ALL,
        clearCache: Boolean = false,
        isCasting: Boolean = false
    ): LinkLoadingResult {
        val tempGenerator = RepoLinkGenerator(listOf(result))

        val links: MutableSet<ExtractorLink> = mutableSetOf()
        val subs: MutableSet<SubtitleData> = mutableSetOf()
        fun updatePage() {
            if (isVisible && isActive) {
                _loadedLinks.postValue(LinkProgress(links.size, subs.size))
            }
        }
        try {
            updatePage()
            tempGenerator.generateLinks(
                clearCache,
                sourceTypes = sourceTypes,
                callback = { (link, _) ->
                    if (link != null) {
                        links += link
                        updatePage()
                    }
                },
                subtitleCallback = { sub ->
                    subs += sub
                    updatePage()
                },
                isCasting = isCasting
            )
        } catch (e: CancellationException) {
            // Do nothing
        } catch (e: Exception) {
            logError(e)
        } finally {
            _loadedLinks.postValue(null)
        }

        return LinkLoadingResult(
            sortUrls(links),
            sortSubs(subs),
            HashMap(currentResponse?.syncData ?: emptyMap())
        )
    }

    fun handleAction(click: EpisodeClickEvent) =
        viewModelScope.launchSafe {
            handleEpisodeClickEvent(click)
        }

    fun releaseEpisodeSynopsis() {
        _episodeSynopsis.postValue(null)
    }

    private fun markEpisodes(
        editor: Editor,
        episodeIds: Array<String>,
        watchState: VideoWatchState
    ) {
        val watchStateString = com.lagradost.cloudstream3.mapper.writeValueAsString(watchState)
        episodeIds.forEach {
            if (getVideoWatchState(it.toInt()) != watchState) {
                editor.setKeyRaw(
                    getFolderName("$currentAccount/$VIDEO_WATCH_STATE", it),
                    watchStateString
                )
            }
        }
    }

    private fun getEpisodesIdsBySeason(season: Int): HashMap<Int, Array<String>> {
        val result = currentEpisodes.entries
            .asSequence()
            .filter { it.key.season <= season && it.key.dubStatus == preferDubStatus }
            .flatMap { entry ->
                entry.value.asSequence().map { entry.key.season to it.id.toString() }
            }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, ids) -> ids.toTypedArray() }
            .toMap(HashMap())

        if (season != 0) {
            result.remove(0)
        }
        return result
    }


    private suspend fun handleEpisodeClickEvent(click: EpisodeClickEvent) {
        when (click.action) {
            ACTION_SHOW_OPTIONS -> {
                val options = mutableListOf<Pair<UiText, Int>>()

                if (activity?.isConnectedToChromecast() == true) {
                    options.addAll(
                        listOf(
                            txt(R.string.episode_action_chromecast_episode) to ACTION_CHROME_CAST_EPISODE,
                            txt(R.string.episode_action_chromecast_mirror) to ACTION_CHROME_CAST_MIRROR,
                        )
                    )
                }

                options.add(txt(R.string.episode_action_play_in_app) to ACTION_PLAY_EPISODE_IN_PLAYER)
                options.addAll(
                    listOf(
                        txt(R.string.episode_action_auto_download) to ACTION_DOWNLOAD_EPISODE,
                        txt(R.string.episode_action_download_mirror) to ACTION_DOWNLOAD_MIRROR,
                        txt(R.string.episode_action_download_subtitle) to ACTION_DOWNLOAD_EPISODE_SUBTITLE_MIRROR,
                        txt(R.string.episode_action_reload_links) to ACTION_RELOAD_EPISODE,
                    )
                )

                options.addAll(
                    VideoClickActionHolder.makeOptionMap(activity, click.data)
                )

                // Do not add mark as watched on movies
                if (!listOf(TvType.Movie, TvType.AnimeMovie).contains(click.data.tvType)) {
                    val isWatched =
                        getVideoWatchState(click.data.id) == VideoWatchState.Watched

                    val watchedText = if (isWatched) R.string.action_remove_from_watched
                    else R.string.action_mark_as_watched

                    val markUpToText =
                        if (isWatched) R.string.action_remove_mark_watched_up_to_this_episode
                        else R.string.action_mark_watched_up_to_this_episode

                    options.add(txt(watchedText) to ACTION_MARK_AS_WATCHED)

                    options.add(txt(markUpToText) to ACTION_MARK_WATCHED_UP_TO_THIS_EPISODE)
                }
                postPopup(
                    txt(
                        activity?.getNameFull(
                            click.data.name,
                            click.data.episode,
                            click.data.season
                        ) ?: ""
                    ), // TODO FIX
                    options
                ) { result ->
                    handleEpisodeClickEvent(
                        click.copy(action = result ?: return@postPopup)
                    )
                }
            }

            ACTION_CLICK_DEFAULT -> {
                activity?.let { ctx ->
                    if (ctx.isConnectedToChromecast()) {
                        handleEpisodeClickEvent(
                            click.copy(action = ACTION_CHROME_CAST_EPISODE)
                        )
                    } else {
                        // Check if the episode is downloaded locally
                        var fileInfo = VideoDownloadManager.getDownloadFileInfo(
                            ctx,
                            click.data.id
                        )
                        var length = fileInfo?.fileLength ?: 0
                        
                        // Validate that cached file belongs to current show
                        // Episode IDs can be same across shows, so verify path matches
                        // Accept files even if length is -1 (content URIs)
                        if ((length > 0 || length == -1L) && fileInfo != null) {
                            val cachedPath = fileInfo.path.toString()
                            // Skip folder validation for content URIs (they're already scoped to the correct tree)
                            if (!cachedPath.startsWith("content://")) {
                                // Derive the expected folder from the CACHED header first —
                                // currentResponse can be null/unset at click time, which
                                // made this validate against "Anime/Unknown" and wrongly
                                // reject a perfectly good download.
                                val parentHeader = click.data.parentId?.let { pid ->
                                    getKey<DownloadObjects.DownloadHeaderCached>(DOWNLOAD_HEADER_CACHE, pid.toString())
                                }
                                val showType = parentHeader?.type ?: currentResponse?.type ?: TvType.Anime
                                val showName = parentHeader?.name ?: currentResponse?.name ?: "Unknown"
                                val expectedFolder = com.lagradost.cloudstream3.utils.downloader.DownloadFileManagement.getFolder(
                                    showType, showName
                                )
                                if (!cachedPath.contains(expectedFolder, ignoreCase = true)) {
                                    android.util.Log.d("LocalLibraryTest", "Cached file doesn't match current show! Expected: $expectedFolder, Got: $cachedPath")
                                    // Non-destructive: keep the record so the fallback
                                    // scan below can still find and play the file.
                                    fileInfo = null
                                    length = 0
                                }
                            }
                        }
                        
                        // FALLBACK FOR LOCAL LIBRARY: If VideoDownloadManager failed (e.g. database got wiped), 
                        // manually check if the file exists in the standard local library folder.
                        if (length <= 0) {
                            try {
                                val diagInfo = fileInfo
                                android.util.Log.d(
                                    "LocalLibraryTest",
                                    "CLICK id=${click.data.id} fileInfo=${diagInfo != null} " +
                                        "path=${diagInfo?.path}"
                                )
                                // Use the app's configured download path from settings
                                val (baseFile, basePath) = with(ctx) {
                                    com.lagradost.cloudstream3.utils.downloader.DownloadFileManagement.run {
                                        getBasePath()
                                    }
                                }
                                
                                // Use DownloadFileManagement to construct the correct folder path
                                val folderPath = com.lagradost.cloudstream3.utils.downloader.DownloadFileManagement.getFolder(
                                    currentResponse?.type ?: TvType.Anime,
                                    currentResponse?.name ?: "Unknown"
                                )
                                
                                android.util.Log.d("LocalLibraryTest", "Attempting manual check. Base file: ${baseFile?.filePath()} | Folder path: $folderPath")

                                // The download base may already BE the type folder
                                // (user picked the "Anime" folder as the download path),
                                // so "Anime/<name>" under it is wrong — try the bare name too.
                                val candidatePaths = listOf(
                                    folderPath,
                                    folderPath.removePrefix("Anime/"),
                                    folderPath.removePrefix("Anime\\"),
                                )
                                var targetDir: com.lagradost.safefile.SafeFile? = null
                                for (candidate in candidatePaths) {
                                    targetDir = baseFile?.gotoDirectory(candidate, false)
                                    if (targetDir?.exists() == true) break
                                }

                                android.util.Log.d("LocalLibraryTest", "Target dir exists: ${targetDir?.exists()}")
                                
                                if (targetDir != null && targetDir.exists() == true) {
                                    // List all files in the directory using SafeFile API
                                    val allFiles = targetDir.listFiles()
                                    val fileNames = allFiles?.map { it.name() }?.joinToString(", ")
                                    android.util.Log.d("LocalLibraryTest", "Files found: $fileNames")
                                    
                                    // Smart detection: Find file matching episode number
                                    val targetEpisode = click.data.episode
                                    val targetSeason = click.data.season
                                    
                                    val matchingFile = allFiles?.firstOrNull { file ->
                                        val name = file.name() ?: return@firstOrNull false
                                        val lowerName = name.lowercase()
                                        
                                        android.util.Log.d("LocalLibraryTest", "Checking file: $name against episode $targetEpisode")
                                        
                                        // Pattern 1: Episode X (any format)
                                        val hasEpisode = lowerName.contains("episode $targetEpisode") ||
                                                        lowerName.contains("episode${targetEpisode}") ||
                                                        lowerName.matches(Regex(".*[^0-9]${targetEpisode}[^0-9].*"))
                                        
                                        // Pattern 2: S01E01 format
                                        val seasonEpPattern = if (targetSeason != null) {
                                            lowerName.contains("s${targetSeason}e$targetEpisode")
                                        } else false
                                        
                                        // Pattern 3: Just the number at start (e.g., "1. Title", "01 Title")
                                        val startsWithEp = lowerName.startsWith("$targetEpisode.") ||
                                                          lowerName.startsWith("$targetEpisode ") ||
                                                          lowerName.matches(Regex("^${targetEpisode}[.\\s].*")) ||
                                                          lowerName.matches(Regex("^0*${targetEpisode}[.\\s].*"))
                                        
                                        val matched = hasEpisode || seasonEpPattern || startsWithEp
                                        if (matched) {
                                            android.util.Log.d("LocalLibraryTest", "Matched file: $name")
                                        }
                                        matched
                                    }
                                    
                                    if (matchingFile != null && matchingFile.exists() == true) {
                                        length = matchingFile.length() ?: 0L
                                        android.util.Log.d("LocalLibraryTest", "Smart match found: ${matchingFile.name()} with length: $length")
                                        
                                        // For content URIs, find the actual video file inside the directory
                                        try {
                                            val fileUri = matchingFile.uriOrThrow()
                                            android.util.Log.d("LocalLibraryTest", "File URI: $fileUri")
                                            val isContentUri = fileUri.toString().startsWith("content://")
                                            android.util.Log.d("LocalLibraryTest", "Is content URI: $isContentUri")
                                            
                                            if (isContentUri) {
                                                // Check if this is a directory (EISDIR error)
                                                val actualFileUri = if (matchingFile.isDirectory() == true) {
                                                    // List files in directory and find the video file
                                                    android.util.Log.d("LocalLibraryTest", "File is a directory, listing contents")
                                                    val filesInDir = matchingFile.listFiles()
                                                    android.util.Log.d("LocalLibraryTest", "Files in directory: ${filesInDir?.map { it.name() }?.joinToString(", ")}")
                                                    
                                                    // Find video file (mp4, mkv, webm, etc.)
                                                    val videoFile = filesInDir?.firstOrNull { file ->
                                                        val name = file.name()?.lowercase() ?: ""
                                                        name.endsWith(".mp4") || name.endsWith(".mkv") || 
                                                        name.endsWith(".webm") || name.endsWith(".avi") ||
                                                        name.endsWith(".m4v") || name.endsWith(".mov")
                                                    }
                                                    
                                                    if (videoFile != null) {
                                                        android.util.Log.d("LocalLibraryTest", "Found video file: ${videoFile.name()}")
                                                        videoFile.uriOrThrow()
                                                    } else {
                                                        android.util.Log.e("LocalLibraryTest", "No video file found in directory")
                                                        fileUri
                                                    }
                                                } else {
                                                    fileUri
                                                }
                                                
                                                // First, cache the new DownloadedFileInfo (prevents race condition)
                                                // Old data will be overwritten, no need to explicitly remove
                                                CloudStreamApp.setKey(
                                                    VideoDownloadManager.KEY_DOWNLOAD_INFO,
                                                    click.data.id.toString(),
                                                    DownloadObjects.DownloadedFileInfo(
                                                        totalBytes = -1,
                                                        relativePath = folderPath,
                                                        displayName = matchingFile.name() ?: "episode_$targetEpisode",
                                                        basePath = basePath,
                                                        linkHash = 0,
                                                        extraInfo = actualFileUri.toString() // Store full content URI here
                                                    )
                                                )
                                                android.util.Log.d("LocalLibraryTest", "Updated DownloadedFileInfo cache with content URI in extraInfo")
                                                
                                                // Then cache the content URI in a separate key
                                                CloudStreamApp.setKey(
                                                    "CONTENT_URI_${click.data.id}",
                                                    actualFileUri.toString()
                                                )
                                                android.util.Log.d("LocalLibraryTest", "Cached content URI: $actualFileUri")
                                                
                                                // Update download status to IsDone so entry shows as downloaded
                                                com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.setDownloadStatus(
                                                    click.data.id,
                                                    com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.DownloadType.IsDone,
                                                    ctx
                                                )
                                                android.util.Log.d("LocalLibraryTest", "Updated downloadStatus to IsDone for episode ${click.data.id}")
                                                
                                                length = -1L // Signal to use direct playback
                                            } else {
                                                // Clear old cache to avoid stale data
                                                CloudStreamApp.removeKey(VideoDownloadManager.KEY_DOWNLOAD_INFO, click.data.id.toString())
                                                
                                                // Create a temporary DownloadedFileInfo for playback
                                                CloudStreamApp.setKey(
                                                    VideoDownloadManager.KEY_DOWNLOAD_INFO,
                                                    click.data.id.toString(),
                                                    DownloadObjects.DownloadedFileInfo(
                                                        totalBytes = length,
                                                        relativePath = folderPath,
                                                        displayName = matchingFile.name() ?: "episode_$targetEpisode.mp4",
                                                        basePath = basePath,
                                                        linkHash = 0
                                                    )
                                                )
                                                
                                                // Update download status to IsDone so entry shows as downloaded
                                                com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.downloadStatus[click.data.id] = 
                                                    com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.DownloadType.IsDone
                                                // Persist download status to storage
                                                CloudStreamApp.setKey(
                                                    com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.KEY_DOWNLOAD_STATUS,
                                                    click.data.id.toString(),
                                                    com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.DownloadType.IsDone.name
                                                )
                                                android.util.Log.d("LocalLibraryTest", "Updated downloadStatus to IsDone for episode ${click.data.id}")
                                            }
                                        } catch (e: Exception) {
                                            android.util.Log.e("LocalLibraryTest", "Error getting file URI", e)
                                            // Clear old cache to avoid stale data
                                            CloudStreamApp.removeKey(VideoDownloadManager.KEY_DOWNLOAD_INFO, click.data.id.toString())
                                            // Fallback to regular caching
                                            CloudStreamApp.setKey(
                                                VideoDownloadManager.KEY_DOWNLOAD_INFO,
                                                click.data.id.toString(),
                                                DownloadObjects.DownloadedFileInfo(
                                                    totalBytes = length,
                                                    relativePath = folderPath,
                                                    displayName = matchingFile.name() ?: "episode_$targetEpisode.mp4",
                                                    basePath = basePath,
                                                    linkHash = 0
                                                )
                                            )
                                            
                                            // Update download status to IsDone so entry shows as downloaded
                                            com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.downloadStatus[click.data.id] = 
                                                com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.DownloadType.IsDone
                                        }
                                        
                                        // Also cache episode info for next episode navigation
                                        val parentId = click.data.parentId ?: currentResponse?.getId() ?: 0
                                        android.util.Log.d("LocalLibraryTest", "Caching episode - id: ${click.data.id}, name: ${click.data.name}, airDate: ${click.data.airDate}, score: ${click.data.score}")
                                        val existingEpForMain = CloudStreamApp.getKey<DownloadObjects.DownloadEpisodeCached>(
                                            DOWNLOAD_EPISODE_CACHE, click.data.id.toString()
                                        )
                                        CloudStreamApp.setKey(
                                            DOWNLOAD_EPISODE_CACHE,
                                            click.data.id.toString(),
                                            existingEpForMain?.copy(
                                                name = click.data.name ?: "Episode ${click.data.episode}",
                                                poster = click.data.poster,
                                                episode = click.data.episode,
                                                season = click.data.season,
                                                score = click.data.score,
                                                description = click.data.description,
                                                date = click.data.airDate,
                                                cacheTime = System.currentTimeMillis(),
                                                dubStatus = click.data.dubStatus?.name,
                                                data = click.data.data
                                            ) ?: DownloadObjects.DownloadEpisodeCached(
                                                name = click.data.name ?: "Episode ${click.data.episode}",
                                                poster = click.data.poster,
                                                episode = click.data.episode,
                                                season = click.data.season,
                                                id = click.data.id,
                                                parentId = parentId,
                                                score = click.data.score,
                                                description = click.data.description,
                                                date = click.data.airDate,
                                                cacheTime = System.currentTimeMillis(),
                                                dubStatus = click.data.dubStatus?.name,
                                                data = click.data.data
                                            )
                                        )
                                        
                                        // Cache header info for the series
                                        val response = currentResponse
                                        val cachedScore = response?.score?.toInt()
                                        val cachedShowStatus = if (response is AnimeLoadResponse) response.showStatus?.name else if (response is TvSeriesLoadResponse) response.showStatus?.name else if (response is LoadResponseFromSearch) response.showStatus?.name else null
                                        val cachedYear = response?.year
                                        val cachedActors = response?.actors?.map { actorData ->
                                            "${actorData.actor.name}|${actorData.actor.image}|${actorData.role?.name}|${actorData.roleString}|${actorData.voiceActor?.name}|${actorData.voiceActor?.image}"
                                        }
                                        android.util.Log.d("LocalLibraryTest", "Caching header - score: $cachedScore, showStatus: $cachedShowStatus, year: $cachedYear, actors: $cachedActors")
                                        
                                        // Extract season metadata from response
                                        val extractionStartTime = System.currentTimeMillis()
                                        val seasonMetadata = mutableMapOf<Int, DownloadObjects.SeasonMetadata>()
                                        var totalSeasons = 0
                                        
                                        android.util.Log.d("SeasonMetadata", "[DOWNLOAD PATH] Starting season metadata extraction - response type: ${response?.javaClass?.simpleName}")
                                        
                                        when (response) {
                                            is TvSeriesLoadResponse -> {
                                                val seasonNamesList = response.seasonNames
                                                android.util.Log.d("SeasonMetadata", "[DOWNLOAD PATH] TvSeriesLoadResponse - seasonNames: ${seasonNamesList?.size ?: 0}, episodes: ${response.episodes.size}")
                                                if (seasonNamesList != null && seasonNamesList.isNotEmpty()) {
                                                    totalSeasons = seasonNamesList.size
                                                    seasonNamesList.forEach { seasonData ->
                                                        val episodes = response.episodes
                                                            .filter { it.season == seasonData.season }
                                                            .mapNotNull { it.episode }
                                                        seasonMetadata[seasonData.season] = DownloadObjects.SeasonMetadata(
                                                            episodeCount = episodes.size,
                                                            episodes = episodes
                                                        )
                                                    }
                                                } else {
                                                    // Fallback: Extract totalSeasons from episodes when seasonNames is null/empty
                                                    android.util.Log.d("SeasonMetadata", "[DOWNLOAD PATH] seasonNames is null/empty, extracting from episodes")
                                                    val maxSeason = response.episodes.mapNotNull { it.season }.maxOrNull() ?: 0
                                                    totalSeasons = maxSeason
                                                    android.util.Log.d("SeasonMetadata", "[DOWNLOAD PATH] Extracted totalSeasons from episodes: $totalSeasons")
                                                    // Group episodes by season for metadata
                                                    val episodesBySeason = response.episodes.groupBy { it.season ?: 0 }
                                                    episodesBySeason.forEach { (season, episodes) ->
                                                        seasonMetadata[season] = DownloadObjects.SeasonMetadata(
                                                            episodeCount = episodes.size,
                                                            episodes = episodes.mapNotNull { it.episode }
                                                        )
                                                    }
                                                }
                                            }
                                            is AnimeLoadResponse -> {
                                                val allEpisodes = response.episodes.values.flatten()
                                                val seasonNamesList = response.seasonNames
                                                android.util.Log.d("SeasonMetadata", "[DOWNLOAD PATH] AnimeLoadResponse - seasonNames: ${seasonNamesList?.size ?: 0}, episodes: ${allEpisodes.size}")
                                                if (seasonNamesList != null && seasonNamesList.isNotEmpty()) {
                                                    totalSeasons = seasonNamesList.size
                                                    seasonNamesList.forEach { seasonData ->
                                                        val episodes = allEpisodes
                                                            .filter { it.season == seasonData.season }
                                                            .mapNotNull { it.episode }
                                                        seasonMetadata[seasonData.season] = DownloadObjects.SeasonMetadata(
                                                            episodeCount = episodes.size,
                                                            episodes = episodes
                                                        )
                                                    }
                                                } else {
                                                    // Fallback: Extract totalSeasons from episodes when seasonNames is null/empty
                                                    android.util.Log.d("SeasonMetadata", "[DOWNLOAD PATH] seasonNames is null/empty, extracting from episodes")
                                                    val maxSeason = allEpisodes.mapNotNull { it.season }.maxOrNull() ?: 0
                                                    totalSeasons = maxSeason
                                                    android.util.Log.d("SeasonMetadata", "[DOWNLOAD PATH] Extracted totalSeasons from episodes: $totalSeasons")
                                                    // Group episodes by season for metadata
                                                    val episodesBySeason = allEpisodes.groupBy { it.season ?: 0 }
                                                    episodesBySeason.forEach { (season, episodes) ->
                                                        seasonMetadata[season] = DownloadObjects.SeasonMetadata(
                                                            episodeCount = episodes.size,
                                                            episodes = episodes.mapNotNull { it.episode }
                                                        )
                                                    }
                                                }
                                            }
                                            else -> {
                                                android.util.Log.w("SeasonMetadata", "[DOWNLOAD PATH] Unknown response type: ${response?.javaClass?.simpleName}")
                                            }
                                        }
                                        
                                        val extractionDuration = System.currentTimeMillis() - extractionStartTime
                                        android.util.Log.d("SeasonMetadata", "[DOWNLOAD PATH] Extraction completed - duration: ${extractionDuration}ms, totalSeasons: $totalSeasons, seasonMetadata size: ${seasonMetadata.size}")
                                        android.util.Log.d("LocalLibraryTest", "Extracted season metadata: $totalSeasons seasons, ${seasonMetadata.size} seasons with metadata")
                                        
                                        android.util.Log.d("SeasonMetadata", "[DOWNLOAD PATH] Caching header - cacheKey: $parentId, totalSeasons: $totalSeasons, seasonMetadata size: ${seasonMetadata.size}")
                                        val existingLocalHeader = CloudStreamApp.getKey<DownloadObjects.DownloadHeaderCached>(
                                            DOWNLOAD_HEADER_CACHE, parentId.toString()
                                        )
                                        CloudStreamApp.setKey(
                                            DOWNLOAD_HEADER_CACHE,
                                            parentId.toString(),
                                            existingLocalHeader?.copy(
                                                apiName = response?.apiName ?: "Local",
                                                url = response?.url ?: "",
                                                type = response?.type ?: TvType.Anime,
                                                name = response?.name ?: "Unknown",
                                                poster = response?.posterUrl,
                                                backgroundPosterUrl = response?.backgroundPosterUrl,
                                                logoUrl = response?.logoUrl,
                                                plot = response?.plot,
                                                score = cachedScore,
                                                showStatus = cachedShowStatus,
                                                year = cachedYear,
                                                episodeCount = if (response is AnimeLoadResponse) response.episodes.values.flatten().size else if (response is TvSeriesLoadResponse) response.episodes.size else null,
                                                date = null,
                                                actors = cachedActors,
                                                tags = response?.tags,
                                                cacheTime = System.currentTimeMillis(),
                                                metadataOnlyMode = false,
                                                syncData = response?.syncData,
                                                totalSeasons = totalSeasons,
                                                seasonMetadata = seasonMetadata,
                                                recommendations = existingLocalHeader.recommendations ?: response?.recommendations?.map { rec ->
                                                    DownloadObjects.CachedSearchResponse(
                                                        name = rec.name,
                                                        url = rec.url,
                                                        apiName = rec.apiName,
                                                        posterUrl = rec.posterUrl,
                                                        type = rec.type ?: TvType.Movie
                                                    )
                                                }
                                            ) ?: DownloadObjects.DownloadHeaderCached(
                                                apiName = response?.apiName ?: "Local",
                                                url = response?.url ?: "",
                                                type = response?.type ?: TvType.Anime,
                                                name = response?.name ?: "Unknown",
                                                poster = response?.posterUrl,
                                                backgroundPosterUrl = response?.backgroundPosterUrl,
                                                logoUrl = response?.logoUrl,
                                                plot = response?.plot,
                                                score = cachedScore,
                                                showStatus = cachedShowStatus,
                                                year = cachedYear,
                                                episodeCount = if (response is AnimeLoadResponse) response.episodes.values.flatten().size else if (response is TvSeriesLoadResponse) response.episodes.size else null,
                                                date = null,
                                                actors = cachedActors,
                                                tags = response?.tags,
                                                cacheTime = System.currentTimeMillis(),
                                                metadataOnlyMode = false,
                                                syncData = response?.syncData,
                                                totalSeasons = totalSeasons,
                                                seasonMetadata = seasonMetadata,
                                                recommendations = response?.recommendations?.map { rec ->
                                                    DownloadObjects.CachedSearchResponse(
                                                        name = rec.name,
                                                        url = rec.url,
                                                        apiName = rec.apiName,
                                                        posterUrl = rec.posterUrl,
                                                        type = rec.type ?: TvType.Movie
                                                    )
                                                },
                                                id = parentId
                                            )
                                        )
                                    } else {
                                        // Try alternative file name patterns
                                        val fallbackNames = listOf(
                                            "Episode ${click.data.episode}.mp4",
                                            "${click.data.episode}.mp4",
                                            if (click.data.season != null) "S${click.data.season}E${click.data.episode}.mp4" else null
                                        ).filterNotNull()
                                        
                                        for (fallbackName in fallbackNames) {
                                            val fallbackFile = targetDir.findFile(fallbackName)
                                            if (fallbackFile != null && fallbackFile.exists() == true) {
                                                length = fallbackFile.length() ?: 0L
                                                android.util.Log.d("LocalLibraryTest", "Found file with fallback name: ${fallbackFile.name()}")
                                                
                                                CloudStreamApp.setKey(
                                                    VideoDownloadManager.KEY_DOWNLOAD_INFO,
                                                    click.data.id.toString(),
                                                    DownloadObjects.DownloadedFileInfo(
                                                        totalBytes = length,
                                                        relativePath = folderPath,
                                                        displayName = fallbackFile.name() ?: fallbackName,
                                                        basePath = baseFile?.filePath() ?: "",
                                                        linkHash = 0
                                                    )
                                                )
                                                
                                                // Update download status to IsDone so entry shows as downloaded
                                                com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.downloadStatus[click.data.id] = 
                                                    com.lagradost.cloudstream3.utils.downloader.VideoDownloadManager.DownloadType.IsDone
                                                
                                                // Also cache episode info for next episode navigation
                                                val parentId = click.data.parentId ?: currentResponse?.getId() ?: 0
                                                val existingEpForFallback = CloudStreamApp.getKey<DownloadObjects.DownloadEpisodeCached>(
                                                    DOWNLOAD_EPISODE_CACHE, click.data.id.toString()
                                                )
                                                CloudStreamApp.setKey(
                                                    DOWNLOAD_EPISODE_CACHE,
                                                    click.data.id.toString(),
                                                    existingEpForFallback?.copy(
                                                        name = click.data.name ?: "Episode ${click.data.episode}",
                                                        poster = click.data.poster,
                                                        episode = click.data.episode,
                                                        season = click.data.season,
                                                        score = click.data.score,
                                                        description = click.data.description,
                                                        date = click.data.airDate,
                                                        cacheTime = System.currentTimeMillis(),
                                                        dubStatus = click.data.dubStatus?.name,
                                                        data = click.data.data
                                                    ) ?: DownloadObjects.DownloadEpisodeCached(
                                                        name = click.data.name ?: "Episode ${click.data.episode}",
                                                        poster = click.data.poster,
                                                        episode = click.data.episode,
                                                        season = click.data.season,
                                                        id = click.data.id,
                                                        parentId = parentId,
                                                        score = click.data.score,
                                                        description = click.data.description,
                                                        date = click.data.airDate,
                                                        cacheTime = System.currentTimeMillis(),
                                                        dubStatus = click.data.dubStatus?.name,
                                                        data = click.data.data
                                                    )
                                                )
                                                
                                                // Cache header info for the series
                                                val response = currentResponse
                                                val existingFallbackHeader = CloudStreamApp.getKey<DownloadObjects.DownloadHeaderCached>(
                                                    DOWNLOAD_HEADER_CACHE, parentId.toString()
                                                )
                                                CloudStreamApp.setKey(
                                                    DOWNLOAD_HEADER_CACHE,
                                                    parentId.toString(),
                                                    existingFallbackHeader?.copy(
                                                        apiName = response?.apiName ?: "Local",
                                                        url = response?.url ?: "",
                                                        type = response?.type ?: TvType.Anime,
                                                        name = response?.name ?: "Unknown",
                                                        poster = response?.posterUrl,
                                                        backgroundPosterUrl = response?.backgroundPosterUrl,
                                                        logoUrl = response?.logoUrl,
                                                        plot = response?.plot,
                                                        score = response?.score?.toInt(),
                                                        showStatus = if (response is AnimeLoadResponse) response.showStatus?.name else if (response is TvSeriesLoadResponse) response.showStatus?.name else if (response is LoadResponseFromSearch) response.showStatus?.name else null,
                                                        year = response?.year,
                                                        episodeCount = if (response is AnimeLoadResponse) response.episodes.values.flatten().size else if (response is TvSeriesLoadResponse) response.episodes.size else null,
                                                        date = null,
                                                        tags = response?.tags,
                                                        cacheTime = System.currentTimeMillis(),
                                                        metadataOnlyMode = false,
                                                        syncData = response?.syncData,
                                                        recommendations = existingFallbackHeader.recommendations ?: response?.recommendations?.map { rec ->
                                                            DownloadObjects.CachedSearchResponse(
                                                                name = rec.name,
                                                                url = rec.url,
                                                                apiName = rec.apiName,
                                                                posterUrl = rec.posterUrl,
                                                                type = rec.type ?: TvType.Movie
                                                            )
                                                        }
                                                    ) ?: DownloadObjects.DownloadHeaderCached(
                                                        apiName = response?.apiName ?: "Local",
                                                        url = response?.url ?: "",
                                                        type = response?.type ?: TvType.Anime,
                                                        name = response?.name ?: "Unknown",
                                                        poster = response?.posterUrl,
                                                        backgroundPosterUrl = response?.backgroundPosterUrl,
                                                        logoUrl = response?.logoUrl,
                                                        plot = response?.plot,
                                                        score = response?.score?.toInt(),
                                                        showStatus = if (response is AnimeLoadResponse) response.showStatus?.name else if (response is TvSeriesLoadResponse) response.showStatus?.name else if (response is LoadResponseFromSearch) response.showStatus?.name else null,
                                                        year = response?.year,
                                                        episodeCount = if (response is AnimeLoadResponse) response.episodes.values.flatten().size else if (response is TvSeriesLoadResponse) response.episodes.size else null,
                                                        date = null,
                                                        actors = null,
                                                        tags = response?.tags,
                                                        cacheTime = System.currentTimeMillis(),
                                                        metadataOnlyMode = false,
                                                        syncData = response?.syncData,
                                                        recommendations = response?.recommendations?.map { rec ->
                                                            DownloadObjects.CachedSearchResponse(
                                                                name = rec.name,
                                                                url = rec.url,
                                                                apiName = rec.apiName,
                                                                posterUrl = rec.posterUrl,
                                                                type = rec.type ?: TvType.Movie
                                                            )
                                                        },
                                                        id = parentId
                                                    )
                                                )
                                                break
                                            }
                                        }
                                    }
                                }
                            } catch (e: Exception) {
                                android.util.Log.e("LocalLibraryTest", "Error during manual file check", e)
                                e.printStackTrace()
                            }
                        }
                        
                        android.util.Log.d("LocalLibraryTest", "Clicking episode ${click.data.id}. Found fileInfo: $fileInfo. Length: $length")
                        
                        // Check if we have a cached content URI
                        val cachedContentUri = getKey<String>("CONTENT_URI_${click.data.id}")
                        if (cachedContentUri != null) {
                            android.util.Log.d("LocalLibraryTest", "Using cached content URI for playback: $cachedContentUri")
                            // Create a temporary fileInfo for content URI playback
                            fileInfo = DownloadedFileInfoResult(
                                fileLength = -1,
                                totalBytes = -1,
                                path = android.net.Uri.parse(cachedContentUri)
                            )
                            length = -1L
                        }
                        
                        // Accept files with length > 0 or length == -1 (content URIs)
                        if (length > 0 || length == -1L) {
                            android.util.Log.d("LocalLibraryTest", "Playing local file via DownloadButtonSetup for episode ${click.data.id}")
                            // If downloaded, simulate the click that plays the downloaded file
                            DownloadButtonSetup.handleDownloadClick(
                                DownloadClickEvent(
                                    DOWNLOAD_ACTION_PLAY_FILE,
                                    DownloadObjects.DownloadEpisodeCached(
                                        name = click.data.name ?: "Episode ${click.data.episode}",
                                        poster = click.data.poster,
                                        episode = click.data.episode,
                                        season = click.data.season,
                                        id = click.data.id,
                                        parentId = click.data.parentId ?: currentResponse?.getId() ?: 0,
                                        score = click.data.score,
                                        description = click.data.description,
                                        date = click.data.airDate,
                                        cacheTime = System.currentTimeMillis(),
                                        data = click.data.data
                                    )
                                )
                            )
                        } else {
                            android.util.Log.d("LocalLibraryTest", "No local file found for episode ${click.data.id}. Falling back to online player.")
                            val action = getPlayerAction(ctx)
                            handleEpisodeClickEvent(
                                click.copy(action = action)
                            )
                        }
                    }
                }
            }

            ACTION_SHOW_DESCRIPTION -> {
                _episodeSynopsis.postValue(click.data.description)
            }

            /* not implemented, not used
            ACTION_DOWNLOAD_EPISODE_SUBTITLE -> {
                loadLinks(click.data, isVisible =  false, isCasting = false) { links ->
                    downloadSubtitle(activity,links.subs,)
                }
            }*/
            ACTION_DOWNLOAD_EPISODE_SUBTITLE_MIRROR -> {
                val response = currentResponse ?: return

                acquireSingleSubtitle(
                    click.data,
                    txt(R.string.episode_action_download_subtitle)
                ) { (links, index) ->
                    downloadSubtitle(
                        activity,
                        links.subs[index],
                        getMeta(
                            click.data,
                            response.name,
                            response.apiName,
                            response.posterUrl,
                            response.isMovie(),
                            response.type
                        )
                    )
                    showToast(
                        R.string.download_started,
                        Toast.LENGTH_SHORT
                    )
                }
            }

            ACTION_SHOW_TOAST -> {
                showToast(R.string.play_episode_toast, Toast.LENGTH_SHORT)
            }

            ACTION_DOWNLOAD_EPISODE -> {
                val response = currentResponse ?: return
                DownloadQueueManager.addToQueue(
                    DownloadObjects.DownloadQueueItem(
                        click.data,
                        response.isMovie(),
                        response.name,
                        response.type,
                        response.posterUrl,
                        response.apiName,
                        response.getId(),
                        response.url,
                        dubStatus = click.data.dubStatus,
                    ).toWrapper()
                )
            }

            ACTION_DOWNLOAD_MIRROR -> {
                val response = currentResponse ?: return
                acquireSingleLink(
                    click.data,
                    LOADTYPE_INAPP_DOWNLOAD,
                    txt(R.string.episode_action_download_mirror)
                ) { (result, index) ->
                    DownloadQueueManager.addToQueue(
                        DownloadObjects.DownloadQueueItem(
                            click.data,
                            response.isMovie(),
                            response.name,
                            response.type,
                            response.posterUrl,
                            response.apiName,
                            response.getId(),
                            response.url,
                            listOf(result.links[index]),
                            result.subs,
                            dubStatus = click.data.dubStatus,
                        ).toWrapper()
                    )
                    showToast(
                        R.string.download_started,
                        Toast.LENGTH_SHORT
                    )
                }
            }

            ACTION_RELOAD_EPISODE -> {
                ioSafe {
                    loadLinks(
                        click.data,
                        isVisible = false,
                        LOADTYPE_INAPP,
                        clearCache = true
                    )
                }
                showToast(
                    R.string.links_reloaded_toast,
                    Toast.LENGTH_SHORT
                )
            }

            ACTION_CHROME_CAST_MIRROR -> {
                acquireSingleLink(
                    click.data,
                    LOADTYPE_CHROMECAST,
                    txt(R.string.episode_action_chromecast_mirror),
                    isCasting = true
                ) { (result, index) ->
                    startChromecast(activity, click.data, result.links, result.subs, index)
                }
            }

            ACTION_CHROME_CAST_EPISODE -> {
                startChromecast(activity, click.data)
            }

            ACTION_PLAY_EPISODE_IN_PLAYER -> {
                val list = HashMap<String, String>(currentResponse?.syncData ?: emptyMap())

                generator?.also {
                    it.getAll() // I know kinda shit to iterate all, but it is 100% sure to work
                        ?.indexOfFirst { value -> value is ResultEpisode && value.id == click.data.id }
                        ?.let { index ->
                            if (index >= 0)
                                it.goto(index)
                        }
                }
                if (currentResponse?.type == TvType.CustomMedia) {
                    generator?.generateLinks(
                        clearCache = true,
                        LOADTYPE_ALL,
                        callback = {},
                        subtitleCallback = {})
                } else {
                    activity?.navigate(
                        R.id.global_to_navigation_player,
                        GeneratorPlayer.newInstance(
                            generator ?: return, list
                        )
                    )
                }
            }

            ACTION_MARK_AS_WATCHED -> {
                val isWatched =
                    getVideoWatchState(click.data.id) == VideoWatchState.Watched
                if (isWatched) {
                    setVideoWatchState(click.data.id, VideoWatchState.None)
                } else {
                    setVideoWatchState(click.data.id, VideoWatchState.Watched)
                }
                // Kinda dirty to reload all episodes :(
                reloadEpisodes()
            }

            ACTION_MARK_WATCHED_UP_TO_THIS_EPISODE -> ioSafe {
                val editor = context?.let { it1 -> editor(it1, false) }

                if (editor != null) {
                    val (clickSeason, clickEpisode) = click.data.let {
                        (it.season ?: 0) to it.episode
                    }
                    val watchState =
                        if (getVideoWatchState(click.data.id) == VideoWatchState.Watched) VideoWatchState.None else VideoWatchState.Watched
                    val seasons = getEpisodesIdsBySeason(clickSeason)

                    seasons.keys.forEach { currentSeason ->
                        var episodeIds = seasons[currentSeason] ?: emptyArray()
                        if (currentSeason == clickSeason) episodeIds =
                            episodeIds.sliceArray(0 until clickEpisode)
                        markEpisodes(editor, episodeIds, watchState)
                    }
                    editor.apply()
                    reloadEpisodes()
                }
            }

            else -> {
                val action = VideoClickActionHolder.getActionById(click.action) ?: return

                // Special handling for AlwaysAskAction - show player selection dialog
                if (action is AlwaysAskAction) {
                    activity?.let { ctx ->
                        // Show player selection dialog
                        val players = VideoClickActionHolder.getPlayers(ctx)
                        val options = mutableListOf<Pair<UiText, Int>>()

                        // Add internal player option
                        options.add(txt(R.string.episode_action_play_in_app) to ACTION_PLAY_EPISODE_IN_PLAYER)

                        // Add external player options 
                        options.addAll(players.filter { it !is AlwaysAskAction }.map { player ->
                            player.name to (VideoClickActionHolder.uniqueIdToId(player.uniqueId())
                                ?: ACTION_PLAY_EPISODE_IN_PLAYER)
                        })

                        postPopup(
                            txt(R.string.player_pref),
                            options
                        ) { selectedAction ->
                            if (selectedAction != null) {
                                handleEpisodeClickEvent(
                                    click.copy(action = selectedAction)
                                )
                            }
                        }
                    }
                    return
                }

                activity?.setKey("last_click_action", action.uniqueId())
                if (action.oneSource) {
                    acquireSingleLink(
                        click.data,
                        action.sourceTypes,
                        action.name
                    ) { (result, index) ->
                        action.runActionSafe(
                            activity,
                            click.data,
                            result,
                            index
                        )
                    }
                } else {
                    loadLinks(click.data, isVisible = true, action.sourceTypes) { links ->
                        action.runActionSafe(
                            activity,
                            click.data,
                            links,
                            null
                        )
                    }
                }
            }
        }
    }

    suspend fun fetchMetadataFromAniList(name: String, year: Int?): LoadResponse? {
        Log.d(TAG, "ANILIST_FALLBACK - Attempting to fetch metadata from AniList for: $name, year: $year")
        return try {
            val anilistApi = com.lagradost.cloudstream3.syncproviders.providers.AniListApi()
            val searchResults = anilistApi.search(null, name)
            Log.d(TAG, "ANILIST_FALLBACK - AniList search results: ${searchResults?.size}")
            
            val bestMatch = searchResults?.firstOrNull { result ->
                result.name.equals(name, ignoreCase = true) || 
                name.contains(result.name, ignoreCase = true) ||
                result.name.contains(name, ignoreCase = true)
            }
            
            if (bestMatch != null) {
                Log.d(TAG, "ANILIST_FALLBACK - Found match: ${bestMatch.name}, loading details")
                // Use the URL instead of id to avoid Invalid internalId error
                val syncResult = anilistApi.load(null, bestMatch.url)
                
                if (syncResult != null) {
                    Log.d(TAG, "ANILIST_FALLBACK - Successfully loaded from AniList - actors: ${syncResult.actors?.size}, plot: ${syncResult.synopsis?.take(30)}")
                    
                    // Convert SyncResult to LoadResponseFromSearch for merging
                    return LoadResponseFromSearch(
                        name = syncResult.title ?: name,
                        url = bestMatch.url,
                        apiName = "AniList",
                        type = TvType.Anime,
                        posterUrl = null, // AniList doesn't provide poster in SyncResult
                        year = year,
                        plot = syncResult.synopsis,
                        score = syncResult.publicScore,
                        tags = null,
                        duration = null,
                        trailers = syncResult.trailers?.map { TrailerData(it, null, true) }?.toMutableList() ?: mutableListOf(),
                        recommendations = null,
                        actors = syncResult.actors,
                        comingSoon = false,
                        syncData = mutableMapOf(),
                        posterHeaders = null,
                        backgroundPosterUrl = null,
                        logoUrl = null,
                        contentRating = null,
                        uniqueUrl = bestMatch.url,
                        id = null,
                        showStatus = null
                    )
                }
            }
            
            Log.w(TAG, "ANILIST_FALLBACK - No match found in AniList")
            null
        } catch (e: Exception) {
            Log.e(TAG, "ANILIST_FALLBACK - Exception fetching from AniList: ${e.message}", e)
            null
        }
    }

    suspend fun fetchMetadataFromProvider(
        providerName: String,
        name: String,
        year: Int?,
        type: TvType
    ): LoadResponse? {
        android.util.Log.d("MetadataSwap", "fetchMetadataFromProvider called - provider: $providerName, name: $name, year: $year, type: $type")
        Log.i(TAG, "fetchMetadataFromProvider called - provider: $providerName, name: $name, year: $year, type: $type")
        val providerApi = synchronized(apis) {
            apis.find { it.name == providerName }
        }
        if (providerApi == null) {
            android.util.Log.e("MetadataSwap", "$providerName API not found in apis list. Available APIs: ${apis.map { "${it.name} (${it.providerType})" }}")
            Log.e(TAG, "$providerName API not found in apis list. Available APIs: ${apis.map { "${it.name} (${it.providerType})" }}")
            return null
        }
        android.util.Log.d("MetadataSwap", "$providerName API found: ${providerApi.name} (${providerApi.providerType})")
        Log.i(TAG, "$providerName API found: ${providerApi.name} (${providerApi.providerType})")

        return try {
            android.util.Log.d("MetadataSwap", "Calling providerApi.search with name: $name")
            val searchResults = try {
                providerApi.search(name)
            } catch (e: NotImplementedError) {
                android.util.Log.w("MetadataSwap", "$providerName does not implement search, skipping metadata fetch")
                Log.w(TAG, "$providerName does not implement search, skipping metadata fetch")
                return null
            }
            android.util.Log.d("MetadataSwap", "$providerName search results: ${searchResults?.size} results")
            Log.i(TAG, "$providerName search results: ${searchResults?.size} results")
            searchResults?.forEach { 
                android.util.Log.d("MetadataSwap", "  - ${it.name} (type: ${it.type})")
                Log.i(TAG, "  - ${it.name} (type: ${it.type})") 
            }

            android.util.Log.d("MetadataSwap", "Finding best match for name: $name, type: $type")
            val bestMatch = searchResults?.firstOrNull { result ->
                // More lenient name matching: exact match OR substring match OR significant word overlap
                val exactMatch = result.name.equals(name, ignoreCase = true)
                val containsMatch = result.name.contains(name, ignoreCase = true) || name.contains(result.name, ignoreCase = true)
                // Check for word overlap (at least 2 words match or 50% of words)
                val resultWords = result.name.lowercase().split(Regex("[^a-zA-Z0-9]")).filter { it.isNotBlank() }
                val nameWords = name.lowercase().split(Regex("[^a-zA-Z0-9]")).filter { it.isNotBlank() }
                // Filter out common words for overlap calculation
                val commonWords = setOf("no", "the", "of", "to", "in", "a", "an", "and", "or", "for", "with", "at", "by", "from")
                val significantResultWords = resultWords.filter { it.length > 2 && !commonWords.contains(it) }
                val significantNameWords = nameWords.filter { it.length > 2 && !commonWords.contains(it) }
                val wordOverlap = significantResultWords.intersect(significantNameWords.toSet()).size
                val wordMatch = wordOverlap >= 2 || (significantResultWords.isNotEmpty() && wordOverlap >= significantResultWords.size * 0.5) || (significantNameWords.isNotEmpty() && wordOverlap >= significantNameWords.size * 0.5)

                val nameMatch = exactMatch || containsMatch || wordMatch
                val typeMatch = type == TvType.Movie || result.type == type
                android.util.Log.d("MetadataSwap", "Checking match: ${result.name} vs $name (exactMatch: $exactMatch, containsMatch: $containsMatch, wordOverlap: $wordOverlap, nameMatch: $nameMatch), type: ${result.type} vs $type (typeMatch: $typeMatch)")
                Log.i(TAG, "Checking match: ${result.name} vs $name (exactMatch: $exactMatch, containsMatch: $containsMatch, wordOverlap: $wordMatch, nameMatch: $nameMatch), type: ${result.type} vs $type (typeMatch: $typeMatch)")
                nameMatch && typeMatch
            }

            // If no good match found but we have results, use the first result of the correct type
            val finalMatch = if (bestMatch == null && searchResults?.isNotEmpty() == true) {
                val firstOfTypeMatch = searchResults.firstOrNull { result ->
                    type == TvType.Movie || result.type == type
                }
                if (firstOfTypeMatch != null) {
                    android.util.Log.w("MetadataSwap", "No good name match found, using first result of correct type: ${firstOfTypeMatch.name}")
                    Log.w(TAG, "No good name match found, using first result of correct type: ${firstOfTypeMatch.name}")
                    firstOfTypeMatch
                } else {
                    bestMatch
                }
            } else {
                bestMatch
            }

            if (finalMatch != null) {
                android.util.Log.d("MetadataSwap", "Best match found: ${finalMatch.name}, loading from URL: ${finalMatch.url}")
                Log.i(TAG, "Best match found: ${finalMatch.name}, loading from URL: ${finalMatch.url}")
                android.util.Log.d("MetadataSwap", "Calling providerApi.load with URL: ${finalMatch.url}")
                val loadResponse = providerApi.load(finalMatch.url)
                val actorsCount = loadResponse?.actors?.size
                val plotPreview = loadResponse?.plot?.take(30)
                android.util.Log.d("MetadataSwap", "$providerName load result: ${loadResponse?.name}, actors: $actorsCount, plot: $plotPreview")
                Log.i(TAG, "$providerName load result: ${loadResponse?.name}, actors: $actorsCount, plot: $plotPreview")
                loadResponse
            } else {
                android.util.Log.w("MetadataSwap", "No matching result found for: $name")
                Log.w(TAG, "No matching result found for: $name")
                null
            }
        } catch (e: Exception) {
            android.util.Log.e("MetadataSwap", "Exception in fetchMetadataFromProvider: ${e.message}", e)
            Log.e(TAG, "Exception in fetchMetadataFromProvider: ${e.message}", e)
            null
        }
    }

    fun mergeMetadataFromLoadResponse(
        target: LoadResponse,
        source: LoadResponse,
        fieldsToMerge: Set<MetadataField> = setOf(*MetadataField.values())
    ): LoadResponse {
        android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse called - target: ${target.name}, source: ${source.name}")
        android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - target type: ${target::class.simpleName}, source type: ${source::class.simpleName}")
        android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - fieldsToMerge: $fieldsToMerge")
        return target.apply {
            android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - before merge - this type: ${this::class.simpleName}, plot: ${plot?.take(30)}, actors: ${this.actors?.size}")
            if (MetadataField.POSTER in fieldsToMerge) {
                android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - merging POSTER - target.posterUrl: ${posterUrl?.take(30)}, source.posterUrl: ${source.posterUrl?.take(30)}")
                posterUrl = source.posterUrl
                android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - after POSTER merge - posterUrl: ${posterUrl?.take(30)}")
            }
            if (MetadataField.BANNER in fieldsToMerge) {
                android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - merging BANNER - target.backgroundPosterUrl: ${backgroundPosterUrl?.take(30)}, source.backgroundPosterUrl: ${source.backgroundPosterUrl?.take(30)}")
                backgroundPosterUrl = source.backgroundPosterUrl
                android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - after BANNER merge - backgroundPosterUrl: ${backgroundPosterUrl?.take(30)}")
            }
            if (MetadataField.LOGO in fieldsToMerge) {
                android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - merging LOGO - target.logoUrl: ${logoUrl?.take(30)}, source.logoUrl: ${source.logoUrl?.take(30)}")
                logoUrl = source.logoUrl
                android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - after LOGO merge - logoUrl: ${logoUrl?.take(30)}")
            }
            if (MetadataField.PLOT in fieldsToMerge) {
                android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - merging PLOT - target.plot: ${plot?.take(30)}, source.plot: ${source.plot?.take(30)}")
                plot = source.plot
                android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - after PLOT merge - plot: ${plot?.take(30)}")
            }
            if (MetadataField.ACTORS in fieldsToMerge) {
                android.util.Log.d("MetadataSwap", "ACTORS_MERGE_DEBUG - ACTORS in fieldsToMerge, checking types - this: ${this::class.simpleName}, source: ${source::class.simpleName}")
                android.util.Log.d("MetadataSwap", "ACTORS_MERGE_DEBUG - this is AnimeLoadResponse: ${this is AnimeLoadResponse}, source is AnimeLoadResponse: ${source is AnimeLoadResponse}")
                android.util.Log.d("MetadataSwap", "ACTORS_MERGE_DEBUG - this is TvSeriesLoadResponse: ${this is TvSeriesLoadResponse}, source is TvSeriesLoadResponse: ${source is TvSeriesLoadResponse}")
                android.util.Log.d("MetadataSwap", "ACTORS_MERGE_DEBUG - this is LoadResponseFromSearch: ${this is LoadResponseFromSearch}")
                android.util.Log.d("MetadataSwap", "ACTORS_MERGE_DEBUG - target.actors: ${actors?.size}, source.actors: ${source.actors?.size}")
                
                if (this is AnimeLoadResponse && source is AnimeLoadResponse) {
                    android.util.Log.d("MetadataSwap", "ACTORS_MERGE_DEBUG - merging ACTORS (Anime)")
                    actors = source.actors
                    android.util.Log.d("MetadataSwap", "ACTORS_MERGE_DEBUG - after ACTORS merge - actors: ${actors?.size}")
                } else if (this is TvSeriesLoadResponse && source is TvSeriesLoadResponse) {
                    android.util.Log.d("MetadataSwap", "ACTORS_MERGE_DEBUG - merging ACTORS (TvSeries)")
                    actors = source.actors
                    android.util.Log.d("MetadataSwap", "ACTORS_MERGE_DEBUG - after ACTORS merge - actors: ${actors?.size}")
                } else if (this is LoadResponseFromSearch) {
                    // LoadResponseFromSearch can accept actors from any source type
                    if (source.actors != null) {
                        android.util.Log.d("MetadataSwap", "ACTORS_MERGE_DEBUG - merging ACTORS (LoadResponseFromSearch from ${source::class.simpleName})")
                        actors = source.actors
                        android.util.Log.d("MetadataSwap", "ACTORS_MERGE_DEBUG - after ACTORS merge - actors: ${actors?.size}")
                    } else {
                        android.util.Log.d("MetadataSwap", "ACTORS_MERGE_DEBUG - ACTORS merge skipped - source actors is null")
                    }
                } else if ((this is AnimeLoadResponse || this is TvSeriesLoadResponse) && source is LoadResponseFromSearch) {
                    // AnimeLoadResponse and TvSeriesLoadResponse can accept actors from LoadResponseFromSearch (for AniList fallback)
                    if (source.actors != null) {
                        android.util.Log.d("MetadataSwap", "ACTORS_MERGE_DEBUG - merging ACTORS (${this::class.simpleName} from LoadResponseFromSearch)")
                        actors = source.actors
                        android.util.Log.d("MetadataSwap", "ACTORS_MERGE_DEBUG - after ACTORS merge - actors: ${actors?.size}")
                    } else {
                        android.util.Log.d("MetadataSwap", "ACTORS_MERGE_DEBUG - ACTORS merge skipped - source actors is null")
                    }
                } else {
                    android.util.Log.d("MetadataSwap", "ACTORS_MERGE_DEBUG - ACTORS merge skipped - type mismatch")
                }
            }
            if (MetadataField.SCORE in fieldsToMerge) {
                android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - merging SCORE - target.score: $score, source.score: ${source.score}")
                score = source.score
                android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - after SCORE merge - score: $score")
            }
            if (MetadataField.YEAR in fieldsToMerge) {
                android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - merging YEAR - target.year: $year, source.year: ${source.year}")
                year = source.year
                android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - after YEAR merge - year: $year")
            }
            if (MetadataField.STATUS in fieldsToMerge) {
                android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - STATUS in fieldsToMerge, checking types - this is AnimeLoadResponse: ${this is AnimeLoadResponse}, source is AnimeLoadResponse: ${source is AnimeLoadResponse}")
                android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - this is TvSeriesLoadResponse: ${this is TvSeriesLoadResponse}, source is TvSeriesLoadResponse: ${source is TvSeriesLoadResponse}")
                android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - this is LoadResponseFromSearch: ${this is LoadResponseFromSearch}")
                if (this is AnimeLoadResponse && source is AnimeLoadResponse) {
                    android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - merging STATUS (Anime) - target.showStatus: $showStatus, source.showStatus: ${source.showStatus}")
                    showStatus = source.showStatus
                    android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - after STATUS merge - showStatus: $showStatus")
                } else if (this is TvSeriesLoadResponse && source is TvSeriesLoadResponse) {
                    android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - merging STATUS (TvSeries) - target.showStatus: $showStatus, source.showStatus: ${source.showStatus}")
                    showStatus = source.showStatus
                    android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - after STATUS merge - showStatus: $showStatus")
                } else if (this is LoadResponseFromSearch && source is AnimeLoadResponse) {
                    android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - merging STATUS (LoadResponseFromSearch from Anime) - target.showStatus: $showStatus, source.showStatus: ${source.showStatus}")
                    showStatus = source.showStatus
                    android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - after STATUS merge - showStatus: $showStatus")
                } else if (this is LoadResponseFromSearch && source is TvSeriesLoadResponse) {
                    android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - merging STATUS (LoadResponseFromSearch from TvSeries) - target.showStatus: $showStatus, source.showStatus: ${source.showStatus}")
                    showStatus = source.showStatus
                    android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - after STATUS merge - showStatus: $showStatus")
                } else {
                    android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - STATUS merge skipped - type mismatch")
                }
            }
            // Tags are not part of swap functionality, so don't merge them here
            android.util.Log.d("MetadataSwap", "mergeMetadataFromLoadResponse - after all merges - this type: ${this::class.simpleName}, plot: ${plot?.take(30)}, actors: ${this.actors?.size}")
        }
    }

    fun getAvailableMetaProviders(): List<String> {
        return synchronized(apis) {
            apis.map { it.name }
        }
    }

    fun refreshMetadata(providerName: String? = null) {
        viewModelScope.launchSafe {
            _metadataLoading.value = true
            try {
                currentResponse?.let { response ->
                    Log.i(TAG, "Manual metadata refresh for: ${response.name}")
                    Log.d(TAG, "ACTORS_REFRESH_DEBUG - Response source - type: ${response::class.simpleName}, actors: ${response.actors?.size}, is LoadResponseFromSearch: ${response is LoadResponseFromSearch}")
                    _refreshError.value = null // Clear previous error
                
                // Guard against blank names which cause API errors
                if (response.name.isNullOrBlank()) {
                    Log.w(TAG, "Skipping metadata refresh - response name is blank")
                    _refreshError.value = "Cannot refresh metadata: name is blank"
                    return@launchSafe
                }

                // If no provider specified, show selection UI
                if (providerName == null) {
                    val metaProviders = getAvailableMetaProviders()
                    if (metaProviders.isEmpty()) {
                        Log.w(TAG, "No MetaProviders available")
                        _refreshError.value = "No metadata providers available"
                        return@launchSafe
                    }

                    // This will be handled by the UI layer calling refreshMetadata with a provider
                    Log.i(TAG, "Available MetaProviders: $metaProviders")
                    return@launchSafe
                }

                // CLEAR CACHE before fetching to ensure full refresh like initial load
                val cacheKeyForSwap = response.url
                Log.d(TAG, "ACTORS_REFRESH_DEBUG - Clearing cache for full refresh: $cacheKeyForSwap")
                // Preserve existing cached header before clearing — we need to carry
                // forward fields that this path doesn't re-fetch (totalSeasons,
                // seasonMetadata, swap data, trailers, recommendations, etc.)
                val preRefreshCachedHeader = getKey<DownloadObjects.DownloadHeaderCached>(
                    DOWNLOAD_HEADER_CACHE, cacheKeyForSwap
                )
                CloudStreamApp.removeKey(DOWNLOAD_HEADER_CACHE, cacheKeyForSwap)

                // Fetch metadata with 30-second timeout
                val metadata = try {
                    withTimeout(30_000) {
                        fetchMetadataFromProvider(providerName, response.name, null, response.type)
                    }
                } catch (e: TimeoutCancellationException) {
                    Log.e(TAG, "Request took too long to respond")
                    _refreshError.value = "Request timed out"
                    null
                } catch (e: Exception) {
                    Log.e(TAG, "Exception fetching metadata: ${e.message}", e)
                    _refreshError.value = "Failed to fetch metadata: ${e.message}"
                    null
                }

                if (metadata != null) {
                    val actorsCount = metadata.actors?.size
                    val plotPreview = metadata.plot?.take(30)
                    Log.i(TAG, "ACTORS_REFRESH_DEBUG - Successfully refreshed metadata from $providerName - metadata type: ${metadata::class.simpleName}, actors: $actorsCount, plot: $plotPreview")
                    
                    // Fallback to AniList for missing actors (only for anime type)
                    var finalMetadata = metadata
                    if (response.type == TvType.Anime && metadata.actors.isNullOrEmpty()) {
                        Log.d(TAG, "ANILIST_FALLBACK - Primary provider has no actors, trying AniList fallback")
                        val anilistMetadata = try {
                            withTimeout(15_000) {
                                fetchMetadataFromAniList(response.name, response.year)
                            }
                        } catch (e: TimeoutCancellationException) {
                            Log.w(TAG, "ANILIST_FALLBACK - AniList request timed out")
                            null
                        } catch (e: Exception) {
                            Log.e(TAG, "ANILIST_FALLBACK - Exception fetching from AniList: ${e.message}", e)
                            null
                        }
                        
                        if (anilistMetadata != null && !anilistMetadata.actors.isNullOrEmpty()) {
                            Log.d(TAG, "ANILIST_FALLBACK - Successfully got actors from AniList: ${anilistMetadata.actors?.size}")
                            // Merge AniList actors into primary metadata
                            finalMetadata = mergeMetadataFromLoadResponse(metadata, anilistMetadata, setOf(MetadataField.ACTORS))
                            Log.d(TAG, "ANILIST_FALLBACK - After merge, finalMetadata actors count: ${finalMetadata.actors?.size}")
                        } else {
                            Log.d(TAG, "ANILIST_FALLBACK - AniList also has no actors or failed")
                        }
                    }
                    
                    // Full refresh - update all fields like initial load
                    val allFields = MetadataField.values().toSet()
                    val mergedResponse = mergeMetadataFromLoadResponse(response, finalMetadata, allFields)

                    // Handle poster separately since it's not in merge function
                    mergedResponse.posterUrl = finalMetadata.posterUrl

                    android.util.Log.d("[SUBSCRIBE_DEBUG]", "manualMetadataRefresh - Setting currentResponse to mergedResponse, type: ${mergedResponse.javaClass.simpleName}")
                    android.util.Log.d("[SUBSCRIBE_DEBUG]", "manualMetadataRefresh - CALL STACK: ${Thread.currentThread().stackTrace.take(10).joinToString("\n") { "    at ${it.className}.${it.methodName}(${it.fileName}:${it.lineNumber})" }}")
                    currentResponse = mergedResponse
                    android.util.Log.d("[SUBSCRIBE_DEBUG]", "manualMetadataRefresh - currentResponse set, type: ${currentResponse?.javaClass?.simpleName}")

                    // Update UI by calling postPage
                    currentRepo?.let { repo ->
                        postPage(mergedResponse, repo)
                    }

                    // Update cache with new metadata
                    currentId?.let { id ->
                        val mergedActors = mergedResponse.actors
                        val mergedPlot = mergedResponse.plot
                        val mergedPoster = mergedResponse.posterUrl
                        val mergedLogo = mergedResponse.logoUrl
                        
                        val actorsToSave = mergedActors?.map { actorData ->
                            "${actorData.actor.name}|${actorData.actor.image}|${actorData.role?.name}|${actorData.roleString}|${actorData.voiceActor?.name}|${actorData.voiceActor?.image}"
                        }
                        
                        Log.d(TAG, "ACTORS_CACHE_DEBUG - Saving to cache after full refresh - actorsToSave count: ${actorsToSave?.size}, mergedActors count: ${mergedActors?.size}, mergedPlot: ${mergedPlot?.take(30)}, mergedPoster: ${mergedPoster?.take(30)}")

                        setKey(
                            DOWNLOAD_HEADER_CACHE,
                            cacheKeyForSwap,
                            preRefreshCachedHeader?.copy(
                                apiName = mergedResponse.apiName,
                                url = mergedResponse.url,
                                type = mergedResponse.type,
                                name = mergedResponse.name,
                                poster = mergedPoster,
                                backgroundPosterUrl = mergedResponse.backgroundPosterUrl,
                                logoUrl = mergedLogo,
                                plot = mergedPlot,
                                score = mergedResponse.score?.toInt(),
                                showStatus = if (mergedResponse is AnimeLoadResponse) mergedResponse.showStatus?.name else if (mergedResponse is TvSeriesLoadResponse) mergedResponse.showStatus?.name else null,
                                year = mergedResponse.year,
                                episodeCount = if (mergedResponse is AnimeLoadResponse) mergedResponse.episodes.values.flatten().size else if (mergedResponse is TvSeriesLoadResponse) mergedResponse.episodes.size else null,
                                date = null,
                                actors = actorsToSave,
                                tags = mergedResponse.tags,
                                cacheTime = System.currentTimeMillis(),
                                metadataOnlyMode = false,
                                // Preserve recs — a metadata refresh used to wipe
                                // the cached recommendations, leaving the panel
                                // empty on every subsequent cache-first load.
                                recommendations = preRefreshCachedHeader?.recommendations
                                    ?: mergedResponse.recommendations?.map { rec ->
                                        DownloadObjects.CachedSearchResponse(
                                            name = rec.name,
                                            url = rec.url,
                                            apiName = rec.apiName,
                                            posterUrl = rec.posterUrl,
                                            type = rec.type ?: TvType.Movie
                                        )
                                    }
                            ) ?: DownloadObjects.DownloadHeaderCached(
                                apiName = mergedResponse.apiName,
                                url = mergedResponse.url,
                                type = mergedResponse.type,
                                name = mergedResponse.name,
                                poster = mergedPoster,
                                backgroundPosterUrl = mergedResponse.backgroundPosterUrl,
                                logoUrl = mergedLogo,
                                plot = mergedPlot,
                                score = mergedResponse.score?.toInt(),
                                showStatus = if (mergedResponse is AnimeLoadResponse) mergedResponse.showStatus?.name else if (mergedResponse is TvSeriesLoadResponse) mergedResponse.showStatus?.name else null,
                                year = mergedResponse.year,
                                episodeCount = if (mergedResponse is AnimeLoadResponse) mergedResponse.episodes.values.flatten().size else if (mergedResponse is TvSeriesLoadResponse) mergedResponse.episodes.size else null,
                                date = null,
                                actors = actorsToSave,
                                tags = mergedResponse.tags,
                                id = id,
                                cacheTime = System.currentTimeMillis(),
                                metadataOnlyMode = false,
                                recommendations = mergedResponse.recommendations?.map { rec ->
                                    DownloadObjects.CachedSearchResponse(
                                        name = rec.name,
                                        url = rec.url,
                                        apiName = rec.apiName,
                                        posterUrl = rec.posterUrl,
                                        type = rec.type ?: TvType.Movie
                                    )
                                }
                            )
                        )
                    }
                    
                    Log.i(TAG, "Refresh metadata completed successfully")
                    _refreshError.value = "Metadata refreshed successfully"
                } else {
                    Log.e(TAG, "Failed to refresh metadata - metadata is null")
                }
                }
            } finally {
                _metadataLoading.value = false
            }
        }
    }

    private suspend fun applyMeta(
        resp: LoadResponse,
        meta: SyncAPI.SyncResult?,
        syncs: Map<String, String>? = null
    ): Pair<LoadResponse, Boolean> {
        //if (meta == null) return resp to false
        var updateEpisodes = false
        android.util.Log.d("[TRACKER_DEBUG]", "applyMeta ENTRY - resp=${resp.name}, meta=${meta?.title}, syncs=$syncs, thread=${Thread.currentThread().name}")
        val out = resp.apply {
            Log.i(TAG, "applyMeta - meta: ${meta != null}, meta.airStatus: ${meta?.airStatus}, meta.synopsis: ${meta?.synopsis?.take(50)}, meta.actors: ${meta?.actors?.size}")

            if (meta != null) {
                duration = duration ?: meta.duration
                score = score ?: meta.publicScore
                tags = tags ?: meta.genres
                plot = if (plot.isNullOrBlank()) meta.synopsis else plot
                posterUrl = posterUrl ?: meta.posterUrl ?: meta.backgroundPosterUrl
                backgroundPosterUrl = backgroundPosterUrl ?: meta.backgroundPosterUrl
                actors = actors ?: meta.actors
                // Fill a missing year from the tracker's start date
                year = year ?: meta.startDate?.let { startMillis ->
                    java.util.Calendar.getInstance().apply {
                        timeInMillis = startMillis
                    }.get(java.util.Calendar.YEAR)
                }

                if (this is EpisodeResponse) {
                    nextAiring = nextAiring ?: meta.nextAiring
                }

                if (this is AnimeLoadResponse) {
                    showStatus = showStatus ?: meta.airStatus
                } else if (this is TvSeriesLoadResponse) {
                    showStatus = showStatus ?: meta.airStatus
                }

                val realRecommendations = ArrayList<SearchResponse>()
                val apiNames = apis.filter {
                    it.name.contains("gogoanime", true) ||
                        it.name.contains("9anime", true)
                }.map {
                    it.name
                }

                meta.recommendations?.forEach { rec ->
                    apiNames.forEach { name ->
                        realRecommendations.add(rec.copy(apiName = name))
                    }
                }

                recommendations = recommendations?.union(realRecommendations)?.toList()
                    ?: realRecommendations
            }

            for ((k, v) in syncs ?: emptyMap()) {
                syncData[k] = v
            }

            runAllAsync(
                {
                    if (this !is AnimeLoadResponse) return@runAllAsync
                    // already exist, no need to run getTracker
                    if (this.getAniListId() != null && this.getKitsuId() != null && this.getMalId() != null) return@runAllAsync

                    val trackerTitles = listOfNotNull(
                        this.engName,
                        this.name,
                        this.japName
                    ).filter { it.length > 2 }
                        .distinct().map {
                            it.lowercase().replace(Regex("""\(?[ds]ub(bed)?\)?(\s|$)"""), "")
                                .trim()
                        }
                    android.util.Log.d("[TRACKER_DEBUG]", "getTracker resolution - name=${this.name}, year=${this.year}, type=${this.type}, titles=$trackerTitles, existing syncData=$syncData")
                    android.util.Log.d("[TRACKER_DEBUG]", "getTracker about to call APIHolder.getTracker on thread=${Thread.currentThread().name}")
                    val res = APIHolder.getTracker(
                        trackerTitles,
                        TrackerType.getTypes(this.type),
                        this.year
                    )
                    android.util.Log.d("[TRACKER_DEBUG]", "getTracker result - res=${res?.malId}/${res?.aniId}")

                    val kitsuId = AccountManager.kitsuApi.getAnimeIdByTitle(this.name)
                    android.util.Log.d("[TRACKER_DEBUG]", "kitsuId=$kitsuId")

                    val ids = arrayOf(
                        AccountManager.malApi.idPrefix to res?.malId?.toString(),
                        AccountManager.aniListApi.idPrefix to res?.aniId,
                        AccountManager.kitsuApi.idPrefix to kitsuId
                    )

                    if (ids.any { (id, new) ->
                            val current = syncData[id]
                            new != null && current != null && current != new
                        }
                    ) {
                        // getTracker fucked up as it conflicts with current implementation
                        return@runAllAsync
                    }

                    // set all the new data, prioritise old correct data
                    ids.forEach { (id, new) ->
                        new?.let {
                            syncData[id] = syncData[id] ?: it
                        }
                    }

                    // set posters, might fuck up due to headers idk
                    posterUrl = posterUrl ?: res?.image
                    backgroundPosterUrl = backgroundPosterUrl ?: res?.cover
                    logoUrl = logoUrl
                },
                {
                    if (meta == null) return@runAllAsync
                    addTrailer(meta.trailers)
                }, {
                    if (this !is AnimeLoadResponse) return@runAllAsync
                    val map =
                        Kitsu.getEpisodesDetails(
                            getMalId(),
                            getAniListId(),
                            isResponseRequired = false
                        )
                    if (map.isNullOrEmpty()) return@runAllAsync
                    updateEpisodes = DubStatus.entries.map { dubStatus ->
                        val current =
                            this.episodes[dubStatus]?.mapIndexed { index, episode ->
                                episode.apply {
                                    this.episode = this.episode ?: (index + 1)
                                }
                            }?.sortedBy { it.episode ?: 0 }?.toMutableList()
                        if (current.isNullOrEmpty()) return@map false
                        val episodeNumbers = current.map { ep -> ep.episode!! }
                        var updateCount = 0
                        map.forEach { (episode, node) ->
                            episodeNumbers.binarySearch(episode).let { index ->
                                current.getOrNull(index)?.let { currentEp ->
                                    current[index] = currentEp.apply {
                                        updateCount++
                                        this.description = this.description ?: node.description?.en
                                        this.name = this.name ?: node.titles?.canonical
                                        this.episode =
                                            this.episode ?: node.num ?: episodeNumbers[index]
                                        this.posterUrl =
                                            this.posterUrl ?: node.thumbnail?.original?.url
                                    }
                                }
                            }
                        }
                        this.episodes[dubStatus] = current
                        updateCount > 0
                    }.any { it }
                })
        }
        return out to updateEpisodes
    }

    /** Fetch recommendations on-demand if cache is empty */
    fun fetchRecommendationsIfNeeded() {
        val url = currentResponse?.url ?: return
        val repo = currentRepo ?: return
        
        viewModelScope.launchSafe {
            android.util.Log.d("CacheFlow", "fetchRecommendationsIfNeeded - Fetching recommendations for: $url")
            when (val result = repo.load(url)) {
                is Resource.Success -> {
                    val response = result.value as? LoadResponse
                    if (response != null) {
                        val recs = response.recommendations?.map { rec ->
                            object : SearchResponse {
                                override val name: String = rec.name
                                override val url: String = rec.url
                                override val apiName: String = rec.apiName
                                override var posterUrl: String? = rec.posterUrl
                                override var posterHeaders: Map<String, String>? = null
                                override var id: Int? = null
                                override var type: TvType? = rec.type
                                override var score: Score? = null
                                override var quality: SearchQuality? = null
                                override var tags: List<String>? = null
                            }
                        } ?: emptyList()
                        _recommendations.postValue(recs)
                        android.util.Log.d("CacheFlow", "fetchRecommendationsIfNeeded - Loaded ${recs.size} recommendations")
                        
                        // Cache the recommendations for future use — update the header under
                        // EVERY key the cache-load paths use (parent id AND url),
                        // otherwise a key mismatch leaves the panel empty on
                        // cache-first loads.
                        val recsToCache = response.recommendations?.map { rec ->
                            DownloadObjects.CachedSearchResponse(
                                name = rec.name,
                                url = rec.url,
                                apiName = rec.apiName,
                                posterUrl = rec.posterUrl,
                                type = rec.type ?: TvType.Movie
                            )
                        }
                        val cacheKeys = buildList {
                            currentId?.let { add(it.toString()) }
                            currentResponse?.url?.let { add(it) }
                        }.distinct()
                        for (key in cacheKeys) {
                            val cachedHeader = getKey<DownloadObjects.DownloadHeaderCached>(DOWNLOAD_HEADER_CACHE, key)
                            if (cachedHeader != null) {
                                setKey(DOWNLOAD_HEADER_CACHE, key, cachedHeader.copy(recommendations = recsToCache))
                                android.util.Log.d("CacheFlow", "fetchRecommendationsIfNeeded - Cached recommendations under key: $key")
                            }
                        }
                    }
                }
                is Resource.Failure -> {
                    android.util.Log.e("CacheFlow", "fetchRecommendationsIfNeeded - Failed to fetch recommendations")
                    _refreshError.postValue("Failed to load recommendations")
                }
                else -> {}
            }
        }
    }

    fun setMeta(meta: SyncAPI.SyncResult, syncs: Map<String, String>?) {
        // I dont want to update everything if the metadata is not relevant
        if (currentMeta == meta && currentSync == syncs) {
            Log.i(TAG, "setMeta same")
            return
        }
        Log.i(TAG, "setMeta")
        android.util.Log.d("[TRACKER_DEBUG]", "setMeta called - meta=${meta?.title}, syncs=$syncs")
        viewModelScope.launchSafe {
            currentMeta = meta
            currentSync = syncs
            val (value, updateEpisodes) = ioWork {
                currentResponse?.let { resp ->
                    return@ioWork applyMeta(resp, meta, syncs)
                }
                return@ioWork null to null
            }

            postSuccessful(
                value ?: return@launchSafe,
                currentId ?: return@launchSafe,
                currentRepo ?: return@launchSafe,
                updateEpisodes ?: return@launchSafe,
                false
            )
            
            // Update cache with AniList sync metadata if actors are present
            val metaActors = meta?.actors
            val id = currentId
            if (metaActors != null && metaActors.isNotEmpty() && id != null) {
                // Use originalUrl from existing cache if available, otherwise use currentResponse.url or id
                val cacheKey = currentResponse?.url ?: id.toString()
                val existingCachedHeader = getKey<DownloadObjects.DownloadHeaderCached>(
                    DOWNLOAD_HEADER_CACHE,
                    cacheKey
                )
                val hasNewActors = existingCachedHeader?.actors == null || existingCachedHeader.actors.isNullOrEmpty()
                
                // Don't overwrite cache if user has swapped metadata
                val hasSwappedMetadata = existingCachedHeader?.hasSwappedMetadata == true
                
                if (hasNewActors && !hasSwappedMetadata) {
                    Log.i(TAG, "Updating cache with AniList sync metadata - actors: ${metaActors.size}")
                    value?.let { response ->
                        val responseActors = response.actors
                        // Preserve originalUrl from existing cache to maintain cache key consistency
                        val originalUrl = existingCachedHeader?.originalUrl ?: existingCachedHeader?.url ?: response.url
                        val mappedActors = responseActors?.map { actorData ->
                            "${actorData.actor.name}|${actorData.actor.image}|${actorData.role?.name}|${actorData.roleString}|${actorData.voiceActor?.name}|${actorData.voiceActor?.image}"
                        }
                        setKey(
                            DOWNLOAD_HEADER_CACHE,
                            originalUrl,
                            existingCachedHeader?.copy(
                                apiName = response.apiName,
                                url = response.url,
                                type = response.type,
                                name = response.name,
                                poster = response.posterUrl,
                                backgroundPosterUrl = response.backgroundPosterUrl,
                                logoUrl = response.logoUrl,
                                plot = response.plot,
                                score = response.score?.toInt(),
                                showStatus = if (response is AnimeLoadResponse) response.showStatus?.name else if (response is TvSeriesLoadResponse) response.showStatus?.name else null,
                                year = response.year,
                                episodeCount = if (response is AnimeLoadResponse) response.episodes.values.flatten().size else if (response is TvSeriesLoadResponse) response.episodes.size else null,
                                date = null,
                                actors = mappedActors,
                                tags = response.tags,
                                cacheTime = System.currentTimeMillis(),
                                metadataOnlyMode = existingCachedHeader.metadataOnlyMode,
                                hasCustomPoster = existingCachedHeader.hasCustomPoster,
                                hasSwappedMetadata = existingCachedHeader.hasSwappedMetadata,
                                swappedFields = existingCachedHeader.swappedFields,
                                syncData = (existingCachedHeader.syncData ?: emptyMap()) + response.syncData,
                                recommendations = existingCachedHeader.recommendations
                            ) ?: DownloadObjects.DownloadHeaderCached(
                                apiName = response.apiName,
                                url = response.url,
                                originalUrl = originalUrl,
                                type = response.type,
                                name = response.name,
                                poster = response.posterUrl,
                                backgroundPosterUrl = response.backgroundPosterUrl,
                                logoUrl = response.logoUrl,
                                plot = response.plot,
                                score = response.score?.toInt(),
                                showStatus = if (response is AnimeLoadResponse) response.showStatus?.name else if (response is TvSeriesLoadResponse) response.showStatus?.name else null,
                                year = response.year,
                                episodeCount = if (response is AnimeLoadResponse) response.episodes.values.flatten().size else if (response is TvSeriesLoadResponse) response.episodes.size else null,
                                date = null,
                                actors = mappedActors,
                                tags = response.tags,
                                id = id,
                                cacheTime = System.currentTimeMillis(),
                                metadataOnlyMode = false,
                                syncData = response.syncData,
                                recommendations = response.recommendations?.map { rec ->
                                    DownloadObjects.CachedSearchResponse(
                                        name = rec.name,
                                        url = rec.url,
                                        apiName = rec.apiName,
                                        posterUrl = rec.posterUrl,
                                        type = rec.type ?: TvType.Movie
                                    )
                                }
                            )
                        )
                    }
                } else if (hasSwappedMetadata) {
                    Log.i(TAG, "Skipping cache update - user has swapped metadata")
                }
            }
        }
    }


    private suspend fun updateFillers(data : LoadResponse) {
        fillers =
            withContext(Dispatchers.IO) {
                safe { FillerEpisodeCheck.getFillerEpisodes(data) }
            } ?: hashSetOf()
    }

    fun changeDubStatus(status: DubStatus) {
        postEpisodeRange(
            currentIndex?.copy(dubStatus = status),
            currentRange,
            currentSorting ?: DataStoreHelper.resultsSortingMode
        )
    }

    fun changeRange(range: EpisodeRange) {
        postEpisodeRange(currentIndex, range, currentSorting ?: DataStoreHelper.resultsSortingMode)
    }

    fun changeSeason(season: Int) {
        postEpisodeRange(
            currentIndex?.copy(season = season),
            currentRange,
            currentSorting ?: DataStoreHelper.resultsSortingMode
        )
    }

    fun setSort(sortType: EpisodeSortType) {
        // we only update here as postEpisodeRange might change the sorting mode if it does not fit
        DataStoreHelper.resultsSortingMode = sortType
        postEpisodeRange(currentIndex, currentRange, sortType)
    }

    private fun getMovie(): ResultEpisode? {
        return currentEpisodes.entries.firstOrNull()?.value?.firstOrNull()?.let { ep ->
            val posDur = getViewPos(ep.id)
            ep.copy(position = posDur?.position ?: 0, duration = posDur?.duration ?: 0)
        }
    }

    private fun getEpisodes(
        indexer: EpisodeIndexer,
        range: EpisodeRange,
    ): List<ResultEpisode> {
        android.util.Log.d("CacheFlow", "getEpisodes - indexer: $indexer, range: $range")
        android.util.Log.d("CacheFlow", "getEpisodes - currentEpisodes keys: ${currentEpisodes.keys}")
        android.util.Log.d("CacheFlow", "getEpisodes - currentEpisodes[indexer] exists: ${currentEpisodes[indexer] != null}, size: ${currentEpisodes[indexer]?.size}")
        return currentEpisodes[indexer]?.let { list ->
            // Filter by episode number instead of slicing by list index
            list.filter { it.episode >= range.startEpisode && it.episode <= range.endEpisode }.map {
                val posDur = getViewPos(it.id)
                val watchState = getVideoWatchState(it.id) ?: VideoWatchState.None
                it.copy(
                    position = posDur?.position ?: 0,
                    duration = posDur?.duration ?: 0,
                    videoWatchState = watchState
                )
            }
        } ?: emptyList()
    }

    private fun getSortedEpisodes(
        episodes: List<ResultEpisode>,
        sorting: EpisodeSortType
    ): List<ResultEpisode> {
        return when (sorting) {
            EpisodeSortType.NUMBER_ASC -> episodes.sortedBy { it.episode }
            EpisodeSortType.NUMBER_DESC -> episodes.sortedByDescending { it.episode }
            EpisodeSortType.RATING_HIGH_LOW -> episodes.sortedByDescending {
                it.score?.toDouble() ?: 0.0
            }

            EpisodeSortType.RATING_LOW_HIGH -> episodes.sortedBy { it.score?.toDouble() ?: 0.0 }
            EpisodeSortType.DATE_NEWEST -> episodes.sortedByDescending { it.airDate }
            EpisodeSortType.DATE_OLDEST -> episodes.sortedBy { it.airDate }
        }
    }

    private fun postMovie() {
        val response = currentResponse
        _episodes.postValue(null)

        if (response == null) {
            _movie.postValue(null)
            return
        }

        val text = txt(
            when (response.type) {
                TvType.Torrent -> R.string.play_torrent_button
                TvType.TvSeries -> R.string.play_full_series_button
                else -> {
                    if (response.type.isLiveStream())
                        R.string.play_livestream_button
                    else if (response.isMovie()) // this wont break compatibility as you only need to override isMovieType
                        R.string.play_movie_button
                    else null
                }
            }
        )
        val data = getMovie()
        _episodes.postValue(null)
        if (text == null || data == null) {
            _movie.postValue(null)
        } else {
            _movie.postValue(Resource.Success(text to data))
        }
    }

    fun reloadEpisodes() {
        if (currentResponse?.isMovie() == true) {
            postMovie()
        } else {
            _episodes.postValue(
                Resource.Success(
                    getSortedEpisodes(
                        getEpisodes(
                            currentIndex ?: return,
                            currentRange ?: return,
                        ), currentSorting ?: return
                    )
                )
            )
            _movie.postValue(null)
        }
        postResume()
    }

    private fun postSubscription(loadResponse: LoadResponse) {
        val id = loadResponse.getId()
        android.util.Log.d("[SUBSCRIBE_DEBUG]", "postSubscription ENTRY - loadResponse type: ${loadResponse::class.simpleName}, id: $id, isEpisodeBased: ${loadResponse.isEpisodeBased()}")
        android.util.Log.d("[SUBSCRIBE_DEBUG]", "postSubscription ENTRY - current _subscribeStatus.value: ${_subscribeStatus.value}")
        val data = getSubscribedData(id)
        android.util.Log.d("[SUBSCRIBE_DEBUG]", "postSubscription - existing subscription data found: ${data != null}")
        if (loadResponse.isEpisodeBased()) {
            android.util.Log.d("[SUBSCRIBE_DEBUG]", "postSubscription - episode-based path - updating subscribed data")
            updateSubscribedData(id, data, loadResponse as? EpisodeResponse)
            val status = data != null
            android.util.Log.d("[SUBSCRIBE_DEBUG]", "postSubscription - posting status: $status (based on existing data)")
            android.util.Log.d("[SUBSCRIBE_DEBUG]", "postSubscription - CALL STACK: ${Thread.currentThread().stackTrace.take(10).joinToString("\n") { "    at ${it.className}.${it.methodName}(${it.fileName}:${it.lineNumber})" }}")
            _subscribeStatus.postValue(status)
        }
        // lets say that we have subscribed, then we must be able to unsubscribe no matter what
        else if (data != null) {
            android.util.Log.d("[SUBSCRIBE_DEBUG]", "postSubscription - non-episode-based with existing data - posting status: true")
            android.util.Log.d("[SUBSCRIBE_DEBUG]", "postSubscription - CALL STACK: ${Thread.currentThread().stackTrace.take(10).joinToString("\n") { "    at ${it.className}.${it.methodName}(${it.fileName}:${it.lineNumber})" }}")
            _subscribeStatus.postValue(true)
        } else {
            // Preserve false status if user just unsubscribed
            // Check both current status and the justUnsubscribedId flag
            val currentStatus = _subscribeStatus.value
            android.util.Log.d("[SUBSCRIBE_DEBUG]", "postSubscription - non-episode-based without existing data - currentStatus before decision: $currentStatus")
            val isRecentUnsubscribe = ResultViewModel2.justUnsubscribedId == id && 
                (System.currentTimeMillis() - ResultViewModel2.justUnsubscribedTime) < UNSUBSCRIBE_WINDOW_MS
            android.util.Log.d("[SUBSCRIBE_DEBUG]", "postSubscription - non-episode-based without existing data - companion justUnsubscribedId: ${ResultViewModel2.justUnsubscribedId}, current id: $id, isRecentUnsubscribe: $isRecentUnsubscribe")
            if (currentStatus == false || isRecentUnsubscribe) {
                android.util.Log.d("[SUBSCRIBE_DEBUG]", "postSubscription - non-episode-based without existing data - preserving false status (currentStatus: $currentStatus, isRecentUnsubscribe: $isRecentUnsubscribe)")
                android.util.Log.d("[SUBSCRIBE_DEBUG]", "postSubscription - CALL STACK: ${Thread.currentThread().stackTrace.take(10).joinToString("\n") { "    at ${it.className}.${it.methodName}(${it.fileName}:${it.lineNumber})" }}")
                _subscribeStatus.postValue(false)
                // Clear the flag after using it
                if (isRecentUnsubscribe) {
                    android.util.Log.d("[SUBSCRIBE_DEBUG]", "postSubscription - clearing companion justUnsubscribedId")
                    ResultViewModel2.justUnsubscribedId = null
                    ResultViewModel2.justUnsubscribedTime = 0
                }
            } else {
                android.util.Log.d("[SUBSCRIBE_DEBUG]", "postSubscription - non-episode-based without existing data - posting status: null (currentStatus was: $currentStatus, isRecentUnsubscribe: $isRecentUnsubscribe)")
                android.util.Log.d("[SUBSCRIBE_DEBUG]", "postSubscription - CALL STACK: ${Thread.currentThread().stackTrace.take(10).joinToString("\n") { "    at ${it.className}.${it.methodName}(${it.fileName}:${it.lineNumber})" }}")
                _subscribeStatus.postValue(null)
            }
        }
        android.util.Log.d("[SUBSCRIBE_DEBUG]", "postSubscription EXIT - final _subscribeStatus.value: ${_subscribeStatus.value}")
    }

    private fun postFavorites(loadResponse: LoadResponse) {
        val id = loadResponse.getId()
        val isFavorite = getFavoritesData(id) != null
        _favoriteStatus.postValue(isFavorite)
    }

    private fun shouldEnableSort(type: EpisodeSortType, episodes: List<ResultEpisode>?): Boolean {
        if (episodes.isNullOrEmpty()) return false
        return when (type) {
            EpisodeSortType.NUMBER_ASC, EpisodeSortType.NUMBER_DESC -> true
            EpisodeSortType.RATING_HIGH_LOW, EpisodeSortType.RATING_LOW_HIGH ->
                episodes.any { it.score != null }

            EpisodeSortType.DATE_NEWEST, EpisodeSortType.DATE_OLDEST ->
                episodes.any { it.airDate != null }
        }
    }

    private fun postEpisodeRange(
        indexer: EpisodeIndexer?,
        range: EpisodeRange?,
        sorting: EpisodeSortType?
    ) {
        if (range == null || indexer == null || sorting == null) {
            return
        }

        val ranges = currentRanges[indexer]

        if (ranges?.contains(range) != true) {
            // if the current ranges does not include the range then select the range with the closest matching start episode
            // this usually happens when dub has less episodes then sub -> the range does not exist
            ranges?.minByOrNull { kotlin.math.abs(it.startEpisode - range.startEpisode) }
                ?.let { r ->
                    postEpisodeRange(indexer, r, sorting)
                    return
                }
        }

        val isMovie = currentResponse?.isMovie() == true
        currentIndex = indexer
        currentRange = range

        // API LOAD ON DEMAND: Check if requested range has episodes, if not fetch from API
        val currentSeasonEpisodes = currentEpisodes[indexer]
        if (!isMovie) {
            android.util.Log.d("ApiLoadOnDemand", "postEpisodeRange - Checking if episodes available for indexer: $indexer, range: $range")
            
            // Check if episodes for this indexer exist
            if (currentSeasonEpisodes.isNullOrEmpty()) {
                android.util.Log.d("ApiLoadOnDemand", "postEpisodeRange - No episodes for indexer $indexer, checking if metadata indicates episodes should exist")
                android.util.Log.d("ApiLoadOnDemand", "postEpisodeRange - selectorMetadata count: ${selectorMetadata?.size}, first few: ${selectorMetadata?.take(3)}")
                android.util.Log.d("ApiLoadOnDemand", "postEpisodeRange - currentSeasons: $currentSeasons")
                
                // Check if season exists in header metadata (currentSeasons) instead of episode metadata
                // This works because UI shows seasons from header, even if cached episodes lack season info
                val seasonHasMetadata = currentSeasons.contains(indexer.season)
                android.util.Log.d("ApiLoadOnDemand", "postEpisodeRange - seasonHasMetadata for season ${indexer.season}: $seasonHasMetadata")
                
                if (seasonHasMetadata) {
                    // Check if we've already attempted to fetch this range to prevent infinite loop
                    val fetchKey = Pair(indexer, range)
                    if (fetchKey in attemptedFetches) {
                        android.util.Log.w("ApiLoadOnDemand", "postEpisodeRange - Already attempted to fetch this range, showing empty list")
                        _episodes.postValue(Resource.Success(emptyList()))
                        return
                    }
                    attemptedFetches.add(fetchKey)
                    
                    android.util.Log.d("ApiLoadOnDemand", "postEpisodeRange - Season ${indexer.season} with dub ${indexer.dubStatus} has metadata but no episodes, fetching from API")
                    
                    // Show loading state
                    _episodes.postValue(Resource.Loading())
                    
                    // Trigger API fetch
                    viewModelScope.launchSafe {
                        val success = fetchEpisodesFromApiForRange(indexer, range)
                        if (success) {
                            android.util.Log.d("ApiLoadOnDemand", "postEpisodeRange - API fetch succeeded, re-calling postEpisodeRange")
                            // Re-call postEpisodeRange to display the newly fetched episodes
                            postEpisodeRange(indexer, range, sorting)
                        } else {
                            android.util.Log.e("ApiLoadOnDemand", "postEpisodeRange - API fetch failed, showing error")
                            // Don't leave the list stuck on Loading — show what we have
                            _episodes.postValue(Resource.Success(getSortedEpisodes(getEpisodes(indexer, range), sorting)))
                        }
                    }
                    return
                }
            } else {
                // Check if the requested range is within available episodes
                val maxEpisode = currentSeasonEpisodes.maxOfOrNull { it.episode } ?: 0
                val minEpisode = currentSeasonEpisodes.minOfOrNull { it.episode } ?: 0
                
                if (range.startEpisode > maxEpisode || range.endEpisode > maxEpisode) {
                    android.util.Log.d("ApiLoadOnDemand", "postEpisodeRange - Requested range $range exceeds cached episodes [$minEpisode-$maxEpisode], fetching from API")
                    
                    // Check if we've already attempted to fetch this range to prevent infinite loop
                    val fetchKey = Pair(indexer, range)
                    if (fetchKey in attemptedFetches) {
                        android.util.Log.w("ApiLoadOnDemand", "postEpisodeRange - Already attempted to fetch this range, showing available episodes instead")
                        // Don't re-fetch, just continue with available episodes below
                    } else {
                        attemptedFetches.add(fetchKey)
                        
                        // Show loading state
                        _episodes.postValue(Resource.Loading())
                        
                        // Trigger API fetch
                        viewModelScope.launchSafe {
                            val success = fetchEpisodesFromApiForRange(indexer, range)
                            if (success) {
                                android.util.Log.d("ApiLoadOnDemand", "postEpisodeRange - API fetch succeeded, re-calling postEpisodeRange")
                                // Re-call postEpisodeRange to display the newly fetched episodes
                                postEpisodeRange(indexer, range, sorting)
                            } else {
                                android.util.Log.e("ApiLoadOnDemand", "postEpisodeRange - API fetch failed, showing available episodes instead")
                                // Don't leave the list stuck on Loading — show what we have
                                _episodes.postValue(Resource.Success(getSortedEpisodes(getEpisodes(indexer, range), sorting)))
                            }
                        }
                        return
                    }
                }
            }
        }

        val rangeList = ranges?.map { r ->
            val text = txt(R.string.episodes_range, r.startEpisode, r.endEpisode)
            text to r
        } ?: emptyList()
        _rangeSelections.postValue(rangeList)

        val size = currentEpisodes[indexer]?.size
        _episodesCountText.postValue(

            if (isMovie) null else
                txt(
                    R.string.episode_format,
                    size,
                    txt(if (size == 1) R.string.episode else R.string.episodes),
                )

        )

        _selectedSeasonIndex.postValue(
            currentSeasons.indexOf(indexer.season)
        )

        _selectedSeason.postValue(
            if (isMovie || currentSeasons.size <= 1) null else
                (currentResponse as? EpisodeResponse)?.seasonNames.getSeasonTxt(indexer.season)
        )

        _selectedRangeIndex.postValue(
            ranges?.indexOf(range) ?: -1
        )

        _selectedRange.postValue(

            if (isMovie) null else if ((currentRanges[indexer]?.size ?: 0) > 1) {
                txt(R.string.episodes_range, range.startEpisode, range.endEpisode)
            } else {
                null
            }

        )

        _selectedDubStatusIndex.postValue(
            currentDubStatus.indexOf(indexer.dubStatus)
        )

        _selectedDubStatus.postValue(

            if (isMovie || currentDubStatus.size <= 1) null else
                txt(indexer.dubStatus)

        )

        currentId?.let { id ->
            setDub(id, indexer.dubStatus)
            setResultSeason(id, indexer.season)
            setResultEpisode(id, range.startEpisode)
        }

        preferStartEpisode = range.startEpisode
        preferStartSeason = indexer.season
        preferDubStatus = indexer.dubStatus

        generator = if (isMovie) {
            getMovie()?.let { RepoLinkGenerator(listOf(it), page = currentResponse) }
        } else {
            val episodes = currentEpisodes.filter { it.key.dubStatus == indexer.dubStatus }
                .toList()
                .sortedBy { it.first.season }
                .flatMap { it.second }

            RepoLinkGenerator(episodes, page = currentResponse)
        }

        if (isMovie) {
            _sortSelections.postValue(emptyList())
            _selectedSortingIndex.postValue(-1)
            _selectedSorting.postValue(null)

            postMovie()
        } else {
            val ret = getEpisodes(indexer, range)

            if (ret.size <= 1) {
                // we cant sort on an empty list or a list with only 1 episode
                _sortSelections.postValue(emptyList())
                _selectedSortingIndex.postValue(-1)
                _selectedSorting.postValue(null)
                android.util.Log.d("CacheFlow", "postEpisodeRange - Posting ${ret.size} episodes to _episodes LiveData (single episode case)")
                _episodes.postValue(Resource.Success(ret))
                android.util.Log.d("CacheFlow", "postEpisodeRange - Finished posting ${ret.size} episodes to _episodes LiveData (single episode case)")
            } else {
                val sortOptions = mutableListOf<Pair<UiText, EpisodeSortType>>().apply {
                    // Episode number sorting is always available
                    add(txt(R.string.sort_episodes_number_asc) to EpisodeSortType.NUMBER_ASC)
                    add(txt(R.string.sort_episodes_number_desc) to EpisodeSortType.NUMBER_DESC)

                    // Only add rating options if any episodes have ratings
                    if (shouldEnableSort(EpisodeSortType.RATING_HIGH_LOW, ret)) {
                        add(txt(R.string.sort_episodes_rating_high_low) to EpisodeSortType.RATING_HIGH_LOW)
                        add(txt(R.string.sort_episodes_rating_low_high) to EpisodeSortType.RATING_LOW_HIGH)
                    }

                    // Only add air date options if any episodes have air dates
                    if (shouldEnableSort(EpisodeSortType.DATE_NEWEST, ret)) {
                        add(txt(R.string.sort_episodes_date_newest) to EpisodeSortType.DATE_NEWEST)
                        add(txt(R.string.sort_episodes_date_oldest) to EpisodeSortType.DATE_OLDEST)
                    }
                }

                var sortIndex = sortOptions.indexOfFirst { it.second == sorting }

                // correct the sorting order so if we have a selected that is not possible we just choose the default NUMBER_ASC
                val correctedSorting = if (sortIndex == -1) {
                    sortIndex = 0
                    EpisodeSortType.NUMBER_ASC
                } else {
                    sorting
                }

                currentSorting = correctedSorting
                _sortSelections.postValue(sortOptions)
                _selectedSortingIndex.postValue(sortIndex)
                _selectedSorting.postValue(
                    when (correctedSorting) {
                        EpisodeSortType.NUMBER_ASC -> txt(R.string.sort_button_episode, "↑")
                        EpisodeSortType.NUMBER_DESC -> txt(R.string.sort_button_episode, "↓")
                        EpisodeSortType.RATING_HIGH_LOW -> txt(R.string.sort_button_rating, "↓")
                        EpisodeSortType.RATING_LOW_HIGH -> txt(R.string.sort_button_rating, "↑")
                        EpisodeSortType.DATE_NEWEST -> txt(R.string.sort_button_date, "↓")
                        EpisodeSortType.DATE_OLDEST -> txt(R.string.sort_button_date, "↑")
                    }
                )
                android.util.Log.d("CacheFlow", "postEpisodeRange - Posting ${getSortedEpisodes(ret, correctedSorting).size} episodes to _episodes LiveData")
                _episodes.postValue(Resource.Success(getSortedEpisodes(ret, correctedSorting)))
                android.util.Log.d("CacheFlow", "postEpisodeRange - Finished posting to _episodes LiveData")
            }
        }
    }

    private suspend fun postSuccessful(
        loadResponse: LoadResponse,
        mainId: Int,
        apiRepository: APIRepository,
        updateEpisodes: Boolean,
        updateFillers: Boolean,
    ) {
        android.util.Log.d("CacheFlow", "postSuccessful - mainId: $mainId, updateEpisodes: $updateEpisodes, updateFillers: $updateFillers")
        currentId = mainId
        currentResponse = loadResponse
        postPage(loadResponse, apiRepository)
        postSubscription(loadResponse)
        postFavorites(loadResponse)
        _watchStatus.postValue(getResultWatchState(mainId))

        if (updateEpisodes)
            postEpisodes(loadResponse, mainId, updateFillers)
    }

    private suspend fun postEpisodes(
        loadResponse: LoadResponse,
        mainId: Int,
        updateFillers: Boolean
    ) {
        _episodes.postValue(Resource.Loading())

        if (updateFillers) {
            updateFillers(loadResponse)
        }

        // Track episodes for lazy caching
        val episodesToCache = mutableListOf<EpisodeCacheInfo>()
        
        val allEpisodes = when (loadResponse) {
            is AnimeLoadResponse -> {
                val existingEpisodes = HashSet<Int>()
                val episodes: MutableMap<EpisodeIndexer, MutableList<ResultEpisode>> =
                    mutableMapOf()
                loadResponse.episodes.map { ep ->
                    val idIndex = ep.key.id
                    for ((index, i) in ep.value.withIndex()) {
                        val episode = i.episode ?: (index + 1)
                        val id =
                            mainId + episode + idIndex * 1_000_000 + (i.season?.times(10_000)
                                ?: 0)

                        val totalIndex =
                            i.season?.let { season ->
                                loadResponse.getTotalEpisodeIndex(
                                    episode,
                                    season
                                )
                            }

                        if (!existingEpisodes.contains(id)) {
                            existingEpisodes.add(id)
                            val seasonData = loadResponse.seasonNames.getSeason(i.season)
                            val eps =
                                buildResultEpisode(
                                    loadResponse.name,
                                    filterName(i.name),
                                    i.posterUrl,
                                    episode,
                                    i.season,
                                    if (seasonData != null) seasonData.displaySeason else i.season,
                                    i.data,
                                    loadResponse.apiName,
                                    id,
                                    index,
                                    i.score,
                                    i.description,
                                    fillers.contains(episode),
                                    loadResponse.type,
                                    mainId,
                                    totalIndex,
                                    airDate = i.date,
                                    runTime = i.runTime,
                                    seasonData = seasonData,
                                    showPoster = loadResponse.posterUrl,
                                    showBanner = loadResponse.backgroundPosterUrl,
                                    showLogo = loadResponse.logoUrl,
                                    dubStatus = ep.key,
                                )

                            // Collect episodes for lazy caching instead of caching immediately
                            episodesToCache.add(EpisodeCacheInfo(id, episode, i.season, ep.key.name))

                            val season = eps.seasonIndex ?: 0
                            val indexer = EpisodeIndexer(ep.key, season)
                            episodes[indexer]?.add(eps) ?: run {
                                episodes[indexer] = mutableListOf(eps)
                            }
                        }
                    }
                }
                episodes
            }

            is TvSeriesLoadResponse -> {
                val episodes: MutableMap<EpisodeIndexer, MutableList<ResultEpisode>> =
                    mutableMapOf()
                val existingEpisodes = HashSet<Int>()
                for ((index, episode) in loadResponse.episodes.sortedBy {
                    (it.season?.times(10_000) ?: 0) + (it.episode ?: 0)
                }.withIndex()) {
                    val episodeIndex = episode.episode ?: (index + 1)
                    val id =
                        mainId + (episode.season?.times(100_000) ?: 0) + episodeIndex + 1
                    if (!existingEpisodes.contains(id)) {
                        existingEpisodes.add(id)
                        val seasonData =
                            loadResponse.seasonNames.getSeason(episode.season)

                        val totalIndex =
                            episode.season?.let { season ->
                                loadResponse.getTotalEpisodeIndex(
                                    episodeIndex,
                                    season
                                )
                            }

                        val ep =
                            buildResultEpisode(
                                loadResponse.name,
                                filterName(episode.name),
                                episode.posterUrl,
                                episodeIndex,
                                episode.season,
                                if (seasonData != null) seasonData.displaySeason else episode.season,
                                episode.data,
                                loadResponse.apiName,
                                id,
                                index,
                                episode.score,
                                episode.description,
                                null,
                                loadResponse.type,
                                mainId,
                                totalIndex,
                                airDate = episode.date,
                                runTime = episode.runTime,
                                seasonData = seasonData,
                                showPoster = loadResponse.posterUrl,
                                showBanner = loadResponse.backgroundPosterUrl,
                                showLogo = loadResponse.logoUrl,
                            )

                        // Collect episodes for lazy caching instead of caching immediately
                        episodesToCache.add(EpisodeCacheInfo(id, episodeIndex, episode.season, "None"))

                        val season = ep.seasonIndex ?: 0
                        val indexer = EpisodeIndexer(DubStatus.None, season)

                        episodes[indexer]?.add(ep) ?: kotlin.run {
                            episodes[indexer] = mutableListOf(ep)
                        }
                    }
                }
                episodes
            }

            is MovieLoadResponse -> {
                singleMap(
                    buildResultEpisode(
                        loadResponse.name,
                        loadResponse.name,
                        null,
                        0,
                        null,
                        null,
                        loadResponse.dataUrl,
                        loadResponse.apiName,
                        (mainId), // HAS SAME ID
                        0,
                        null,
                        null,
                        null,
                        loadResponse.type,
                        mainId,
                        null,
                        showPoster = loadResponse.posterUrl,
                        showBanner = loadResponse.backgroundPosterUrl,
                        showLogo = loadResponse.logoUrl,
                    )
                )
            }

            is LiveStreamLoadResponse -> {
                singleMap(
                    buildResultEpisode(
                        loadResponse.name,
                        loadResponse.name,
                        null,
                        0,
                        null,
                        null,
                        loadResponse.dataUrl,
                        loadResponse.apiName,
                        (mainId), // HAS SAME ID
                        0,
                        null,
                        null,
                        null,
                        loadResponse.type,
                        mainId,
                        null,
                        showPoster = loadResponse.posterUrl,
                        showBanner = loadResponse.backgroundPosterUrl,
                        showLogo = loadResponse.logoUrl,
                    )
                )
            }

            is TorrentLoadResponse -> {
                singleMap(
                    buildResultEpisode(
                        loadResponse.name,
                        loadResponse.name,
                        null,
                        0,
                        null,
                        null,
                        loadResponse.torrent ?: loadResponse.magnet ?: "",
                        loadResponse.apiName,
                        (mainId), // HAS SAME ID
                        0,
                        null,
                        null,
                        null,
                        loadResponse.type,
                        mainId,
                        null,
                        showPoster = loadResponse.posterUrl,
                        showBanner = loadResponse.backgroundPosterUrl,
                        showLogo = loadResponse.logoUrl,
                    )
                )
            }

            else -> {
                mapOf()
            }
        }

        val seasonsSelection = mutableSetOf<Int>()
        val dubSelection = mutableSetOf<DubStatus>()
        allEpisodes.keys.forEach { key ->
            seasonsSelection += key.season
            dubSelection += key.dubStatus
        }
        currentDubStatus = dubSelection.toList()
        currentSeasons = seasonsSelection.toList()
        _dubSubSelections.postValue(dubSelection.map { txt(it) to it })
        if (loadResponse is EpisodeResponse) {
            _seasonSelections.postValue(seasonsSelection.map { seasonNumber ->
                loadResponse.seasonNames.getSeasonTxt(seasonNumber) to seasonNumber
            })
        }

        currentEpisodes = allEpisodes
        val ranges = getRanges(allEpisodes, EPISODE_RANGE_SIZE)
        currentRanges = ranges


        // this takes the indexer most preferable by the user given the current sorting
        val min = ranges.keys.minByOrNull { index ->
            kotlin.math.abs(
                index.season - (preferStartSeason ?: 1)
            ) + if (index.dubStatus == preferDubStatus) 0 else 100000
        }

        // this takes the range most preferable by the user given the current sorting
        val ranger = ranges[min]
        val range = ranger?.firstOrNull {
            it.startEpisode >= (preferStartEpisode ?: 0)
        } ?: ranger?.lastOrNull()

        postEpisodeRange(min, range, DataStoreHelper.resultsSortingMode)
        postResume()
        
        // Lazy cache episodes in background to avoid ANR
        // Cache all episodes progressively
        val sortedEpisodesToCache = episodesToCache
            .sortedWith(compareBy({ it.season ?: 0 }, { it.episode }))
        
        android.util.Log.d(CACHE_DEBUG_TAG, "[POST_EPISODES] Caching all ${sortedEpisodesToCache.size} episodes")
        viewModelScope.launch(Dispatchers.IO) {
            cacheEpisodesProgressively(sortedEpisodesToCache, mainId, loadResponse)
        }
    }
    
    private suspend fun cacheEpisodesProgressively(
        episodesToCache: List<EpisodeCacheInfo>,
        mainId: Int,
        loadResponse: LoadResponse
    ) {
        android.util.Log.d("CacheFlow", "cacheEpisodesProgressively - loadResponse type: ${loadResponse::class.simpleName}, episodesToCache size: ${episodesToCache.size}")
        
        val batchSize = 10
        val delayBetweenBatches = 50L // ms
        
        android.util.Log.d(CACHE_DEBUG_TAG, "[METADATA_ONLY] Starting progressive episode caching - total episodes: ${episodesToCache.size}, parentId: $mainId")
        
        // Log API response dub status keys for debugging
        if (loadResponse is AnimeLoadResponse) {
            android.util.Log.d(CACHE_DEBUG_TAG, "[METADATA_ONLY] API response dub status keys: ${loadResponse.episodes.keys}")
            loadResponse.episodes.forEach { (dubStatus, episodes) ->
                android.util.Log.d(CACHE_DEBUG_TAG, "[METADATA_ONLY] DubStatus $dubStatus: ${episodes.size} episodes")
            }
        }
        
        episodesToCache.chunked(batchSize).forEachIndexed { batchIndex, batch ->
            batch.forEach { (id, episode, season, dubStatus) ->
                android.util.Log.d("CacheFlow", "[CACHE_LOOP] Processing episode $episode season $season id $id dubStatus $dubStatus")
                try {
                    val existingCachedEpisode = getKey<DownloadObjects.DownloadEpisodeCached>(DOWNLOAD_EPISODE_CACHE, id.toString())
                    // Refresh policy: write if missing, older than 24h, or from the pre-enrichment format
                    val needsRefresh = existingCachedEpisode == null ||
                        existingCachedEpisode.cacheTime < System.currentTimeMillis() - (24 * 60 * 60 * 1000L) ||
                        existingCachedEpisode.totalEpisodeIndex == null
                    if (needsRefresh) {
                        android.util.Log.d("CacheFlow", "[CACHE_LOOP] Episode $episode needs ${if (existingCachedEpisode == null) "caching" else "refreshing"}")
                        // Find the original episode data from loadResponse
                        val episodeData = when (loadResponse) {
                            is AnimeLoadResponse -> {
                                loadResponse.episodes.flatMap { ep -> ep.value }.firstOrNull { 
                                    it.episode == episode && (it.season ?: 0) == (season ?: 0) 
                                }
                            }
                            is TvSeriesLoadResponse -> {
                                loadResponse.episodes.firstOrNull { 
                                    it.episode == episode && (it.season ?: 0) == (season ?: 0) 
                                }
                            }
                            else -> null
                        }
                        
                        // Use dubStatus from EpisodeCacheInfo directly (preserved from API response)
                        android.util.Log.d("CacheFlow", "[METADATA_ONLY] Caching episode $episode season $season with dubStatus: $dubStatus")
                        
                        episodeData?.let { data ->
                            val episodeResponse = loadResponse as? EpisodeResponse
                            val seasonData = episodeResponse?.seasonNames?.getSeason(season)
                            val episodeCached = DownloadObjects.DownloadEpisodeCached(
                                name = data.name,
                                poster = data.posterUrl,
                                episode = episode,
                                season = season,
                                id = id,
                                parentId = mainId,
                                score = data.score,
                                description = data.description,
                                date = data.date,
                                cacheTime = System.currentTimeMillis(),
                                dubStatus = dubStatus,
                                data = data.data,
                                totalEpisodeIndex = season?.let {
                                    episodeResponse?.getTotalEpisodeIndex(episode, it)
                                },
                                displaySeason = seasonData?.displaySeason ?: season,
                                runTime = data.runTime,
                                isFiller = fillers.contains(episode)
                            )
                            CloudStreamApp.setKey(
                                DOWNLOAD_EPISODE_CACHE,
                                id.toString(),
                                episodeCached
                            )
                            android.util.Log.d("CacheFlow", "[CACHE_LOOP] Episode cached successfully, calling updateParentIndex")
                            updateParentIndex(mainId, id.toString())
                        } ?: android.util.Log.e("CacheFlow", "[CACHE_LOOP] episodeData is null for episode $episode season $season")
                    } else {
                        android.util.Log.d("CacheFlow", "[CACHE_LOOP] Episode already cached and fresh, skipping")
                    }
                } catch (e: Exception) {
                    android.util.Log.e("CacheFlow", "[CACHE_LOOP] Error caching episode: ${e.message}", e)
                    logError(e)
                }
            }
            
            // Small delay between batches to prevent blocking
            if (batchIndex < episodesToCache.size / batchSize) {
                delay(delayBetweenBatches)
            }
        }
        
        android.util.Log.d(CACHE_DEBUG_TAG, "[METADATA_ONLY] Episode caching completed - updating header to metadataOnlyMode=false")
        // Update header to mark as fully cached.
        // Try direct lookups by ID and URL instead of scanning all headers
        val cachedHeader = getKey<DownloadObjects.DownloadHeaderCached>(
            DOWNLOAD_HEADER_CACHE, mainId.toString()
        ) ?: getKey<DownloadObjects.DownloadHeaderCached>(
            DOWNLOAD_HEADER_CACHE, currentResponse?.url ?: mainId.toString()
        )
        if (cachedHeader != null && cachedHeader.metadataOnlyMode) {
            val headerKey = cachedHeader.url ?: mainId.toString()
            android.util.Log.d(CACHE_DEBUG_TAG, "[METADATA_ONLY] Updating header metadataOnlyMode from true to false - id: $mainId")
            val updatedHeader = cachedHeader.copy(metadataOnlyMode = false)
            CloudStreamApp.setKey(DOWNLOAD_HEADER_CACHE, headerKey, updatedHeader)
            android.util.Log.d(CACHE_DEBUG_TAG, "[METADATA_ONLY] Header updated successfully - metadataOnlyMode: false")
        }
    }

    private fun postResume() {
        _resumeWatching.postValue(resume())
    }

    private fun resume(): ResumeWatchingStatus? {
        val correctId = currentId ?: return null
        val resume = getLastWatched(correctId)
        val resumeParentId = resume?.parentId
        if (resumeParentId != correctId) return null // is null or smth went wrong with getLastWatched
        val resumeId = resume.episodeId ?: return null// invalid episode id
        val response = currentResponse ?: return null
        // kinda ugly ik
        val episode =
            currentEpisodes.values.flatten().firstOrNull { it.id == resumeId } ?: return null

        val isMovie = response.isMovie()

        val progress = getViewPos(resume.episodeId)?.let { viewPos ->
            ResumeProgress(
                progress = (viewPos.position / 1000).toInt(),
                maxProgress = (viewPos.duration / 1000).toInt(),
                progressLeft = txt(R.string.action_continue)
            )
        }

        return ResumeWatchingStatus(progress = progress, isMovie = isMovie, result = episode)
    }

    private fun loadTrailers(loadResponse: LoadResponse) = ioSafe {
        _trailers.postValue(
            getTrailers(
                loadResponse,
                3
            )
        ) // we dont want to fetch too many trailers
    }

    private suspend fun getTrailers(
        loadResponse: LoadResponse,
        limit: Int = 0
    ): List<ExtractedTrailerData> =
        coroutineScope {
            val returnlist = ArrayList<ExtractedTrailerData>()
            loadResponse.trailers.windowed(limit, limit, true).takeWhile { list ->
                list.amap { trailerData ->
                    try {
                        val links = arrayListOf<Pair<ExtractorLink,String>>()
                        val subs = arrayListOf<SubtitleFile>()
                        if (!loadExtractor(
                                trailerData.extractorUrl,
                                trailerData.referer,
                                { subs.add(it) },
                                { links.add(Pair(it,trailerData.extractorUrl))}) && trailerData.raw
                        ) {
                            arrayListOf(
                                Pair(
                                    newExtractorLink(
                                    "",
                                    "Trailer",
                                    trailerData.extractorUrl,
                                    type = INFER_TYPE
                                ) {
                                    this.referer = trailerData.referer ?: ""
                                    this.quality = Qualities.Unknown.value
                                    this.headers = trailerData.headers
                                },trailerData.extractorUrl)
                            ) to arrayListOf()
                        } else {
                            links to subs
                        }
                    } catch (e: Throwable) {
                        logError(e)
                        null
                    }
                }.filterNotNull().map { (links, subs) -> ExtractedTrailerData(links, subs) }.let {
                    returnlist.addAll(it)
                }

                returnlist.size < limit
            }
            returnlist
        }

    // this instantly updates the metadata on the page
    fun postPage(loadResponse: LoadResponse, apiRepository: APIRepository) {
        android.util.Log.d("MetadataSwap", "postPage called with: ${loadResponse.name}, actors: ${loadResponse.actors?.size}, plot: ${loadResponse.plot?.take(30)}")
        // Only update recommendations if the response actually has them - preserves
        // existing recommendations when loading from offline/cache responses that
        // carry null recommendations (e.g. after a metadata swap)
        loadResponse.recommendations?.let {
            _recommendations.postValue(it)
        }
        // Force UI refresh by posting null first, then the new value
        _page.postValue(null)
        _page.postValue(Resource.Success(loadResponse.toResultData(apiRepository)))
    }

    private suspend fun parseActorsFromCache(cacheActors: List<String>?): List<ActorData>? = withContext(Dispatchers.Default) {
        android.util.Log.d("CacheFlow", "parseActorsFromCache - Starting actor parsing, input actors count: ${cacheActors?.size}")
        val actors = cacheActors?.mapNotNull { actorDataString ->
            try {
                val parts = actorDataString.split("|")
                if (parts.size >= 2) {
                    ActorData(
                        actor = Actor(name = parts[0], image = parts.getOrNull(1) ?: ""),
                        role = parts.getOrNull(2)?.let { roleName ->
                            try { ActorRole.valueOf(roleName) } catch (e: IllegalArgumentException) { null }
                        }
                    )
                } else {
                    // Fallback for old cached data or malformed data
                    android.util.Log.w("CacheFlow", "parseActorsFromCache - Malformed actor data: $actorDataString")
                    ActorData(
                        actor = Actor(name = actorDataString, image = "android.resource://com.lagradost.cloudstream3/drawable/example_poster"),
                        role = null
                    )
                }
            } catch (e: Exception) {
                android.util.Log.e("CacheFlow", "parseActorsFromCache - Error parsing actor data: $actorDataString", e)
                null
            }
        }
        android.util.Log.d("CacheFlow", "parseActorsFromCache - Parsed actors count: ${actors?.size}")
        actors
    }

    @Suppress("DEPRECATION")
    private suspend fun createOfflineLoadResponse(
        cachedHeader: DownloadObjects.DownloadHeaderCached,
        url: String,
        apiName: String,
        api: MainAPI
    ): LoadResponse = withContext(Dispatchers.Default) {
        android.util.Log.d("CacheFlow", "createOfflineLoadResponse - Input cached header fields - plot: ${cachedHeader.plot?.take(30)}, backgroundPosterUrl: ${cachedHeader.backgroundPosterUrl?.take(30)}, tags: ${cachedHeader.tags?.size}, actors: ${cachedHeader.actors?.size}")
        
        // Use fallback name if cached name is blank - try to extract from URL session data
        val name = if (cachedHeader.name.isBlank()) {
            // Try to extract name from URL session data using regex
            try {
                val nameMatch = Regex("\"name\":\"([^\"]+)\"").find(url)
                nameMatch?.groupValues?.get(1) ?: "Unknown"
            } catch (e: Exception) {
                android.util.Log.d("CacheFlow", "createOfflineLoadResponse - Failed to extract name from URL, using 'Unknown'")
                "Unknown"
            }
        } else {
            cachedHeader.name
        }
        android.util.Log.d("CacheFlow", "createOfflineLoadResponse - Using name: $name (cached: '${cachedHeader.name}')")
        
        // Parse cached actor data back to ActorData objects
        val actors = parseActorsFromCache(cachedHeader.actors)

        // Use LoadResponseFromSearch to avoid episodes field - UI will use _episodes LiveData instead
        val response = LoadResponseFromSearch(
            name = name,
            url = url,
            apiName = apiName,
            type = cachedHeader.type,
            posterUrl = cachedHeader.poster,
            year = cachedHeader.year,
            plot = cachedHeader.plot,
            score = cachedHeader.score?.let { if (it >= 0 && it <= 10) Score.from10(it) else null },
            tags = cachedHeader.tags,
            duration = cachedHeader.duration,
            trailers = cachedHeader.trailers?.map { trailer ->
                TrailerData(
                    extractorUrl = trailer.extractorUrl,
                    referer = trailer.referer,
                    raw = trailer.raw,
                    headers = trailer.headers
                )
            }?.toMutableList() ?: mutableListOf(),
            // Restore cached recommendations — postPage only posts when the
            // response carries them, so a null here leaves the recommendations
            // panel empty on every cache-first load (loadOfflineEpisodes can
            // also return early for metadata-only headers before it posts).
            recommendations = cachedHeader.recommendations?.map { rec ->
                object : SearchResponse {
                    override val name: String = rec.name
                    override val url: String = rec.url
                    override val apiName: String = rec.apiName
                    override var posterUrl: String? = rec.posterUrl
                    override var posterHeaders: Map<String, String>? = null
                    override var id: Int? = null
                    override var type: TvType? = rec.type
                    override var score: Score? = null
                    override var quality: SearchQuality? = null
                    override var tags: List<String>? = null
                }
            },
            actors = actors,
            comingSoon = cachedHeader.comingSoon ?: false,
            // FIX: Restore syncData from cached header
            syncData = cachedHeader.syncData?.toMutableMap() ?: mutableMapOf(),
            posterHeaders = cachedHeader.posterHeaders,
            backgroundPosterUrl = cachedHeader.backgroundPosterUrl,
            logoUrl = cachedHeader.logoUrl,
            contentRating = cachedHeader.contentRating,
            uniqueUrl = url,
            id = cachedHeader.id,
            showStatus = cachedHeader.showStatus?.let { try { ShowStatus.valueOf(it) } catch (e: Exception) { null } }
        )

        android.util.Log.d("[CACHE_SYNC_DEBUG]", "createOfflineLoadResponse - syncData restored: ${response.syncData}, cachedHeader.syncData: ${cachedHeader.syncData}")
        
        android.util.Log.d("CacheFlow", "createOfflineLoadResponse - Output LoadResponse type: LoadResponseFromSearch (no episodes field)")
        android.util.Log.d("CacheFlow", "createOfflineLoadResponse - Output LoadResponse fields - plot: ${response.plot?.take(30)}, backgroundPosterUrl: ${response.backgroundPosterUrl?.take(30)}, tags: ${response.tags?.size}, actors: ${response.actors?.size}")
        response
    }

    private fun processAndPostEpisodes(
        episodes: List<DownloadObjects.DownloadEpisodeCached>,
        cachedHeader: DownloadObjects.DownloadHeaderCached,
        apiName: String,
        validUrl: String,
        api: MainAPI,
        parentId: Int
    ) {
        val resultEpisodes = episodes.mapIndexed { index, cached ->
            val posDur = getViewPos(cached.id)
            val episodeData = cached.data ?: ""
            val parsedDubStatus = try {
                cached.dubStatus?.let { DubStatus.valueOf(it) }
            } catch (_: Exception) { null }
            ResultEpisode(
                headerName = cachedHeader.name ?: "",
                name = cached.name ?: "Episode ${cached.episode}",
                poster = cached.poster,
                episode = cached.episode,
                seasonIndex = cached.season?.let { it - 1 },
                season = cached.season,
                data = episodeData,
                apiName = apiName,
                id = cached.id,
                index = index,
                position = posDur?.position ?: 0,
                duration = posDur?.duration ?: 0,
                score = cached.score,
                description = cached.description,
                isFiller = cached.isFiller,
                tvType = cachedHeader.type ?: TvType.Anime,
                parentId = parentId,
                videoWatchState = getVideoWatchState(cached.id) ?: VideoWatchState.None,
                totalEpisodeIndex = cached.totalEpisodeIndex ?: cached.episode,
                airDate = cached.date,
                runTime = cached.runTime,
                showPoster = cachedHeader.poster,
                showBanner = cachedHeader.backgroundPosterUrl,
                showLogo = cachedHeader.logoUrl,
                dubStatus = parsedDubStatus,
            )
        }
        
        android.util.Log.d("CacheFlow", "Converted ${resultEpisodes.size} episodes to ResultEpisode format")
        
        // Create indexer for the episodes
        val indexer = EpisodeIndexer(
            dubStatus = DubStatus.Subbed,
            season = 0
        )
        
        // Use default range and sorting
        val range = EpisodeRange(
            startIndex = 0,
            length = resultEpisodes.size,
            startEpisode = resultEpisodes.firstOrNull()?.episode ?: 1,
            endEpisode = resultEpisodes.lastOrNull()?.episode ?: 1
        )
        
        postEpisodeRange(
            indexer = indexer,
            range = range,
            sorting = EpisodeSortType.NUMBER_ASC
        )
        
        // Update episodes list directly
        _episodes.postValue(Resource.Success(resultEpisodes))
        
        android.util.Log.d("CacheFlow", "=== PROGRESSIVE EPISODE LOADING COMPLETE ===")
    }

    private suspend fun triggerOnDemandEpisodeFetch(
        parentId: Int,
        cachedHeader: DownloadObjects.DownloadHeaderCached,
        apiName: String,
        validUrl: String,
        api: MainAPI
    ) {
        android.util.Log.d(CACHE_DEBUG_TAG, "[METADATA_ONLY] triggerOnDemandEpisodeFetch - Fetching episodes for parentId: $parentId, url: $validUrl")
        
        try {
            val repo = APIRepository(api)
            when (val data = repo.load(validUrl)) {
                is Resource.Failure -> {
                    android.util.Log.e(CACHE_DEBUG_TAG, "[METADATA_ONLY] On-demand fetch failed")
                    _page.postValue(data)
                }
                is Resource.Success<*> -> {
                    val loadResponse = data.value as? LoadResponse
                    if (loadResponse != null) {
                        android.util.Log.d(CACHE_DEBUG_TAG, "[METADATA_ONLY] On-demand fetch succeeded - episodes: ${(loadResponse as? AnimeLoadResponse)?.episodes?.values?.flatten()?.size ?: (loadResponse as? TvSeriesLoadResponse)?.episodes?.size}")
                        
                        // Cache episodes directly with their data - don't rely on loadResponse lookup later
                        val episodesToCache = mutableListOf<EpisodeCacheInfo>()
                        when (loadResponse) {
                            is AnimeLoadResponse -> {
                                loadResponse.episodes.forEach { (dubStatus, episodeList) ->
                                    episodeList.forEachIndexed { index, episode ->
                                        val episodeNumber = episode.episode ?: (index + 1)
                                        val id = parentId + episodeNumber + dubStatus.id * 1_000_000 + (episode.season?.times(10_000) ?: 0)
                                        episodesToCache.add(EpisodeCacheInfo(id, episodeNumber, episode.season, dubStatus.name))
                                        
                                        // Cache episode immediately with full data
                                        val episodeResponse = loadResponse as? EpisodeResponse
                                        val seasonData = episodeResponse?.seasonNames?.getSeason(episode.season)
                                        val episodeCached = DownloadObjects.DownloadEpisodeCached(
                                            name = episode.name,
                                            poster = episode.posterUrl,
                                            episode = episodeNumber,
                                            season = episode.season,
                                            id = id,
                                            parentId = parentId,
                                            score = episode.score,
                                            description = episode.description,
                                            date = episode.date,
                                            cacheTime = System.currentTimeMillis(),
                                            dubStatus = dubStatus.name,
                                            data = episode.data,
                                            totalEpisodeIndex = episode.season?.let {
                                                episodeResponse?.getTotalEpisodeIndex(episodeNumber, it)
                                            },
                                            displaySeason = seasonData?.displaySeason ?: episode.season,
                                            runTime = episode.runTime,
                                            isFiller = fillers.contains(episodeNumber)
                                        )
                                        CloudStreamApp.setKey(
                                            DOWNLOAD_EPISODE_CACHE,
                                            id.toString(),
                                            episodeCached
                                        )
                                        updateParentIndex(parentId, id.toString())
                                    }
                                }
                            }
                            is TvSeriesLoadResponse -> {
                                loadResponse.episodes.forEachIndexed { index, episode ->
                                    val id = parentId + (episode.season?.times(100_000) ?: 0) + (episode.episode ?: (index + 1)) + 1
                                    episodesToCache.add(EpisodeCacheInfo(id, episode.episode ?: (index + 1), episode.season, "None"))
                                    
                                    // Cache episode immediately with full data
                                    val seasonData = loadResponse.seasonNames?.getSeason(episode.season)
                                    val episodeCached = DownloadObjects.DownloadEpisodeCached(
                                        name = episode.name,
                                        poster = episode.posterUrl,
                                        episode = episode.episode ?: (index + 1),
                                        season = episode.season,
                                        id = id,
                                        parentId = parentId,
                                        score = episode.score,
                                        description = episode.description,
                                        date = episode.date,
                                        cacheTime = System.currentTimeMillis(),
                                        dubStatus = "None",
                                        data = episode.data,
                                        totalEpisodeIndex = episode.season?.let {
                                            loadResponse.getTotalEpisodeIndex(episode.episode ?: (index + 1), it)
                                        },
                                        displaySeason = seasonData?.displaySeason ?: episode.season,
                                        runTime = episode.runTime,
                                        isFiller = fillers.contains(episode.episode ?: (index + 1))
                                    )
                                    CloudStreamApp.setKey(
                                        DOWNLOAD_EPISODE_CACHE,
                                        id.toString(),
                                        episodeCached
                                    )
                                    updateParentIndex(parentId, id.toString())
                                }
                            }
                            else -> {}
                        }
                        
                        android.util.Log.d(CACHE_DEBUG_TAG, "[METADATA_ONLY] Cached ${episodesToCache.size} episodes directly with full data")
                        
                        // Update cachedHeader to metadataOnlyMode=false before reload to prevent race condition
                        val updatedHeader = cachedHeader.copy(metadataOnlyMode = false)
                        
                        // Reload offline episodes after caching to update UI
                        android.util.Log.d(CACHE_DEBUG_TAG, "[METADATA_ONLY] Reloading offline episodes after on-demand fetch")
                        loadOfflineEpisodes(parentId, updatedHeader, apiName, validUrl, api)
                    }
                }
                else -> {
                    android.util.Log.w(CACHE_DEBUG_TAG, "[METADATA_ONLY] On-demand fetch returned unexpected state")
                }
            }
        } catch (e: Exception) {
            android.util.Log.e(CACHE_DEBUG_TAG, "[METADATA_ONLY] On-demand fetch exception: ${e.message}", e)
        }
    }

    private suspend fun fetchEpisodesFromApiForRange(
        indexer: EpisodeIndexer,
        range: EpisodeRange
    ): Boolean {
        android.util.Log.d("ApiLoadOnDemand", "fetchEpisodesFromApiForRange - Fetching from API for indexer: $indexer, range: $range")

        val repo = currentRepo ?: run {
            android.util.Log.e("ApiLoadOnDemand", "fetchEpisodesFromApiForRange - currentRepo is null")
            return false
        }
        val parentId = currentId ?: run {
            android.util.Log.e("ApiLoadOnDemand", "fetchEpisodesFromApiForRange - currentId is null")
            return false
        }
        
        // Try to get URL from cached header using all possible keys
        // First try by parentId (as string), then by URL from currentResponse
        val cachedHeader = getKey<DownloadObjects.DownloadHeaderCached>(DOWNLOAD_HEADER_CACHE, parentId.toString())
        android.util.Log.d("ApiLoadOnDemand", "fetchEpisodesFromApiForRange - cachedHeader by parentId: ${cachedHeader != null}")
        
        val validUrl = if (cachedHeader != null) {
            cachedHeader.url ?: cachedHeader.originalUrl
        } else {
            // Fallback: use currentResponse.url directly
            // Note: Some APIs use JSON objects as URL identifiers
            android.util.Log.d("ApiLoadOnDemand", "fetchEpisodesFromApiForRange - cachedHeader null, using currentResponse.url: ${currentResponse?.url}")
            currentResponse?.url
        }
        
        if (validUrl.isNullOrBlank()) {
            android.util.Log.e("ApiLoadOnDemand", "fetchEpisodesFromApiForRange - No URL found in any source")
            return false
        }
        
        android.util.Log.d("ApiLoadOnDemand", "Using URL: $validUrl")

        return try {
            _apiFetchInProgress.postValue(true)
            android.util.Log.d("ApiLoadOnDemand", "Calling API with url: $validUrl")

            when (val data = repo.load(validUrl)) {
                is Resource.Failure -> {
                    android.util.Log.e("ApiLoadOnDemand", "API fetch failed")
                    _refreshError.postValue("Failed to load episodes from API")
                    false
                }
                is Resource.Success<*> -> {
                    val loadResponse = data.value as? LoadResponse
                    if (loadResponse != null) {
                        android.util.Log.d("ApiLoadOnDemand", "API fetch succeeded - extracting episodes for season ${indexer.season}, dub ${indexer.dubStatus}")

                        // Extract episodes matching the requested season/dub/range
                        // First, get all episodes for the season to check total count
                        val allEpisodesForSeason = when (loadResponse) {
                            is AnimeLoadResponse -> {
                                android.util.Log.d("ApiLoadOnDemand", "AnimeLoadResponse - available dub keys: ${loadResponse.episodes.keys}")
                                android.util.Log.d("ApiLoadOnDemand", "AnimeLoadResponse - requested dub status: ${indexer.dubStatus}")
                                
                                val episodesForDub = loadResponse.episodes[indexer.dubStatus] 
                                    ?: loadResponse.episodes.keys.firstOrNull()?.let { loadResponse.episodes[it] } 
                                    ?: emptyList()
                                android.util.Log.d("ApiLoadOnDemand", "AnimeLoadResponse - episodes for dub: ${episodesForDub.size}")
                                
                                episodesForDub.filter { (it.season ?: 0) == indexer.season }
                            }
                            is TvSeriesLoadResponse -> {
                                loadResponse.episodes.filter { it.season == indexer.season }
                            }
                            else -> emptyList()
                        }
                        
                        android.util.Log.d("ApiLoadOnDemand", "Total episodes for season ${indexer.season}: ${allEpisodesForSeason.size}")
                        
                        // If total episodes < 100, load all episodes for this season
                        val extractedEpisodes = if (allEpisodesForSeason.size < 100) {
                            android.util.Log.d("ApiLoadOnDemand", "Loading all ${allEpisodesForSeason.size} episodes (count < 100)")
                            allEpisodesForSeason
                        } else {
                            android.util.Log.d("ApiLoadOnDemand", "Loading range ${range.startEpisode}-${range.endEpisode} (count >= 100)")
                            allEpisodesForSeason.filter { ep ->
                                val epNum = ep.episode ?: 0
                                epNum >= range.startEpisode && epNum <= range.endEpisode
                            }
                        }

                        android.util.Log.d("ApiLoadOnDemand", "Extracted ${extractedEpisodes.size} episodes for range")

                        if (extractedEpisodes.isEmpty()) {
                            android.util.Log.w("ApiLoadOnDemand", "No episodes found for requested range")
                            false
                        } else {
                            // Convert to ResultEpisode format
                            val resultEpisodes = extractedEpisodes.mapIndexed { index, episode ->
                                val id = when (loadResponse) {
                                    is AnimeLoadResponse -> {
                                        parentId + (episode.episode ?: 0) + indexer.dubStatus.id * 1_000_000 + (episode.season?.times(10_000) ?: 0)
                                    }
                                    is TvSeriesLoadResponse -> {
                                        parentId + (episode.season?.times(100_000) ?: 0) + (episode.episode ?: (index + 1)) + 1
                                    }
                                    else -> parentId + index
                                }

                                val posDur = getViewPos(id)
                                val watchState = getVideoWatchState(id) ?: VideoWatchState.None
                                val episodeNumber = episode.episode ?: (index + 1)

                                ResultEpisode(
                                    headerName = loadResponse.name,
                                    name = episode.name,
                                    poster = episode.posterUrl,
                                    episode = episodeNumber,
                                    seasonIndex = episode.season?.let { it - 1 },
                                    season = episode.season,
                                    data = episode.data,
                                    apiName = loadResponse.apiName,
                                    id = id,
                                    index = index,
                                    position = posDur?.position ?: 0,
                                    duration = posDur?.duration ?: 0,
                                    score = episode.score,
                                    description = episode.description,
                                    isFiller = fillers.contains(episodeNumber),
                                    tvType = loadResponse.type,
                                    parentId = parentId,
                                    videoWatchState = watchState,
                                    totalEpisodeIndex = episode.season?.let {
                                        (loadResponse as? EpisodeResponse)?.getTotalEpisodeIndex(episodeNumber, it)
                                    },
                                    airDate = episode.date,
                                    showPoster = loadResponse.posterUrl,
                                    showBanner = loadResponse.backgroundPosterUrl,
                                    showLogo = loadResponse.logoUrl,
                                    dubStatus = indexer.dubStatus,
                                )
                            }

                            // Cache the newly fetched episodes
                            resultEpisodes.forEach { episode ->
                                val cachedEpisode = DownloadObjects.DownloadEpisodeCached(
                                    name = episode.name,
                                    poster = episode.poster,
                                    episode = episode.episode,
                                    season = episode.season,
                                    parentId = parentId,
                                    score = episode.score,
                                    description = episode.description,
                                    date = episode.airDate,
                                    cacheTime = System.currentTimeMillis(),
                                    dubStatus = indexer.dubStatus.name,
                                    data = episode.data,
                                    totalEpisodeIndex = episode.totalEpisodeIndex,
                                    runTime = episode.runTime,
                                    isFiller = episode.isFiller,
                                    id = episode.id
                                )
                                setKey(DOWNLOAD_EPISODE_CACHE, episode.id.toString(), cachedEpisode)
                            }
                            android.util.Log.d("ApiLoadOnDemand", "Cached ${resultEpisodes.size} episodes")

                            // Update currentEpisodes map
                            val existingEpisodes = currentEpisodes[indexer] ?: emptyList()
                            val allEpisodes = (existingEpisodes + resultEpisodes)
                                .sortedBy { it.episode }
                                .distinctBy { it.id }
                            val newMap = currentEpisodes.toMutableMap()
                            newMap[indexer] = allEpisodes
                            currentEpisodes = newMap

                            // Update selectorMetadata with newly cached episodes (with correct season info)
                            val newMetadata = resultEpisodes.map { episode ->
                                EpisodeSelectorMetadata(
                                    id = episode.id,
                                    season = episode.season ?: indexer.season,
                                    episode = episode.episode,
                                    dubStatus = indexer.dubStatus.name
                                )
                            }
                            selectorMetadata = (selectorMetadata ?: emptyList()) + newMetadata
                            android.util.Log.d("ApiLoadOnDemand", "Updated selectorMetadata with ${newMetadata.size} new episodes, total: ${selectorMetadata?.size}")

                            android.util.Log.d("ApiLoadOnDemand", "Updated currentEpisodes for indexer $indexer, total: ${allEpisodes.size}")
                            true
                        }
                    } else {
                        android.util.Log.e("ApiLoadOnDemand", "API response is not LoadResponse")
                        false
                    }
                }
                else -> {
                    android.util.Log.w("ApiLoadOnDemand", "API returned unexpected state")
                    false
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("ApiLoadOnDemand", "Exception during API fetch: ${e.message}", e)
            _refreshError.postValue("Failed to load episodes: ${e.message}")
            false
        } finally {
            _apiFetchInProgress.postValue(false)
        }
    }

    private fun loadOfflineEpisodes(parentId: Int, cachedHeader: DownloadObjects.DownloadHeaderCached, apiName: String, validUrl: String, api: MainAPI) {
        ioSafe {
            android.util.Log.d("CacheFlow", "loadOfflineEpisodes - Using DOWNLOAD_HEADER_CACHE for: ${cachedHeader.name}")
            android.util.Log.d("CacheFlow", "Cached header fields - plot: ${cachedHeader.plot?.take(30)}, backgroundPosterUrl: ${cachedHeader.backgroundPosterUrl?.take(30)}, tags: ${cachedHeader.tags?.size}, actors: ${cachedHeader.actors?.size}")
            android.util.Log.d(CACHE_DEBUG_TAG, "[METADATA_ONLY] loadOfflineEpisodes - metadataOnlyMode: ${cachedHeader.metadataOnlyMode}")
            
            // Check if header is in metadata-only mode and trigger on-demand fetch if needed
            if (cachedHeader.metadataOnlyMode) {
                android.util.Log.d(CACHE_DEBUG_TAG, "[METADATA_ONLY] Header is in metadata-only mode - checking if episodes need fetching")
                val episodeIds = getEpisodesByParentId(parentId)
                if (episodeIds == null || episodeIds.isEmpty()) {
                    android.util.Log.d(CACHE_DEBUG_TAG, "[METADATA_ONLY] No cached episodes found - triggering on-demand episode fetch")
                    triggerOnDemandEpisodeFetch(parentId, cachedHeader, apiName, validUrl, api)
                    return@ioSafe
                } else {
                    android.util.Log.d(CACHE_DEBUG_TAG, "[METADATA_ONLY] Found ${episodeIds.size} cached episodes - continuing with offline load")
                }
            }
            
            // Load episodes from DOWNLOAD_EPISODE_CACHE using parentId with O(1) index lookup
            val startTime = System.currentTimeMillis()
            
            val cachedEpisodes = try {
                // Try to use parent index for O(1) lookup with hard limit
                val episodeIds = getEpisodesByParentId(parentId)
                if (episodeIds != null) {
                    android.util.Log.d("CacheFlow", "loadOfflineEpisodes - Using parent index for O(1) lookup, found ${episodeIds.size} episode IDs")
                    
                    // Store all episode IDs for metadata extraction (UI selectors need this)
                    val allEpisodeIds = episodeIds
                    
                    // Load ALL episodes - no limits (temporary to match non-cache behavior)
                    android.util.Log.d("CacheFlow", "=== LOADING ALL EPISODES (NO LIMITS) ===")
                    android.util.Log.d("CacheFlow", "Total episodes available: ${allEpisodeIds.size}")
                    
                    val initialBatchIds = allEpisodeIds // Load all episodes
                    val initialBatchEpisodes = initialBatchIds.mapNotNull { episodeId ->
                        getKey<DownloadObjects.DownloadEpisodeCached>(DOWNLOAD_EPISODE_CACHE, episodeId)
                    }
                    
                    android.util.Log.d("CacheFlow", "Loaded ${initialBatchEpisodes.size} episodes from cache")
                    
                    // Store all episode IDs in ViewModel for UI selector metadata extraction
                    // This allows us to know season counts, etc., without loading all episodes
                    allEpisodeIdsForMetadata = allEpisodeIds.toList()
                    
                    // Build selector metadata from already-loaded episodes (avoid re-reading from cache)
                    val metadataStartTime = System.currentTimeMillis()
                    selectorMetadata = initialBatchEpisodes.map { ep ->
                        EpisodeSelectorMetadata(
                            id = ep.id,
                            season = ep.season,
                            episode = ep.episode,
                            dubStatus = ep.dubStatus
                        )
                    }
                    android.util.Log.d("CacheFlow", "Built selector metadata from ${selectorMetadata?.size} episodes in ${System.currentTimeMillis() - metadataStartTime}ms")
                    
                    initialBatchEpisodes
                } else {
                    // Fallback to full scan if index is missing - load all episodes
                    android.util.Log.w("CacheFlow", "loadOfflineEpisodes - Parent index missing, falling back to full scan")
                    val allKeys = getKeys(DOWNLOAD_EPISODE_CACHE)
                    val episodes = allKeys
                        ?.mapNotNull { getKey<DownloadObjects.DownloadEpisodeCached>(it) }
                        ?.filter { it.parentId == parentId }
                    android.util.Log.d("CacheFlow", "Full scan loaded ${episodes?.size} episodes")
                    episodes // Load all episodes
                }
            } catch (e: Exception) {
                android.util.Log.e("CacheFlow", "Error using parent index, falling back to full scan: ${e.message}", e)
                val allKeys = getKeys(DOWNLOAD_EPISODE_CACHE)
                allKeys
                    ?.mapNotNull { getKey<DownloadObjects.DownloadEpisodeCached>(it) }
                    ?.filter { it.parentId == parentId } // Load all episodes
            }
                ?.sortedWith(compareBy<DownloadObjects.DownloadEpisodeCached> { it.season ?: 0 }
                    .thenBy { it.episode })
            
            android.util.Log.d("CacheFlow", "=== EPISODE LOAD COMPLETE: ${cachedEpisodes?.size} episodes loaded in ${System.currentTimeMillis() - startTime}ms ===")
            
            // Debug logging for episode distribution
            android.util.Log.d("CacheFlow", "=== EPISODE DISTRIBUTION DEBUG ===")
            val episodesBySeasonDebug = cachedEpisodes?.groupBy { it.season ?: 0 }
            episodesBySeasonDebug?.forEach { (season, eps) ->
                android.util.Log.d("CacheFlow", "Season $season: ${eps.size} episodes")
            }
            val episodesByDubDebug = cachedEpisodes?.groupBy { it.dubStatus }
            episodesByDubDebug?.forEach { (dub, eps) ->
                android.util.Log.d("CacheFlow", "Dub status $dub: ${eps.size} episodes")
            }
            android.util.Log.d("CacheFlow", "=== END EPISODE DISTRIBUTION DEBUG ===")

            if (cachedEpisodes.isNullOrEmpty()) {
                android.util.Log.d("CacheFlow", "No cached episodes found for parentId: $parentId, falling back to API")
                // Fall back to loading from API when no cached episodes are found
                // This prevents infinite loading skeleton when cache is cleared
                val repo = APIRepository(api)
                when (val data = repo.load(validUrl)) {
                    is Resource.Failure -> {
                        _page.postValue(data)
                    }
                    is Resource.Success<*> -> {
                        if (!isActive) return@ioSafe
                        val loadResponse = data.value as? LoadResponse ?: return@ioSafe
                        android.util.Log.d("CacheFlow", "API fallback returned - plot: ${loadResponse.plot?.take(30)}, backgroundPosterUrl: ${loadResponse.backgroundPosterUrl?.take(30)}, tags: ${loadResponse.tags?.size}")
                        postSuccessful(loadResponse, cachedHeader.id, updateEpisodes = true, updateFillers = false, apiRepository = repo)
                    }
                    else -> {
                        // Handle Loading state or other states
                        return@ioSafe
                    }
                }
                return@ioSafe
            }
            
            android.util.Log.d("CacheFlow", "Loaded ${cachedEpisodes.size} cached episodes from DOWNLOAD_EPISODE_CACHE")
            
            // Migration: If cached header doesn't have totalSeasons or seasonMetadata, fetch from API to get correct metadata
            // Don't build from cached episodes as they may have incorrect season info
            if (cachedHeader.totalSeasons == null || cachedHeader.seasonMetadata == null) {
                android.util.Log.w("SeasonMetadata", "[MIGRATION] Header missing season metadata - totalSeasons: ${cachedHeader.totalSeasons}, seasonMetadata: ${cachedHeader.seasonMetadata != null}")
                android.util.Log.w("SeasonMetadata", "[MIGRATION] Triggering API fetch to get correct season metadata instead of building from cached episodes")
                // Trigger API fetch to get correct season metadata - but continue to display cached episodes
                viewModelScope.launchSafe {
                    val repo = APIRepository(api)
                    when (val data = repo.load(validUrl)) {
                        is Resource.Success<*> -> {
                            if (!isActive) return@launchSafe
                            val loadResponse = data.value as? LoadResponse ?: return@launchSafe
                            android.util.Log.d("SeasonMetadata", "[MIGRATION] API fetch succeeded - reloading from cache with updated header")

                            // The provider response may be sparser than the cached
                            // metadata (no actors/banner/plot...). Merge the fields
                            // the API response is missing back in from the cache so
                            // the page doesn't visibly downgrade.
                            val cachedOffline = createOfflineLoadResponse(cachedHeader, validUrl, apiName, api)
                            // If metadata was swapped, force-merge ALL swapped fields from cache
                            // (the API response may have different poster/banner/logo that would overwrite user's swap)
                            val swappedFields = if (cachedHeader.hasSwappedMetadata) {
                                cachedHeader.swappedFields.mapNotNull { field ->
                                    try { MetadataField.valueOf(field) } catch (_: Exception) { null }
                                }.toSet()
                            } else emptySet()
                            val missingFields = buildSet {
                                if (swappedFields.contains(MetadataField.PLOT) || loadResponse.plot.isNullOrBlank()) add(MetadataField.PLOT)
                                if (swappedFields.contains(MetadataField.ACTORS) || loadResponse.actors.isNullOrEmpty()) add(MetadataField.ACTORS)
                                if (swappedFields.contains(MetadataField.SCORE) || loadResponse.score == null) add(MetadataField.SCORE)
                                if (swappedFields.contains(MetadataField.STATUS) || (loadResponse as? EpisodeResponse)?.showStatus == null) add(MetadataField.STATUS)
                                if (swappedFields.contains(MetadataField.POSTER) || loadResponse.posterUrl.isNullOrBlank()) add(MetadataField.POSTER)
                                if (swappedFields.contains(MetadataField.BANNER) || loadResponse.backgroundPosterUrl.isNullOrBlank()) add(MetadataField.BANNER)
                                if (swappedFields.contains(MetadataField.LOGO) || loadResponse.logoUrl.isNullOrBlank()) add(MetadataField.LOGO)
                                if (swappedFields.contains(MetadataField.YEAR) || loadResponse.year == null) add(MetadataField.YEAR)
                            }
                            if (missingFields.isNotEmpty()) {
                                mergeMetadataFromLoadResponse(loadResponse, cachedOffline, missingFields)
                            }

                            // The API fetch will cache the header with correct season metadata
                            postSuccessful(loadResponse, cachedHeader.id, updateEpisodes = false, updateFillers = false, apiRepository = repo)
                        }
                        is Resource.Failure -> {
                            android.util.Log.e("SeasonMetadata", "[MIGRATION] API fetch failed: ${data.errorString}")
                        }
                        else -> {}
                    }
                }
                // Don't return early - continue to display cached episodes
            }

            android.util.Log.d("LocalLibraryTest", "Loaded ${cachedEpisodes.size} cached episodes for offline mode")
            android.util.Log.d("LocalLibraryTest", "Converting ${cachedEpisodes.size} episodes to ResultEpisode format")
            android.util.Log.d("LocalLibraryTest", "Cached header - score: ${cachedHeader.score}, showStatus: ${cachedHeader.showStatus}, year: ${cachedHeader.year}, episodeCount: ${cachedHeader.episodeCount}, actors: ${cachedHeader.actors}")
            android.util.Log.d("LocalLibraryTest", "Cached header - url: ${cachedHeader.url}")
            cachedEpisodes.forEach {
                android.util.Log.d("LocalLibraryTest", "Cached episode - id: ${it.id}, name: ${it.name}, episode: ${it.episode}, date: ${it.date}, score: ${it.score}, data: ${it.data}")
            }

            // Convert cached episodes to ResultEpisode format
            android.util.Log.d("CacheFlow", "loadOfflineEpisodes - Starting conversion of ${cachedEpisodes.size} episodes to ResultEpisode")
            val resultEpisodes = cachedEpisodes.mapIndexed { index, cached ->
                val posDur = getViewPos(cached.id)
                // Use cached episode data if available
                // If not available, use empty string - the app will load from API when needed
                val episodeData = cached.data ?: ""
                val parsedDubStatus = try {
                    cached.dubStatus?.let { DubStatus.valueOf(it) }
                } catch (_: Exception) { null }
                ResultEpisode(
                    headerName = cachedHeader.name ?: "",
                    name = cached.name ?: "Episode ${cached.episode}",
                    poster = cached.poster,
                    episode = cached.episode,
                    seasonIndex = cached.season?.let { it - 1 },
                    season = cached.season,
                    data = episodeData,
                    apiName = apiName,
                    id = cached.id,
                    index = index,
                    position = posDur?.position ?: 0,
                    duration = posDur?.duration ?: 0,
                    score = cached.score,
                    description = cached.description,
                    isFiller = cached.isFiller,
                    tvType = cachedHeader.type ?: TvType.Anime,
                    parentId = parentId,
                    videoWatchState = getVideoWatchState(cached.id) ?: VideoWatchState.None,
                    totalEpisodeIndex = cached.totalEpisodeIndex ?: cached.episode,
                    airDate = cached.date,
                    runTime = cached.runTime,
                    showPoster = cachedHeader.poster,
                    showBanner = cachedHeader.backgroundPosterUrl,
                    showLogo = cachedHeader.logoUrl,
                    dubStatus = parsedDubStatus,
                )
            }
            android.util.Log.d("CacheFlow", "loadOfflineEpisodes - Converted ${resultEpisodes.size} episodes to ResultEpisode format")
            
            // Group episodes by season AND their original dub status
            // Use episode's own season and dubStatus fields directly (matching non-cache behavior)
            android.util.Log.d("DubStatusFix", "Grouping ${resultEpisodes.size} episodes by season and dub status using episode fields")
            
            val episodesBySeasonAndDub = resultEpisodes.groupBy { 
                val dubStatus = it.dubStatus ?: com.lagradost.cloudstream3.DubStatus.Subbed
                val season = it.season ?: 0
                season to dubStatus
            }
            android.util.Log.d("DubStatusFix", "=== GROUPING COMPLETE ===")
            android.util.Log.d("DubStatusFix", "Final groups: ${episodesBySeasonAndDub.keys}")
            val newEpisodes = mutableMapOf<EpisodeIndexer, List<ResultEpisode>>()
            episodesBySeasonAndDub.forEach { (seasonDubPair, episodes) ->
                val (season, dubStatus) = seasonDubPair
                newEpisodes[EpisodeIndexer(dubStatus = dubStatus, season = season)] = 
                    episodes.sortedBy { it.episode }
            }
            currentEpisodes = newEpisodes
            android.util.Log.d("CacheFlow", "loadOfflineEpisodes - Set currentEpisodes with ${newEpisodes.size} season groups")
            
            // Initialize missing state variables that postEpisodeRange depends on
            android.util.Log.d("SeasonMetadata", "[SELECTOR INIT] Initializing selector - parentId: $parentId")
            // Collect unique dub statuses from ALL episodes using selectorMetadata
            val dubSelection = mutableSetOf<String>()
            
            // Use selectorMetadata (all episodes) instead of cachedEpisodes (only 20 episodes)
            selectorMetadata?.forEach { ep ->
                dubSelection += ep.dubStatus ?: com.lagradost.cloudstream3.DubStatus.Subbed.name
            }
            
            // Use total season count from header for season selector (not just cached seasons)
            // This shows all available seasons even if not all are downloaded
            val seasonsSelection = if (cachedHeader.totalSeasons != null && cachedHeader.totalSeasons > 0) {
                // Use total season count from header metadata (1 to totalSeasons)
                android.util.Log.d("SeasonMetadata", "[SELECTOR INIT] Data source: Header metadata - totalSeasons: ${cachedHeader.totalSeasons}")
                (1..cachedHeader.totalSeasons).toList()
            } else {
                // Fallback to cached seasons if header has no season info
                // Prefer season 1 if available, otherwise use all cached seasons
                android.util.Log.d("SeasonMetadata", "[SELECTOR INIT] Data source: Fallback (cached episodes) - header missing totalSeasons")
                val cachedSeasons = selectorMetadata?.mapNotNull { it.season }?.distinct()?.sorted() ?: emptyList()
                if (cachedSeasons.contains(1)) {
                    // Prefer season 1 if available
                    listOf(1)
                } else {
                    cachedSeasons
                }
            }
            
            // Convert dub status strings to DubStatus enum
            val dubStatusList = dubSelection.mapNotNull { dubStr ->
                try { com.lagradost.cloudstream3.DubStatus.valueOf(dubStr) } catch (e: Exception) { null }
            }
            currentDubStatus = dubStatusList
            currentSeasons = seasonsSelection.toList()
            currentId = parentId

            // Build an offline load response so subscribing works for cached entries
            try {
                val episodesByDub = newEpisodes.entries
                    .groupBy({ it.key.dubStatus }, { it.value })
                    .mapValues { (_, lists) ->
                        lists.flatten().map { ep ->
                            @Suppress("DEPRECATION_ERROR")
                            val builder = Episode(data = ep.data)
                            builder.name = ep.name
                            builder.season = ep.season
                            builder.episode = ep.episode
                            builder.posterUrl = ep.poster
                            builder.score = ep.score
                            builder.description = ep.description
                            builder.date = ep.airDate
                            builder
                        }
                    }
                val offlineResponse = api.newAnimeLoadResponse(
                    name = cachedHeader.name ?: "Unknown",
                    url = validUrl,
                    type = cachedHeader.type ?: TvType.Anime,
                    comingSoonIfNone = false
                ) {
                    posterUrl = cachedHeader.poster
                    backgroundPosterUrl = cachedHeader.backgroundPosterUrl
                    logoUrl = cachedHeader.logoUrl
                    actors = parseActorsFromCache(cachedHeader.actors)
                    year = cachedHeader.year
                    plot = cachedHeader.plot
                    score = cachedHeader.score?.let { Score.from(it, 10) }
                    tags = cachedHeader.tags
                    syncData = cachedHeader.syncData?.toMutableMap() ?: mutableMapOf()
                    this.episodes = episodesByDub.toMutableMap()
                }
                currentResponse = offlineResponse
                postSubscription(offlineResponse)
            } catch (t: Throwable) {
                android.util.Log.e("CacheFlow", "loadOfflineEpisodes - failed to set up subscription data", t)
            }
            
            android.util.Log.d("SeasonMetadata", "[SELECTOR INIT] Selector initialized - seasons: ${seasonsSelection.size}, dubs: ${dubStatusList.size}")
            // Log detailed selector metadata
            android.util.Log.d("SelectorDebug", "=== SELECTOR METADATA CACHE ===")
            android.util.Log.d("SelectorDebug", "Total seasons from header: ${cachedHeader.totalSeasons}")
            android.util.Log.d("SelectorDebug", "Season data source: ${if (cachedHeader.totalSeasons != null) "Header metadata" else "Fallback (cached episodes)"}")
            android.util.Log.d("SelectorDebug", "Total seasons in selector: ${seasonsSelection.size}")
            android.util.Log.d("SelectorDebug", "Seasons: ${seasonsSelection.toList()}")
            android.util.Log.d("SelectorDebug", "Total dub statuses cached: ${dubStatusList.size}")
            android.util.Log.d("SelectorDebug", "Dub statuses: $dubStatusList")
            
            // Log episodes per season using selectorMetadata (all episodes)
            val episodesBySeason = selectorMetadata?.groupBy { it.season ?: 0 } ?: emptyMap()
            android.util.Log.d("SelectorDebug", "Episodes per season:")
            episodesBySeason.forEach { (season, episodes) ->
                android.util.Log.d("SelectorDebug", "  Season $season: ${episodes.size} episodes (episodes: ${episodes.map { it.episode }})")
            }
            android.util.Log.d("SelectorDebug", "=== END SELECTOR METADATA ===")
            
            // Post dub/season selections
            _dubSubSelections.postValue(dubStatusList.map { txt(it) to it })
            _seasonSelections.postValue(seasonsSelection.map { seasonNumber ->
                val seasonName = cachedHeader.seasonMetadata?.get(seasonNumber)?.name ?: ""
                txt(R.string.season_format, txt(R.string.season), seasonNumber, seasonName) to seasonNumber
            })
            
            // Load recommendations from cache
            val cachedRecommendations = cachedHeader.recommendations?.map { cached ->
                object : SearchResponse {
                    override val name: String = cached.name
                    override val url: String = cached.url
                    override val apiName: String = cached.apiName
                    override var posterUrl: String? = cached.posterUrl
                    override var posterHeaders: Map<String, String>? = null
                    override var id: Int? = null
                    override var type: TvType? = cached.type
                    override var score: Score? = null
                    override var quality: SearchQuality? = null
                    override var tags: List<String>? = null
                }
            } ?: emptyList()
            // Only post when the cache actually holds recommendations —
            // an empty post here wiped entries already loaded from the API
            // on the metadata-only reload path (same guard as postPage).
            if (cachedHeader.recommendations != null) {
                _recommendations.postValue(cachedRecommendations)
            }
            android.util.Log.d("CacheFlow", "loadOfflineEpisodes - Loaded ${cachedRecommendations.size} recommendations from cache")
            
            android.util.Log.d("CacheFlow", "loadOfflineEpisodes - Initialized state - currentDubStatus: $currentDubStatus, currentSeasons: $currentSeasons, currentId: $currentId")
            android.util.Log.d("CacheFlow", "loadOfflineEpisodes - newEpisodes keys: ${newEpisodes.keys}, size: ${newEpisodes.size}")
            
            // Calculate ranges from selectorMetadata (all episodes) instead of limited cached episodes
            val rangesFromMetadata = selectorMetadata?.let { metadata ->
                val groupedByKey = metadata.groupBy { ep ->
                    val dubStatusEnum = try {
                        com.lagradost.cloudstream3.DubStatus.valueOf(ep.dubStatus ?: "None")
                    } catch (e: Exception) {
                        com.lagradost.cloudstream3.DubStatus.None
                    }
                    EpisodeIndexer(dubStatusEnum, ep.season ?: 0)
                }
                groupedByKey.mapValues { (index, episodes) ->
                    val sortedEps = episodes.sortedBy { it.episode }
                    if (sortedEps.size <= EPISODE_RANGE_SIZE + 10) {
                        listOf(EpisodeRange(
                            0,
                            sortedEps.size,
                            sortedEps.minOf { it.episode },
                            sortedEps.maxOf { it.episode }
                        ))
                    } else {
                        val ranges = mutableListOf<EpisodeRange>()
                        var currentMin = sortedEps.first().episode
                        var currentMax = currentMin
                        var count = 0
                        sortedEps.forEach { ep ->
                            if (count >= EPISODE_RANGE_SIZE) {
                                ranges.add(EpisodeRange(ranges.size, count, currentMin, currentMax))
                                currentMin = ep.episode
                                currentMax = ep.episode
                                count = 0
                            } else {
                                if (ep.episode < currentMin) currentMin = ep.episode
                                if (ep.episode > currentMax) currentMax = ep.episode
                                count++
                            }
                        }
                        if (count > 0) {
                            ranges.add(EpisodeRange(ranges.size, count, currentMin, currentMax))
                        }
                        ranges
                    }
                }
            } ?: emptyMap()
            
            currentRanges = rangesFromMetadata
            
            // Post range selections from metadata so the dropdown shows all ranges
            val rangeSelectionsList = rangesFromMetadata.values.flatten().map { r ->
                txt(R.string.episodes_range, r.startEpisode, r.endEpisode) to r
            }
            _rangeSelections.postValue(rangeSelectionsList)
            
            android.util.Log.d("CacheFlow", "loadOfflineEpisodes - ranges from selectorMetadata: ${rangesFromMetadata.keys}, total ranges: ${rangesFromMetadata.values.sumOf { it.size }}")
            android.util.Log.d("CacheFlow", "loadOfflineEpisodes - currentRanges keys: ${currentRanges.keys}")
            
            // Also update currentEpisodes with newEpisodes for display (limited but still needed)
            currentEpisodes = newEpisodes
            
            // Set up episode sorting for local library
            val sortOptions = mutableListOf<Pair<UiText, EpisodeSortType>>().apply {
                // Episode number sorting is always available
                add(txt(R.string.sort_episodes_number_asc) to EpisodeSortType.NUMBER_ASC)
                add(txt(R.string.sort_episodes_number_desc) to EpisodeSortType.NUMBER_DESC)

                // Only add rating options if any episodes have ratings
                if (shouldEnableSort(EpisodeSortType.RATING_HIGH_LOW, resultEpisodes)) {
                    add(txt(R.string.sort_episodes_rating_high_low) to EpisodeSortType.RATING_HIGH_LOW)
                    add(txt(R.string.sort_episodes_rating_low_high) to EpisodeSortType.RATING_LOW_HIGH)
                }

                // Only add air date options if any episodes have air dates
                if (shouldEnableSort(EpisodeSortType.DATE_NEWEST, resultEpisodes)) {
                    add(txt(R.string.sort_episodes_date_newest) to EpisodeSortType.DATE_NEWEST)
                    add(txt(R.string.sort_episodes_date_oldest) to EpisodeSortType.DATE_OLDEST)
                }
            }

            _sortSelections.postValue(sortOptions)
            
            // Set default sorting to NUMBER_ASC for local library
            val defaultSorting = EpisodeSortType.NUMBER_ASC
            _selectedSorting.postValue(txt(R.string.sort_button_episode, ""))
            _selectedSortingIndex.postValue(0)
            
            // Restore saved season/dub/episode from DataStore, fall back to
            // season 1, then first available. The dub matters — two versions of
            // the same season (Sub/Dub) are distinct indexers.
            val savedSeason = getResultSeason(parentId)
            val savedDub = getDub(parentId)
            val savedEpisode = getResultEpisode(parentId)
            val preferredSeason = savedSeason ?: 1
            val savedIndexer = rangesFromMetadata.keys.find {
                it.season == preferredSeason && (savedDub == null || it.dubStatus == savedDub)
            } ?: rangesFromMetadata.keys.find { it.season == preferredSeason }
                ?: rangesFromMetadata.keys.find { it.season == 1 }
            val firstRange = if (savedIndexer != null) {
                val seasonRanges = rangesFromMetadata[savedIndexer].orEmpty()
                savedEpisode?.let { ep ->
                    seasonRanges.find { it.startEpisode == ep }
                } ?: seasonRanges.firstOrNull()
            } else {
                rangesFromMetadata.values.flatten().firstOrNull()
            }
            if (firstRange != null) {
                val indexer = savedIndexer
                    ?: rangesFromMetadata.entries.find { it.value.contains(firstRange) }?.key
                if (indexer != null) {
                    android.util.Log.d("CacheFlow", "loadOfflineEpisodes - Calling postEpisodeRange with indexer: $indexer, range: $firstRange")
                    postEpisodeRange(indexer, firstRange, defaultSorting)
                    android.util.Log.d("CacheFlow", "loadOfflineEpisodes - Called postEpisodeRange successfully")
                }
            }
            android.util.Log.d("CacheFlow", "loadOfflineEpisodes - currentResponse episodes count: ${(currentResponse as? AnimeLoadResponse)?.episodes?.values?.flatten()?.size ?: (currentResponse as? TvSeriesLoadResponse)?.episodes?.size}")
            postResume()
        }
    }

    private fun handleAutoStart(activity: Activity?, autostart: AutoResume?) =
        viewModelScope.launchSafe {
            if (autostart == null || activity == null) return@launchSafe

            when (autostart.startAction) {
                START_ACTION_RESUME_LATEST -> {
                    currentEpisodes[currentIndex]?.let { currentRange ->
                        for (ep in currentRange) {
                            if (ep.getWatchProgress() > 0.9) continue
                            handleAction(
                                EpisodeClickEvent(
                                    getPlayerAction(activity),
                                    ep
                                )
                            )
                            break
                        }
                    }
                }

                START_ACTION_LOAD_EP -> {
                    val all = currentEpisodes.values.flatten()
                    val episode =
                        autostart.id?.let { id -> all.firstOrNull { it.id == id } }
                            ?: autostart.episode?.let { ep ->
                                currentEpisodes[currentIndex]?.firstOrNull { it.episode == ep && it.season == autostart.season }
                                    ?: all.firstOrNull { it.episode == ep && it.season == autostart.season }
                            }
                            ?: return@launchSafe
                    handleAction(
                        EpisodeClickEvent(
                            getPlayerAction(activity),
                            episode
                        )
                    )
                }
            }
        }

    data class LoadResponseFromSearch(
        override var name: String,
        override var url: String,
        override var apiName: String,
        override var type: TvType,
        override var posterUrl: String?,
        override var year: Int? = null,
        override var plot: String? = null,
        override var score: Score? = null,
        override var tags: List<String>? = null,
        override var duration: Int? = null,
        override var trailers: MutableList<TrailerData> = mutableListOf(),
        override var recommendations: List<SearchResponse>? = null,
        override var actors: List<ActorData>? = null,
        override var comingSoon: Boolean = false,
        override var syncData: MutableMap<String, String> = mutableMapOf(),
        override var posterHeaders: Map<String, String>? = null,
        override var backgroundPosterUrl: String? = null,
        override var logoUrl: String? = null,
        override var contentRating: String? = null,
        override var uniqueUrl: String = url,
        val id: Int?,
        var showStatus: ShowStatus? = null, // Added for offline status display
    ) : LoadResponse

    fun loadSmall(searchResponse: SearchResponse) = ioSafe {
        val url = searchResponse.url
        _page.postValue(Resource.Loading(url))
        _episodes.postValue(Resource.Loading())
        val api =
            APIHolder.getApiFromNameNull(searchResponse.apiName) ?: APIHolder.getApiFromUrlNull(
                searchResponse.url
            ) ?: APIRepository.noneApi
        val repo = APIRepository(api)
        val response = LoadResponseFromSearch(
            name = searchResponse.name,
            url = searchResponse.url,
            apiName = api.name,
            type = searchResponse.type ?: TvType.Others,
            posterUrl = searchResponse.posterUrl,
            id = searchResponse.id
        ).apply {
            if (searchResponse is SyncAPI.LibraryItem) {
                this.plot = searchResponse.plot
                this.score = searchResponse.personalRating ?: searchResponse.score
                this.tags = searchResponse.tags
            }
            if (searchResponse is DataStoreHelper.BookmarkedData) {
                this.plot = searchResponse.plot
                this.score = searchResponse.score
                this.tags = searchResponse.tags
            }
        }
        val mainId = response.getId()

        postSuccessful(
            loadResponse = response,
            mainId = mainId,
            apiRepository = repo,
            updateEpisodes = false,
            updateFillers = false
        )
    }

    fun load(
        activity: Activity?,
        url: String,
        apiName: String,
        showFillers: Boolean,
        dubStatus: DubStatus,
        autostart: AutoResume?,
        loadTrailers: Boolean = true,
        forceRefresh: Boolean = false,
    ) =
        ioSafe {
            _page.postValue(Resource.Loading(url))
            _episodes.postValue(Resource.Loading())
            // Drop the previous page's recommendations immediately — they
            // otherwise render on the new page until the fresh/cached list
            // arrives, then visibly vanish.
            _recommendations.postValue(emptyList())

            preferDubStatus = dubStatus
            currentShowFillers = showFillers

            // set api
            val api = APIHolder.getApiFromNameNull(apiName) ?: APIHolder.getApiFromUrlNull(url)
            if (api == null) {
                _page.postValue(
                    Resource.Failure(
                        false,
                        "This provider does not exist"
                    )
                )
                return@ioSafe
            }


            // validate url
            val validUrlResource = safeApiCall {
                SyncRedirector.redirect(
                    url,
                    api
                )
            }

            if (validUrlResource !is Resource.Success) {
                if (validUrlResource is Resource.Failure) {
                    _page.postValue(validUrlResource)
                }

                return@ioSafe
            }

            val validUrl = validUrlResource.value
            val repo = APIRepository(api)
            currentRepo = repo

            // CACHE-FIRST APPROACH: Check cache first, then API if cache not found
            // Move entire cache resolution to background thread to eliminate main thread blocking
            val cachedHeader = withContext(Dispatchers.IO) {
                // Direct lookup by URL first, then by ID — no need to load all headers
                getKey<DownloadObjects.DownloadHeaderCached>(DOWNLOAD_HEADER_CACHE, url)
                    ?: run {
                        // Fallback: extract numeric ID from URL if present
                        val numericId = url.toIntOrNull()
                        if (numericId != null) {
                            getKey<DownloadObjects.DownloadHeaderCached>(DOWNLOAD_HEADER_CACHE, numericId.toString())
                        } else null
                    }
            }
            
            android.util.Log.d("LocalLibraryTest", "Matched cached header: ${cachedHeader?.name} (url: ${cachedHeader?.url}, id: ${cachedHeader?.id})")

            if (cachedHeader != null && !forceRefresh) {
                android.util.Log.d("CacheFlow", "MAIN LOAD - Using DOWNLOAD_HEADER_CACHE for: ${cachedHeader.name} (url: $url)")
                android.util.Log.d("CacheFlow", "Cached header fields - plot: ${cachedHeader.plot?.take(30)}, backgroundPosterUrl: ${cachedHeader.backgroundPosterUrl?.take(30)}, tags: ${cachedHeader.tags?.size}, actors: ${cachedHeader.actors?.size}")
                
                // Show loading state initially to simulate data fetch
                _page.postValue(Resource.Loading())
                android.util.Log.d("[CACHE_ANIMATION]", "Showing loading state for cached data")
                
                var offlineResponse = createOfflineLoadResponse(cachedHeader, url, apiName, api)
                
                android.util.Log.d("CacheFlow", "Created offline response - plot: ${offlineResponse.plot?.take(30)}, backgroundPosterUrl: ${offlineResponse.backgroundPosterUrl?.take(30)}, tags: ${offlineResponse.tags?.size}")
                
                // Hold cached data for 300ms to simulate loading, then release
                android.util.Log.d("[CACHE_ANIMATION]", "Holding cached data for 300ms before release")
                delay(300)
                android.util.Log.d("[CACHE_ANIMATION]", "Releasing cached data")
                
                postSuccessful(
                    offlineResponse,
                    cachedHeader.id,
                    updateEpisodes = false,
                    updateFillers = false,
                    apiRepository = repo
                )
                // Set currentId before loading episodes
                currentId = cachedHeader.id
                // Load episodes from cache
                loadOfflineEpisodes(cachedHeader.id, cachedHeader, apiName, validUrl, api)
            } else {
                android.util.Log.d("CacheFlow", "MAIN LOAD - No cached header found, calling API")
                when (val data = repo.load(validUrl)) {
                    is Resource.Failure -> {
                        // Offline-safe reload: a force-refresh that fails (e.g. no
                        // internet) must NOT destroy the cached entry. Fall back to
                        // the cached header + episodes so metadata and the episode
                        // list survive until the network returns.
                        if (cachedHeader != null) {
                            android.util.Log.w(
                                "CacheFlow",
                                "MAIN LOAD - API fetch failed, falling back to cached entry: ${cachedHeader.name}"
                            )
                            _page.postValue(Resource.Loading())
                            postSuccessful(
                                createOfflineLoadResponse(cachedHeader, validUrl, apiName, api),
                                cachedHeader.id,
                                updateEpisodes = false,
                                updateFillers = false,
                                apiRepository = repo
                            )
                            currentId = cachedHeader.id
                            loadOfflineEpisodes(cachedHeader.id, cachedHeader, apiName, validUrl, api)
                        } else {
                            _page.postValue(data)
                        }
                    }

                is Resource.Success -> {
                    if (!isActive) return@ioSafe
                    android.util.Log.d("[TRACKER_DEBUG]", "LOAD PATH - repo.load success, calling applyMeta, currentSync=$currentSync, currentMeta=${currentMeta?.title}")
                    val loadResponse = ioWork {
                        applyMeta(data.value, currentMeta, currentSync).first
                    }
                    if (!isActive) return@ioSafe
                    android.util.Log.d("CacheFlow", "API returned - plot: ${loadResponse.plot?.take(30)}, backgroundPosterUrl: ${loadResponse.backgroundPosterUrl?.take(30)}, tags: ${loadResponse.tags?.size}")
                    val mainId = loadResponse.getId()

                    preferDubStatus = getDub(mainId) ?: preferDubStatus
                    preferStartEpisode = getResultEpisode(mainId)
                    preferStartSeason = getResultSeason(mainId) ?: 1

                    // Automatic metadata fetching from TMDB
                    val autoMetadataEnabled = context?.let { ctx ->
                        androidx.preference.PreferenceManager.getDefaultSharedPreferences(ctx)
                            .getBoolean(ctx.getString(R.string.auto_metadata_fetch_key), true)
                    } ?: true

                    val response = if (autoMetadataEnabled) {
                        // Check if metadata is missing
                        val missingFields = buildSet {
                            if (loadResponse.plot.isNullOrBlank()) add(MetadataField.PLOT)
                            if (loadResponse.actors.isNullOrEmpty()) add(MetadataField.ACTORS)
                            if (loadResponse.score == null) add(MetadataField.SCORE)
                            if ((loadResponse as? EpisodeResponse)?.showStatus == null) add(MetadataField.STATUS)
                        }
                        val needsMetadata = missingFields.isNotEmpty()

                        if (needsMetadata) {
                            // Only fetch metadata if name is not empty
                            if (loadResponse.name.isNotBlank()) {
                                Log.i(TAG, "Fetching metadata from available APIs for: ${loadResponse.name}")
                                val availableApis = synchronized(apis) { apis.toList() }
                                Log.i(TAG, "Available APIs: ${availableApis.map { it.name }}")
                                
                                val metadata = try {
                                    ioWork {
                                        var result: LoadResponse? = null
                                        for (api in availableApis) {
                                            Log.i(TAG, "Trying to fetch metadata from ${api.name}")
                                            val fetched = fetchMetadataFromProvider(api.name, loadResponse.name, null, loadResponse.type)
                                            if (fetched != null) {
                                                Log.i(TAG, "Successfully fetched metadata from ${api.name} - actors: ${fetched.actors?.size}, plot: ${fetched.plot?.take(30)}")
                                                result = fetched
                                                break
                                            } else {
                                                Log.w(TAG, "Failed to fetch metadata from ${api.name}")
                                            }
                                        }
                                        result
                                    }
                                } catch (e: Exception) {
                                    Log.e(TAG, "Exception fetching metadata from available APIs: ${e.message}", e)
                                    null
                                }
                                if (metadata != null) {
                                    Log.i(TAG, "Successfully fetched metadata - actors: ${metadata.actors?.size}, plot: ${metadata.plot?.take(30)}, score: ${metadata.score}")
                                    // Only merge the fields that were actually missing,
                                    // so valid provider data is never overwritten
                                    val mergedResponse = mergeMetadataFromLoadResponse(
                                        loadResponse, metadata, missingFields
                                    )
                                    Log.i(TAG, "After merge - actors: ${mergedResponse.actors?.size}, plot: ${mergedResponse.plot?.take(30)}, score: ${mergedResponse.score}")
                                    mergedResponse
                                } else {
                                    Log.w(TAG, "Failed to fetch metadata from all available APIs - returned null")
                                    loadResponse
                                }
                            } else {
                                Log.w(TAG, "Skipping metadata fetch - loadResponse.name is blank")
                                loadResponse
                            }
                        } else {
                            Log.i(TAG, "No metadata needed - actors: ${loadResponse.actors?.size}, plot: ${loadResponse.plot?.take(30)}")
                            loadResponse
                        }
                    } else {
                        loadResponse
                    }
                    val cachedScore = loadResponse.score?.toInt()
                    android.util.Log.d("AnimePaheDebug", "API Response after applyMeta - name: ${loadResponse.name}, actors: ${loadResponse.actors}, actors.size: ${loadResponse.actors?.size}, score: ${loadResponse.score}, plot: ${loadResponse.plot?.take(50)}")

                    // Check for swapped metadata in cache and merge it into provider response
                    // This ensures swapped metadata (plot, status, cast) persists across reloads
                    // Use the same cache key logic as when storing swapped metadata
                    val cacheKeyForSwap = currentResponse?.url ?: validUrl
                    val swappedCache = getKey<DownloadObjects.DownloadHeaderCached>(DOWNLOAD_HEADER_CACHE, cacheKeyForSwap)
                        // Fallback: try by ID directly
                        ?: getKey<DownloadObjects.DownloadHeaderCached>(DOWNLOAD_HEADER_CACHE, mainId.toString())
                    // Use originalUrl from cache if available for consistent cache key
                    val actualCacheKey = swappedCache?.originalUrl ?: swappedCache?.url ?: cacheKeyForSwap
                    val finalResponse = if (swappedCache?.hasSwappedMetadata == true && swappedCache.swappedFields.isNotEmpty()) {
                        android.util.Log.d("MetadataSwap", "Found swapped metadata in cache for url: $cacheKeyForSwap, actualCacheKey: $actualCacheKey, swappedFields: ${swappedCache.swappedFields}")
                        // Create LoadResponse from swapped cache to merge with provider response
                        val swappedResponse = createOfflineLoadResponse(swappedCache, actualCacheKey, apiName, api)
                        // Convert swapped field names back to MetadataField enum
                        val swappedMetadataFields = swappedCache.swappedFields.mapNotNull { fieldName ->
                            try { MetadataField.valueOf(fieldName) } catch (e: IllegalArgumentException) { null }
                        }.toSet()
                        // Merge only the swapped metadata fields into provider response
                        mergeMetadataFromLoadResponse(response, swappedResponse, swappedMetadataFields)
                    } else {
                        response
                    }

                    // Check if complete cached entry already exists
                    val existingCachedHeader = getKey<DownloadObjects.DownloadHeaderCached>(
                        DOWNLOAD_HEADER_CACHE,
                        mainId.toString()
                    )

                    // Cache if no existing cache, or if cache is older than 1 hour, or if cache is missing critical data
                    // Also force cache if we just fetched metadata (AniList or TMDB)
                    val hasNewActors = loadResponse.actors != null && !loadResponse.actors.isNullOrEmpty() &&
                        (existingCachedHeader?.actors == null || existingCachedHeader.actors.isNullOrEmpty())
                    val hasNewPlot = loadResponse.plot != null && !loadResponse.plot.isNullOrBlank() &&
                        (existingCachedHeader?.plot == null || existingCachedHeader.plot.isNullOrBlank())
                    val hasNewScore = loadResponse.score != null && existingCachedHeader?.score == null
                    val hasNewStatus = (loadResponse is AnimeLoadResponse && loadResponse.showStatus != null && existingCachedHeader?.showStatus == null) ||
                        (loadResponse is TvSeriesLoadResponse && loadResponse.showStatus != null && existingCachedHeader?.showStatus == null)
                    
                    val shouldCache = existingCachedHeader == null ||
                        (existingCachedHeader.cacheTime < System.currentTimeMillis() - 3600000) ||
                        hasNewActors ||
                        hasNewPlot ||
                        hasNewScore ||
                        hasNewStatus
                    
                    android.util.Log.d("LocalLibraryTest", "Cache check - existing: ${existingCachedHeader != null}, hasNewActors: $hasNewActors, hasNewPlot: $hasNewPlot, hasNewScore: $hasNewScore, hasNewStatus: $hasNewStatus, shouldCache: $shouldCache")
                    android.util.Log.d("LocalLibraryTest", "LoadResponse actors: ${loadResponse.actors?.size}, plot: ${loadResponse.plot?.take(30)}, score: ${loadResponse.score}")
                    
                    if (shouldCache) {
                        // Preserve swapped fields from existing cache if they exist, otherwise prefer provider values but fallback to cache
                        val preservedPoster = if (existingCachedHeader?.hasSwappedMetadata == true && "POSTER" in existingCachedHeader.swappedFields) {
                            existingCachedHeader.poster
                        } else {
                            loadResponse.posterUrl ?: existingCachedHeader?.poster
                        }
                        val preservedBanner = if (existingCachedHeader?.hasSwappedMetadata == true && "BANNER" in existingCachedHeader.swappedFields) {
                            existingCachedHeader.backgroundPosterUrl
                        } else {
                            // Always prefer existing cached value if it exists — it may have
                            // come from a tracker fetch or a previous better provider response.
                            // Only use the new API value when the cache is empty.
                            existingCachedHeader?.backgroundPosterUrl ?: loadResponse.backgroundPosterUrl
                        }
                        val preservedLogo = if (existingCachedHeader?.hasSwappedMetadata == true && "LOGO" in existingCachedHeader.swappedFields) {
                            existingCachedHeader.logoUrl
                        } else {
                            existingCachedHeader?.logoUrl ?: loadResponse.logoUrl
                        }
                        val preservedPlot = if (existingCachedHeader?.hasSwappedMetadata == true && "PLOT" in existingCachedHeader.swappedFields) {
                            existingCachedHeader.plot
                        } else {
                            loadResponse.plot ?: existingCachedHeader?.plot
                        }
                        val preservedActors = if (existingCachedHeader?.hasSwappedMetadata == true && "ACTORS" in existingCachedHeader.swappedFields) {
                            existingCachedHeader.actors
                        } else {
                            loadResponse.actors?.map { actorData ->
                                "${actorData.actor.name ?: ""}|${actorData.actor.image ?: ""}|${actorData.role?.name ?: ""}|${actorData.roleString ?: ""}|${actorData.voiceActor?.name ?: ""}|${actorData.voiceActor?.image ?: ""}"
                            } ?: existingCachedHeader?.actors
                        }
                        val preservedScore = if (existingCachedHeader?.hasSwappedMetadata == true && "SCORE" in existingCachedHeader.swappedFields) {
                            existingCachedHeader.score
                        } else {
                            cachedScore ?: existingCachedHeader?.score
                        }
                        val preservedYear = if (existingCachedHeader?.hasSwappedMetadata == true && "YEAR" in existingCachedHeader.swappedFields) {
                            existingCachedHeader.year
                        } else {
                            loadResponse.year ?: existingCachedHeader?.year
                        }
                        val preservedStatus = if (existingCachedHeader?.hasSwappedMetadata == true && "STATUS" in existingCachedHeader.swappedFields) {
                            existingCachedHeader.showStatus
                        } else {
                            val providerStatus = if (loadResponse is AnimeLoadResponse) loadResponse.showStatus?.name else if (loadResponse is TvSeriesLoadResponse) loadResponse.showStatus?.name else if (loadResponse is LoadResponseFromSearch) loadResponse.showStatus?.name else null
                            providerStatus ?: existingCachedHeader?.showStatus
                        }
                        val preservedTags = loadResponse.tags ?: existingCachedHeader?.tags
                        
                        // Extract season metadata from API response
                        val extractionStartTime = System.currentTimeMillis()
                        val seasonMetadata = mutableMapOf<Int, DownloadObjects.SeasonMetadata>()
                        var totalSeasons = 0
                        
                        android.util.Log.d("SeasonMetadata", "[API LOAD PATH] Starting season metadata extraction - response type: ${loadResponse.javaClass.simpleName}")
                        
                        when (loadResponse) {
                            is TvSeriesLoadResponse -> {
                                val seasonNamesList = loadResponse.seasonNames
                                android.util.Log.d("SeasonMetadata", "[API LOAD PATH] TvSeriesLoadResponse - seasonNames: ${seasonNamesList?.size ?: 0}, episodes: ${loadResponse.episodes.size}")
                                if (seasonNamesList != null && seasonNamesList.isNotEmpty()) {
                                    totalSeasons = seasonNamesList.size
                                    seasonNamesList.forEach { seasonData ->
                                        val episodes = loadResponse.episodes
                                            .filter { it.season == seasonData.season }
                                            .mapNotNull { it.episode }
                                        seasonMetadata[seasonData.season] = DownloadObjects.SeasonMetadata(
                                            episodeCount = episodes.size,
                                            episodes = episodes,
                                            name = seasonData.name,
                                            displaySeason = seasonData.displaySeason ?: seasonData.season
                                        )
                                    }
                                } else {
                                    // Fallback: Extract totalSeasons from episodes when seasonNames is null/empty
                                    android.util.Log.d("SeasonMetadata", "[API LOAD PATH] seasonNames is null/empty, extracting from episodes")
                                    val maxSeason = loadResponse.episodes.mapNotNull { it.season }.maxOrNull() ?: 0
                                    totalSeasons = maxSeason
                                    android.util.Log.d("SeasonMetadata", "[API LOAD PATH] Extracted totalSeasons from episodes: $totalSeasons")
                                    // Group episodes by season for metadata
                                    val episodesBySeason = loadResponse.episodes.groupBy { it.season ?: 0 }
                                    episodesBySeason.forEach { (season, episodes) ->
                                        seasonMetadata[season] = DownloadObjects.SeasonMetadata(
                                            episodeCount = episodes.size,
                                            episodes = episodes.mapNotNull { it.episode },
                                            displaySeason = season
                                        )
                                    }
                                }
                            }
                            is AnimeLoadResponse -> {
                                val allEpisodes = loadResponse.episodes.values.flatten()
                                val seasonNamesList = loadResponse.seasonNames
                                android.util.Log.d("SeasonMetadata", "[API LOAD PATH] AnimeLoadResponse - seasonNames: ${seasonNamesList?.size ?: 0}, episodes: ${allEpisodes.size}")
                                // Fallback: Extract totalSeasons from episodes when seasonNames is null/empty
                                totalSeasons = if (seasonNamesList?.isNotEmpty() == true) {
                                    seasonNamesList.size
                                } else {
                                    allEpisodes.mapNotNull { it.season }.maxOrNull() ?: 1
                                }
                                android.util.Log.d("SeasonMetadata", "[API LOAD PATH] AnimeLoadResponse totalSeasons: $totalSeasons")
                                
                                if (seasonNamesList?.isNotEmpty() == true) {
                                    // Use seasonNames to group episodes
                                    seasonNamesList.forEach { seasonData ->
                                        val episodes = allEpisodes
                                            .filter { it.season == seasonData.season }
                                            .mapNotNull { it.episode }
                                        seasonMetadata[seasonData.season] = DownloadObjects.SeasonMetadata(
                                            episodeCount = episodes.size,
                                            episodes = episodes,
                                            name = seasonData.name,
                                            displaySeason = seasonData.displaySeason ?: seasonData.season
                                        )
                                    }
                                } else {
                                    // Group episodes by their actual season field
                                    android.util.Log.d("SeasonMetadata", "[API LOAD PATH] seasonNames is null/empty, grouping episodes by actual season field")
                                    val episodesBySeason = allEpisodes.groupBy { it.season ?: 1 }
                                    episodesBySeason.forEach { (season, episodes) ->
                                        seasonMetadata[season] = DownloadObjects.SeasonMetadata(
                                            episodeCount = episodes.size,
                                            episodes = episodes.mapNotNull { it.episode },
                                            displaySeason = season
                                        )
                                    }
                                }
                            }
                            else -> {
                                android.util.Log.w("SeasonMetadata", "[API LOAD PATH] Unknown response type: ${loadResponse.javaClass.simpleName}")
                            }
                        }
                        
                        val extractionDuration = System.currentTimeMillis() - extractionStartTime
                        android.util.Log.d("SeasonMetadata", "[API LOAD PATH] Extraction completed - duration: ${extractionDuration}ms, totalSeasons: $totalSeasons, seasonMetadata size: ${seasonMetadata.size}")
                        android.util.Log.d("LocalLibraryTest", "Extracted season metadata from API: $totalSeasons seasons, ${seasonMetadata.size} seasons with metadata")
                        android.util.Log.d(CACHE_DEBUG_TAG, "[METADATA_ONLY] Header caching started - metadataOnlyMode: true (initial state before episode caching)")
                        
                        // Preserve originalUrl from existing cache to maintain cache key consistency
                        val originalUrl = existingCachedHeader?.originalUrl ?: existingCachedHeader?.url ?: validUrl
                        android.util.Log.d("SeasonMetadata", "[API LOAD PATH] Caching header - cacheKey: $originalUrl, totalSeasons: $totalSeasons, seasonMetadata size: ${seasonMetadata.size}")
                        android.util.Log.d(CACHE_DEBUG_TAG, "[METADATA_ONLY] Caching header with metadataOnlyMode=true - id: $mainId, url: $originalUrl")
                        setKey(
                            DOWNLOAD_HEADER_CACHE,
                            originalUrl,
                            DownloadObjects.DownloadHeaderCached(
                                apiName = apiName,
                                url = validUrl,
                                originalUrl = originalUrl,
                                type = loadResponse.type,
                                name = loadResponse.name,
                                poster = preservedPoster,
                                backgroundPosterUrl = preservedBanner,
                                logoUrl = preservedLogo,
                                plot = preservedPlot,
                                score = preservedScore,
                                showStatus = preservedStatus,
                                year = preservedYear,
                                episodeCount = if (loadResponse is AnimeLoadResponse) loadResponse.episodes.values.flatten().size else if (loadResponse is TvSeriesLoadResponse) loadResponse.episodes.size else null,
                                date = null,
                                actors = preservedActors,
                                tags = preservedTags,
                                id = mainId,
                                cacheTime = System.currentTimeMillis(),
                                metadataOnlyMode = true, // Initial header cache is metadata-only
                                hasCustomPoster = existingCachedHeader?.hasCustomPoster ?: false,
                                hasSwappedMetadata = existingCachedHeader?.hasSwappedMetadata ?: false,
                                swappedFields = existingCachedHeader?.swappedFields ?: emptySet(),
                                originalPoster = existingCachedHeader?.originalPoster,
                                originalBanner = existingCachedHeader?.originalBanner,
                                originalLogo = existingCachedHeader?.originalLogo,
                                originalPlot = existingCachedHeader?.originalPlot,
                                originalActors = existingCachedHeader?.originalActors,
                                originalScore = existingCachedHeader?.originalScore,
                                originalYear = existingCachedHeader?.originalYear,
                                originalShowStatus = existingCachedHeader?.originalShowStatus,
                                totalSeasons = totalSeasons,
                                seasonMetadata = seasonMetadata,
                                duration = loadResponse.duration,
                                posterHeaders = loadResponse.posterHeaders,
                                contentRating = loadResponse.contentRating,
                                comingSoon = loadResponse.comingSoon,
                                trailers = loadResponse.trailers?.map { trailer ->
                                    DownloadObjects.CachedTrailerData(
                                        extractorUrl = trailer.extractorUrl,
                                        referer = trailer.referer,
                                        raw = trailer.raw,
                                        headers = trailer.headers
                                    )
                                },
                                recommendations = existingCachedHeader?.recommendations ?: loadResponse.recommendations?.map { rec ->
                                    DownloadObjects.CachedSearchResponse(
                                        name = rec.name,
                                        url = rec.url,
                                        apiName = rec.apiName,
                                        posterUrl = rec.posterUrl,
                                        type = rec.type ?: TvType.Movie
                                    )
                                }
                            )
                        )
                        android.util.Log.d(CACHE_DEBUG_TAG, "[METADATA_ONLY] Header cached successfully - metadataOnlyMode: true")
                    }
                    postSuccessful(
                        finalResponse,
                        mainId,
                        updateEpisodes = true,
                        updateFillers = showFillers,
                        apiRepository = repo
                    )
                    if (!isActive) return@ioSafe
                    handleAutoStart(activity, autostart)
                }

                is Resource.Loading -> {
                    debugException { "Invalid load result" }
                }
            }
            }
        }
    }
