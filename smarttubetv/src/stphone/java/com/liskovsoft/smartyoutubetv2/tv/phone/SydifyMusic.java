package com.liskovsoft.smartyoutubetv2.tv.phone;

import android.text.TextUtils;
import android.util.Log;

import com.liskovsoft.sharedutils.okhttp.OkHttpManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * YouTube Music for Music mode (Sydify): what music.youtube.com shows, as plain objects. Home, search (songs, albums,
 * artists and playlists), the pages of an album, an artist and a playlist, a song's radio, and the library of the
 * signed-in account.
 *
 * It asks YouTube Music's own web client (WEB_REMIX), the way the Sydify desktop app does. Signed in, the request
 * carries SydTube's sign-in; if YouTube Music turns that down, it asks again signed out (public pages look the same).
 * Songs play through SydTube's own player, so this never fetches a stream.
 *
 * Every call blocks: call it off the main thread (see {@link #run}).
 */
final class SydifyMusic {
    private static final String TAG = "SydifyMusic";
    private static final String BASE = "https://music.youtube.com/youtubei/v1/";
    private static final String CLIENT_NAME = "WEB_REMIX";
    private static final String CLIENT_VERSION = "1.20260707.12.00";
    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36";
    private static final MediaType JSON = MediaType.parse("application/json");

    // Search filters (YouTube Music's own, from its search page)
    private static final String FILTER_SONGS = "EgWKAQIIAWoKEAkQBRAKEAMQBA==";
    private static final String FILTER_ALBUMS = "EgWKAQIYAWoKEAkQChAFEAMQBA==";
    private static final String FILTER_ARTISTS = "EgWKAQIgAWoKEAkQChAFEAMQBA==";
    private static final String FILTER_PLAYLISTS = "EgeKAQQoAEABagoQCRAKEAUQAxAE";

    private static final Pattern DURATION = Pattern.compile("^\\d{1,2}(:\\d\\d){1,2}$");
    private static final Pattern THUMB_SIZE = Pattern.compile("=(w\\d+-h\\d+|s\\d+)([-a-z0-9]*)$");

    private static final ExecutorService sPool = Executors.newFixedThreadPool(4);
    /** YouTube Music's visitor id: without it Home stops after its first few shelves */
    private static volatile String sVisitor;
    /** YouTube Music turned SydTube's sign-in down: ask signed out from now on (until the app restarts) */
    private static volatile boolean sAuthRefused;

    private SydifyMusic() {
    }

    // region What comes back

    static final int SONG = 0;
    static final int ALBUM = 1;
    static final int ARTIST = 2;
    static final int PLAYLIST = 3;

    /** A song, album, artist or playlist */
    static final class Item {
        int kind;
        String title = "";
        String subtitle = "";
        String thumb;
        String videoId;
        /** Album, artist or playlist: the id of its page */
        String browseId;
        /** A song: the playlist it plays in (an album's, a playlist's); an album: its songs' playlist */
        String playlistId;
        int index = -1;
        String artist;
        String artistId;
        String album;
        String albumId;
        String duration;
        /** A music video rather than a recording (YouTube Music marks them) */
        boolean isVideo;

        boolean isSong() {
            return kind == SONG && videoId != null;
        }
    }

    /** A row of items with a title: a carousel of cards, or a list of songs */
    static final class Shelf {
        String title = "";
        final List<Item> items = new ArrayList<>();
        /** Songs, shown as rows (the others are cards) */
        boolean list;
        /** "More": the page with all of them */
        String moreId;
        String moreParams;
    }

    /** An album, artist or playlist page */
    static final class Page {
        int kind;
        String id;
        String title = "";
        String subtitle = "";
        String second = "";
        String description = "";
        String thumb;
        /** The playlist its songs play in (an album's OLAK…, a playlist's id) */
        String playlistId;
        /** An artist's radio */
        String radioId;
        /** An artist's shuffle of their songs */
        String shuffleId;
        String artist;
        String artistId;
        final List<Item> tracks = new ArrayList<>();
        final List<Shelf> shelves = new ArrayList<>();
        /** More songs to load (a long playlist) */
        String continuation;
    }

    /** The search page: the top result, then each kind */
    static final class Results {
        Item top;
        final List<Item> songs = new ArrayList<>();
        final List<Item> albums = new ArrayList<>();
        final List<Item> artists = new ArrayList<>();
        final List<Item> playlists = new ArrayList<>();

        boolean isEmpty() {
            return top == null && songs.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty();
        }
    }

    // endregion

    // region Pages

    /** Home: YouTube Music's home shelves (several pages of them), then Explore's new releases and charts */
    static List<Shelf> home() throws Exception {
        JSONObject first = post("browse", body().put("browseId", "FEmusic_home"));
        JSONObject list = sectionList(first);
        List<Shelf> shelves = new ArrayList<>(shelves(list != null ? list.optJSONArray("contents") : null));
        String next = continuationOf(list);
        for (int page = 0; page < 4 && next != null; page++) {
            JSONObject more = postContinuation("browse", next);
            JSONObject cont = path(more, "continuationContents", "sectionListContinuation");
            if (cont == null) {
                break;
            }
            shelves.addAll(shelves(cont.optJSONArray("contents")));
            next = continuationOf(cont);
        }
        try {
            JSONObject explore = sectionList(post("browse", body().put("browseId", "FEmusic_explore")));
            if (explore != null) {
                for (Shelf shelf : shelves(explore.optJSONArray("contents"))) {
                    if (!hasShelf(shelves, shelf.title)) {
                        shelves.add(shelf);
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "explore: " + e.getMessage());
        }
        return shelves;
    }

    private static boolean hasShelf(List<Shelf> shelves, String title) {
        for (Shelf s : shelves) {
            if (s.title.equalsIgnoreCase(title)) {
                return true;
            }
        }
        return false;
    }

    /** Search: the top result and the songs, albums, artists and playlists for the words (asked at the same time) */
    static Results search(String query) throws Exception {
        Future<JSONObject> all = sPool.submit(() -> post("search", body().put("query", query)));
        Future<List<Item>> songs = sPool.submit(searchOf(query, FILTER_SONGS));
        Future<List<Item>> albums = sPool.submit(searchOf(query, FILTER_ALBUMS));
        Future<List<Item>> artists = sPool.submit(searchOf(query, FILTER_ARTISTS));
        Future<List<Item>> playlists = sPool.submit(searchOf(query, FILTER_PLAYLISTS));
        Results results = new Results();
        try {
            JSONObject list = searchList(all.get());
            JSONArray contents = list != null ? list.optJSONArray("contents") : null;
            for (int i = 0; contents != null && i < contents.length(); i++) {
                JSONObject card = path(contents.optJSONObject(i), "musicCardShelfRenderer");
                if (card != null) {
                    results.top = cardItem(card);
                    break;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "search top: " + e.getMessage());
        }
        results.songs.addAll(quiet(songs));
        results.albums.addAll(quiet(albums));
        results.artists.addAll(quiet(artists));
        results.playlists.addAll(quiet(playlists));
        if (results.top == null && !results.artists.isEmpty()
                && results.artists.get(0).title.equalsIgnoreCase(query.trim())) {
            results.top = results.artists.get(0);
        }
        return results;
    }

    private static Callable<List<Item>> searchOf(String query, String filter) {
        return () -> {
            JSONObject list = searchList(post("search", body().put("query", query).put("params", filter)));
            return list != null ? allItems(list.optJSONArray("contents")) : Collections.emptyList();
        };
    }

    private static List<Item> quiet(Future<List<Item>> future) {
        try {
            return future.get();
        } catch (Exception e) {
            Log.w(TAG, "search: " + e.getMessage());
            return Collections.emptyList();
        }
    }

    /** What to suggest while typing: words to search for */
    static List<String> suggestions(String input) throws Exception {
        List<String> out = new ArrayList<>();
        if (TextUtils.isEmpty(input)) {
            return out;
        }
        JSONObject res = post("music/get_search_suggestions", body().put("input", input));
        JSONArray sections = res.optJSONArray("contents");
        for (int i = 0; sections != null && i < sections.length(); i++) {
            JSONArray items = path(sections.optJSONObject(i), "searchSuggestionsSectionRenderer") != null
                    ? path(sections.optJSONObject(i), "searchSuggestionsSectionRenderer").optJSONArray("contents") : null;
            for (int j = 0; items != null && j < items.length(); j++) {
                JSONObject s = path(items.optJSONObject(j), "searchSuggestionRenderer");
                if (s != null) {
                    String text = text(s.optJSONObject("suggestion"));
                    if (!text.isEmpty() && !out.contains(text)) {
                        out.add(text);
                    }
                }
            }
        }
        return out.size() > 8 ? out.subList(0, 8) : out;
    }

    /** An album, artist or playlist page (by its id: MPRE…, UC…, VL…/PL…/OLAK…/RD…) */
    static Page page(String browseId, String params) throws Exception {
        String id = browseId;
        if (!id.startsWith("MPRE") && !id.startsWith("UC") && !id.startsWith("VL") && !id.startsWith("FE")
                && !id.startsWith("MPAD") && !id.startsWith("MPLA")) {
            id = "VL" + id; // a playlist's own id
        }
        JSONObject req = body().put("browseId", id);
        if (params != null) {
            req.put("params", params);
        }
        JSONObject res = post("browse", req);
        Page page;
        if (id.startsWith("MPRE")) {
            page = album(res);
        } else if (id.startsWith("UC") && params == null) {
            page = artist(res);
        } else {
            page = playlist(res);
        }
        if (page.tracks.isEmpty() && page.shelves.isEmpty()) {
            // An artist's albums, singles or playlists ("More" on their shelf): a grid of cards
            JSONObject grid = findKey(res, "gridRenderer");
            if (grid != null) {
                Shelf shelf = new Shelf();
                shelf.items.addAll(items(grid.optJSONArray("items")));
                if (!shelf.items.isEmpty()) {
                    page.shelves.add(shelf);
                }
            }
            if (page.title.isEmpty()) {
                JSONObject header = findKey(res.optJSONObject("header"), "title");
                page.title = text(header);
            }
        }
        page.id = browseId;
        return page;
    }

    /** More songs of a long playlist (Page.continuation) */
    static Page more(String continuation) throws Exception {
        JSONObject res = postContinuation("browse", continuation);
        Page page = new Page();
        JSONObject cont = path(res, "continuationContents", "musicPlaylistShelfContinuation");
        if (cont != null) {
            page.tracks.addAll(items(cont.optJSONArray("contents")));
            page.continuation = continuationOf(cont);
        } else {
            // The newer form: the songs come as an action, the next page as the list's last item
            JSONArray actions = res.optJSONArray("onResponseReceivedActions");
            for (int i = 0; actions != null && i < actions.length(); i++) {
                JSONArray items = path(actions.optJSONObject(i), "appendContinuationItemsAction") != null
                        ? path(actions.optJSONObject(i), "appendContinuationItemsAction").optJSONArray("continuationItems") : null;
                if (items != null) {
                    page.tracks.addAll(items(items));
                    page.continuation = lastContinuation(items);
                }
            }
        }
        return page;
    }

    private static Page album(JSONObject res) {
        Page page = new Page();
        page.kind = ALBUM;
        JSONObject header = findKey(res, "musicResponsiveHeaderRenderer");
        if (header != null) {
            page.title = text(header.optJSONObject("title"));
            page.subtitle = text(header.optJSONObject("subtitle"));
            page.second = text(header.optJSONObject("secondSubtitle"));
            page.thumb = thumb(header.optJSONObject("thumbnail"));
            JSONObject strap = header.optJSONObject("straplineTextOne");
            page.artist = text(strap);
            page.artistId = firstBrowseId(strap, "UC");
            page.description = text(path(header, "description", "musicDescriptionShelfRenderer", "description"));
            JSONObject play = findKey(header.optJSONArray("buttons"), "watchPlaylistEndpoint");
            if (play != null) {
                page.playlistId = play.optString("playlistId", null);
            }
        }
        JSONObject second = path(res, "contents", "twoColumnBrowseResultsRenderer", "secondaryContents", "sectionListRenderer");
        JSONArray sections = second != null ? second.optJSONArray("contents") : null;
        for (int i = 0; sections != null && i < sections.length(); i++) {
            JSONObject shelf = path(sections.optJSONObject(i), "musicShelfRenderer");
            if (shelf != null && page.tracks.isEmpty()) {
                for (Item track : items(shelf.optJSONArray("contents"))) {
                    if (track.isSong()) {
                        // Album rows have no art or artist of their own
                        if (track.thumb == null) track.thumb = page.thumb;
                        if (TextUtils.isEmpty(track.artist)) {
                            track.artist = page.artist;
                            track.artistId = page.artistId;
                        }
                        track.album = page.title;
                        if (track.playlistId == null) track.playlistId = page.playlistId;
                        if (track.index < 0) track.index = page.tracks.size();
                        track.subtitle = joinNonEmpty(" • ", track.artist, track.duration);
                        page.tracks.add(track);
                    }
                }
            }
        }
        page.shelves.addAll(shelves(sections, true));
        if (page.playlistId == null && !page.tracks.isEmpty()) {
            page.playlistId = page.tracks.get(0).playlistId;
        }
        return page;
    }

    private static Page artist(JSONObject res) {
        Page page = new Page();
        page.kind = ARTIST;
        JSONObject header = findKey(res.optJSONObject("header"), "musicImmersiveHeaderRenderer");
        if (header == null) {
            header = findKey(res.optJSONObject("header"), "musicVisualHeaderRenderer");
        }
        if (header != null) {
            page.title = text(header.optJSONObject("title"));
            String listeners = text(header.optJSONObject("monthlyListenerCount"));
            String subs = text(path(header, "subscriptionButton", "subscribeButtonRenderer", "subscriberCountText"));
            page.subtitle = !listeners.isEmpty() ? listeners : (!subs.isEmpty() ? subs + " subscribers" : "");
            page.description = text(header.optJSONObject("description"));
            page.thumb = thumb(header.optJSONObject("thumbnail"));
            JSONObject radio = findKey(header.optJSONObject("startRadioButton"), "watchPlaylistEndpoint");
            if (radio != null) page.radioId = radio.optString("playlistId", null);
            JSONObject shuffle = findKey(header.optJSONObject("playButton"), "watchPlaylistEndpoint");
            if (shuffle != null) page.shuffleId = shuffle.optString("playlistId", null);
        }
        JSONObject list = sectionList(res);
        JSONArray sections = list != null ? list.optJSONArray("contents") : null;
        for (int i = 0; sections != null && i < sections.length(); i++) {
            JSONObject shelf = path(sections.optJSONObject(i), "musicShelfRenderer");
            if (shelf != null && page.tracks.isEmpty()) {
                // Top songs: the page's songs (Play plays them), and their whole list behind "More"
                page.tracks.addAll(songsOf(items(shelf.optJSONArray("contents"))));
                JSONObject more = findKey(shelf.optJSONObject("bottomEndpoint"), "browseEndpoint");
                if (more != null) page.playlistId = stripVl(more.optString("browseId", null));
            }
        }
        for (Item track : page.tracks) {
            if (TextUtils.isEmpty(track.artist)) {
                track.artist = page.title;
                track.artistId = null;
            }
        }
        for (Shelf shelf : shelves(sections, true)) {
            if (!shelf.list) {
                page.shelves.add(shelf);
            }
        }
        return page;
    }

    private static Page playlist(JSONObject res) {
        Page page = new Page();
        page.kind = PLAYLIST;
        JSONObject header = findKey(res, "musicResponsiveHeaderRenderer");
        if (header == null) {
            header = findKey(res, "musicDetailHeaderRenderer");
        }
        if (header == null) {
            header = findKey(res, "musicEditablePlaylistDetailHeaderRenderer");
        }
        if (header != null) {
            page.title = text(header.optJSONObject("title"));
            page.subtitle = text(header.optJSONObject("subtitle"));
            page.second = text(header.optJSONObject("secondSubtitle"));
            page.thumb = thumb(header.optJSONObject("thumbnail"));
            JSONObject strap = header.optJSONObject("straplineTextOne");
            if (strap != null) {
                page.artist = text(strap);
            }
            page.description = text(path(header, "description", "musicDescriptionShelfRenderer", "description"));
        }
        JSONObject shelf = findKey(res, "musicPlaylistShelfRenderer");
        if (shelf == null) {
            shelf = findKey(res, "musicShelfRenderer");
        }
        if (shelf != null) {
            page.playlistId = shelf.optString("playlistId", null);
            JSONArray contents = shelf.optJSONArray("contents");
            page.tracks.addAll(songsOf(items(contents)));
            page.continuation = continuationOf(shelf);
            if (page.continuation == null) {
                page.continuation = lastContinuation(contents);
            }
        }
        JSONObject second = path(res, "contents", "twoColumnBrowseResultsRenderer", "secondaryContents", "sectionListRenderer");
        if (page.continuation == null && second != null) {
            page.continuation = continuationOf(second);
        }
        for (Item track : page.tracks) {
            if (track.playlistId == null) track.playlistId = page.playlistId;
        }
        if (page.thumb == null && !page.tracks.isEmpty()) {
            page.thumb = page.tracks.get(0).thumb;
        }
        return page;
    }

    private static List<Item> songsOf(List<Item> items) {
        List<Item> songs = new ArrayList<>();
        for (Item item : items) {
            if (item.isSong()) {
                songs.add(item);
            }
        }
        return songs;
    }

    /** A song's radio: the songs YouTube Music plays after it (its "Up next"), the song first */
    static List<Item> radio(String videoId, String playlistId) throws Exception {
        JSONObject req = body().put("videoId", videoId).put("isAudioOnly", true)
                .put("playlistId", playlistId != null ? playlistId : "RDAMVM" + videoId);
        JSONObject res = post("next", req);
        JSONObject panel = findKey(res, "playlistPanelRenderer");
        List<Item> songs = new ArrayList<>();
        JSONArray contents = panel != null ? panel.optJSONArray("contents") : null;
        for (int i = 0; contents != null && i < contents.length(); i++) {
            JSONObject entry = contents.optJSONObject(i);
            JSONObject video = path(entry, "playlistPanelVideoRenderer");
            if (video == null) {
                video = findKey(path(entry, "playlistPanelVideoWrapperRenderer"), "playlistPanelVideoRenderer");
            }
            Item song = panelItem(video);
            if (song != null) {
                songs.add(song);
            }
        }
        return songs;
    }

    /**
     * The signed-in account's library: liked songs, its playlists, albums and artists. Null when YouTube Music
     * doesn't take SydTube's sign-in (see {@link #isAuthRefused}).
     */
    static List<Shelf> library() throws Exception {
        if (!isSignedIn()) {
            return null;
        }
        List<Shelf> shelves = new ArrayList<>();
        Future<Shelf> playlists = sPool.submit(() -> libraryShelf("FEmusic_liked_playlists", "Playlists"));
        Future<Shelf> albums = sPool.submit(() -> libraryShelf("FEmusic_liked_albums", "Albums"));
        Future<Shelf> artists = sPool.submit(() -> libraryShelf("FEmusic_library_corpus_track_artists", "Artists"));
        for (Future<Shelf> f : new Future[]{playlists, albums, artists}) {
            try {
                Shelf shelf = f.get();
                if (shelf != null && !shelf.items.isEmpty()) {
                    shelves.add(shelf);
                }
            } catch (Exception e) {
                Log.w(TAG, "library: " + e.getMessage());
            }
        }
        return sAuthRefused ? null : shelves;
    }

    private static Shelf libraryShelf(String browseId, String title) throws Exception {
        if (sAuthRefused) {
            return null;
        }
        JSONObject res = post("browse", body().put("browseId", browseId), true);
        Shelf shelf = new Shelf();
        shelf.title = title;
        JSONObject grid = findKey(res, "gridRenderer");
        JSONArray contents = grid != null ? grid.optJSONArray("items") : null;
        if (contents == null) {
            JSONObject list = findKey(res, "musicShelfRenderer");
            contents = list != null ? list.optJSONArray("contents") : null;
        }
        for (Item item : items(contents)) {
            // "New playlist" and the like have no page
            if (item.browseId != null || item.videoId != null) {
                shelf.items.add(item);
            }
        }
        return shelf;
    }

    static boolean isAuthRefused() {
        return sAuthRefused;
    }

    static boolean isSignedIn() {
        com.liskovsoft.mediaserviceinterfaces.oauth.Account account =
                com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager.instance().getSelectedAccount();
        return account != null && !account.isEmpty();
    }

    /** SydTube's sign-in (the Authorization header its own YouTube requests carry), or null signed out */
    private static Map<String, String> authHeaders() {
        if (!isSignedIn()) {
            return null;
        }
        Map<String, String> headers = com.liskovsoft.googlecommon.common.helpers.RetrofitOkHttpHelper.getAuthHeaders();
        return headers == null || headers.isEmpty() ? null : new HashMap<>(headers);
    }

    // endregion

    // region Parsing

    private static List<Shelf> shelves(JSONArray sections) {
        return shelves(sections, false);
    }

    /** The shelves of a page; skipFirstList: the first song list is the page's own songs (an album, an artist) */
    private static List<Shelf> shelves(JSONArray sections, boolean skipFirstList) {
        List<Shelf> out = new ArrayList<>();
        boolean skipped = !skipFirstList;
        for (int i = 0; sections != null && i < sections.length(); i++) {
            JSONObject section = sections.optJSONObject(i);
            JSONObject carousel = path(section, "musicCarouselShelfRenderer");
            JSONObject list = path(section, "musicShelfRenderer");
            Shelf shelf = new Shelf();
            if (carousel != null) {
                JSONObject header = path(carousel, "header", "musicCarouselShelfBasicHeaderRenderer");
                shelf.title = text(header != null ? header.optJSONObject("title") : null);
                JSONObject more = findKey(path(header, "moreContentButton"), "browseEndpoint");
                if (more != null) {
                    shelf.moreId = more.optString("browseId", null);
                    shelf.moreParams = more.optString("params", null);
                }
                shelf.items.addAll(items(carousel.optJSONArray("contents")));
                // Quick picks and the like: songs in a grid of rows
                shelf.list = !shelf.items.isEmpty() && allSongs(shelf.items) && isListShelf(carousel);
            } else if (list != null) {
                if (!skipped) {
                    skipped = true;
                    continue;
                }
                shelf.title = text(list.optJSONObject("title"));
                shelf.items.addAll(items(list.optJSONArray("contents")));
                shelf.list = true;
            } else {
                continue;
            }
            if (!shelf.items.isEmpty()) {
                out.add(shelf);
            }
        }
        return out;
    }

    private static boolean isListShelf(JSONObject carousel) {
        JSONArray contents = carousel.optJSONArray("contents");
        return contents != null && contents.length() > 0 && contents.optJSONObject(0).has("musicResponsiveListItemRenderer");
    }

    private static boolean allSongs(List<Item> items) {
        for (Item item : items) {
            if (!item.isSong()) {
                return false;
            }
        }
        return true;
    }

    /** Every item of the page's sections (search results come one per section, or in one shelf) */
    private static List<Item> allItems(JSONArray sections) {
        List<Item> out = new ArrayList<>();
        for (int i = 0; sections != null && i < sections.length(); i++) {
            JSONObject section = sections.optJSONObject(i);
            if (section == null) continue;
            for (String key : new String[]{"musicShelfRenderer", "itemSectionRenderer"}) {
                JSONObject s = section.optJSONObject(key);
                if (s != null) {
                    out.addAll(items(s.optJSONArray("contents")));
                }
            }
        }
        return out;
    }

    private static List<Item> items(JSONArray contents) {
        List<Item> out = new ArrayList<>();
        for (int i = 0; contents != null && i < contents.length(); i++) {
            Item item = item(contents.optJSONObject(i));
            if (item != null && !item.title.isEmpty()) {
                out.add(item);
            }
        }
        return out;
    }

    private static Item item(JSONObject wrapper) {
        if (wrapper == null) {
            return null;
        }
        JSONObject two = wrapper.optJSONObject("musicTwoRowItemRenderer");
        if (two != null) {
            return twoRowItem(two);
        }
        JSONObject row = wrapper.optJSONObject("musicResponsiveListItemRenderer");
        if (row != null) {
            return rowItem(row);
        }
        return null;
    }

    /** A card: an album, a playlist, an artist, or a song (a music video) */
    private static Item twoRowItem(JSONObject r) {
        Item item = new Item();
        item.title = text(r.optJSONObject("title"));
        JSONObject subtitle = r.optJSONObject("subtitle");
        item.subtitle = text(subtitle);
        item.thumb = thumb(r.optJSONObject("thumbnailRenderer"));
        JSONObject nav = r.optJSONObject("navigationEndpoint");
        JSONObject watch = nav != null ? nav.optJSONObject("watchEndpoint") : null;
        JSONObject browse = nav != null ? nav.optJSONObject("browseEndpoint") : null;
        if (watch != null) {
            item.kind = SONG;
            item.videoId = watch.optString("videoId", null);
            item.playlistId = watch.optString("playlistId", null);
            item.isVideo = isVideoType(watch);
        } else if (browse != null) {
            item.browseId = browse.optString("browseId", null);
            item.kind = kindOf(item.browseId, pageType(browse));
            if (item.kind == ALBUM) {
                JSONObject play = findKey(path(r, "thumbnailOverlay"), "watchPlaylistEndpoint");
                if (play != null) item.playlistId = play.optString("playlistId", null);
            }
        } else {
            JSONObject play = findKey(path(r, "thumbnailOverlay"), "watchPlaylistEndpoint");
            if (play == null) return null;
            item.kind = PLAYLIST;
            item.browseId = play.optString("playlistId", null);
        }
        peopleAndAlbum(item, subtitle);
        return item;
    }

    /** A row: a song (with its artist, album and length), or an album, artist or playlist in search */
    private static Item rowItem(JSONObject r) {
        Item item = new Item();
        JSONArray flex = r.optJSONArray("flexColumns");
        List<JSONObject> cols = new ArrayList<>();
        for (int i = 0; flex != null && i < flex.length(); i++) {
            JSONObject col = path(flex.optJSONObject(i), "musicResponsiveListItemFlexColumnRenderer", "text");
            cols.add(col != null ? col : new JSONObject());
        }
        if (cols.isEmpty()) {
            return null;
        }
        item.title = text(cols.get(0));
        item.thumb = thumb(r.optJSONObject("thumbnail"));
        JSONObject browse = path(r, "navigationEndpoint", "browseEndpoint");
        JSONObject watch = findKey(path(r, "overlay"), "watchEndpoint");
        if (watch == null) {
            watch = findKey(cols.get(0), "watchEndpoint");
        }
        String videoId = path(r, "playlistItemData") != null ? path(r, "playlistItemData").optString("videoId", null) : null;
        if (videoId == null && watch != null) {
            videoId = watch.optString("videoId", null);
        }
        if (browse != null && !isSongBrowse(browse)) {
            item.browseId = browse.optString("browseId", null);
            item.kind = kindOf(item.browseId, pageType(browse));
        } else if (videoId != null) {
            item.kind = SONG;
            item.videoId = videoId;
            if (watch != null) {
                item.playlistId = watch.optString("playlistId", null);
                item.isVideo = isVideoType(watch);
                if (watch.has("index")) item.index = watch.optInt("index", -1);
            }
        } else {
            return null; // unavailable song
        }
        // The other columns: "Song • Artist • Album • 3:45", "Album • Artist • 2013", "Artist • 2M monthly audience"
        List<String> parts = new ArrayList<>();
        for (int i = 1; i < cols.size(); i++) {
            JSONArray runs = cols.get(i).optJSONArray("runs");
            for (int j = 0; runs != null && j < runs.length(); j++) {
                JSONObject run = runs.optJSONObject(j);
                String t = run.optString("text", "").trim();
                if (t.isEmpty() || t.equals("•") || t.equals("&") || t.equals(",")) continue;
                if (DURATION.matcher(t).matches()) {
                    item.duration = t;
                    continue;
                }
                if (j == 0 && i == 1 && isTypeWord(t)) continue;
                parts.add(t);
            }
            peopleAndAlbum(item, cols.get(i));
        }
        JSONArray fixed = r.optJSONArray("fixedColumns");
        for (int i = 0; fixed != null && i < fixed.length(); i++) {
            String t = text(path(fixed.optJSONObject(i), "musicResponsiveListItemFixedColumnRenderer", "text"));
            if (DURATION.matcher(t).matches()) item.duration = t;
        }
        if (item.kind == SONG) {
            // Song rows: the artist (and album, where the row shows it); plays and views aren't useful here
            List<String> keep = new ArrayList<>();
            for (String p : parts) {
                if (!p.matches("(?i).*\\b(plays|views|likes)$")) keep.add(p);
            }
            parts = keep;
        }
        item.subtitle = TextUtils.join(" • ", parts);
        String index = text(path(r, "index"));
        if (!index.isEmpty()) {
            try {
                item.index = Integer.parseInt(index) - 1;
            } catch (NumberFormatException ignored) {
            }
        }
        return item;
    }

    /** Search's top result */
    private static Item cardItem(JSONObject card) {
        Item item = new Item();
        JSONObject title = card.optJSONObject("title");
        item.title = text(title);
        JSONObject subtitle = card.optJSONObject("subtitle");
        item.subtitle = text(subtitle);
        item.thumb = thumb(card.optJSONObject("thumbnail"));
        JSONObject browse = findKey(title, "browseEndpoint");
        JSONObject watch = findKey(title, "watchEndpoint");
        if (browse != null) {
            item.browseId = browse.optString("browseId", null);
            item.kind = kindOf(item.browseId, pageType(browse));
        } else if (watch != null) {
            item.kind = SONG;
            item.videoId = watch.optString("videoId", null);
            item.isVideo = isVideoType(watch);
        } else {
            return null;
        }
        peopleAndAlbum(item, subtitle);
        // "Artist • 65.9M monthly audience": the kind word goes, the rest stays
        String[] bits = item.subtitle.split(" • ", 2);
        if (bits.length == 2 && isTypeWord(bits[0])) {
            item.subtitle = bits[1];
        }
        return item.title.isEmpty() ? null : item;
    }

    private static Item panelItem(JSONObject v) {
        if (v == null || !v.has("videoId")) {
            return null;
        }
        Item item = new Item();
        item.kind = SONG;
        item.videoId = v.optString("videoId");
        item.title = text(v.optJSONObject("title"));
        item.thumb = thumb(v.optJSONObject("thumbnail"));
        item.duration = text(v.optJSONObject("lengthText"));
        JSONObject byline = v.optJSONObject("longBylineText");
        peopleAndAlbum(item, byline);
        String artist = text(v.optJSONObject("shortBylineText"));
        if (TextUtils.isEmpty(item.artist)) item.artist = artist;
        item.subtitle = artist;
        JSONObject watch = path(v, "navigationEndpoint", "watchEndpoint");
        if (watch != null) {
            item.playlistId = watch.optString("playlistId", null);
            item.isVideo = isVideoType(watch);
        }
        return item.title.isEmpty() ? null : item;
    }

    /** Artists and album from a line's links (the first artist is kept as the item's) */
    private static void peopleAndAlbum(Item item, JSONObject line) {
        JSONArray runs = line != null ? line.optJSONArray("runs") : null;
        List<String> artists = new ArrayList<>();
        for (int i = 0; runs != null && i < runs.length(); i++) {
            JSONObject run = runs.optJSONObject(i);
            JSONObject browse = path(run, "navigationEndpoint", "browseEndpoint");
            if (browse == null) continue;
            String id = browse.optString("browseId", "");
            String type = pageType(browse);
            if (id.startsWith("UC") || "MUSIC_PAGE_TYPE_ARTIST".equals(type) || "MUSIC_PAGE_TYPE_USER_CHANNEL".equals(type)) {
                artists.add(run.optString("text"));
                if (item.artistId == null) item.artistId = id;
            } else if (id.startsWith("MPRE") || "MUSIC_PAGE_TYPE_ALBUM".equals(type)) {
                item.album = run.optString("text");
                item.albumId = id;
            }
        }
        if (!artists.isEmpty() && TextUtils.isEmpty(item.artist)) {
            item.artist = TextUtils.join(", ", artists);
        }
    }

    private static boolean isTypeWord(String word) {
        String w = word.toLowerCase(Locale.ROOT);
        return w.equals("song") || w.equals("video") || w.equals("album") || w.equals("single") || w.equals("ep")
                || w.equals("artist") || w.equals("playlist") || w.equals("episode") || w.equals("profile");
    }

    private static boolean isSongBrowse(JSONObject browse) {
        String type = pageType(browse);
        return type != null && type.contains("TRACK");
    }

    private static boolean isVideoType(JSONObject watch) {
        JSONObject cfg = path(watch, "watchEndpointMusicSupportedConfigs", "watchEndpointMusicConfig");
        String type = cfg != null ? cfg.optString("musicVideoType", "") : "";
        return type.equals("MUSIC_VIDEO_TYPE_OMV") || type.equals("MUSIC_VIDEO_TYPE_UGC");
    }

    private static String pageType(JSONObject browse) {
        JSONObject cfg = path(browse, "browseEndpointContextSupportedConfigs", "browseEndpointContextMusicConfig");
        return cfg != null ? cfg.optString("pageType", null) : null;
    }

    private static int kindOf(String browseId, String pageType) {
        if ("MUSIC_PAGE_TYPE_ARTIST".equals(pageType) || "MUSIC_PAGE_TYPE_USER_CHANNEL".equals(pageType)
                || "MUSIC_PAGE_TYPE_LIBRARY_ARTIST".equals(pageType)) {
            return ARTIST;
        }
        if ("MUSIC_PAGE_TYPE_ALBUM".equals(pageType) || "MUSIC_PAGE_TYPE_AUDIOBOOK".equals(pageType)) {
            return ALBUM;
        }
        if ("MUSIC_PAGE_TYPE_PLAYLIST".equals(pageType)) {
            return PLAYLIST;
        }
        if (browseId != null) {
            if (browseId.startsWith("MPRE")) return ALBUM;
            if (browseId.startsWith("UC") || browseId.startsWith("MPLA")) return ARTIST;
        }
        return PLAYLIST;
    }

    // endregion

    // region JSON helpers

    /** The text of a { runs: [...] } or { simpleText } */
    static String text(JSONObject t) {
        if (t == null) {
            return "";
        }
        if (t.has("simpleText")) {
            return t.optString("simpleText", "");
        }
        JSONArray runs = t.optJSONArray("runs");
        if (runs == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < runs.length(); i++) {
            JSONObject run = runs.optJSONObject(i);
            if (run != null) sb.append(run.optString("text", ""));
        }
        return sb.toString().trim();
    }

    /** The biggest picture under this object, asked at 544 px (Google's image server makes any size) */
    static String thumb(JSONObject holder) {
        JSONArray list = findArray(holder, "thumbnails");
        if (list == null) {
            return null;
        }
        String best = null;
        int bestWidth = -1;
        for (int i = 0; i < list.length(); i++) {
            JSONObject t = list.optJSONObject(i);
            if (t != null && t.has("url") && t.optInt("width", 0) > bestWidth) {
                best = t.optString("url");
                bestWidth = t.optInt("width", 0);
            }
        }
        return best == null ? null : sized(best, 544);
    }

    /** The same picture at another size (a square one stays square) */
    static String sized(String url, int px) {
        if (url == null) {
            return null;
        }
        if (url.startsWith("//")) {
            url = "https:" + url;
        }
        Matcher m = THUMB_SIZE.matcher(url);
        if (m.find()) {
            String size = m.group(1);
            if (size.startsWith("s")) {
                return url.substring(0, m.start()) + "=s" + px + m.group(2);
            }
            String[] wh = size.substring(1).split("-h");
            try {
                int w = Integer.parseInt(wh[0]);
                int h = Integer.parseInt(wh[1]);
                int nh = w > 0 ? Math.round(px * (h / (float) w)) : px;
                return url.substring(0, m.start()) + "=w" + px + "-h" + nh + m.group(2);
            } catch (Exception ignored) {
                return url;
            }
        }
        return url;
    }

    /** The object at this path of keys */
    static JSONObject path(JSONObject o, String... keys) {
        JSONObject cur = o;
        for (String k : keys) {
            if (cur == null) return null;
            cur = cur.optJSONObject(k);
        }
        return cur;
    }

    /** The first object under this key anywhere below (depth first) */
    static JSONObject findKey(Object o, String key) {
        if (o instanceof JSONObject) {
            JSONObject obj = (JSONObject) o;
            JSONObject direct = obj.optJSONObject(key);
            if (direct != null) return direct;
            JSONArray names = obj.names();
            for (int i = 0; names != null && i < names.length(); i++) {
                JSONObject found = findKey(obj.opt(names.optString(i)), key);
                if (found != null) return found;
            }
        } else if (o instanceof JSONArray) {
            JSONArray arr = (JSONArray) o;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject found = findKey(arr.opt(i), key);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JSONArray findArray(Object o, String key) {
        if (o instanceof JSONObject) {
            JSONObject obj = (JSONObject) o;
            JSONArray direct = obj.optJSONArray(key);
            if (direct != null) return direct;
            JSONArray names = obj.names();
            for (int i = 0; names != null && i < names.length(); i++) {
                JSONArray found = findArray(obj.opt(names.optString(i)), key);
                if (found != null) return found;
            }
        } else if (o instanceof JSONArray) {
            JSONArray arr = (JSONArray) o;
            for (int i = 0; i < arr.length(); i++) {
                JSONArray found = findArray(arr.opt(i), key);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String firstBrowseId(JSONObject line, String prefix) {
        JSONArray runs = line != null ? line.optJSONArray("runs") : null;
        for (int i = 0; runs != null && i < runs.length(); i++) {
            JSONObject b = path(runs.optJSONObject(i), "navigationEndpoint", "browseEndpoint");
            if (b != null && b.optString("browseId", "").startsWith(prefix)) {
                return b.optString("browseId");
            }
        }
        return null;
    }

    private static JSONObject sectionList(JSONObject res) {
        JSONObject tab = findKey(path(res, "contents", "singleColumnBrowseResultsRenderer"), "tabRenderer");
        if (tab == null) {
            tab = findKey(path(res, "contents", "twoColumnBrowseResultsRenderer"), "tabRenderer");
        }
        return tab != null ? path(tab, "content", "sectionListRenderer") : null;
    }

    private static JSONObject searchList(JSONObject res) {
        JSONObject tabs = path(res, "contents", "tabbedSearchResultsRenderer");
        JSONObject tab = findKey(tabs, "tabRenderer");
        if (tab != null) {
            return path(tab, "content", "sectionListRenderer");
        }
        return path(res, "contents", "sectionListRenderer");
    }

    private static String continuationOf(JSONObject holder) {
        JSONArray conts = holder != null ? holder.optJSONArray("continuations") : null;
        if (conts == null || conts.length() == 0) {
            return null;
        }
        JSONObject next = conts.optJSONObject(0).optJSONObject("nextContinuationData");
        return next != null ? next.optString("continuation", null) : null;
    }

    private static String lastContinuation(JSONArray contents) {
        if (contents == null || contents.length() == 0) {
            return null;
        }
        JSONObject token = findKey(contents.optJSONObject(contents.length() - 1), "continuationCommand");
        return token != null ? token.optString("token", null) : null;
    }

    private static String stripVl(String id) {
        return id != null && id.startsWith("VL") ? id.substring(2) : id;
    }

    private static String joinNonEmpty(String sep, String... parts) {
        List<String> keep = new ArrayList<>();
        for (String p : parts) {
            if (!TextUtils.isEmpty(p)) keep.add(p);
        }
        return TextUtils.join(sep, keep);
    }

    // endregion

    // region Requests

    private static JSONObject body() throws Exception {
        Locale locale = Locale.getDefault();
        JSONObject client = new JSONObject()
                .put("clientName", CLIENT_NAME)
                .put("clientVersion", CLIENT_VERSION)
                .put("hl", locale.getLanguage())
                .put("gl", TextUtils.isEmpty(locale.getCountry()) ? "US" : locale.getCountry());
        if (sVisitor != null) {
            client.put("visitorData", sVisitor);
        }
        return new JSONObject().put("context", new JSONObject().put("client", client));
    }

    private static JSONObject post(String endpoint, JSONObject body) throws Exception {
        return post(endpoint, body, false, null);
    }

    /** authOnly: the account's own pages (library); never asked signed out */
    private static JSONObject post(String endpoint, JSONObject body, boolean authOnly) throws Exception {
        return post(endpoint, body, authOnly, null);
    }

    private static JSONObject postContinuation(String endpoint, String token) throws Exception {
        // YouTube Music still takes the old form (the token in the address); the new one (in the body) as a fallback
        String query = "&ctoken=" + token + "&continuation=" + token + "&type=next";
        JSONObject res = post(endpoint, body(), false, query);
        if (res.has("continuationContents") || res.has("onResponseReceivedActions")) {
            return res;
        }
        return post(endpoint, body().put("continuation", token), false, null);
    }

    private static JSONObject post(String endpoint, JSONObject body, boolean authOnly, String query) throws Exception {
        Map<String, String> auth = sAuthRefused ? null : authHeaders();
        if (authOnly && (auth == null || auth.isEmpty())) {
            throw new IllegalStateException("not signed in");
        }
        Response response = send(endpoint, body, query, auth);
        try {
            if ((response.code() == 401 || response.code() == 403 || response.code() == 400) && auth != null && !auth.isEmpty()) {
                // YouTube Music doesn't take this sign-in: ask signed out from now on
                Log.w(TAG, endpoint + ": sign-in refused (" + response.code() + ")");
                sAuthRefused = true;
                if (authOnly) {
                    throw new IllegalStateException("sign-in refused");
                }
                response.close();
                response = send(endpoint, body, query, null);
            }
            if (!response.isSuccessful()) {
                throw new IllegalStateException("YouTube Music answered " + response.code());
            }
            JSONObject json = new JSONObject(response.body().string());
            String visitor = path(json, "responseContext") != null ? path(json, "responseContext").optString("visitorData", null) : null;
            if (sVisitor == null && !TextUtils.isEmpty(visitor)) {
                sVisitor = visitor;
            }
            return json;
        } finally {
            response.close();
        }
    }

    private static Response send(String endpoint, JSONObject body, String query, Map<String, String> auth) throws Exception {
        OkHttpClient client = OkHttpManager.instance().getClient();
        Request.Builder request = new Request.Builder()
                .url(BASE + endpoint + "?prettyPrint=false" + (query != null ? query : ""))
                .post(RequestBody.create(JSON, body.toString()))
                .header("User-Agent", USER_AGENT)
                .header("Origin", "https://music.youtube.com")
                .header("Referer", "https://music.youtube.com/")
                .header("X-YouTube-Client-Name", "67")
                .header("X-YouTube-Client-Version", CLIENT_VERSION);
        if (sVisitor != null) {
            request.header("X-Goog-Visitor-Id", sVisitor);
        }
        if (auth != null) {
            for (Map.Entry<String, String> e : auth.entrySet()) {
                if (e.getValue() != null) request.header(e.getKey(), e.getValue());
            }
        }
        return client.newCall(request.build()).execute();
    }

    // endregion

    // region Off the main thread

    interface Callback<T> {
        void done(T result, Exception error);
    }

    /** Runs the call in the background and hands its result to the main thread */
    static <T> void run(Callable<T> call, Callback<T> callback) {
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        sPool.execute(() -> {
            T result = null;
            Exception error = null;
            try {
                result = call.call();
            } catch (Exception e) {
                Log.w(TAG, "request failed", e);
                error = e;
            }
            T r = result;
            Exception err = error;
            main.post(() -> callback.done(r, err));
        });
    }

    // endregion

    /** Cache of pages already opened in this session: Back and a second visit show them at once */
    private static final Map<String, Page> sPages = Collections.synchronizedMap(new HashMap<>());

    static Page cachedPage(String key) {
        return sPages.get(key);
    }

    static void cachePage(String key, Page page) {
        if (sPages.size() > 40) {
            sPages.clear();
        }
        sPages.put(key, page);
    }
}
