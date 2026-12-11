package org.bibletoday.app;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** A read-only, versioned copy of the Bible shipped as an APK asset. */
final class Bible {
    private static final String ASSET = "scripture-v2.sqlite";
    private static final int PLAY_X = 1;
    static final int WEBP = 3;
    private static final int KRV = 2;
    private static volatile Bible instance;

    static final class Edition {
        final int id;
        final String name;
        final String attribution;
        final String sourceUrl;
        final String rightsUrl;

        Edition(Cursor row) {
            id = row.getInt(0);
            name = row.getString(1);
            attribution = row.getString(2);
            sourceUrl = row.getString(3);
            rightsUrl = row.getString(4);
        }
    }

    static final class Book {
        final int id;
        final String name;
        final String shortName;
        final int chapters;

        Book(Cursor row) {
            id = row.getInt(0);
            name = row.getString(1);
            shortName = row.getString(2);
            chapters = row.getInt(3);
        }
    }

    static final class Verse {
        final int ref;
        final String text;

        Verse(int ref, String text) {
            this.ref = ref;
            this.text = text;
        }
    }

    final List<Book> books;
    final List<Edition> editions;
    private final SQLiteDatabase database;

    static Bible open(Context context) throws IOException {
        Bible loaded = instance;
        if (loaded != null) return loaded;
        synchronized (Bible.class) {
            if (instance == null) instance = new Bible(context.getApplicationContext());
            return instance;
        }
    }

    private Bible(Context context) throws IOException {
        File destination = new File(context.getFilesDir(), ASSET);
        if (!destination.exists()) {
            File staging = File.createTempFile("scripture-", ".sqlite", context.getFilesDir());
            try {
                try (InputStream source = context.getAssets().open(ASSET);
                     FileOutputStream output = new FileOutputStream(staging)) {
                    byte[] chunk = new byte[32 * 1024];
                    int bytes;
                    while ((bytes = source.read(chunk)) != -1) output.write(chunk, 0, bytes);
                    output.getFD().sync();
                }
                if (!staging.renameTo(destination)) {
                    throw new IOException("Could not install the scripture asset");
                }
            } finally {
                if (staging.exists()) staging.delete();
            }
        }
        database = SQLiteDatabase.openDatabase(destination.getPath(), null,
                SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
        List<Book> loadedBooks = new ArrayList<>();
        try (Cursor rows = database.rawQuery("SELECT id,name,short,chapters FROM book ORDER BY id", null)) {
            while (rows.moveToNext()) loadedBooks.add(new Book(rows));
        }
        List<Edition> loadedEditions = new ArrayList<>();
        try (Cursor rows = database.rawQuery(
                "SELECT id,name,attribution,url,rights FROM edition ORDER BY id", null)) {
            while (rows.moveToNext()) loadedEditions.add(new Edition(rows));
        }
        books = Collections.unmodifiableList(loadedBooks);
        editions = Collections.unmodifiableList(loadedEditions);
    }

    Book book(int book) {
        return books.get(book - 1);
    }

    Edition edition(int edition) {
        return editions.get(edition - 1);
    }

    List<Verse> chapter(int edition, int book, int chapter) {
        List<Verse> verses = new ArrayList<>();
        try (Cursor rows = database.rawQuery(
                "SELECT verse,text FROM verse WHERE edition=? AND book=? AND chapter=? ORDER BY verse",
                new String[] {String.valueOf(edition), String.valueOf(book), String.valueOf(chapter)})) {
            while (rows.moveToNext()) {
                verses.add(new Verse(ref(book, chapter, rows.getInt(0)), rows.getString(1)));
            }
        }
        return verses;
    }

    List<Verse> passage(int edition, List<Integer> refs) {
        List<Verse> result = new ArrayList<>();
        int lastChapter = -1;
        List<Verse> page = Collections.emptyList();
        for (int ref : refs) {
            int group = ref / 1000;
            if (group != lastChapter) {
                page = chapter(edition, bookOf(ref), chapterOf(ref));
                lastChapter = group;
            }
            for (Verse verse : page) {
                if (verse.ref == ref) {
                    result.add(verse);
                    break;
                }
            }
        }
        return result;
    }

    static List<Integer> comparisonRefs(int sourceEdition, int otherEdition, int reference) {
        int book = bookOf(reference);
        int chapter = chapterOf(reference);
        int verse = verseOf(reference);
        boolean fromEnglish = sourceEdition == WEBP && otherEdition != WEBP;
        boolean toEnglish = sourceEdition != WEBP && otherEdition == WEBP;
        if (fromEnglish || toEnglish) {
            // WEB places the closing doxology of Romans in chapter 14.
            if (book == 45) {
                if (fromEnglish && chapter == 14 && verse >= 24) {
                    return Collections.singletonList(ref(book, 16, verse + 1));
                }
                if (toEnglish && chapter == 16 && verse >= 25) {
                    return Collections.singletonList(ref(book, 14, verse - 1));
                }
            }
            // WEB joins the last two numbers in Song of Songs 6 and 3 John.
            int combined = book == 22 && chapter == 6 ? 13 : book == 64 ? 14 : 0;
            if (combined != 0) {
                boolean alreadyCombinedInPlayX = book == 22 && otherEdition == PLAY_X;
                if (toEnglish && verse == combined + 1) return Collections.singletonList(reference - 1);
                if (fromEnglish && verse == combined && !alreadyCombinedInPlayX) {
                    return Arrays.asList(reference, reference + 1);
                }
            }
        }
        boolean toKrv = sourceEdition != KRV && otherEdition == KRV;
        boolean fromKrv = sourceEdition == KRV && otherEdition != KRV;
        if (toKrv || fromKrv) {
            if (book == 9 && chapter == 30) {
                // KRV includes both of the closing verses of 1 Samuel 30 in verse 30.
                if (toKrv && verse == 31) return Collections.singletonList(reference - 1);
                if (fromKrv && verse == 30) return Arrays.asList(reference, reference + 1);
            } else if (book == 47 && chapter == 13) {
                // KRV includes the greeting in verse 11, shifting the remaining verses.
                if (toKrv && verse >= 12) return Collections.singletonList(reference - 1);
                if (fromKrv && verse == 11) return Arrays.asList(reference, reference + 1);
                if (fromKrv && verse >= 12) return Collections.singletonList(reference + 1);
            }
        }
        return Collections.singletonList(reference);
    }

    String reference(List<Integer> refs) {
        if (refs.isEmpty()) return "";
        StringBuilder result = new StringBuilder();
        int index = 0;
        while (index < refs.size()) {
            int start = refs.get(index);
            int end = start;
            if (result.length() > 0) result.append(" · ");
            while (index + 1 < refs.size() && refs.get(index + 1) == end + 1
                    && refs.get(index + 1) / 1000 == start / 1000) {
                end = refs.get(++index);
            }
            result.append(reference(start));
            if (start != end) result.append("–").append(verseOf(end));
            index++;
        }
        return result.toString();
    }

    String reference(int ref) {
        return String.format(Locale.KOREA, "%s %d:%d",
                book(bookOf(ref)).name, chapterOf(ref), verseOf(ref));
    }

    static int ref(int book, int chapter, int verse) {
        return book * 1_000_000 + chapter * 1000 + verse;
    }

    static int bookOf(int ref) {
        return ref / 1_000_000;
    }

    static int chapterOf(int ref) {
        return ref / 1000 % 1000;
    }

    static int verseOf(int ref) {
        return ref % 1000;
    }
}
