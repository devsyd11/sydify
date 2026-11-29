package com.liskovsoft.smartyoutubetv2.tv.phone;


import com.liskovsoft.smartyoutubetv2.common.app.views.AddDeviceView;
import com.liskovsoft.smartyoutubetv2.common.app.views.AppDialogView;
import com.liskovsoft.smartyoutubetv2.common.app.views.BrowseView;
import com.liskovsoft.smartyoutubetv2.common.app.views.ChannelUploadsView;
import com.liskovsoft.smartyoutubetv2.common.app.views.ChannelView;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.app.views.SearchView;
import com.liskovsoft.smartyoutubetv2.common.app.views.SignInView;
import com.liskovsoft.smartyoutubetv2.common.app.views.ViewManager;
import com.liskovsoft.smartyoutubetv2.common.app.views.WebBrowserView;
import com.liskovsoft.smartyoutubetv2.tv.BuildConfig;
import com.liskovsoft.smartyoutubetv2.tv.ui.adddevice.AddDeviceActivity;
import com.liskovsoft.smartyoutubetv2.tv.ui.main.MainApplication;
import com.liskovsoft.smartyoutubetv2.tv.ui.webbrowser.WebBrowserActivity;

/**
 * Phone build entry point: same app, but home, search and channel screens use the phone UI.
 */
public class PhoneApplication extends MainApplication {
    @Override
    public void onCreate() {
        super.onCreate();
        CrashReport.install(this);
        PhoneUi.init(this);
        PhoneDebugLog.record(this); // the app's own log lines, kept across restarts for Settings > Share debug log
        PhoneChatSignInActivity.apply(this); // the live chat's website login, if one was made
        // Videos open faster: formats requested on tap, playback after 0.5 s of media, recommendations alongside
        com.liskovsoft.smartyoutubetv2.common.misc.FastStart.enable();
        // The music player plays a song's recording, not its music video (see PhoneMusic.streamFor)
        com.liskovsoft.smartyoutubetv2.common.misc.StreamRedirect.set(PhoneMusic::streamFor);
        // A missing seek preview strip is fetched once the video plays, not with one more request before it starts
        com.liskovsoft.youtubeapi.videoinfo.V2.VideoInfoService.setDeferStoryboardFix(true);
        setupPhoneViews();
        applyPhoneDefaults();
        // Updates come from this project's GitHub releases: a manual check opens the update screen. The automatic
        // check at start is done by Home (PhoneUpdater.checkInBackground), so SmartTube's own one does nothing here.
        com.liskovsoft.smartyoutubetv2.common.misc.AppUpdateHook.setHandler((context, forceCheck) -> {
            if (forceCheck) {
                PhoneUpdater.open(context);
            }
        });
    }

    private void applyPhoneDefaults() {
        // "Remote control" (this device as a cast target) is a TV feature the phone build doesn't carry. A backup made
        // on a TV can still have it switched on: off, so the player doesn't keep listening for a remote.
        com.liskovsoft.smartyoutubetv2.common.prefs.RemoteControlData remote =
                com.liskovsoft.smartyoutubetv2.common.prefs.RemoteControlData.instance(this);
        if (remote.isDeviceLinkEnabled()) {
            remote.enableDeviceLink(false);
        }

        // Sheets open below the video on phones, so never shrink the video aside for them (a TV layout feature: the TV
        // settings panel covers the right part of the screen)
        com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData tweaks =
                com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData.instance(this);
        if (!tweaks.isDontResizeVideoToFitDialogEnabled()) {
            tweaks.setDontResizeVideoToFitDialogEnabled(true);
        }
        // SmartTube's TV default: a new video decoder every time the picture moves to another surface (player to mini
        // player and back). The new decoder waits for the next key frame, so the picture froze for a moment while the
        // sound went on. Phones (Android 8+) switch the surface of the running decoder instead.
        if (tweaks.isSetOutputSurfaceWorkaroundEnabled()) {
            tweaks.setSetOutputSurfaceWorkaroundEnabled(false);
        }

        android.content.SharedPreferences prefs = getSharedPreferences("phone_defaults", MODE_PRIVATE);
        if (!prefs.getBoolean("background_playback_v1", false)) {
            com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData playerData =
                    com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData.instance(this);
            if (playerData.getBackgroundMode() == com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants.BACKGROUND_MODE_DEFAULT) {
                playerData.setBackgroundMode(com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants.BACKGROUND_MODE_SOUND);
            }
            prefs.edit().putBoolean("background_playback_v1", true).apply();
        }

        // Phones open videos in 1080p at most by default. SmartTube's TV default is 4K 60 fps on any device that can
        // decode it: every video then starts by downloading 4K pieces for a phone screen (slow, heavy on data).
        // Once: a quality picked in the player afterwards stays.
        if (prefs.getBoolean("background_pip_v1", false) && !prefs.getBoolean("background_pip_undone", false)) {
            // Build 92 switched Background playback from "sound only" to Android's floating window, which stuttered.
            // Back to sound only (Settings > General > Background playback still offers the floating window).
            com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData playerData =
                    com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData.instance(this);
            if (playerData.getBackgroundMode() == com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants.BACKGROUND_MODE_PIP) {
                playerData.setBackgroundMode(com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants.BACKGROUND_MODE_SOUND);
            }
            prefs.edit().putBoolean("background_pip_undone", true).apply();
        }

        {
            // SmartTube's "Picture in picture" background mode (set by builds 94 and 95) also opens the floating window
            // when the player closes (Back, the back swipe, the end of a video) and then opens Home inside it. The phone
            // keeps SmartTube on "sound only"; its own picture in picture (leaving the app with Home on a regular video)
            // is PhonePlaybackActivity.pipOnLeave, a switch in Settings.
            com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData playerData =
                    com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData.instance(this);
            if (playerData.getBackgroundMode() == com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants.BACKGROUND_MODE_PIP) {
                playerData.setBackgroundMode(com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants.BACKGROUND_MODE_SOUND);
            }
        }

        {
            // Build 95's Quality > Auto saved SmartTube's "default" video entry, which turns the video off (sound only,
            // a blank screen). Back to the phone's quality.
            com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData playerData =
                    com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData.instance(this);
            com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem video =
                    playerData.getFormat(com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem.TYPE_VIDEO);
            if (video != null && (video.isDefault() || video.getHeight() <= 0)) {
                playerData.setFormat(com.liskovsoft.sharedutils.helpers.DeviceHelpers.isVP9ResolutionSupported(1080)
                        ? com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem.VIDEO_FHD_VP9_60
                        : com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem.VIDEO_FHD_AVC_30);
            }
        }

        if (!prefs.getBoolean("phone_quality_v1", false)) {
            com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData playerData =
                    com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData.instance(this);
            com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem video =
                    playerData.getFormat(com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem.TYPE_VIDEO);
            if (video == null || video.getHeight() > 1080) {
                playerData.setFormat(com.liskovsoft.sharedutils.helpers.DeviceHelpers.isVP9ResolutionSupported(1080)
                        ? com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem.VIDEO_FHD_VP9_60
                        : com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem.VIDEO_FHD_AVC_30);
            }
            prefs.edit().putBoolean("phone_quality_v1", true).apply();
        }

        // No Notifications tab for now: hide the section again on builds that turned it on (SmartTube's default)
        if (!prefs.getBoolean("notifications_section_off_v2", false)) {
            com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarService sidebar =
                    com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarService.instance(this);
            if (sidebar != null) {
                sidebar.enableSection(com.liskovsoft.mediaserviceinterfaces.data.MediaGroup.TYPE_NOTIFICATIONS, false);
            }
            prefs.edit().putBoolean("notifications_section_off_v2", true).apply();
        }
    }

    /** The app's Home: SydTube's, or in Sydify (a music app alone) its Music screen */
    static Class<? extends android.app.Activity> home() {
        return BuildConfig.SYDIFY ? SydifyActivity.class : PhoneBrowseActivity.class;
    }

    private void setupPhoneViews() {
        ViewManager viewManager = ViewManager.instance(this);
        Class<? extends android.app.Activity> home = home(); // SydTube's Home, or Sydify's Music

        viewManager.setRoot(home);
        viewManager.register(BrowseView.class, home); // root, no parent
        viewManager.register(SearchView.class, PhoneSearchActivity.class, home);
        viewManager.register(ChannelView.class, PhoneChannelActivity.class, home);
        viewManager.register(ChannelUploadsView.class, PhoneChannelUploadsActivity.class, home);

        // Remaining TV screens now return to the phone home
        viewManager.register(PlaybackView.class, PhonePlaybackActivity.class, home);
        viewManager.register(AppDialogView.class, PhoneDialogActivity.class, home);
        viewManager.register(SignInView.class, PhoneSignInActivity.class, home);
        viewManager.register(AddDeviceView.class, AddDeviceActivity.class, home);
        viewManager.register(WebBrowserView.class, WebBrowserActivity.class, home);
        // Phone only screens: Back returns to the screen they were opened from (without a parent, opening one
        // cleared the back history and Back closed the app)
        viewManager.register(PhoneUpdateActivity.class, PhoneUpdateActivity.class, home);
        viewManager.register(PhoneDownloadsActivity.class, PhoneDownloadsActivity.class, home);
        viewManager.register(PhoneMomentsActivity.class, PhoneMomentsActivity.class, home);
        viewManager.register(PhoneSavedPlaylistsActivity.class, PhoneSavedPlaylistsActivity.class, home);
        viewManager.register(PhoneCustomizeActivity.class, PhoneCustomizeActivity.class, home);
        viewManager.register(PhoneWhatsNewActivity.class, PhoneWhatsNewActivity.class, home);
        viewManager.register(PhoneNotificationsActivity.class, PhoneNotificationsActivity.class, home);
        if (BuildConfig.SYDIFY) {
            viewManager.register(SydifyActivity.class, SydifyActivity.class); // the root
        } else {
            viewManager.register(SydifyActivity.class, SydifyActivity.class, home);
        }

        // Search, channels and sign in open on top of the screen in front, in the app's own task. Without this they
        // could open inside the picture-in-picture player's window.
        viewManager.setOpenInCallerTask(PhoneSearchActivity.class, PhoneChannelActivity.class,
                PhoneChannelUploadsActivity.class, PhoneSignInActivity.class, PhoneBrowseActivity.class,
                PhonePlaybackActivity.class, SydifyActivity.class);
        // One Home and one player in the task (both singleTop). While the mini player plays, Home comes to the front
        // without closing the player behind it; otherwise Home closes the screens above it, as before.
        // Every screen the app opens itself is marked "no user action": Android then doesn't treat it as the user leaving
        // the app, so the player's floating window (Android 12+ automatic entry) never opens on an in-app screen change
        int inApp = android.content.Intent.FLAG_ACTIVITY_NO_USER_ACTION;
        // A video tapped while the player floats in Android's window: the player opens it itself, so its window
        // expands with the new video (from the app's screen, a second player would open and the tap seemed to do nothing)
        PhoneShareSheet.install(); // every Share button: the YouTube app's share sheet
        viewManager.setCallerOverride(activityClass -> activityClass == PhonePlaybackActivity.class
                ? PhonePlaybackActivity.floatingPlayer() : null);
        viewManager.setLaunchFlags(activityClass -> {
            if (activityClass == PhonePlaybackActivity.class || activityClass == SydifyActivity.class) {
                // Music mode too: the player closing brings it back as it was (its pages, its scroll)
                return inApp | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP;
            }
            if (activityClass == PhoneBrowseActivity.class) {
                return inApp | (PhoneMiniPlayer.isActive() ? android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        : android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
            }
            return inApp;
        });
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override
            public void onActivityResumed(android.app.Activity activity) {
                lifecycle(activity, "resumed");
                sFront = new java.lang.ref.WeakReference<>(activity);
                if (android.os.Build.VERSION.SDK_INT < 24 || !activity.isInPictureInPictureMode()) {
                    viewManager.setCallerActivity(activity);
                }
            }

            @Override
            public void onActivityDestroyed(android.app.Activity activity) {
                lifecycle(activity, "destroyed");
                viewManager.clearCallerActivity(activity);
            }

            @Override
            public void onActivityPreCreated(android.app.Activity activity, android.os.Bundle state) {
                // Every screen's text in Roboto, as the YouTube app (before the screen inflates its layout)
                activity.getTheme().applyStyle(com.liskovsoft.smartyoutubetv2.tv.R.style.PhoneFont, true);
            }

            @Override
            public void onActivityCreated(android.app.Activity activity, android.os.Bundle state) {
                if (android.os.Build.VERSION.SDK_INT < 29) {
                    activity.getTheme().applyStyle(com.liskovsoft.smartyoutubetv2.tv.R.style.PhoneFont, true); // no "pre created" call before Android 10
                }
            }

            @Override
            public void onActivityStarted(android.app.Activity activity) {
                lifecycle(activity, "started");
                PhonePip.onVisibilityChanged(true);
                if (!(activity instanceof PhonePlaybackActivity)) {
                    PhonePip.onScreenStarted();
                }
            }

            @Override
            public void onActivityPaused(android.app.Activity activity) {
                lifecycle(activity, "paused");
            }

            @Override
            public void onActivityStopped(android.app.Activity activity) {
                lifecycle(activity, "stopped");
                PhonePip.onVisibilityChanged(false);
                if (!(activity instanceof PhonePlaybackActivity)) {
                    PhonePip.onScreenStopped(activity);
                }
            }

            @Override
            public void onActivitySaveInstanceState(android.app.Activity activity, android.os.Bundle state) {
            }
        });
    }
    private static java.lang.ref.WeakReference<android.app.Activity> sFront = new java.lang.ref.WeakReference<>(null);

    /** The screen last brought to the front (null once it's gone) */
    static android.app.Activity frontActivity() {
        android.app.Activity activity = sFront.get();
        return activity != null && !activity.isFinishing() && !activity.isDestroyed() ? activity : null;
    }

    /** Every screen's lifecycle, for the debug log (where the floating window and the mini player go wrong) */
    private static void lifecycle(android.app.Activity activity, String event) {
        boolean pip = android.os.Build.VERSION.SDK_INT >= 24 && activity.isInPictureInPictureMode();
        android.util.Log.d("PhonePip", activity.getClass().getSimpleName() + " " + event + " (task " + activity.getTaskId()
                + (pip ? ", floating" : "") + ")");
    }
}
