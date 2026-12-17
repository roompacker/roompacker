package com.roommade.one;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.app.PendingIntent;
import android.net.Uri;
import android.os.Build;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 홈 화면 '이번 주 청소' 위젯.
 * 이번 주 월~일 7칸에 날짜별 청소를 막대로 쌓아서 보여줘요. 오늘 칸은 주황 테두리.
 * 위젯을 작게 두면 네모 막대만, 세로로 크게 키우면 막대 안에 객실 이름(호수)이 보여요.
 * 자료는 '오늘 청소' 위젯과 같은 곳(앱이 넘겨준 14일치)에서 읽어요.
 * 칸을 누르면 앱의 '일정' 화면이 그 날짜로 열려요.
 */
public class WeekWidget extends AppWidgetProvider {

    private static final String[] DOW = {"월", "화", "수", "목", "금", "토", "일"};
    private static final int SMALL_MAX = 8;   // 작은 위젯: 한 칸에 네모 최대 8개
    private static final int LARGE_MAX = 6;   // 큰 위젯: 이름 막대 최대 6개
    private static final Pattern ROOM_NO = Pattern.compile("(\\d{3,4})");

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        TodayWidget.refreshAll(c);   // 두 위젯을 함께 새로 그리고 자정 알람도 걸어요
    }

    @Override
    public void onEnabled(Context c) {
        TodayWidget.refreshAll(c);
    }

    static void refresh(Context c, AppWidgetManager m) {
        int[] ids = m.getAppWidgetIds(new ComponentName(c, WeekWidget.class));
        if (ids == null || ids.length == 0) return;
        RemoteViews v = buildResponsive(c);
        for (int id : ids) m.updateAppWidget(id, v);
    }

    /** 안드로이드 12 이상: 위젯 크기에 맞춰 작은/큰 모양을 저절로 골라요 */
    static RemoteViews buildResponsive(Context c) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Map<SizeF, RemoteViews> map = new HashMap<>();
            map.put(new SizeF(180f, 100f), build(c, false));
            map.put(new SizeF(180f, 190f), build(c, true));
            return new RemoteViews(map);
        }
        return build(c, false);
    }

    static RemoteViews build(Context c, boolean large) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_week);
        v.removeAllViews(R.id.cols);

        LocalDate today = LocalDate.now();
        LocalDate mon = today.minusDays(today.getDayOfWeek().getValue() - 1);
        LocalDate sun = mon.plusDays(6);
        v.setTextViewText(R.id.range, mon.getMonthValue() + "/" + mon.getDayOfMonth()
                + " ~ " + sun.getMonthValue() + "/" + sun.getDayOfMonth());
        v.setOnClickPendingIntent(R.id.root, openSchedule(c, today.toString(), 200));

        String json = c.getSharedPreferences(TodayWidget.PREFS, Context.MODE_PRIVATE)
                .getString(TodayWidget.KEY, null);
        Map<String, JSONObject> byDate = new HashMap<>();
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
                        if (d != null) byDate.put(d.optString("date"), d);
                    }
                }
            } catch (Exception ignored) {
            }
        }

        // 📱 '새 기록' 표시: 위쪽에 "● 새 기록 N건" (날짜 범위 자리), 바뀐 날짜 칸 숫자 옆에 주황 점
        TodayWidget.News news = TodayWidget.News.read(json, today);
        boolean showNews = news.count > 0 && !demo;
        v.setViewVisibility(R.id.range, showNews ? View.GONE : View.VISIBLE);
        v.setViewVisibility(R.id.news, showNews ? View.VISIBLE : View.GONE);
        if (showNews) {
            v.setTextViewText(R.id.news, "● 새 기록 " + news.count + "건");
            v.setOnClickPendingIntent(R.id.news, openSchedule(c, news.first, 300));
        }

        if (json == null || demo) {
            v.setTextViewText(R.id.total, "");
            v.setViewVisibility(R.id.cols, View.GONE);
            v.setViewVisibility(R.id.msg, View.VISIBLE);
            v.setTextViewText(R.id.msg, demo ? "앱에서 백업을 가져오면 일정이 보여요" : "룸메이드 원 앱을 한 번 열어 주세요");
            v.setTextViewText(R.id.footer, "누르면 앱이 열려요");
            return v;
        }

        int total = 0, left = 0, skip = 0;
        boolean missing = false;
        for (int i = 0; i < 7; i++) {
            LocalDate d = mon.plusDays(i);
            String ds = d.toString();
            JSONObject day = byDate.get(ds);
            boolean isToday = d.equals(today);
            boolean past = d.isBefore(today);

            RemoteViews col = new RemoteViews(c.getPackageName(), R.layout.widget_week_col);
            col.removeAllViews(R.id.stack);
            col.setTextViewText(R.id.dow, DOW[i]);
            col.setTextViewText(R.id.day, String.valueOf(d.getDayOfMonth()));
            col.setInt(R.id.col, "setBackgroundResource", isToday ? R.drawable.wk_today : R.drawable.wk_none);
            int ACCENT = c.getColor(R.color.w_accent), NAVY = c.getColor(R.color.w_navy),
                    SUB = c.getColor(R.color.w_sub), PAST = c.getColor(R.color.w_past);
            col.setTextColor(R.id.dow, isToday ? ACCENT : (i >= 5 ? NAVY : SUB));
            col.setTextColor(R.id.n, past ? PAST : NAVY);

            if (day == null) {
                missing = true;
                col.setTextViewText(R.id.n, "–");
            } else {
                JSONArray jobs = day.optJSONArray("jobs");
                int n = jobs == null ? 0 : jobs.length();
                total += n;
                skip += day.optInt("skip", 0);
                col.setTextViewText(R.id.n, n == 0 ? "·" : String.valueOf(n));
                if (n == 0) col.setTextColor(R.id.n, PAST);
                int max = large ? LARGE_MAX : SMALL_MAX;
                int shown = n > max ? max - 1 : n;   // 넘치면 마지막 자리에 "+몇"
                for (int k = 0; k < shown; k++) {
                    JSONObject j = jobs.optJSONObject(k);
                    boolean done = j != null && j.optBoolean("done", false);
                    if (!past && !done) left++;
                    RemoteViews chip = new RemoteViews(c.getPackageName(),
                            large ? R.layout.widget_week_chip : R.layout.widget_week_block);
                    chip.setInt(R.id.chip, "setBackgroundResource",
                            past ? R.drawable.wk_chip_past : (done ? R.drawable.wk_chip_done : R.drawable.wk_chip));
                    if (large) chip.setTextViewText(R.id.chip, shortRoom(j == null ? "" : j.optString("room", "")));
                    col.addView(R.id.stack, chip);
                }
                if (n > shown) {
                    for (int k = shown; k < n; k++) {
                        JSONObject j = jobs.optJSONObject(k);
                        if (!past && !(j != null && j.optBoolean("done", false))) left++;
                    }
                    RemoteViews more = new RemoteViews(c.getPackageName(), R.layout.widget_week_more);
                    more.setTextViewText(R.id.chip, "+" + (n - shown));
                    col.addView(R.id.stack, more);
                }
            }
            if (showNews && news.dates.contains(ds)) {
                // 숫자 옆에 작은 주황 점 → 이 날 기록이 바뀌었어요
                SpannableStringBuilder sb = new SpannableStringBuilder();
                sb.append(day == null ? "–" : countText(day));
                int st = sb.length();
                sb.append("●");
                sb.setSpan(new ForegroundColorSpan(c.getColor(R.color.w_accent)), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new RelativeSizeSpan(0.6f), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                col.setTextViewText(R.id.n, sb);
            }
            col.setOnClickPendingIntent(R.id.col, openSchedule(c, ds, 100 + i));
            v.addView(R.id.cols, col);
        }

        v.setTextViewText(R.id.total, total + "건");
        StringBuilder f = new StringBuilder();
        if (missing) {
            f.append("앱을 한 번 열면 빈 요일이 채워져요");
        } else {
            f.append("남은 청소 ").append(left).append("건");
            if (skip > 0) f.append(" · 청소없음 ").append(skip);
        }
        if (at > 0) {
            LocalDateTime t = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(at), ZoneId.systemDefault());
            f.append(" · ");
            if (!t.toLocalDate().equals(today)) f.append(t.getMonthValue()).append("/").append(t.getDayOfMonth()).append(" ");
            f.append(String.format("%02d:%02d 기준", t.getHour(), t.getMinute()));
        }
        v.setTextViewText(R.id.footer, f.toString());
        return v;
    }

    private static String countText(JSONObject day) {
        JSONArray jobs = day.optJSONArray("jobs");
        int n = jobs == null ? 0 : jobs.length();
        return n == 0 ? "·" : String.valueOf(n);
    }

    /** "파크나인 702호" → "702", 숫자가 없으면 앞 네 글자 */
    static String shortRoom(String room) {
        String r = room == null ? "" : room.trim();
        Matcher m = ROOM_NO.matcher(r);
        String last = null;
        while (m.find()) last = m.group(1);
        if (last != null) return last;
        if (r.isEmpty()) return "객실";
        return r.length() > 4 ? r.substring(0, 4) : r;
    }

    /** 누르면 앱이 열리고 '일정' 화면이 그 날짜로 바뀌어요 */
    static PendingIntent openSchedule(Context c, String date, int req) {
        Intent i = new Intent(c, MainActivity.class);
        i.setAction(Intent.ACTION_VIEW);
        i.setData(Uri.parse("roommade://schedule/" + date));
        i.putExtra(MainActivity.EXTRA_VIEW, "schedule");
        i.putExtra(MainActivity.EXTRA_DATE, date);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, req, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
