package org.bibletoday.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class Hymnal {
    static final int TOTAL = 645;
    static final String TITLE = "21세기 새찬송가";
    static final String OFFICIAL_APP = "https://play.google.com/store/apps/details?id=com.hymnkorea.archive";
    private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern NUMBER = Pattern.compile("[0-9]+장?");
    private static final Pattern VIDEO = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Pattern PLAYLIST = Pattern.compile("PL[A-Za-z0-9_-]{32}");

    static final class Song {
        final int number;
        final String title;
        final String label;
        final String url;
        private final String searchTitle;

        Song(int number, String title, String video, String playlist) {
            this.number = number;
            this.title = title;
            label = number + "장";
            url = YouTube.watchUrl(video) + (playlist.isEmpty() ? "" : "&list=" + playlist);
            searchTitle = normalize(title);
        }
    }

    private final List<Song> songs;
    final String playlistUrl;

    static Hymnal open(Context context) throws IOException, JSONException {
        try (InputStream source = context.getAssets().open("new-hymnal.json");
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int length;
            while ((length = source.read(buffer)) != -1) output.write(buffer, 0, length);
            return new Hymnal(new JSONObject(output.toString(StandardCharsets.UTF_8.name())));
        }
    }

    private Hymnal(JSONObject source) throws JSONException {
        String playlist = source.getString("playlist");
        JSONArray entries = source.getJSONArray("songs");
        if (!PLAYLIST.matcher(playlist).matches() || entries.length() != TOTAL) {
            throw new JSONException("Invalid hymnal catalog");
        }
        playlistUrl = "https://www.youtube.com/playlist?list=" + playlist;
        List<Song> loaded = new ArrayList<>(TOTAL);
        for (int i = 0; i < entries.length(); i++) {
            JSONArray item = entries.getJSONArray(i);
            int number = item.getInt(0);
            String title = item.getString(1).trim();
            String video = item.getString(2);
            if (number != i + 1 || title.isEmpty() || !VIDEO.matcher(video).matches()) {
                throw new JSONException("Invalid entry for hymn " + number);
            }
            loaded.add(new Song(number, title, video, item.optBoolean(3, true) ? playlist : ""));
        }
        songs = Collections.unmodifiableList(loaded);
    }

    Song song(int number) {
        if (number < 1 || number > TOTAL) return null;
        return songs.get(number - 1);
    }

    List<Song> search(String query) {
        if (query.trim().isEmpty()) return songs;
        String key = normalize(query);
        if (key.isEmpty()) return Collections.emptyList();
        if (NUMBER.matcher(key).matches()) {
            String digits = key.replaceFirst("^0+", "").replace("장", "");
            if (digits.isEmpty() || digits.length() > 3) return Collections.emptyList();
            Song match = song(Integer.parseInt(digits));
            return match == null ? Collections.emptyList() : Collections.singletonList(match);
        }
        List<Song> matches = new ArrayList<>();
        for (Song song : songs) {
            if (song.searchTitle.contains(key)) matches.add(song);
        }
        return matches;
    }

    private static String normalize(String text) {
        return NON_WORD.matcher(Normalizer.normalize(text, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT)).replaceAll("");
    }
}
