package com.lagradost.cloudstream3.utils.downloader

import android.content.Context
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.player.source_priority.QualityDataHelper

object DownloadPreferences {
    private const val TAG = "DownloadPreferences"

    data class DownloadPrefs(
        val preferredQuality: Int?,
        val preferredAudio: AudioPref,
        val preferredSources: List<String>,
    )

    enum class AudioPref {
        SUB, DUB, ANY
    }

    /** Audio variant declared by a link's name/metadata. */
    enum class AudioLinkType {
        DUB, SUB, MULTI, UNKNOWN
    }

    private val MULTI_AUDIO_REGEX =
        Regex("""\b(multi|dual)[\s._-]*audio\b""", RegexOption.IGNORE_CASE)
    private val MULTI_SUB_REGEX =
        Regex("""\bmulti[\s._-]*sub(?:bed|s)?\b""", RegexOption.IGNORE_CASE)
    private val SUB_DUB_COMBO_REGEX =
        Regex("""\b(sub|dub)(?:\s*[/&+_-]\s*|\s+)(dub|sub)\b""", RegexOption.IGNORE_CASE)
    private val DUB_WORD_REGEX =
        Regex("""\b(dub|dubbed|dubs)\b""", RegexOption.IGNORE_CASE)
    private val SUB_WORD_REGEX =
        Regex("""\b(sub|subbed|subs)\b""", RegexOption.IGNORE_CASE)

    fun getPreferences(context: Context): DownloadPrefs {
        val settingsManager = PreferenceManager.getDefaultSharedPreferences(context)
        val qualityKey = settingsManager.getString(
            context.getString(R.string.download_quality_pref_key),
            "best"
        )
        val audioKey = settingsManager.getString(
            context.getString(R.string.download_audio_pref_key),
            "any"
        )

        val preferredQuality = when (qualityKey) {
            "best" -> null
            else -> qualityKey?.toIntOrNull()
        }

        val preferredAudio = when (audioKey) {
            "sub" -> AudioPref.SUB
            "dub" -> AudioPref.DUB
            else -> AudioPref.ANY
        }

        val preferredSources = QualityDataHelper.getSelectedSources()

        return DownloadPrefs(preferredQuality, preferredAudio, preferredSources)
    }

    /**
     * Returns the target quality height to prefer for downloads.
     * null means "best available" (no preference filtering).
     */
    fun getPreferredQualityHeight(context: Context): Int? {
        return getPreferences(context).preferredQuality
    }

    /**
     * Returns the preferred audio type for downloads.
     */
    fun getPreferredAudio(context: Context): AudioPref {
        return getPreferences(context).preferredAudio
    }

    /**
     * Classifies audio purely from a link name using whole-token matching.
     * Multi/dual audio and sub/dub combos are MULTI; "multi sub" is SUB;
     * dubbed/subbed variants are recognised as their respective type.
     */
    fun classifyAudioName(linkName: String): AudioLinkType {
        if (MULTI_AUDIO_REGEX.containsMatchIn(linkName)) return AudioLinkType.MULTI
        if (SUB_DUB_COMBO_REGEX.containsMatchIn(linkName)) return AudioLinkType.MULTI
        if (MULTI_SUB_REGEX.containsMatchIn(linkName)) return AudioLinkType.SUB
        val hasDub = DUB_WORD_REGEX.containsMatchIn(linkName)
        val hasSub = SUB_WORD_REGEX.containsMatchIn(linkName)
        return when {
            hasDub && hasSub -> AudioLinkType.MULTI
            hasDub -> AudioLinkType.DUB
            hasSub -> AudioLinkType.SUB
            else -> AudioLinkType.UNKNOWN
        }
    }

    /**
     * Resolves a link's audio type. A name that declares audio is authoritative
     * for that link; otherwise the episode's dub status is used when known.
     */
    fun classifyAudio(
        link: com.lagradost.cloudstream3.utils.ExtractorLink,
        episodeDubStatus: DubStatus?
    ): AudioLinkType {
        val byName = classifyAudioName(link.name)
        if (byName != AudioLinkType.UNKNOWN) return byName
        return when (episodeDubStatus) {
            DubStatus.Dubbed -> AudioLinkType.DUB
            DubStatus.Subbed -> AudioLinkType.SUB
            else -> AudioLinkType.UNKNOWN
        }
    }

    private fun audioTiers(preferredAudio: AudioPref): List<AudioLinkType> =
        when (preferredAudio) {
            AudioPref.DUB -> listOf(AudioLinkType.DUB, AudioLinkType.MULTI, AudioLinkType.SUB)
            AudioPref.SUB -> listOf(AudioLinkType.SUB, AudioLinkType.MULTI, AudioLinkType.DUB)
            AudioPref.ANY -> emptyList()
        }

    /**
     * Returns true if the link belongs to one of the preference's fallback tiers.
     */
    fun matchesAudioPreference(
        link: com.lagradost.cloudstream3.utils.ExtractorLink,
        preferredAudio: AudioPref,
        episodeDubStatus: DubStatus?
    ): Boolean {
        if (preferredAudio == AudioPref.ANY) return true
        val type = classifyAudio(link, episodeDubStatus)
        return audioTiers(preferredAudio).contains(type)
    }

    /**
     * Filters and sorts links based on user download preferences.
     * Preferred sources are tried first (in the user's source-priority order),
     * followed by every other link as fallback. Quality is a cap semantics.
     * Audio is tiered: exact preference, then multi-audio, then the opposite
     * variant; no matching tier returns an empty list (callers treat that as
     * failure/skip instead of downloading the wrong audio).
     */
    fun selectBestLinks(
        context: Context,
        allLinks: List<com.lagradost.cloudstream3.utils.ExtractorLink>,
        episodeDubStatus: DubStatus?
    ): List<com.lagradost.cloudstream3.utils.ExtractorLink> {
        if (allLinks.isEmpty()) return emptyList()

        // Wrap preference reading in try-catch — a crash here should never prevent download
        val prefs = try {
            getPreferences(context)
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Failed to read download preferences, using all links", e)
            return allLinks.sortedByDescending { it.quality }
        }

        val preferredQuality = prefs.preferredQuality
        val preferredAudio = prefs.preferredAudio
        val preferredSources = prefs.preferredSources

        // Step 1: Audio tier filtering — exact preferred variant first, then
        // multi-audio, then the opposite variant. No tier matching means failure
        // (empty result) instead of blindly downloading the wrong audio.
        val audioMatched = if (preferredAudio == AudioPref.ANY) {
            allLinks
        } else {
            val classified = allLinks.map { it to classifyAudio(it, episodeDubStatus) }
            val tierLinks = audioTiers(preferredAudio).firstNotNullOfOrNull { tier ->
                classified.filter { it.second == tier }
                    .map { it.first }
                    .takeIf { it.isNotEmpty() }
            } ?: run {
                android.util.Log.w(
                    TAG,
                    "No links matched audio preference $preferredAudio (dubStatus=$episodeDubStatus)"
                )
                return emptyList()
            }
            tierLinks
        }

        // Step 2: Quality filtering — cap semantics, within the chosen tier.
        val ordered = if (preferredQuality == null) {
            audioMatched.sortedByDescending { it.quality }
        } else {
            val capped = audioMatched.filter { it.quality > 0 && it.quality <= preferredQuality }
            if (capped.isNotEmpty()) {
                capped.sortedByDescending { it.quality }
            } else {
                val known = audioMatched.filter { it.quality > 0 }
                if (known.isNotEmpty()) {
                    known.sortedByDescending { it.quality }
                } else {
                    audioMatched
                }
            }
        }

        // Step 3: Preferred sources first in the user's priority order; all
        // remaining links stay queued as fallback so a failed preferred link
        // does not abort the download.
        if (preferredSources.isEmpty()) return ordered

        fun sourcePriority(link: com.lagradost.cloudstream3.utils.ExtractorLink): Int {
            val index = preferredSources.indexOfFirst { pref ->
                link.source.contains(pref, ignoreCase = true) ||
                    link.name.contains(pref, ignoreCase = true)
            }
            return if (index < 0) Int.MAX_VALUE else index
        }

        return ordered.sortedBy(::sourcePriority)
    }
}
