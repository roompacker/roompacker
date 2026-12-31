package com.roommade.one;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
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
    static final String ACTION_BRIGHT = "com.roommade.one.WIDGET_BRIGHT";
    static final String KEY_BRIGHT = "w_bright";
    /** v23 위젯 바탕 밝기 4단계 (☀ 버튼을 누를 때마다 다음 단계로) */
    private static final int[] BG = {R.drawable.eink_bg_0, R.drawable.eink_bg_1, R.drawable.eink_bg_2, R.drawable.eink_bg_3};
    private static final int[] BG_COLOR = {R.color.w_bg0, R.color.w_bg1, R.color.w_bg2, R.color.w_bg3};
    private static final String[] BRIGHT_NAME = {"차분", "기본", "밝게", "환하게"};

    static final int TALL_DP = 200;   // 이보다 세로가 길면 큰 모양 (시안 4 그대로)
    private static final int[] SLOT = {R.id.s1, R.id.s2, R.id.s3, R.id.s4, R.id.s5};
    private static final int[] SLOT_T = {R.id.t1, R.id.t2, R.id.t3, R.id.t4, R.id.t5};
    private static final int[] SLOT_R = {R.id.r1, R.id.r2, R.id.r3, R.id.r4, R.id.r5};
    private static final int[] SLOT_B = {R.id.b1, R.id.b2, R.id.b3, R.id.b4, R.id.b5};
    /** 📱 v23.4 시간 칸마다 셋팅 한 줄 (당일입실 인원·준비물 / 내일 입실 / N일 여유 / 공실) */
    private static final int[] SLOT_X = {R.id.x1, R.id.x2, R.id.x3, R.id.x4, R.id.x5};
    private static final String[] EDOW = {"MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"};
    private static final String[] DOW = {"월", "화", "수", "목", "금", "토", "일"};
    private static final int NAVY = 0xFF1E1F21;   // v23 전자잉크 잉크색
    private static final int SUB = 0xFF5E6064;
    private static final int ACCENT = 0xFFB84E17;
    private static final int RED = 0xFFB83A2B;
    private static final int PAST = 0xFF9A9B98;

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) m.updateAppWidget(id, build(c, isTall(m, id, TALL_DP)));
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

    /** 위젯 크기를 바꾸면 작은/큰 모양을 다시 골라 그려요 */
    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle opts) {
        try {
            m.updateAppWidget(id, build(c, isTall(m, id, TALL_DP)));
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onEnabled(Context c) {
        refreshAll(c);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        super.onReceive(c, intent);
        if (ACTION_REFRESH.equals(intent.getAction())) refreshAll(c);
        if (ACTION_BRIGHT.equals(intent.getAction())) {
            // ☀ 버튼: 세 위젯의 바탕 밝기를 한 단계씩 바꿔요 (환하게 다음은 다시 차분)
            int b = (bright(c) + 1) % BG.length;
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_BRIGHT, b).apply();
            refreshAll(c);
        }
    }

    /** '오늘 청소'·'이번 주 청소'·'이번 달 정산' 위젯을 함께 새로 그려요 */
    static void refreshAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, TodayWidget.class));
        if (ids != null) {
            for (int id : ids) m.updateAppWidget(id, build(c, isTall(m, id, TALL_DP)));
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

    /** 위젯의 세로 길이(dp)가 기준보다 큰지 — 폰을 세워 쓸 때 높이 */
    static boolean isTall(AppWidgetManager m, int id, int dp) {
        try {
            Bundle o = m.getAppWidgetOptions(id);
            return o != null && o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) >= dp;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * v23 전자잉크 모양 (시안 4 '오늘' 화면)
     *  ROOMMADE · THU 31                2/5 DONE
     *  5건                               (침대 그림)
     *  오늘 청소
     *  퇴실 5 · 당일 입실 2 · 다음 11:00
     *  ─────────────────────────────
     *  10:00   NOW    11:00   IN 15:00   ...
     *  807     1203   2105    펜트A
     *  ━━━     ━━──   •───    •───
     */
    static RemoteViews build(Context c, boolean large) {
        RemoteViews v = new RemoteViews(c.getPackageName(), large ? R.layout.widget_today : R.layout.widget_today_small);
        applyBright(c, v);
        int nSlots = large ? 5 : 3;

        LocalDate today = LocalDate.now();
        String todayStr = today.toString();                 // 2026-12-17
        String tomorrowStr = today.plusDays(1).toString();
        v.setTextViewText(R.id.date, "ROOMMADE · " + EDOW[today.getDayOfWeek().getValue() - 1] + " " + today.getDayOfMonth());
        v.setTextViewText(R.id.done, "");
        for (int i = 0; i < nSlots; i++) v.setViewVisibility(SLOT[i], View.INVISIBLE);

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
            v.setTextViewText(R.id.news, "● 새 기록 " + news.count);
            v.setViewVisibility(R.id.news, View.VISIBLE);
            v.setOnClickPendingIntent(R.id.news, WeekWidget.openSchedule(c, news.first, 300));
        } else {
            v.setViewVisibility(R.id.news, View.GONE);
        }

        if (json == null || demo) {
            v.setTextViewText(R.id.count, "–");
            v.setTextViewText(R.id.capsub, demo ? "앱에서 백업을 가져오면 일정이 보여요" : "룸메이드 원 앱을 한 번 열어 주세요");
            v.setTextViewText(R.id.footer, "누르면 앱이 열려요");
        } else if (day == null) {
            v.setTextViewText(R.id.count, "–");
            v.setTextViewText(R.id.capsub, "앱을 한 번 열면 일정이 새로 고쳐져요");
            v.setTextViewText(R.id.footer, footer(next, 0, at));
        } else {
            // 📱 v23.4 안 끝난 당일입실 객실이 맨 앞 칸으로 (입실 시간 이른 순), 나머지는 앱 순서 그대로
            List<JSONObject> jobs = urgentFirst(day.optJSONArray("jobs"));
            int n = jobs.size(), doneN = 0, same = 0, freshN = 0, nowIdx = -1;
            Set<String> fresh = SameInAlert.alerted(c, todayStr);
            for (int i = 0; i < n; i++) {
                JSONObject j = jobs.get(i);
                boolean dn = j.optBoolean("done", false);
                if (dn) doneN++;
                else if (nowIdx < 0) nowIdx = i;
                if (j.optBoolean("sameIn", false)) {
                    same++;
                    if (!dn && fresh.contains(SameInAlert.key(j))) freshN++;
                }
            }
            v.setTextViewText(R.id.count, bigCount(n));
            v.setTextViewText(R.id.done, n == 0 ? "" : doneN + "/" + n + " DONE");

            // 퇴실 5 · 당일 입실 2 · 다음 11:00
            SpannableStringBuilder cap = new SpannableStringBuilder();
            if (n == 0) {
                append(cap, "오늘은 청소가 없어요", SUB, false);
            } else {
                append(cap, "퇴실 " + n, SUB, false);
                if (same > 0) append(cap, " · 당일 입실 " + same, RED, true);
                if (nowIdx >= 0) {
                    String t = jobs.get(nowIdx).optString("outTime", "");
                    if (!t.isEmpty()) append(cap, " · 다음 " + t, SUB, false);
                } else {
                    append(cap, " · 모두 끝", SUB, false);
                }
                if (freshN > 0) append(cap, " · 🔔 새로 잡힘 " + freshN, RED, true);
            }
            v.setTextViewText(R.id.capsub, cap);

            // 시간 칸: 끝난 것 하나 + 지금 할 것부터 보여 줘요
            int start = 0;
            if (n > nSlots) {
                int from = nowIdx < 0 ? n - nSlots : Math.max(0, nowIdx - 1);
                start = Math.min(from, n - nSlots);
            }
            for (int k = 0; k < nSlots && start + k < n; k++) {
                int i = start + k;
                JSONObject j = jobs.get(i);
                boolean dn = j.optBoolean("done", false);
                boolean sameIn = j.optBoolean("sameIn", false);
                String out = j.optString("outTime", "");
                String label;
                int lc = SUB;
                if (i == nowIdx) {
                    label = "NOW";
                    lc = NAVY;
                } else if (sameIn && !dn) {
                    String it = j.optString("inTime", "");
                    label = "IN " + (it.isEmpty() ? "16:00" : it);
                    lc = RED;
                } else if (dn) {
                    label = out.isEmpty() ? "DONE" : out;
                    lc = PAST;
                } else {
                    label = out.isEmpty() ? "NEXT" : out;
                }
                if (i == nowIdx && sameIn) {
                    String it = j.optString("inTime", "");
                    label = "NOW · IN " + (it.isEmpty() ? "16:00" : it);
                    lc = RED;
                }
                v.setViewVisibility(SLOT[k], View.VISIBLE);
                v.setTextViewText(SLOT_T[k], label);
                v.setTextColor(SLOT_T[k], lc);
                v.setTextViewText(SLOT_R[k], WeekWidget.shortRoom(j.optString("room", "객실")));
                v.setTextColor(SLOT_R[k], dn ? PAST : NAVY);
                v.setTextViewText(SLOT_X[k], shortSet(j));
                v.setTextColor(SLOT_X[k], dn ? PAST : ((sameIn && !dn) ? RED : SUB));
                v.setImageViewResource(SLOT_B[k], dn ? R.drawable.slot_done
                        : (i == nowIdx ? R.drawable.slot_now : R.drawable.slot_next));
            }
            String f = footer(next, day.optInt("skip", 0), at);
            if (n > nSlots) f = "외 " + (n - nSlots) + "건 · " + f;
            v.setTextViewText(R.id.footer, f);
        }

        Intent open = new Intent(c, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        v.setOnClickPendingIntent(R.id.root, pi);
        return v;
    }

    /** 지금 밝기 단계 (0 차분 · 1 기본 · 2 밝게 · 3 환하게) */
    static int bright(Context c) {
        int b = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_BRIGHT, 1);
        return b < 0 || b >= BG.length ? 1 : b;
    }

    /** 지금 밝기의 바탕색 (그래프 점 속 색에 써요) */
    static int brightColor(Context c) {
        return c.getColor(BG_COLOR[bright(c)]);
    }

    /** 위젯 바탕을 지금 밝기로 칠하고, ☀ 버튼을 누르면 다음 단계로 바뀌게 해요 */
    static void applyBright(Context c, RemoteViews v) {
        int b = bright(c);
        v.setInt(android.R.id.background, "setBackgroundResource", BG[b]);
        v.setTextViewText(R.id.bright, "☀ " + BRIGHT_NAME[b]);
        Intent i = new Intent(c, TodayWidget.class).setAction(ACTION_BRIGHT);
        v.setOnClickPendingIntent(R.id.bright, PendingIntent.getBroadcast(c, 9, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    }

    /** v23 전자잉크: 큰 숫자는 가늘게, 뒤의 '건'은 작게 */
    private static CharSequence bigCount(int n) {
        SpannableStringBuilder b = new SpannableStringBuilder(n + "건");
        int st = String.valueOf(n).length();
        b.setSpan(new RelativeSizeSpan(0.36f), st, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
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

    /**
     * 📱 v23.4 시간 칸에 들어갈 짧은 셋팅 줄.
     *  당일입실 → "4명 · 🛒 수건2, 토퍼1" (적어 둔 게 없으면 "당일 셋팅")
     *  내일 입실 → "내일 입실" (준비물이 있으면 함께), 여유 있으면 "3일 여유", 없으면 "공실"
     *  리뷰용·노쇼 → "셋팅 없음"
     */
    static String shortSet(JSONObject j) {
        String k = j.optString("nx", "");
        String set = j.optString("set", "");
        int gap = j.optInt("gap", -1);
        if (k.isEmpty()) return j.optBoolean("sameIn", false) ? "당일 셋팅" : "";
        if ("review".equals(k) || "noshow".equals(k)) return "셋팅 없음";
        if ("none".equals(k)) return "공실";
        String guests = "", sup = "";
        for (String p : set.split(" · ")) {
            String t = p.trim();
            if (t.startsWith("🛒")) sup = t;
            else if (t.matches("\\d+명.*")) guests = t.replaceAll("\\s*\\(.*\\)", "");
        }
        if ("same".equals(k)) {
            String r = guests;
            if (!sup.isEmpty()) r = r.isEmpty() ? sup : r + " · " + sup;
            return r.isEmpty() ? "당일 셋팅" : r;
        }
        if (gap == 1) return sup.isEmpty() ? "내일 입실" : "내일 · " + sup;
        if (gap > 1) return gap + "일 여유";
        return "";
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
