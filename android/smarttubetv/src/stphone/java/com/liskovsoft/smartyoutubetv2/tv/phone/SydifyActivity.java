package com.liskovsoft.smartyoutubetv2.tv.phone;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.res.ResourcesCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Playlist;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.ChannelUploadsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.YTSignInPresenter;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.phone.SydifyMusic.Item;
import com.liskovsoft.smartyoutubetv2.tv.phone.SydifyMusic.Page;
import com.liskovsoft.smartyoutubetv2.tv.phone.SydifyMusic.Results;
import com.liskovsoft.smartyoutubetv2.tv.phone.SydifyMusic.Shelf;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

import io.reactivex.disposables.Disposable;

/**
 * Music mode (Sydify): SydTube as a music app, in the style of Spotify. Only YouTube Music: Home (its shelves),
 * Search (songs, artists, albums, playlists) and Your Library (liked songs, playlists, albums, artists, downloads), with
 * the pages of albums, artists and playlists. No videos, Shorts or channels.
 *
 * Songs play in SydTube's own music player (lyrics, Up next, background play, the lock screen's controls); minimized,
 * it's the music pill above the tabs. One screen with a stack of pages per tab, so Back goes back within the tab and
 * the player always comes back to where it was opened.
 *
 * Turned on from SydTube's top bar (the headphones) or the app shortcut; while it's on, the app opens in it.
 */
public class SydifyActivity extends PhoneActivity {
    private static final String PREFS = "sydify";
    private static final String KEY_ON = "music_mode";
    private static final String KEY_RECENT = "recent_searches";
    static final String EXTRA_TAB = "sydify_tab";

    private static final int TAB_HOME = 0;
    private static final int TAB_SEARCH = 1;
    private static final int TAB_LIBRARY = 2;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private FrameLayout mContent;
    private LinearLayout mTabBar;
    private final View[] mTabs = new View[3];
    @SuppressWarnings("unchecked")
    private final Deque<Screen>[] mStacks = new Deque[]{new ArrayDeque<>(), new ArrayDeque<>(), new ArrayDeque<>()};
    private int mTab = TAB_HOME;
    private int mTopInset;
    private int mBottomInset;
    private float mD;
    private Typeface mDisplay;
    private Typeface mRegular;
    private Typeface mSemi;

    // Sydify's colors, as the desktop app (sydify/src/renderer/styles.css): ink ground, mint accent. Always dark.
    static final int BG = 0xFF0B0D14;
    static final int CHROME = 0xFF07080D;
    static final int PANEL = 0xFF11141D;
    static final int CARD = 0xFF1A1E2B;
    static final int SURFACE2 = 0xFF1E2331;
    static final int LINE = 0xFF2A3042;
    static final int MINT = 0xFF3DDBB4;
    static final int MINT_HI = 0xFF7BEACD;
    static final int INK = 0xFF04221B;
    static final int MINT_DIM = 0xFF1E3A35;
    static final int TEXT = 0xFFF2F4F8;
    static final int TEXT2 = 0xFFA3ABBD;
    static final int TEXT3 = 0xFF6B7386;
    private final RecyclerView.RecycledViewPool mCardPool = new RecyclerView.RecycledViewPool();

    // region Music mode on/off

    private static java.lang.ref.WeakReference<SydifyActivity> sAlive = new java.lang.ref.WeakReference<>(null);

    /** Music mode's screen exists (in front or behind the player) */
    static boolean isAlive() {
        SydifyActivity a = sAlive.get();
        return a != null && !a.isFinishing() && !a.isDestroyed();
    }

    static boolean isOn(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, false);
    }

    static void setOn(Context context, boolean on) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply();
    }

    /** Into Music mode, from SydTube */
    static void open(Context context) {
        setOn(context, true);
        Intent intent = new Intent(context, SydifyActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        context.startActivity(intent);
    }

    /** Back to SydTube: Music mode off, its Home in front */
    private void leave() {
        setOn(this, false);
        finishReally();
    }

    // endregion

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sAlive = new java.lang.ref.WeakReference<>(this);
        mD = getResources().getDisplayMetrics().density;
        // Sydify's type: Space Grotesk for titles, Inter for the rest (as the desktop app)
        mDisplay = font(R.font.sydify_grotesk_bold, Typeface.DEFAULT_BOLD);
        mRegular = font(R.font.sydify_inter_regular, Typeface.DEFAULT);
        mSemi = font(R.font.sydify_inter_semibold, Typeface.DEFAULT_BOLD);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(color(R.color.phone_bg));
        mContent = new FrameLayout(this);
        root.addView(mContent, match());
        mTabBar = buildTabBar();
        root.addView(mTabBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        setContentView(root);

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            mTopInset = insets.getSystemWindowInsetTop();
            mBottomInset = insets.getSystemWindowInsetBottom();
            v.setPadding(insets.getSystemWindowInsetLeft(), 0, insets.getSystemWindowInsetRight(), 0);
            mTabBar.setPadding(0, dp(6), 0, mBottomInset + dp(4));
            for (Deque<Screen> stack : mStacks) {
                for (Screen s : stack) {
                    s.applyInsets();
                }
            }
            return insets.consumeSystemWindowInsets();
        });
        root.requestApplyInsets();

        setOn(this, true);
        mStacks[TAB_HOME].push(new HomeScreen());
        mStacks[TAB_SEARCH].push(new SearchScreen());
        mStacks[TAB_LIBRARY].push(new LibraryScreen());
        selectTab(tabOf(getIntent()));
        askNotificationPermission();
    }

    /** The tab an intent asks for: a number, or its text (the icon's shortcuts give text) */
    private static int tabOf(Intent intent) {
        if (intent == null || !intent.hasExtra(EXTRA_TAB)) return TAB_HOME;
        Object v = intent.getExtras() != null ? intent.getExtras().get(EXTRA_TAB) : null;
        if (v instanceof Integer) return (Integer) v;
        try {
            return v != null ? Integer.parseInt(v.toString()) : TAB_HOME;
        } catch (NumberFormatException e) {
            return TAB_HOME;
        }
    }

    /** Android 13+: the playing song's controls in the notification shade and the lock screen need it (asked once) */
    private void askNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT < 33
                || checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return;
        }
        SharedPreferences prefs = getSharedPreferences("phone_defaults", MODE_PRIVATE);
        if (!prefs.getBoolean("asked_notifications", false)) {
            prefs.edit().putBoolean("asked_notifications", true).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 4712);
        }
    }

    private Typeface font(int res, Typeface fallback) {
        try {
            Typeface t = ResourcesCompat.getFont(this, res);
            return t != null ? t : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    /** Light status and navigation bar icons on Sydify's ink, also when SydTube is in its light appearance */
    @SuppressWarnings("deprecation")
    private void darkBars() {
        android.view.Window w = getWindow();
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                c.setSystemBarsAppearance(0, android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        } else {
            View d = w.getDecorView();
            d.setSystemUiVisibility(d.getSystemUiVisibility() & ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR));
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) darkBars();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && intent.hasExtra(EXTRA_TAB)) {
            selectTab(tabOf(intent));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        darkBars();
        Screen top = mStacks[mTab].peek();
        if (top != null) {
            top.adapter.notifyDataSetChanged(); // the song playing now is lit up
        }
        mHandler.removeCallbacks(mBigPlayTick);
        mHandler.post(mBigPlayTick);
        PhoneUpdater.checkInBackground(this); // a new Sydify: its card, at most every few hours
    }

    @Override
    protected void onPause() {
        mHandler.removeCallbacks(mBigPlayTick);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (sAlive.get() == this) sAlive.clear();
        mHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    protected int miniPlayerBottomOffset() {
        return dp(64) + mBottomInset;
    }

    @Override
    protected boolean hasPendingActions() {
        return false;
    }

    @Override
    protected void onListScrollEnd(Video lastVideo) {
    }

    @Override
    public void onBackPressed() {
        Deque<Screen> stack = mStacks[mTab];
        if (stack.size() > 1) {
            pop();
        } else if (mTab == TAB_SEARCH && ((SearchScreen) stack.peek()).clearQuery()) {
            // the search words go first
        } else if (mTab != TAB_HOME) {
            selectTab(TAB_HOME);
        } else {
            moveTaskToBack(true); // Music mode is the app: Back on Home leaves it, as in Spotify
        }
    }

    // region Tabs and pages

    private LinearLayout buildTabBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        // The desktop player bar's chrome, a hairline above it
        android.graphics.drawable.LayerDrawable chrome = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                new android.graphics.drawable.ColorDrawable(SURFACE2), new android.graphics.drawable.ColorDrawable(withAlpha(CHROME, 0.97f))});
        chrome.setLayerInset(1, 0, Math.max(1, dp(1)), 0, 0);
        bar.setBackground(chrome);
        int[] icons = {R.drawable.ic_phone_tab_home, R.drawable.ic_phone_search, R.drawable.ic_phone_library};
        int[] labels = {R.string.sydify_tab_home, R.string.sydify_tab_search, R.string.sydify_tab_library};
        for (int i = 0; i < 3; i++) {
            LinearLayout tab = new LinearLayout(this);
            tab.setOrientation(LinearLayout.VERTICAL);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(0, dp(8), 0, dp(2));
            ImageView icon = new ImageView(this);
            icon.setImageResource(icons[i]);
            tab.addView(icon, new LinearLayout.LayoutParams(dp(26), dp(26)));
            TextView label = text(getString(labels[i]), 11, false);
            label.setPadding(0, dp(3), 0, 0);
            label.setGravity(Gravity.CENTER_HORIZONTAL);
            tab.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            int index = i;
            tab.setOnClickListener(v -> {
                if (mTab == index) {
                    popToRoot(index);
                } else {
                    selectTab(index);
                }
            });
            tab.setBackground(ripple(false));
            mTabs[i] = tab;
            bar.addView(tab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        return bar;
    }

    private void selectTab(int tab) {
        if (tab < 0 || tab > 2) {
            tab = TAB_HOME;
        }
        Screen old = mStacks[mTab].peek();
        if (old != null) {
            old.hide();
        }
        mTab = tab;
        for (int i = 0; i < 3; i++) {
            LinearLayout t = (LinearLayout) mTabs[i];
            boolean on = i == tab;
            int c = on ? MINT : TEXT2;
            ((ImageView) t.getChildAt(0)).setImageTintList(ColorStateList.valueOf(c));
            if (i == TAB_HOME) {
                ((ImageView) t.getChildAt(0)).setImageResource(on ? R.drawable.ic_phone_tab_home_on : R.drawable.ic_phone_tab_home);
            }
            TextView label = (TextView) t.getChildAt(1);
            label.setTextColor(c);
            label.setTypeface(on ? mSemi : mRegular);
        }
        mStacks[tab].peek().show();
    }

    private void push(Screen screen) {
        hideKeyboard();
        Screen old = mStacks[mTab].peek();
        mStacks[mTab].push(screen);
        screen.show();
        screen.root.setAlpha(0f);
        screen.root.setTranslationX(dp(24));
        screen.root.animate().alpha(1f).translationX(0).setDuration(180)
                .withEndAction(() -> {
                    if (old != null && mStacks[mTab].peek() == screen) old.hide();
                }).start();
    }

    private void pop() {
        Deque<Screen> stack = mStacks[mTab];
        if (stack.size() <= 1) {
            return;
        }
        Screen top = stack.pop();
        Screen below = stack.peek();
        below.show();
        mContent.bringChildToFront(top.root);
        top.root.animate().alpha(0f).translationX(dp(24)).setDuration(150).withEndAction(() -> {
            top.destroy();
        }).start();
    }

    private void popToRoot(int tab) {
        Deque<Screen> stack = mStacks[tab];
        while (stack.size() > 1) {
            Screen s = stack.pop();
            s.destroy();
        }
        Screen root = stack.peek();
        root.show();
        root.list.smoothScrollToPosition(0);
        if (root instanceof SearchScreen) {
            ((SearchScreen) root).focusField();
        }
    }

    /** Opens what was tapped: a song plays (and its radio after it), the rest open their pages */
    private void open(Item item) {
        if (item == null) {
            return;
        }
        if (item.kind == SydifyMusic.SONG) {
            playRadio(item);
        } else if (item.browseId != null) {
            push(new PageScreen(item.browseId, null, item.title, item.thumb, item.kind));
        }
    }

    // endregion

    // region Playing

    private static Video toVideo(Item item) {
        Video video = Video.from(item.videoId);
        video.title = item.title;
        String artist = !TextUtils.isEmpty(item.artist) ? item.artist : item.subtitle;
        video.secondTitle = artist;
        video.author = artist;
        video.channelId = item.artistId;
        video.cardImageUrl = item.thumb;
        video.bgImageUrl = item.thumb;
        video.playlistId = item.playlistId;
        video.playlistIndex = item.index;
        return video;
    }

    /** Plays these songs in order from the start one: they become the player's queue (Up next) */
    private void playList(List<Item> items, int start, String source, boolean shuffle) {
        sPlayingFrom = source;
        List<Item> songs = new ArrayList<>();
        Item first = start >= 0 && start < items.size() ? items.get(start) : null;
        for (Item item : items) {
            if (item.isSong()) songs.add(item);
        }
        if (songs.isEmpty()) {
            return;
        }
        if (shuffle) {
            Collections.shuffle(songs);
            first = songs.get(0);
        } else if (first == null || !first.isSong()) {
            first = songs.get(0);
        }
        List<Video> videos = new ArrayList<>();
        Video startVideo = null;
        for (Item song : songs) {
            Video v = toVideo(song);
            if (shuffle) v.playlistId = null; // shuffled: our order, not the playlist's
            videos.add(v);
            if (song == first) startVideo = v;
        }
        Playlist queue = Playlist.instance();
        queue.clear();
        queue.addAll(videos);
        queue.setCurrent(startVideo);
        startVideo.fromQueue = true;
        start(startVideo, source);
    }

    /** One song, and its radio after it (YouTube Music's mix of it) */
    private void playRadio(Item item) {
        Video video = toVideo(item);
        if (video.playlistId == null || !video.playlistId.startsWith("RD")) {
            video.playlistId = "RDAMVM" + item.videoId;
            video.playlistIndex = 0;
        }
        Playlist.instance().clear();
        sPlayingFrom = null;
        start(video, item.title);
    }

    private void start(Video video, String source) {
        PhoneMusic.markMusic(source != null ? source : getString(R.string.sydify_name));
        PhonePlaybackActivity.releaseDetachedPlayer();
        PlaybackPresenter.instance(this).openVideo(video);
    }

    /** The title of the list the queue was started from (a page, a shelf), or null */
    private static String sPlayingFrom;

    /** This page's songs are playing: the queue came from it and the song now is one of its songs */
    private boolean pagePlaying(PageScreen owner) {
        if (owner == null || owner.mPage == null || !isPlaying() || sPlayingFrom == null
                || !sPlayingFrom.equals(owner.mPage.title)) {
            return false;
        }
        String id = playingId();
        if (id == null) return false;
        for (Item t : owner.mPage.tracks) {
            if (id.equals(t.videoId)) return true;
        }
        return false;
    }

    /** The big button of the page in view: Pause while its songs play, Play otherwise */
    private void refreshBigPlay() {
        Screen top = mStacks[mTab].peek();
        if (!(top instanceof PageScreen)) return;
        PageScreen page = (PageScreen) top;
        refreshDownload(page);
        if (page.mBigPlay == null) return;
        com.google.android.exoplayer2.SimpleExoPlayer exo = PhonePlaybackActivity.currentExoPlayer();
        boolean playing = exo != null && exo.getPlayWhenReady() && pagePlaying(page);
        Object shown = page.mBigPlay.getTag();
        if (shown == null || (Boolean) shown != playing) {
            page.mBigPlay.setTag(playing);
            page.mBigPlay.setImageResource(playing ? R.drawable.ic_phone_pause : R.drawable.ic_phone_play);
            page.mBigPlay.setContentDescription(getString(playing ? R.string.phone_mini_play_pause : R.string.phone_music_play));
        }
    }

    /** Keeps the big button in step with the player (the mini player, notification and headphones change it too) */
    private final Runnable mBigPlayTick = new Runnable() {
        @Override
        public void run() {
            refreshBigPlay();
            mHandler.postDelayed(this, 400);
        }
    };

    private boolean isPlaying() {
        Video current = PlaybackPresenter.instance(this).getVideo();
        return current != null && (PhoneMiniPlayer.isActive() || PlaybackPresenter.instance(this).isRunningInBackground());
    }

    private String playingId() {
        Video current = PlaybackPresenter.instance(this).getVideo();
        return current != null ? current.videoId : null;
    }

    private void playNext(Item item) {
        if (!isPlaying()) {
            playRadio(item);
            return;
        }
        Video video = toVideo(item);
        video.playlistId = null;
        Playlist.instance().next(video);
        toast(getString(R.string.sydify_queued_next, item.title));
    }

    private void addToQueue(Item item) {
        if (!isPlaying()) {
            playRadio(item);
            return;
        }
        Video video = toVideo(item);
        video.playlistId = null;
        Playlist.instance().addAll(Collections.singletonList(video));
        toast(getString(R.string.sydify_queued, item.title));
    }

    /** ⋮ on a song: play next, add to queue, download, its radio, its artist and album */
    private void songMenu(Item item) {
        PhonePlayerSheet.Sheet sheet = new PhonePlayerSheet.Sheet(this, item.title);
        sheet.addRow(R.drawable.ic_phone_mode_next, getString(R.string.sydify_play_next), null, false, () -> {
            sheet.dismiss();
            playNext(item);
        });
        sheet.addRow(R.drawable.ic_phone_playlist, getString(R.string.sydify_add_queue), null, false, () -> {
            sheet.dismiss();
            addToQueue(item);
        });
        sheet.addRow(R.drawable.ic_phone_mix, getString(R.string.sydify_radio), null, false, () -> {
            sheet.dismiss();
            playRadio(item);
        });
        sheet.addRow(R.drawable.ic_phone_download, getString(R.string.sydify_download), null, false, () -> {
            sheet.dismiss();
            PhoneDownloads.showOptions(this, toVideo(item), false, true);
        });
        if (item.artistId != null) {
            sheet.addRow(R.drawable.ic_phone_person, getString(R.string.sydify_go_artist), item.artist, null, false, () -> {
                sheet.dismiss();
                push(new PageScreen(item.artistId, null, item.artist, null, SydifyMusic.ARTIST));
            });
        }
        if (item.albumId != null) {
            sheet.addRow(R.drawable.ic_phone_music_note, getString(R.string.sydify_go_album), item.album, null, false, () -> {
                sheet.dismiss();
                push(new PageScreen(item.albumId, null, item.album, null, SydifyMusic.ALBUM));
            });
        }
        sheet.addRow(R.drawable.ic_phone_share, getString(R.string.phone_music_share), null, false, () -> {
            sheet.dismiss();
            Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "https://music.youtube.com/watch?v=" + item.videoId);
            startActivity(Intent.createChooser(share, item.title));
        });
        sheet.show();
    }

    /** The menu in Home's corner: back to SydTube, sign in */
    private void appMenu() {
        PhonePlayerSheet.Sheet sheet = new PhonePlayerSheet.Sheet(this, getString(R.string.sydify_name));
        if (!com.liskovsoft.smartyoutubetv2.tv.BuildConfig.SYDIFY) {
            // Music mode inside SydTube; Sydify, the app, is music alone
            sheet.addRow(R.drawable.ic_phone_tv, getString(R.string.sydify_leave), getString(R.string.sydify_leave_hint), null, false, () -> {
                sheet.dismiss();
                leave();
            });
        }
        if (!SydifyMusic.isSignedIn()) {
            sheet.addRow(R.drawable.ic_phone_account, getString(R.string.sydify_sign_in), null, false, () -> {
                sheet.dismiss();
                YTSignInPresenter.instance(this).start();
            });
        }
        sheet.addRow(R.drawable.ic_phone_download, getString(R.string.sydify_downloads), null, false, () -> {
            sheet.dismiss();
            openDownloads();
        });
        if (PhoneUpdater.ENABLED) {
            sheet.addRow(R.drawable.ic_phone_update, getString(R.string.phone_update_check), null, false, () -> {
                sheet.dismiss();
                PhoneUpdater.open(this);
            });
        }
        sheet.show();
    }

    private static final java.util.concurrent.ExecutorService CHECKER = java.util.concurrent.Executors.newSingleThreadExecutor();

    /** The id a page's download is kept under: its YouTube id, or its title for a list without one */
    private static String listId(PageScreen page) {
        return page.mId != null ? page.mId : "title:" + (page.mPage != null ? page.mPage.title : "");
    }

    /** The download button of a page: start, stop (while downloading) or open Downloads (all saved) */
    private void onDownloadButton(PageScreen owner) {
        if (owner == null || owner.mPage == null) return;
        if (PhoneDownloads.batch(listId(owner)) != null) {
            new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(R.string.sydify_download_stop_title)
                    .setMessage(R.string.sydify_download_stop_message)
                    .setNegativeButton(R.string.sydify_download_keep, null)
                    .setPositiveButton(R.string.sydify_download_stop, (d, w) -> {
                        PhoneDownloads.cancel(listId(owner));
                        refreshDownload(owner);
                    })
                    .show();
        } else if (Boolean.TRUE.equals(owner.mAllSaved)) {
            openDownloads();
        } else {
            downloadAll(owner);
        }
    }

    /** Download all on an album or playlist: every song, to play offline */
    private void downloadAll(PageScreen owner) {
        if (owner == null || owner.mPage == null) return;
        List<Video> songs = new ArrayList<>();
        for (Item t : owner.mPage.tracks) {
            if (t.isSong()) songs.add(toVideo(t));
        }
        if (songs.isEmpty()) return;
        askNotificationPermission(); // the progress shows in the notification shade
        PhoneDownloads.downloadAll(this, songs, owner.mPage.title, listId(owner), owner.mPage.thumb);
        refreshDownload(owner);
    }

    /** Whether every song of the page is downloaded already (off the main thread), for its button */
    private void checkSaved(PageScreen owner) {
        if (owner == null || owner.mPage == null) return;
        List<String> ids = new ArrayList<>();
        for (Item t : owner.mPage.tracks) {
            if (t.isSong() && t.videoId != null) ids.add(t.videoId);
        }
        android.content.Context app = getApplicationContext();
        CHECKER.execute(() -> {
            java.util.Set<String> saved = PhoneDownloadsActivity.downloadedIds(app);
            boolean all = !ids.isEmpty() && saved.containsAll(ids);
            mHandler.post(() -> {
                owner.mAllSaved = all;
                refreshDownload(owner);
            });
        });
    }

    private void refreshDownload(PageScreen page) {
        ImageView b = page.mDownloadBtn;
        if (b == null) return;
        PhoneDownloads.Batch batch = PhoneDownloads.batch(listId(page));
        String state;
        if (batch != null) {
            page.mWasDownloading = true;
            state = batch.total < 0 ? "wait" : (batch.done + batch.failed) + "/" + batch.total;
        } else {
            if (page.mWasDownloading) {
                page.mWasDownloading = false;
                checkSaved(page); // just finished or stopped: saved in full?
            }
            state = Boolean.TRUE.equals(page.mAllSaved) ? "saved" : "idle";
        }
        if (state.equals(page.mDownloadShown)) return;
        page.mDownloadShown = state;
        if (batch != null) {
            b.setImageDrawable(new DownloadRing(batch.total < 0 ? -1f : batch.fraction(), dp(2), MINT, LINE));
            b.setImageTintList(null);
            b.setContentDescription(getString(R.string.sydify_download_stop_title));
        } else if ("saved".equals(state)) {
            b.setImageResource(R.drawable.ic_phone_check);
            b.setImageTintList(ColorStateList.valueOf(MINT));
            b.setContentDescription(getString(R.string.sydify_downloaded));
        } else {
            b.setImageResource(R.drawable.ic_phone_download);
            b.setImageTintList(ColorStateList.valueOf(color(R.color.phone_text_2)));
            b.setContentDescription(getString(R.string.sydify_download_all));
        }
    }

    /** The download button while downloading: a ring that fills up, and a stop square in it */
    private static final class DownloadRing extends android.graphics.drawable.Drawable {
        private final float mFraction; // -1: starting
        private final android.graphics.Paint mTrack = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint mArc = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint mStop = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final float mStroke;

        DownloadRing(float fraction, int stroke, int color, int track) {
            mFraction = fraction;
            mStroke = stroke;
            mTrack.setStyle(android.graphics.Paint.Style.STROKE);
            mTrack.setStrokeWidth(stroke);
            mTrack.setColor(track);
            mArc.setStyle(android.graphics.Paint.Style.STROKE);
            mArc.setStrokeWidth(stroke);
            mArc.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            mArc.setColor(color);
            mStop.setColor(color);
        }

        @Override
        public void draw(@androidx.annotation.NonNull android.graphics.Canvas canvas) {
            android.graphics.Rect r = getBounds();
            float size = Math.min(r.width(), r.height());
            float cx = r.exactCenterX();
            float cy = r.exactCenterY();
            float radius = size / 2f - mStroke;
            android.graphics.RectF oval = new android.graphics.RectF(cx - radius, cy - radius, cx + radius, cy + radius);
            canvas.drawOval(oval, mTrack);
            float sweep = mFraction < 0 ? 40f : Math.max(12f, 360f * mFraction);
            canvas.drawArc(oval, -90f, sweep, false, mArc);
            float half = size * 0.15f;
            canvas.drawRoundRect(new android.graphics.RectF(cx - half, cy - half, cx + half, cy + half), mStroke, mStroke, mStop);
        }

        @Override
        public int getIntrinsicWidth() {
            return 72;
        }

        @Override
        public int getIntrinsicHeight() {
            return 72;
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter filter) {
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    private void openDownloads() {
        SydifyDownloadsActivity.open(this);
    }

    // endregion

    // region Screens

    /** A page: a list of rows, with its own top bar */
    private abstract class Screen {
        final FrameLayout root = new FrameLayout(SydifyActivity.this);
        final RecyclerView list = new RecyclerView(SydifyActivity.this);
        final Adapter adapter = new Adapter();
        final List<Row> rows = new ArrayList<>();
        boolean loaded;

        Screen() {
            list.setLayoutManager(new LinearLayoutManager(SydifyActivity.this));
            list.setAdapter(adapter);
            list.setClipToPadding(false);
            list.setItemAnimator(null);
            root.addView(list, match());
            root.setBackgroundColor(color(R.color.phone_bg));
        }

        void show() {
            if (root.getParent() == null) {
                mContent.addView(root, match());
            }
            root.setVisibility(View.VISIBLE);
            root.setAlpha(1f);
            root.setTranslationX(0);
            mContent.bringChildToFront(root);
            applyInsets();
            if (!loaded) {
                loaded = true;
                load();
            }
        }

        void hide() {
            root.setVisibility(View.GONE);
        }

        void destroy() {
            mContent.removeView(root);
        }

        int topPad() {
            return mTopInset;
        }

        void applyInsets() {
            list.setPadding(0, topPad(), 0, dp(64) + mBottomInset + dp(76));
        }

        abstract void load();

        void setRows(List<Row> newRows) {
            rows.clear();
            rows.addAll(newRows);
            adapter.notifyDataSetChanged();
        }

        void showLoading() {
            setRows(Collections.singletonList(new Row(Row.LOADING)));
        }

        void showError(Exception error, Runnable retry) {
            List<Row> r = new ArrayList<>();
            Row msg = new Row(Row.MESSAGE);
            msg.text = getString(R.string.sydify_error);
            msg.action = getString(R.string.sydify_retry);
            msg.onClick = retry;
            r.add(msg);
            setRows(r);
        }

        /** Rows for a list of shelves: cards as carousels, songs as rows (first few, the rest behind "See all") */
        void addShelves(List<Row> out, List<Shelf> shelves, String source) {
            for (Shelf shelf : shelves) {
                if (shelf.items.isEmpty()) continue;
                if (shelf.list) {
                    List<Item> songs = shelf.items;
                    Runnable more = songs.size() > 4 ? () -> push(new ListScreen(shelf.title, songs)) : null;
                    if (!TextUtils.isEmpty(shelf.title)) out.add(Row.title(shelf.title, more));
                    for (int i = 0; i < Math.min(4, songs.size()); i++) {
                        out.add(Row.track(songs, i, shelf.title, false));
                    }
                } else {
                    Runnable more = shelf.moreId != null
                            ? () -> push(new PageScreen(shelf.moreId, shelf.moreParams, shelf.title, null, SydifyMusic.PLAYLIST))
                            : null;
                    if (!TextUtils.isEmpty(shelf.title)) out.add(Row.title(shelf.title, more));
                    Row row = new Row(Row.CAROUSEL);
                    row.shelf = shelf;
                    out.add(row);
                }
            }
        }
    }

    private final class HomeScreen extends Screen {
        @Override
        void load() {
            showLoading();
            SydifyMusic.run(SydifyMusic::home, (shelves, error) -> {
                if (error != null || shelves == null) {
                    showError(error, this::load);
                    return;
                }
                List<Row> out = new ArrayList<>();
                out.add(new Row(Row.BRAND));
                Row greeting = new Row(Row.GREETING);
                greeting.text = greeting();
                greeting.noMenu = true;
                out.add(greeting);
                List<Shelf> rest = new ArrayList<>(shelves);
                addQuickPicks(out, rest);
                addShelves(out, rest, getString(R.string.sydify_tab_home));
                if (out.size() == 2) {
                    Row msg = new Row(Row.MESSAGE);
                    msg.text = getString(R.string.sydify_empty_home);
                    msg.action = getString(R.string.sydify_retry);
                    msg.onClick = this::load;
                    out.add(msg);
                }
                setRows(out);
            });
        }

        /** The first shelf of songs (Quick picks): its first six as tiles two by two, as the desktop app's grid */
        private void addQuickPicks(List<Row> out, List<Shelf> shelves) {
            for (int s = 0; s < shelves.size(); s++) {
                Shelf shelf = shelves.get(s);
                if (!shelf.list || shelf.items.size() < 2) continue;
                List<Item> songs = shelf.items;
                out.add(Row.title(shelf.title, songs.size() > 6 ? () -> push(new ListScreen(shelf.title, songs)) : null));
                for (int i = 0; i < Math.min(6, songs.size()); i += 2) {
                    Row row = new Row(Row.QUICK);
                    row.items = songs;
                    row.index = i;
                    row.source = shelf.title;
                    out.add(row);
                }
                shelves.remove(s);
                return;
            }
        }

        private String greeting() {
            int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            return getString(hour < 5 ? R.string.sydify_good_evening : hour < 12 ? R.string.sydify_good_morning
                    : hour < 18 ? R.string.sydify_good_afternoon : R.string.sydify_good_evening);
        }
    }

    private final class SearchScreen extends Screen {
        private final LinearLayout mHeader = new LinearLayout(SydifyActivity.this);
        private final EditText mField = new EditText(SydifyActivity.this);
        private final ImageView mClear = new ImageView(SydifyActivity.this);
        private Runnable mPendingSuggest;
        private String mShownQuery;
        private int mRequest;

        SearchScreen() {
            mHeader.setOrientation(LinearLayout.VERTICAL);
            mHeader.setBackgroundColor(color(R.color.phone_bg));
            TextView title = display(getString(R.string.sydify_tab_search), 30);
            title.setPadding(dp(16), dp(10), dp(16), dp(10));
            mHeader.addView(title);

            LinearLayout box = new LinearLayout(SydifyActivity.this);
            box.setOrientation(LinearLayout.HORIZONTAL);
            box.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable boxBg = rounded(SURFACE2, dp(24));
            box.setBackground(boxBg);
            ImageView icon = new ImageView(SydifyActivity.this);
            icon.setImageResource(R.drawable.ic_phone_search);
            icon.setImageTintList(ColorStateList.valueOf(TEXT2));
            box.addView(icon, new LinearLayout.LayoutParams(dp(22), dp(22)));
            mField.setHint(R.string.sydify_search_hint);
            mField.setHintTextColor(TEXT3);
            mField.setTextColor(TEXT);
            mField.setHighlightColor(withAlpha(MINT, 0.35f));
            mField.setOnFocusChangeListener((v, focused) -> boxBg.setStroke(focused ? dp(2) : 0, MINT));
            mField.setBackground(null);
            mField.setSingleLine(true);
            mField.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            mField.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            mField.setTypeface(mRegular);
            mField.setPadding(dp(10), dp(12), dp(4), dp(12));
            box.addView(mField, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            mClear.setImageResource(R.drawable.ic_phone_close);
            mClear.setImageTintList(ColorStateList.valueOf(TEXT2));
            mClear.setPadding(dp(8), dp(8), dp(8), dp(8));
            mClear.setVisibility(View.GONE);
            mClear.setOnClickListener(v -> {
                mField.setText("");
                focusField();
            });
            box.addView(mClear, new LinearLayout.LayoutParams(dp(40), dp(40)));
            box.setPadding(dp(14), 0, dp(4), 0);
            LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            boxParams.setMargins(dp(16), 0, dp(16), dp(10));
            mHeader.addView(box, boxParams);
            root.addView(mHeader, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

            mField.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                }

                @Override
                public void afterTextChanged(Editable s) {
                    String q = s.toString().trim();
                    mClear.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                    if (q.equals(mShownQuery)) return;
                    if (mPendingSuggest != null) mHandler.removeCallbacks(mPendingSuggest);
                    if (q.isEmpty()) {
                        showRecent();
                        return;
                    }
                    mPendingSuggest = () -> suggest(q);
                    mHandler.postDelayed(mPendingSuggest, 250);
                }
            });
            mField.setOnEditorActionListener((v, actionId, event) -> {
                if (actionId == EditorInfo.IME_ACTION_SEARCH || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    search(mField.getText().toString());
                    return true;
                }
                return false;
            });
            list.addOnScrollListener(new RecyclerView.OnScrollListener() {
                @Override
                public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                    if (newState == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard();
                }
            });
        }

        @Override
        int topPad() {
            return mTopInset + dp(124);
        }

        @Override
        void applyInsets() {
            super.applyInsets();
            mHeader.setPadding(0, mTopInset, 0, 0);
        }

        @Override
        void load() {
            showRecent();
        }

        void focusField() {
            mField.requestFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(mField, InputMethodManager.SHOW_IMPLICIT);
        }

        /** Back: the search words go first */
        boolean clearQuery() {
            if (mField.getText().length() == 0) return false;
            mField.setText("");
            return true;
        }

        private void showRecent() {
            mShownQuery = null;
            mRequest++;
            List<Row> out = new ArrayList<>();
            List<String> recent = recentSearches();
            if (recent.isEmpty()) {
                Row msg = new Row(Row.MESSAGE);
                msg.text = getString(R.string.sydify_search_empty);
                out.add(msg);
            } else {
                out.add(Row.title(getString(R.string.sydify_recent), null));
                for (String q : recent) {
                    Row row = new Row(Row.SUGGESTION);
                    row.text = q;
                    row.recent = true;
                    row.onClick = () -> {
                        setQuery(q);
                        search(q);
                    };
                    out.add(row);
                }
            }
            setRows(out);
        }

        private void suggest(String q) {
            int request = ++mRequest;
            SydifyMusic.run(() -> SydifyMusic.suggestions(q), (words, error) -> {
                if (request != mRequest || words == null) return;
                List<Row> out = new ArrayList<>();
                for (String w : words) {
                    Row row = new Row(Row.SUGGESTION);
                    row.text = w;
                    row.onClick = () -> {
                        setQuery(w);
                        search(w);
                    };
                    out.add(row);
                }
                setRows(out);
            });
        }

        private void setQuery(String q) {
            mShownQuery = q;
            mField.setText(q);
            mField.setSelection(q.length());
        }

        private void search(String query) {
            String q = query.trim();
            if (q.isEmpty()) return;
            hideKeyboard();
            mShownQuery = q;
            if (mPendingSuggest != null) mHandler.removeCallbacks(mPendingSuggest);
            remember(q);
            int request = ++mRequest;
            showLoading();
            SydifyMusic.run(() -> SydifyMusic.search(q), (results, error) -> {
                if (request != mRequest) return;
                if (error != null || results == null) {
                    showError(error, () -> search(q));
                    return;
                }
                showResults(q, results);
            });
        }

        private void showResults(String q, Results results) {
            List<Row> out = new ArrayList<>();
            if (results.isEmpty()) {
                Row msg = new Row(Row.MESSAGE);
                msg.text = getString(R.string.sydify_no_results, q);
                out.add(msg);
                setRows(out);
                return;
            }
            if (results.top != null) {
                out.add(Row.title(getString(R.string.sydify_top_result), null));
                Row top = new Row(Row.TOP);
                top.item = results.top;
                out.add(top);
            }
            if (!results.songs.isEmpty()) {
                List<Item> songs = results.songs;
                out.add(Row.title(getString(R.string.sydify_songs), songs.size() > 5
                        ? () -> push(new ListScreen(getString(R.string.sydify_songs), songs)) : null));
                for (int i = 0; i < Math.min(5, songs.size()); i++) {
                    out.add(Row.track(songs, i, q, false));
                }
            }
            addCarousel(out, getString(R.string.sydify_artists), results.artists);
            addCarousel(out, getString(R.string.sydify_albums), results.albums);
            addCarousel(out, getString(R.string.sydify_playlists), results.playlists);
            setRows(out);
            list.scrollToPosition(0);
        }

        private void addCarousel(List<Row> out, String title, List<Item> items) {
            if (items.isEmpty()) return;
            Shelf shelf = new Shelf();
            shelf.title = title;
            shelf.items.addAll(items);
            out.add(Row.title(title, null));
            Row row = new Row(Row.CAROUSEL);
            row.shelf = shelf;
            out.add(row);
        }
    }

    private final class LibraryScreen extends Screen {
        private Disposable mFallback;

        @Override
        void show() {
            boolean wasLoaded = loaded;
            super.show();
            if (wasLoaded) load(); // signed in (or out) meanwhile, a playlist saved
        }

        @Override
        void load() {
            List<Row> out = new ArrayList<>(header());
            if (!SydifyMusic.isSignedIn()) {
                Row msg = new Row(Row.MESSAGE);
                msg.text = getString(R.string.sydify_library_signed_out);
                msg.action = getString(R.string.sydify_sign_in);
                msg.onClick = () -> YTSignInPresenter.instance(SydifyActivity.this).start();
                out.add(msg);
                setRows(out);
                return;
            }
            Row loading = new Row(Row.LOADING);
            out.add(loading);
            setRows(out);
            SydifyMusic.run(SydifyMusic::library, (shelves, error) -> {
                List<Row> rows = new ArrayList<>(header());
                if (shelves != null && !shelves.isEmpty()) {
                    for (Shelf shelf : shelves) {
                        rows.add(Row.title(shelf.title, null));
                        Row row = new Row(Row.CAROUSEL);
                        row.shelf = shelf;
                        rows.add(row);
                    }
                    setRows(rows);
                } else {
                    // YouTube Music didn't take the sign-in: the account's playlists the way SydTube gets them
                    setRows(rows);
                    loadFallback();
                }
            });
        }

        private List<Row> header() {
            List<Row> out = new ArrayList<>();
            Row title = new Row(Row.GREETING);
            title.text = getString(R.string.sydify_tab_library);
            out.add(title);
            if (SydifyMusic.isSignedIn()) {
                out.add(Row.entry(R.drawable.ic_phone_like_on, getString(R.string.sydify_liked),
                        getString(R.string.sydify_liked_hint), true, this::openLiked));
            }
            out.add(Row.entry(R.drawable.ic_phone_download, getString(R.string.sydify_downloads),
                    getString(R.string.sydify_downloads_hint), false, SydifyActivity.this::openDownloads));
            return out;
        }

        private void openLiked() {
            if (SydifyMusic.isAuthRefused()) {
                openInSydTube(Video.PLAYLIST_LIKED_MUSIC, getString(R.string.sydify_liked));
            } else {
                push(new PageScreen("LM", null, getString(R.string.sydify_liked), null, SydifyMusic.PLAYLIST));
            }
        }

        private void loadFallback() {
            RxHelper.disposeActions(mFallback);
            mFallback = RxHelper.execute(YouTubeServiceManager.instance().getContentService().getPlaylistsObserve(),
                    (MediaGroup group) -> {
                        List<MediaItem> items = group != null ? group.getMediaItems() : null;
                        if (items == null || items.isEmpty()) return;
                        List<Row> rows = new ArrayList<>(header());
                        rows.add(Row.title(getString(R.string.sydify_playlists), null));
                        for (MediaItem m : items) {
                            Video v = Video.from(m);
                            if (v.playlistId == null && v.channelId == null) continue;
                            rows.add(Row.entry(0, v.getTitle(), getString(R.string.sydify_playlist), false, () -> {
                                PhoneMusic.markMusic(v.getTitle());
                                ChannelUploadsPresenter.instance(SydifyActivity.this).openChannel(v);
                            }, v.cardImageUrl));
                        }
                        setRows(rows);
                    }, error -> { });
        }

        @Override
        void destroy() {
            RxHelper.disposeActions(mFallback);
            super.destroy();
        }
    }

    /** A playlist of the account opened the way SydTube opens it (its songs play as music) */
    private void openInSydTube(String playlistId, String title) {
        Video v = new Video();
        v.playlistId = playlistId;
        v.title = title;
        PhoneMusic.markMusic(title);
        ChannelUploadsPresenter.instance(this).openChannel(v);
    }

    /** An album, artist or playlist (or the "More" of a shelf) */
    private final class PageScreen extends Screen {
        private final String mId;
        private final String mParams;
        private final String mTitle;
        private final String mThumb;
        private final int mKind;
        private final FrameLayout mBar = new FrameLayout(SydifyActivity.this);
        private final TextView mBarTitle;
        private Page mPage;
        private ImageView mBigPlay; // the big Play / Pause of its header
        private ImageView mDownloadBtn; // Download all: its icon, its progress ring while downloading, a check when saved
        private String mDownloadShown; // what the button shows now ("idle", "saved", or the progress)
        private Boolean mAllSaved; // every song is downloaded (null until checked)
        private boolean mWasDownloading;
        private boolean mLoadingMore;

        PageScreen(String id, String params, String title, String thumb, int kind) {
            mId = id;
            mParams = params;
            mTitle = title;
            mThumb = thumb;
            mKind = kind;
            // A bar over the banner: Back, and the title once the banner has scrolled away
            View barBg = new View(SydifyActivity.this);
            barBg.setBackgroundColor(color(R.color.phone_bg));
            barBg.setAlpha(0f);
            mBar.addView(barBg, match());
            ImageView back = new ImageView(SydifyActivity.this);
            back.setImageResource(R.drawable.ic_phone_back);
            back.setImageTintList(ColorStateList.valueOf(color(R.color.phone_text)));
            back.setPadding(dp(10), dp(10), dp(10), dp(10));
            back.setBackground(circle(withAlpha(color(R.color.phone_bg), 0.55f)));
            back.setOnClickListener(v -> onBackPressed());
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.START | Gravity.BOTTOM);
            bp.setMargins(dp(10), 0, 0, dp(6));
            mBar.addView(back, bp);
            mBarTitle = text(title != null ? title : "", 16, true);
            mBarTitle.setSingleLine(true);
            mBarTitle.setEllipsize(TextUtils.TruncateAt.END);
            mBarTitle.setAlpha(0f);
            FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
            tp.setMargins(dp(62), 0, dp(16), dp(14));
            mBar.addView(mBarTitle, tp);
            root.addView(mBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
            list.addOnScrollListener(new RecyclerView.OnScrollListener() {
                @Override
                public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                    View first = list.getLayoutManager().findViewByPosition(0);
                    float f;
                    if (first == null) {
                        f = 1f;
                    } else {
                        float h = Math.max(1, first.getHeight() - mBar.getHeight() - dp(60));
                        f = Math.min(1f, Math.max(0f, -first.getTop() / h));
                    }
                    barBg.setAlpha(f);
                    mBarTitle.setAlpha(f > 0.85f ? (f - 0.85f) / 0.15f : 0f);
                    LinearLayoutManager lm = (LinearLayoutManager) list.getLayoutManager();
                    if (mPage != null && mPage.continuation != null && !mLoadingMore
                            && lm.findLastVisibleItemPosition() >= rows.size() - 5) {
                        loadMore();
                    }
                }
            });
        }

        @Override
        int topPad() {
            return 0; // the banner goes under the status bar
        }

        @Override
        void applyInsets() {
            super.applyInsets();
            // A fixed height: its background fills it (and must not cover the page)
            mBar.setPadding(0, mTopInset, 0, 0);
            ViewGroup.LayoutParams lp = mBar.getLayoutParams();
            lp.height = mTopInset + dp(52);
            mBar.setLayoutParams(lp);
        }

        private String key() {
            return mId + "|" + mParams;
        }

        @Override
        void load() {
            Page cached = SydifyMusic.cachedPage(key());
            if (cached != null) {
                bind(cached);
                return;
            }
            List<Row> out = new ArrayList<>();
            Row header = new Row(Row.HEADER);
            header.owner = this;
            Page placeholder = new Page();
            placeholder.kind = mKind;
            placeholder.title = mTitle != null ? mTitle : "";
            placeholder.thumb = mThumb;
            header.page = placeholder;
            out.add(header);
            out.add(new Row(Row.LOADING));
            setRows(out);
            SydifyMusic.run(() -> SydifyMusic.page(mId, mParams), (page, error) -> {
                if (error != null || page == null) {
                    if ("LM".equals(mId)) {
                        // Liked songs need YouTube Music to take the sign-in: SydTube's own way then
                        pop();
                        openInSydTube(Video.PLAYLIST_LIKED_MUSIC, getString(R.string.sydify_liked));
                        return;
                    }
                    List<Row> err = new ArrayList<>();
                    err.add(header);
                    Row msg = new Row(Row.MESSAGE);
                    msg.text = getString(R.string.sydify_error);
                    msg.action = getString(R.string.sydify_retry);
                    msg.onClick = this::load;
                    err.add(msg);
                    setRows(err);
                    return;
                }
                if (TextUtils.isEmpty(page.title)) page.title = mTitle != null ? mTitle : "";
                if (page.thumb == null) page.thumb = mThumb;
                SydifyMusic.cachePage(key(), page);
                bind(page);
            });
        }

        private void bind(Page page) {
            mPage = page;
            mBarTitle.setText(page.title);
            List<Row> out = new ArrayList<>();
            Row header = new Row(Row.HEADER);
            header.page = page;
            header.owner = this;
            out.add(header);
            boolean album = page.kind == SydifyMusic.ALBUM;
            if (page.kind == SydifyMusic.ARTIST && !page.tracks.isEmpty()) {
                out.add(Row.title(getString(R.string.sydify_popular), page.playlistId != null
                        ? () -> push(new PageScreen(page.playlistId, null, page.title + " · " + getString(R.string.sydify_songs), page.thumb, SydifyMusic.PLAYLIST))
                        : null));
            }
            for (int i = 0; i < page.tracks.size(); i++) {
                out.add(Row.track(page.tracks, i, page.title, album));
            }
            if (album && !TextUtils.isEmpty(page.second)) {
                Row foot = new Row(Row.FOOTNOTE);
                foot.text = page.second;
                out.add(foot);
            }
            if (page.shelves.size() == 1 && page.tracks.isEmpty() && TextUtils.isEmpty(page.shelves.get(0).title)) {
                // A grid of albums or playlists ("More"): one row each
                for (Item item : page.shelves.get(0).items) {
                    out.add(Row.item(item));
                }
            } else {
                addShelves(out, page.shelves, page.title);
            }
            if (!TextUtils.isEmpty(page.description) && page.kind == SydifyMusic.ARTIST) {
                out.add(Row.title(getString(R.string.sydify_about), null));
                Row about = new Row(Row.FOOTNOTE);
                about.text = page.description;
                out.add(about);
            }
            setRows(out);
        }

        private void loadMore() {
            mLoadingMore = true;
            String token = mPage.continuation;
            SydifyMusic.run(() -> SydifyMusic.more(token), (more, error) -> {
                mLoadingMore = false;
                if (more == null || mPage == null) {
                    if (mPage != null) mPage.continuation = null;
                    return;
                }
                for (Item t : more.tracks) {
                    if (t.playlistId == null) t.playlistId = mPage.playlistId;
                }
                mPage.tracks.addAll(more.tracks);
                mPage.continuation = more.tracks.isEmpty() ? null : more.continuation;
                bind(mPage);
            });
        }

        void play(boolean shuffle) {
            if (mPage == null || mPage.tracks.isEmpty()) return;
            playList(mPage.tracks, 0, mPage.title, shuffle);
        }
    }

    /** All the songs of a shelf ("See all") */
    private final class ListScreen extends Screen {
        private final String mTitle;
        private final List<Item> mItems;

        ListScreen(String title, List<Item> items) {
            mTitle = title;
            mItems = items;
            ImageView back = new ImageView(SydifyActivity.this);
            back.setImageResource(R.drawable.ic_phone_back);
            back.setImageTintList(ColorStateList.valueOf(color(R.color.phone_text)));
            back.setPadding(dp(10), dp(10), dp(10), dp(10));
            back.setOnClickListener(v -> onBackPressed());
            back.setBackground(ripple(true));
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.START | Gravity.TOP);
            root.addView(back, bp);
            mBack = back;
        }

        private final View mBack;

        @Override
        void applyInsets() {
            super.applyInsets();
            FrameLayout.LayoutParams bp = (FrameLayout.LayoutParams) mBack.getLayoutParams();
            bp.setMargins(dp(6), mTopInset + dp(4), 0, 0);
            mBack.setLayoutParams(bp);
        }

        @Override
        int topPad() {
            return mTopInset + dp(48);
        }

        @Override
        void load() {
            List<Row> out = new ArrayList<>();
            Row title = new Row(Row.GREETING);
            title.text = mTitle;
            title.noMenu = true;
            out.add(title);
            boolean songs = true;
            for (Item it : mItems) songs &= it.isSong();
            if (songs) {
                Row buttons = new Row(Row.PLAY_BUTTONS);
                buttons.items = mItems;
                buttons.text = mTitle;
                out.add(buttons);
            }
            for (int i = 0; i < mItems.size(); i++) {
                out.add(mItems.get(i).isSong() ? Row.track(mItems, i, mTitle, false) : Row.item(mItems.get(i)));
            }
            setRows(out);
        }
    }

    // endregion

    // region Rows

    private static final class Row {
        static final int LOADING = 0;
        static final int MESSAGE = 1;
        static final int GREETING = 2;
        static final int TITLE = 3;
        static final int CAROUSEL = 4;
        static final int TRACK = 5;
        static final int TOP = 6;
        static final int ENTRY = 7;
        static final int SUGGESTION = 8;
        static final int HEADER = 9;
        static final int FOOTNOTE = 10;
        static final int ITEM = 11;
        static final int PLAY_BUTTONS = 12;
        static final int BRAND = 13;
        static final int QUICK = 14;

        final int type;
        String text;
        String subtitle;
        String action;
        String image;
        int icon;
        boolean recent;
        boolean noMenu;
        boolean accent;
        Runnable onClick;
        Runnable more;
        Shelf shelf;
        Item item;
        List<Item> items;
        int index;
        String source;
        boolean numbered;
        Page page;
        /** The page a banner belongs to (its buttons play its songs) */
        PageScreen owner;

        Row(int type) {
            this.type = type;
        }

        static Row title(String text, Runnable more) {
            Row r = new Row(TITLE);
            r.text = text;
            r.more = more;
            return r;
        }

        static Row track(List<Item> items, int index, String source, boolean numbered) {
            Row r = new Row(TRACK);
            r.items = items;
            r.index = index;
            r.item = items.get(index);
            r.source = source;
            r.numbered = numbered;
            return r;
        }

        static Row item(Item item) {
            Row r = new Row(ITEM);
            r.item = item;
            return r;
        }

        static Row entry(int icon, String text, String subtitle, boolean accent, Runnable onClick) {
            return entry(icon, text, subtitle, accent, onClick, null);
        }

        static Row entry(int icon, String text, String subtitle, boolean accent, Runnable onClick, String image) {
            Row r = new Row(ENTRY);
            r.icon = icon;
            r.text = text;
            r.subtitle = subtitle;
            r.accent = accent;
            r.onClick = onClick;
            r.image = image;
            return r;
        }
    }

    private final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private List<Row> rows() {
            for (Deque<Screen> stack : mStacks) {
                for (Screen s : stack) {
                    if (s.adapter == this) return s.rows;
                }
            }
            return Collections.emptyList();
        }

        @Override
        public int getItemViewType(int position) {
            return rows().get(position).type;
        }

        @Override
        public int getItemCount() {
            return rows().size();
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view;
            switch (viewType) {
                case Row.LOADING: {
                    FrameLayout f = new FrameLayout(SydifyActivity.this);
                    ProgressBar p = new ProgressBar(SydifyActivity.this);
                    p.setIndeterminateTintList(ColorStateList.valueOf(color(R.color.phone_accent)));
                    f.addView(p, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
                    f.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(160)));
                    view = f;
                    break;
                }
                case Row.CAROUSEL: {
                    RecyclerView r = new RecyclerView(SydifyActivity.this);
                    LinearLayoutManager lm = new LinearLayoutManager(SydifyActivity.this, LinearLayoutManager.HORIZONTAL, false);
                    lm.setRecycleChildrenOnDetach(true);
                    r.setLayoutManager(lm);
                    r.setRecycledViewPool(mCardPool);
                    r.setPadding(dp(10), 0, dp(10), dp(8));
                    r.setClipToPadding(false);
                    r.setNestedScrollingEnabled(false);
                    r.setAdapter(new CardAdapter());
                    r.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    view = r;
                    break;
                }
                case Row.HEADER:
                    view = new LinearLayout(SydifyActivity.this);
                    ((LinearLayout) view).setOrientation(LinearLayout.VERTICAL);
                    view.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    break;
                default: {
                    LinearLayout l = new LinearLayout(SydifyActivity.this);
                    l.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    view = l;
                }
            }
            return new RecyclerView.ViewHolder(view) {
            };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Row row = rows().get(position);
            View v = holder.itemView;
            switch (row.type) {
                case Row.LOADING:
                    return;
                case Row.CAROUSEL:
                    ((CardAdapter) ((RecyclerView) v).getAdapter()).set(row.shelf);
                    return;
                case Row.HEADER:
                    bindHeader((LinearLayout) v, row.page, row.owner);
                    return;
                default:
                    LinearLayout l = (LinearLayout) v;
                    l.removeAllViews();
                    l.setOnClickListener(null);
                    l.setOnLongClickListener(null);
                    l.setClickable(false);
                    l.setBackground(null);
                    l.setPadding(0, 0, 0, 0);
                    l.setOrientation(LinearLayout.HORIZONTAL);
                    l.setGravity(Gravity.CENTER_VERTICAL);
                    bindSimple(l, row);
            }
        }
    }

    private void bindSimple(LinearLayout l, Row row) {
        switch (row.type) {
            case Row.MESSAGE: {
                l.setOrientation(LinearLayout.VERTICAL);
                l.setGravity(Gravity.CENTER_HORIZONTAL);
                l.setPadding(dp(32), dp(48), dp(32), dp(24));
                TextView t = text(row.text, 15, false);
                t.setGravity(Gravity.CENTER);
                t.setTextColor(TEXT2);
                t.setLineSpacing(dp(2), 1f);
                l.addView(t);
                if (row.action != null && row.onClick != null) {
                    TextView b = pill(row.action, true);
                    b.setOnClickListener(x -> row.onClick.run());
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.topMargin = dp(18);
                    l.addView(b, lp);
                }
                return;
            }
            case Row.BRAND: {
                // Sydify's logo and name, and the account button (as the desktop app's title bar)
                l.setPadding(dp(16), dp(10), dp(12), dp(2));
                ImageView logo = new ImageView(this);
                logo.setImageDrawable(new SydifyLogo());
                l.addView(logo, new LinearLayout.LayoutParams(dp(28), dp(28)));
                TextView name = display(getString(R.string.sydify_name), 19);
                name.setPadding(dp(10), 0, 0, 0);
                l.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                ImageView account = new ImageView(this);
                account.setImageResource(R.drawable.ic_phone_account);
                account.setImageTintList(ColorStateList.valueOf(MINT));
                account.setPadding(dp(7), dp(7), dp(7), dp(7));
                account.setBackground(circle(MINT_DIM));
                account.setContentDescription(getString(R.string.sydify_name));
                account.setOnClickListener(x -> appMenu());
                l.addView(account, new LinearLayout.LayoutParams(dp(34), dp(34)));
                return;
            }
            case Row.QUICK: {
                l.setPadding(dp(16), 0, dp(16), dp(8));
                for (int k = 0; k < 2; k++) {
                    int i = row.index + k;
                    LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, dp(56), 1f);
                    if (k == 1) tp.leftMargin = dp(8);
                    if (i < Math.min(6, row.items.size())) {
                        l.addView(quickTile(row.items, i, row.source), tp);
                    } else {
                        l.addView(new View(this), tp);
                    }
                }
                return;
            }
            case Row.GREETING: {
                l.setPadding(dp(16), dp(14), dp(6), dp(6));
                TextView t = display(row.text, 30);
                l.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                if (!row.noMenu && mTab == TAB_HOME) {
                    ImageView menu = iconButton(R.drawable.ic_phone_settings, this::appMenu);
                    l.addView(menu, new LinearLayout.LayoutParams(dp(44), dp(44)));
                }
                return;
            }
            case Row.TITLE: {
                l.setPadding(dp(16), dp(24), dp(8), dp(12));
                TextView t = display(row.text, 21);
                t.setSingleLine(true);
                l.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                if (row.more != null) {
                    TextView more = text(getString(R.string.sydify_see_all), 13, true);
                    more.setTextColor(MINT);
                    more.setPadding(dp(10), dp(6), dp(10), dp(6));
                    more.setBackground(ripple(true));
                    more.setOnClickListener(x -> row.more.run());
                    l.addView(more);
                }
                return;
            }
            case Row.TRACK:
                bindTrack(l, row);
                return;
            case Row.ITEM:
                bindItemRow(l, row.item);
                return;
            case Row.TOP:
                bindTop(l, row.item);
                return;
            case Row.ENTRY: {
                l.setPadding(dp(16), dp(8), dp(12), dp(8));
                l.setBackground(ripple(false));
                l.setOnClickListener(x -> row.onClick.run());
                if (row.image != null) {
                    ImageView art = art(dp(56), false);
                    load(art, row.image);
                    l.addView(art, new LinearLayout.LayoutParams(dp(56), dp(56)));
                } else {
                    FrameLayout tile = new FrameLayout(this);
                    // Liked songs: a mint tile with an ink heart; the others ink with a mint icon (Sydify's colors)
                    GradientDrawable bg = row.accent
                            ? new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{MINT_HI, MINT})
                            : new GradientDrawable();
                    if (!row.accent) bg.setColor(SURFACE2);
                    bg.setCornerRadius(dp(8));
                    tile.setBackground(bg);
                    ImageView icon = new ImageView(this);
                    icon.setImageResource(row.icon != 0 ? row.icon : R.drawable.ic_phone_playlist);
                    icon.setImageTintList(ColorStateList.valueOf(row.accent ? INK : MINT));
                    tile.addView(icon, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
                    l.addView(tile, new LinearLayout.LayoutParams(dp(56), dp(56)));
                }
                l.addView(twoLines(row.text, row.subtitle, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                return;
            }
            case Row.SUGGESTION: {
                l.setPadding(dp(16), dp(10), dp(16), dp(10));
                l.setBackground(ripple(false));
                l.setOnClickListener(x -> row.onClick.run());
                ImageView icon = new ImageView(this);
                icon.setImageResource(row.recent ? R.drawable.ic_phone_history : R.drawable.ic_phone_search);
                icon.setImageTintList(ColorStateList.valueOf(color(R.color.phone_text_2)));
                l.addView(icon, new LinearLayout.LayoutParams(dp(22), dp(22)));
                TextView t = text(row.text, 15, false);
                t.setPadding(dp(16), 0, 0, 0);
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                l.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                if (row.recent) {
                    ImageView x = iconButton(R.drawable.ic_phone_close, () -> {
                        forget(row.text);
                        ((SearchScreen) mStacks[TAB_SEARCH].getLast()).showRecent();
                    });
                    l.addView(x, new LinearLayout.LayoutParams(dp(36), dp(36)));
                }
                return;
            }
            case Row.FOOTNOTE: {
                l.setPadding(dp(16), dp(10), dp(16), dp(6));
                TextView t = text(row.text, 13, false);
                t.setTextColor(color(R.color.phone_text_2));
                t.setMaxLines(8);
                t.setEllipsize(TextUtils.TruncateAt.END);
                l.addView(t);
                return;
            }
            case Row.PLAY_BUTTONS: {
                l.setPadding(dp(16), dp(4), dp(16), dp(8));
                l.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                l.addView(iconButton(R.drawable.ic_phone_mode_shuffle, () -> playList(row.items, 0, row.text, true)),
                        new LinearLayout.LayoutParams(dp(48), dp(48)));
                l.addView(playButton(() -> playList(row.items, 0, row.text, false)), playParams());
                return;
            }
            default:
        }
    }

    private void bindTrack(LinearLayout l, Row row) {
        Item item = row.item;
        boolean playing = item.videoId != null && item.videoId.equals(playingId());
        l.setPadding(dp(16), dp(7), dp(4), dp(7));
        l.setBackground(ripple(false));
        l.setOnClickListener(x -> playList(row.items, row.index, row.source, false));
        l.setOnLongClickListener(x -> {
            songMenu(item);
            return true;
        });
        if (row.numbered) {
            TextView n = text(String.valueOf(item.index >= 0 ? item.index + 1 : row.index + 1), 15, false);
            n.setTextColor(playing ? color(R.color.phone_accent) : color(R.color.phone_text_2));
            n.setGravity(Gravity.CENTER);
            l.addView(n, new LinearLayout.LayoutParams(dp(28), ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            ImageView art = art(dp(48), false);
            art.setOutlineProvider(roundedOutline(dp(6)));
            load(art, item.thumb);
            l.addView(art, new LinearLayout.LayoutParams(dp(48), dp(48)));
        }
        String sub = item.subtitle;
        if (TextUtils.isEmpty(sub)) sub = item.artist;
        if (row.numbered && !TextUtils.isEmpty(item.artist)) sub = item.artist;
        LinearLayout lines = twoLines(item.title, sub, playing);
        if (item.isVideo) {
            TextView title = (TextView) lines.getChildAt(0);
            title.setCompoundDrawablePadding(dp(6));
        }
        l.addView(lines, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (!TextUtils.isEmpty(item.duration) && row.numbered) {
            TextView d = text(item.duration, 13, false);
            d.setTextColor(color(R.color.phone_text_2));
            l.addView(d);
        }
        l.addView(iconButton(R.drawable.ic_phone_more, () -> songMenu(item)), new LinearLayout.LayoutParams(dp(44), dp(44)));
    }

    private void bindItemRow(LinearLayout l, Item item) {
        l.setPadding(dp(16), dp(7), dp(12), dp(7));
        l.setBackground(ripple(false));
        l.setOnClickListener(x -> open(item));
        boolean round = item.kind == SydifyMusic.ARTIST;
        ImageView art = art(dp(56), round);
        load(art, item.thumb);
        l.addView(art, new LinearLayout.LayoutParams(dp(56), dp(56)));
        l.addView(twoLines(item.title, item.subtitle, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    /** Search's top result: a big card with its art, name and kind (and Play for a song) */
    private void bindTop(LinearLayout l, Item item) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(18), dp(18), dp(18));
        card.setBackground(rounded(CARD, dp(16)));
        card.setOnClickListener(x -> open(item));
        boolean round = item.kind == SydifyMusic.ARTIST;
        ImageView art = art(dp(96), round);
        if (!round) art.setOutlineProvider(roundedOutline(dp(12)));
        load(art, item.thumb);
        card.addView(art, new LinearLayout.LayoutParams(dp(96), dp(96)));
        TextView title = display(item.title, 26);
        title.setPadding(0, dp(14), 0, dp(2));
        title.setMaxLines(2);
        card.addView(title);
        LinearLayout bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        String kind = getString(item.kind == SydifyMusic.ARTIST ? R.string.sydify_artist : item.kind == SydifyMusic.ALBUM
                ? R.string.sydify_album : item.kind == SydifyMusic.PLAYLIST ? R.string.sydify_playlist : R.string.sydify_song);
        TextView chip = text(kind, 12, true);
        chip.setPadding(dp(10), dp(4), dp(10), dp(4));
        chip.setBackground(rounded(PANEL, dp(12)));
        bottom.addView(chip);
        TextView sub = text(item.subtitle, 13, false);
        sub.setTextColor(color(R.color.phone_text_2));
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(dp(8), 0, dp(8), 0);
        bottom.addView(sub, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (item.isSong()) {
            bottom.addView(playButton(() -> playRadio(item)), playParams());
        }
        card.addView(bottom);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(16), 0, dp(16), dp(4));
        l.addView(card, lp);
    }

    /** The banner of an album, playlist or artist page */
    private void bindHeader(LinearLayout v, Page page, PageScreen owner) {
        v.removeAllViews();
        boolean artist = page.kind == SydifyMusic.ARTIST;
        int width = getResources().getDisplayMetrics().widthPixels;
        if (artist) {
            // The artist's photo across the top, their name over it
            FrameLayout banner = new FrameLayout(this);
            ImageView photo = new ImageView(this);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            photo.setBackgroundColor(color(R.color.phone_surface));
            load(photo, SydifyMusic.sized(page.thumb, 1080));
            banner.addView(photo, match());
            View scrim = new View(this);
            scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{withAlpha(BG, 0.3f), withAlpha(BG, 0.05f), withAlpha(BG, 0.6f), BG}));
            banner.addView(scrim, match());
            TextView name = display(page.title, page.title != null && page.title.length() > 16 ? 38 : 48);
            name.setMaxLines(2);
            name.setLetterSpacing(-0.03f);
            FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
            np.setMargins(dp(16), 0, dp(16), dp(8));
            banner.addView(name, np);
            v.addView(banner, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (width * 0.78f)));
        } else {
            // The art behind it all, blurred, fading into the page; the square art on it, then kind and title
            // (the desktop app's big banner)
            FrameLayout top = new FrameLayout(this);
            ImageView glow = new ImageView(this);
            glow.setScaleType(ImageView.ScaleType.CENTER_CROP);
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                glow.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(dp(40), dp(40),
                        android.graphics.Shader.TileMode.CLAMP));
                load(glow, page.thumb);
            } else {
                load(glow, SydifyMusic.sized(page.thumb, 48)); // a tiny picture, stretched: blurred enough
            }
            glow.setAlpha(0.8f);
            top.addView(glow, match());
            View scrim = new View(this);
            scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{withAlpha(BG, 0.15f), withAlpha(BG, 0.35f), withAlpha(BG, 0.85f), BG}));
            top.addView(scrim, match());
            LinearLayout inner = new LinearLayout(this);
            inner.setOrientation(LinearLayout.VERTICAL);
            inner.setPadding(dp(16), mTopInset + dp(60), dp(16), dp(8));
            ImageView art = art(0, false);
            art.setOutlineProvider(roundedOutline(dp(14)));
            art.setElevation(dp(16));
            load(art, page.thumb);
            int size = (int) (width * 0.62f);
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(size, size);
            ap.gravity = Gravity.CENTER_HORIZONTAL;
            ap.bottomMargin = dp(20);
            inner.addView(art, ap);
            String kind = getString(page.kind == SydifyMusic.ALBUM ? R.string.sydify_album : R.string.sydify_playlist);
            TextView kindView = text(kind, 13, true);
            kindView.setTextColor(0xFFE3E7EF);
            inner.addView(kindView);
            TextView title = display(page.title, page.title != null && page.title.length() > 24 ? 28 : 36);
            title.setPadding(0, dp(2), 0, 0);
            title.setMaxLines(3);
            title.setLetterSpacing(-0.02f);
            inner.addView(title);
            top.addView(inner, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            v.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(16), dp(4), dp(16), 0);
        if (!artist && !TextUtils.isEmpty(page.artist)) {
            TextView by = text(page.artist, 14, true);
            by.setTextColor(TEXT);
            if (page.artistId != null) {
                by.setOnClickListener(x -> push(new PageScreen(page.artistId, null, page.artist, null, SydifyMusic.ARTIST)));
            }
            by.setPadding(0, dp(4), 0, dp(2));
            info.addView(by);
        }
        String sub = artist ? page.subtitle : joinDot(page.subtitle, page.kind == SydifyMusic.PLAYLIST ? page.second : null);
        if (!artist && sub != null) {
            // The banner already says "Album" or "Playlist": not again at the start of the line under it
            String kind = getString(page.kind == SydifyMusic.ALBUM ? R.string.sydify_album : R.string.sydify_playlist);
            for (String sep : new String[]{" • ", " · "}) {
                if (sub.regionMatches(true, 0, kind + sep, 0, kind.length() + sep.length())) {
                    sub = sub.substring(kind.length() + sep.length());
                }
            }
            if (sub.equalsIgnoreCase(kind)) sub = null;
        }
        if (!TextUtils.isEmpty(sub)) {
            TextView s = text(sub, 13, false);
            s.setTextColor(color(R.color.phone_text_2));
            s.setMaxLines(2);
            info.addView(s);
        }
        if (!artist && !TextUtils.isEmpty(page.description) && page.kind == SydifyMusic.PLAYLIST) {
            TextView d = text(page.description, 13, false);
            d.setTextColor(color(R.color.phone_text_2));
            d.setMaxLines(2);
            d.setEllipsize(TextUtils.TruncateAt.END);
            d.setPadding(0, dp(4), 0, 0);
            info.addView(d);
        }
        v.addView(info);
        // Buttons: (artist radio), shuffle, and the big Play
        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        buttons.setPadding(dp(8), dp(4), dp(16), dp(6));
        boolean hasSongs = owner != null && owner.mPage != null && !owner.mPage.tracks.isEmpty();
        if (artist && page.radioId != null) {
            TextView radio = pill(getString(R.string.sydify_radio), false);
            radio.setOnClickListener(x -> {
                // The artist's radio, from their most popular song
                if (owner != null && owner.mPage != null && !owner.mPage.tracks.isEmpty()) {
                    Video first = toVideo(owner.mPage.tracks.get(0));
                    first.playlistId = page.radioId;
                    first.playlistIndex = 0;
                    Playlist.instance().clear();
                    start(first, page.title);
                }
            });
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rp.leftMargin = dp(8);
            buttons.addView(radio, rp);
        }
        View spacer = new View(this);
        buttons.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        if (hasSongs) {
            if (page.kind != SydifyMusic.ARTIST) {
                ImageView all = iconButton(R.drawable.ic_phone_download, () -> onDownloadButton(owner));
                all.setContentDescription(getString(R.string.sydify_download_all));
                owner.mDownloadBtn = all;
                owner.mDownloadShown = null;
                buttons.addView(all, new LinearLayout.LayoutParams(dp(48), dp(48)));
                checkSaved(owner);
            }
            buttons.addView(iconButton(R.drawable.ic_phone_mode_shuffle, () -> owner.play(true)), new LinearLayout.LayoutParams(dp(48), dp(48)));
            ImageView big = (ImageView) playButton(() -> {
                com.google.android.exoplayer2.SimpleExoPlayer exo = PhonePlaybackActivity.currentExoPlayer();
                if (exo != null && pagePlaying(owner)) {
                    exo.setPlayWhenReady(!exo.getPlayWhenReady()); // its songs are playing: pause or go on
                } else {
                    owner.play(false);
                }
                refreshBigPlay();
            });
            owner.mBigPlay = big;
            buttons.addView(big, playParams());
        }
        v.addView(buttons);
    }

    /** Cards of a carousel */
    private final class CardAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private Shelf mShelf;

        void set(Shelf shelf) {
            if (mShelf != shelf) {
                mShelf = shelf;
                notifyDataSetChanged();
            }
        }

        @Override
        public int getItemCount() {
            return mShelf != null ? mShelf.items.size() : 0;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout card = new LinearLayout(SydifyActivity.this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(6), dp(4), dp(6), dp(4));
            card.setLayoutParams(new RecyclerView.LayoutParams(dp(156), ViewGroup.LayoutParams.WRAP_CONTENT));
            card.setBackground(ripple(false));
            ImageView art = art(dp(144), false);
            card.addView(art, new LinearLayout.LayoutParams(dp(144), dp(144)));
            TextView title = text("", 14, true);
            title.setSingleLine(false);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setPadding(0, dp(8), 0, 0);
            card.addView(title);
            TextView sub = text("", 12, false);
            sub.setTextColor(color(R.color.phone_text_2));
            sub.setMaxLines(2);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            sub.setPadding(0, dp(2), 0, 0);
            card.addView(sub);
            return new RecyclerView.ViewHolder(card) {
            };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Item item = mShelf.items.get(position);
            LinearLayout card = (LinearLayout) holder.itemView;
            ImageView art = (ImageView) card.getChildAt(0);
            boolean round = item.kind == SydifyMusic.ARTIST;
            art.setClipToOutline(true);
            art.setOutlineProvider(round ? CIRCLE : roundedOutline(dp(12)));
            load(art, item.thumb);
            TextView title = (TextView) card.getChildAt(1);
            title.setText(item.title);
            title.setGravity(round ? Gravity.CENTER_HORIZONTAL : Gravity.START);
            boolean playing = item.videoId != null && item.videoId.equals(playingId());
            title.setTextColor(playing ? color(R.color.phone_accent) : color(R.color.phone_text));
            TextView sub = (TextView) card.getChildAt(2);
            sub.setText(round ? getString(R.string.sydify_artist) : item.subtitle);
            sub.setGravity(round ? Gravity.CENTER_HORIZONTAL : Gravity.START);
            card.setOnClickListener(x -> {
                if (item.isSong()) {
                    // A song card plays the shelf from it (Quick picks, a chart)
                    playList(mShelf.items, position, mShelf.title, false);
                } else {
                    open(item);
                }
            });
            card.setOnLongClickListener(x -> {
                if (item.isSong()) {
                    songMenu(item);
                    return true;
                }
                return false;
            });
        }
    }

    // endregion

    // region Recent searches

    private List<String> recentSearches() {
        String saved = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_RECENT, "");
        List<String> out = new ArrayList<>();
        if (!saved.isEmpty()) out.addAll(Arrays.asList(saved.split("\n")));
        return out;
    }

    private void remember(String q) {
        List<String> recent = recentSearches();
        recent.remove(q);
        recent.add(0, q);
        while (recent.size() > 12) recent.remove(recent.size() - 1);
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_RECENT, TextUtils.join("\n", recent)).apply();
    }

    private void forget(String q) {
        List<String> recent = recentSearches();
        recent.remove(q);
        SharedPreferences.Editor e = getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        e.putString(KEY_RECENT, TextUtils.join("\n", recent)).apply();
    }

    // endregion

    // region Views

    private static final ViewOutlineProvider CIRCLE = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            outline.setOval(0, 0, view.getWidth(), view.getHeight());
        }
    };

    private static ViewOutlineProvider roundedOutline(int radius) {
        return new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        };
    }

    private ImageView art(int size, boolean round) {
        ImageView art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setBackgroundColor(color(R.color.phone_surface_2));
        art.setClipToOutline(true);
        art.setOutlineProvider(round ? CIRCLE : roundedOutline(dp(8)));
        return art;
    }

    private void load(ImageView view, String url) {
        if (isDestroyed()) return;
        if (url == null) {
            Glide.with(this).clear(view);
            view.setImageDrawable(null);
            return;
        }
        Glide.with(this).load(url).into(view);
    }

    private LinearLayout twoLines(String title, String subtitle, boolean accent) {
        LinearLayout lines = new LinearLayout(this);
        lines.setOrientation(LinearLayout.VERTICAL);
        lines.setPadding(dp(12), 0, dp(4), 0);
        TextView t = text(title, 15, true);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTextColor(accent ? MINT : TEXT);
        lines.addView(t);
        if (!TextUtils.isEmpty(subtitle)) {
            TextView s = text(subtitle, 13, false);
            s.setSingleLine(true);
            s.setEllipsize(TextUtils.TruncateAt.END);
            s.setTextColor(color(R.color.phone_text_2));
            s.setPadding(0, dp(2), 0, 0);
            lines.addView(s);
        }
        return lines;
    }

    private TextView text(String text, int sp, boolean medium) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color(R.color.phone_text));
        t.setTypeface(medium ? mSemi : mRegular);
        t.setIncludeFontPadding(true);
        return t;
    }

    private TextView display(String text, int sp) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color(R.color.phone_text));
        t.setTypeface(mDisplay);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private TextView pill(String text, boolean filled) {
        TextView b = text(text, 14, true);
        b.setPadding(dp(20), dp(9), dp(20), dp(9));
        if (filled) {
            b.setTextColor(INK);
            b.setBackground(rounded(MINT, dp(20)));
        } else {
            GradientDrawable d = rounded(Color.TRANSPARENT, dp(20));
            d.setStroke(dp(1), LINE);
            b.setBackground(d);
        }
        return b;
    }

    private ImageView iconButton(int icon, Runnable onClick) {
        ImageView b = new ImageView(this);
        b.setImageResource(icon);
        b.setImageTintList(ColorStateList.valueOf(color(R.color.phone_text_2)));
        b.setPadding(dp(11), dp(11), dp(11), dp(11));
        b.setBackground(ripple(true));
        b.setOnClickListener(x -> onClick.run());
        return b;
    }

    /** The big round Play in mint */
    private View playButton(Runnable onClick) {
        ImageView b = new ImageView(this);
        b.setImageResource(R.drawable.ic_phone_play);
        b.setImageTintList(ColorStateList.valueOf(INK));
        b.setPadding(dp(15), dp(15), dp(15), dp(15));
        b.setBackground(circle(MINT));
        b.setElevation(dp(2));
        b.setContentDescription(getString(R.string.phone_music_play));
        b.setOnClickListener(x -> {
            x.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80).withEndAction(() ->
                    x.animate().scaleX(1f).scaleY(1f).setDuration(120).start()).start();
            onClick.run();
        });
        return b;
    }

    private LinearLayout.LayoutParams playParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(56), dp(56));
        lp.leftMargin = dp(8);
        return lp;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private GradientDrawable circle(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    private android.graphics.drawable.Drawable ripple(boolean borderless) {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(borderless ? android.R.attr.selectableItemBackgroundBorderless
                : android.R.attr.selectableItemBackground, tv, true);
        return tv.resourceId != 0 ? getDrawable(tv.resourceId) : null;
    }

    private void toast(String text) {
        android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_SHORT).show();
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        View focus = getCurrentFocus();
        if (imm != null && focus != null) {
            imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
            focus.clearFocus();
        }
    }

    private static String joinDot(String a, String b) {
        if (TextUtils.isEmpty(a)) return b;
        if (TextUtils.isEmpty(b)) return a;
        return a + " • " + b;
    }

    /** The phone app's color names, in Sydify's colors (always its dark ink and mint) */
    private int color(int res) {
        if (res == R.color.phone_bg) return BG;
        if (res == R.color.phone_surface) return CARD;
        if (res == R.color.phone_surface_2) return SURFACE2;
        if (res == R.color.phone_text) return TEXT;
        if (res == R.color.phone_text_2) return TEXT2;
        if (res == R.color.phone_icon_inactive) return TEXT3;
        if (res == R.color.phone_accent) return MINT;
        return getResources().getColor(res);
    }

    /** A Quick picks tile: art on the left, title beside it, on a card (the desktop's .qtile) */
    private View quickTile(List<Item> items, int index, String source) {
        Item item = items.get(index);
        boolean playing = item.videoId != null && item.videoId.equals(playingId());
        LinearLayout tile = new LinearLayout(this);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(withAlpha(TEXT, 0.12f)),
                rounded(CARD, dp(8)), rounded(Color.WHITE, dp(8))));
        tile.setClipToOutline(true);
        tile.setOutlineProvider(roundedOutline(dp(8)));
        ImageView art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setBackgroundColor(SURFACE2);
        load(art, item.thumb);
        tile.addView(art, new LinearLayout.LayoutParams(dp(56), dp(56)));
        TextView t = text(item.title, 13, true);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTextColor(playing ? MINT : TEXT);
        t.setPadding(dp(10), 0, dp(8), 0);
        tile.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tile.setOnClickListener(x -> playList(items, index, source, false));
        tile.setOnLongClickListener(x -> {
            songMenu(item);
            return true;
        });
        return tile;
    }

    /** Sydify's logo, drawn: a mint disc with four ink bars over a faint line (the desktop app's icon) */
    private static final class SydifyLogo extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint mPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        @Override
        public void draw(@NonNull android.graphics.Canvas canvas) {
            android.graphics.Rect b = getBounds();
            float u = Math.min(b.width(), b.height()) / 100f;
            canvas.save();
            canvas.translate(b.left, b.top);
            mPaint.setColor(MINT);
            canvas.drawCircle(50 * u, 50 * u, 48 * u, mPaint);
            mPaint.setColor(INK);
            float[][] bars = {{24, 48, 20}, {38, 34, 34}, {52, 41, 27}, {66, 27, 41}};
            for (float[] bar : bars) {
                canvas.drawRoundRect(bar[0] * u, bar[1] * u, (bar[0] + 9) * u, (bar[1] + bar[2]) * u, 4.5f * u, 4.5f * u, mPaint);
            }
            mPaint.setColor(withAlpha(INK, 0.35f));
            canvas.drawRoundRect(24 * u, 73 * u, 75 * u, 78 * u, 2.5f * u, 2.5f * u, mPaint);
            canvas.restore();
        }

        @Override
        public void setAlpha(int alpha) {
            mPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter filter) {
            mPaint.setColorFilter(filter);
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    private static int withAlpha(int color, float alpha) {
        return (color & 0x00FFFFFF) | (Math.round(alpha * 255) << 24);
    }

    private static int blend(int from, int to, float t) {
        int r = (int) (Color.red(from) + (Color.red(to) - Color.red(from)) * t);
        int g = (int) (Color.green(from) + (Color.green(to) - Color.green(from)) * t);
        int b = (int) (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t);
        return Color.rgb(r, g, b);
    }

    private int dp(float v) {
        return Math.round(v * mD);
    }

    private static FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    // endregion
}
