package org.bibletoday.app;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.job.JobScheduler;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.inspector.WindowInspector;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

/** Runs on a fresh test emulator. The test APK is separate from Bible Today. */
public final class BibleInstrumentation extends Instrumentation {
    private static final String GOOGLE_CHANNEL = "UCK8sQmJBp8GCxrOtXWBpyEA";
    private static final String SAMPLE_VIDEO = "M7lc1UVf-VE";
    private static final String SECOND_VIDEO = "dQw4w9WgXcQ";
    private int checks;
    private Bundle arguments;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        this.arguments = arguments == null ? Bundle.EMPTY : arguments;
        start();
    }

    @Override public void onStart() {
        Bundle report = new Bundle();
        int outcome = Activity.RESULT_OK;
        try {
            Context context = getTargetContext();
            String mode = arguments.getString("mode");
            if ("live".equals(mode)) {
                List<YouTube.Video> videos = YouTube.uploads(GOOGLE_CHANNEL, ZoneId.systemDefault());
                require(!videos.isEmpty(), "official Google channel uploads");
                report.putString("stream", "\nLive YouTube uploads parsed on Android: " + videos.size() + "\n");
            } else if ("live-channel".equals(mode)) {
                require(GOOGLE_CHANNEL.equals(YouTube.resolveChannel(YouTube.channelAddress(
                        "https://m.youtube.com/@Google?si=test"))), "shared Google channel link");
                require("UCBJycsmduvYEL83R_U4JriQ".equals(YouTube.resolveChannel(
                        YouTube.channelAddress("@mkbhd"))), "second public channel handle");
                report.putString("stream", "\nAndroid resolved 2 live YouTube channel addresses.\n");
            } else if ("seed-job".equals(mode)) {
                seedJob(context, report);
            } else if ("verify-job".equals(mode)) {
                verifyJob(context, report, arguments.getString("expected"));
            } else if ("catalog-ui".equals(mode)) {
                catalogUi(context);
                report.putString("stream", "\nBible Today passed " + checks + " link UI checks.\n");
            } else if ("branding".equals(mode)) {
                verifyBranding(context);
                report.putString("stream", "\nBible Today rendered its launcher and in-app marks.\n");
            } else {
                exercise(context);
                report.putString("stream", "\nBible Today passed " + checks + " runtime checks.\n");
            }
        } catch (Throwable failure) {
            outcome = Activity.RESULT_CANCELED;
            report.putString("stream", "\n" + android.util.Log.getStackTraceString(failure));
        }
        finish(outcome, report);
    }

    private void verifyBranding(Context context) throws IOException {
        Drawable launcher = context.getDrawable(context.getApplicationInfo().icon);
        require(launcher instanceof AdaptiveIconDrawable, "launcher loads an adaptive icon");
        AdaptiveIconDrawable icon = (AdaptiveIconDrawable) launcher;
        require(icon.getBackground() != null && icon.getForeground() != null, "launcher has both icon layers");
        if (Build.VERSION.SDK_INT >= 33) require(icon.getMonochrome() != null, "themed icon has its mark");
        writeIcon(icon, new File(context.getCacheDir(), "launcher-icon.png"), 320);
        writeIcon(context.getDrawable(R.drawable.bible_today_icon),
                new File(context.getCacheDir(), "header-icon.png"), 320);
    }

    private void writeIcon(Drawable drawable, File output, int pixels) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888);
        drawable.setBounds(0, 0, pixels, pixels);
        drawable.draw(new Canvas(bitmap));
        require((bitmap.getPixel(pixels / 2, pixels / 2) >>> 24) == 255, "rendered icon has a visible center");
        try (FileOutputStream stream = new FileOutputStream(output)) {
            require(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream), "wrote rendered PNG");
        } finally {
            bitmap.recycle();
        }
    }

    private void catalogUi(Context context) throws Exception {
        Activity activity = startActivitySync(new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<String> opened = new AtomicReference<>();
        AtomicReference<String> reader = new AtomicReference<>();
        ActivityMonitor monitor = new ActivityMonitor() {
            @Override public ActivityResult onStartActivity(Intent intent) {
                if (intent.getComponent() != null
                        && OfficialReaderActivity.class.getName().equals(intent.getComponent().getClassName())) {
                    reader.set(intent.getDataString());
                    return new ActivityResult(Activity.RESULT_OK, null);
                }
                if (Intent.ACTION_VIEW.equals(intent.getAction())) {
                    opened.set(intent.getDataString());
                    return new ActivityResult(Activity.RESULT_OK, null);
                }
                return null;
            }
        };
        addMonitor(monitor);
        try {
            click("찬송가");
            EditText field = (EditText) awaitView(view -> "hymnSearch".equals(view.getTag()));
            runOnMainSync(() -> field.setText("하늘가는 밝은 길이"));
            click("YouTube에서 듣기");
            require("https://www.youtube.com/watch?v=_9igGTg6f1w".equals(opened.get()),
                    "Korean title search opens the exact video");
            runOnMainSync(() -> field.setText("001장"));
            click("YouTube에서 듣기");
            require("https://www.youtube.com/watch?v=TRkiQT8FAg0&list=PLezt_LDEZbr0Z0RIWuBrHjbomFqBpRJnY"
                    .equals(opened.get()), "number search keeps the previous playlists' direct video link");
            click("가사·악보 (공회 앱)");
            require(Hymnal.OFFICIAL_APP.equals(opened.get()), "scores link opens the official app listing");
            click("연속 듣기");
            require("https://www.youtube.com/playlist?list=PLezt_LDEZbr0Z0RIWuBrHjbomFqBpRJnY".equals(opened.get()),
                    "continuous listening opens the prior playlist");
            runOnMainSync(() -> field.setText("646"));
            require(awaitView(view -> view instanceof TextView
                    && "검색 결과가 없습니다".contentEquals(((TextView) view).getText())) != null,
                    "invalid number shows an empty result in the catalog");

            click("성경");
            View chapter = awaitView(view -> "nextChapter".equals(view.getTag()));
            runOnMainSync(chapter::performClick);
            click("영어 WEB");
            click("개역개정");
            require("https://bible.bskorea.or.kr/bible/NKRV/GEN.2".equals(reader.get()), "NKRV opens the current chapter in the app");
            click("영어 WEB");
            click("새번역");
            require("https://bible.bskorea.or.kr/bible/RNKSV/GEN.2".equals(reader.get()), "RNKSV opens the current chapter in the app");
            click("번역본 선택");
            click("개역개정 · 새번역 온라인 대조");
            require("https://bible.bskorea.or.kr/bible/NKRV,RNKSV/GEN.2".equals(reader.get()),
                    "online comparison opens the selected chapter and both versions");
        } finally {
            removeMonitor(monitor);
            runOnMainSync(activity::finish);
        }
    }

    private void click(String title) throws InterruptedException {
        View button = awaitView(view -> view instanceof Button && title.contentEquals(((Button) view).getText()));
        runOnMainSync(button::performClick);
    }

    private View awaitView(Predicate<View> criteria) throws InterruptedException {
        AtomicReference<View> found = new AtomicReference<>();
        for (int attempt = 0; attempt < 40; attempt++) {
            runOnMainSync(() -> {
                for (View root : WindowInspector.getGlobalWindowViews()) {
                    View view = find(root, criteria);
                    if (view != null) {
                        found.set(view);
                        break;
                    }
                }
            });
            if (found.get() != null) return found.get();
            Thread.sleep(100);
        }
        throw new AssertionError("Expected UI control is absent");
    }

    private View find(View view, Predicate<View> criteria) {
        if (!view.isShown()) return null;
        if (criteria.test(view)) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                View found = find(group.getChildAt(index), criteria);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void seedJob(Context context, Bundle report) throws Exception {
        LocalDate today = LocalDate.now();
        List<YouTube.Video> videos = YouTube.uploads(GOOGLE_CHANNEL, ZoneId.systemDefault());
        YouTube.Video recent = videos.stream()
                .filter(video -> !video.date.isBefore(today.minusDays(6)) && !video.date.isAfter(today))
                .findFirst().orElseThrow(() -> new IllegalStateException("No recent public upload"));
        LocalDate day = recent.date.equals(today) ? today.minusDays(1) : recent.date;
        Diary diary = Diary.open(context);
        diary.setChannel(GOOGLE_CHANNEL);
        diary.save(0, day, recent.title, 1, List.of(Bible.ref(1, 1, 1)), "scheduled-job-qa");
        ChannelScanJob.schedule(context, diary);
        int job = context.getSystemService(JobScheduler.class).getAllPendingJobs().stream()
                .filter(item -> item.getId() == 7100 || item.getId() == 7101)
                .findFirst().orElseThrow(() -> new IllegalStateException("Missing scheduled job")).getId();
        report.putString("stream", "\nJOB_ID=" + job + " EXPECTED_VIDEO=" + recent.id + "\n");
    }

    private void verifyJob(Context context, Bundle report, String expected) {
        Diary diary = Diary.open(context);
        Diary.Attempt attempt = diary.latestAttempt(GOOGLE_CHANNEL);
        require(attempt != null && attempt.date.equals(LocalDate.now()) && "checked".equals(attempt.state),
                "the running Android job retrieved the live feed");
        require(diary.sermons().stream().anyMatch(sermon -> expected.equals(sermon.videoId)),
                "the job linked and saved the expected public video");
        report.putString("stream", "\nScheduled job saved the expected video from the live channel.\n");
    }

    private void exercise(Context context) throws Exception {
        Bible bible = Bible.open(context);
        require(bible.books.size() == 66 && bible.editions.size() == 3, "three offline editions open");
        require(bible.book(1).name.equals("창세기") && bible.book(66).name.equals("요한계시록"),
                "canonical browse order");
        List<Bible.Verse> genesis = bible.chapter(2, 1, 1);
        require(genesis.size() == 31 && genesis.get(0).text.equals("태초에 하나님이 천지를 창조하시니라"),
                "KRV verse read from APK SQLite");
        require(!bible.chapter(1, 1, 1).get(0).text.equals(genesis.get(0).text),
                "modern and KRV editions use different sources");
        require(bible.chapter(2, 19, 119).size() == 176, "long chapter coverage");
        int firstVerse = Bible.ref(1, 1, 1);
        require(Bible.comparisonRefs(1, 2, firstVerse).equals(List.of(firstVerse))
                && Bible.comparisonRefs(2, 1, firstVerse).equals(List.of(firstVerse)),
                "parallel editions keep matching references");
        int samuel = Bible.ref(9, 30, 30);
        require(Bible.comparisonRefs(1, 2, samuel + 1).equals(List.of(samuel))
                && bible.passage(2, Bible.comparisonRefs(1, 2, samuel + 1)).get(0).text.contains("헤브론"),
                "1 Samuel closing verse opens the combined KRV verse");
        require(Bible.comparisonRefs(2, 1, samuel).equals(List.of(samuel, samuel + 1))
                && bible.passage(1, Bible.comparisonRefs(2, 1, samuel)).size() == 2,
                "combined KRV verse reads back both PLAY X verses");
        int corinthians = Bible.ref(47, 13, 11);
        require(Bible.comparisonRefs(1, 2, corinthians + 1).equals(List.of(corinthians))
                && Bible.comparisonRefs(2, 1, corinthians).equals(List.of(corinthians, corinthians + 1)),
                "Corinthians greeting maps in both directions");
        require(bible.passage(2, Bible.comparisonRefs(1, 2, corinthians + 3)).get(0).text.contains("교통하심")
                && bible.passage(1, Bible.comparisonRefs(2, 1, corinthians + 1)).get(0).text.contains("성도가"),
                "Corinthians uses the corresponding text despite shifted numbering");
        int john = Bible.ref(43, 3, 16);
        int johnNext = Bible.ref(43, 3, 17);
        int psalm = Bible.ref(19, 23, 1);
        require("시편 23:1 · 요한복음 3:16–17".equals(bible.reference(List.of(psalm, john, johnNext))),
                "grouped verse ranges");
        require(bible.passage(1, List.of(psalm, john)).size() == 2, "cross-book passage fetch");

        Diary diary = Diary.open(context);
        LocalDate today = LocalDate.now();
        require(diary.sermons().isEmpty(), "test environment is empty");
        long first = diary.save(0, today, "평안의 약속", 1, List.of(psalm, john), "instrumented-draft");
        long replay = diary.save(0, today, "평안의 약속", 1, List.of(psalm, john), "instrumented-draft");
        require(first == replay && diary.sermons().size() == 1, "a restored draft cannot duplicate saves");
        diary.link(first, SAMPLE_VIDEO);
        diary.save(first, today, "평안의 말씀", 1, List.of(john, johnNext), "ignored-edit-token");
        long previous = diary.save(0, today.minusDays(1), "믿음의 이야기", 2, List.of(psalm), "previous-day");
        List<Diary.Sermon> readback = diary.sermons();
        require(readback.get(0).title.equals("평안의 말씀")
                && readback.get(0).date.equals(today)
                && readback.get(0).refs.equals(List.of(john, johnNext))
                && SAMPLE_VIDEO.equals(readback.get(0).videoId), "edit preserves date and linked video");
        require(readback.get(1).id == previous && readback.get(1).edition == 2,
                "read back different date and edition");

        boolean refused = false;
        try {
            diary.save(0, today, "", 1, List.of(john), "invalid-title");
        } catch (IllegalArgumentException expected) {
            refused = true;
        }
        require(refused && diary.sermons().size() == 2, "empty title does not write a record");
        require(GOOGLE_CHANNEL.equals(YouTube.channelId("https://www.youtube.com/channel/" + GOOGLE_CHANNEL)),
                "canonical channel link");
        require(YouTube.channelId("https://youtube.com.example/channel/" + GOOGLE_CHANNEL) == null,
                "channel host is validated");
        require("https://www.youtube.com/@Google".equals(YouTube.channelAddress(
                "https://m.youtube.com/@Google/videos?si=x").page.toString())
                && "https://www.youtube.com/@교회".equals(YouTube.channelAddress("@교회").page.toString()),
                "shared channel URLs and Korean handles normalize without tracking parameters");
        require(YouTube.channelAddress("https://www.youtube.com.evil/@Google") == null
                && YouTube.channelAddress("https://www.youtube.com/watch?v=" + SAMPLE_VIDEO) == null,
                "only recognized YouTube channel addresses can be resolved");
        require("m.youtube.com".equals(YouTube.redirectedChannel(YouTube.channelAddress("@Google").page,
                        "https://m.youtube.com/@Google").page.getHost())
                && YouTube.redirectedChannel(YouTube.channelAddress("@Google").page,
                        "https://example.com/@Google") == null,
                "official redirects keep their destination host and do not leave YouTube");
        require(GOOGLE_CHANNEL.equals(YouTube.channelIdFromMetadata("<head><link type='application/rss+xml' "
                + "href='https://www.youtube.com/feeds/videos.xml?channel_id=" + GOOGLE_CHANNEL + "' rel='alternate'></head>")),
                "the advertised channel feed provides its real ID");
        String command = "window['ytCommand'] = {\"commandMetadata\":{\"webCommandMetadata\":"
                + "{\"webPageType\":\"WEB_PAGE_TYPE_CHANNEL\"}},\"browseEndpoint\":{\"browseId\":\"" + GOOGLE_CHANNEL + "\"}}";
        require(GOOGLE_CHANNEL.equals(YouTube.channelIdFromMetadata(
                "{\"browseId\":\"UCBJycsmduvYEL83R_U4JriQ\"};" + command)),
                "channel lookup ignores unrelated channel recommendations");
        require(OfficialBible.isOfficialPage(Uri.parse(OfficialBible.Edition.NKRV.url(1, 1)))
                && !OfficialBible.isOfficialPage(Uri.parse("https://bible.bskorea.or.kr.example/bible"))
                && !OfficialBible.isOfficialPage(Uri.parse("http://bible.bskorea.or.kr/bible")),
                "official in-app reader limits navigation to the published HTTPS origin");
        require(SAMPLE_VIDEO.equals(YouTube.videoId("https://youtu.be/" + SAMPLE_VIDEO + "?x=1")),
                "manual short URL normalization");
        require(YouTube.videoId("https://youtu.be") == null, "incomplete video address is rejected");
        require(!ChannelScanJob.insideWindow(today, today)
                && ChannelScanJob.insideWindow(today, today.plusDays(1))
                && ChannelScanJob.insideWindow(today, today.plusDays(6))
                && !ChannelScanJob.insideWindow(today, today.plusDays(7)), "six-day boundary");
        require(ChannelScanJob.nextDay(readback, today, false).equals(today)
                && ChannelScanJob.nextDay(readback, today, true).equals(today.plusDays(1)),
                "one eligible check day");
        require(ChannelScanJob.nextDay(readback, today.plusDays(6), false) == null,
                "linked and expired records stop scheduling");

        diary.setChannel(GOOGLE_CHANNEL);
        ChannelScanJob.schedule(context, diary);
        JobScheduler jobs = context.getSystemService(JobScheduler.class);
        require(jobs.getAllPendingJobs().stream().anyMatch(job -> job.getId() == 7100 || job.getId() == 7101),
                "persistent Android job is registered");
        require(diary.claim(GOOGLE_CHANNEL, today) && !diary.claim(GOOGLE_CHANNEL, today),
                "daily channel check is reserved only once");

        String sample = "<feed xmlns='http://www.w3.org/2005/Atom'"
                + " xmlns:yt='http://www.youtube.com/xml/schemas/2015'>"
                + "<yt:channelId>" + GOOGLE_CHANNEL + "</yt:channelId><entry>"
                + "<yt:videoId>" + SECOND_VIDEO + "</yt:videoId>"
                + "<yt:channelId>" + GOOGLE_CHANNEL + "</yt:channelId>"
                + "<title>예배 | 믿음의 이야기 | 시편 23:1</title>"
                + "<published>" + today + "T05:00:00Z</published></entry></feed>";
        List<YouTube.Video> data = YouTube.parse(
                new ByteArrayInputStream(sample.getBytes(StandardCharsets.UTF_8)), GOOGLE_CHANNEL, ZoneId.of("UTC"));
        require(data.size() == 1 && data.get(0).id.equals(SECOND_VIDEO), "Atom feed parsing");
        List<YouTube.Video> match = YouTube.match(readback.get(1), bible, data, today);
        require(match.size() == 1 && match.get(0).strongMatch, "same sermon ending in a unique title match");
        List<YouTube.Video> duplicate = YouTube.match("믿음의 이야기", today.minusDays(1), today,
                List.of("시편23:1"),
                List.of(new YouTube.Video(SAMPLE_VIDEO, "믿음의 이야기", today), data.get(0)));
        require(duplicate.size() == 2, "duplicate title becomes a choice");
        require(YouTube.match("믿음의 이야기", today.minusDays(1), today, Collections.emptyList(),
                List.of(new YouTube.Video(SAMPLE_VIDEO, "믿음의 이야기", today.minusDays(3)))).isEmpty(),
                "earlier videos do not match");

        diary.finishScan(GOOGLE_CHANNEL, today, "checked", Collections.singletonMap(previous, duplicate), readback);
        require(diary.candidates(previous).size() == 2 && diary.sermons().get(1).videoId == null,
                "ambiguous candidates persist without auto-linking");
        HashMap<Long, List<YouTube.Video>> identified = new HashMap<>();
        identified.put(previous, match);
        diary.finishScan(GOOGLE_CHANNEL, today, "checked", identified, readback);
        require(diary.candidates(previous).isEmpty() && SECOND_VIDEO.equals(diary.sermons().get(1).videoId),
                "unique automatic match persists under the right sermon");
        require(diary.latestAttempt(GOOGLE_CHANNEL).state.equals("checked"), "attempt status persisted");

        Bible.Verse webJohn = bible.passage(Bible.WEBP, List.of(john)).get(0);
        require(webJohn.text.startsWith("For God so loved the world")
                && bible.chapter(Bible.WEBP, 66, 22).get(20).text.endsWith("Amen."),
                "official English verses at different ends of the database");
        require(bible.passage(Bible.WEBP, List.of(Bible.ref(44, 8, 37))).isEmpty()
                && bible.passage(Bible.WEBP, List.of(Bible.ref(44, 8, 38))).size() == 1,
                "blank WEBP verse does not move following verse numbers");
        require(Bible.comparisonRefs(Bible.WEBP, 2, samuel + 1).equals(List.of(samuel))
                && Bible.comparisonRefs(2, Bible.WEBP, corinthians).equals(List.of(corinthians, corinthians + 1)),
                "English and KRV align combined verses");
        int doxology = Bible.ref(45, 16, 27);
        int englishDoxology = Bible.ref(45, 14, 26);
        int goodbye = Bible.ref(64, 1, 14);
        require(Bible.comparisonRefs(2, Bible.WEBP, doxology).equals(List.of(englishDoxology))
                && Bible.comparisonRefs(Bible.WEBP, 1, englishDoxology).equals(List.of(doxology))
                && Bible.comparisonRefs(Bible.WEBP, 2, goodbye).equals(List.of(goodbye, goodbye + 1)),
                "Romans and 3 John map relocated and combined passages");
        diary.setEdition(Bible.WEBP);
        long english = diary.save(0, today, "영어 본문", Bible.WEBP, List.of(john), "english-edition");
        require(diary.readingEdition() == Bible.WEBP
                && diary.sermons().stream().anyMatch(sermon -> sermon.id == english && sermon.edition == Bible.WEBP),
                "English reading preference and sermon edition persist");
        require(OfficialBible.Edition.NKRV.url(1, 1).equals("https://bible.bskorea.or.kr/bible/NKRV/GEN.1")
                && OfficialBible.Edition.RNKSV.url(43, 3).equals("https://bible.bskorea.or.kr/bible/RNKSV/JHN.3")
                && OfficialBible.parallelUrl(43, 3).equals("https://bible.bskorea.or.kr/bible/NKRV,RNKSV/JHN.3"),
                "KBS links preserve the chosen book, chapter and edition");

        Hymnal hymnal = Hymnal.open(context);
        require(hymnal.search("").size() == 645 && hymnal.song(1).title.equals("만복의 근원 하나님")
                && hymnal.song(645).url.contains("v=2NXi4P3e_Sk&list="), "complete hymnal catalog and former playlist");
        require(hymnal.search("047 장").get(0).url.equals("https://www.youtube.com/watch?v=QXlPb3l-3Uk")
                && hymnal.search("하늘가는 밝은 길이").get(0).url.equals("https://www.youtube.com/watch?v=_9igGTg6f1w"),
                "two supplementary videos open directly from number or title");
        require(hymnal.search("성부 성자와 성령").size() >= 2
                && hymnal.search("646").isEmpty() && hymnal.search("000").isEmpty()
                && hymnal.search("존재하지 않는 노래").isEmpty(), "title matching and empty results");
    }

    private void require(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        checks++;
    }
}
