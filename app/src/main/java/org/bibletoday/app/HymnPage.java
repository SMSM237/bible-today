package org.bibletoday.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/** A searchable song index with a separate detail pane when the window has room. */
final class HymnPage {
    static final class State {
        String query = "";
        int number = 1;
        boolean detail;
    }

    final LinearLayout view;
    private final Activity context;
    private final Paper paper;
    private final boolean wide;
    private final Hymnal hymnal;
    private final State state;
    private final Consumer<String> open;
    private final int violet;
    private final int violetSurface;
    private EditText search;
    private Button clear, back;
    private TextView count, empty;
    private ListView list;
    private FrameLayout details;
    private SongRows rows;
    private int displayedNumber;
    private List<Hymnal.Song> matches = Collections.emptyList();

    HymnPage(Activity context, Paper paper, boolean wide, Hymnal hymnal, State state,
             Consumer<String> open, Runnable retry) {
        this.context = context;
        this.paper = paper;
        this.wide = wide;
        this.hymnal = hymnal;
        this.state = state;
        this.open = open;
        violet = Color.parseColor(paper.night ? "#C8B9FF" : "#5A3CAD");
        violetSurface = Color.parseColor(paper.night ? "#322654" : "#EEE8FF");

        view = paper.column();
        view.setFocusableInTouchMode(true);
        view.setDefaultFocusHighlightEnabled(false);
        int edge = paper.dp(wide ? 34 : 20);
        view.setPadding(edge, paper.dp(wide ? 13 : 10), edge, paper.dp(wide ? 18 : 6));
        LinearLayout heading = paper.row();
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(paper.folioTitle("찬송가", wide ? 34 : 32, paper.ink), new LinearLayout.LayoutParams(0, -2, 1));
        back = paper.button("목록", Paper.Icon.BACK, false, this::showList);
        back.setVisibility(View.GONE);
        heading.addView(back);
        view.addView(heading);
        paper.gap(view, 12);

        if (hymnal == null) {
            view.addView(paper.text("찬송가 목록을 열 수 없습니다.", 15, paper.muted, false));
            Button tryAgain = paper.button("다시 열기", null, true, retry);
            LinearLayout.LayoutParams action = new LinearLayout.LayoutParams(-2, -2);
            action.topMargin = paper.dp(12);
            view.addView(tryAgain, action);
            return;
        }

        details = new FrameLayout(context);
        LinearLayout catalog = catalog();
        if (wide) {
            LinearLayout spread = paper.row();
            spread.setBaselineAligned(false);
            spread.addView(catalog, new LinearLayout.LayoutParams(0, -1, 0.45f));
            LinearLayout.LayoutParams detailFrame = new LinearLayout.LayoutParams(0, -1, 0.55f);
            detailFrame.setMarginStart(paper.dp(20));
            spread.addView(details, detailFrame);
            view.addView(spread, new LinearLayout.LayoutParams(-1, 0, 1));
        } else {
            view.addView(catalog, new LinearLayout.LayoutParams(-1, 0, 1));
        }
        updateResults(false);
    }

    private LinearLayout catalog() {
        LinearLayout column = paper.column();
        LinearLayout searchRow = paper.row();
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setBackground(paper.shape(paper.surface, 14, paper.divider, 1));
        search = paper.field("번호 또는 제목 검색", state.query, 64, false);
        search.setTag("hymnSearch");
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_FILTER);
        search.setTypeface(paper.regular);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setBackgroundColor(Color.TRANSPARENT);
        search.setOnFocusChangeListener((field, focused) -> searchRow.setBackground(
                paper.shape(paper.surface, 14, focused ? paper.primary : paper.divider, focused ? 2 : 1)));
        search.setPadding(paper.dp(13), paper.dp(8), paper.dp(9), paper.dp(8));
        search.setCompoundDrawablesRelative(paper.icon(Paper.Icon.SEARCH, paper.muted, 19), null, null, null);
        search.setCompoundDrawablePadding(paper.dp(9));
        search.setOnEditorActionListener((field, actionId, event) -> {
            boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_UP;
            if (actionId != EditorInfo.IME_ACTION_SEARCH && !enter) return false;
            closeKeyboard();
            return true;
        });
        searchRow.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
        clear = paper.iconButton(Paper.Icon.CLOSE, "검색어 지우기", () -> search.setText(""));
        searchRow.addView(clear, new LinearLayout.LayoutParams(paper.dp(48), -2));
        column.addView(searchRow);
        paper.gap(column, 5);

        LinearLayout toolbar = paper.row();
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        count = paper.text("", 13, paper.sub, true);
        count.setPadding(paper.dp(2), 0, 0, 0);
        toolbar.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        Button playlist = paper.button("연속 듣기", Paper.Icon.PLAY, false, () -> openLink(hymnal.playlistUrl));
        playlist.setTextSize(13);
        toolbar.addView(playlist);
        column.addView(toolbar);
        paper.gap(column, 5);

        FrameLayout body = new FrameLayout(context);
        rows = new SongRows();
        list = new ListView(context);
        list.setContentDescription("찬송가 목록");
        list.setBackground(paper.shape(paper.surface, 16, 0, 0));
        list.setClipToOutline(true);
        list.setDivider(new ColorDrawable(paper.divider));
        list.setDividerHeight(1);
        list.setSelector(paper.actionSurface(Color.TRANSPARENT, 10, 0, paper.primary));
        list.setAdapter(rows);
        list.setOnItemClickListener((parent, tap, position, id) -> {
            state.number = matches.get(position).number;
            state.detail = true;
            closeKeyboard();
            updateDetail(true);
        });
        body.addView(list, new FrameLayout.LayoutParams(-1, -2));
        empty = paper.text("검색 결과가 없습니다", 16, paper.muted, false);
        empty.setGravity(Gravity.CENTER_HORIZONTAL);
        empty.setPadding(paper.dp(15), paper.dp(28), paper.dp(15), paper.dp(20));
        body.addView(empty, new FrameLayout.LayoutParams(-1, -2));
        if (!wide) body.addView(details, new FrameLayout.LayoutParams(-1, -1));
        column.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                state.query = s.toString();
                updateResults(true);
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        return column;
    }

    private void updateResults(boolean fromSearch) {
        matches = hymnal.search(state.query);
        if (fromSearch) state.detail = matches.size() == 1;
        if (!matches.isEmpty() && matches.stream().noneMatch(song -> song.number == state.number)) {
            state.number = matches.get(0).number;
        }
        clear.setVisibility(state.query.isEmpty() ? View.GONE : View.VISIBLE);
        String number = matches.size() + "곡";
        String result = matches.isEmpty() ? "" : "검색 결과 " + number;
        count.setText(state.query.trim().isEmpty() ? Hymnal.TITLE + " · " + number : result);
        updateDetail(false);
        if (fromSearch && !matches.isEmpty()) list.setSelection(0);
    }

    boolean showList() {
        if (wide || !state.detail || hymnal == null) return false;
        state.detail = false;
        updateDetail(true);
        if (!view.isInTouchMode()) list.requestFocus();
        return true;
    }

    private void updateDetail(boolean animate) {
        boolean detail = !matches.isEmpty() && (wide || state.detail);
        rows.notifyDataSetChanged();
        empty.setVisibility(matches.isEmpty() ? View.VISIBLE : View.GONE);
        list.setVisibility(!matches.isEmpty() && (wide || !detail) ? View.VISIBLE : View.GONE);
        back.setVisibility(detail && !wide ? View.VISIBLE : View.GONE);
        details.setVisibility(detail ? View.VISIBLE : View.GONE);
        if (detail) {
            if (displayedNumber != state.number) {
                details.removeAllViews();
                details.addView(songDetail(hymnal.song(state.number)), new FrameLayout.LayoutParams(-1, -1));
                displayedNumber = state.number;
            }
            if (animate) UiMotion.enter(details, 0, paper.dp(5), 0.88f, 165);
        } else if (animate && !matches.isEmpty()) {
            UiMotion.enter(list, 0, paper.dp(4), 0.90f, 150);
        }
    }

    private View songDetail(Hymnal.Song song) {
        LinearLayout card = paper.column();
        int inset = paper.dp(wide ? 24 : 18);
        card.setPadding(inset, inset, inset, paper.dp(12));
        card.setBackground(paper.shape(paper.surface, 20, paper.divider, 1));

        LinearLayout identity = paper.row();
        identity.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout tile = new FrameLayout(context);
        tile.setBackground(paper.shape(violetSurface, 14, 0, 0));
        tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        ImageView music = new ImageView(context);
        music.setImageDrawable(paper.icon(Paper.Icon.MUSIC, violet, 25));
        tile.addView(music, new FrameLayout.LayoutParams(paper.dp(25), paper.dp(25), Gravity.CENTER));
        identity.addView(tile, new LinearLayout.LayoutParams(paper.dp(48), paper.dp(48)));
        TextView reference = paper.text(song.label, 16, violet, true);
        reference.setFontFeatureSettings("tnum");
        LinearLayout.LayoutParams label = new LinearLayout.LayoutParams(-2, -2);
        label.setMarginStart(paper.dp(12));
        identity.addView(reference, label);
        card.addView(identity);
        paper.gap(card, 14);
        card.addView(paper.folioTitle(song.title, wide ? 29 : 26, paper.ink));
        paper.gap(card, 18);
        Button watch = paper.button("YouTube에서 듣기", Paper.Icon.PLAY, true, () -> openLink(song.url));
        card.addView(watch, new LinearLayout.LayoutParams(-1, -2));
        paper.gap(card, 4);
        Button score = paper.button("가사·악보 (공회 앱)", Paper.Icon.LINK, false, () -> openLink(Hymnal.OFFICIAL_APP));
        card.addView(score, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(context);
        scroll.setClipToPadding(false);
        scroll.addView(card, new ScrollView.LayoutParams(-1, -2));
        return scroll;
    }

    private void closeKeyboard() {
        context.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(search.getWindowToken(), 0);
        view.requestFocus();
    }

    private void openLink(String url) {
        closeKeyboard();
        open.accept(url);
    }

    private final class SongRows extends BaseAdapter {
        @Override public int getCount() { return matches.size(); }
        @Override public Hymnal.Song getItem(int index) { return matches.get(index); }
        @Override public long getItemId(int index) { return getItem(index).number; }
        @Override public boolean hasStableIds() { return true; }

        @Override public View getView(int index, View row, ViewGroup parent) {
            SongRow cell = row == null ? new SongRow() : (SongRow) row.getTag();
            Hymnal.Song song = getItem(index);
            cell.number.setText(song.label);
            cell.title.setText(song.title);
            boolean selected = wide && song.number == state.number;
            cell.view.setSelected(selected);
            cell.view.setBackgroundColor(selected ? violetSurface : Color.TRANSPARENT);
            cell.accessory.setImageDrawable(paper.icon(selected ? Paper.Icon.CHECK : Paper.Icon.NEXT,
                    selected ? violet : paper.muted, 15));
            if (Build.VERSION.SDK_INT >= 30) cell.view.setStateDescription(selected ? "선택됨" : null);
            return cell.view;
        }
    }

    private final class SongRow {
        final LinearLayout view = paper.row();
        final TextView number = paper.text("", 13, violet, true);
        final TextView title = paper.text("", 16, paper.ink, true);
        final ImageView accessory = new ImageView(context);

        SongRow() {
            view.setTag(this);
            view.setGravity(Gravity.CENTER_VERTICAL);
            view.setMinimumHeight(paper.dp(55));
            view.setPadding(paper.dp(12), paper.dp(9), paper.dp(12), paper.dp(9));
            number.setFontFeatureSettings("tnum");
            int numberWidth = paper.dp(Math.max(53, 46 * context.getResources().getConfiguration().fontScale));
            view.addView(number, new LinearLayout.LayoutParams(numberWidth, -2));
            view.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            accessory.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(paper.dp(17), paper.dp(17));
            size.setMarginStart(paper.dp(7));
            view.addView(accessory, size);
        }
    }
}
