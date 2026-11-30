package com.liskovsoft.smartyoutubetv2.tv.phone;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.res.ResourcesCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.phone.PhoneDownloadsActivity.Item;
import com.liskovsoft.smartyoutubetv2.tv.phone.SydifyOffline.OfflineList;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sydify's Downloads: the downloaded playlists and albums (Download all), then all the songs. A playlist opens with
 * its saved songs in its order, to play or shuffle offline. Select (or a long press) picks songs to delete together;
 * a playlist can be deleted with its songs.
 */
public class SydifyDownloadsActivity extends PhoneActivity {
    private static final int REQUEST_DELETE = 4802;
    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor();

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Adapter mAdapter = new Adapter();
    private RecyclerView mList;
    private TextView mTitle;
    private TextView mAction;
    private ImageView mBack;
    private LinearLayout mSelectBar;
    private TextView mSelectAll;
    private TextView mDeleteSelected;
    private Typeface mDisplay;
    private Typeface mRegular;
    private Typeface mSemi;

    /** All the downloaded songs, newest first */
    private List<Song> mSongs = new ArrayList<>();
    /** The downloaded lists with at least one song saved */
    private List<OfflineList> mLists = new ArrayList<>();
    /** The list open now, or null for the main page */
    private String mOpenList;
    private boolean mSelecting;
    private final Set<String> mSelected = new LinkedHashSet<>(); // uris
    private boolean mLoaded;
    private int mGeneration;
    private List<Item> mPendingDelete;

    private static final class Song {
        final Item item;
        final String videoId;
        final String author;

        Song(Item item, String videoId, String author) {
            this.item = item;
            this.videoId = videoId;
            this.author = author;
        }
    }

    private final ContentObserver mObserver = new ContentObserver(mHandler) {
        @Override
        public void onChange(boolean selfChange) {
            mHandler.removeCallbacks(mReload);
            mHandler.postDelayed(mReload, 400);
        }
    };
    private final Runnable mReload = this::load;

    static void open(android.app.Activity activity) {
        activity.startActivity(new Intent(activity, SydifyDownloadsActivity.class),
                android.app.ActivityOptions.makeCustomAnimation(activity, R.anim.phone_screen_open_enter, R.anim.phone_hold).toBundle());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mDisplay = font(R.font.sydify_grotesk_bold, Typeface.DEFAULT_BOLD);
        mRegular = font(R.font.sydify_inter_regular, Typeface.DEFAULT);
        mSemi = font(R.font.sydify_inter_semibold, Typeface.DEFAULT_BOLD);
        if (savedInstanceState != null) mOpenList = savedInstanceState.getString("list");

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(SydifyActivity.BG);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(4), dp(6), dp(8), dp(6));
        mBack = iconButton(R.drawable.ic_phone_back, this::onBackPressed);
        bar.addView(mBack, new LinearLayout.LayoutParams(dp(48), dp(48)));
        mTitle = text(20, SydifyActivity.TEXT, mDisplay);
        mTitle.setSingleLine(true);
        mTitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = dp(4);
        bar.addView(mTitle, tp);
        mAction = pill(getString(R.string.sydify_select), false, () -> setSelecting(!mSelecting));
        bar.addView(mAction, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
        root.addView(bar);

        mList = new RecyclerView(this);
        mList.setLayoutManager(new LinearLayoutManager(this));
        mList.setAdapter(mAdapter);
        mList.setClipToPadding(false);
        mList.setPadding(0, 0, 0, dp(24));
        root.addView(mList, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        mSelectBar = new LinearLayout(this);
        mSelectBar.setOrientation(LinearLayout.HORIZONTAL);
        mSelectBar.setGravity(Gravity.CENTER_VERTICAL);
        mSelectBar.setBackgroundColor(SydifyActivity.PANEL);
        mSelectBar.setPadding(dp(16), dp(10), dp(16), dp(10));
        mSelectAll = pill(getString(R.string.sydify_select_all), false, this::toggleSelectAll);
        mSelectBar.addView(mSelectAll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        mSelectBar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        mDeleteSelected = pill(getString(R.string.sydify_delete), true, this::confirmDeleteSelected);
        mSelectBar.addView(mDeleteSelected, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        mSelectBar.setVisibility(View.GONE);
        root.addView(mSelectBar);

        setContentView(root);
        applyInsets(root, bar, mSelectBar);
        darkBars();
        rebuild();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("list", mOpenList);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (Build.VERSION.SDK_INT >= 29) {
            getContentResolver().registerContentObserver(MediaStore.Downloads.EXTERNAL_CONTENT_URI, true, mObserver);
        }
    }

    @Override
    protected void onStop() {
        if (Build.VERSION.SDK_INT >= 29) getContentResolver().unregisterContentObserver(mObserver);
        mHandler.removeCallbacks(mReload);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        darkBars();
        load();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) darkBars(); // light icons on Sydify's ink, also in SydTube's light appearance
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.phone_screen_close_enter, R.anim.phone_screen_close_exit);
    }

    @Override
    public void onBackPressed() {
        if (mSelecting) {
            setSelecting(false);
        } else if (mOpenList != null) {
            mOpenList = null;
            rebuild();
            mList.scrollToPosition(0);
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected boolean hasPendingActions() {
        return false;
    }

    @Override
    protected void onListScrollEnd(Video lastVideo) {
    }

    // region Loading

    private void load() {
        int generation = ++mGeneration;
        android.content.Context app = getApplicationContext();
        LOADER.execute(() -> {
            List<Song> songs = new ArrayList<>();
            for (Item item : PhoneDownloadsActivity.musicLibrary(app)) {
                PhoneDownloadDetails details = PhoneDownloadDetails.read(app, item.uri, item.title);
                songs.add(new Song(item, details.videoId, !TextUtils.isEmpty(details.author) ? details.author : item.author));
            }
            List<OfflineList> lists = SydifyOffline.lists(app);
            mHandler.post(() -> {
                if (generation != mGeneration || isFinishing() || isDestroyed()) return;
                mSongs = songs;
                mLists = lists;
                mLoaded = true;
                Set<String> present = new HashSet<>();
                for (Song s : songs) present.add(s.item.uri.toString());
                mSelected.retainAll(present);
                rebuild();
            });
        });
    }

    /** The saved songs of a list, in its order */
    private List<Song> songsOf(OfflineList list) {
        Map<String, Song> byId = new HashMap<>();
        for (Song s : mSongs) {
            if (s.videoId != null && !byId.containsKey(s.videoId)) byId.put(s.videoId, s);
        }
        List<Song> out = new ArrayList<>();
        for (String id : list.songs) {
            Song s = byId.get(id);
            if (s != null) out.add(s);
        }
        return out;
    }

    private OfflineList list(String id) {
        for (OfflineList l : mLists) {
            if (l.id.equals(id)) return l;
        }
        return null;
    }

    /** The songs shown now: the open list's, or all of them */
    private List<Song> shownSongs() {
        OfflineList open = mOpenList != null ? list(mOpenList) : null;
        return open != null ? songsOf(open) : mSongs;
    }

    // endregion

    // region Rows

    private static final int T_HEADER = 0;
    private static final int T_LABEL = 1;
    private static final int T_LIST = 2;
    private static final int T_SONG = 3;
    private static final int T_EMPTY = 4;

    private static final class Row {
        final int type;
        String text;
        OfflineList list;
        List<Song> songs; // a list's saved songs; for a song, the songs it plays with
        Song song;
        int index;

        Row(int type) {
            this.type = type;
        }
    }

    private final List<Row> mRows = new ArrayList<>();

    private void rebuild() {
        mRows.clear();
        OfflineList open = mOpenList != null ? list(mOpenList) : null;
        if (mOpenList != null && open == null && mLoaded) mOpenList = null;
        if (open != null) {
            List<Song> songs = songsOf(open);
            mTitle.setText(open.title);
            Row header = new Row(T_HEADER);
            header.list = open;
            header.songs = songs;
            mRows.add(header);
            addSongs(songs);
        } else {
            mTitle.setText(R.string.sydify_downloads);
            List<Row> lists = new ArrayList<>();
            for (OfflineList l : mLists) {
                List<Song> saved = songsOf(l);
                if (saved.isEmpty()) continue;
                Row r = new Row(T_LIST);
                r.list = l;
                r.songs = saved;
                lists.add(r);
            }
            if (!lists.isEmpty() && !mSelecting) {
                mRows.add(label(getString(R.string.sydify_downloads_playlists)));
                mRows.addAll(lists);
            }
            if (!mSongs.isEmpty()) {
                long bytes = 0;
                for (Song s : mSongs) bytes += s.item.size;
                mRows.add(label(getResources().getQuantityString(R.plurals.sydify_downloads_songs, mSongs.size(), mSongs.size(),
                        Formatter.formatShortFileSize(this, bytes))));
                addSongs(mSongs);
            } else if (mLoaded) {
                mRows.add(new Row(T_EMPTY));
            }
        }
        mAction.setVisibility(shownSongs().isEmpty() ? View.GONE : View.VISIBLE);
        mAction.setText(mSelecting ? R.string.sydify_done : R.string.sydify_select);
        updateSelectBar();
        mAdapter.notifyDataSetChanged();
    }

    private Row label(String text) {
        Row r = new Row(T_LABEL);
        r.text = text;
        return r;
    }

    private void addSongs(List<Song> songs) {
        for (int i = 0; i < songs.size(); i++) {
            Row r = new Row(T_SONG);
            r.song = songs.get(i);
            r.songs = songs;
            r.index = i;
            mRows.add(r);
        }
    }

    private final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override
        public int getItemViewType(int position) {
            return mRows.get(position).type;
        }

        @Override
        public int getItemCount() {
            return mRows.size();
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            View v;
            if (type == T_LABEL) {
                TextView t = text(13, SydifyActivity.TEXT2, mSemi);
                t.setPadding(dp(16), dp(18), dp(16), dp(8));
                t.setAllCaps(true);
                t.setLetterSpacing(0.06f);
                v = t;
            } else if (type == T_EMPTY || type == T_HEADER) {
                v = new LinearLayout(SydifyDownloadsActivity.this);
                ((LinearLayout) v).setOrientation(LinearLayout.VERTICAL);
            } else {
                LinearLayout l = new LinearLayout(SydifyDownloadsActivity.this);
                l.setOrientation(LinearLayout.HORIZONTAL);
                l.setGravity(Gravity.CENTER_VERTICAL);
                v = l;
            }
            v.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return new RecyclerView.ViewHolder(v) {
            };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Row row = mRows.get(position);
            switch (row.type) {
                case T_LABEL:
                    ((TextView) holder.itemView).setText(row.text);
                    break;
                case T_LIST:
                    bindList((LinearLayout) holder.itemView, row);
                    break;
                case T_SONG:
                    bindSong((LinearLayout) holder.itemView, row);
                    break;
                case T_HEADER:
                    bindHeader((LinearLayout) holder.itemView, row);
                    break;
                case T_EMPTY:
                    bindEmpty((LinearLayout) holder.itemView);
                    break;
            }
        }
    }

    private void bindList(LinearLayout l, Row row) {
        l.removeAllViews();
        l.setPadding(dp(16), dp(8), dp(4), dp(8));
        l.setBackground(ripple());
        ImageView cover = cover(56);
        PhoneDownloadArt.bind(cover, row.songs.get(0).item.uri);
        l.addView(cover, new LinearLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = text(16, SydifyActivity.TEXT, mSemi);
        title.setText(row.list.title);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(title);
        TextView sub = text(13, SydifyActivity.TEXT2, mRegular);
        sub.setText(countText(row.list, row.songs));
        texts.addView(sub);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = dp(14);
        l.addView(texts, tp);
        ImageView more = iconButton(R.drawable.ic_phone_more, null);
        more.setOnClickListener(v -> {
            PopupMenu menu = new PopupMenu(this, more);
            menu.getMenu().add(0, 1, 0, R.string.phone_downloads_play);
            menu.getMenu().add(0, 2, 1, R.string.sydify_downloads_delete_list);
            menu.setOnMenuItemClickListener(m -> {
                if (m.getItemId() == 1) play(row.songs, 0, false);
                else confirmDeleteList(row.list);
                return true;
            });
            menu.show();
        });
        l.addView(more, new LinearLayout.LayoutParams(dp(44), dp(44)));
        l.setOnClickListener(v -> {
            mOpenList = row.list.id;
            rebuild();
            mList.scrollToPosition(0);
        });
        l.setOnLongClickListener(v -> {
            confirmDeleteList(row.list);
            return true;
        });
    }

    /** "12 songs" or "12 of 20 songs" when some couldn't be saved or were deleted */
    private String countText(OfflineList list, List<Song> saved) {
        int all = list.songs.size();
        return saved.size() >= all ? getResources().getQuantityString(R.plurals.sydify_songs, saved.size(), saved.size())
                : getString(R.string.sydify_downloads_some, saved.size(), all);
    }

    private void bindHeader(LinearLayout v, Row row) {
        v.removeAllViews();
        v.setPadding(dp(16), dp(4), dp(16), dp(8));
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView cover = cover(120);
        if (!row.songs.isEmpty()) PhoneDownloadArt.bind(cover, row.songs.get(0).item.uri);
        top.addView(cover, new LinearLayout.LayoutParams(dp(120), dp(120)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView kind = text(12, SydifyActivity.TEXT2, mSemi);
        kind.setText(R.string.sydify_downloads_downloaded);
        kind.setAllCaps(true);
        texts.addView(kind);
        TextView title = text(24, SydifyActivity.TEXT, mDisplay);
        title.setText(row.list.title);
        title.setMaxLines(3);
        title.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(title);
        long bytes = 0;
        for (Song s : row.songs) bytes += s.item.size;
        TextView sub = text(13, SydifyActivity.TEXT2, mRegular);
        sub.setText(countText(row.list, row.songs) + " · " + Formatter.formatShortFileSize(this, bytes));
        texts.addView(sub);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = dp(16);
        top.addView(texts, tp);
        v.addView(top);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        buttons.setPadding(0, dp(14), 0, dp(4));
        ImageView delete = iconButton(R.drawable.ic_phone_delete, () -> confirmDeleteList(row.list));
        delete.setContentDescription(getString(R.string.sydify_downloads_delete_list));
        buttons.addView(delete, new LinearLayout.LayoutParams(dp(48), dp(48)));
        buttons.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        if (!row.songs.isEmpty()) {
            ImageView shuffle = iconButton(R.drawable.ic_phone_mode_shuffle, () -> play(row.songs, 0, true));
            buttons.addView(shuffle, new LinearLayout.LayoutParams(dp(48), dp(48)));
            ImageView play = new ImageView(this);
            play.setImageResource(R.drawable.ic_phone_play);
            play.setImageTintList(ColorStateList.valueOf(SydifyActivity.INK));
            play.setPadding(dp(15), dp(15), dp(15), dp(15));
            play.setBackground(circle(SydifyActivity.MINT));
            play.setContentDescription(getString(R.string.phone_music_play));
            play.setOnClickListener(x -> play(row.songs, 0, false));
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(dp(56), dp(56));
            pp.leftMargin = dp(8);
            buttons.addView(play, pp);
        }
        v.addView(buttons);
    }

    private void bindSong(LinearLayout l, Row row) {
        l.removeAllViews();
        Song song = row.song;
        String uri = song.item.uri.toString();
        boolean selected = mSelected.contains(uri);
        l.setPadding(dp(16), dp(7), dp(4), dp(7));
        l.setBackground(ripple());
        if (mSelecting) {
            ImageView check = new ImageView(this);
            check.setImageResource(R.drawable.ic_phone_check);
            check.setPadding(dp(4), dp(4), dp(4), dp(4));
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            if (selected) {
                ring.setColor(SydifyActivity.MINT);
                check.setImageTintList(ColorStateList.valueOf(SydifyActivity.INK));
            } else {
                ring.setColor(Color.TRANSPARENT);
                ring.setStroke(dp(2), SydifyActivity.TEXT3);
                check.setImageTintList(ColorStateList.valueOf(Color.TRANSPARENT));
            }
            check.setBackground(ring);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(24), dp(24));
            cp.rightMargin = dp(14);
            l.addView(check, cp);
        }
        ImageView cover = cover(48);
        PhoneDownloadArt.bind(cover, song.item.uri);
        l.addView(cover, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = text(15, SydifyActivity.TEXT, mSemi);
        title.setText(song.item.title);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(title);
        String meta = !TextUtils.isEmpty(song.author) ? song.author : "";
        if (song.item.durationMs > 0) {
            meta = (meta.isEmpty() ? "" : meta + " · ") + DateUtils.formatElapsedTime(song.item.durationMs / 1000);
        }
        if (!meta.isEmpty()) {
            TextView sub = text(13, SydifyActivity.TEXT2, mRegular);
            sub.setText(meta);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(sub);
        }
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = dp(12);
        l.addView(texts, tp);
        if (!mSelecting) {
            ImageView more = iconButton(R.drawable.ic_phone_more, null);
            more.setOnClickListener(v -> {
                PopupMenu menu = new PopupMenu(this, more);
                menu.getMenu().add(0, 1, 0, R.string.phone_downloads_play);
                menu.getMenu().add(0, 2, 1, R.string.sydify_select);
                menu.getMenu().add(0, 3, 2, R.string.phone_comment_delete);
                menu.setOnMenuItemClickListener(m -> {
                    if (m.getItemId() == 1) {
                        play(row.songs, row.index, false);
                    } else if (m.getItemId() == 2) {
                        mSelected.add(uri);
                        setSelecting(true);
                    } else {
                        confirmDelete(Collections.singletonList(song.item), song.item.title);
                    }
                    return true;
                });
                menu.show();
            });
            l.addView(more, new LinearLayout.LayoutParams(dp(44), dp(44)));
        } else {
            l.addView(new View(this), new LinearLayout.LayoutParams(dp(12), 1));
        }
        l.setOnClickListener(v -> {
            if (mSelecting) {
                if (!mSelected.remove(uri)) mSelected.add(uri);
                updateSelectBar();
                mAdapter.notifyItemChanged(mRows.indexOf(row));
            } else {
                play(row.songs, row.index, false);
            }
        });
        l.setOnLongClickListener(v -> {
            mSelected.add(uri);
            if (!mSelecting) setSelecting(true);
            else {
                updateSelectBar();
                mAdapter.notifyItemChanged(mRows.indexOf(row));
            }
            return true;
        });
    }

    private void bindEmpty(LinearLayout v) {
        v.removeAllViews();
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        v.setPadding(dp(32), dp(80), dp(32), dp(32));
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_phone_music_note);
        icon.setImageTintList(ColorStateList.valueOf(SydifyActivity.TEXT3));
        v.addView(icon, new LinearLayout.LayoutParams(dp(56), dp(56)));
        TextView title = text(18, SydifyActivity.TEXT, mSemi);
        title.setText(R.string.phone_downloads_music_empty_title);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(14), 0, dp(6));
        v.addView(title);
        TextView hint = text(14, SydifyActivity.TEXT2, mRegular);
        hint.setText(R.string.sydify_downloads_empty_hint);
        hint.setGravity(Gravity.CENTER);
        v.addView(hint);
    }

    // endregion

    // region Actions

    private void play(List<Song> songs, int start, boolean shuffle) {
        if (songs.isEmpty()) return;
        List<Song> order = new ArrayList<>(songs);
        Song first = order.get(Math.max(0, Math.min(start, order.size() - 1)));
        if (shuffle) {
            Collections.shuffle(order);
            first = order.get(0);
        }
        ArrayList<String> uris = new ArrayList<>();
        for (Song s : order) uris.add(s.item.uri.toString());
        PhoneLocalPlayerActivity.open(this, first.item, uris);
    }

    private void setSelecting(boolean on) {
        mSelecting = on;
        if (!on) mSelected.clear();
        mSelectBar.setVisibility(on ? View.VISIBLE : View.GONE);
        rebuild();
    }

    private void updateSelectBar() {
        int n = mSelected.size();
        mDeleteSelected.setText(n > 0 ? getString(R.string.sydify_delete_count, n) : getString(R.string.sydify_delete));
        mDeleteSelected.setEnabled(n > 0);
        mDeleteSelected.setAlpha(n > 0 ? 1f : 0.45f);
        List<Song> shown = shownSongs();
        boolean all = n > 0 && n >= shown.size();
        mSelectAll.setText(all ? R.string.sydify_select_none : R.string.sydify_select_all);
        if (mSelecting) {
            mTitle.setText(n > 0 ? getString(R.string.sydify_selected, n) : getString(R.string.sydify_select_songs));
        }
    }

    private void toggleSelectAll() {
        List<Song> shown = shownSongs();
        if (mSelected.size() >= shown.size()) {
            mSelected.clear();
        } else {
            for (Song s : shown) mSelected.add(s.item.uri.toString());
        }
        updateSelectBar();
        mAdapter.notifyDataSetChanged();
    }

    private void confirmDeleteSelected() {
        if (mSelected.isEmpty()) return;
        List<Item> items = new ArrayList<>();
        for (Song s : mSongs) {
            if (mSelected.contains(s.item.uri.toString())) items.add(s.item);
        }
        confirmDelete(items, getResources().getQuantityString(R.plurals.sydify_songs, items.size(), items.size()));
    }

    private void confirmDelete(List<Item> items, String what) {
        if (items.isEmpty()) return;
        dialog()
                .setTitle(items.size() == 1 ? getString(R.string.phone_downloads_delete_title) : getString(R.string.sydify_delete_songs_title, items.size()))
                .setMessage(items.size() == 1 ? what : getString(R.string.sydify_delete_songs_message))
                .setNegativeButton(R.string.phone_comment_delete_cancel, null)
                .setPositiveButton(R.string.phone_comment_delete, (d, w) -> delete(items))
                .show();
    }

    /** Deletes the list and its songs, except songs another downloaded list also has */
    private void confirmDeleteList(OfflineList list) {
        Set<String> elsewhere = new HashSet<>();
        for (OfflineList other : mLists) {
            if (!other.id.equals(list.id)) elsewhere.addAll(other.songs);
        }
        List<Item> items = new ArrayList<>();
        for (Song s : songsOf(list)) {
            if (s.videoId == null || !elsewhere.contains(s.videoId)) items.add(s.item);
        }
        dialog()
                .setTitle(getString(R.string.sydify_delete_list_title, list.title))
                .setMessage(getResources().getQuantityString(R.plurals.sydify_delete_list_message, items.size(), items.size()))
                .setNegativeButton(R.string.phone_comment_delete_cancel, null)
                .setPositiveButton(R.string.phone_comment_delete, (d, w) -> {
                    PhoneDownloads.cancel(list.id);
                    SydifyOffline.remove(this, list.id);
                    if (list.id.equals(mOpenList)) mOpenList = null;
                    if (items.isEmpty()) load();
                    else delete(items);
                })
                .show();
    }

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert);
    }

    private void delete(List<Item> items) {
        List<Item> refused = new ArrayList<>();
        int deleted = 0;
        for (Item item : items) {
            try {
                if ("file".equals(item.uri.getScheme())) {
                    if (!new File(item.uri.getPath()).delete()) throw new SecurityException("not deleted");
                } else {
                    getContentResolver().delete(item.uri, null, null);
                }
                PhoneDownloadDetails.remove(this, item.uri);
                deleted++;
            } catch (SecurityException e) {
                refused.add(item); // downloaded before a reinstall: Android asks first
            }
        }
        if (!refused.isEmpty() && Build.VERSION.SDK_INT >= 30) {
            try {
                List<Uri> uris = new ArrayList<>();
                for (Item item : refused) uris.add(item.uri);
                mPendingDelete = refused;
                startIntentSenderForResult(MediaStore.createDeleteRequest(getContentResolver(), uris).getIntentSender(),
                        REQUEST_DELETE, null, 0, 0, 0);
            } catch (Exception e) {
                mPendingDelete = null;
                Toast.makeText(this, R.string.phone_downloads_delete_failed, Toast.LENGTH_LONG).show();
            }
        } else if (!refused.isEmpty()) {
            Toast.makeText(this, R.string.phone_downloads_delete_failed, Toast.LENGTH_LONG).show();
        }
        if (deleted > 0) {
            Toast.makeText(this, getResources().getQuantityString(R.plurals.sydify_deleted, deleted, deleted), Toast.LENGTH_SHORT).show();
        }
        if (mSelecting) setSelecting(false);
        load();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_DELETE && mPendingDelete != null) {
            List<Item> items = mPendingDelete;
            mPendingDelete = null;
            if (resultCode == RESULT_OK) {
                for (Item item : items) PhoneDownloadDetails.remove(this, item.uri);
                Toast.makeText(this, getResources().getQuantityString(R.plurals.sydify_deleted, items.size(), items.size()),
                        Toast.LENGTH_SHORT).show();
            }
            load();
        }
    }

    // endregion

    // region Views

    private TextView text(int sp, int color, Typeface face) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(face);
        t.setIncludeFontPadding(true);
        return t;
    }

    /** A rounded button: mint when it's the main action */
    private TextView pill(String label, boolean primary, Runnable onClick) {
        TextView t = text(14, primary ? SydifyActivity.INK : SydifyActivity.TEXT, mSemi);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), 0, dp(16), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(20));
        bg.setColor(primary ? SydifyActivity.MINT : SydifyActivity.SURFACE2);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), bg, null));
        t.setOnClickListener(v -> onClick.run());
        return t;
    }

    private ImageView iconButton(int icon, Runnable onClick) {
        ImageView b = new ImageView(this);
        b.setImageResource(icon);
        b.setImageTintList(ColorStateList.valueOf(SydifyActivity.TEXT));
        b.setPadding(dp(11), dp(11), dp(11), dp(11));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, null));
        if (onClick != null) b.setOnClickListener(v -> onClick.run());
        return b;
    }

    private ImageView cover(int size) {
        ImageView v = new ImageView(this);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(size >= 100 ? 10 : 6));
        bg.setColor(SydifyActivity.CARD);
        v.setBackground(bg);
        v.setClipToOutline(true);
        return v;
    }

    private GradientDrawable circle(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    private android.graphics.drawable.Drawable ripple() {
        return new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, new android.graphics.drawable.ColorDrawable(Color.WHITE));
    }

    private Typeface font(int res, Typeface fallback) {
        try {
            Typeface t = ResourcesCompat.getFont(this, res);
            return t != null ? t : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    @SuppressWarnings("deprecation")
    private void darkBars() {
        android.view.Window w = getWindow();
        w.setStatusBarColor(SydifyActivity.BG);
        w.setNavigationBarColor(SydifyActivity.BG);
        if (Build.VERSION.SDK_INT >= 30) {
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

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // endregion
}
