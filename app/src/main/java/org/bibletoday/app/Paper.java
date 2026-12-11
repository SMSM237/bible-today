package org.bibletoday.app;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.LineBackgroundSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** The palette, typography and controls used across the four destinations. */
final class Paper {
    final Context context;
    final boolean night;
    final int background, surface, ink, muted, divider, fieldLine, rail, primary, actionFill, onPrimary,
            selectionFill, sub, error;
    final VerseColors verse;
    final Typeface regular, bold, bookFace;

    Paper(Context context) {
        this.context = context;
        night = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        background = color("#F2F2F7", "#000000");
        surface = color("#FFFFFF", "#1C1C1E");
        ink = color("#1C1C1E", "#F5F5F7");
        muted = color("#626268", "#AEAEB2");
        divider = color("#D1D1D6", "#38383A");
        fieldLine = color("#7A7A84", "#777780");
        rail = color("#F2F2F7", "#2C2C2E");
        primary = color("#005FC7", "#5CB8FF");
        actionFill = color("#1E6EF4", "#0091FF");
        onPrimary = color("#FFFFFF", "#0D1014");
        selectionFill = color("#E5E5EA", "#38383A");
        sub = color("#48484A", "#C7C7CC");
        error = color("#B42336", "#FF6165");
        verse = new VerseColors();
        regular = Typeface.createFromAsset(context.getAssets(), "WantedSans-Regular.ttf");
        bold = Typeface.createFromAsset(context.getAssets(), "WantedSans-Bold.ttf");
        bookFace = Typeface.createFromAsset(context.getAssets(), "NotoSerifKR-Reading.ttf");
    }

    /** Only actual scripture text and verse selection use these colors. */
    final class VerseColors {
        final int background = color("#F4EDE0", "#1D2734");
        final int ink = color("#19364E", "#DFEAF5");
        final int number = color("#873D4D", "#EDADB6");
        final int divider = color("#D8CBB6", "#465260");
        final int marker = color("#F4DEA1", "#64532C");
        final int comparison = color("#FCF7EF", "#273544");
        final int control = color("#706759", "#A8BACB");
    }

    private int color(String day, String nightColor) {
        return Color.parseColor(night ? nightColor : day);
    }

    int dp(float dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    LinearLayout column() {
        LinearLayout result = new LinearLayout(context);
        result.setOrientation(LinearLayout.VERTICAL);
        return result;
    }

    LinearLayout row() {
        LinearLayout result = new LinearLayout(context);
        result.setOrientation(LinearLayout.HORIZONTAL);
        return result;
    }

    TextView text(CharSequence value, float size, int color, boolean heavy) {
        TextView text = new TextView(context);
        text.setText(value);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        text.setTextColor(color);
        text.setTypeface(heavy ? bold : regular);
        text.setIncludeFontPadding(false);
        text.setLineSpacing(dp(2), 1.06f);
        return text;
    }

    TextView heading(CharSequence value, float size) {
        TextView title = text(value, size, ink, true);
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        return title;
    }

    TextView folioTitle(CharSequence value, float size, int color) {
        TextView title = text(value, size, color, true);
        title.setLetterSpacing(-0.028f);
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        return title;
    }

    TextView scriptureHeading(CharSequence value) {
        TextView title = text(value, 14, verse.ink, false);
        title.setTypeface(bookFace);
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        return title;
    }

    TextView scriptureText(CharSequence value, float size) {
        TextView text = text(value, size, verse.ink, false);
        text.setTypeface(regular);
        text.setTextLocale(java.util.Locale.KOREAN);
        text.setLineSpacing(dp(5), 1.10f);
        text.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_HIGH_QUALITY);
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            text.setLineBreakWordStyle(android.graphics.text.LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE);
        }
        return text;
    }

    CharSequence markVerse(String value) {
        SpannableString marked = new SpannableString(value);
        Paint highlighter = new Paint(Paint.ANTI_ALIAS_FLAG);
        highlighter.setColor(verse.marker);
        LineBackgroundSpan swash = (canvas, paint, left, right, top, baseline, bottom, text, start, end, line) -> {
            while (end > start && Character.isWhitespace(text.charAt(end - 1))) end--;
            float measure = paint.measureText(text, start, end);
            float markTop = baseline - paint.getTextSize() * 0.58f;
            canvas.drawRoundRect(left, markTop, Math.min(right, left + measure + dp(2)),
                    baseline + paint.getTextSize() * 0.15f, dp(2), dp(2), highlighter);
        };
        marked.setSpan(swash, 0, marked.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return marked;
    }

    EditText field(String hint, String value, int max, boolean uri) {
        EditText text = new EditText(context);
        text.setSingleLine(true);
        text.setInputType(InputType.TYPE_CLASS_TEXT
                | (uri ? InputType.TYPE_TEXT_VARIATION_URI : InputType.TYPE_TEXT_FLAG_CAP_SENTENCES));
        text.setImeOptions(EditorInfo.IME_ACTION_DONE);
        text.setTypeface(regular);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        text.setTextColor(ink);
        text.setHintTextColor(muted);
        text.setHint(hint);
        text.setFilters(new InputFilter[] {new InputFilter.LengthFilter(max)});
        text.setMinHeight(dp(54));
        text.setPadding(dp(14), dp(9), dp(14), dp(9));
        StateListDrawable frames = new StateListDrawable();
        frames.addState(new int[] {android.R.attr.state_focused}, shape(surface, 12, primary, 2));
        frames.addState(new int[0], shape(surface, 12, fieldLine, 1));
        text.setBackground(frames);
        text.setText(value);
        return text;
    }

    Button button(String title, Icon icon, boolean filled, Runnable action) {
        return filled
                ? button(title, icon, actionFill, onPrimary, ink, 14, action)
                : button(title, icon, Color.TRANSPARENT, primary, primary, 14, action);
    }

    Button tintedButton(String title, Icon icon, Runnable action) {
        return button(title, icon, color("#E7F0FF", "#192F4A"), primary, primary, 26, action);
    }

    private Button button(String title, Icon icon, int fill, int foreground, int accent,
                          int radius, Runnable action) {
        Button button = fill == Color.TRANSPARENT ? new Button(context) : new UiMotion.PressButton(context);
        button.setAllCaps(false);
        button.setText(title);
        button.setTypeface(bold);
        button.setTextSize(14);
        button.setTextColor(foreground);
        button.setGravity(Gravity.CENTER);
        button.setLetterSpacing(0f);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinWidth(dp(48));
        button.setMinimumWidth(dp(48));
        button.setPadding(dp(13), dp(7), dp(13), dp(7));
        button.setStateListAnimator(null);
        button.setDefaultFocusHighlightEnabled(false);
        button.setBackground(actionSurface(fill, radius, 0, accent));
        if (icon != null) {
            button.setCompoundDrawablesRelative(icon(icon, foreground, 17),
                    null, null, null);
            button.setCompoundDrawablePadding(dp(9));
            button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        }
        button.setOnClickListener(view -> action.run());
        return button;
    }

    Button iconButton(Icon shape, String description, Runnable action) {
        Button button = button("", null, false, action);
        button.setContentDescription(description);
        button.setPadding(dp(14), dp(8), dp(14), dp(8));
        button.setCompoundDrawablesRelative(icon(shape, primary, 20), null, null, null);
        return button;
    }

    Switch toggle(String title, boolean checked) {
        Switch toggle = new Switch(context);
        toggle.setText(title);
        toggle.setTextSize(14);
        toggle.setTypeface(bold);
        toggle.setTextColor(ink);
        toggle.setMinHeight(dp(48));
        toggle.setPadding(dp(9), 0, dp(8), 0);
        toggle.setShowText(false);
        toggle.setSplitTrack(false);
        toggle.setSwitchMinWidth(dp(44));
        toggle.setSwitchPadding(dp(10));
        toggle.setThumbTintList(null);
        toggle.setTrackTintList(null);
        GradientDrawable thumb = shape(Color.WHITE, 11, divider, 1);
        thumb.setSize(dp(21), dp(21));
        toggle.setThumbDrawable(new InsetDrawable(thumb, dp(2)));
        GradientDrawable active = shape(actionFill, 14, 0, 0);
        GradientDrawable inactive = shape(selectionFill, 14, fieldLine, 1);
        active.setSize(dp(44), dp(26));
        inactive.setSize(dp(44), dp(26));
        StateListDrawable track = new StateListDrawable();
        track.addState(new int[] {android.R.attr.state_checked}, active);
        track.addState(new int[0], inactive);
        toggle.setTrackDrawable(track);
        toggle.setBackground(actionSurface(Color.TRANSPARENT, 12, 0, primary));
        toggle.setDefaultFocusHighlightEnabled(false);
        toggle.setChecked(checked);
        return toggle;
    }

    CheckBox checkChoice(String title, boolean checked) {
        CheckBox check = new CheckBox(context);
        check.setText(title);
        check.setTextSize(16);
        check.setTypeface(bold);
        check.setTextColor(ink);
        check.setMinHeight(dp(50));
        check.setPadding(dp(12), dp(7), dp(12), dp(7));
        check.setButtonDrawable((Drawable) null);
        StateListDrawable marker = new StateListDrawable();
        marker.addState(new int[] {android.R.attr.state_checked}, icon(Icon.CHECK, primary, 18));
        marker.addState(new int[0], icon(Icon.CIRCLE, muted, 18));
        marker.setBounds(0, 0, dp(18), dp(18));
        check.setCompoundDrawablesRelative(null, null, marker, null);
        check.setCompoundDrawablePadding(dp(8));
        check.setBackground(actionSurface(rail, 12, 0, primary));
        check.setDefaultFocusHighlightEnabled(false);
        check.setChecked(checked);
        return check;
    }

    Button nav(String title, Icon glyph, boolean selected, boolean stacked, Runnable action) {
        Button button = button(title, null, false, action);
        button.setTypeface(selected ? bold : regular);
        button.setTextSize(stacked ? 11 : 14);
        button.setTextColor(selected ? primary : muted);
        button.setPadding(dp(3), dp(stacked ? 7 : 4), dp(3), dp(stacked ? 6 : 4));
        button.setSelected(selected);
        if (selected && android.os.Build.VERSION.SDK_INT >= 30) button.setStateDescription("현재 탭");
        button.setBackground(actionSurface(Color.TRANSPARENT, stacked ? 21 : 17, 0, primary));
        if (stacked) {
            button.setCompoundDrawablesRelative(null, icon(glyph, selected ? primary : muted, 20), null, null);
            button.setCompoundDrawablePadding(dp(3));
        }
        return button;
    }

    GradientDrawable shape(int fill, int radius, int stroke, int thickness) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(dp(thickness), stroke);
        return shape;
    }

    Drawable actionSurface(int fill, int radius, int stroke, int accent) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_focused}, shape(fill, radius, accent, 2));
        int pressed = fill == Color.TRANSPARENT ? (accent & 0xFFFFFF) | 0x19000000 : blend(fill, accent);
        states.addState(new int[] {android.R.attr.state_pressed}, shape(pressed, radius, stroke, 1));
        states.addState(new int[0], shape(fill, radius, stroke, 1));
        return states;
    }

    private static int blend(int base, int accent) {
        return Color.rgb((Color.red(base) * 8 + Color.red(accent)) / 9,
                (Color.green(base) * 8 + Color.green(accent)) / 9,
                (Color.blue(base) * 8 + Color.blue(accent)) / 9);
    }

    View line() {
        return line(divider);
    }

    View line(int color) {
        View view = new View(context);
        view.setBackgroundColor(color);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        view.setLayoutParams(new LinearLayout.LayoutParams(-1, 1));
        return view;
    }

    void gap(LinearLayout stack, int height) {
        View space = new View(context);
        space.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        stack.addView(space, new LinearLayout.LayoutParams(1, dp(height)));
    }

    Drawable icon(Icon shape, int color, int size) {
        Drawable glyph = new Glyph(shape, color);
        glyph.setBounds(0, 0, dp(size), dp(size));
        return glyph;
    }

    enum Icon { TODAY, BOOK, MUSIC, ARCHIVE, SETTINGS, PLUS, CHECK, CIRCLE, BACK, NEXT, DOWN, PLAY, LINK, PEN, CLOSE, SEARCH }

    private static final class Glyph extends Drawable {
        final Icon shape;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Glyph(Icon shape, int color) {
            this.shape = shape;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.8f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            canvas.save();
            canvas.translate(bounds.left, bounds.top);
            canvas.scale(bounds.width() / 24f, bounds.height() / 24f);
            switch (shape) {
                case TODAY:
                    canvas.drawRoundRect(new RectF(3, 5, 21, 21), 2, 2, paint);
                    lines(canvas, 3, 10, 21, 10);
                    lines(canvas, 8, 3, 8, 7);
                    lines(canvas, 16, 3, 16, 7);
                    canvas.drawCircle(12, 15.5f, 1.3f, paint);
                    break;
                case BOOK:
                    Path book = new Path();
                    book.moveTo(12, 6);
                    book.cubicTo(9, 3.5f, 5.5f, 3.8f, 3, 4.5f);
                    book.lineTo(3, 18);
                    book.cubicTo(6, 17.2f, 9, 17.6f, 12, 20);
                    book.cubicTo(15, 17.6f, 18, 17.2f, 21, 18);
                    book.lineTo(21, 4.5f);
                    book.cubicTo(18.5f, 3.8f, 15, 3.5f, 12, 6);
                    canvas.drawPath(book, paint);
                    lines(canvas, 12, 6, 12, 20);
                    break;
                case MUSIC:
                    lines(canvas, 10, 17, 10, 5.5f, 20, 3.5f, 20, 15);
                    lines(canvas, 10, 9, 20, 7);
                    canvas.drawOval(4, 15.5f, 10, 20.5f, paint);
                    canvas.drawOval(14, 13.5f, 20, 18.5f, paint);
                    break;
                case SEARCH:
                    canvas.drawCircle(10.5f, 10.5f, 5.8f, paint);
                    lines(canvas, 15, 15, 20, 20);
                    break;
                case ARCHIVE:
                    canvas.drawRoundRect(new RectF(3, 4, 21, 9), 1.2f, 1.2f, paint);
                    lines(canvas, 5, 9, 5, 20, 19, 20, 19, 9);
                    lines(canvas, 10, 13, 14, 13);
                    break;
                case SETTINGS:
                    lines(canvas, 4, 6, 20, 6);
                    lines(canvas, 4, 12, 20, 12);
                    lines(canvas, 4, 18, 20, 18);
                    lines(canvas, 9, 3.5f, 9, 8.5f);
                    lines(canvas, 15, 9.5f, 15, 14.5f);
                    lines(canvas, 8, 15.5f, 8, 20.5f);
                    break;
                case PLUS:
                    lines(canvas, 5, 12, 19, 12);
                    lines(canvas, 12, 5, 12, 19);
                    break;
                case CHECK: lines(canvas, 5, 12, 10, 17, 19, 7); break;
                case CIRCLE: canvas.drawCircle(12, 12, 8.5f, paint); break;
                case BACK: lines(canvas, 15, 5, 8, 12, 15, 19); break;
                case NEXT: lines(canvas, 9, 5, 16, 12, 9, 19); break;
                case DOWN: lines(canvas, 5, 9, 12, 16, 19, 9); break;
                case CLOSE:
                    lines(canvas, 6, 6, 18, 18);
                    lines(canvas, 18, 6, 6, 18);
                    break;
                case PLAY:
                    canvas.drawRoundRect(new RectF(2.5f, 5, 21.5f, 19), 4, 4, paint);
                    lines(canvas, 10, 9, 15, 12, 10, 15, 10, 9);
                    break;
                case LINK:
                    lines(canvas, 9, 15, 15, 9);
                    canvas.drawArc(new RectF(4, 11, 13, 20), 0, 258, false, paint);
                    canvas.drawArc(new RectF(11, 4, 20, 13), 180, 258, false, paint);
                    break;
                case PEN:
                    lines(canvas, 5, 15, 15.5f, 4.5f, 19.5f, 8.5f, 9, 19, 4, 20, 5, 15);
                    lines(canvas, 13, 7, 17, 11);
                    break;
            }
            canvas.restore();
        }

        private void lines(Canvas canvas, float... coordinates) {
            Path path = new Path();
            path.moveTo(coordinates[0], coordinates[1]);
            for (int index = 2; index < coordinates.length; index += 2) {
                path.lineTo(coordinates[index], coordinates[index + 1]);
            }
            canvas.drawPath(path, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter colorFilter) { paint.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
