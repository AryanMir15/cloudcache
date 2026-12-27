package com.lagradost.cloudstream3.utils.downloader


import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Build.VERSION.SDK_INT
import android.util.Log
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.PendingIntentCompat
import androidx.core.net.toUri
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.APIHolder.getApiFromNameNull
import com.lagradost.cloudstream3.BuildConfig
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.IDownloadableMinimum
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mvvm.launchSafe
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.mvvm.safe
import com.lagradost.cloudstream3.services.VideoDownloadService
import com.lagradost.cloudstream3.sortUrls
import com.lagradost.cloudstream3.ui.download.DOWNLOAD_NAVIGATE_TO
import com.lagradost.cloudstream3.ui.player.LOADTYPE_INAPP_DOWNLOAD
import com.lagradost.cloudstream3.ui.player.RepoLinkGenerator
import com.lagradost.cloudstream3.ui.player.SubtitleData
import com.lagradost.cloudstream3.ui.player.source_priority.QualityDataHelper
import com.lagradost.cloudstream3.ui.player.source_priority.QualityDataHelper.getLinkPriority
import com.lagradost.cloudstream3.ui.result.ExtractorSubtitleLink
import com.lagradost.cloudstream3.ui.result.ResultEpisode
import com.lagradost.cloudstream3.ui.subtitles.SubtitlesFragment
import com.lagradost.cloudstream3.utils.AppContextUtils.createNotificationChannel
import com.lagradost.cloudstream3.utils.AppContextUtils.sortSubs
import com.lagradost.cloudstream3.utils.Coroutines.ioSafe
import com.lagradost.cloudstream3.utils.Coroutines.main
import com.lagradost.cloudstream3.utils.DOWNLOAD_EPISODE_CACHE
import com.lagradost.cloudstream3.utils.DOWNLOAD_HEADER_CACHE
import com.lagradost.cloudstream3.utils.EPISODE_PARENT_INDEX
import com.lagradost.cloudstream3.utils.DataStore.getFolderName
import com.lagradost.cloudstream3.utils.DataStore.getKey
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.DataStore.getKeys
import com.lagradost.cloudstream3.utils.DataStore.removeKey
import com.lagradost.cloudstream3.utils.Event
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.M3u8Helper
import com.lagradost.cloudstream3.utils.M3u8Helper2
import com.lagradost.cloudstream3.utils.SubtitleUtils.deleteMatchingSubtitles
import com.lagradost.cloudstream3.utils.UIHelper.colorFromAttribute
import com.lagradost.cloudstream3.utils.downloader.DownloadFileManagement.getBasePath
import com.lagradost.cloudstream3.utils.downloader.DownloadFileManagement.getDefaultDir
import com.lagradost.cloudstream3.utils.downloader.DownloadFileManagement.getFileName
import com.lagradost.cloudstream3.utils.downloader.DownloadFileManagement.getFolder
import com.lagradost.cloudstream3.utils.downloader.DownloadFileManagement.sanitizeFilename
import com.lagradost.cloudstream3.utils.downloader.DownloadFileManagement.toFile
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.CreateNotificationMetadata
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.DownloadEpisodeMetadata
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.DownloadItem
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.DownloadResumePackage
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.DownloadStatus
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.DownloadedFileInfo
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.DownloadedFileInfoResult
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.LazyStreamDownloadResponse
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.StreamData
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects.DownloadQueueWrapper
import com.lagradost.cloudstream3.utils.downloader.DownloadUtils.appendAndDontOverride
import com.lagradost.cloudstream3.utils.downloader.DownloadUtils.cancel
import com.lagradost.cloudstream3.utils.downloader.DownloadUtils.downloadSubtitle
import com.lagradost.cloudstream3.utils.downloader.DownloadUtils.getEstimatedTimeLeft
import com.lagradost.cloudstream3.utils.downloader.DownloadUtils.getImageBitmapFromUrl
import com.lagradost.cloudstream3.utils.downloader.DownloadUtils.join
import com.lagradost.cloudstream3.utils.txt
import com.lagradost.safefile.SafeFile
import com.lagradost.safefile.closeQuietly
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream

const val DOWNLOAD_CHANNEL_ID = "cloudstream3.general"
const val DOWNLOAD_CHANNEL_NAME = "Downloads"
const val DOWNLOAD_CHANNEL_DESCRIPT = "The download notification channel"

object VideoDownloadManager {
    fun maxConcurrentDownloads(context: Context): Int =
        PreferenceManager.getDefaultSharedPreferences(context)
            ?.getInt(context.getString(R.string.download_parallel_key), 3) ?: 3

    private fun maxConcurrentConnections(context: Context): Int =
        PreferenceManager.getDefaultSharedPreferences(context)
            ?.getInt(context.getString(R.string.download_concurrent_key), 3) ?: 3

    private fun getMaxStreamRetries(context: Context): Int {
        val retryCount = DataStoreHelper.subscriptionDownloadRetryCount
        val validCount = retryCount.coerceIn(0, 10) // Allow 0-10 range
        android.util.Log.d(TAG, "[RETRY_CONFIG] maxStreamRetries: $validCount (from preference: $retryCount)")
        return validCount
    }

    private fun getMaxParseRetries(context: Context): Int {
        // Use same preference for both, or could add separate preference
        return getMaxStreamRetries(context)
    }

    private val _currentDownloads: MutableStateFlow<Set<Int>> = MutableStateFlow(emptySet())
    val currentDownloads: StateFlow<Set<Int>> = _currentDownloads

    const val TAG = "VDM"
    private const val DOWNLOAD_NOTIFICATION_TAG = "FROM_DOWNLOADER"

    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Safari/537.36"

    @get:DrawableRes
    val imgDone get() = R.drawable.rddone

    @get:DrawableRes
    val imgDownloading get() = R.drawable.rdload

    @get:DrawableRes
    val imgPaused get() = R.drawable.rdpause

    @get:DrawableRes
    val imgStopped get() = R.drawable.rderror

    @get:DrawableRes
    val imgError get() = R.drawable.rderror

    @get:DrawableRes
    val pressToPauseIcon get() = R.drawable.ic_baseline_pause_24

    @get:DrawableRes
    val pressToResumeIcon get() = R.drawable.ic_baseline_play_arrow_24

    @get:DrawableRes
    val pressToStopIcon get() = R.drawable.baseline_stop_24

    enum class DownloadType {
        IsPaused,
        IsDownloading,
        IsDone,
        IsFailed,
        IsStopped,
        IsPending
    }

    enum class DownloadActionType {
        Pause,
        Resume,
        Stop,
    }


    /** Invalid input, just skip to the next one as the same args will give the same error */
    private val DOWNLOAD_INVALID_INPUT =
        DownloadStatus(retrySame = false, tryNext = true, success = false)

    /** no need to try any other mirror as we have downloaded the file */
    private val DOWNLOAD_SUCCESS =
        DownloadStatus(retrySame = false, tryNext = false, success = true)

    /** the user pressed stop, so no need to download anything else */
    private val DOWNLOAD_STOPPED =
        DownloadStatus(retrySame = false, tryNext = false, success = true)

    /** the process failed due to some reason, so we retry and also try the next mirror */
    private val DOWNLOAD_FAILED = DownloadStatus(retrySame = true, tryNext = true, success = false)

    /** The download only downloaded partial */
    private val DOWNLOAD_PARTIAL_SUCCESS =
        DownloadStatus(retrySame = true, tryNext = false, success = true)

    /** 50MB minimum size */
    const val DOWNLOAD_PARTIAL_MIN_SIZE = 1_048_576L * 50L

    /** bad config, skip all mirrors as every call to download will have the same bad config */
    private val DOWNLOAD_BAD_CONFIG =
        DownloadStatus(retrySame = false, tryNext = false, success = false)

    const val KEY_RESUME_PACKAGES = "download_resume_2"
    const val KEY_DOWNLOAD_INFO = "download_info"

    /** A key to save all the downloads which have not yet started and those currently running, using [DownloadQueueWrapper]
     * [KEY_RESUME_PACKAGES] can store keys which should not be automatically queued, unlike this key.
     */
    const val KEY_RESUME_IN_QUEUE = "download_resume_queue_key"
    const val KEY_DOWNLOAD_STATUS = "download_status"
//    private const val KEY_RESUME_QUEUE_PACKAGES = "download_q_resume"

    val downloadStatus = HashMap<Int, DownloadType>()
    val downloadStatusEvent = Event<Pair<Int, DownloadType>>()
    
    /**
     * Helper function to set download status and persist it immediately
     * Use this instead of directly modifying downloadStatus map
     */
    fun setDownloadStatus(id: Int, status: DownloadType, context: Context) {
        downloadStatus[id] = status
        // Persist immediately to avoid stale state - use raw string storage instead of JSON
        val prefs = context.getSharedPreferences("rebuild_preference", Context.MODE_PRIVATE)
        prefs.edit().putString("${KEY_DOWNLOAD_STATUS}/${id}", status.name).apply()
        downloadStatusEvent(Pair(id, status))
    }
    
    /**
     * Helper function to remove download status and persist the change
     * Use this instead of directly removing from downloadStatus map
     */
    fun removeDownloadStatus(id: Int, context: Context) {
        downloadStatus.remove(id)
        // Use raw string storage to match setDownloadStatus
        val prefs = context.getSharedPreferences("rebuild_preference", Context.MODE_PRIVATE)
        prefs.edit().remove("${KEY_DOWNLOAD_STATUS}/${id}").apply()
    }
    
    fun loadPersistedDownloadStatus(context: Context) {
        android.util.Log.d("VideoDownloadManager", "loadPersistedDownloadStatus called")
        try {
            val allKeys = context.getKeys(KEY_DOWNLOAD_STATUS)
            android.util.Log.d("VideoDownloadManager", "getKeys returned: $allKeys")
            if (allKeys == null) {
                android.util.Log.d("VideoDownloadManager", "No download status keys found")
                return
            }
            android.util.Log.d("VideoDownloadManager", "Found ${allKeys.size} download status keys")
            allKeys.forEach { key ->
                // Key format is "download_status/{id}", extract the ID part
                val idStr = key.substringAfterLast("/")
                val id = idStr.toIntOrNull()
                if (id == null) {
                    android.util.Log.d("VideoDownloadManager", "Failed to parse ID from key: $key")
                    return@forEach
                }
                // Read raw string directly from SharedPreferences
                val prefs = context.getSharedPreferences("rebuild_preference", Context.MODE_PRIVATE)
                val statusStr = prefs.getString(key, null)
                if (statusStr == null) {
                    android.util.Log.d("VideoDownloadManager", "No status string found for episode $id")
                    return@forEach
                }
                val status = DownloadType.values().firstOrNull { it.name == statusStr }
                if (status == null) {
                    android.util.Log.d("VideoDownloadManager", "Invalid status string for episode $id: $statusStr")
                    return@forEach
                }
                downloadStatus[id] = status
                android.util.Log.d("VideoDownloadManager", "Loaded persisted download status for episode $id: $status")
            }
        } catch (e: Exception) {
            android.util.Log.e("VideoDownloadManager", "Error loading persisted download status", e)
        }
    }
    val downloadDeleteEvent = Event<Int>()
    val downloadEvent = Event<Pair<Int, DownloadActionType>>()
    val downloadProgressEvent = Event<Triple<Int, Long, Long>>()
//    val downloadQueue = LinkedList<DownloadResumePackage>()

    private var hasCreatedNotChannel = false

    private fun Context.createNotificationChannel() {
        hasCreatedNotChannel = true

        this.createNotificationChannel(
            DOWNLOAD_CHANNEL_ID,
            DOWNLOAD_CHANNEL_NAME,
            DOWNLOAD_CHANNEL_DESCRIPT
        )
    }

    fun cancelAllDownloadNotifications(context: Context) {
        val manager = NotificationManagerCompat.from(context)
        manager.activeNotifications.forEach { notification ->
            if (notification.tag == DOWNLOAD_NOTIFICATION_TAG) {
                manager.cancel(DOWNLOAD_NOTIFICATION_TAG, notification.id)
            }
        }
    }


    /**
     * @param hlsProgress will together with hlsTotal display another notification if used, to lessen the confusion about estimated size.
     * */
    @SuppressLint("StringFormatInvalid")
    private suspend fun createDownloadNotification(
        context: Context,
        source: String?,
        linkName: String?,
        ep: DownloadEpisodeMetadata,
        state: DownloadType,
        progress: Long,
        total: Long,
        notificationCallback: (Int, Notification) -> Unit,
        hlsProgress: Long? = null,
        hlsTotal: Long? = null,
        bytesPerSecond: Long
    ): Notification? {
        try {
            if (total <= 0) return null// crash, invalid data

            val builder = NotificationCompat.Builder(context, DOWNLOAD_CHANNEL_ID)
                .setAutoCancel(true)
                .setColorized(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setColor(context.colorFromAttribute(R.attr.colorPrimary))
                .setContentTitle(ep.mainName)
                .setSmallIcon(
                    when (state) {
                        DownloadType.IsDone -> imgDone
                        DownloadType.IsDownloading -> imgDownloading
                        DownloadType.IsPaused -> imgPaused
                        DownloadType.IsFailed -> imgError
                        DownloadType.IsStopped -> imgStopped
                        DownloadType.IsPending -> imgDownloading
                    }
                )

            if (ep.sourceApiName != null) {
                builder.setSubText(ep.sourceApiName)
            }

            if (source != null) {
                val intent = Intent(context, MainActivity::class.java).apply {
                    data = source.toUri()
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
                val pendingIntent =
                    PendingIntentCompat.getActivity(context, 0, intent, 0, false)
                builder.setContentIntent(pendingIntent)
            }

            if (state == DownloadType.IsDownloading || state == DownloadType.IsPaused) {
                builder.setProgress((total / 1000).toInt(), (progress / 1000).toInt(), false)
            } else if (state == DownloadType.IsPending) {
                builder.setProgress(0, 0, true)
            }

            val rowTwoExtra = if (ep.name != null) " - ${ep.name}\n" else ""
            val rowTwo = if (ep.season != null && ep.episode != null) {
                "${context.getString(R.string.season_short)}${ep.season}:${context.getString(R.string.episode_short)}${ep.episode}" + rowTwoExtra
            } else if (ep.episode != null) {
                "${context.getString(R.string.episode)} ${ep.episode}" + rowTwoExtra
            } else {
                (ep.name ?: "") + ""
            }
            val downloadFormat = context.getString(R.string.download_format)

            if (SDK_INT >= Build.VERSION_CODES.O) {
                if (ep.poster != null) {
                    val poster = withContext(Dispatchers.IO) {
                        context.getImageBitmapFromUrl(ep.poster)
                    }
                    if (poster != null)
                        builder.setLargeIcon(poster)
                }

                val progressPercentage: Long
                val progressMbString: String
                val totalMbString: String
                val suffix: String

                val mbFormat = "%.1f MB"

                if (hlsProgress != null && hlsTotal != null) {
                    progressPercentage = hlsProgress * 100 / hlsTotal
                    progressMbString = hlsProgress.toString()
                    totalMbString = hlsTotal.toString()
                    suffix = " - $mbFormat".format(progress / 1000000f)
                } else {
                    progressPercentage = progress * 100 / total
                    progressMbString = mbFormat.format(progress / 1000000f)
                    totalMbString = mbFormat.format(total / 1000000f)
                    suffix = ""
                }

                val mbPerSecondString =
                    if (state == DownloadType.IsDownloading) {
                        " ($mbFormat/s)".format(bytesPerSecond.toFloat() / 1000000f)
                    } else ""

                val remainingTime =
                    if (state == DownloadType.IsDownloading) {
                        getEstimatedTimeLeft(context, bytesPerSecond, progress, total)
                    } else ""

                val bigText =
                    when (state) {
                        DownloadType.IsDownloading, DownloadType.IsPaused -> {
                            (if (linkName == null) "" else "$linkName\n") + "$rowTwo\n$progressPercentage % ($progressMbString/$totalMbString)$suffix$mbPerSecondString $remainingTime"
                        }

                        DownloadType.IsPending -> {
                            (if (linkName == null) "" else "$linkName\n") + rowTwo
                        }

                        DownloadType.IsFailed -> {
                            downloadFormat.format(
                                context.getString(R.string.download_failed),
                                rowTwo
                            )
                        }

                        DownloadType.IsDone -> {
                            downloadFormat.format(context.getString(R.string.download_done), rowTwo)
                        }

                        DownloadType.IsStopped -> {
                            downloadFormat.format(
                                context.getString(R.string.download_canceled),
                                rowTwo
                            )
                        }
                    }

                val bodyStyle = NotificationCompat.BigTextStyle()
                bodyStyle.bigText(bigText)
                builder.setStyle(bodyStyle)
            } else {
                val txt =
                    when (state) {
                        DownloadType.IsDownloading, DownloadType.IsPaused, DownloadType.IsPending -> {
                            rowTwo
                        }

                        DownloadType.IsFailed -> {
                            downloadFormat.format(
                                context.getString(R.string.download_failed),
                                rowTwo
                            )
                        }

                        DownloadType.IsDone -> {
                            downloadFormat.format(context.getString(R.string.download_done), rowTwo)
                        }

                        DownloadType.IsStopped -> {
                            downloadFormat.format(
                                context.getString(R.string.download_canceled),
                                rowTwo
                            )
                        }
                    }

                builder.setContentText(txt)
            }

            if ((state == DownloadType.IsDownloading || state == DownloadType.IsPaused || state == DownloadType.IsPending) && SDK_INT >= Build.VERSION_CODES.O) {
                val actionTypes: MutableList<DownloadActionType> = ArrayList()
                // INIT
                if (state == DownloadType.IsDownloading) {
                    actionTypes.add(DownloadActionType.Pause)
                    actionTypes.add(DownloadActionType.Stop)
                }

                if (state == DownloadType.IsPaused) {
                    actionTypes.add(DownloadActionType.Resume)
                    actionTypes.add(DownloadActionType.Stop)
                }
                if (state == DownloadType.IsPending) {
                    actionTypes.add(DownloadActionType.Stop)
                }

                // ADD ACTIONS
                for ((index, i) in actionTypes.withIndex()) {
                    val actionResultIntent = Intent(context, VideoDownloadService::class.java)

                    actionResultIntent.putExtra(
                        "type", when (i) {
                            DownloadActionType.Resume -> "resume"
                            DownloadActionType.Pause -> "pause"
                            DownloadActionType.Stop -> "stop"
                        }
                    )

                    actionResultIntent.putExtra("id", ep.id)

                    val pending: PendingIntent = PendingIntent.getService(
                        // BECAUSE episodes lying near will have the same id +1, index will give the same requested as the previous episode, *100000 fixes this
                        context, (4337 + index * 1000000 + ep.id),
                        actionResultIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )

                    builder.addAction(
                        NotificationCompat.Action(
                            when (i) {
                                DownloadActionType.Resume -> pressToResumeIcon
                                DownloadActionType.Pause -> pressToPauseIcon
                                DownloadActionType.Stop -> pressToStopIcon
                            }, when (i) {
                                DownloadActionType.Resume -> context.getString(R.string.resume)
                                DownloadActionType.Pause -> context.getString(R.string.pause)
                                DownloadActionType.Stop -> context.getString(R.string.cancel)
                            }, pending
                        )
                    )
                }
            }

            if (!hasCreatedNotChannel) {
                context.createNotificationChannel()
            }

            val notification = builder.build()
            notificationCallback(ep.id, notification)
            with(NotificationManagerCompat.from(context)) {
                // notificationId is a unique int for each notification that you must define
                if (ActivityCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    return null
                }
                notify(DOWNLOAD_NOTIFICATION_TAG, ep.id, notification)
            }
            return notification
        } catch (e: Exception) {
            logError(e)
            return null
        }
    }


    @Throws(IOException::class)
    fun setupStream(
        context: Context,
        name: String,
        folder: String?,
        extension: String,
        tryResume: Boolean,
    ): StreamData {
        return setupStream(
            context.getBasePath().first ?: getDefaultDir(context)
            ?: throw IOException("Bad config"),
            name,
            folder,
            extension,
            tryResume
        )
    }

    /**
     * Sets up the appropriate file and creates a data stream from the file.
     * Used for initializing downloads and backups.
     * */
    @Throws(IOException::class)
    fun setupStream(
        baseFile: SafeFile,
        name: String,
        folder: String?,
        extension: String,
        tryResume: Boolean,
    ): StreamData {
        val displayName = getDisplayName(name, extension)
        android.util.Log.d("DownloadTest", "setupStream - name: $name, folder: $folder, extension: $extension, displayName: $displayName, tryResume: $tryResume")
        android.util.Log.d("DownloadTest", "setupStream - baseFile: ${baseFile.filePath()}")

        val subDir = baseFile.gotoDirectory(folder, createMissingDirectories = true)
            ?: throw IOException("Cant create directory")
        android.util.Log.d("DownloadTest", "setupStream - subDir created: ${subDir.filePath()}")
        android.util.Log.d("DownloadTest", "setupStream - attempting to find file: $displayName")
        
        val foundFile = try {
            subDir.findFile(displayName)
        } catch (e: SecurityException) {
            android.util.Log.d("DownloadTest", "setupStream - findFile threw SecurityException, treating as file not found: ${e.message}")
            null
        } catch (e: Exception) {
            android.util.Log.d("DownloadTest", "setupStream - findFile threw generic exception, treating as file not found: ${e.message}")
            null
        }
        android.util.Log.d("DownloadTest", "setupStream - foundFile: ${foundFile?.filePath()}")

        val (file, fileLength) = if (foundFile == null || foundFile.exists() != true) {
            subDir.createFileOrThrow(displayName) to 0L
        } else {
            if (tryResume) {
                foundFile to foundFile.lengthOrThrow()
            } else {
                foundFile.deleteOrThrow()
                subDir.createFileOrThrow(displayName) to 0L
            }
        }

        return StreamData(fileLength, file)
    }

    /** This class handles the notifications, as well as the relevant key */
    data class DownloadMetaData(
        private val id: Int?,
        private val linkHash : Int,
        var bytesDownloaded: Long = 0,
        var bytesWritten: Long = 0,

        var totalBytes: Long? = null,

        // notification metadata
        private var lastUpdatedMs: Long = 0,
        private var lastDownloadedBytes: Long = 0,
        private val createNotificationCallback: (CreateNotificationMetadata) -> Unit,

        private var internalType: DownloadType = DownloadType.IsPending,
        val isHLS : Boolean,
        // how many segments that we have downloaded
        var hlsProgress: Int = 0,
        // how many segments that exist
        var hlsTotal: Int? = null,
        // this is how many segments that has been written to the file
        // will always be <= hlsProgress as we may keep some in a buffer
        var hlsWrittenProgress: Int = 0,

        // this is used for copy with metadata on how much we have downloaded for setKey
        private var downloadFileInfoTemplate: DownloadedFileInfo? = null
    ) : Closeable {
        /** Set when onDelete already removed the backing file: never resurrect KEY_DOWNLOAD_INFO. */
        private var wasDeleted: Boolean = false

        fun setResumeLength(length: Long) {
            bytesDownloaded = length
            bytesWritten = length
            lastDownloadedBytes = length
        }

        /** Returns the appropriate failed status based on download progress */
        fun failedStatus() = if (this.bytesWritten > DOWNLOAD_PARTIAL_MIN_SIZE)
            DOWNLOAD_PARTIAL_SUCCESS
        else
            DOWNLOAD_FAILED

        val approxTotalBytes: Long
            get() = totalBytes ?: hlsTotal?.let { total ->
                (bytesDownloaded * (total / hlsProgress.toFloat())).toLong()
            } ?: bytesDownloaded

        private var stopListener: (() -> Unit)? = null

        /** on cancel button pressed or failed invoke this once and only once */
        fun setOnStop(callback: (() -> Unit)) {
            stopListener = callback
        }

        fun removeStopListener() {
            stopListener = null
        }

        private val downloadEventListener = { event: Pair<Int, DownloadActionType> ->
            if (event.first == id) {
                when (event.second) {
                    DownloadActionType.Pause -> {
                        type = DownloadType.IsPaused
                    }

                    DownloadActionType.Stop -> {
                        type = DownloadType.IsStopped
                        stopListener?.invoke()
                        stopListener = null
                    }

                    DownloadActionType.Resume -> {
                        type = DownloadType.IsDownloading
                    }
                }
            }
        }

        private fun updateFileInfo() {
            if (id == null) return
            downloadFileInfoTemplate?.let { template ->
                /** This looks strange, but fixes an issue where we do an instant retry, and it fails immediately,
                 * eg. by turning off wifi */
                val totalBytesValue = if (approxTotalBytes <= bytesDownloaded) {
                    val prevInfo = getKey<DownloadedFileInfo>(
                        KEY_DOWNLOAD_INFO,
                        id.toString()
                    )

                    /** If this link is the same as the last cached video link metadata */
                    if (prevInfo != null && prevInfo.linkHash == linkHash) {
                        /** Try to use totalBytes if it exists, otherwise the max of the prev data,
                         * and download size to ensure total >= downloaded */
                        totalBytes ?: maxOf(prevInfo.totalBytes, bytesDownloaded)
                    } else {
                        approxTotalBytes
                    }
                } else {
                    approxTotalBytes
                }

                setKey(
                    KEY_DOWNLOAD_INFO,
                    id.toString(),
                    template.copy(
                        linkHash = linkHash,
                        totalBytes = totalBytesValue,
                        extraInfo = if (isHLS) hlsWrittenProgress.toString() else null
                    )
                )
            }
        }

        fun setDownloadFileInfoTemplate(template: DownloadedFileInfo) {
            downloadFileInfoTemplate = template
            updateFileInfo()
        }

        init {
            if (id != null) {
                downloadEvent += downloadEventListener
            }
        }

        override fun close() {
            // as we may need to resume hls downloads, we save the current written index.
            // Skipped on failure/stop/delete: the file is partial or already gone,
            // so re-persisting fileInfo here would resurrect a ghost entry.
            if (!wasDeleted &&
                (isHLS || totalBytes == null) &&
                internalType != DownloadType.IsStopped &&
                internalType != DownloadType.IsFailed
            ) {
                updateFileInfo()
            }
            if (id != null) {
                downloadEvent -= downloadEventListener
                downloadStatus -= id
            }
            stopListener = null
        }

        var type
            get() = internalType
            set(value) {
                internalType = value
                notify()
            }

        fun onDelete() {
            wasDeleted = true
            bytesDownloaded = 0
            hlsWrittenProgress = 0
            hlsProgress = 0
            if (id != null)
                downloadDeleteEvent(id)

            //internalType = DownloadType.IsStopped
            notify()
        }

        companion object {
            const val UPDATE_RATE_MS: Long = 1000L
        }

        @JvmName("DownloadMetaDataNotify")
        private fun notify() {
            // max 10 sec between notifications, min 0.1s, this is to stop div by zero
            val dt = (System.currentTimeMillis() - lastUpdatedMs).coerceIn(100, 10000)

            val bytesPerSecond =
                ((bytesDownloaded - lastDownloadedBytes) * 1000L) / dt

            lastDownloadedBytes = bytesDownloaded
            lastUpdatedMs = System.currentTimeMillis()
            try {
                val bytes = approxTotalBytes

                // notification creation
                if (isHLS) {
                    createNotificationCallback(
                        CreateNotificationMetadata(
                            internalType,
                            bytesDownloaded,
                            bytes,
                            hlsTotal = hlsTotal?.toLong(),
                            hlsProgress = hlsProgress.toLong(),
                            bytesPerSecond = bytesPerSecond
                        )
                    )
                } else {
                    createNotificationCallback(
                        CreateNotificationMetadata(
                            internalType,
                            bytesDownloaded,
                            bytes,
                            bytesPerSecond = bytesPerSecond
                        )
                    )
                }

                // as hls has an approx file size we want to update this metadata
                if (isHLS) {
                    updateFileInfo()
                }

                if (internalType == DownloadType.IsStopped || internalType == DownloadType.IsFailed) {
                    stopListener?.invoke()
                    stopListener = null
                }

                // push all events, this *should* not crash, TODO MUTEX?
                if (id != null) {
                    downloadStatus[id] = type
                    downloadProgressEvent(Triple(id, bytesDownloaded, bytes))
                    downloadStatusEvent(id to type)
                }
            } catch (t: Throwable) {
                logError(t)
                if (BuildConfig.DEBUG) {
                    throw t
                }
            }
        }

        private fun checkNotification() {
            if (lastUpdatedMs + UPDATE_RATE_MS > System.currentTimeMillis()) return
            notify()
        }


        /** adds the length and pushes a notification if necessary */
        fun addBytes(length: Long) {
            bytesDownloaded += length
            // we don't want to update the notification after it is paused,
            // download progress may not stop directly when we "pause" it
            if (type == DownloadType.IsDownloading) checkNotification()
        }

        fun addBytesWritten(length: Long) {
            bytesWritten += length
        }

        /** adds the length + hsl progress and pushes a notification if necessary */
        fun addSegment(length: Long) {
            hlsProgress += 1
            addBytes(length)
        }

        fun setWrittenSegment(segmentIndex: Int) {
            hlsWrittenProgress = segmentIndex + 1
            // in case of abort we need to save every written progress
            updateFileInfo()
        }
    }


    /**
     * Thrown by [LazyStreamDownloadData.resolve] when the stream dies mid-chunk.
     * Carries [consumed] — the exact offset reached — so resolveSafe can resume
     * there instead of re-handing already-written bytes to the file (the write
     * queue only flushes contiguous offsets, so a rewind would stall it).
     */
    private class ChunkReadException(val consumed: Long, cause: Throwable) :
        IOException("Chunk read failed at $consumed: ${cause.message}", cause)

    data class LazyStreamDownloadData(
        private val url: String,
        private val headers: Map<String, String>,
        private val referer: String,
        /** This specifies where chunk i starts and ends,
         * bytes=${chuckStartByte[ i ]}-${chuckStartByte[ i+1 ] -1}
         * where out of bounds => bytes=${chuckStartByte[ i ]}- */
        private val chuckStartByte: LongArray,
        val totalLength: Long?,
        val downloadLength: Long?,
        val chuckSize: Long,
        val bufferSize: Int,
        val isResumed: Boolean,
    ) {
        val size get() = chuckStartByte.size

        /** returns what byte it has downloaded,
         * so start at 10 and download 4 bytes = return 14
         *
         * the range is [startByte, endByte) to be able to do [a, b) [b, c) ect
         *
         * [a, null) will return inclusive to eof = [a, eof]
         *
         * throws an error if initial get request fails, can be specified as return startByte
         * */
        @Throws
        private suspend fun resolve(
            startByte: Long,
            endByte: Long?,
            callback: (suspend CoroutineScope.(LazyStreamDownloadResponse) -> Unit)
        ): Long = withContext(Dispatchers.IO) {
            var currentByte: Long = startByte
            val stopAt = endByte ?: Long.MAX_VALUE
            if (currentByte >= stopAt) return@withContext currentByte

            val request = app.get(
                url,
                headers = headers + mapOf(
                    // range header is inclusive so [startByte, endByte-1] = [startByte, endByte)
                    // if nothing at end the server will continue until eof
                    "Range" to "bytes=$startByte-" // ${endByte?.minus(1)?.toString() ?: ""}
                ),
                referer = referer,
                verify = false
            )
            // verify=false makes NiceHttp return error responses (403/429/…) normally.
            // Writing such an error page into a chunk corrupts the video while every
            // size check still passes — the file later fails in the player with
            // ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED (3003). Fail the chunk instead.
            if (request.code !in 200..299) {
                throw IOException("HTTP ${request.code} while downloading chunk at byte $startByte")
            }
            // Range consistency: our chunk layout was planned around the total from
            // the probe/HEAD, so a 206 must start exactly where we asked and describe
            // the same object. A 200 for a request beyond byte 0 means the server
            // ignored our Range header (or a CDN edge served a different object) —
            // writing that body at startByte would splice bytes from the wrong offset
            // into the file. Both cases abort the chunk so it is retried/failed
            // instead of silently corrupting the file.
            if (request.code == 206) {
                val (rangeStart, _, rangeTotal) = parseContentRange(request.headers["Content-Range"])
                if (rangeStart != null && rangeStart != startByte) {
                    throw IOException("Content-Range starts at $rangeStart, requested $startByte (HTTP 206 for a different range)")
                }
                if (rangeTotal != null && totalLength != null && rangeTotal != totalLength) {
                    throw IOException("Content-Range total $rangeTotal != expected $totalLength (file changed mid-download)")
                }
            } else if (startByte > 0) {
                throw IOException("HTTP ${request.code} ignored Range for chunk at byte $startByte")
            }
            val requestStream = request.body.byteStream()

            val buffer = ByteArray(bufferSize)
            var read: Int
            var streamError: Throwable? = null

            try {
                while (requestStream.read(buffer, 0, bufferSize).also { read = it } >= 0) {
                    val start = currentByte
                    currentByte += read.toLong()

                    // this stops overflow
                    if (currentByte >= stopAt) {
                        callback(LazyStreamDownloadResponse(buffer, start, stopAt))
                        break
                    } else {
                        callback(LazyStreamDownloadResponse(buffer, start, currentByte))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                // Don't swallow: report the exact offset reached so resolveSafe
                // resumes the chunk there (this used to be logged and discarded,
                // which made the last chunk report success on a dead stream).
                streamError = t
            } finally {
                requestStream.closeQuietly()
            }

            streamError?.let { throw ChunkReadException(currentByte, it) }
            return@withContext currentByte
        }

        /**
         * Parses `Content-Range: bytes 100-999/1234` into
         * (start, endInclusive, total), or null when absent/malformed.
         * total is null when the server reports the total as unknown ('*').
         */
        private fun parseContentRange(value: String?): Triple<Long?, Long?, Long?> {
            val v = value?.trim()?.lowercase() ?: return Triple(null, null, null)
            if (!v.startsWith("bytes")) return Triple(null, null, null)
            val spec = v.substring(5).trim()
            val rangePart = spec.substringBefore('/').trim()
            val totalPart = spec.substringAfter('/', "").trim()
            val start = rangePart.substringBefore('-').trim().toLongOrNull()
            val end = rangePart.substringAfter('-', "").trim().toLongOrNull()
            if (start == null || end == null) return Triple(null, null, null)
            return Triple(start, end, totalPart.toLongOrNull())
        }

        /** retries the resolve n times and returns true if successful */
        suspend fun resolveSafe(
            index: Int,
            retries: Int = 3,
            callback: (suspend CoroutineScope.(LazyStreamDownloadResponse) -> Unit)
        ): Boolean {
            var start = chuckStartByte.getOrNull(index) ?: return false
            val end = chuckStartByte.getOrNull(index + 1)

            for (i in 0 until retries) {
                val attemptStart = start
                try {
                    start = resolve(start, end, callback)
                    if (end == null) {
                        // last chunk: a clean EOF is only success when the server
                        // actually delivered the advertised size. This used to
                        // return true unconditionally, so a stream that died N
                        // bytes early (ep10: 14 bytes short) was marked IsDone and
                        // later failed ExoPlayer sniffing with 3003. Retry from
                        // where the server stopped; when no progress is possible
                        // anymore, fail (keep the file so a resume can finish it).
                        val expected = totalLength
                        if (expected == null || start >= expected) return true
                        if (start <= attemptStart) return false // EOF without a new byte
                        continue // short read made progress — fetch the rest
                    }
                    if (start >= end) return true
                    // clean EOF before the chunk end — resolve resumes from `start`
                } catch (_: CancellationException) {
                    return false
                } catch (_: IllegalStateException) {
                    return false
                } catch (e: ChunkReadException) {
                    // resume exactly where the stream died
                    logError(e)
                    start = e.consumed
                    if (end != null) {
                        if (start >= end) return true
                    } else {
                        val expected = totalLength
                        if (expected == null || start >= expected) return true
                    }
                } catch (t: Throwable) {
                    // HTTP status/Range mismatch, network setup failure, ...
                    logError(t)
                }
            }
            return false
        }
    }

    @Throws
    suspend fun streamLazy(
        url: String,
        headers: Map<String, String>,
        referer: String,
        startByte: Long,
        /** how many bytes every connection should be, by default it is 10 MiB */
        chuckSize: Long = (1 shl 20) * 10,
        /** maximum bytes in the buffer that responds */
        bufferSize: Int = DEFAULT_BUFFER_SIZE,
        /** how many bytes bytes it should require to use the parallel downloader instead,
         * if we download a very small file we don't want it parallel */
        maximumSmallSize: Long = chuckSize * 2
    ): LazyStreamDownloadData {
        // we don't want to make a separate connection for every 1kb
        require(chuckSize > 1000)

        val headRequest = app.head(url = url, headers = headers, referer = referer, verify = false)
        var contentLength = headRequest.size
        if (contentLength != null && contentLength <= 0) contentLength = null

        val hasRangeSupport = when (headRequest.headers["Accept-Ranges"]?.lowercase()?.trim()) {
            // server has stated it has no support
            "none" -> false
            // server has stated it has support
            "bytes" -> true
            // if null or undefined (as bytes is the only range unit formally defined)
            // If the get request returns partial content we support range
            else -> {
                headRequest.headers["Accept-Ranges"]?.let { range ->
                    Log.v(TAG, "Unknown Accept-Ranges tag: $range")
                }
                // as we don't poll the body this should be fine
                val getRequest = app.get(
                    url,
                    headers = headers + mapOf(
                        "Range" to "bytes=0-${
                            // we don't want to request more than the actual file
                            // but also more than 0 bytes
                            contentLength?.let { max ->
                                minOf(maxOf(max - 1L, 3L), 1023L)
                            } ?: 1023L
                        }"
                    ),
                    referer = referer,
                    verify = false
                )
                // if head request did not work then we can just look for the size here too
                // https://developer.mozilla.org/en-US/docs/Web/HTTP/Headers/Content-Range
                if (contentLength == null) {
                    contentLength =
                        getRequest.headers["Content-Range"]?.trim()?.lowercase()?.let { range ->
                            // we only support "bytes" unit
                            if (range.startsWith("bytes")) {
                                // may be '*' if unknown
                                range.substringAfter("/").toLongOrNull()
                            } else {
                                Log.v(TAG, "Unknown Content-Range unit: $range")
                                null
                            }
                        }
                }

                // supports range if status is partial content https://developer.mozilla.org/en-US/docs/Web/HTTP/Status/206
                getRequest.code == 206
            }
        }

        Log.d(
            TAG,
            "Starting stream with url=$url, startByte=$startByte, contentLength=$contentLength, hasRangeSupport=$hasRangeSupport"
        )

        var downloadLength: Long? = null

        val ranges = if (!hasRangeSupport) {
            // is the equivalent of [0..EOF] as we cant resume, nor can parallelize it
            downloadLength = contentLength
            LongArray(1) { 0 }
        } else if (contentLength == null || contentLength < maximumSmallSize) {
            if (contentLength != null) {
                downloadLength = contentLength - startByte
            }
            // is the equivalent of [startByte..EOF] as we don't know the size we can only do one
            // connection
            LongArray(1) { startByte }
        } else {
            downloadLength = contentLength - startByte
            // div with ceiling as
            // this makes the last part "unknown ending" and it will break at EOF
            // so eg startByte = 0, downloadLength = 13, chuckSize = 10
            // = LongArray(2) { 0, 10 } = [0,10) + [10..EOF]
            LongArray(((downloadLength + chuckSize - 1) / chuckSize).toInt()) { idx ->
                startByte + idx * chuckSize
            }
        }

        return LazyStreamDownloadData(
            url = url,
            headers = headers,
            referer = referer,
            chuckStartByte = ranges,
            downloadLength = downloadLength,
            totalLength = contentLength,
            chuckSize = chuckSize,
            bufferSize = bufferSize,
            // we have only resumed if we had a downloaded file and we can resume
            isResumed = startByte > 0 && hasRangeSupport
        )
    }


    /** download a file that consist of a single stream of data*/
    suspend fun downloadThing(
        context: Context,
        link: IDownloadableMinimum,
        name: String,
        folder: String,
        extension: String,
        tryResume: Boolean,
        parentId: Int?,
        createNotificationCallback: (CreateNotificationMetadata) -> Unit,
        parallelConnections: Int = 3,
        /** how many bytes a valid file must be in bytes,
         * this should be different for subtitles and video */
        minimumSize: Long = 100,
        /** sniff the first bytes before marking IsDone so an error page saved
         * as .mp4 can never be reported as a completed video */
        validateContent: Boolean = false
    ): DownloadStatus = withContext(Dispatchers.IO) {
        if (parallelConnections < 1) {
            return@withContext DOWNLOAD_INVALID_INPUT
        }

        var fileStream: OutputStream? = null
        //var requestStream: InputStream? = null
        val metadata = DownloadMetaData(
            totalBytes = 0,
            bytesDownloaded = 0,
            createNotificationCallback = createNotificationCallback,
            id = parentId,
            linkHash = link.url.hashCode(),
            isHLS = false
        )
        try {
            // get the file path
            val (baseFile, basePath) = context.getBasePath()
            val displayName = getDisplayName(name, extension)
            if (baseFile == null) return@withContext DOWNLOAD_BAD_CONFIG

            // set up the download file
            var stream = setupStream(baseFile, name, folder, extension, tryResume)

            fileStream = stream.open()

            metadata.setResumeLength(stream.startAt)
            metadata.type = DownloadType.IsPending

            val items = streamLazy(
                url = link.url.replace(" ", "%20"),
                referer = link.referer,
                startByte = stream.startAt,
                headers = link.headers.appendAndDontOverride(
                    mapOf(
                        "user-agent" to USER_AGENT,
                    )
                )
            )

            // too short file, treat it as a invalid link
            if (items.totalLength != null && items.totalLength < minimumSize) {
                fileStream.closeQuietly()
                metadata.onDelete()
                stream.delete()
                return@withContext DOWNLOAD_INVALID_INPUT
            }

            // if we have an output stream that cant be resumed then we delete the entire file
            // and set up the stream again
            if (!items.isResumed && stream.startAt > 0) {
                fileStream.closeQuietly()
                stream.delete()
                metadata.setResumeLength(0)
                stream = setupStream(baseFile, name, folder, extension, false)
                fileStream = stream.open()
            }

            metadata.totalBytes = items.totalLength
            metadata.type = DownloadType.IsDownloading
            metadata.setDownloadFileInfoTemplate(
                DownloadedFileInfo(
                    totalBytes = metadata.approxTotalBytes,
                    relativePath = folder,
                    displayName = displayName,
                    basePath = basePath
                )
            )

            val currentMutex = Mutex()
            val current = (0 until items.size).iterator()

            val fileMutex = Mutex()
            // start to data
            val pendingData: HashMap<Long, LazyStreamDownloadResponse> =
                hashMapOf()

            val fileChecker = launch(Dispatchers.IO) {
                while (isActive) {
                    if (stream.exists) {
                        delay(5000)
                        continue
                    }
                    fileMutex.withLock {
                        metadata.type = DownloadType.IsStopped
                    }
                    break
                }
            }

            val jobs = (0 until parallelConnections).map {
                launch(Dispatchers.IO) {

                    // @downloadexplanation
                    // this may seem a bit complex but it more or less acts as a queue system
                    // imagine we do the downloading [0,3] and it response in the order 0,2,3,1
                    // file: [_,_,_,_] queue: [_,_,_,_] Initial condition
                    // file: [X,_,_,_] queue: [_,_,_,_] + added 0 directly to file
                    // file: [X,_,_,_] queue: [_,_,X,_] + added 2 to queue
                    // file: [X,_,_,_] queue: [_,_,X,X] + added 3 to queue
                    // file: [X,X,_,_] queue: [_,_,X,X] + added 1 directly to file
                    // file: [X,X,X,X] queue: [_,_,_,_] write the queue and remove from it

                    // note that this is a bit more complex compared to hsl as ever segment
                    // will return several bytearrays, and is therefore chained by the byte
                    // so every request has a front and back byte instead of an index
                    // this *requires* that no gap exist due because of resolve
                    val callback: (suspend CoroutineScope.(LazyStreamDownloadResponse) -> Unit) =
                        callback@{ response ->
                            if (!isActive) return@callback
                            fileMutex.withLock {
                                // wait until not paused
                                while (metadata.type == DownloadType.IsPaused) delay(100)
                                // if stopped then throw
                                if (metadata.type == DownloadType.IsStopped || metadata.type == DownloadType.IsFailed) {
                                    this.cancel()
                                    return@callback
                                }

                                val responseSize = response.size
                                metadata.addBytes(response.size)

                                if (response.startByte == metadata.bytesWritten) {
                                    // if we are first in the queue then write it directly
                                    fileStream.write(
                                        response.bytes,
                                        0,
                                        responseSize.toInt()
                                    )
                                    metadata.addBytesWritten(responseSize)
                                } else {
                                    // otherwise append to queue, we need to clone the bytes as they will be overridden otherwise
                                    pendingData[response.startByte] =
                                        response.copy(bytes = response.bytes.clone())
                                }

                                while (true) {
                                    // remove the current queue start, so no possibility of
                                    // while(true) { continue } in case size = 0, and removed extra
                                    // garbage
                                    val pending = pendingData.remove(metadata.bytesWritten) ?: break

                                    val size = pending.size

                                    fileStream.write(
                                        pending.bytes,
                                        0,
                                        size.toInt()
                                    )
                                    metadata.addBytesWritten(size)
                                }
                            }
                        }

                    // this will take up the first available job and resolve
                    while (true) {
                        if (!isActive) return@launch

                        var isTooFarAhead = false
                        fileMutex.withLock {
                            if (metadata.type == DownloadType.IsStopped
                                || metadata.type == DownloadType.IsFailed
                            ) return@launch

                            // Limit RAM usage by throttling if too much data is downloaded but not yet written to disk
                            // 50MB limit
                            if (metadata.bytesDownloaded - metadata.bytesWritten > 50_000_000) {
                                isTooFarAhead = true
                            }
                        }

                        if (isTooFarAhead) {
                            delay(500)
                            continue
                        }

                        // mutex just in case, we never want this to fail due to multithreading
                        val index = currentMutex.withLock {
                            if (!current.hasNext()) return@launch
                            current.nextInt()
                        }

                        // in case something has gone wrong set to failed if the fail is not caused by
                        // user cancellation
                        if (!items.resolveSafe(index, callback = callback)) {
                            fileMutex.withLock {
                                if (metadata.type != DownloadType.IsStopped) {
                                    metadata.type = DownloadType.IsFailed
                                }
                            }
                            return@launch
                        }
                    }
                }
            }

            // fast stop as the jobs may be in a slow request
            metadata.setOnStop {
                jobs.cancel()
            }

            jobs.join()
            fileChecker.cancel()

            // jobs are finished so we don't want to stop them anymore
            metadata.removeStopListener()
            if (!stream.exists) metadata.type = DownloadType.IsStopped

            if (metadata.type == DownloadType.IsFailed) {
                return@withContext metadata.failedStatus()
            }

            if (metadata.type == DownloadType.IsStopped) {
                // we need to close before delete
                fileStream.closeQuietly()
                metadata.onDelete()
                stream.delete()
                return@withContext DOWNLOAD_STOPPED
            }

            // in case the head request lies about content-size,
            // then we don't want shit output
            if (metadata.bytesDownloaded < minimumSize) {
                // we need to close before delete
                fileStream.closeQuietly()
                metadata.onDelete()
                stream.delete()
                return@withContext DOWNLOAD_INVALID_INPUT
            }

            // Exact size (video): the last chunk used to report success even when
            // the server ended the stream short of the advertised length, so a
            // truncated file could be marked IsDone and later fail in the player
            // with ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED (3003) — or worse,
            // die mid-playback when the moov box sits at the end. Fail instead
            // of completing; the file is kept so a resume fetches the missing tail.
            val expectedBytes = items.totalLength
            if (validateContent && expectedBytes != null && metadata.bytesWritten != expectedBytes) {
                Log.e(
                    TAG,
                    "downloadThing: size mismatch wrote=${metadata.bytesWritten} expected=$expectedBytes — failing for resume"
                )
                fileStream.closeQuietly()
                metadata.type = DownloadType.IsFailed
                return@withContext metadata.failedStatus()
            }

            // Content validation: a full-size file can still start with garbage
            // (error-page bytes at chunk 0). ExoPlayer cannot sniff it and fails
            // with ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED (3003).
            if (validateContent) {
                fileStream.closeQuietly()
                val head = MediaFileSniffer.readHead(stream.file)
                if (!MediaFileSniffer.looksLikePlayableMedia(stream.file)) {
                    Log.e(TAG, "downloadThing: rejecting non-media file, first bytes: ${MediaFileSniffer.headToHex(head)}")
                    metadata.onDelete()
                    stream.delete()
                    return@withContext DOWNLOAD_INVALID_INPUT
                }
            }

            // Normalize the recorded total to the exact bytes on disk before the
            // final event — a HEAD that lied about content-length (or a resumed
            // range response) otherwise leaves the completed file at <100% in
            // the downloads list and starves the IsDone icon.
            metadata.totalBytes = metadata.bytesWritten
            metadata.type = DownloadType.IsDone
            return@withContext DOWNLOAD_SUCCESS
        } catch (e: IOException) {
            // some sort of IO error, this should not happened
            // we just rethrow it
            logError(e)
            throw e
        } catch (t: Throwable) {
            // some sort of network error, will error
            logError(t)
            // note that when failing we don't want to delete the file,
            // only user interaction has that power
            metadata.type = DownloadType.IsFailed
            return@withContext metadata.failedStatus()
        } finally {
            fileStream?.closeQuietly()
            //requestStream?.closeQuietly()
            metadata.close()
        }
    }

    private suspend fun downloadHLS(
        context: Context,
        link: ExtractorLink,
        name: String,
        folder: String,
        parentId: Int?,
        startIndex: Int?,
        createNotificationCallback: (CreateNotificationMetadata) -> Unit,
        parallelConnections: Int = 3
    ): DownloadStatus = withContext(Dispatchers.IO) {
        if (parallelConnections < 1) return@withContext DOWNLOAD_INVALID_INPUT

        val metadata = DownloadMetaData(
            createNotificationCallback = createNotificationCallback,
            id = parentId,
            linkHash = link.url.hashCode(),
            isHLS = true
        )
        var fileStream: OutputStream? = null
        try {
            val extension = "mp4"

            // the start .ts index
            var startAt = startIndex ?: 0

            // set up the file data
            val (baseFile, basePath) = context.getBasePath()
            if (baseFile == null) return@withContext DOWNLOAD_BAD_CONFIG

            val displayName = getDisplayName(name, extension)
            android.util.Log.d("DownloadTest", "downloadHLS - About to call setupStream")
            val stream =
                setupStream(baseFile, name, folder, extension, startAt > 0)
            android.util.Log.d("DownloadTest", "downloadHLS - setupStream returned successfully")

            if (!stream.resume) startAt = 0
            android.util.Log.d("DownloadTest", "downloadHLS - About to open stream")

            // Retry stream opening to handle timing issues
            val maxStreamRetries = getMaxStreamRetries(context)
            android.util.Log.d("DownloadTest", "[DOWNLOAD_RETRY_CONFIG] maxStreamRetries: $maxStreamRetries")
            for (retry in 0 until maxStreamRetries) {
                try {
                    fileStream = stream.open()
                    android.util.Log.d("DownloadTest", "downloadHLS - Stream opened successfully on attempt ${retry + 1}")
                    break
                } catch (e: Throwable) {
                    android.util.Log.d("DownloadTest", "downloadHLS - Stream opening failed on attempt ${retry + 1}: ${e.message}")
                    if (retry < maxStreamRetries - 1) {
                        android.util.Log.d("DownloadTest", "downloadHLS - Retrying stream opening after delay...")
                        delay(300)
                    } else {
                        throw e
                    }
                }
            }

            // fileStream is guaranteed to be non-null here (or exception was thrown above)
            fileStream!!

            // push the metadata
            metadata.setResumeLength(stream.startAt)
            metadata.hlsProgress = startAt
            metadata.hlsWrittenProgress = startAt
            metadata.type = DownloadType.IsPending
            android.util.Log.d("DownloadTest", "downloadHLS - Metadata set, about to fetch M3U8")
            metadata.setDownloadFileInfoTemplate(
                DownloadedFileInfo(
                    totalBytes = 0,
                    relativePath = folder,
                    displayName = displayName,
                    basePath = basePath
                )
            )

            // do the initial get request to fetch the segments
            android.util.Log.d("DownloadTest", "downloadHLS - About to fetch M3U8 stream")
            val m3u8 = M3u8Helper.M3u8Stream(
                link.url, link.quality, link.headers.appendAndDontOverride(
                    mapOf(
                        "user-agent" to USER_AGENT,
                    ) + if (link.referer.isNotBlank()) mapOf("referer" to link.referer) else emptyMap()
                )
            )
            android.util.Log.d("DownloadTest", "downloadHLS - M3U8 stream fetched, about to parse segments")

            android.util.Log.d("DownloadTest", "downloadHLS - About to parse segments")

            // Retry M3U8 parsing locally to handle timing issues without triggering higher-level retry
            val maxParseRetries = getMaxParseRetries(context)
            android.util.Log.d("DownloadTest", "[DOWNLOAD_RETRY_CONFIG] maxParseRetries: $maxParseRetries")
            var items: M3u8Helper2.LazyHlsDownloadData? = null
            var parseException: Throwable? = null

            for (retry in 0 until maxParseRetries) {
                try {
                    items = M3u8Helper2.hslLazy(m3u8, selectBest = true, requireAudio = true)
                    android.util.Log.d("DownloadTest", "downloadHLS - Segments parsed successfully on attempt ${retry + 1}, total: ${items.size}")
                    parseException = null
                    break
                } catch (e: Throwable) {
                    android.util.Log.d("DownloadTest", "downloadHLS - M3U8 parsing failed on attempt ${retry + 1}: ${e.message}")
                    parseException = e

                    // Classify exception to determine if retry is worthwhile
                    val isPermanentError = when (e) {
                        is IllegalStateException -> {
                            // Permanent parsing errors - no point retrying
                            e.message?.contains("must contains TS files") == true ||
                            e.message?.contains("empty") == true ||
                            e.message?.contains("No TS") == true
                        }
                        else -> {
                            // Other errors might be transient (network, timing)
                            false
                        }
                    }

                    if (isPermanentError) {
                        android.util.Log.d("DownloadTest", "downloadHLS - Permanent parsing error detected, skipping retry to avoid wasting time")
                        break
                    }

                    if (retry < maxParseRetries - 1) {
                        android.util.Log.d("DownloadTest", "downloadHLS - Retrying M3U8 parsing after delay...")
                        delay(500) // Wait 500ms before retry
                    }
                }
            }

            // If all retries failed, throw the last exception to trigger higher-level retry
            if (items == null) {
                android.util.Log.d("DownloadTest", "downloadHLS - M3U8 parsing failed after $maxParseRetries attempts")

                // Add enhanced logging for diagnostics
                android.util.Log.d("DownloadTest", "downloadHLS - M3U8 URL: ${m3u8.streamUrl}")
                android.util.Log.d("DownloadTest", "downloadHLS - Exception: ${parseException?.javaClass?.simpleName}: ${parseException?.message}")

                throw parseException ?: IllegalStateException("M3U8 parsing failed with unknown error")
            }

            android.util.Log.d("DownloadTest", "downloadHLS - Segments parsed, total: ${items.size}")
            
            metadata.hlsTotal = items.size
            metadata.type = DownloadType.IsDownloading
            android.util.Log.d("DownloadTest", "downloadHLS - Metadata updated, starting download jobs")

            val currentMutex = Mutex()
            val current = (startAt until items.size).iterator()

            val fileMutex = Mutex()
            val pendingData: HashMap<Int, ByteArray> = hashMapOf()

            val fileChecker = launch(Dispatchers.IO) {
                while (isActive) {
                    if (stream.exists) {
                        delay(5000)
                        continue
                    }
                    fileMutex.withLock {
                        metadata.type = DownloadType.IsStopped
                    }
                    break
                }
            }

            // see @downloadexplanation for explanation of this download strategy,
            // this keeps all jobs working at all times,
            // does several connections in parallel instead of a regular for loop to improve
            // download speed
            val jobs = (0 until parallelConnections).map {
                launch(Dispatchers.IO) {
                    while (true) {
                        if (!isActive) return@launch

                        var isTooFarAhead = false
                        fileMutex.withLock {
                            if (metadata.type == DownloadType.IsStopped
                                || metadata.type == DownloadType.IsFailed
                            ) return@launch

                            // Limit RAM usage by throttling if too much data is downloaded but not yet written to disk
                            // 50MB limit
                            if (metadata.bytesDownloaded - metadata.bytesWritten > 50_000_000) {
                                isTooFarAhead = true
                            }
                        }

                        if (isTooFarAhead) {
                            delay(500)
                            continue
                        }

                        // mutex just in case, we never want this to fail due to multithreading
                        val index = currentMutex.withLock {
                            if (!current.hasNext()) return@launch
                            current.nextInt()
                        }

                        // in case something has gone wrong set to failed if the fail is not caused by
                        // user cancellation
                        val bytes = items.resolveLinkSafe(index) ?: run {
                            fileMutex.withLock {
                                if (metadata.type != DownloadType.IsStopped) {
                                    metadata.type = DownloadType.IsFailed
                                }
                            }
                            return@launch
                        }

                        fileMutex.withLock {
                            try {
                                // user pause
                                while (metadata.type == DownloadType.IsPaused) delay(100)
                                // if stopped then break to delete
                                if (metadata.type == DownloadType.IsStopped || metadata.type == DownloadType.IsFailed || !isActive) return@launch

                                val segmentLength = bytes.size.toLong()
                                // send notification, no matter the actual write order
                                metadata.addSegment(segmentLength)

                                // directly write the bytes if you are first
                                if (metadata.hlsWrittenProgress == index) {
                                    fileStream.write(bytes)

                                    metadata.addBytesWritten(segmentLength)
                                    metadata.setWrittenSegment(index)
                                } else {
                                    // no need to clone as there will be no modification of this bytearray
                                    pendingData[index] = bytes
                                }

                                // write the cached bytes submitted by other threads
                                while (true) {
                                    val cache =
                                        pendingData.remove(metadata.hlsWrittenProgress) ?: break
                                    val cacheLength = cache.size.toLong()

                                    fileStream.write(cache)

                                    metadata.addBytesWritten(cacheLength)
                                    metadata.setWrittenSegment(metadata.hlsWrittenProgress)
                                }
                            } catch (t: Throwable) {
                                // this is in case of write fail
                                logError(t)
                                if (metadata.type != DownloadType.IsStopped) {
                                    metadata.type = DownloadType.IsFailed
                                }
                            }
                        }
                    }
                }
            }

            // fast stop as the jobs may be in a slow request
            metadata.setOnStop {
                jobs.cancel()
            }

            jobs.join()
            fileChecker.cancel()

            metadata.removeStopListener()

            if (!stream.exists) metadata.type = DownloadType.IsStopped

            if (metadata.type == DownloadType.IsFailed) {
                return@withContext metadata.failedStatus()
            }

            if (metadata.type == DownloadType.IsStopped) {
                // we need to close before delete
                fileStream.closeQuietly()
                metadata.onDelete()
                stream.delete()
                return@withContext DOWNLOAD_STOPPED
            }

            // every counted segment byte must have reached the file exactly once:
            // a mismatch means the output has holes (or doubled bytes) even though
            // all jobs reported success — never mark that IsDone
            if (metadata.bytesDownloaded != metadata.bytesWritten || pendingData.isNotEmpty()) {
                Log.e(
                    TAG,
                    "downloadHLS: accounting mismatch downloaded=${metadata.bytesDownloaded} written=${metadata.bytesWritten} pending=${pendingData.size} — failing"
                )
                fileStream.closeQuietly()
                metadata.type = DownloadType.IsFailed
                return@withContext metadata.failedStatus()
            }

            // HLS output is concatenated MPEG-TS/fMP4 (saved as .mp4) — reject
            // anything that doesn't look like media (e.g. an error page fetched
            // for segment 0) instead of marking it IsDone.
            fileStream.closeQuietly()
            val head = MediaFileSniffer.readHead(stream.file)
            if (!MediaFileSniffer.looksLikePlayableMedia(stream.file)) {
                Log.e(TAG, "downloadHLS: rejecting non-media output, first bytes: ${MediaFileSniffer.headToHex(head)}")
                metadata.onDelete()
                stream.delete()
                return@withContext DOWNLOAD_INVALID_INPUT
            }

            // HLS totals are segment-count estimates that can drift above the
            // actual bytes — normalize to the exact file size so the downloads
            // list shows 100% and the completed icon appears.
            metadata.totalBytes = metadata.bytesWritten
            metadata.type = DownloadType.IsDone
            return@withContext DOWNLOAD_SUCCESS
        } catch (t: Throwable) {
            logError(t)
            metadata.type = DownloadType.IsFailed
            return@withContext metadata.failedStatus()
        } finally {
            fileStream?.closeQuietly()
            metadata.close()
        }
    }

    private fun getDisplayName(name: String, extension: String): String {
        return "$name.$extension"
    }

    private suspend fun downloadSingleEpisode(
        context: Context,
        source: String?,
        folder: String?,
        ep: DownloadEpisodeMetadata,
        link: ExtractorLink,
        notificationCallback: (Int, Notification) -> Unit,
        tryResume: Boolean = false,
    ): DownloadStatus {
        // no support for these file formats
        if (link.type == ExtractorLinkType.MAGNET || link.type == ExtractorLinkType.TORRENT || link.type == ExtractorLinkType.DASH) {
            return DOWNLOAD_INVALID_INPUT
        }

        val name = getFileName(context, ep)

        // Make sure this is cancelled when download is done or cancelled.
        val extractorJob = ioSafe {
            if (link.extractorData != null) {
                getApiFromNameNull(link.source)?.extractorVerifierJob(link.extractorData)
            }
        }

        val callback: (CreateNotificationMetadata) -> Unit = { meta ->
            main {
                createDownloadNotification(
                    context,
                    source,
                    link.name,
                    ep,
                    meta.type,
                    meta.bytesDownloaded,
                    meta.bytesTotal,
                    notificationCallback,
                    meta.hlsProgress,
                    meta.hlsTotal,
                    meta.bytesPerSecond
                )
            }
        }

        try {
            when (link.type) {
                ExtractorLinkType.M3U8 -> {
                    val startIndex = if (tryResume) {
                        context.getKey<DownloadedFileInfo>(
                            KEY_DOWNLOAD_INFO,
                            ep.id.toString(),
                            null
                        )?.extraInfo?.toIntOrNull()
                    } else null

                    return downloadHLS(
                        context,
                        link,
                        name,
                        folder ?: "",
                        ep.id,
                        startIndex,
                        callback, parallelConnections = maxConcurrentConnections(context)
                    )
                }

                ExtractorLinkType.VIDEO -> {
                    return downloadThing(
                        context,
                        link,
                        name,
                        folder ?: "",
                        "mp4",
                        tryResume,
                        ep.id,
                        callback,
                        parallelConnections = maxConcurrentConnections(context),
                        /** We require at least 10 MB video files */
                        minimumSize = (1 shl 20) * 10,
                        validateContent = true
                    )
                }

                else -> throw IllegalArgumentException("Unsupported download type")
            }
        } catch (_: Throwable) {
            return DOWNLOAD_FAILED
        } finally {
            extractorJob.cancel()
        }
    }


    fun getDownloadFileInfo(
        context: Context,
        id: Int,
    ): DownloadedFileInfoResult? {
        try {
            val info =
                context.getKey<DownloadedFileInfo>(KEY_DOWNLOAD_INFO, id.toString()) ?: return null
            
            // Check if extraInfo contains a content URI (for SAF files)
            val contentUri = info.extraInfo
            if (contentUri != null && contentUri.startsWith("content://")) {
                android.util.Log.d("LocalLibraryTest", "Using content URI from extraInfo: $contentUri")
                return DownloadedFileInfoResult(
                    -1, // fileLength is -1 for content URIs
                    info.totalBytes,
                    android.net.Uri.parse(contentUri)
                )
            }
            
            val file = info.toFile(context)

            // only delete the key if the file is not found
            if (file == null || file.exists() == false) {
                return null
            }

            return DownloadedFileInfoResult(
                file.lengthOrThrow(),
                info.totalBytes,
                file.uriOrThrow()
            )
        } catch (e: Exception) {
            logError(e)
            return null
        }
    }

    fun deleteFilesAndUpdateSettings(
        context: Context,
        ids: Set<Int>,
        scope: CoroutineScope,
        onComplete: (Set<Int>) -> Unit = {}
    ) {
        scope.launchSafe(Dispatchers.IO) {
            val deleteJobs = ids.map { id ->
                async {
                    id to deleteFileAndUpdateSettings(context, id)
                }
            }
            val results = deleteJobs.awaitAll()

            val (successfulResults, failedResults) = results.partition { it.second }
            val successfulIds = successfulResults.map { it.first }.toSet()

            if (failedResults.isNotEmpty()) {
                failedResults.forEach { (id, _) ->
                    // TODO show a toast if some failed?
                    Log.e("FileDeletion", "Failed to delete file with ID: $id")
                }
            } else {
                Log.i("FileDeletion", "All files deleted successfully")
            }

            onComplete.invoke(successfulIds)
        }
    }

    /** IDs currently being reset by cleanupDownload — guards delete ↔ cancel recursion. */
    private val resettingDownloads: MutableSet<Int> =
        java.util.concurrent.ConcurrentHashMap.newKeySet()

    /**
     * Deep cleanup/reset shared by delete, cancel, failure and failed-icon retry.
     * Deletes the partial/final file and matching subtitles, removes persisted
     * file info / resume keys / persisted status, stops any active/queued
     * instance, clears the episode cache and emits reset events so the UI and
     * queue return to a clean slate. Idempotent and safe to call recursively.
     *
     * @param cancelActive also cancel an active/queued download instance.
     * @return true when no file remains on disk for this id.
     */
    fun cleanupDownload(
        context: Context,
        id: Int,
        cancelActive: Boolean = true,
    ): Boolean {
        if (!resettingDownloads.add(id)) return false
        try {
            if (cancelActive) {
                DownloadQueueManager.cancelForCleanup(id)
            }
            // Tell any active DownloadMetaData to stop its workers.
            downloadEvent.invoke(id to DownloadActionType.Stop)

            // 1. Delete partial/final file + matching subtitles.
            val info = try {
                context.getKey<DownloadedFileInfo>(KEY_DOWNLOAD_INFO, id.toString())
            } catch (e: Exception) {
                logError(e)
                null
            }
            var fileClean = true
            if (info != null) {
                val file = try {
                    info.toFile(context)
                } catch (e: Exception) {
                    logError(e)
                    null
                }
                fileClean = try {
                    if (file == null) true
                    else file.delete() == true || file.exists() != true
                } catch (e: Exception) {
                    logError(e)
                    try {
                        file?.exists() != true
                    } catch (_: Exception) {
                        false
                    }
                }
                safe { deleteMatchingSubtitles(context, info) }
            }

            // 2. Remove every persisted key/status for this download.
            context.removeKey(KEY_DOWNLOAD_INFO, id.toString())
            context.removeKey(KEY_RESUME_PACKAGES, id.toString())
            context.removeKey(KEY_RESUME_IN_QUEUE, id.toString())
            context.removeKey("CONTENT_URI_$id")
            removeDownloadStatus(id, context)
            downloadStatus.remove(id)
            _currentDownloads.update { downloads -> downloads - id }

            // 3. Remove the cached episode (and header when no episodes remain)
            // so result/download lists cannot resurrect a stale row.
            removeCachedEpisode(context, id)

            // 4. Remove any lingering notification for this download.
            safe {
                NotificationManagerCompat.from(context)
                    .cancel(DOWNLOAD_NOTIFICATION_TAG, id)
            }

            // 5. Emit a clean-slate sequence last.
            downloadProgressEvent.invoke(Triple(id, 0, 0))
            downloadStatusEvent.invoke(id to DownloadType.IsStopped)
            downloadDeleteEvent.invoke(id)
            DownloadQueueManager.forceRefreshQueue()
            return fileClean
        } finally {
            resettingDownloads.remove(id)
        }
    }

    private fun removeCachedEpisode(context: Context, id: Int) {
        try {
            val idStr = id.toString()
            var parentId: Int? = null
            context.getKeys(DOWNLOAD_EPISODE_CACHE).forEach { key ->
                val matches = key == getFolderName(DOWNLOAD_EPISODE_CACHE, idStr) ||
                    key.endsWith("/$idStr")
                if (!matches) return@forEach
                context.getKey<DownloadObjects.DownloadEpisodeCached>(key)?.let { cached ->
                    parentId = cached.parentId
                } ?: run {
                    val prefix = "$DOWNLOAD_EPISODE_CACHE/"
                    if (key.startsWith(prefix)) {
                        key.removePrefix(prefix).substringBefore('/').toIntOrNull()?.let {
                            parentId = it
                        }
                    }
                }
                context.removeKey(key)
            }
            parentId?.let { pid ->
                val indexKey = "${EPISODE_PARENT_INDEX}_$pid"
                val current = context.getKey<Set<String>>(indexKey)
                if (current != null) {
                    val updated = current - idStr
                    if (updated.isEmpty()) context.removeKey(indexKey)
                    else setKey(indexKey, updated)
                }
                val stillHasEpisodes = context.getKeys(DOWNLOAD_EPISODE_CACHE).any { key ->
                    context.getKey<DownloadObjects.DownloadEpisodeCached>(key)?.parentId == pid
                }
                if (!stillHasEpisodes) {
                    context.removeKey(DOWNLOAD_HEADER_CACHE, pid.toString())
                }
            }
        } catch (e: Exception) {
            logError(e)
        }
    }

    private fun deleteFileAndUpdateSettings(context: Context, id: Int): Boolean {
        return cleanupDownload(context, id)
    }

    fun getDownloadResumePackage(context: Context, id: Int): DownloadResumePackage? {
        return context.getKey(KEY_RESUME_PACKAGES, id.toString())
    }

    fun getDownloadQueuePackage(context: Context, id: Int): DownloadQueueWrapper? {
        return context.getKey(KEY_RESUME_IN_QUEUE, id.toString())
    }

    fun getDownloadEpisodeMetadata(
        episode: ResultEpisode,
        titleName: String,
        apiName: String,
        currentPoster: String?,
        currentIsMovie: Boolean,
        tvType: TvType,
    ): DownloadEpisodeMetadata {
        return DownloadEpisodeMetadata(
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

    class EpisodeDownloadInstance(
        val context: Context,
        val downloadQueueWrapper: DownloadQueueWrapper
    ) {
        private val TAG = "EpisodeDownloadInstance"
        private var subtitleDownloadJob: Job? = null
        private var downloadJob: Job? = null
        private var linkLoadingJob: Job? = null

        /** isCompleted just means the download should not be retried.
         * It includes stopped by user AND completion of file download.
         * */
        var isCompleted = false
            set(value) {
                field = value
                if (value) {
                    removeKey(KEY_RESUME_IN_QUEUE, downloadQueueWrapper.id.toString())
                    // Do not emit events when completed as it may also trigger on cancellation.


                    // Force refresh the queue when completed.
                    // May lead to some redundant calls, but ensures that the queue is always up to date.
                    DownloadQueueManager.forceRefreshQueue()
                }
            }

        /** Cancels all active jobs and sets instance to failed. */
        fun cancelDownload() {
            val cause = "Cancel call from cancelDownload"
            this.subtitleDownloadJob?.cancel(cause)
            this.linkLoadingJob?.cancel(cause)

            // Should not cancel the download job, it may need to clean up itself.
            // Better to send a status event using isStopped and let it cancel itself.
            isCancelled = true
        }

        // Run to cancel ongoing work, delete partial work and refresh queue
        private fun cleanup(status: DownloadType) {
            val id = downloadQueueWrapper.id
            Log.d(TAG, "Cleaning up download $id (status=$status)")

            // Cancel link-loading / subtitle jobs; active metadata is stopped by
            // the Stop event emitted from cleanupDownload.
            subtitleDownloadJob?.cancel()
            linkLoadingJob?.cancel()
            subtitleDownloadJob = null
            linkLoadingJob = null
            removeKey(KEY_RESUME_IN_QUEUE, id.toString())

            // Shared deep cleanup: partial file, subtitles, keys, persisted
            // status, caches and clean-slate UI/queue events.
            cleanupDownload(context, id, cancelActive = false)

            // Force refresh the queue when failed/cancelled.
            DownloadQueueManager.forceRefreshQueue()
        }

        var isCancelled = false
            set(value) {
                val oldField = field
                field = value

                // Clean up cancelled work, but only once (the first terminal flag
                // already ran the shared deep cleanup).
                if (value && !oldField && !isFailed) {
                    cleanup(DownloadType.IsStopped)
                }
            }


        /** This failure can be both downloader and user initiated.
         * Do not automatically retry in case of failure. */
        var isFailed = false
            set(value) {
                val oldField = field
                field = value

                // Clean up failed work, but only once (the first terminal flag
                // already ran the shared deep cleanup).
                if (value && !oldField && !isCancelled) {
                    cleanup(DownloadType.IsFailed)
                }
            }

        companion object {
            private fun displayNotification(context: Context, id: Int, notification: Notification) {
                safe {
                    if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED
                    ) return@safe

                    NotificationManagerCompat.from(context)
                        .notify(DOWNLOAD_NOTIFICATION_TAG, id, notification)
                }
            }
        }

        private suspend fun downloadFromResume(
            downloadResumePackage: DownloadResumePackage,
            notificationCallback: (Int, Notification) -> Unit,
        ) {
            val item = downloadResumePackage.item
            val id = item.ep.id
            if (currentDownloads.value.contains(id)) { // IF IT IS ALREADY DOWNLOADING, RESUME IT
                downloadEvent.invoke(id to DownloadActionType.Resume)
                return
            }

            _currentDownloads.update { downloads ->
                downloads + id
            }

            try {
                for (index in (downloadResumePackage.linkIndex ?: 0) until item.links.size) {
                    val link = item.links[index]
                    val resume = downloadResumePackage.linkIndex == index

                    setKey(
                        KEY_RESUME_PACKAGES,
                        id.toString(),
                        DownloadResumePackage(item, index)
                    )

                    var connectionResult =
                        downloadSingleEpisode(
                            context,
                            item.source,
                            item.folder,
                            item.ep,
                            link,
                            notificationCallback,
                            resume
                        )

                    // Use configurable retry count for subscription downloads
                    val maxRetries = com.lagradost.cloudstream3.utils.DataStoreHelper.subscriptionDownloadRetryCount.coerceIn(0, 10)
                    var retryCount = 0
                    
                    // Only retry if retrySame is true (not cancelled) and maxRetries > 0
                    while (connectionResult.retrySame && maxRetries > 0 && retryCount < maxRetries) {
                        android.util.Log.d(TAG, "[DOWNLOAD_RETRY] Retrying same link, attempt ${retryCount + 1}/$maxRetries for episode ${item.ep.id}")
                        connectionResult = downloadSingleEpisode(
                            context,
                            item.source,
                            item.folder,
                            item.ep,
                            link,
                            notificationCallback,
                            true
                        )
                        retryCount++
                    }

                    if (connectionResult.success) { // SUCCESS
                        isCompleted = true
                        break
                    } else if (!connectionResult.tryNext || index >= item.links.lastIndex) {
                        isFailed = true
                        break
                    }
                }
            } catch (e: Exception) {
                isFailed = true
                logError(e)
            } finally {
                isFailed = !isCompleted
                _currentDownloads.update { downloads ->
                    downloads - id
                }
            }
        }

        private suspend fun startDownload(
            info: DownloadItem?,
            pkg: DownloadResumePackage?
        ) {
            try {
                if (info != null) {
                    getDownloadResumePackage(context, info.ep.id)?.let { dpkg ->
                        downloadFromResume(dpkg) { id, notification ->
                            displayNotification(context, id, notification)
                        }
                    } ?: run {
                        if (info.links.isEmpty()) return
                        downloadFromResume(
                            DownloadResumePackage(info, null)
                        ) { id, notification ->
                            displayNotification(context, id, notification)
                        }
                    }
                } else if (pkg != null) {
                    downloadFromResume(pkg) { id, notification ->
                        displayNotification(context, id, notification)
                    }
                }
                return
            } catch (e: Exception) {
                isFailed = true
                logError(e)
                return
            }
        }

        private suspend fun downloadFromResume() {
            val resumePackage = downloadQueueWrapper.resumePackage ?: return
            downloadFromResume(resumePackage) { id, notification ->
                displayNotification(context, id, notification)
            }
        }

        fun startDownload() {
            Log.d(TAG, "Starting download ${downloadQueueWrapper.id}")
            setKey(KEY_RESUME_IN_QUEUE, downloadQueueWrapper.id.toString(), downloadQueueWrapper)

            ioSafe {
                if (downloadQueueWrapper.resumePackage != null) {
                    downloadFromResume()
                    // Load links if they are not already loaded
                } else if (downloadQueueWrapper.downloadItem != null && downloadQueueWrapper.downloadItem.links.isNullOrEmpty()) {
                    downloadEpisodeWithoutLinks()
                } else if (downloadQueueWrapper.downloadItem?.links != null) {
                    val item = downloadQueueWrapper.downloadItem
                    val allLinks = sortUrls(item.links.toSet())
                    // Same preferred-source ordering as the link-less queue path —
                    // sortUrls only orders by quality, so a direct first-click
                    // download used to ignore the user's preferred sources.
                    val preferredLinks = try {
                        DownloadPreferences.selectBestLinks(
                            context,
                            allLinks,
                            item.dubStatus
                        )
                    } catch (e: Exception) {
                        Log.e(TAG, "selectBestLinks failed", e)
                        emptyList()
                    }
                    if (preferredLinks.isEmpty()) {
                        Log.w(
                            TAG,
                            "No links matched download preferences for ${item.episode.id} (dubStatus=${item.dubStatus})"
                        )
                        isFailed = true
                        return@ioSafe
                    }
                    downloadEpisodeWithLinks(preferredLinks, item.subs)
                }
            }
        }

        private fun downloadEpisodeWithLinks(
            links: List<ExtractorLink>,
            subs: List<SubtitleData>?
        ) {
            val downloadItem = downloadQueueWrapper.downloadItem ?: return
            android.util.Log.d("DownloadTest", "downloadEpisodeWithLinks - Starting with ${links.size} links")
            android.util.Log.d("DownloadTest", "downloadEpisodeWithLinks - downloadItem.episode.id: ${downloadItem.episode.id}")
            android.util.Log.d("DownloadTest", "downloadEpisodeWithLinks - downloadItem.resultName: ${downloadItem.resultName}")
            android.util.Log.d("DownloadTest", "downloadEpisodeWithLinks - downloadItem.resultType: ${downloadItem.resultType}")
            android.util.Log.d("DownloadTest", "downloadEpisodeWithLinks - downloadItem.isMovie: ${downloadItem.isMovie}")
            
            try {
                // Prepare visual keys
                // Preserve existing cached header fields (totalSeasons, seasonMetadata,
                // swap data, trailers, recommendations, etc.) instead of overwriting
                val existingHeader = getKey<DownloadObjects.DownloadHeaderCached>(
                    DOWNLOAD_HEADER_CACHE, downloadItem.resultId.toString()
                )
                setKey(
                    DOWNLOAD_HEADER_CACHE,
                    downloadItem.resultId.toString(),
                    existingHeader?.copy(
                        apiName = downloadItem.apiName,
                        url = downloadItem.resultUrl,
                        type = downloadItem.resultType,
                        name = downloadItem.resultName,
                        poster = downloadItem.resultPoster,
                        cacheTime = System.currentTimeMillis(),
                        metadataOnlyMode = false
                    ) ?: DownloadObjects.DownloadHeaderCached(
                        apiName = downloadItem.apiName,
                        url = downloadItem.resultUrl,
                        type = downloadItem.resultType,
                        name = downloadItem.resultName,
                        poster = downloadItem.resultPoster,
                        plot = null,
                        score = null,
                        showStatus = null,
                        year = null,
                        episodeCount = null,
                        date = null,
                        actors = null,
                        id = downloadItem.resultId,
                        cacheTime = System.currentTimeMillis(),
                        metadataOnlyMode = false
                    )
                )
                val epCacheKey = getFolderName(
                    DOWNLOAD_EPISODE_CACHE,
                    downloadItem.resultId.toString()
                )
                val existingEpisode = getKey<DownloadObjects.DownloadEpisodeCached>(
                    epCacheKey, downloadItem.episode.id.toString()
                )
                setKey(
                    epCacheKey, // 3 deep folder for faster access
                    downloadItem.episode.id.toString(),
                    existingEpisode?.copy(
                        name = downloadItem.episode.name,
                        poster = downloadItem.episode.poster,
                        episode = downloadItem.episode.episode,
                        season = downloadItem.episode.season,
                        score = downloadItem.episode.score,
                        description = downloadItem.episode.description,
                        cacheTime = System.currentTimeMillis()
                    ) ?: DownloadObjects.DownloadEpisodeCached(
                        name = downloadItem.episode.name,
                        poster = downloadItem.episode.poster,
                        episode = downloadItem.episode.episode,
                        season = downloadItem.episode.season,
                        id = downloadItem.episode.id,
                        parentId = downloadItem.resultId,
                        score = downloadItem.episode.score,
                        description = downloadItem.episode.description,
                        date = null,
                        cacheTime = System.currentTimeMillis(),
                    )
                )

                android.util.Log.d("DownloadTest", "downloadEpisodeWithLinks - About to call getDownloadEpisodeMetadata")
                val meta =
                    getDownloadEpisodeMetadata(
                        downloadItem.episode,
                        downloadItem.resultName,
                        downloadItem.apiName,
                        downloadItem.resultPoster,
                        downloadItem.isMovie,
                        downloadItem.resultType
                    )
                android.util.Log.d("DownloadTest", "downloadEpisodeWithLinks - getDownloadEpisodeMetadata returned successfully")

                val folder =
                    getFolder(downloadItem.resultType, downloadItem.resultName)
                val src = "$DOWNLOAD_NAVIGATE_TO/${downloadItem.resultId}"

                // DOWNLOAD VIDEO
                val info = DownloadItem(src, folder, meta, links)

                this.downloadJob = ioSafe {
                    startDownload(info, null)
                }

                // 1. Checks if the lang should be downloaded
                // 2. Makes it into the download format
                // 3. Downloads it as a .vtt file
                this.subtitleDownloadJob = ioSafe {
                    try {
                        val downloadList = SubtitlesFragment.getDownloadSubsLanguageTagIETF()

                        val matchingSubs = subs?.filter { subtitle ->
                            // Resolve to a real IETF tag (languageCode first, then name)
                            // so unlabeled or mislabeled subs cannot slip through.
                            val tag = subtitle.getIETF_tag() ?: return@filter false
                            downloadList.any { langTagIETF ->
                                tag == langTagIETF ||
                                        tag.startsWith("$langTagIETF-") ||
                                        langTagIETF.startsWith("$tag-")
                            }
                        }?.distinctBy { it.name } ?: emptyList()

                        android.util.Log.d(
                            "EpisodeDownloadInstance",
                            "[SUB_DL] ${matchingSubs.size} subtitles match $downloadList: " +
                                    matchingSubs.joinToString { it.name }
                        )

                        matchingSubs
                            .map { ExtractorSubtitleLink(it.name, it.url, "", it.headers) }
                            .take(5) // download every variant of the language, capped at 5
                            .forEach { link ->
                                val fileName = getFileName(context, meta)
                                downloadSubtitle(context, link, fileName, folder)
                            }

                    } catch (_: CancellationException) {
                        val fileName = getFileName(context, meta)

                        val info = DownloadedFileInfo(
                            totalBytes = 0,
                            relativePath = folder,
                            displayName = fileName,
                            basePath = context.getBasePath().second
                        )

                        deleteMatchingSubtitles(context, info)
                    }
                }
            } catch (e: Exception) {
                // The work is only failed if the job did not get started
                if (this.downloadJob == null) {
                    isFailed = true
                }
                logError(e)
            }
        }

        private suspend fun downloadEpisodeWithoutLinks() {
            val downloadItem = downloadQueueWrapper.downloadItem ?: return

            Log.d(TAG, "downloadEpisodeWithoutLinks: Starting link loading for episode ${downloadItem.episode.id}")
            val generator = RepoLinkGenerator(listOf(downloadItem.episode), resultUrl = downloadItem.resultUrl)
            val currentLinks = mutableSetOf<ExtractorLink>()
            val currentSubs = mutableSetOf<SubtitleData>()
            val meta =
                getDownloadEpisodeMetadata(
                    downloadItem.episode,
                    downloadItem.resultName,
                    downloadItem.apiName,
                    downloadItem.resultPoster,
                    downloadItem.isMovie,
                    downloadItem.resultType
                )

            createDownloadNotification(
                context,
                downloadItem.apiName,
                txt(R.string.loading).asString(context),
                meta,
                DownloadType.IsPending,
                0,
                1,
                { _, _ -> },
                null,
                null,
                0
            )?.let { linkLoadingNotification ->
                displayNotification(context, downloadItem.episode.id, linkLoadingNotification)
            }

            linkLoadingJob = ioSafe {
                Log.d(TAG, "downloadEpisodeWithoutLinks: Starting RepoLinkGenerator.generateLinks")
                generator.generateLinks(
                    clearCache = false,
                    sourceTypes = LOADTYPE_INAPP_DOWNLOAD,
                    callback = {
                        it.first?.let { link ->
                            currentLinks.add(link)
                            Log.d(TAG, "downloadEpisodeWithoutLinks: Found link: ${link.url}")
                        }
                    },
                    subtitleCallback = { sub ->
                        currentSubs.add(sub)
                    })
            }

            // Wait for link loading completion
            linkLoadingJob?.join()
            Log.d(TAG, "downloadEpisodeWithoutLinks: Link loading job completed. isCancelled=${linkLoadingJob?.isCancelled}, links found=${currentLinks.size}")

            // Remove link loading notification
            NotificationManagerCompat.from(context)
                .cancel(DOWNLOAD_NOTIFICATION_TAG, downloadItem.episode.id)

            if (linkLoadingJob?.isCancelled == true) {
                // Same as if no links, but no toast.
                // Cancelled link loading is presumed to be user initiated
                Log.d(TAG, "downloadEpisodeWithoutLinks: Link loading was cancelled")
                isCancelled = true
                return
            } else if (currentLinks.isEmpty()) {
                Log.e(TAG, "downloadEpisodeWithoutLinks: No links found after link loading")
                main {
                    showToast(
                        R.string.no_links_found_toast,
                        Toast.LENGTH_SHORT
                    )
                }
                isFailed = true
                return
            } else {
                Log.d(TAG, "downloadEpisodeWithoutLinks: Found ${currentLinks.size} links, starting download")
                main {
                    showToast(
                        R.string.download_started,
                        Toast.LENGTH_SHORT
                    )
                }
            }

            // Profiles should always contain a download type
            val profile = QualityDataHelper.getProfiles().first {
                it.types.contains(
                    QualityDataHelper.QualityProfileType.Download
                )
            }

            // Use download preferences for link selection; empty means no tier
            // matched the preferred audio, so fail/skip instead of downloading
            // the wrong audio variant.
            val episodeDubStatus = downloadItem.dubStatus
            val preferredLinks = try {
                DownloadPreferences.selectBestLinks(
                    context,
                    currentLinks.toList(),
                    episodeDubStatus
                )
            } catch (e: Exception) {
                Log.e(TAG, "selectBestLinks failed", e)
                emptyList()
            }

            if (preferredLinks.isEmpty()) {
                Log.w(
                    TAG,
                    "selectBestLinks returned no links for episode ${downloadItem.episode.id} (dubStatus=$episodeDubStatus)"
                )
                main {
                    showToast(R.string.no_links_found_toast, Toast.LENGTH_SHORT)
                }
                isFailed = true
                return
            }

            Log.d(TAG, "downloadEpisodeWithoutLinks: Selected ${preferredLinks.size} links from ${currentLinks.size} total (dubStatus=$episodeDubStatus)")

            downloadEpisodeWithLinks(
                preferredLinks,
                sortSubs(currentSubs),
            )
        }
    }
}
