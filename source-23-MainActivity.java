package org.bibletoday.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.SparseArray;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

public final class MainActivity extends Activity {
    private enum Screen { TODAY, BIBLE, HYMNAL, ARCHIVE, SETTINGS, EDIT }
    private enum Transition { STILL, TAB, OPEN, CLOSE }
    private static final Screen[] DESTINATIONS = {Screen.TODAY, Screen.BIBLE, Screen.HYMNAL, Screen.ARCHIVE, Screen.SETTINGS};
    private static final String[] LABELS = {"오늘", "성경", "찬송가", "기록", "설정"};
    private static final Paper.Icon[] ICONS = {
            Paper.Icon.TODAY, Paper.Icon.BOOK, Paper.Icon.MUSIC, Paper.Icon.ARCHIVE, Paper.Icon.SETTINGS
    };
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.KOREA);
    private static final DateTimeFormatter FULL_DATE = DateTimeFormatter.ofPattern("yyyy년 M월 d일 · EEEE", Locale.KOREA);
    private static final int KRV_ID = 2;
    private static final String KRV_PRINT = "https://www.bskorea.or.kr/prog/catalogue_detail.php?sn=214";

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private Paper paper;
    private FrameLayout root;
    private View tabMarker, animatedPane, journalDetail;
    private int tabMarkerIndex;
    private boolean wide, shortWide, loading, loadError, saving, receiverRegistered;
    private int safeLeft, safeRight;
    private Screen screen = Screen.TODAY;
    private Screen origin = Screen.TODAY;
    private Appearance appearance = Appearance.SYSTEM;
    private Diary diary;
    private Bible bible;
    private Hymnal hymnal;
    private HymnPage hymnPage;
    private final HymnPage.State hymnState = new HymnPage.State();
    private List<Diary.Sermon> sermons = Collections.emptyList();
    private int edition = 1, book = 1, chapter = 1;
    private long selectedId;
    private boolean compactDetail;
    private LocalDate visibleToday = LocalDate.now();
    private Draft draft;
    private ListView verses, journalList;
    private TextView selectionLabel, editorDate, errorLabel;
    private EditText titleInput;
    private Button saveButton;
    private int versePosition, verseOffset;
    private boolean comparisonEnabled;
    private final TreeSet<Integer> comparisonEditions = new TreeSet<>();
    private String noticeText = "";
    private String channelDraft;
    private String channelErrorText = "";
    private boolean connectingChannel;
    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { reload(); }
    };

    private static final class Draft {
        long id;
        int edition;
        String title = "";
        String token = UUID.randomUUID().toString();
        LocalDate date;
        final TreeSet<Integer> refs = new TreeSet<>();
    }

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        appearance = Appearance.current(base);
        appearance.applyBeforeAndroid12(this);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        paper = new Paper(this);
        if (state != null) restore(state);
        root = new FrameLayout(this);
        root.setBackgroundColor(paper.background);
        configureInsets();
        setContentView(root);
        root.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            boolean adapted = r - l - safeLeft - safeRight >= paper.dp(640);
            boolean shortWindow = adapted && b - t < paper.dp(510);
            if (adapted != wide || shortWindow != shortWide) {
                rememberVersePosition();
                wide = adapted;
                shortWide = shortWindow;
                render();
            }
        });
        load();
    }

    @Override protected void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter(ChannelScanJob.CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(changes, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(changes, filter);
        receiverRegistered = true;
        if (diary != null) reload();
    }

    @Override protected void onResume() {
        super.onResume();
        LocalDate now = LocalDate.now();
        if (!now.equals(visibleToday)) {
            visibleToday = now;
            if (bible != null && screen != Screen.EDIT) render();
        }
    }

    @Override protected void onStop() {
        if (receiverRegistered) {
            unregisterReceiver(changes);
            receiverRegistered = false;
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        io.shutdown();
        super.onDestroy();
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        root.requestApplyInsets();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        rememberVersePosition();
        state.putString("screen", screen.name());
        state.putString("origin", origin.name());
        state.putInt("book", book);
        state.putInt("chapter", chapter);
        state.putInt("versePosition", versePosition);
        state.putInt("verseOffset", verseOffset);
        state.putBoolean("comparisonEnabled", comparisonEnabled);
        state.putIntegerArrayList("comparisonEditions", new ArrayList<>(comparisonEditions));
        state.putLong("selected", selectedId);
        state.putBoolean("detail", compactDetail);
        state.putString("hymnQuery", hymnState.query);
        state.putInt("hymnNumber", hymnState.number);
        state.putBoolean("hymnDetail", hymnState.detail);
        state.putString("channelDraft", channelDraft);
        if (draft != null) {
            state.putLong("draftId", draft.id);
            state.putInt("draftEdition", draft.edition);
            state.putString("draftTitle", draft.title);
            state.putString("draftToken", draft.token);
            state.putString("draftDate", draft.date == null ? "" : draft.date.toString());
            state.putIntegerArrayList("refs", new ArrayList<>(draft.refs));
        }
        super.onSaveInstanceState(state);
    }

    private void restore(Bundle state) {
        screen = Screen.valueOf(state.getString("screen", Screen.TODAY.name()));
        origin = Screen.valueOf(state.getString("origin", Screen.TODAY.name()));
        book = state.getInt("book", 1);
        chapter = state.getInt("chapter", 1);
        versePosition = state.getInt("versePosition");
        verseOffset = state.getInt("verseOffset");
        comparisonEnabled = state.getBoolean("comparisonEnabled");
        List<Integer> compared = state.getIntegerArrayList("comparisonEditions");
        if (compared != null) comparisonEditions.addAll(compared);
        selectedId = state.getLong("selected");
        compactDetail = state.getBoolean("detail");
        hymnState.query = state.getString("hymnQuery", "");
        hymnState.number = state.getInt("hymnNumber", 1);
        hymnState.detail = state.getBoolean("hymnDetail");
        channelDraft = state.getString("channelDraft");
        if (state.containsKey("draftEdition")) {
            draft = new Draft();
            draft.id = state.getLong("draftId");
            draft.edition = state.getInt("draftEdition");
            draft.title = state.getString("draftTitle", "");
            draft.token = state.getString("draftToken", draft.token);
            String date = state.getString("draftDate", "");
            if (!date.isEmpty()) draft.date = LocalDate.parse(date);
            List<Integer> refs = state.getIntegerArrayList("refs");
            if (refs != null) draft.refs.addAll(refs);
        }
    }

    private void configureInsets() {
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (!paper.night) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            window.getDecorView().setSystemUiVisibility(flags);
        }
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController bars = view.getWindowInsetsController();
                if (bars != null) {
                    int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    bars.setSystemBarsAppearance(paper.night ? 0 : light, light);
                }
                Insets safe = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                safeLeft = safe.left;
                safeRight = safe.right;
                root.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            } else {
                safeLeft = insets.getSystemWindowInsetLeft();
                safeRight = insets.getSystemWindowInsetRight();
                root.setPadding(safeLeft, insets.getSystemWindowInsetTop(),
                        safeRight, insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::goBack);
        }
    }

    @Override public void onBackPressed() { goBack(); }

    private void goBack() {
        if (screen == Screen.EDIT) {
            if (saving) return;
            if (draft == null || draft.id == 0 && draft.title.trim().isEmpty() && draft.refs.isEmpty()) {
                leaveEditor();
                return;
            }
            Sheet choice = new Sheet("편집을 닫을까요?");
            choice.content.addView(paper.text("저장하기 전의 입력이 사라집니다.", 15, paper.muted, false));
            choice.action("변경 취소", this::leaveEditor);
            choice.show();
        } else if (screen == Screen.HYMNAL && hymnPage != null && hymnPage.showList()) {
            return;
        } else if (compactDetail) {
            compactDetail = false;
            render(Transition.CLOSE);
        } else if (screen != Screen.TODAY) {
            navigate(Screen.TODAY);
        } else {
            finish();
        }
    }

    private void load() {
        loading = true;
        loadError = false;
        render();
        io.execute(() -> {
            try {
                Bible opened = Bible.open(this);
                Diary local = Diary.open(this);
                List<Diary.Sermon> records = local.sermons();
                int reading = local.readingEdition();
                Hymnal songs = loadHymnal();
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    loading = false;
                    bible = opened;
                    diary = local;
                    hymnal = songs;
                    sermons = records;
                    edition = reading;
                    render();
                });
                ChannelScanJob.schedule(this, local);
            } catch (Exception exception) {
                android.util.Log.e("BibleToday", "Could not open local data", exception);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    loading = false;
                    loadError = true;
                    render();
                });
            }
        });
    }

    private Hymnal loadHymnal() {
        try {
            return Hymnal.open(this);
        } catch (java.io.IOException | org.json.JSONException failure) {
            android.util.Log.e("BibleToday", "Could not open the hymnal catalog", failure);
            return null;
        }
    }

    private void reload() {
        if (diary == null || isDestroyed()) return;
        io.execute(() -> {
            List<Diary.Sermon> records = diary.sermons();
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                sermons = records;
                if (screen == Screen.TODAY || screen == Screen.ARCHIVE
                        || screen == Screen.SETTINGS && !(getCurrentFocus() instanceof EditText)) render();
            });
            ChannelScanJob.schedule(this, diary);
        });
    }

    private void navigate(Screen target) {
        if (screen == target && !compactDetail) return;
        if (screen == Screen.HYMNAL) hideKeyboard();
        rememberVersePosition();
        screen = target;
        compactDetail = false;
        selectedId = 0;
        noticeText = "";
        render(Transition.TAB);
    }

    private void rememberVersePosition() {
        if (verses != null && verses.getChildCount() > 0) {
            versePosition = verses.getFirstVisiblePosition();
            verseOffset = verses.getChildAt(0).getTop();
        }
    }

    private void render() {
        render(Transition.STILL);
    }

    private void render(Transition transition) {
        float previousTab = Float.NaN;
        if (transition == Transition.TAB && tabMarker != null && tabMarker.getWidth() > 0) {
            View cell = (View) tabMarker.getParent();
            if (cell.getWidth() > 0) previousTab = tabMarkerIndex + tabMarker.getTranslationX() / cell.getWidth();
        }
        if (animatedPane != null) animatedPane.animate().cancel();
        if (tabMarker != null) tabMarker.animate().cancel();
        View focused = root.findFocus();
        Object focusTag = focused == null || root.isInTouchMode() ? null : focused.getTag();
        root.removeAllViews();
        tabMarker = null;
        animatedPane = null;
        journalDetail = null;
        hymnPage = null;
        verses = null;
        journalList = null;
        LinearLayout main = paper.column();
        root.addView(main, new FrameLayout.LayoutParams(-1, -1));
        if (screen != Screen.EDIT && (wide || screen == Screen.TODAY)) main.addView(wordmark(previousTab));
        if (bible == null || loadError || loading) {
            LinearLayout message = paper.column();
            message.setPadding(paper.dp(22), paper.dp(28), paper.dp(22), paper.dp(20));
            message.addView(paper.heading(loadError ? "성경을 여는 중 문제가 생겼습니다" : "성경을 여는 중", 20));
            if (loadError) {
                paper.gap(message, 12);
                addAction(message, paper.button("다시 열기", null, true, this::load));
            }
            main.addView(message);
            return;
        }
        View content;
        switch (screen) {
            case BIBLE: content = scripture(); break;
            case HYMNAL:
                hymnPage = new HymnPage(this, paper, wide, hymnal, hymnState, this::openUrl, this::load);
                content = hymnPage.view;
                break;
            case ARCHIVE: content = journal(false); break;
            case SETTINGS: content = settings(); break;
            case EDIT: content = editor(); break;
            default: content = journal(true);
        }
        main.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        if (!wide && screen != Screen.EDIT) {
            LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(-1, -2);
            position.setMargins(paper.dp(14), paper.dp(4), paper.dp(14), paper.dp(6));
            main.addView(navigation(true, previousTab), position);
        }
        if (focusTag != null) {
            View replacement = root.findViewWithTag(focusTag);
            if (replacement != null) replacement.requestFocus();
        }
        if (transition != Transition.STILL) {
            animatedPane = transition == Transition.OPEN && journalDetail != null ? journalDetail : content;
            float x = transition == Transition.OPEN ? paper.dp(12) : transition == Transition.CLOSE ? -paper.dp(10) : 0;
            UiMotion.enter(animatedPane, x, transition == Transition.TAB ? paper.dp(5) : 0,
                    transition == Transition.TAB ? 0.86f : 0.92f, transition == Transition.TAB ? 170 : 205);
        }
    }

    private View wordmark(float previousTab) {
        LinearLayout mark = paper.row();
        mark.setGravity(Gravity.CENTER_VERTICAL);
        int edge = paper.dp(wide ? 34 : 21);
        mark.setPadding(edge, paper.dp(8), edge, paper.dp(5));
        mark.setMinimumHeight(paper.dp(wide ? 68 : 47));

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.bible_today_icon);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        mark.addView(icon, new LinearLayout.LayoutParams(paper.dp(wide ? 34 : 26), paper.dp(wide ? 34 : 26)));

        TextView title = paper.text("Bible Today", wide ? 19 : 17, paper.ink, true);
        title.setLetterSpacing(-0.02f);
        LinearLayout.LayoutParams titleFrame = new LinearLayout.LayoutParams(0, -2, 1);
        titleFrame.setMarginStart(paper.dp(10));
        mark.addView(title, titleFrame);
        if (wide && bible != null) {
            mark.addView(navigation(false, previousTab), new LinearLayout.LayoutParams(paper.dp(416), -2));
        }
        return mark;
    }

    private View navigation(boolean stacked, float previousTab) {
        FrameLayout rail = new FrameLayout(this);
        rail.setBackground(paper.shape(paper.surface, stacked ? 27 : 23, paper.divider, 1));
        rail.setClipToOutline(true);
        int inset = paper.dp(4);
        rail.setPadding(inset, inset, inset, inset);
        float fontGrowth = Math.max(0, getResources().getConfiguration().fontScale - 1f);
        int tabHeight = paper.dp((stacked ? 55 : 48) + 16 * fontGrowth);

        LinearLayout track = paper.row();
        track.setClipChildren(false);
        track.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        rail.addView(track, new FrameLayout.LayoutParams(-1, tabHeight));

        LinearLayout tabs = paper.row();
        tabs.setBaselineAligned(false);
        rail.addView(tabs, new FrameLayout.LayoutParams(-1, tabHeight));
        for (int index = 0; index < DESTINATIONS.length; index++) {
            Screen target = DESTINATIONS[index];
            boolean selected = target == screen;
            if (selected) {
                FrameLayout cell = new FrameLayout(this);
                cell.setClipChildren(false);
                View marker = new View(this);
                marker.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                marker.setBackground(paper.shape(paper.selectionFill, stacked ? 22 : 18, 0, 0));
                FrameLayout.LayoutParams plate = new FrameLayout.LayoutParams(-1, -1);
                plate.setMargins(paper.dp(2), 0, paper.dp(2), 0);
                cell.addView(marker, plate);
                tabMarker = marker;
                tabMarkerIndex = index;
                if (!Float.isNaN(previousTab)) {
                    final float delta = previousTab - index;
                    cell.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                        @Override public void onLayoutChange(View view, int l, int t, int r, int b,
                                                             int oldL, int oldT, int oldR, int oldB) {
                            view.removeOnLayoutChangeListener(this);
                            UiMotion.moveSelection(marker, delta * view.getWidth());
                        }
                    });
                }
                track.addView(cell, new LinearLayout.LayoutParams(0, -1, 1));
            } else track.addView(new View(this), new LinearLayout.LayoutParams(0, -1, 1));
            Button tab = paper.nav(LABELS[index], ICONS[index], selected, stacked, () -> navigate(target));
            tab.setTag(target);
            tabs.addView(tab, new LinearLayout.LayoutParams(0, -1, 1));
        }
        return rail;
    }

    private void addAction(LinearLayout group, Button button) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, -2);
        size.gravity = Gravity.START;
        group.addView(button, size);
    }

    private LinearLayout paddedPage() {
        LinearLayout page = paper.column();
        int edge = paper.dp(wide ? 34 : 20);
        page.setPadding(edge, paper.dp(wide ? 13 : 10), edge, paper.dp(wide ? 18 : 6));
        return page;
    }

    private void pageTitle(LinearLayout page, String title) {
        page.addView(paper.folioTitle(title, wide ? 34 : 32, paper.ink));
        paper.gap(page, 13);
    }

    private void panel(View view) {
        view.setBackground(paper.shape(paper.surface, 17, paper.divider, 1));
        view.setClipToOutline(true);
    }

    private ScrollView scroll(View child) {
        ScrollView view = new ScrollView(this);
        view.setClipToPadding(false);
        view.addView(child);
        return view;
    }

    private View split(View index, View page) {
        LinearLayout spread = paper.row();
        spread.setBaselineAligned(false);
        spread.addView(index, new LinearLayout.LayoutParams(0, -1, 0.36f));
        LinearLayout.LayoutParams detail = new LinearLayout.LayoutParams(0, -1, 0.64f);
        detail.setMarginStart(paper.dp(20));
        spread.addView(page, detail);
        return spread;
    }

    private View journal(boolean todayOnly) {
        LocalDate today = LocalDate.now();
        List<Diary.Sermon> records = new ArrayList<>();
        for (Diary.Sermon sermon : sermons) if (!todayOnly || sermon.date.equals(today)) records.add(sermon);
        Diary.Sermon chosen = findSelected(records);
        LinearLayout page = paddedPage();
        if (compactDetail && chosen != null && !wide) {
            page.addView(backHeading(todayOnly ? "오늘의 설교" : "설교 기록", () -> {
                compactDetail = false;
                render(Transition.CLOSE);
            }));
            paper.gap(page, 4);
            page.addView(article(chosen), new LinearLayout.LayoutParams(-1, 0, 1));
            return page;
        }
        page.addView(paper.folioTitle(todayOnly ? "오늘" : "설교 기록", wide ? 36 : 32, paper.ink));
        if (todayOnly) {
            paper.gap(page, 5);
            page.addView(paper.text(today.format(FULL_DATE), 15, paper.sub, true));
        }
        paper.gap(page, wide ? 19 : 15);
        View index = journalIndex(records, chosen, todayOnly);
        if (wide) {
            View detail = chosen == null ? scroll(emptyArticle(todayOnly)) : article(chosen);
            journalDetail = detail;
            page.addView(split(index, detail), new LinearLayout.LayoutParams(-1, 0, 1));
        } else {
            page.addView(index, new LinearLayout.LayoutParams(-1, 0, 1));
        }
        return page;
    }

    private Diary.Sermon findSelected(List<Diary.Sermon> records) {
        for (Diary.Sermon sermon : records) if (sermon.id == selectedId) return sermon;
        return records.isEmpty() ? null : records.get(0);
    }

    private View journalIndex(List<Diary.Sermon> records, Diary.Sermon chosen, boolean todayOnly) {
        ListView list = listView();
        if (wide) {
            list.setPadding(0, paper.dp(4), paper.dp(4), paper.dp(9));
        }
        LinearLayout header = paper.column();
        LinearLayout titleRow = paper.row();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(paper.folioTitle(todayOnly ? "오늘의 설교" : "날짜별 설교", 19, paper.ink),
                new LinearLayout.LayoutParams(0, -2, 1));
        if (!records.isEmpty()) {
            titleRow.addView(paper.text(records.size() + "편", 12, paper.muted, false));
        }
        header.addView(titleRow);
        paper.gap(header, 12);
        if (todayOnly) {
            addAction(header, paper.button("설교 기록하기", Paper.Icon.PLUS, true, () -> startDraft(null)));
            paper.gap(header, 14);
        }
        header.addView(paper.line());
        list.addHeaderView(header, null, false);

        if (records.isEmpty()) {
            LinearLayout state = paper.column();
            state.setPadding(0, paper.dp(16), 0, paper.dp(12));
            state.addView(paper.text(todayOnly ? "오늘 저장한 설교가 없습니다." : "아직 저장한 설교가 없습니다.",
                    14, paper.muted, false));
            if (!wide && todayOnly) {
                paper.gap(state, 24);
                state.addView(emptyArticle(true));
            } else if (!wide) {
                paper.gap(state, 9);
                addAction(state, paper.button("오늘로 이동", Paper.Icon.NEXT, false, () -> navigate(Screen.TODAY)));
            }
            list.addFooterView(state, null, false);
        }
        list.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return records.size(); }
            @Override public Object getItem(int position) { return records.get(position); }
            @Override public long getItemId(int position) { return records.get(position).id; }
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                Diary.Sermon record = records.get(position);
                boolean dayStart = !todayOnly && (position == 0
                        || !records.get(position - 1).date.equals(record.date));
                boolean monthStart = !todayOnly && (position == 0
                        || !java.time.YearMonth.from(records.get(position - 1).date)
                        .equals(java.time.YearMonth.from(record.date)));
                boolean selected = wide && chosen != null && record.id == chosen.id;

                LinearLayout item = paper.column();
                if (monthStart) {
                    String month = record.date.format(DateTimeFormatter.ofPattern("yyyy년 M월", Locale.KOREA));
                    TextView monthLabel = paper.text(month, 12, paper.sub, true);
                    monthLabel.setPadding(0, paper.dp(position == 0 ? 12 : 16), 0, paper.dp(6));
                    item.addView(monthLabel);
                }
                LinearLayout row = paper.row();
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(paper.dp(63));
                row.setPadding(paper.dp(9), paper.dp(10), paper.dp(8), paper.dp(10));
                row.setBackground(paper.actionSurface(selected ? paper.selectionFill : android.graphics.Color.TRANSPARENT,
                        11, 0, paper.primary));
                if (!todayOnly) {
                    LinearLayout date = paper.column();
                    if (dayStart) {
                        date.addView(paper.text(String.valueOf(record.date.getDayOfMonth()), 19, paper.sub, true));
                        date.addView(paper.text(record.date.format(DateTimeFormatter.ofPattern("EEE", Locale.KOREA)),
                                11, paper.muted, false));
                    }
                    row.addView(date, new LinearLayout.LayoutParams(paper.dp(35), -2));
                }
                LinearLayout label = paper.column();
                row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
                TextView title = paper.text(record.title, 16, paper.ink, true);
                title.setMaxLines(2);
                title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                label.addView(title);
                paper.gap(label, 4);
                label.addView(paper.text(shortRefs(record.refs), 12, paper.muted, false));
                ImageView arrow = new ImageView(MainActivity.this);
                arrow.setImageDrawable(paper.icon(selected ? Paper.Icon.CHECK : Paper.Icon.NEXT,
                        selected ? paper.sub : paper.muted, 15));
                arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams arrowSpace = new LinearLayout.LayoutParams(paper.dp(16), paper.dp(16));
                arrowSpace.setMarginStart(paper.dp(5));
                row.addView(arrow, arrowSpace);
                item.setSelected(selected);
                if (Build.VERSION.SDK_INT >= 30) item.setStateDescription(selected ? "열람 중" : null);
                item.addView(row);
                item.addView(paper.line());
                return item;
            }
        });
        list.setOnItemClickListener((parent, view, position, id) -> {
            Object item = parent.getItemAtPosition(position);
            if (item instanceof Diary.Sermon) {
                selectedId = ((Diary.Sermon) item).id;
                compactDetail = true;
                noticeText = "";
                int index = list.getFirstVisiblePosition();
                int offset = list.getChildCount() == 0 ? 0 : list.getChildAt(0).getTop();
                render(Transition.OPEN);
                if (wide && journalList != null) journalList.setSelectionFromTop(index, offset);
            }
        });
        journalList = list;
        return list;
    }

    private View emptyArticle(boolean todayOnly) {
        LinearLayout page = paper.column();
        if (wide) page.setPadding(paper.dp(17), paper.dp(13), paper.dp(17), paper.dp(13));
        if (!todayOnly) {
            page.addView(paper.folioTitle("설교 본문", 21, paper.ink));
            paper.gap(page, 9);
            page.addView(paper.text("기록을 선택하면 이곳에서 본문을 읽을 수 있습니다.", 14, paper.muted, false));
            return page;
        }
        page.addView(paper.folioTitle("성경 읽기", 22, paper.ink));
        paper.gap(page, 7);
        page.addView(paper.text(bible.book(book).name + " " + chapter + "장 · " + editionLabel(bible.edition(edition)),
                13, paper.sub, true));
        List<Bible.Verse> passage = bible.chapter(edition, book, chapter);
        if (!passage.isEmpty()) {
            paper.gap(page, 12);
            LinearLayout excerpt = paper.row();
            excerpt.setBaselineAligned(false);
            excerpt.setPadding(paper.dp(14), paper.dp(15), paper.dp(14), paper.dp(15));
            excerpt.setBackground(paper.shape(paper.verse.background, 15, paper.verse.divider, 1));
            TextView number = paper.text(String.valueOf(Bible.verseOf(passage.get(0).ref)), 13, paper.verse.number, true);
            number.setPadding(0, paper.dp(3), 0, 0);
            excerpt.addView(number, new LinearLayout.LayoutParams(paper.dp(26), -2));
            TextView preview = paper.scriptureText(passage.get(0).text, 17);
            preview.setMaxLines(3);
            preview.setEllipsize(android.text.TextUtils.TruncateAt.END);
            excerpt.addView(preview, new LinearLayout.LayoutParams(0, -2, 1));
            page.addView(excerpt);
            paper.gap(page, 6);
        }
        addAction(page, paper.button("성경 열기", Paper.Icon.NEXT, false, () -> navigate(Screen.BIBLE)));
        return page;
    }

    private View article(Diary.Sermon sermon) {
        ListView list = listView();
        LinearLayout heading = paper.column();
        heading.setPadding(0, paper.dp(2), 0, paper.dp(9));
        heading.addView(paper.text(sermon.date.format(FULL_DATE), 12, paper.sub, true));
        paper.gap(heading, 8);
        heading.addView(paper.folioTitle(sermon.title, wide ? 29 : 26, paper.ink));
        paper.gap(heading, 10);
        heading.addView(paper.text(shortRefs(sermon.refs), 15, paper.ink, true));
        paper.gap(heading, 4);
        heading.addView(paper.text(editionLabel(bible.edition(sermon.edition)), 12, paper.muted, false));
        paper.gap(heading, 13);
        heading.addView(paper.line());
        if (!noticeText.isEmpty()) {
            paper.gap(heading, 9);
            TextView feedback = paper.text(noticeText, 13, paper.sub, true);
            feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            heading.addView(feedback);
        }
        list.addHeaderView(heading, null, false);
        list.addFooterView(videoSection(sermon), null, false);
        list.setAdapter(new VerseRows(bible.passage(sermon.edition, sermon.refs), sermon.edition, false, true));
        return list;
    }

    private View videoSection(Diary.Sermon sermon) {
        LinearLayout section = paper.column();
        section.setPadding(0, paper.dp(8), 0, paper.dp(14));
        section.addView(paper.line());
        paper.gap(section, 15);
        section.addView(paper.folioTitle("설교 영상", 20, paper.ink));
        paper.gap(section, 8);
        boolean linked = sermon.videoId != null;
        List<YouTube.Video> candidates = linked ? Collections.emptyList() : diary.candidates(sermon.id);
        String status;
        if (linked) status = "YouTube 영상 연결됨";
        else if (!candidates.isEmpty()) status = "같은 설교인지 영상 후보를 확인해 주세요.";
        else if (diary.channel().isEmpty()) status = "설정에서 유튜브 채널을 등록할 수 있습니다.";
        else if (LocalDate.now().isAfter(sermon.date.plusDays(6))) status = "자동 확인 기간이 지났습니다.";
        else if ("error".equals(sermon.scanState)) status = "최근 채널 확인에 실패했습니다.";
        else status = "설교 다음 날부터 6일 동안 일치하는 영상을 확인합니다.";
        section.addView(paper.text(status, 14, paper.muted, false));
        paper.gap(section, 10);
        if (linked) {
            addAction(section, paper.button("YouTube에서 열기", Paper.Icon.PLAY, true,
                    () -> openUrl(YouTube.watchUrl(sermon.videoId))));
            paper.gap(section, 7);
            section.addView(paper.text("요약 기준 확정 대기", 12, paper.muted, false));
            paper.gap(section, 4);
        } else if (!candidates.isEmpty()) {
            addAction(section, paper.button("영상 후보 " + candidates.size() + "개 보기", Paper.Icon.PLAY, true,
                    () -> showCandidates(sermon, candidates)));
            paper.gap(section, 6);
        }
        addAction(section, paper.button(linked ? "영상 링크 관리" : "영상 링크 직접 입력",
                Paper.Icon.LINK, false, () -> editLink(sermon)));
        addAction(section, paper.button("설교 편집", Paper.Icon.PEN, false, () -> startDraft(sermon)));
        return section;
    }

    private String shortRefs(List<Integer> refs) {
        String reference = bible.reference(refs);
        if (reference.length() <= 75) return reference;
        return bible.reference(refs.get(0)) + " 외 " + (refs.size() - 1) + "개 구절";
    }

    private View scripture() {
        LinearLayout page = paddedPage();
        pageTitle(page, "성경");
        if (wide) {
            LinearLayout index = paper.column();
            panel(index);
            index.setPadding(paper.dp(13), paper.dp(12), paper.dp(13), paper.dp(12));
            index.addView(paper.heading("번역본", 13));
            index.addView(dropdown(editionLabel(bible.edition(edition)), this::chooseEdition));
            paper.gap(index, 6);
            addAction(index, sermonPassageButton());
            View indexPage = index;
            if (shortWide) indexPage = scroll(index);
            else {
                paper.gap(index, 16);
                index.addView(paper.line());
                paper.gap(index, 14);
                index.addView(paper.heading("장 바로가기", 15));
                paper.gap(index, 9);
                android.widget.GridView chapters = chapterGrid(bible.book(book),
                        android.widget.GridView.AUTO_FIT, number -> setChapter(book, number));
                index.addView(chapters, new LinearLayout.LayoutParams(-1, 0, 1));
                if (chapter > 16) chapters.setSelection(chapter - 1);
            }
            page.addView(split(indexPage, readingPane(false, true)), new LinearLayout.LayoutParams(-1, 0, 1));
        } else {
            page.addView(readingPane(false, false), new LinearLayout.LayoutParams(-1, 0, 1));
        }
        return page;
    }

    private Button sermonPassageButton() {
        return paper.tintedButton("설교 구절 선택", Paper.Icon.BOOK, () -> startDraft(null));
    }

    private Button dropdown(String label, Runnable action) {
        Button button = paper.button(label, null, false, action);
        button.setPadding(paper.dp(10), paper.dp(6), paper.dp(10), paper.dp(6));
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setCompoundDrawablesRelative(null, null, paper.icon(Paper.Icon.DOWN, paper.primary, 14), null);
        button.setCompoundDrawablePadding(paper.dp(5));
        return button;
    }

    private View readingPane(boolean selecting, boolean editionInSidebar) {
        int version = selecting ? draft.edition : edition;
        LinearLayout reader = paper.column();
        LinearLayout tools = paper.row();
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.setPadding(paper.dp(5), 0, paper.dp(5), 0);
        Button bookButton = dropdown(bible.book(book).name, this::chooseBook);
        bookButton.setTag("bookPicker");
        bookButton.setSingleLine(true);
        bookButton.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tools.addView(bookButton);
        Button chapterButton = dropdown(chapter + "장", this::chooseChapter);
        chapterButton.setTag("chapterPicker");
        tools.addView(chapterButton);
        if (!selecting && !editionInSidebar) {
            Button editionButton = dropdown(editionLabel(bible.edition(version)), this::chooseEdition);
            editionButton.setTextSize(12);
            View spacing = new View(this);
            spacing.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            tools.addView(spacing, new LinearLayout.LayoutParams(0, 1, 1));
            tools.addView(editionButton);
            int natural = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
            chapterButton.measure(natural, natural);
            editionButton.measure(natural, natural);
            final int reserve = chapterButton.getMeasuredWidth() + editionButton.getMeasuredWidth() + paper.dp(10);
            tools.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
                int limit = Math.max(paper.dp(48), r - l - reserve);
                if (bookButton.getMaxWidth() != limit) bookButton.setMaxWidth(limit);
            });
            bookButton.setMaxWidth(Math.max(paper.dp(48),
                    root.getWidth() - root.getPaddingLeft() - root.getPaddingRight() - paper.dp(40) - reserve));
        }
        LinearLayout controls = paper.column();
        panel(controls);
        controls.addView(tools, new LinearLayout.LayoutParams(-1, -2));
        if (bible.editions.size() > 1) {
            View divider = paper.line();
            LinearLayout.LayoutParams rule = new LinearLayout.LayoutParams(-1, 1);
            rule.setMarginStart(paper.dp(10));
            rule.setMarginEnd(paper.dp(10));
            controls.addView(divider, rule);
            controls.addView(comparisonControls(version), new LinearLayout.LayoutParams(-1, -2));
        }
        reader.addView(controls, new LinearLayout.LayoutParams(wide ? -2 : -1, -2));
        paper.gap(reader, 8);
        FrameLayout sheet = new FrameLayout(this);
        sheet.setBackground(paper.shape(paper.verse.background, 18, paper.verse.divider, 1));
        sheet.setClipToOutline(true);
        verses = listView();
        verses.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        verses.setScrollBarSize(paper.dp(2));
        int inset = paper.dp(wide ? 19 : 13);
        verses.setPadding(inset, paper.dp(7), inset, paper.dp(7));
        verses.setClipToPadding(false);
        verses.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            int margin = Math.max(inset, (r - l - paper.dp(650)) / 2);
            if (margin != view.getPaddingLeft()) view.setPadding(margin, paper.dp(7), margin, paper.dp(7));
        });
        VerseRows rows = new VerseRows(bible.chapter(version, book, chapter), version, selecting, false);
        verses.setAdapter(rows);
        if (selecting) {
            verses.setItemsCanFocus(true);
            verses.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        }
        sheet.addView(verses, new FrameLayout.LayoutParams(-1, -1));
        reader.addView(sheet, new LinearLayout.LayoutParams(-1, 0, 1));
        if (versePosition < rows.getCount()) verses.setSelectionFromTop(versePosition, verseOffset);
        paper.gap(reader, 4);

        LinearLayout paging = paper.row();
        paging.setGravity(Gravity.CENTER_VERTICAL);
        Button prev = paper.iconButton(Paper.Icon.BACK, "이전 장", () -> turn(-1));
        prev.setTag("previousChapter");
        prev.setEnabled(book > 1 || chapter > 1);
        prev.setAlpha(prev.isEnabled() ? 1 : 0.42f);
        Button next = paper.iconButton(Paper.Icon.NEXT, "다음 장", () -> turn(1));
        next.setTag("nextChapter");
        next.setEnabled(book < bible.books.size() || chapter < bible.book(book).chapters);
        next.setAlpha(next.isEnabled() ? 1 : 0.42f);
        paging.addView(prev);
        View middle;
        if (!selecting && !editionInSidebar) {
            FrameLayout center = new FrameLayout(this);
            center.setPadding(paper.dp(4), 0, paper.dp(4), 0);
            center.addView(sermonPassageButton(), new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
            middle = center;
        } else {
            TextView position = paper.text(chapter + " / " + bible.book(book).chapters, 12, paper.muted, false);
            position.setContentDescription("전체 " + bible.book(book).chapters + "장 가운데 " + chapter + "장");
            position.setGravity(Gravity.CENTER);
            middle = position;
        }
        paging.addView(middle, new LinearLayout.LayoutParams(0, -2, 1));
        paging.addView(next);
        reader.addView(paging);
        return reader;
    }

    private void turn(int direction) {
        int target = chapter + direction;
        if (target < 1 && book > 1) setChapter(book - 1, bible.book(book - 1).chapters);
        else if (target > bible.book(book).chapters && book < bible.books.size()) setChapter(book + 1, 1);
        else if (target >= 1 && target <= bible.book(book).chapters) setChapter(book, target);
    }

    private void setChapter(int newBook, int newChapter) {
        int direction = Integer.compare(newBook * 1000 + newChapter, book * 1000 + chapter);
        book = newBook;
        chapter = newChapter;
        versePosition = 0;
        verseOffset = 0;
        hideKeyboard();
        render();
        if (direction != 0 && verses != null) {
            animatedPane = verses;
            UiMotion.enter(verses, direction * paper.dp(9), 0, 0.82f, 155);
        }
    }

    private void chooseBook() {
        hideKeyboard();
        Sheet sheet = new Sheet("성경 책 선택");
        EditText search = paper.field("책 이름 또는 약어", "", 45, false);
        sheet.content.addView(search);
        paper.gap(sheet.content, 4);
        ListView books = listView();
        List<Bible.Book> results = new ArrayList<>(bible.books);
        BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return results.size(); }
            @Override public Object getItem(int i) { return results.get(i); }
            @Override public long getItemId(int i) { return results.get(i).id; }
            @Override public View getView(int i, View recycled, ViewGroup parent) {
                Bible.Book entry = results.get(i);
                return sheetRow(entry.name, entry.id == book);
            }
        };
        LinearLayout categories = paper.row();
        Button oldTestament = paper.button("구약", null, false, () -> {
            search.setText("");
            books.setSelection(0);
        });
        Button newTestament = paper.button("신약", null, false, () -> {
            search.setText("");
            books.setSelection(39);
        });
        categories.addView(oldTestament, new LinearLayout.LayoutParams(0, -2, 1));
        categories.addView(newTestament, new LinearLayout.LayoutParams(0, -2, 1));
        sheet.content.addView(categories);
        sheet.content.addView(paper.line());
        sheet.content.addView(books, new LinearLayout.LayoutParams(-1, sheet.listHeight(292)));
        books.setAdapter(adapter);
        books.setOnItemClickListener((parent, view, position, id) -> {
            int selected = results.get(position).id;
            sheet.dismissForNext();
            setChapter(selected, 1);
            chooseChapter();
        });
        search.addTextChangedListener(watch(value -> {
            String filter = value.trim();
            results.clear();
            for (Bible.Book entry : bible.books) {
                if (entry.name.contains(filter) || entry.shortName.equals(filter)) results.add(entry);
            }
            adapter.notifyDataSetChanged();
        }));
        sheet.show();
        books.setSelection(book - 1);
    }

    private TextView sheetRow(String label, boolean selected) {
        TextView row = paper.text(label, 15, selected ? paper.primary : paper.ink, selected);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinHeight(paper.dp(49));
        row.setPadding(paper.dp(10), paper.dp(8), paper.dp(10), paper.dp(8));
        row.setSelected(selected);
        row.setBackground(paper.actionSurface(selected ? paper.selectionFill : paper.surface, 9, 0, paper.primary));
        if (selected && Build.VERSION.SDK_INT >= 30) row.setStateDescription("선택됨");
        return row;
    }

    private void chooseChapter() {
        hideKeyboard();
        Bible.Book current = bible.book(book);
        Sheet sheet = new Sheet(current.name + " · 장 선택");
        int columns = Math.max(1, Math.min(5, (sheet.width() - paper.dp(32)) / paper.dp(52)));
        android.widget.GridView grid = chapterGrid(current, columns, number -> {
            sheet.dialog.dismiss();
            setChapter(book, number);
        });
        int rows = (current.chapters + columns - 1) / columns;
        sheet.content.addView(grid, new LinearLayout.LayoutParams(-1, sheet.listHeight(Math.min(rows * 54, 324))));
        sheet.show();
        if (chapter > 25) grid.setSelection(chapter - 1);
    }

    private android.widget.GridView chapterGrid(Bible.Book current, int columns, IntConsumer open) {
        android.widget.GridView grid = new android.widget.GridView(this);
        grid.setNumColumns(columns);
        grid.setColumnWidth(paper.dp(48));
        grid.setHorizontalSpacing(paper.dp(5));
        grid.setVerticalSpacing(paper.dp(5));
        grid.setVerticalScrollBarEnabled(true);
        grid.setSelector(paper.actionSurface(android.graphics.Color.TRANSPARENT, 9, 0, paper.primary));
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return current.chapters; }
            @Override public Object getItem(int i) { return i + 1; }
            @Override public long getItemId(int i) { return i + 1; }
            @Override public View getView(int i, View recycled, ViewGroup parent) {
                int value = i + 1;
                TextView cell = sheetRow(String.valueOf(value), value == chapter);
                cell.setGravity(Gravity.CENTER);
                cell.setContentDescription(value + "장");
                cell.setBackground(paper.actionSurface(value == chapter ? paper.selectionFill : android.graphics.Color.TRANSPARENT,
                        9, value == chapter ? paper.primary : 0, paper.primary));
                return cell;
            }
        });
        grid.setOnItemClickListener((parent, view, which, id) -> open.accept(which + 1));
        return grid;
    }

    private void chooseEdition() {
        Sheet sheet = new Sheet("읽을 번역본");
        LinearLayout options = paper.column();
        options.addView(paper.heading("기기에서 읽기", 14));
        paper.gap(options, 7);
        for (Bible.Edition option : readingOptions()) {
            options.addView(editionChoice(option, option.id == edition, () -> {
                sheet.dialog.dismiss();
                changeEdition(option.id);
            }));
            paper.gap(options, 4);
        }
        paper.gap(options, 9);
        options.addView(paper.heading("대한성서공회 온라인", 14));
        paper.gap(options, 4);
        addOfficialBibleOptions(options, sheet);
        sheet.content.addView(scroll(options), new LinearLayout.LayoutParams(-1, sheet.listHeight(420)));
        sheet.show();
    }

    private void addOfficialBibleOptions(LinearLayout options, Sheet sheet) {
        for (OfficialBible.Edition option : OfficialBible.Edition.values()) {
            Button link = paper.button(option.title, Paper.Icon.BOOK, false, () -> {
                sheet.dismissForNext();
                startActivity(OfficialReaderActivity.open(this, option.title, option.url(book, chapter)));
            });
            link.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            options.addView(link, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    private List<Bible.Edition> readingOptions() {
        List<Bible.Edition> options = new ArrayList<>(bible.editions);
        options.sort(java.util.Comparator.comparingInt(option -> option.id == KRV_ID ? 0 : 1));
        return options;
    }

    private String editionLabel(Bible.Edition option) {
        if (option.id == Bible.WEBP) return "영어 WEB";
        return option.name;
    }

    private View comparisonControls(int baseEdition) {
        LinearLayout row = paper.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(paper.dp(5), 0, paper.dp(5), 0);
        Switch toggle = paper.toggle("번역 비교", comparisonEnabled);
        toggle.setTag("comparisonToggle");
        toggle.setOnCheckedChangeListener((button, checked) -> {
            comparisonEnabled = checked;
            refreshComparisonRows();
        });
        row.addView(toggle);
        View space = new View(this);
        space.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(space, new LinearLayout.LayoutParams(0, 1, 1));
        Button editions = dropdown("번역본 선택", () -> chooseComparisonEditions(baseEdition));
        editions.setTextSize(13);
        row.addView(editions, new LinearLayout.LayoutParams(-2, -2));
        return row;
    }

    private List<Bible.Edition> comparisonOptions(int baseEdition) {
        List<Bible.Edition> options = readingOptions();
        options.removeIf(option -> option.id == baseEdition);
        return options;
    }

    private List<Bible.Edition> selectedComparisons(int baseEdition) {
        List<Bible.Edition> options = comparisonOptions(baseEdition);
        List<Bible.Edition> selected = new ArrayList<>();
        for (Bible.Edition option : options) {
            if (comparisonEditions.contains(option.id)) selected.add(option);
        }
        if (selected.isEmpty() && !options.isEmpty()) selected.add(options.get(0));
        return selected;
    }

    private void chooseComparisonEditions(int baseEdition) {
        hideKeyboard();
        Sheet picker = new Sheet("비교할 번역본");
        picker.content.addView(paper.text("현재 본문 · " + editionLabel(bible.edition(baseEdition)), 14, paper.sub, false));
        paper.gap(picker.content, 10);
        TreeSet<Integer> choices = new TreeSet<>();
        for (Bible.Edition option : selectedComparisons(baseEdition)) choices.add(option.id);
        Button apply = paper.button("적용", null, true, () -> {
            if (choices.isEmpty()) return;
            comparisonEditions.clear();
            comparisonEditions.add(baseEdition);
            comparisonEditions.addAll(choices);
            picker.dismissForNext();
            refreshComparisonRows();
        });
        LinearLayout choicesPanel = paper.column();
        List<Bible.Edition> options = comparisonOptions(baseEdition);
        for (Bible.Edition option : options) {
            CheckBox check = paper.checkChoice(editionLabel(option), choices.contains(option.id));
            check.setOnCheckedChangeListener((button, checked) -> {
                if (checked) choices.add(option.id);
                else choices.remove(option.id);
                apply.setEnabled(!choices.isEmpty());
                apply.setAlpha(choices.isEmpty() ? 0.45f : 1f);
            });
            if (choicesPanel.getChildCount() > 0) paper.gap(choicesPanel, 5);
            choicesPanel.addView(check, new LinearLayout.LayoutParams(-1, -2));
        }
        if (options.size() > 4) {
            picker.content.addView(scroll(choicesPanel), new LinearLayout.LayoutParams(-1, picker.listHeight(280)));
        } else {
            picker.content.addView(choicesPanel);
        }
        paper.gap(picker.content, 12);
        picker.content.addView(apply, new LinearLayout.LayoutParams(-1, -2));
        Button online = paper.button("개역개정 · 새번역 온라인 대조", Paper.Icon.BOOK, false, () -> {
            picker.dismissForNext();
            startActivity(OfficialReaderActivity.open(this, "개역개정 · 새번역", OfficialBible.parallelUrl(book, chapter)));
        });
        picker.content.addView(online, new LinearLayout.LayoutParams(-1, -2));
        picker.show();
    }

    private void refreshComparisonRows() {
        if (verses == null || !(verses.getAdapter() instanceof VerseRows)) return;
        int first = verses.getFirstVisiblePosition();
        View firstRow = verses.getChildAt(0);
        int offset = firstRow == null ? 0 : firstRow.getTop() - verses.getPaddingTop();
        VerseRows rows = (VerseRows) verses.getAdapter();
        rows.updateComparisons();
        rows.notifyDataSetChanged();
        if (first != ListView.INVALID_POSITION) {
            verses.setSelectionFromTop(first, Math.max(-paper.dp(24), Math.min(0, offset)));
        }
    }

    private Button editionChoice(Bible.Edition option, boolean selected, Runnable action) {
        String title = option.id == KRV_ID ? "성경전서 개역한글판" : option.name;
        String subtitle;
        if (option.id == Bible.WEBP) subtitle = "영어 성경 · 66권";
        else if (option.id == KRV_ID) subtitle = "대한성서공회 · 1961년판 · 인쇄본 발행";
        else subtitle = "김무송 번역 · CC BY 4.0";
        android.text.SpannableString label = new android.text.SpannableString(title + "\n" + subtitle);
        label.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0,
                title.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new android.text.style.RelativeSizeSpan(0.85f), title.length() + 1,
                label.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new android.text.style.ForegroundColorSpan(paper.muted), title.length() + 1,
                label.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return optionButton(label, selected, action);
    }

    private Button optionButton(CharSequence label, boolean selected, Runnable action) {
        Button choice = paper.button("", null, false, action);
        choice.setText(label);
        choice.setTypeface(paper.regular);
        choice.setTextSize(16);
        choice.setTextColor(paper.ink);
        choice.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        choice.setPadding(paper.dp(12), paper.dp(11), paper.dp(12), paper.dp(11));
        choice.setBackground(paper.actionSurface(selected ? paper.selectionFill : paper.rail, 12, 0, paper.primary));
        if (selected) {
            choice.setSelected(true);
            choice.setCompoundDrawablesRelative(null, null, paper.icon(Paper.Icon.CHECK, paper.primary, 18), null);
            choice.setCompoundDrawablePadding(paper.dp(7));
            if (Build.VERSION.SDK_INT >= 30) choice.setStateDescription("사용 중");
        }
        return choice;
    }

    private void changeEdition(int id) {
        if (edition == id) return;
        edition = id;
        io.execute(() -> diary.setEdition(id));
        render();
        if (verses != null) {
            animatedPane = verses;
            UiMotion.enter(verses, 0, paper.dp(3), 0.83f, 150);
        }
    }

    private void startDraft(Diary.Sermon sermon) {
        origin = screen;
        draft = new Draft();
        draft.edition = edition;
        if (sermon != null) {
            draft.id = sermon.id;
            draft.date = sermon.date;
            draft.edition = sermon.edition;
            draft.title = sermon.title;
            draft.refs.addAll(sermon.refs);
            if (!sermon.refs.isEmpty()) {
                book = Bible.bookOf(sermon.refs.get(0));
                chapter = Bible.chapterOf(sermon.refs.get(0));
            }
        } else if (origin != Screen.BIBLE) {
            book = 1;
            chapter = 1;
        }
        compactDetail = false;
        noticeText = "";
        screen = Screen.EDIT;
        versePosition = 0;
        verseOffset = 0;
        render(Transition.OPEN);
    }

    private View editor() {
        LinearLayout page = paddedPage();
        page.setFocusableInTouchMode(true);
        page.setDefaultFocusHighlightEnabled(false);
        LinearLayout heading = backHeading(draft.id == 0 ? "설교 기록" : "설교 편집", this::goBack);
        saveButton = paper.button(saving ? "저장 중" : "설교 저장", null, true, this::saveDraft);
        saveButton.setTag("saveSermon");
        saveButton.setEnabled(!saving);
        heading.addView(saveButton);
        page.addView(heading);
        paper.gap(page, 12);
        LinearLayout form = paper.column();
        panel(form);
        form.setPadding(paper.dp(14), paper.dp(13), paper.dp(14), paper.dp(12));
        editorDate = paper.text("", 13, paper.sub, true);
        form.addView(editorDate);
        paper.gap(form, 8);
        TextView label = paper.heading("설교 제목", 14);
        form.addView(label);
        paper.gap(form, 6);
        titleInput = paper.field("제목을 입력하세요", draft.title, 120, false);
        titleInput.setId(View.generateViewId());
        label.setLabelFor(titleInput.getId());
        titleInput.addTextChangedListener(watch(value -> draft.title = value));
        titleInput.setOnEditorActionListener((view, action, event) -> {
            hideKeyboard();
            return true;
        });
        form.addView(titleInput);
        paper.gap(form, 10);
        selectionLabel = paper.text("", 14, paper.ink, true);
        selectionLabel.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        selectionLabel.setMaxLines(wide ? 6 : 2);
        selectionLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        form.addView(selectionLabel);
        if (wide) {
            paper.gap(form, 9);
            form.addView(paper.text("구절을 차례로 눌러 여러 절을 고를 수 있습니다.", 14, paper.muted, false));
        }
        errorLabel = paper.text("", 13, paper.error, true);
        errorLabel.setVisibility(View.GONE);
        errorLabel.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        form.addView(errorLabel);
        updateSelection();

        if (wide) {
            page.addView(split(scroll(form), readingPane(true, true)), new LinearLayout.LayoutParams(-1, 0, 1));
        } else {
            page.addView(form);
            paper.gap(page, 8);
            page.addView(readingPane(true, true), new LinearLayout.LayoutParams(-1, 0, 1));
        }
        if (root.isInTouchMode()) page.requestFocus();
        return page;
    }

    private LinearLayout backHeading(String title, Runnable back) {
        LinearLayout heading = paper.row();
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(paper.iconButton(Paper.Icon.BACK, "뒤로", back));
        TextView text = paper.folioTitle(title, wide ? 28 : 22, paper.ink);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMarginStart(paper.dp(4));
        params.setMarginEnd(paper.dp(8));
        heading.addView(text, params);
        return heading;
    }

    private void updateSelection() {
        LocalDate recorded = draft.date == null ? LocalDate.now() : draft.date;
        editorDate.setText(recorded.format(FULL_DATE) + " · " + editionLabel(bible.edition(draft.edition)));
        selectionLabel.setText(draft.refs.isEmpty() ? "저장할 구절을 선택하세요"
                : draft.refs.size() + "개 선택 · " + shortRefs(new ArrayList<>(draft.refs)));
        if (errorLabel.getVisibility() == View.VISIBLE && !draft.refs.isEmpty()
                && !draft.title.trim().isEmpty()) errorLabel.setVisibility(View.GONE);
    }

    private void saveDraft() {
        if (saving || draft == null) return;
        if (draft.title.trim().isEmpty() || draft.refs.isEmpty()) {
            errorLabel.setText(draft.title.trim().isEmpty() ? "설교 제목을 입력해 주세요." : "구절을 한 개 이상 선택해 주세요.");
            errorLabel.setVisibility(View.VISIBLE);
            return;
        }
        Draft snapshot = draft;
        String title = snapshot.title;
        List<Integer> refs = new ArrayList<>(snapshot.refs);
        saving = true;
        hideKeyboard();
        saveButton.setEnabled(false);
        titleInput.setEnabled(false);
        if (verses != null) verses.setEnabled(false);
        saveButton.setText("저장 중");
        io.execute(() -> {
            try {
                long id = diary.save(snapshot.id, snapshot.date, title, snapshot.edition, refs, snapshot.token);
                List<Diary.Sermon> latest = diary.sermons();
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    saving = false;
                    sermons = latest;
                    draft = null;
                    selectedId = id;
                    screen = snapshot.date.equals(LocalDate.now()) ? Screen.TODAY : Screen.ARCHIVE;
                    compactDetail = true;
                    noticeText = "설교를 저장했습니다";
                    render(Transition.CLOSE);
                });
                ChannelScanJob.schedule(this, diary);
            } catch (RuntimeException exception) {
                android.util.Log.e("BibleToday", "Could not write the sermon", exception);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    saving = false;
                    render();
                    errorLabel.setText("저장하지 못했습니다. 다시 시도해 주세요.");
                    errorLabel.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    private void leaveEditor() {
        hideKeyboard();
        draft = null;
        screen = origin;
        compactDetail = false;
        render(Transition.CLOSE);
    }

    private View settings() {
        LinearLayout page = paddedPage();
        pageTitle(page, "설정");
        page.addView(appearanceSetting());
        paper.gap(page, 12);
        LinearLayout reading = paper.column();
        panel(reading);
        reading.setPadding(paper.dp(15), paper.dp(14), paper.dp(15), paper.dp(11));
        reading.addView(paper.folioTitle("읽기 번역본", 20, paper.ink));
        paper.gap(reading, 7);
        reading.addView(paper.text("새 설교 기록에도 이 번역본을 사용합니다.", 14, paper.muted, false));
        paper.gap(reading, 12);
        for (Bible.Edition option : readingOptions()) {
            reading.addView(editionChoice(option, option.id == edition, () -> changeEdition(option.id)));
            paper.gap(reading, 6);
        }
        addAction(reading, paper.button("출처와 이용 조건", Paper.Icon.NEXT, false, this::sourceNotes));
        paper.gap(reading, 7);
        reading.addView(paper.line());
        paper.gap(reading, 12);
        reading.addView(paper.text("Bible Today " + getString(R.string.app_version_name) + " · 개발 SMSM",
                13, paper.muted, false));

        LinearLayout youtube = paper.column();
        panel(youtube);
        youtube.setPadding(paper.dp(17), paper.dp(15), paper.dp(17), paper.dp(15));
        youtube.addView(paper.folioTitle("YouTube 채널", 20, paper.ink));
        paper.gap(youtube, 7);
        youtube.addView(paper.text("설교 다음 날부터 6일 동안 저녁 8시 이후에 하루 한 번 확인합니다. 기기 상태에 따라 늦어질 수 있습니다.",
                14, paper.muted, false));
        paper.gap(youtube, 12);
        String current = diary.channel();
        TextView channelLabel = paper.text("채널 공유 링크 또는 @핸들", 14, paper.ink, true);
        youtube.addView(channelLabel);
        paper.gap(youtube, 6);
        EditText channel = paper.field("https://youtube.com/@채널명", channelDraft == null ? current : channelDraft,
                300, true);
        channel.setId(View.generateViewId());
        channel.setEnabled(!connectingChannel);
        channelLabel.setLabelFor(channel.getId());
        youtube.addView(channel);
        paper.gap(youtube, 8);
        TextView channelError = paper.text(channelErrorText, 13, paper.error, true);
        channelError.setVisibility(channelErrorText.isEmpty() ? View.GONE : View.VISIBLE);
        channelError.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        youtube.addView(channelError);
        channel.addTextChangedListener(watch(value -> {
            channelDraft = value.equals(current) ? null : value;
            channelErrorText = "";
            channelError.setVisibility(View.GONE);
        }));
        Button save = paper.button(connectingChannel ? "채널 확인 중…" : "채널 저장", Paper.Icon.LINK, true,
                () -> connectChannel(channel.getText().toString()));
        save.setEnabled(!connectingChannel);
        save.setAlpha(connectingChannel ? 0.55f : 1f);
        addAction(youtube, save);
        paper.gap(youtube, 9);
        if (current.isEmpty()) youtube.addView(paper.text("등록한 채널이 없습니다.", 13, paper.muted, false));
        else {
            Diary.Attempt attempt = diary.latestAttempt(current);
            String recent = attempt == null ? "채널 등록됨 · 확인 대기"
                    : attempt.date.format(DATE) + " · " + attemptState(attempt.state);
            youtube.addView(paper.text(recent, 13, paper.sub, true));
            paper.gap(youtube, 9);
            Button disconnect = paper.button("채널 연결 해제", null, false, () -> {
                Sheet choice = new Sheet("채널 연결을 해제할까요?");
                choice.content.addView(paper.text("새 영상 자동 확인을 멈춥니다.", 15, paper.muted, false));
                choice.action("연결 해제", () -> applyChannel(""));
                choice.show();
            });
            disconnect.setEnabled(!connectingChannel);
            disconnect.setAlpha(connectingChannel ? 0.55f : 1f);
            addAction(youtube, disconnect);
        }
        if (!noticeText.isEmpty()) {
            paper.gap(youtube, 10);
            TextView notice = paper.text(noticeText, 13, paper.sub, true);
            notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            youtube.addView(notice);
        }
        if (wide) {
            page.addView(split(scroll(reading), scroll(youtube)), new LinearLayout.LayoutParams(-1, 0, 1));
            return page;
        }
        page.addView(youtube);
        paper.gap(page, 14);
        page.addView(reading);
        return scroll(page);
    }

    private View appearanceSetting() {
        LinearLayout row = paper.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(paper.dp(52));
        row.setPadding(paper.dp(15), paper.dp(9), paper.dp(13), paper.dp(9));
        row.setBackground(paper.actionSurface(paper.surface, 17, paper.divider, paper.primary));
        row.setDefaultFocusHighlightEnabled(false);
        row.setFocusable(true);
        row.setTag("appearanceSetting");
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View view,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(view, info);
                info.setClassName(Button.class.getName());
            }
        });
        TextView title = paper.text("화면 모드", 16, paper.ink, true);
        title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView value = paper.text("", 14, paper.sub, false);
        value.setGravity(Gravity.END);
        value.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(value, new LinearLayout.LayoutParams(-2, -2));
        ImageView next = new ImageView(this);
        next.setImageDrawable(paper.icon(Paper.Icon.NEXT, paper.muted, 17));
        next.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams indicator = new LinearLayout.LayoutParams(paper.dp(17), paper.dp(17));
        indicator.setMarginStart(paper.dp(8));
        row.addView(next, indicator);
        Consumer<Appearance> display = mode -> {
            value.setText(mode.label);
            row.setContentDescription("화면 모드, " + mode.label);
        };
        display.accept(appearance);
        row.setOnClickListener(view -> chooseAppearance(display));
        return row;
    }

    private void chooseAppearance(Consumer<Appearance> display) {
        Sheet sheet = new Sheet("화면 모드");
        for (Appearance option : Appearance.values()) {
            if (sheet.content.getChildCount() > 0) paper.gap(sheet.content, 5);
            sheet.content.addView(optionButton(option.label, option == appearance, () -> {
                if (option == appearance) {
                    sheet.dialog.dismiss();
                    return;
                }
                sheet.dismissForNext();
                appearance = option;
                display.accept(option);
                option.select(this);
            }));
        }
        sheet.show();
    }

    private String attemptState(String state) {
        if ("checked".equals(state)) return "확인 완료";
        if ("checking".equals(state)) return "확인 시작";
        return "채널에 연결할 수 없음";
    }

    private void connectChannel(String input) {
        if (connectingChannel) return;
        YouTube.ChannelAddress address = YouTube.channelAddress(input);
        if (address == null) {
            showChannelError("YouTube 채널 링크나 @핸들을 입력해 주세요.");
            return;
        }
        if (address.id != null) {
            applyChannel(address.id);
            return;
        }
        beginChannelChange();
        io.execute(() -> {
            try {
                String id = YouTube.resolveChannel(address);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    if (id == null) showChannelError("이 주소에서 YouTube 채널을 확인하지 못했습니다.");
                    else writeChannel(id);
                });
            } catch (java.io.IOException failure) {
                runOnUiThread(() -> showChannelError("YouTube에 연결하지 못했습니다. 다시 시도해 주세요."));
            }
        });
    }

    private void beginChannelChange() {
        hideKeyboard();
        connectingChannel = true;
        channelErrorText = "";
        noticeText = "";
        if (screen == Screen.SETTINGS) render();
    }

    private void applyChannel(String id) {
        if (connectingChannel) return;
        beginChannelChange();
        writeChannel(id);
    }

    private void writeChannel(String id) {
        io.execute(() -> {
            try {
                diary.setChannel(id);
            } catch (RuntimeException failure) {
                android.util.Log.e("BibleToday", "Could not save the channel", failure);
                runOnUiThread(() -> showChannelError("채널을 저장하지 못했습니다. 다시 시도해 주세요."));
                return;
            }
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                connectingChannel = false;
                channelDraft = null;
                if (screen == Screen.SETTINGS) {
                    noticeText = id.isEmpty() ? "채널 연결을 해제했습니다" : "채널을 저장했습니다";
                    render();
                }
            });
            ChannelScanJob.schedule(this, diary);
        });
    }

    private void showChannelError(String message) {
        if (isDestroyed()) return;
        connectingChannel = false;
        channelErrorText = message;
        if (screen == Screen.SETTINGS) render();
    }

    private void sourceNotes() {
        Sheet sheet = new Sheet("성경 본문 출처");
        LinearLayout notes = paper.column();
        for (Bible.Edition item : readingOptions()) {
            notes.addView(paper.heading(item.name, 17));
            paper.gap(notes, 6);
            notes.addView(paper.text(item.attribution, 14, paper.muted, false));
            paper.gap(notes, 6);
            String detail;
            if (item.id == KRV_ID) detail = "디지털 수록본 · 66권";
            else if (item.id == Bible.WEBP) detail = "영어 · 66권 · 오프라인";
            else detail = "2026.11.16 공개 데이터 · 66권";
            notes.addView(paper.text(detail, 13, paper.muted, false));
            if (item.id == KRV_ID) {
                addAction(notes, paper.button("대한성서공회 인쇄본 정보", Paper.Icon.NEXT, false, () -> openUrl(KRV_PRINT)));
            }
            addAction(notes, paper.button("데이터 출처 열기", Paper.Icon.LINK, false, () -> openUrl(item.sourceUrl)));
            addAction(notes, paper.button("이용 조건 열기", Paper.Icon.LINK, false, () -> openUrl(item.rightsUrl)));
            paper.gap(notes, 14);
            notes.addView(paper.line());
            paper.gap(notes, 12);
        }
        notes.addView(paper.text("Wanted Sans · Noto Serif KR · SIL Open Font License 1.1", 13, paper.muted, false));
        sheet.content.addView(scroll(notes), new LinearLayout.LayoutParams(-1, sheet.listHeight(390)));
        sheet.show();
    }

    private void showCandidates(Diary.Sermon sermon, List<YouTube.Video> candidates) {
        Sheet sheet = new Sheet("설교 영상 후보");
        LinearLayout entries = paper.column();
        for (YouTube.Video video : candidates) {
            Button option = paper.button(video.title + "\n" + video.date.format(DATE), Paper.Icon.PLAY, false, () -> {
                sheet.dismissForNext();
                Sheet confirm = new Sheet("이 영상을 연결할까요?");
                confirm.content.addView(paper.text(video.title, 15, paper.ink, false));
                paper.gap(confirm.content, 9);
                addAction(confirm.content, paper.button("영상 열기", Paper.Icon.LINK, false,
                        () -> openUrl(YouTube.watchUrl(video.id))));
                confirm.action("연결", () -> saveLink(sermon.id, video.id));
                confirm.show();
            });
            entries.addView(option);
            entries.addView(paper.line());
        }
        sheet.content.addView(scroll(entries), new LinearLayout.LayoutParams(
                -1, sheet.listHeight(Math.min(300, 80 * candidates.size()))));
        sheet.show();
    }

    private void editLink(Diary.Sermon sermon) {
        Sheet sheet = new Sheet("설교 영상 링크");
        EditText input = paper.field("YouTube 영상 주소", sermon.videoId == null
                ? "" : YouTube.watchUrl(sermon.videoId), 450, true);
        sheet.content.addView(input);
        TextView error = paper.text("", 13, paper.error, true);
        error.setVisibility(View.GONE);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        sheet.content.addView(error);
        paper.gap(sheet.content, 9);
        if (sermon.videoId != null) {
            addAction(sheet.content, paper.button("연결 해제", null, false, () -> {
                sheet.dialog.dismiss();
                saveLink(sermon.id, null);
            }));
        }
        addAction(sheet.content, paper.button("저장", Paper.Icon.CHECK, true, () -> {
            String id = YouTube.videoId(input.getText().toString());
            if (id == null) {
                error.setText("유효한 YouTube 영상 주소를 입력해 주세요.");
                error.setVisibility(View.VISIBLE);
                return;
            }
            sheet.dialog.dismiss();
            saveLink(sermon.id, id);
        }));
        sheet.show();
    }

    private void saveLink(long recordId, String id) {
        io.execute(() -> {
            diary.link(recordId, id);
            List<Diary.Sermon> latest = diary.sermons();
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                sermons = latest;
                selectedId = recordId;
                noticeText = id == null ? "영상 연결을 해제했습니다" : "영상 링크를 저장했습니다";
                render();
            });
            ChannelScanJob.schedule(this, diary);
        });
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException failure) {
            Sheet message = new Sheet("주소를 열 수 없습니다");
            message.content.addView(paper.text(url, 14, paper.muted, false));
            message.show();
        }
    }

    private final class Sheet {
        final Dialog dialog = new Dialog(MainActivity.this);
        final LinearLayout panel, content;

        Sheet(String title) {
            panel = paper.column();
            content = paper.column();
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            dialog.setTitle(title);
            dialog.setCanceledOnTouchOutside(true);
            panel.setBackground(paper.shape(paper.surface, 23, paper.divider, 1));
            panel.setPadding(paper.dp(16), paper.dp(10), paper.dp(16), paper.dp(16));
            panel.setFocusableInTouchMode(true);
            panel.setDefaultFocusHighlightEnabled(false);

            LinearLayout heading = paper.row();
            heading.setGravity(Gravity.CENTER_VERTICAL);
            heading.addView(paper.folioTitle(title, 22, paper.ink),
                    new LinearLayout.LayoutParams(0, -2, 1));
            Button close = paper.iconButton(Paper.Icon.CLOSE, "닫기", dialog::dismiss);
            close.setBackground(paper.actionSurface(paper.rail, 22, 0, paper.primary));
            heading.addView(close);
            panel.addView(heading);
            paper.gap(panel, 7);
            panel.addView(paper.line());
            paper.gap(panel, 11);
            panel.addView(content);
            dialog.setContentView(panel);
        }

        int listHeight(int maxDp) {
            int visible = root.getHeight() - root.getPaddingTop() - root.getPaddingBottom();
            return Math.max(paper.dp(48), Math.min(paper.dp(maxDp), visible / 2));
        }

        int width() {
            int available = root.getWidth() - root.getPaddingLeft() - root.getPaddingRight();
            return Math.max(paper.dp(180), Math.min(paper.dp(480), available - paper.dp(wide ? 24 : 16)));
        }

        void dismissForNext() {
            Window window = dialog.getWindow();
            if (window != null) window.setWindowAnimations(0);
            dialog.dismiss();
        }

        void action(String label, Runnable callback) {
            paper.gap(content, 12);
            addAction(content, paper.button(label, null, true, () -> {
                dialog.dismiss();
                callback.run();
            }));
        }

        void show() {
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                window.setDimAmount(0.29f);
                window.setWindowAnimations(UiMotion.enabled(root)
                        ? (wide ? R.style.BibleTodayCenterSheetMotion : R.style.BibleTodayBottomSheetMotion) : 0);
                window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                        | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            dialog.show();
            if (window != null) {
                window.setLayout(width(), -2);
                window.setGravity(wide ? Gravity.CENTER : Gravity.BOTTOM);
                if (!wide) {
                    android.view.WindowManager.LayoutParams params = window.getAttributes();
                    params.y = paper.dp(6);
                    window.setAttributes(params);
                }
            }
            panel.requestFocus();
        }
    }

    private void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus instanceof EditText) {
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(focus.getWindowToken(), 0);
            focus.clearFocus();
        }
    }

    private ListView listView() {
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setCacheColorHint(0);
        list.setSelector(paper.actionSurface(android.graphics.Color.TRANSPARENT, 8, 0, paper.primary));
        list.setVerticalScrollBarEnabled(true);
        return list;
    }

    private static TextWatcher watch(Consumer<String> onChange) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                onChange.accept(s.toString());
            }
            @Override public void afterTextChanged(Editable text) {}
        };
    }

    private final class VerseRows extends BaseAdapter {
        final List<Bible.Verse> items;
        final boolean selectable, grouped;
        final int baseEdition;
        final SparseArray<SparseArray<String>> comparisonChapters = new SparseArray<>();
        List<Bible.Edition> displayedComparisons;

        VerseRows(List<Bible.Verse> items, int baseEdition, boolean selectable, boolean grouped) {
            this.items = items;
            this.baseEdition = baseEdition;
            this.selectable = selectable;
            this.grouped = grouped;
            updateComparisons();
        }

        void updateComparisons() {
            displayedComparisons = !grouped && comparisonEnabled
                    ? selectedComparisons(baseEdition) : Collections.emptyList();
        }

        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int i) { return items.get(i); }
        @Override public long getItemId(int i) { return items.get(i).ref; }
        @Override public boolean hasStableIds() { return true; }
        @Override public boolean isEnabled(int index) { return areAllItemsEnabled(); }
        @Override public boolean areAllItemsEnabled() { return !grouped; }

        private void toggleSelection(VerseCell cell) {
            if (saving) return;
            int ref = cell.verse.ref;
            if (!draft.refs.add(ref)) draft.refs.remove(ref);
            if (draft.date == null) draft.date = LocalDate.now();
            updateSelection();
            bindSelection(cell, true);
        }

        @Override public View getView(int index, View row, ViewGroup parent) {
            VerseCell cell = row == null ? new VerseCell() : (VerseCell) row.getTag();
            Bible.Verse verse = items.get(index);
            cell.verse = verse;
            boolean groupStart = grouped && (index == 0 || items.get(index - 1).ref / 1000 != verse.ref / 1000);
            cell.group.setVisibility(groupStart ? View.VISIBLE : View.GONE);
            if (groupStart) cell.group.setText(bible.book(Bible.bookOf(verse.ref)).name + " "
                    + Bible.chapterOf(verse.ref) + "장");
            cell.number.setText(String.valueOf(Bible.verseOf(verse.ref)));
            bindSelection(cell, false);
            if (!grouped) bindComparisons(cell);
            cell.rule.setVisibility(index < items.size() - 1 ? View.VISIBLE : View.GONE);
            if (grouped) {
                int radius = paper.dp(16);
                float first = index == 0 ? radius : 0;
                float last = index == items.size() - 1 ? radius : 0;
                android.graphics.drawable.GradientDrawable page = new android.graphics.drawable.GradientDrawable();
                page.setColor(paper.verse.background);
                page.setCornerRadii(new float[] {first, first, first, first, last, last, last, last});
                cell.root.setBackground(page);
            }
            return cell.root;
        }

        private void bindSelection(VerseCell cell, boolean animate) {
            Bible.Verse verse = cell.verse;
            boolean checked = selectable && draft.refs.contains(verse.ref);
            cell.body.setText(checked ? paper.markVerse(verse.text) : verse.text);
            if (grouped) return;
            String state = checked ? "선택됨" : "선택 안 됨";
            String prefix = Bible.verseOf(verse.ref) + "절, ";
            String suffix = selectable && Build.VERSION.SDK_INT < 30 ? ", " + state : "";
            CharSequence description = prefix + verse.text + suffix;
            if (baseEdition == Bible.WEBP) {
                android.text.SpannableString english = new android.text.SpannableString(description);
                english.setSpan(new android.text.style.LocaleSpan(Locale.ENGLISH), prefix.length(),
                        prefix.length() + verse.text.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                description = english;
            }
            cell.content.setContentDescription(description);
            if (selectable) {
                if (Build.VERSION.SDK_INT >= 30) cell.content.setStateDescription(state);
                cell.content.setSelected(checked);
                cell.indicator.setVisibility(checked ? View.INVISIBLE : View.VISIBLE);
                if (animate) UiMotion.check(cell.check, checked);
                else {
                    cell.check.animate().cancel();
                    cell.check.setAlpha(checked ? 1f : 0f);
                    cell.check.setScaleX(checked ? 1f : 0.8f);
                    cell.check.setScaleY(checked ? 1f : 0.8f);
                }
            }
        }

        private void bindComparisons(VerseCell cell) {
            if (displayedComparisons.isEmpty()) {
                cell.parallel.setVisibility(View.GONE);
                return;
            }
            cell.parallel.setVisibility(View.VISIBLE);
            int count = displayedComparisons.size();
            // Reuse these cards when the ListView recycles a verse or the chosen editions change.
            for (int i = 0; i < count; i++) {
                if (i == cell.cards.size()) {
                    ComparisonCard card = new ComparisonCard();
                    cell.cards.add(card);
                    LinearLayout.LayoutParams spacing = new LinearLayout.LayoutParams(-1, -2);
                    if (i > 0) spacing.topMargin = paper.dp(6);
                    cell.parallel.addView(card.view, spacing);
                }
                ComparisonCard card = cell.cards.get(i);
                card.bind(displayedComparisons.get(i).id, cell.verse.ref);
                card.view.setVisibility(View.VISIBLE);
            }
            for (int i = count; i < cell.cards.size(); i++) {
                cell.cards.get(i).view.setVisibility(View.GONE);
            }
        }

        private SparseArray<String> comparisonChapter(int editionId, int ref) {
            int key = editionId * 100_000 + ref / 1000;
            SparseArray<String> translated = comparisonChapters.get(key);
            if (translated == null) {
                translated = new SparseArray<>();
                for (Bible.Verse verse : bible.chapter(editionId, Bible.bookOf(ref), Bible.chapterOf(ref))) {
                    translated.put(verse.ref, verse.text);
                }
                comparisonChapters.put(key, translated);
            }
            return translated;
        }

        private final class ComparisonCard {
            final LinearLayout view = paper.column();
            final TextView label = paper.text("", 12, paper.verse.ink, true);
            final TextView body = paper.scriptureText("", 16);
            ComparisonCard() {
                view.setPadding(paper.dp(12), paper.dp(9), paper.dp(12), paper.dp(10));
                view.setBackground(paper.shape(paper.verse.comparison, 12, paper.verse.divider, 1));
                view.addView(label);
                paper.gap(view, 4);
                view.addView(body);
            }

            void bind(int editionId, int sourceRef) {
                List<Integer> refs = new ArrayList<>();
                StringBuilder text = new StringBuilder();
                for (int ref : Bible.comparisonRefs(baseEdition, editionId, sourceRef)) {
                    String verse = comparisonChapter(editionId, ref).get(ref);
                    if (verse == null) continue;
                    if (!refs.isEmpty()) text.append('\n');
                    refs.add(ref);
                    text.append(verse);
                }
                label.setText(editionLabel(bible.edition(editionId))
                        + (refs.isEmpty() ? "" : " · " + bible.reference(refs)));
                body.setTextLocale(editionId == Bible.WEBP && !refs.isEmpty() ? Locale.ENGLISH : Locale.KOREAN);
                body.setText(refs.isEmpty() ? "이 번역본에서 해당 구절을 찾을 수 없습니다." : text.toString());
            }
        }

        private final class VerseCell {
            final LinearLayout root = paper.column();
            final LinearLayout content = paper.row();
            final TextView group = paper.scriptureHeading("");
            final TextView number = paper.text("", 13, paper.verse.number, true);
            final TextView body = paper.scriptureText("", 18);
            final ImageView indicator = new ImageView(MainActivity.this);
            final ImageView check = new ImageView(MainActivity.this);
            final LinearLayout parallel = paper.column();
            final List<ComparisonCard> cards = new ArrayList<>();
            final View rule = paper.line(paper.verse.divider);
            Bible.Verse verse;

            VerseCell() {
                root.setTag(this);
                if (baseEdition == Bible.WEBP) body.setTextLocale(Locale.ENGLISH);
                if (grouped) root.setPadding(paper.dp(14), 0, paper.dp(14), 0);
                group.setPadding(0, paper.dp(13), 0, paper.dp(4));
                root.addView(group);
                content.setBaselineAligned(false);
                content.setMinimumHeight(paper.dp(52));
                content.setPadding(paper.dp(2), paper.dp(13), paper.dp(2), paper.dp(13));
                number.setPadding(0, paper.dp(3), 0, 0);
                if (selectable) {
                    LinearLayout gutter = paper.column();
                    gutter.addView(number);
                    FrameLayout marker = new FrameLayout(MainActivity.this);
                    marker.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                    indicator.setImageDrawable(paper.icon(Paper.Icon.CIRCLE, paper.verse.control, 15));
                    marker.addView(indicator, new FrameLayout.LayoutParams(-1, -1));
                    check.setImageDrawable(paper.icon(Paper.Icon.CHECK, paper.verse.ink, 15));
                    marker.addView(check, new FrameLayout.LayoutParams(-1, -1));
                    LinearLayout.LayoutParams markSize = new LinearLayout.LayoutParams(paper.dp(15), paper.dp(15));
                    markSize.topMargin = paper.dp(3);
                    gutter.addView(marker, markSize);
                    content.addView(gutter, new LinearLayout.LayoutParams(paper.dp(30), -2));
                    content.setBackground(paper.actionSurface(Color.TRANSPARENT, 8, 0, paper.verse.control));
                    content.setDefaultFocusHighlightEnabled(false);
                    content.setOnClickListener(view -> toggleSelection(this));
                    content.setFocusable(true);
                } else {
                    content.addView(number, new LinearLayout.LayoutParams(paper.dp(30), -2));
                }
                content.addView(body, new LinearLayout.LayoutParams(0, -2, 1));
                root.addView(content);
                if (!grouped) {
                    LinearLayout.LayoutParams inset = new LinearLayout.LayoutParams(-1, -2);
                    inset.setMarginStart(paper.dp(32));
                    inset.setMarginEnd(paper.dp(2));
                    inset.bottomMargin = paper.dp(12);
                    root.addView(parallel, inset);
                }
                root.addView(rule);
                if (!grouped) {
                    content.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                    number.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    body.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                }
            }
        }
    }
}
