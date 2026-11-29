package com.liskovsoft.youtubeapi.service.internal

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.youtubeapi.app.AppService
import com.liskovsoft.youtubeapi.app.PoTokenGate
import com.liskovsoft.youtubeapi.app.ReloadPlaybackGate
import com.liskovsoft.youtubeapi.common.helpers.AppClient
import com.liskovsoft.youtubeapi.innertube.InnertubeService
import com.liskovsoft.youtubeapi.service.YouTubeSignInService
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaItemFormatInfo
import com.liskovsoft.youtubeapi.videoinfo.V2.VideoInfoService

internal object FormatInfoWrapper {
    private var mCachedFormatInfo: MediaItemFormatInfo? = null
    /** Phone: infos fetched ahead of time (the next Shorts), newest last; at most PRELOAD_SLOTS */
    private val mPreloaded = LinkedHashMap<String, MediaItemFormatInfo>()
    private const val PRELOAD_SLOTS = 4
    private var mTryInnertubeFirst: Boolean = false
    private val mInnertubeResult = object { var isUnplayable: Boolean = false; var client: AppClient? = null }
    private val mInnertubeProvider: (String, String?) -> MediaItemFormatInfo? =
        { videoId, clickTrackingParams ->
            getFormatInfoInnertube(videoId, clickTrackingParams).also {
                mInnertubeResult.isUnplayable = it?.isUnplayable ?: true
                mInnertubeResult.client = it?.clientInfo as? AppClient
                persistFormatInfoType(it)
            }
        }
    private val mLegacyProvider: (String, String?) -> MediaItemFormatInfo? =
        { videoId, clickTrackingParams -> getFormatInfoLegacy(videoId, clickTrackingParams) }
    private val lock = Any()

    @JvmStatic
    fun getFormatInfo(videoId: String?, clickTrackingParams: String?): MediaItemFormatInfo? {
        if (videoId == null)
            return null

        try {
            synchronized(lock) {
                takePreloadedFormatInfo(videoId)?.let {
                    // Same as a fresh info: its own nonce (history), then the usual cache
                    AppService.instance().resetClientPlaybackNonce()
                    setCachedFormatInfo(it, clickTrackingParams)
                    return it
                }

                return selectPlaybackFormatInfo(videoId, clickTrackingParams)
            }
        } finally {
            ReloadPlaybackGate.reset(videoId)
        }
    }

    /**
     * Fetches a video's info ahead of time (the phone's next Short), so opening it doesn't wait for the network.
     * The playing video isn't disturbed: its cached info and its playback nonce (watch history) stay as they are.
     */
    @JvmStatic
    fun preloadFormatInfo(videoId: String?): MediaItemFormatInfo? {
        if (videoId == null)
            return null

        synchronized(lock) {
            getCachedFormatInfo(videoId)?.let { return it }
            mPreloaded[videoId]?.takeIf { it.isCacheActual() }?.let { return it }

            val playing = mCachedFormatInfo
            AppService.instance().setKeepClientPlaybackNonce(true)
            try {
                mCachedFormatInfo = null
                return selectPlaybackFormatInfo(videoId, null)?.takeIf { !it.isUnplayable() }?.also {
                    mPreloaded.remove(videoId)
                    mPreloaded[videoId] = it
                    while (mPreloaded.size > PRELOAD_SLOTS)
                        mPreloaded.remove(mPreloaded.keys.first())
                }
            } catch (e: Exception) {
                // best effort: opened the usual way later
                return null
            } finally {
                AppService.instance().setKeepClientPlaybackNonce(false)
                mCachedFormatInfo = playing
            }
        }
    }

    private fun takePreloadedFormatInfo(videoId: String): MediaItemFormatInfo? {
        val preloaded = mPreloaded.remove(videoId) ?: return null

        return preloaded.takeIf { it.isCacheActual() }
    }

    @JvmStatic
    fun switchNextClient(force: Boolean) {
        if (mTryInnertubeFirst && !mInnertubeResult.isUnplayable) {
            if (!force && mInnertubeResult.client?.let { PoTokenGate.resetCache(it) } ?: false)
                return

            mTryInnertubeFirst = false
        } else {
            val endReached: Boolean = getVideoInfoService().switchNextClient(force)
            if (endReached)
                mTryInnertubeFirst = true
        }
    }

    @JvmStatic
    fun resetClient() {
        getVideoInfoService().resetClient()
    }

    @JvmStatic
    fun invalidateCache() {
        mCachedFormatInfo = null
        mPreloaded.clear()
    }

    @JvmStatic
    fun syncWithAuthInfoIfNeeded(formatInfo: MediaItemFormatInfo?) {
        if (formatInfo == null) {
            return
        }

        if (shouldBeSynced(formatInfo) && !formatInfo.isSynced()) {
            val videoInfo = getVideoInfoService().getAuthVideoInfo(formatInfo.getVideoId(), formatInfo.getClickTrackingParams())
            formatInfo.sync(YouTubeMediaItemFormatInfo.from(videoInfo))
        }

        if (shouldBeSynced(formatInfo)) { // still not synced
            throw IllegalStateException("Update history error: the format should be synced first")
        }
    }

    private fun shouldBeSynced(formatInfo: MediaItemFormatInfo): Boolean {
        return !formatInfo.isAuth() && !formatInfo.isUnplayable() && getSignInService().isSigned
    }

    private fun selectPlaybackFormatInfo(videoId: String, clickTrackingParams: String?): MediaItemFormatInfo? {
        var formatInfo = getPrimaryProvider()(videoId, clickTrackingParams)

        if (formatInfo != null && formatInfo.isUnplayable()) {
            formatInfo = getSecondaryProvider()(videoId, clickTrackingParams)
        }

        return formatInfo
    }

    private fun getPrimaryProvider(): (String, String?) -> MediaItemFormatInfo? {
        return if (mTryInnertubeFirst) mInnertubeProvider else mLegacyProvider
    }

    private fun getSecondaryProvider(): (String, String?) -> MediaItemFormatInfo? {
        return if (mTryInnertubeFirst) mLegacyProvider else mInnertubeProvider
    }

    private fun getFormatInfoInnertube(videoId: String, clickTrackingParams: String?): MediaItemFormatInfo? {
        //videoId = "K04WmBtVsOs"; // the testing video: Memories of Memories

        val cachedFormatInfo: MediaItemFormatInfo? = getCachedFormatInfo(videoId)

        if (cachedFormatInfo != null) {
            return cachedFormatInfo
        }

        checkSigned()

        AppService.instance().resetClientPlaybackNonce() // history fix: unique value per each video info

        val formatInfo = InnertubeService.createFormatInfo(videoId)

        setCachedFormatInfo(formatInfo, clickTrackingParams)

        return formatInfo
    }

    private fun getFormatInfoLegacy(videoId: String?, clickTrackingParams: String?): MediaItemFormatInfo? {
        val cachedFormatInfo = getCachedFormatInfo(videoId)

        if (cachedFormatInfo != null) {
            return cachedFormatInfo
        }

        checkSigned()

        val videoInfo = getVideoInfoService().getVideoInfo(videoId, clickTrackingParams)

        val formatInfo = YouTubeMediaItemFormatInfo.from(videoInfo)

        setCachedFormatInfo(formatInfo, clickTrackingParams)

        return formatInfo
    }

    private fun getCachedFormatInfo(videoId: String?): MediaItemFormatInfo? {
        return mCachedFormatInfo?.takeIf { videoId != null && it.getVideoId() == videoId && it.isCacheActual() }
    }

    private fun setCachedFormatInfo(formatInfo: MediaItemFormatInfo?, clickTrackingParams: String?) {
        if (formatInfo == null || formatInfo.isUnplayable()) {
            mCachedFormatInfo = null
            return
        }

        mCachedFormatInfo = formatInfo
        formatInfo.setClickTrackingParams(clickTrackingParams)
    }

    private fun persistFormatInfoType(formatInfo: MediaItemFormatInfo?) {
        if (!GlobalPreferences.isInitialized()) {
            return
        }

        val appClient = formatInfo?.clientInfo as? AppClient

        val ordinal = appClient?.ordinal ?: -1

        if (getData().clientType != ordinal)
            getData().clientType = ordinal
    }

    private fun checkSigned() {
        getSignInService().checkAuth()
    }

    private fun getSignInService(): YouTubeSignInService {
        return YouTubeSignInService.instance()
    }

    private fun getVideoInfoService(): VideoInfoService {
        return VideoInfoService.instance()
    }

    private fun getData(): MediaServiceData {
        return MediaServiceData.instance()
    }
}