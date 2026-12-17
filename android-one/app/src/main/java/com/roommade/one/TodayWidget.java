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
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;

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
    private static final int NAVY = 0xFF1D4468;
    private static final int SUB = 0xFF6B7787;
    private static final int ACCENT = 0xFFE58E33;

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

        if (json == null || demo) {
            v.setTextViewText(R.id.count, "–");
            showRow(v, 0, plain(demo ? "앱에서 백업을 가져오면 일정이 보여요" : "룸메이드 원 앱을 한 번 열어 주세요"));
            v.setTextViewText(R.id.footer, "누르면 앱이 열려요");
        } else if (day == null) {
            v.setTextViewText(R.id.count, "–");
            showRow(v, 0, plain("앱을 한 번 열면 일정이 새로 고쳐져요"));
            v.setTextViewText(R.id.footer, footer(next, 0, at));
        } else {
            JSONArray jobs = day.optJSONArray("jobs");
            int n = jobs == null ? 0 : jobs.length();
            int skip = day.optInt("skip", 0);
            v.setTextViewText(R.id.count, n + "건");
            if (n == 0) {
                showRow(v, 0, plain("오늘은 청소가 없어요"));
            } else {
                for (int i = 0; i < n && i < ROWS.length; i++) {
                    JSONObject j = jobs.optJSONObject(i);
                    if (j != null) showRow(v, i, jobLine(j));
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

    private static void showRow(RemoteViews v, int i, CharSequence text) {
        v.setTextViewText(ROWS[i], text);
        v.setViewVisibility(ROWS[i], View.VISIBLE);
    }

    private static CharSequence plain(String s) {
        SpannableStringBuilder b = new SpannableStringBuilder(s);
        b.setSpan(new ForegroundColorSpan(SUB), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return b;
    }

    /** "● 파크나인 702호  영종 · 김실장  당일입실 15:00" */
    private static CharSequence jobLine(JSONObject j) {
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
        if (j.optBoolean("sameIn", false)) {
            String t = j.optString("inTime", "");
            append(b, "  당일입실" + (t.isEmpty() ? "" : " " + t), ACCENT, true);
        }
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
