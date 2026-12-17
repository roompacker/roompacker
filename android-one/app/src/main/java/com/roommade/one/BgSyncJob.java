package com.roommade.one;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * 위젯 자동 새로 고침.
 * 안드로이드가 30분쯤마다 (청소하는 낮 시간 8시~18시에는 15분쯤마다) 이 일을 깨워 주면, 화면 없이 룸메이드 원 페이지를 몰래 열어요.
 * 페이지가 '지금 동기화'와 똑같이 에어비앤비 예약을 읽어 와서 저장하고, 위젯 세 개에 새 자료를 보내요.
 * (예약을 읽고 정리하는 규칙은 전부 화면(html)에 있는 것을 그대로 써요 — 따로 만들지 않아요)
 *
 * 안전장치
 *  · 사장님이 앱을 열어 둔 동안에는 아예 돌지 않아요.
 *  · 도는 중에 앱을 열면 바로 멈추고, 저장도 하지 않아요 (사장님이 고친 내용을 덮어쓰지 않게).
 *  · 홈 화면에 룸메이드 원 위젯이 하나도 없으면 돌지 않아요.
 *  · 📱 오늘 청소 객실에 당일입실이 새로 잡혔으면 소리 나는 알림을 울려요 (SameInAlert).
 */
public class BgSyncJob extends JobService {

    static final int JOB_ID = 4201;
    static final String KEY_SAVED_AT = "bg_saved_at";   // 몰래 새로 고침이 마지막으로 저장한 때
    static final String KEY_LAST_RUN = "bg_last_run";   // 마지막으로 돈 때 · 결과
    private static final long PERIOD = 30 * 60 * 1000L;        // 평소: 30분쯤마다
    private static final long FLEX = 10 * 60 * 1000L;
    private static final long PERIOD_BUSY = 15 * 60 * 1000L;   // 청소 시간(8시~18시): 15분쯤마다 (안드로이드가 허락하는 가장 짧은 간격)
    private static final long FLEX_BUSY = 5 * 60 * 1000L;
    static final int BUSY_FROM = 8, BUSY_TO = 18;
    private static final long TIME_LIMIT = 4 * 60 * 1000L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static BgSyncJob running;     // 지금 돌고 있는 일 (없으면 null)

    private WebView web;
    private JobParameters params;
    private boolean finished;
    private final Runnable timeLimit = () -> finish("시간 초과");

    static boolean busyNow() {
        int h = java.time.LocalTime.now().getHour();
        return h >= BUSY_FROM && h < BUSY_TO;
    }

    /**
     * 깨워 달라고 안드로이드에 맡겨 둬요. 청소 시간이면 15분, 아니면 30분 간격.
     * 이미 같은 간격으로 맡겨 뒀으면 그대로 둬요.
     * 도는 중에는 바꾸지 않아요 (바꾸면 안드로이드가 지금 도는 일을 멈춰 버려요) — 끝날 때 다시 불러요.
     */
    static void schedule(Context c) {
        try {
            JobScheduler js = c.getSystemService(JobScheduler.class);
            if (js == null) return;
            boolean busy = busyNow();
            long period = busy ? PERIOD_BUSY : PERIOD;
            JobInfo now = js.getPendingJob(JOB_ID);
            if (now != null && (now.getIntervalMillis() == period || running != null)) return;
            JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(c, BgSyncJob.class))
                    .setPeriodic(period, busy ? FLEX_BUSY : FLEX)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)   // 인터넷이 될 때만
                    .setPersisted(true)                                 // 폰을 껐다 켜도 계속
                    .build();
            js.schedule(job);
        } catch (Exception ignored) {
        }
    }

    /** 앱을 열면 불려요: 돌고 있던 몰래 새로 고침을 바로 멈춰요 */
    static void abort() {
        BgSyncJob r = running;
        if (r != null) r.finish("앱을 열어서 멈춤");
    }

    @Override
    public boolean onStartJob(JobParameters p) {
        if (MainActivity.inFront || running != null || !hasWidgets(this)) {
            note(this, MainActivity.inFront ? "앱이 열려 있어 건너뜀" : "위젯 없음");
            return false;
        }
        params = p;
        finished = false;
        running = this;
        try {
            startPage();
        } catch (Exception e) {
            // 웹뷰를 만들 수 없는 폰 상태 (드문 경우) → 다음 차례에 다시
            running = null;
            note(this, "웹뷰 오류");
            return false;
        }
        MAIN.postDelayed(timeLimit, TIME_LIMIT);
        return true;   // 다 끝나면 finish()에서 알려요
    }

    @Override
    public boolean onStopJob(JobParameters p) {
        // 안드로이드가 중간에 멈추라고 할 때 (배터리·인터넷 끊김 등)
        cleanup("안드로이드가 멈춤");
        return false;
    }

    private void startPage() {
        web = new WebView(getApplicationContext());
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);   // 앱과 같은 자료(localStorage)를 써요
        s.setUserAgentString(s.getUserAgentString() + " RoommadeOneApp/1 RMBg");

        web.addJavascriptInterface(new WidgetBridge(), "RMWidget");
        web.addJavascriptInterface(new BgBridge(), "RMBg");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                // 룸메이드 원 주소만 열어요 (다른 곳으로는 절대 나가지 않음)
                return !MainActivity.APP_HOST.equals(u.getHost());
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame()) finish("인터넷 오류");
            }
        });

        // 화면이 없으니 알림창은 조용히 넘겨요 (확인 질문은 '취소'로)
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onJsAlert(WebView v, String url, String msg, JsResult r) {
                r.confirm();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView v, String url, String msg, JsResult r) {
                r.cancel();
                return true;
            }

            @Override
            public boolean onJsPrompt(WebView v, String url, String msg, String def, JsPromptResult r) {
                r.cancel();
                return true;
            }
        });

        web.loadUrl(MainActivity.START_URL);
    }

    /** 끝내기 (어느 스레드에서 불러도 돼요) */
    private void finish(String result) {
        MAIN.post(() -> {
            if (finished) return;
            cleanup(result);
            try {
                jobFinished(params, false);
            } catch (Exception ignored) {
            }
            schedule(getApplicationContext());   // 청소 시간이 시작·끝났으면 간격을 바꿔요
        });
    }

    private void cleanup(String result) {
        if (finished) return;
        finished = true;
        MAIN.removeCallbacks(timeLimit);
        if (running == this) running = null;
        note(this, result);
        if (web != null) {
            try {
                web.stopLoading();
                web.destroy();
            } catch (Exception ignored) {
            }
            web = null;
        }
    }

    private static void note(Context c, String result) {
        try {
            c.getSharedPreferences(TodayWidget.PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY_LAST_RUN, System.currentTimeMillis() + "|" + result).apply();
        } catch (Exception ignored) {
        }
    }

    static boolean hasWidgets(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        Class<?>[] kinds = {TodayWidget.class, WeekWidget.class, SettleWidget.class};
        for (Class<?> k : kinds) {
            int[] ids = m.getAppWidgetIds(new ComponentName(c, k));
            if (ids != null && ids.length > 0) return true;
        }
        return false;
    }

    /** 페이지가 위젯 자료를 보내 주면 저장하고 위젯을 새로 그려요 (앱 화면과 같은 방식) */
    class WidgetBridge {
        @JavascriptInterface
        public void update(String json) {
            if (finished || MainActivity.inFront || json == null || json.length() > 300_000) return;
            Context c = getApplicationContext();
            android.content.SharedPreferences p = c.getSharedPreferences(TodayWidget.PREFS, MODE_PRIVATE);
            String before = p.getString(TodayWidget.KEY, null);
            SameInAlert.check(c, before, json);   // 🔔 오늘 객실에 당일입실이 새로 잡혔으면 알림
            p.edit().putString(TodayWidget.KEY, json).apply();
            TodayWidget.refreshAll(c);
        }
    }

    /** 페이지와 주고받는 신호 */
    class BgBridge {
        /** 저장해도 되는지 물어요. 그 사이 앱을 열었으면 '안 돼요' */
        @JavascriptInterface
        public boolean canSave() {
            if (finished || MainActivity.inFront) return false;
            getSharedPreferences(TodayWidget.PREFS, MODE_PRIVATE).edit()
                    .putLong(KEY_SAVED_AT, System.currentTimeMillis()).commit();
            return true;
        }

        /** 다 했어요 */
        @JavascriptInterface
        public void done(String result) {
            finish(result == null ? "끝" : result);
        }
    }
}
