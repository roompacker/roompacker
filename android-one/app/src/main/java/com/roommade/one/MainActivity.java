package com.roommade.one;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * 룸메이드 원 앱 화면.
 * 인터넷에 올라가 있는 roommade-one.html 을 그대로 띄워요.
 * 그래서 GitHub에 새 버전을 올리면 앱을 다시 설치하지 않아도 바로 바뀌어요.
 */
public class MainActivity extends Activity {

    static final String START_URL = "https://roompacker.github.io/roompacker/roommade-one.html";
    static final String APP_HOST = "roompacker.github.io";
    private static final int FILE_REQ = 7001;
    static final String EXTRA_VIEW = "rm_view";
    static final String EXTRA_DATE = "rm_date";

    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private String polyfill;
    private String pendingNav;      // 위젯을 눌러 열 화면 (화면이 다 뜬 뒤에 열어요)
    private boolean pageReady;
    private long pageStartAt;       // 지금 화면(html)을 읽기 시작한 때
    /** 앱 화면이 지금 사장님 눈앞에 있는지 (위젯 자동 새로 고침이 이때는 쉬어요) */
    static volatile boolean inFront;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        web = new WebView(this);
        web.setBackgroundColor(getColor(R.color.app_bg));
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);          // 앱 자료(localStorage) 저장
        s.setTextZoom(100);                    // 폰 글자 크기 설정 때문에 화면이 깨지지 않게
        s.setUserAgentString(s.getUserAgentString() + " RoommadeOneApp/1");

        web.addJavascriptInterface(new WidgetBridge(), "RMWidget");
        web.addJavascriptInterface(new NativeBridge(), "RMNative");

        pendingNav = navScript(getIntent());
        inFront = true;
        askNotifications();             // 🔔 당일입실 알림을 울리려면 알림 허용이 필요해요 (처음에만 물어요)
        BgSyncJob.abort();              // 몰래 새로 고침이 돌고 있었으면 멈춰요
        BgSyncJob.schedule(this);       // 위젯 자동 새로 고침 예약 (이미 돼 있으면 그대로)

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                String scheme = u.getScheme();
                if (("https".equals(scheme) || "http".equals(scheme)) && APP_HOST.equals(u.getHost())) {
                    return false; // 룸메이드 원 주소는 앱 안에서 열기
                }
                openOutside(u.toString());
                return true;      // 카톡·다른 사이트는 바깥 앱으로
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                view.evaluateJavascript(polyfill(), null);
                pageReady = true;
                runPendingNav();
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                pageReady = false;
                pageStartAt = System.currentTimeMillis();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame()) {
                    view.loadUrl("file:///android_asset/offline.html");
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                String type = "*/*";
                String[] accept = p.getAcceptTypes();
                if (accept != null) {
                    for (String a : accept) {
                        if (a != null && a.startsWith("image")) type = "image/*";
                    }
                }
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType(type);
                if (p.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) {
                    i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                }
                try {
                    startActivityForResult(Intent.createChooser(i, "파일 고르기"), FILE_REQ);
                } catch (ActivityNotFoundException e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }

            @Override
            public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton("확인", (d, w) -> result.confirm())
                        .setOnCancelListener(d -> result.confirm())
                        .show();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton("확인", (d, w) -> result.confirm())
                        .setNegativeButton("취소", (d, w) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, JsPromptResult result) {
                EditText input = new EditText(MainActivity.this);
                if (defaultValue != null) input.setText(defaultValue);
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setView(input)
                        .setPositiveButton("확인", (d, w) -> result.confirm(input.getText().toString()))
                        .setNegativeButton("취소", (d, w) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }
        });

        if (savedInstanceState == null || web.restoreState(savedInstanceState) == null) {
            web.loadUrl(START_URL);
        }
    }

    /**
     * 🔔 알림 허용 묻기 (안드로이드 13부터 필요).
     * 이미 허용했으면 묻지 않아요. 거절해도 두 번까지만 물어요 (그 뒤로는 휴대폰 설정에서 켤 수 있어요).
     */
    private void askNotifications() {
        try {
            SameInAlert.ensureChannels(this);
            if (android.os.Build.VERSION.SDK_INT < 33) return;
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED) return;
            android.content.SharedPreferences p = getSharedPreferences(TodayWidget.PREFS, MODE_PRIVATE);
            int asked = p.getInt("noti_asked", 0);
            if (asked >= 2) return;
            p.edit().putInt("noti_asked", asked + 1).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 7002);
        } catch (Exception ignored) {
        }
    }

    /** 앱이 이미 켜져 있을 때 위젯을 누르면 여기로 와요 */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String js = navScript(intent);
        if (js != null) {
            // 바로 열지 않고 onResume 에서 열어요.
            // (그 사이 자동 새로 고침이 저장했으면 화면을 새로 읽은 뒤에 열어야 날짜가 사라지지 않아요)
            pendingNav = js;
        }
    }

    /** 위젯이 보낸 '일정 화면 · 날짜'(또는 '정산 화면')를 화면(html)에 전해 줄 자바스크립트로 바꿔요 */
    private static String navScript(Intent intent) {
        if (intent == null) return null;
        String view = intent.getStringExtra(EXTRA_VIEW);
        if ("settlement".equals(view)) return "window.RMOpenView&&window.RMOpenView('settlement','')";
        if (!"schedule".equals(view)) return null;
        String date = intent.getStringExtra(EXTRA_DATE);
        if (date == null || !date.matches("\\d{4}-\\d{2}-\\d{2}")) date = "";
        return "window.RMOpenView&&window.RMOpenView('schedule','" + date + "')";
    }

    private void runPendingNav() {
        if (pendingNav == null || web == null) return;
        String js = pendingNav;
        pendingNav = null;
        // 화면이 처음 그려질 시간을 조금 줘요
        web.postDelayed(() -> {
            if (web == null) return;
            if (!pageReady) {
                // 그 사이 화면을 새로 읽기 시작했으면, 다 뜬 뒤(onPageFinished)에 다시 열어요
                if (pendingNav == null) pendingNav = js;
                return;
            }
            web.evaluateJavascript(js, null);
        }, 400);
    }

    /** 앱 기능을 채워 주는 작은 자바스크립트 (공유·저장·복사) */
    private String polyfill() {
        if (polyfill == null) {
            try (InputStream in = getAssets().open("polyfill.js")) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                polyfill = out.toString(StandardCharsets.UTF_8.name());
            } catch (Exception e) {
                polyfill = "";
            }
        }
        return polyfill;
    }

    private void openOutside(String url) {
        try {
            Intent i;
            if (url.startsWith("intent:")) {
                i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                i.addCategory(Intent.CATEGORY_BROWSABLE);
                i.setComponent(null);
                i.setSelector(null);
                try {
                    startActivity(i);
                } catch (ActivityNotFoundException e) {
                    String fb = i.getStringExtra("browser_fallback_url");
                    if (fb != null && fb.startsWith("http")) {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(fb)));
                    }
                }
                return;
            }
            i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "이 링크를 열 수 있는 앱이 없어요", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_REQ) {
            Uri[] result = null;
            if (resultCode == RESULT_OK && data != null) {
                ClipData clip = data.getClipData();
                if (clip != null && clip.getItemCount() > 0) {
                    result = new Uri[clip.getItemCount()];
                    for (int k = 0; k < clip.getItemCount(); k++) result[k] = clip.getItemAt(k).getUri();
                } else if (data.getData() != null) {
                    result = new Uri[]{data.getData()};
                }
            }
            if (fileCb != null) fileCb.onReceiveValue(result);
            fileCb = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onPause() {
        inFront = false;
        if (web != null) web.onPause();
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        inFront = true;
        BgSyncJob.abort();
        if (web != null) {
            web.onResume();
            // 앱을 내려 둔 사이 위젯 자동 새로 고침이 새 예약을 저장했으면, 화면을 새로 읽어요
            // (안 그러면 옛 화면이 다음 저장 때 새 예약을 덮어써요)
            long saved = getSharedPreferences(TodayWidget.PREFS, MODE_PRIVATE)
                    .getLong(BgSyncJob.KEY_SAVED_AT, 0);
            if (pageStartAt > 0 && saved > pageStartAt) {
                pageStartAt = System.currentTimeMillis();
                pageReady = false;   // 위젯이 열라는 날짜는 새 화면이 다 뜬 뒤에 열어요
                web.evaluateJavascript("window.RMReloadFresh?window.RMReloadFresh():location.reload()", null);
            } else if (pageReady) {
                runPendingNav();     // 위젯을 눌러 들어왔으면 그 날짜 화면을 열어요
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (web != null) web.saveState(outState);
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    /** 화면(roommade-one.html)이 오늘 청소 목록을 보내 주면 위젯에 저장해요 */
    class WidgetBridge {
        @JavascriptInterface
        public void update(String json) {
            if (json == null || json.length() > 300_000) return;
            getSharedPreferences(TodayWidget.PREFS, MODE_PRIVATE)
                    .edit().putString(TodayWidget.KEY, json).apply();
            TodayWidget.refreshAll(getApplicationContext());
        }
    }

    /** 크롬에는 있지만 앱 화면에는 없는 기능(공유·파일 저장·복사)을 대신 해 줘요 */
    class NativeBridge {
        @JavascriptInterface
        public void share(String text) {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_TEXT, text == null ? "" : text);
                try {
                    startActivity(Intent.createChooser(i, "공유하기"));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "공유할 앱이 없어요", Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public void copy(String text) {
            runOnUiThread(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("roommade", text == null ? "" : text));
            });
        }

        @JavascriptInterface
        public boolean saveFile(String name, String mime, String base64) {
            String safe = (name == null || name.isEmpty() ? "roommade-file" : name).replaceAll("[\\\\/:*?\"<>|]", "_");
            String type = (mime == null || mime.isEmpty()) ? "application/octet-stream" : mime;
            try {
                byte[] bytes = Base64.decode(base64 == null ? "" : base64, Base64.DEFAULT);
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, safe);
                cv.put(MediaStore.MediaColumns.MIME_TYPE, type);
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) throw new IllegalStateException("no uri");
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    if (os == null) throw new IllegalStateException("no stream");
                    os.write(bytes);
                }
                runOnUiThread(() -> Toast.makeText(MainActivity.this,
                        "다운로드 폴더에 저장했어요\n" + safe, Toast.LENGTH_LONG).show());
                return true;
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this,
                        "파일 저장에 실패했어요", Toast.LENGTH_LONG).show());
                return false;
            }
        }

        @JavascriptInterface
        public boolean isApp() {
            return true;
        }
    }
}
