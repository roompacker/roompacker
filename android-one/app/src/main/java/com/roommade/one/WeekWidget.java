package com.roommade.one;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Bundle;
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
 * 홈 화면 '이번 주 청소' 위젯 (v23 전자잉크, 시안 4 '이번 주' 화면).
 * 요일별 청소 건수를 선 그래프로 보여 줘요: 실선 = 이번 주, 점선 = 다음 주, 주황 점 = 오늘.
 * 세로로 크게 키우면 '이번 주 청소' 제목과 범례가 함께 보여요.
 * 자료는 '오늘 청소' 위젯과 같은 곳(앱이 넘겨준 14일치)에서 읽어요.
 * 칸을 누르면 앱의 '일정' 화면이 그 날짜로 열려요.
 */
public class WeekWidget extends AppWidgetProvider {

    private static final String[] DOW = {"월", "화", "수", "목", "금", "토", "일"};
    private static final Pattern ROOM_NO = Pattern.compile("(\\d{3,4})");

    private static final int[] DAYS = {R.id.d1, R.id.d2, R.id.d3, R.id.d4, R.id.d5, R.id.d6, R.id.d7};
    static final int TALL_DP = 190;   // 이보다 세로가 길면 제목·범례가 있는 큰 모양

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        TodayWidget.refreshAll(c);   // 세 위젯을 함께 새로 그리고 자정 알람도 걸어요
    }

    @Override
    public void onEnabled(Context c) {
        TodayWidget.refreshAll(c);
    }

    /** 위젯 크기를 바꾸면 그래프를 그 크기에 맞춰 다시 그려요 */
    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle opts) {
        try {
            m.updateAppWidget(id, buildFor(c, m, id));
        } catch (Exception ignored) {
        }
    }

    static void refresh(Context c, AppWidgetManager m) {
        int[] ids = m.getAppWidgetIds(new ComponentName(c, WeekWidget.class));
        if (ids == null) return;
        for (int id : ids) m.updateAppWidget(id, buildFor(c, m, id));
    }

    /** 위젯 하나의 실제 크기(dp)를 읽어서 그려요 (폰을 세워 쓸 때: 가로 = 최소 폭, 세로 = 최대 높이) */
    static RemoteViews buildFor(Context c, AppWidgetManager m, int id) {
        int w = 250, h = 110;
        try {
            Bundle o = m.getAppWidgetOptions(id);
            if (o != null) {
                int ow = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
                int oh = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0);
                if (ow > 0) w = ow;
                if (oh > 0) h = oh;
            }
        } catch (Exception ignored) {
        }
        return build(c, w, h);
    }

    /**
     * v23 전자잉크 모양 (시안 4 '이번 주' 화면)
     *  ROOMMADE · THIS WEEK          19건
     *  이번 주 청소                (큰 모양만)
     *  요일별 청소 선 그래프 — 실선 = 이번 주, 점선 = 다음 주, 주황 점 = 오늘
     *  월 화 수 (목) 금 토 일       ← 요일을 누르면 그 날 일정이 열려요
     */
    static RemoteViews build(Context c, int wDp, int hDp) {
        boolean large = hDp >= TALL_DP;
        RemoteViews v = new RemoteViews(c.getPackageName(), large ? R.layout.widget_week : R.layout.widget_week_small);
        TodayWidget.applyBright(c, v);

        LocalDate today = LocalDate.now();
        LocalDate mon = today.minusDays(today.getDayOfWeek().getValue() - 1);
        int todayIdx = today.getDayOfWeek().getValue() - 1;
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

        // 📱 '새 기록' 표시
        TodayWidget.News news = TodayWidget.News.read(json, today);
        boolean showNews = news.count > 0 && !demo;
        v.setViewVisibility(R.id.news, showNews ? View.VISIBLE : View.GONE);
        if (showNews) {
            v.setTextViewText(R.id.news, "● 새 기록 " + news.count);
            v.setOnClickPendingIntent(R.id.news, openSchedule(c, news.first, 300));
        }

        // 요일 칸 (오늘 = 주황 알약)
        for (int i = 0; i < 7; i++) {
            String ds = mon.plusDays(i).toString();
            v.setTextViewText(DAYS[i], DOW[i]);
            boolean t = i == todayIdx;
            v.setInt(DAYS[i], "setBackgroundResource", t ? R.drawable.day_today : R.drawable.day_none);
            v.setTextColor(DAYS[i], t ? 0xFFFFFFFF : c.getColor(R.color.w_sub));
            v.setOnClickPendingIntent(DAYS[i], openSchedule(c, ds, 100 + i));
        }

        int[] cur = new int[7], nxt = new int[7];
        int total = 0, left = 0, skip = 0;
        boolean missing = false;
        for (int i = 0; i < 7; i++) {
            JSONObject d = byDate.get(mon.plusDays(i).toString());
            JSONObject d2 = byDate.get(mon.plusDays(7 + i).toString());
            if (d == null) {
                missing = true;
                cur[i] = 0;
            } else {
                JSONArray jobs = d.optJSONArray("jobs");
                int n = jobs == null ? 0 : jobs.length();
                cur[i] = n;
                total += n;
                skip += d.optInt("skip", 0);
                if (!mon.plusDays(i).isBefore(today) && jobs != null) {
                    for (int k = 0; k < n; k++) {
                        JSONObject j = jobs.optJSONObject(k);
                        if (j != null && !j.optBoolean("done", false)) left++;
                    }
                }
            }
            JSONArray j2 = d2 == null ? null : d2.optJSONArray("jobs");
            nxt[i] = j2 == null ? 0 : j2.length();
        }

        if (json == null || demo) {
            v.setTextViewText(R.id.total, "");
            v.setTextViewText(R.id.footer, demo ? "앱에서 백업을 가져오면 일정이 보여요" : "룸메이드 원 앱을 한 번 열어 주세요");
            return v;
        }

        v.setTextViewText(R.id.total, total + "건");
        // 그래프가 들어갈 자리 크기 (dp): 위젯 크기에서 글자 줄들을 빼요
        int chartW = Math.max(120, wDp - 36);
        int chartH = Math.max(36, hDp - (large ? 150 : 84));
        try {
            v.setImageViewBitmap(R.id.chart, chart(c, cur, nxt, todayIdx, chartW, chartH));
        } catch (Exception ignored) {
        }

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

    /** 요일별 청소 건수 선 그래프 그림 (시안 4와 같은 모양) */
    static Bitmap chart(Context c, int[] cur, int[] nxt, int todayIdx, int wDp, int hDp) {
        float s = Math.min(c.getResources().getDisplayMetrics().density, 2.5f);
        int W = Math.round(wDp * s), H = Math.round(hDp * s);
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        int INK = c.getColor(R.color.w_navy), SUBC = c.getColor(R.color.w_sub),
                RULE = c.getColor(R.color.w_line), ORG = c.getColor(R.color.w_orange), BG = TodayWidget.brightColor(c);
        int max = 1;
        for (int i = 0; i < 7; i++) max = Math.max(max, Math.max(cur[i], nxt[i]));
        float padX = 14 * s, top = 20 * s, bottom = 8 * s;
        float plotH = Math.max(1, H - top - bottom);

        Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
        grid.setColor(RULE);
        grid.setStrokeWidth(Math.max(1, s * 0.8f));
        for (int g = 0; g < 3; g++) {
            float y = top + plotH * g / 2f;
            cv.drawLine(4 * s, y, W - 4 * s, y, grid);
        }

        float[] xs = new float[7], yc = new float[7], yn = new float[7];
        for (int i = 0; i < 7; i++) {
            xs[i] = padX + (W - 2 * padX) * i / 6f;
            yc[i] = top + plotH - plotH * cur[i] / (float) max;
            yn[i] = top + plotH - plotH * nxt[i] / (float) max;
        }

        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setStyle(Paint.Style.STROKE);
        dot.setColor(SUBC);
        dot.setStrokeWidth(2 * s);
        dot.setStrokeCap(Paint.Cap.ROUND);
        dot.setPathEffect(new DashPathEffect(new float[]{0.5f * s, 5 * s}, 0));
        cv.drawPath(smooth(xs, yn), dot);

        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setStyle(Paint.Style.STROKE);
        line.setColor(INK);
        line.setStrokeWidth(2.4f * s);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        cv.drawPath(smooth(xs, yc), line);

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2 * s);
        Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        txt.setColor(INK);
        txt.setTextSize(12 * s);
        txt.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < 7; i++) {
            boolean t = i == todayIdx;
            float r = (t ? 6f : 4.5f) * s;
            fill.setColor(t ? ORG : BG);
            ring.setColor(t ? ORG : INK);
            cv.drawCircle(xs[i], yc[i], r, fill);
            cv.drawCircle(xs[i], yc[i], r, ring);
            cv.drawText(String.valueOf(cur[i]), xs[i], yc[i] - r - 4 * s, txt);
        }
        return b;
    }

    /** 점들을 부드러운 곡선으로 잇기 (시안 4 그래프와 같은 방식) */
    private static Path smooth(float[] xs, float[] ys) {
        Path p = new Path();
        p.moveTo(xs[0], ys[0]);
        for (int i = 1; i < xs.length; i++) {
            float cx = (xs[i - 1] + xs[i]) / 2f;
            p.cubicTo(cx, ys[i - 1], cx, ys[i], xs[i], ys[i]);
        }
        return p;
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
