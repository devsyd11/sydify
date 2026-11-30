package com.liskovsoft.smartyoutubetv2.tv.phone;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Sydify's downloaded playlists and albums: a list's name, cover and songs (their YouTube ids, in order), kept when
 * Download all starts. The songs themselves are the downloaded files; Downloads shows each list with the songs of it
 * that are saved.
 */
final class SydifyOffline {
    private static final String PREFS = "sydify_offline";
    private static final String KEY = "lists";

    static final class OfflineList {
        final String id;
        final String title;
        final String thumb;
        final List<String> songs;
        final long addedMs;

        OfflineList(String id, String title, String thumb, List<String> songs, long addedMs) {
            this.id = id;
            this.title = title != null ? title : "";
            this.thumb = thumb;
            this.songs = songs;
            this.addedMs = addedMs;
        }
    }

    private SydifyOffline() {
    }

    /** All the lists, the most recently downloaded first */
    static synchronized List<OfflineList> lists(Context context) {
        List<OfflineList> out = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs(context).getString(KEY, "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.getJSONObject(i);
                JSONArray ids = o.optJSONArray("songs");
                List<String> songs = new ArrayList<>();
                if (ids != null) {
                    for (int j = 0; j < ids.length(); j++) songs.add(ids.getString(j));
                }
                out.add(new OfflineList(o.getString("id"), o.optString("title"), o.isNull("thumb") ? null : o.optString("thumb", null),
                        songs, o.optLong("added")));
            }
        } catch (JSONException e) {
            // nothing readable: no lists
        }
        return out;
    }

    /** Keeps the list (again, at the top, with its current songs) */
    static synchronized void save(Context context, String id, String title, String thumb, List<String> songs) {
        List<OfflineList> lists = lists(context);
        lists.removeIf(l -> l.id.equals(id));
        lists.add(0, new OfflineList(id, title, thumb, new ArrayList<>(songs), System.currentTimeMillis()));
        write(context, lists);
    }

    static synchronized void remove(Context context, String id) {
        List<OfflineList> lists = lists(context);
        lists.removeIf(l -> l.id.equals(id));
        write(context, lists);
    }

    private static void write(Context context, List<OfflineList> lists) {
        JSONArray array = new JSONArray();
        try {
            for (OfflineList l : lists) {
                JSONArray ids = new JSONArray();
                for (String s : l.songs) ids.put(s);
                array.put(new JSONObject().put("id", l.id).put("title", l.title).put("thumb", l.thumb != null ? l.thumb : JSONObject.NULL)
                        .put("songs", ids).put("added", l.addedMs));
            }
        } catch (JSONException e) {
            return;
        }
        prefs(context).edit().putString(KEY, array.toString()).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
