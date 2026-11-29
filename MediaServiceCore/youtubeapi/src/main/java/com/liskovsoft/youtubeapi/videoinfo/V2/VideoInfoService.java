package com.liskovsoft.youtubeapi.videoinfo.V2;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.youtubeapi.app.AppService;
import com.liskovsoft.youtubeapi.app.PoTokenGate;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;
import com.liskovsoft.youtubeapi.innertube.initialresponse.InitialResponseService;
import com.liskovsoft.youtubeapi.videoinfo.VideoInfoServiceBase;
import com.liskovsoft.youtubeapi.videoinfo.models.CaptionTrack;
import com.liskovsoft.youtubeapi.videoinfo.models.TranslationLanguage;
import com.liskovsoft.youtubeapi.videoinfo.models.VideoInfo;
import com.liskovsoft.youtubeapi.videoinfo.models.VideoInfoHls;
import com.liskovsoft.youtubeapi.videoinfo.models.VideoInfoReel;

import java.util.List;

import retrofit2.Call;

public class VideoInfoService extends VideoInfoServiceBase {
    private static final String TAG = VideoInfoService.class.getSimpleName();
    private static final AppClient IOS_CLIENT = AppClient.VISIONOS;
    private static final AppClient TV_CLIENT = AppClient.TV_DOWNGRADED;
    private static final AppClient WEB_CLIENT = AppClient.WEB_EMBED;
    private static VideoInfoService sInstance;
    private final VideoInfoApi mVideoInfoApi;
    // TODO: TV clients are broken because of recently introduced '-tcl' player variant (different nParam and nSignature)
    private final static AppClient[] CLIENT_LIST = {
            AppClient.TV, // Supports auth. Fixes "please sign in" bug! (the best for Premium users)
            AppClient.VISIONOS, // no url formats
            AppClient.TV_DOWNGRADED, // works with old UAs like old Cobalt and old Xbox (non-tcl players)
            AppClient.WEB, // Fix video clip blocked in current location
            AppClient.WEB_EMBED, // Restricted (18+) videos (not working)
            //AppClient.ANDROID_REEL, // doesn't require pot and cipher (hangs on all engines)
            AppClient.WEB_SAFARI,
            AppClient.IOS,
            AppClient.GEO, // Fix video clip blocked in current location
            AppClient.MWEB, // single audio language
            //AppClient.TV_LEGACY,
            //AppClient.TV_EMBED, // single audio language
            AppClient.ANDROID_VR, // doesn't require pot and cipher (often hangs?)
            //AppClient.TV_SIMPLY, // hangs?
            //AppClient.ANDROID_SDK_LESS, // doesn't require pot (hangs on Cronet!)
    };
    /**
     * Phone downloads: clients whose answers carry direct file links for the separate video and audio files (the TV
     * clients answer with SABR streaming only, which has no file to save).
     */
    private final static AppClient[] DOWNLOAD_CLIENT_LIST = {
            AppClient.VISIONOS,
            AppClient.ANDROID_VR,
    };
    @Nullable
    private AppClient mActualClient = null;
    @Nullable
    private AppClient mNextClient = null;
    private boolean mUseAuth;
    private List<TranslationLanguage> mCachedTranslationLanguages;
    private boolean mIsUnplayable;

    private VideoInfoService() {
        mVideoInfoApi = RetrofitHelper.create(VideoInfoApi.class);
    }

    /**
     * Phone: a missing storyboard (seek preview pictures) is fetched when the player asks for it, after the video has
     * started, instead of with one more request before the video can start.
     */
    private static boolean sDeferStoryboardFix;

    public static void setDeferStoryboardFix(boolean defer) {
        sDeferStoryboardFix = defer;
    }

    /** The storyboard spec from the iOS client (when the first answer had none); null if there's none either */
    public String getStoryboardSpec(String videoId) {
        if (videoId == null) {
            return null;
        }
        boolean oldUseAuth = mUseAuth;
        mUseAuth = false;
        try {
            VideoInfoHls videoInfoHls = getVideoInfoIOSHls(videoId, null);
            return videoInfoHls != null ? videoInfoHls.getStoryboardSpec() : null;
        } finally {
            mUseAuth = oldUseAuth;
        }
    }

    public static VideoInfoService instance() {
        if (sInstance == null) {
            sInstance = new VideoInfoService();
        }

        return sInstance;
    }

    public VideoInfo getVideoInfo(String videoId, String clickTrackingParams) {
        if (videoId == null) {
            return null;
        }

        AppService.instance().resetClientPlaybackNonce(); // history fix: unique value per each video info

        mUseAuth = true;

        VideoInfo result = firstPlayable(videoId, clickTrackingParams);

        if (result == null) {
            Log.e(TAG, "Can't get video info. videoId: %s", videoId);
            return null;
        }

        applyFixesIfNeeded(result, videoId, clickTrackingParams);

        transformFormats(result);

        persistRecentTypeIfNeeded(result);

        mIsUnplayable = result.isUnplayable();

        return result;
    }

    /**
     * Phone downloads: the formats of the first download client whose separate video and audio files come with links,
     * ready to fetch (signatures and n params applied). Never changes the client the player uses. Null when none has.
     */
    public VideoInfo getDownloadVideoInfo(String videoId) {
        if (videoId == null) {
            return null;
        }

        for (AppClient client : DOWNLOAD_CLIENT_LIST) {
            try {
                VideoInfo result = getVideoInfo(client, videoId, null);

                if (result == null || result.isUnplayable() || result.getAdaptiveFormats() == null || result.getAdaptiveFormats().isEmpty()) {
                    continue;
                }

                transformFormats(result);

                if (hasAdaptiveUrls(result)) {
                    return result;
                }
            } catch (Exception e) {
                Log.e(TAG, "Download formats from %s failed: %s", client, e.getMessage());
            }
        }

        return null;
    }

    /** The user agent the download client's file links expect */
    public static String getDownloadUserAgent(VideoInfo videoInfo) {
        AppClient client = videoInfo != null ? videoInfo.getClient() : null;
        return client != null ? client.getUserAgent() : AppClient.VISIONOS.getUserAgent();
    }

    private static boolean hasAdaptiveUrls(VideoInfo videoInfo) {
        for (com.liskovsoft.youtubeapi.videoinfo.models.formats.AdaptiveVideoFormat format : videoInfo.getAdaptiveFormats()) {
            if (format != null && format.getUrl() != null) {
                return true;
            }
        }

        return false;
    }

    public VideoInfo getAuthVideoInfo(String videoId, String clickTrackingParams) {
        if (videoId == null) {
            return null;
        }

        mUseAuth = true;

        // Only the TV client supports auth features
        return getVideoInfo(TV_CLIENT, videoId, clickTrackingParams);
    }

    private VideoInfo firstPlayable(String videoId, String clickTrackingParams) {
        VideoInfo result = firstInfoWith(videoId, clickTrackingParams, info -> !info.isUnplayable());

        return result != null ? result : firstInfoWith(videoId, clickTrackingParams, info -> info.getRegularFormats() != null);
    }

    private interface InfoTester {
        boolean test(VideoInfo info);
    }

    private VideoInfo firstInfoWith(String videoId, String clickTrackingParams, InfoTester infoTester) {
        final AppClient beginClient = getClient();
        AppClient nextClient = beginClient;

        do {
            VideoInfo result = getVideoInfoWithRentFix(nextClient, videoId, clickTrackingParams);

            if (result != null && infoTester.test(result)) {
                return result;
            }

            nextClient = Helpers.getNextValue(CLIENT_LIST, nextClient);
        } while (nextClient != beginClient);

        return null;
    }

    public boolean switchNextClient(boolean force) {
        // Try to reset pot cache for the last video
        if (!force && !mIsUnplayable && mActualClient != null && PoTokenGate.resetCache(mActualClient)) {
            return false;
        }

        // And last, try to switch the client
        switchNextClientInt();
        return mNextClient == CLIENT_LIST[0];
    }

    public void switchNextSubtitle() {
        CaptionTrack.sFormat = Helpers.getNextValue(CaptionTrack.CaptionFormat.values(), CaptionTrack.sFormat);
    }

    public void resetClient() {
        resetClientInt();
        PoTokenGate.resetCache();
    }

    public AppClient getClient() {
        return mNextClient != null ? mNextClient : CLIENT_LIST[0];
    }

    private void switchNextClientInt() {
        mNextClient = Helpers.getNextValue(CLIENT_LIST, mActualClient);
    }

    private VideoInfo getVideoInfoWithRentFix(AppClient client, String videoId, String clickTrackingParams) {
        VideoInfo result = getVideoInfo(client, videoId, clickTrackingParams);

        if (result != null && result.isRent()) {
            Log.e(TAG, "Found rent content. Show trailer instead...");
            result = getVideoInfo(client, result.getTrailerVideoId(), clickTrackingParams);
        }

        return result;
    }

    private VideoInfo getVideoInfo(AppClient client, String videoId, String clickTrackingParams) {
        VideoInfo result;

        if (client == AppClient.INITIAL) {
            result = InitialResponseService.getVideoInfo(videoId, client.isAuthSupported() && mUseAuth);
        } else {
            String videoInfoQuery = VideoInfoApiHelper.getVideoInfoQuery(client, videoId, clickTrackingParams);
            result = getVideoInfo(client, videoInfoQuery);
        }

        if (result != null) {
            result.setClient(client);
        }

        return result;
    }

    private VideoInfo getVideoInfo(AppClient client, String videoInfoQuery) {
        boolean auth = client.isAuthSupported() && mUseAuth;

        if (client.isReelClient()) {
            Call<VideoInfoReel> wrapper = mVideoInfoApi.getVideoInfoReel(videoInfoQuery, mAppService.getVisitorData(),
                    client.getUserAgent(), client.getInnerTubeName(), client.getClientVersion());
            return getVideoInfoReel(wrapper, auth);
        }

        Call<VideoInfo> wrapper = mVideoInfoApi.getVideoInfo(videoInfoQuery, mAppService.getVisitorData(),
                client.getUserAgent(), client.getInnerTubeName(), client.getClientVersion());
        return getVideoInfo(wrapper, auth);
    }

    private @Nullable VideoInfo getVideoInfo(Call<VideoInfo> wrapper, boolean auth) {
        VideoInfo videoInfo = RetrofitHelper.get(wrapper, auth);

        if (videoInfo == null) {
            return null;
        }

        videoInfo.setAuth(auth);

        return videoInfo;
    }

    private @Nullable VideoInfo getVideoInfoReel(Call<VideoInfoReel> wrapper, boolean auth) {
        VideoInfoReel videoInfo = RetrofitHelper.get(wrapper, auth);

        if (videoInfo == null || videoInfo.getVideoInfo() == null) {
            return null;
        }

        videoInfo.getVideoInfo().setAuth(auth);

        return videoInfo.getVideoInfo();
    }

    private VideoInfoHls getVideoInfoIOSHls(String videoId, String clickTrackingParams) {
        String videoInfoQuery = VideoInfoApiHelper.getVideoInfoQuery(IOS_CLIENT, videoId, clickTrackingParams);
        return getVideoInfoHls(IOS_CLIENT, videoInfoQuery);
    }

    private VideoInfoHls getVideoInfoHls(AppClient client, String videoInfoQuery) {
        Call<VideoInfoHls> wrapper = mVideoInfoApi.getVideoInfoHls(videoInfoQuery, mAppService.getVisitorData(),
                client.getUserAgent(), client.getInnerTubeName(), client.getClientVersion());

        return RetrofitHelper.get(wrapper, client.isAuthSupported() && mUseAuth);
    }

    private void applyFixesIfNeeded(VideoInfo result, String videoId, String clickTrackingParams) {
        if (result == null || result.isUnplayable()) {
            return;
        }

        boolean oldUseAuth = mUseAuth;

        boolean fixStoryboard = result.isStoryboardBroken() && !sDeferStoryboardFix;
        if (shouldObtainExtendedFormats(result) || fixStoryboard) {
            Log.d(TAG, "Enable high bitrate formats...");
            mUseAuth = false;
            VideoInfoHls videoInfoHls = getVideoInfoIOSHls(videoId, clickTrackingParams);
            if (videoInfoHls != null && shouldObtainExtendedFormats(result)) {
                result.setHlsManifestUrl(videoInfoHls.getHlsManifestUrl());
            }
            if (videoInfoHls != null && result.isStoryboardBroken()) { // also when deferred: it came for free
                result.setStoryboardSpec(videoInfoHls.getStoryboardSpec());
            }
        }

        // TV and others has a limited number of auto generated subtitles
        if (needMoreSubtitles(result)) {
            Log.d(TAG, "Enable full list of auto generated subtitles...");

            if (mCachedTranslationLanguages == null || mCachedTranslationLanguages.size() < 100) {
                mUseAuth = false;
                VideoInfo webInfo = null;
                try {
                    webInfo = getVideoInfo(AppClient.WEB_DUMMY, videoId, clickTrackingParams);
                } catch (Exception e) {
                    e.printStackTrace();
                }
                if (webInfo != null) {
                    mCachedTranslationLanguages = webInfo.getTranslationLanguages();
                }
            }

            if (mCachedTranslationLanguages != null) {
                result.setTranslationLanguages(mCachedTranslationLanguages);
            }
        }

        mUseAuth = oldUseAuth;
    }

    private void resetClientInt() {
        mNextClient = null;
        mActualClient = CLIENT_LIST[0];
        persistClient();
    }

    private void persistClient() {
        if (!GlobalPreferences.isInitialized()) {
            return;
        }

        getData().setClientType(mActualClient != null ? mActualClient.ordinal() : -1);
    }

    private void persistRecentTypeIfNeeded(VideoInfo videoInfo) {
        if (videoInfo == null || videoInfo.isUnplayable() || videoInfo.getClient() == mActualClient) {
            return;
        }

        mActualClient = videoInfo.getClient();
        persistClient();
    }

    private static boolean shouldObtainExtendedFormats(VideoInfo result) {
        return getData().isFormatEnabled(MediaServiceData.FORMATS_EXTENDED_HLS) && result.isExtendedHlsFormatsBroken();
    }

    private static boolean shouldUnlockMoreSubtitles(VideoInfo videoInfo) {
        return videoInfo != null && videoInfo.hasSubtitles() && getData().isMoreSubtitlesUnlocked();
    }

    private static boolean needMoreSubtitles(VideoInfo videoInfo) {
        return videoInfo != null && videoInfo.hasSubtitles() && (videoInfo.getTranslationLanguages() == null || videoInfo.getTranslationLanguages().size() < 100);
    }

    private static boolean isAuthSupported(AppClient client) {
        return client != null && client.isAuthSupported();
    }
}
