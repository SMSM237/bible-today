package org.bibletoday.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** User records and channel state are kept apart from the bundled Bible. */
final class Diary extends SQLiteOpenHelper {
    private static volatile Diary instance;

    static Diary open(Context context) {
        Diary existing = instance;
        if (existing != null) return existing;
        synchronized (Diary.class) {
            if (instance == null) instance = new Diary(context.getApplicationContext());
            return instance;
        }
    }

    static final class Sermon {
        final long id;
        final LocalDate date;
        final String title;
        final int edition;
        final String videoId;
        final String scanState;
        final int revision;
        final List<Integer> refs = new ArrayList<>();

        Sermon(Cursor row) {
            id = row.getLong(0);
            date = LocalDate.parse(row.getString(1));
            title = row.getString(2);
            edition = row.getInt(3);
            videoId = row.getString(4);
            scanState = row.getString(5);
            revision = row.getInt(6);
        }
    }

    static final class Attempt {
        final LocalDate date;
        final String state;

        Attempt(Cursor row) {
            date = LocalDate.parse(row.getString(0));
            state = row.getString(1);
        }
    }

    private Diary(Context context) {
        super(context, "diary.sqlite", null, 1);
        setWriteAheadLoggingEnabled(true);
    }

    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE sermon(id INTEGER PRIMARY KEY AUTOINCREMENT, date TEXT NOT NULL, "
                + "title TEXT NOT NULL, edition INTEGER NOT NULL, video_id TEXT, "
                + "scan_state TEXT NOT NULL DEFAULT 'waiting', revision INTEGER NOT NULL DEFAULT 0, draft_token TEXT UNIQUE)");
        db.execSQL("CREATE INDEX sermons_by_date ON sermon(date DESC, id DESC)");
        db.execSQL("CREATE INDEX sermons_by_video ON sermon(video_id)");
        db.execSQL("CREATE TABLE passage(sermon_id INTEGER NOT NULL REFERENCES sermon(id) ON DELETE CASCADE, "
                + "ref INTEGER NOT NULL, PRIMARY KEY(sermon_id,ref)) WITHOUT ROWID");
        db.execSQL("CREATE TABLE setting(name TEXT PRIMARY KEY, value TEXT NOT NULL) WITHOUT ROWID");
        db.execSQL("CREATE TABLE scan_attempt(channel TEXT NOT NULL, date TEXT NOT NULL, "
                + "state TEXT NOT NULL, PRIMARY KEY(channel,date)) WITHOUT ROWID");
        db.execSQL("CREATE TABLE candidate(sermon_id INTEGER NOT NULL REFERENCES sermon(id) ON DELETE CASCADE, "
                + "video_id TEXT NOT NULL, video_title TEXT NOT NULL, published TEXT NOT NULL, "
                + "PRIMARY KEY(sermon_id,video_id)) WITHOUT ROWID");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("Unsupported diary schema change");
    }

    List<Sermon> sermons() {
        Map<Long, Sermon> result = new LinkedHashMap<>();
        try (Cursor rows = getReadableDatabase().rawQuery(
                "SELECT s.id,s.date,s.title,s.edition,s.video_id,s.scan_state,s.revision,p.ref "
                        + "FROM sermon s LEFT JOIN passage p ON p.sermon_id=s.id "
                        + "ORDER BY s.date DESC,s.id DESC,p.ref", null)) {
            while (rows.moveToNext()) {
                Sermon sermon = result.get(rows.getLong(0));
                if (sermon == null) {
                    sermon = new Sermon(rows);
                    result.put(sermon.id, sermon);
                }
                if (!rows.isNull(7)) sermon.refs.add(rows.getInt(7));
            }
        }
        return new ArrayList<>(result.values());
    }

    long save(long id, LocalDate date, String title, int edition, List<Integer> passages, String token) {
        String cleanTitle = title.trim();
        if (cleanTitle.isEmpty() || cleanTitle.length() > 120 || date == null || passages.isEmpty()) {
            throw new IllegalArgumentException("A sermon needs a date, title and at least one passage");
        }
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (id == 0) {
                try (Cursor existing = db.rawQuery("SELECT id FROM sermon WHERE draft_token=?", new String[] {token})) {
                    if (existing.moveToFirst()) id = existing.getLong(0);
                }
            }
            ContentValues values = new ContentValues();
            values.put("date", date.toString());
            values.put("title", cleanTitle);
            values.put("edition", edition);
            if (id == 0) {
                values.put("draft_token", token);
                id = db.insertOrThrow("sermon", null, values);
            } else {
                if (db.update("sermon", values, "id=?", idArgs(id)) != 1) {
                    throw new IllegalStateException("The sermon was not found");
                }
                db.execSQL("UPDATE sermon SET revision=revision+1 WHERE id=?", new Object[] {id});
                db.delete("passage", "sermon_id=?", idArgs(id));
                db.delete("candidate", "sermon_id=?", idArgs(id));
            }
            for (int ref : passages) {
                ContentValues passage = new ContentValues();
                passage.put("sermon_id", id);
                passage.put("ref", ref);
                db.insertOrThrow("passage", null, passage);
            }
            db.setTransactionSuccessful();
            return id;
        } finally {
            db.endTransaction();
        }
    }

    String channel() {
        return setting("channel", "");
    }

    int readingEdition() {
        switch (setting("reading_edition", "1")) {
            case "2": return 2;
            case "3": return Bible.WEBP;
            default: return 1;
        }
    }

    void setEdition(int id) {
        putSetting(getWritableDatabase(), "reading_edition", String.valueOf(id));
    }

    void setChannel(String id) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (!id.equals(channel())) {
                putSetting(db, "channel", id);
                db.delete("candidate", null, null);
                db.execSQL("UPDATE sermon SET scan_state='waiting' WHERE video_id IS NULL");
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private String setting(String name, String fallback) {
        try (Cursor row = getReadableDatabase().rawQuery(
                "SELECT value FROM setting WHERE name=?", new String[] {name})) {
            return row.moveToFirst() ? row.getString(0) : fallback;
        }
    }

    private void putSetting(SQLiteDatabase db, String name, String value) {
        ContentValues row = new ContentValues();
        row.put("name", name);
        row.put("value", value);
        db.insertWithOnConflict("setting", null, row, SQLiteDatabase.CONFLICT_REPLACE);
    }

    List<YouTube.Video> candidates(long sermonId) {
        List<YouTube.Video> result = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().rawQuery(
                "SELECT video_id,video_title,published FROM candidate WHERE sermon_id=? AND published>=? "
                        + "ORDER BY published,video_id",
                new String[] {String.valueOf(sermonId), LocalDate.now().minusDays(30).toString()})) {
            while (rows.moveToNext()) result.add(new YouTube.Video(
                    rows.getString(0), rows.getString(1), LocalDate.parse(rows.getString(2))));
        }
        return result;
    }

    void link(long sermonId, String videoId) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues values = new ContentValues();
            values.put("video_id", videoId);
            values.put("scan_state", videoId == null ? "waiting" : "linked");
            db.update("sermon", values, "id=?", idArgs(sermonId));
            db.delete("candidate", "sermon_id=?", idArgs(sermonId));
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    Attempt latestAttempt(String channel) {
        try (Cursor row = getReadableDatabase().rawQuery(
                "SELECT date,state FROM scan_attempt WHERE channel=? ORDER BY date DESC LIMIT 1",
                new String[] {channel})) {
            return row.moveToFirst() ? new Attempt(row) : null;
        }
    }

    boolean attempted(String channel, LocalDate today) {
        try (Cursor row = getReadableDatabase().rawQuery(
                "SELECT 1 FROM scan_attempt WHERE channel=? AND date=?",
                new String[] {channel, today.toString()})) {
            return row.moveToFirst();
        }
    }

    boolean claim(String channel, LocalDate day) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (!channel.equals(channel())) return false;
            ContentValues values = new ContentValues();
            values.put("channel", channel);
            values.put("date", day.toString());
            values.put("state", "checking");
            boolean inserted = db.insertWithOnConflict(
                    "scan_attempt", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1;
            db.setTransactionSuccessful();
            return inserted;
        } finally {
            db.endTransaction();
        }
    }

    void finishScan(String channel, LocalDate day, String state,
                    Map<Long, List<YouTube.Video>> results, List<Sermon> scanned) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues attempt = new ContentValues();
            attempt.put("state", state);
            db.update("scan_attempt", attempt, "channel=? AND date=?", new String[] {channel, day.toString()});
            db.delete("candidate", "published < ?", new String[] {day.minusDays(30).toString()});
            if (channel.equals(channel())) {
                for (Sermon record : scanned) {
                    long id = record.id;
                    if (!sameRecord(db, id, record.revision)) continue;
                    if (!"checked".equals(state)) {
                        setScanState(db, id, "error", null);
                        continue;
                    }
                    db.delete("candidate", "sermon_id=?", idArgs(id));
                    List<YouTube.Video> matches = results.getOrDefault(id, Collections.emptyList());
                    YouTube.Video only = matches.size() == 1 ? matches.get(0) : null;
                    if (only != null && only.strongMatch && uniqueToRecord(db, id, only.id, results)) {
                        setScanState(db, id, "linked", only.id);
                    } else {
                        setScanState(db, id, matches.isEmpty() ? "waiting" : "review", null);
                        for (YouTube.Video match : matches) {
                            ContentValues row = new ContentValues();
                            row.put("sermon_id", id);
                            row.put("video_id", match.id);
                            row.put("video_title", match.title);
                            row.put("published", match.date.toString());
                            db.insertOrThrow("candidate", null, row);
                        }
                    }
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static boolean sameRecord(SQLiteDatabase db, long id, int revision) {
        try (Cursor row = db.rawQuery("SELECT 1 FROM sermon WHERE id=? AND revision=? AND video_id IS NULL",
                new String[] {String.valueOf(id), String.valueOf(revision)})) {
            return row.moveToFirst();
        }
    }

    private static boolean uniqueToRecord(SQLiteDatabase db, long id, String videoId,
                                          Map<Long, List<YouTube.Video>> results) {
        for (Map.Entry<Long, List<YouTube.Video>> other : results.entrySet()) {
            if (other.getKey() == id) continue;
            for (YouTube.Video video : other.getValue()) {
                if (videoId.equals(video.id)) return false;
            }
        }
        try (Cursor row = db.rawQuery("SELECT 1 FROM sermon WHERE video_id=?", new String[] {videoId})) {
            return !row.moveToFirst();
        }
    }

    private static void setScanState(SQLiteDatabase db, long id, String state, String link) {
        ContentValues values = new ContentValues();
        values.put("scan_state", state);
        if (link != null) values.put("video_id", link);
        db.update("sermon", values, "id=?", idArgs(id));
    }

    private static String[] idArgs(long id) {
        return new String[] {String.valueOf(id)};
    }
}
