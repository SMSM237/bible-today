package org.bibletoday.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Displays an official, live page without importing its text into the Bible database. */
public final class OfficialReaderActivity extends Activity {
    private static final String TITLE = "edition_title";
    private static final String PAGE = "official_page";
    private Paper paper;
    private WebView web;
    private LinearLayout status;
    private TextView message;
    private Button retry;
    private Uri currentPage;
    private boolean failed;

    static Intent open(Context context, String title, String address) {
        return new Intent(context, OfficialReaderActivity.class).setData(Uri.parse(address)).putExtra(TITLE, title);
    }

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        Appearance.current(base).applyBeforeAndroid12(this);
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Uri initial = getIntent().getData();
        if (!OfficialBible.isOfficialPage(initial)) {
            finish();
            return;
        }
        currentPage = initial;
        if (saved != null) {
            Uri restored = Uri.parse(saved.getString(PAGE, initial.toString()));
            if (OfficialBible.isOfficialPage(restored)) currentPage = restored;
        }
        paper = new Paper(this);
        LinearLayout root = paper.column();
        root.setBackgroundColor(paper.background);
        root.addView(header());
        root.addView(paper.line());

        FrameLayout body = new FrameLayout(this);
        web = new WebView(this);
        web.setBackgroundColor(paper.surface);
        WebSettings settings = web.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        if (Build.VERSION.SDK_INT >= 33) settings.setAlgorithmicDarkeningAllowed(paper.night);
        web.setWebViewClient(new OfficialNavigation());
        body.addView(web, new FrameLayout.LayoutParams(-1, -1));
        body.addView(statusView(), new FrameLayout.LayoutParams(-1, -1));
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        applyInsets(root);
        setContentView(root);
        loadPage();
    }

    private View header() {
        LinearLayout row = paper.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(paper.dp(8), paper.dp(4), paper.dp(8), paper.dp(4));
        row.addView(paper.iconButton(Paper.Icon.BACK, "성경으로 돌아가기", this::finish));
        LinearLayout headings = paper.column();
        String title = getIntent().getStringExtra(TITLE);
        headings.addView(paper.heading(title == null ? "공식 성경" : title, 18));
        paper.gap(headings, 3);
        headings.addView(paper.text("대한성서공회", 12, paper.muted, false));
        LinearLayout.LayoutParams frame = new LinearLayout.LayoutParams(0, -2, 1);
        frame.setMarginStart(paper.dp(5));
        row.addView(headings, frame);
        row.addView(paper.iconButton(Paper.Icon.LINK, "브라우저에서 열기", () -> openInBrowser(currentPage)));
        return row;
    }

    private View statusView() {
        status = paper.column();
        status.setGravity(Gravity.CENTER);
        status.setPadding(paper.dp(20), paper.dp(18), paper.dp(20), paper.dp(18));
        status.setBackgroundColor(paper.background);
        message = paper.heading("", 17);
        message.setGravity(Gravity.CENTER);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.addView(message);
        paper.gap(status, 12);
        retry = paper.button("다시 시도", null, true, this::loadPage);
        status.addView(retry, new LinearLayout.LayoutParams(-2, -2));
        return status;
    }

    private void applyInsets(View root) {
        if (Build.VERSION.SDK_INT < 30) {
            root.setFitsSystemWindows(true);
            return;
        }
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarContrastEnforced(false);
        getWindow().setNavigationBarContrastEnforced(false);
        root.setOnApplyWindowInsetsListener((view, windowInsets) -> {
            WindowInsetsController bars = view.getWindowInsetsController();
            int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            if (bars != null) bars.setSystemBarsAppearance(paper.night ? 0 : light, light);
            Insets insets = windowInsets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return windowInsets;
        });
    }

    private void loadPage() {
        showStatus(false);
        web.loadUrl(currentPage.toString());
    }

    private void showStatus(boolean error) {
        failed = error;
        web.setVisibility(View.INVISIBLE);
        status.setVisibility(View.VISIBLE);
        message.setText(error ? "본문을 불러오지 못했습니다" : "본문을 여는 중");
        retry.setVisibility(error ? View.VISIBLE : View.GONE);
    }

    private void openInBrowser(Uri address) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, address));
        } catch (ActivityNotFoundException failure) {
            Toast.makeText(this, "주소를 열 브라우저가 없습니다", Toast.LENGTH_SHORT).show();
        }
    }

    private final class OfficialNavigation extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (!request.isForMainFrame()) return false;
            Uri url = request.getUrl();
            if (OfficialBible.isOfficialPage(url)) return false;
            if (request.hasGesture() && "https".equals(url.getScheme())) openInBrowser(url);
            else if (status.getVisibility() == View.VISIBLE) showStatus(true);
            return true;
        }

        @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
            Uri address = Uri.parse(url);
            if (!OfficialBible.isOfficialPage(address)) {
                view.stopLoading();
                showStatus(true);
                return;
            }
            currentPage = address;
            showStatus(false);
        }

        @Override public void onPageFinished(WebView view, String url) {
            if (!failed && currentPage.toString().equals(url)) {
                web.setVisibility(View.VISIBLE);
                status.setVisibility(View.GONE);
            }
        }

        @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (request.isForMainFrame()) showStatus(true);
        }

        @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse error) {
            if (request.isForMainFrame()) showStatus(true);
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        if (currentPage != null) state.putString(PAGE, currentPage.toString());
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        if (web != null) {
            web.stopLoading();
            if (web.getParent() instanceof FrameLayout) ((FrameLayout) web.getParent()).removeView(web);
            web.destroy();
        }
        super.onDestroy();
    }
}
