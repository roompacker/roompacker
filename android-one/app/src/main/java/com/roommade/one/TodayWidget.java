package com.roommade.one;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 홈 화면 '오늘 청소' 위젯.
 * 앱 화면이 7일치 청소 목록을 넘겨주면, 위젯은 그중 오늘 날짜를 골라 보여줘요.
 * (그래서 자정이 지나도 앱을 열지 않고 다음 날 목록으로 바뀌어요)
 */
public class TodayWidget extends AppWidgetProvider {

    static final String PREFS = "rm_widget";
    static final String KEY = "data";
    static final String ACTION_REFRESH = "com.roommade.one.WIDGET_REFRESH";

    private static final int[] ROWS = {R.id.row1, R.id.row2, R.id.row3, R.id.row4, R.id.row5, R.id.row6};
    private static final String[] DOW = {"월", "화", "수", "목", "금", "토", "일"};
    private static final int NAVY = 0xFF1E1F21;   // v23 전자잉크 잉크색
    private static final int SUB = 0xFF5E6064;
    private static final int ACCENT = 0xFFB84E17;
    private static final int RED = 0xFFB83A2B;

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        RemoteViews v = build(c);
        for (int id : ids) m.updateAppWidget(id, v);
        try {
            WeekWidget.refresh(c, m);   // 30분마다 깰 때 '이번 주 청소'도 같이
        } catch (Exception ignored) {
        }
        try {
            SettleWidget.refresh(c, m); // '이번 달 정산'도 같이
        } catch (Exception ignored) {
        }
        scheduleMidnight(c);
        BgSyncJob.schedule(c);          // 위젯 자동 새로 고침 예약 (이미 돼 있으면 그대로)
    }

    @Override
    public void onEnabled(Context c) {
        refreshAll(c);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        super.onReceive(c, intent);
        if (ACTION_REFRESH.equals(intent.getAction())) refreshAll(c);
    }

    /** '오늘 청소'·'이번 주 청소'·'이번 달 정산' 위젯을 함께 새로 그려요 */
    static void refreshAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, TodayWidget.class));
        if (ids != null && ids.length > 0) {
            RemoteViews v = build(c);
            for (int id : ids) m.updateAppWidget(id, v);
        }
        try {
            WeekWidget.refresh(c, m);
        } catch (Exception ignored) {
        }
        try {
            SettleWidget.refresh(c, m);
        } catch (Exception ignored) {
        }
        scheduleMidnight(c);
        BgSyncJob.schedule(c);
    }

    static RemoteViews build(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_today);

        LocalDate today = LocalDate.now();
        String todayStr = today.toString();                 // 2026-12-17
        String tomorrowStr = today.plusDays(1).toString();
        v.setTextViewText(R.id.date, today.getMonthValue() + "/" + today.getDayOfMonth()
                + " (" + DOW[today.getDayOfWeek().getValue() - 1] + ")");

        for (int id : ROWS) v.setViewVisibility(id, View.GONE);
        v.setViewVisibility(R.id.more, View.GONE);
        v.setViewVisibility(R.id.sameCount, View.GONE);

        String json = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null);
        JSONObject day = null, next = null;
        long at = 0;
        boolean demo = false;
        if (json != null) {
            try {
                JSONObject o = new JSONObject(json);
                at = o.optLong("at", 0);
                demo = o.optBoolean("demo", false);
                JSONArray days = o.optJSONArray("days");
                if (days != null) {
                    for (int i = 0; i < days.length(); i++) {
                        JSONObject d = days.optJSONObject(i);
                        if (d == null) continue;
                        String ds = d.optString("date");
                        if (todayStr.equals(ds)) day = d;
                        if (tomorrowStr.equals(ds)) next = d;
                    }
                }
            } catch (Exception ignored) {
            }
        }

        // 📱 '새 기록' 표시 (앱을 닫아 둔 사이 바뀐 예약)
        News news = News.read(json, today);
        if (news.count > 0 && !demo) {
            v.setTextViewText(R.id.news, "● 새 기록 " + news.count + "건");
            v.setViewVisibility(R.id.news, View.VISIBLE);
            v.setOnClickPendingIntent(R.id.news, WeekWidget.openSchedule(c, news.first, 300));
        } else {
            v.setViewVisibility(R.id.news, View.GONE);
        }

        if (json == null || demo) {
            v.setTextViewText(R.id.count, "–");
            showRow(v, 0, plain(demo ? "앱에서 백업을 가져오면 일정이 보여요" : "룸메이드 원 앱을 한 번 열어 주세요"));
            v.setTextViewText(R.id.footer, "누르면 앱이 열려요");
        } else if (day == null) {
            v.setTextViewText(R.id.count, "–");
            showRow(v, 0, plain("앱을 한 번 열면 일정이 새로 고쳐져요"));
            v.setTextViewText(R.id.footer, footer(next, 0, at));
        } else {
            List<JSONObject> jobs = urgentFirst(day.optJSONArray("jobs"));
            int n = jobs.size();
            int skip = day.optInt("skip", 0);
            v.setTextViewText(R.id.count, bigCount(n));
            int same = 0;
            for (JSONObject j : jobs) if (j.optBoolean("sameIn", false)) same++;
            if (same > 0) {
                v.setTextViewText(R.id.sameCount, "당일입실 " + same);
                v.setViewVisibility(R.id.sameCount, View.VISIBLE);
            }
            Set<String> fresh = SameInAlert.alerted(c, todayStr);
            if (n == 0) {
                showRow(v, 0, plain("오늘은 청소가 없어요"));
            } else {
                for (int i = 0; i < n && i < ROWS.length; i++) {
                    showRow(v, i, jobLine(jobs.get(i), fresh));
                }
                if (n > ROWS.length) {
                    v.setTextViewText(R.id.more, "외 " + (n - ROWS.length) + "건 더 있어요");
                    v.setViewVisibility(R.id.more, View.VISIBLE);
                }
            }
            v.setTextViewText(R.id.footer, footer(next, skip, at));
        }

        Intent open = new Intent(c, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        v.setOnClickPendingIntent(R.id.root, pi);
        return v;
    }

    /** v23 전자잉크: 큰 숫자는 가늘게, 뒤의 '건'은 작게 */
    private static CharSequence bigCount(int n) {
        SpannableStringBuilder b = new SpannableStringBuilder(n + "건");
        int st = String.valueOf(n).length();
        b.setSpan(new RelativeSizeSpan(0.4f), st, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return b;
    }

    private static void showRow(RemoteViews v, int i, CharSequence text) {
        v.setTextViewText(ROWS[i], text);
        v.setViewVisibility(ROWS[i], View.VISIBLE);
    }

    private static CharSequence plain(String s) {
        SpannableStringBuilder b = new SpannableStringBuilder(s);
        b.setSpan(new ForegroundColorSpan(SUB), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return b;
    }

    /**
     * 📱 v22.2 급한 순서: 아직 안 끝난 당일입실 객실을 맨 위로 (입실 시간 이른 순),
     * 나머지는 앱 일정의 순서 그대로예요.
     */
    static List<JSONObject> urgentFirst(JSONArray arr) {
        List<JSONObject> top = new ArrayList<>(), rest = new ArrayList<>();
        if (arr == null) return top;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject j = arr.optJSONObject(i);
            if (j == null) continue;
            if (j.optBoolean("sameIn", false) && !j.optBoolean("done", false)) top.add(j);
            else rest.add(j);
        }
        top.sort((a, b) -> inTime(a).compareTo(inTime(b)));   // 같은 시간이면 원래 순서 그대로
        top.addAll(rest);
        return top;
    }

    private static String inTime(JSONObject j) {
        String t = j.optString("inTime", "");
        return t.isEmpty() ? "16:00" : t;
    }

    /**
     * 한 객실 줄 (두 줄까지 보여요)
     *  1줄: "• 702호  영종 · 김실장  🔔 새로 잡힘"
     *  2줄: "   당일입실 15:00 · 2박 · 4명 · 🛒 수건2"  (빨강)
     *       "   다음 입실 12/20 (3일 여유) · 2박"        (내일이면 남색, 여유 있으면 회색)
     */
    private static CharSequence jobLine(JSONObject j, Set<String> fresh) {
        SpannableStringBuilder b = new SpannableStringBuilder();
        append(b, "• ", ACCENT, false);
        append(b, j.optString("room", "객실"), NAVY, true);
        String branch = j.optString("branch", "");
        String staff = j.optString("staff", "");
        StringBuilder extra = new StringBuilder();
        if (!branch.isEmpty()) extra.append(branch.replace("점", ""));
        if (!staff.isEmpty()) {
            if (extra.length() > 0) extra.append(" · ");
            extra.append(staff);
        }
        if (extra.length() > 0) append(b, "  " + extra, SUB, false);
        boolean sameIn = j.optBoolean("sameIn", false);
        boolean isFresh = sameIn && fresh.contains(SameInAlert.key(j));
        if (isFresh) append(b, "  🔔 새로 잡힘", RED, true);
        else if (j.optBoolean("nw", false)) append(b, "  ● 새 기록", ACCENT, true);

        String set = j.optString("set", "");
        if (set.isEmpty()) {
            // 예전 화면(v22.1 이하)이 보낸 자료 — 한 줄로만
            if (sameIn) {
                String t = j.optString("inTime", "");
                append(b, "  당일입실" + (t.isEmpty() ? "" : " " + t), RED, true);
            }
            return b;
        }
        String k = j.optString("nx", "");
        int gap = j.optInt("gap", -1);
        int color = "same".equals(k) ? RED : ("next".equals(k) && gap == 1 ? NAVY : SUB);
        boolean bold = "same".equals(k) || ("next".equals(k) && gap == 1);
        b.append("\n");
        append(b, "   " + set, color, bold);
        return b;
    }

    private static void append(SpannableStringBuilder b, String s, int color, boolean bold) {
        int start = b.length();
        b.append(s);
        b.setSpan(new ForegroundColorSpan(color), start, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (bold) b.setSpan(new StyleSpan(Typeface.BOLD), start, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static String footer(JSONObject next, int skip, long at) {
        StringBuilder f = new StringBuilder();
        if (next != null) {
            JSONArray nj = next.optJSONArray("jobs");
            f.append("내일 ").append(nj == null ? 0 : nj.length()).append("건");
        }
        if (skip > 0) {
            if (f.length() > 0) f.append(" · ");
            f.append("청소없음 ").append(skip);
        }
        if (at > 0) {
            LocalDateTime t = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(at), ZoneId.systemDefault());
            if (f.length() > 0) f.append(" · ");
            if (!t.toLocalDate().equals(LocalDate.now())) f.append(t.getMonthValue()).append("/").append(t.getDayOfMonth()).append(" ");
            f.append(String.format("%02d:%02d 기준", t.getHour(), t.getMinute()));
        }
        return f.toString();
    }

    /**
     * 📱 '새 기록' — 앱을 닫아 둔 사이 자동 새로 고침이 찾은 새 예약·날짜 이동·수정·취소.
     * 앱 화면(html)이 news 목록으로 넘겨줘요. 지난 날짜만 남은 건 위젯이 스스로 빼요.
     * 앱에서 그 날짜의 일정 화면을 보면 html이 목록에서 지우고 다시 넘겨줘요.
     */
    static class News {
        int count;                       // 몇 건
        String first;                    // 가장 가까운 날짜 (누르면 열 날짜)
        final Set<String> dates = new HashSet<>();   // 점을 찍을 날짜들

        static News read(String json, LocalDate today) {
            News n = new News();
            if (json == null) return n;
            String td = today.toString();
            try {
                JSONArray arr = new JSONObject(json).optJSONArray("news");
                if (arr == null) return n;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject x = arr.optJSONObject(i);
                    if (x == null) continue;
                    JSONArray ds = x.optJSONArray("dates");
                    boolean live = false;
                    if (ds != null) {
                        for (int k = 0; k < ds.length(); k++) {
                            String d = ds.optString(k, "");
                            if (!d.matches("\\d{4}-\\d{2}-\\d{2}") || d.compareTo(td) < 0) continue;
                            live = true;
                            n.dates.add(d);
                            if (n.first == null || d.compareTo(n.first) < 0) n.first = d;
                        }
                    }
                    if (live) n.count++;
                }
            } catch (Exception ignored) {
            }
            return n;
        }
    }

    /** 자정이 지나면 위젯이 다음 날 목록으로 바뀌도록 알람을 걸어 둬요 */
    static void scheduleMidnight(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(c, TodayWidget.class).setAction(ACTION_REFRESH);
            PendingIntent pi = PendingIntent.getBroadcast(c, 1, i,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            long when = LocalDate.now().plusDays(1).atTime(LocalTime.of(0, 1))
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            am.set(AlarmManager.RTC, when, pi);
        } catch (Exception ignored) {
        }
    }
}
