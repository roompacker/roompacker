package com.roommade.one;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 홈 화면 '이번 달 정산' 위젯.
 * 앱 화면(html)이 저장할 때 이번 달 청소 건수와 직원별 인건비를 계산해서 넘겨줘요.
 * 계산은 앱의 정산 → 📅 월별 화면과 같은 규칙이라 숫자가 같아요.
 * 가운데 큰 숫자는 이번 달 순이익(수입 - 지출)이고, 바로 아래 줄에 수입과 지출이 보여요.
 * 순이익이 마이너스면 주황색이에요.
 * 작게 두면 순이익·청소 건수·아직 안 준 돈, 세로로 크게 키우면 직원별 인건비 줄이 보여요.
 * 누르면 앱의 정산 → 📅 월별 화면(이번 달)이 열려요.
 */
public class SettleWidget extends AppWidgetProvider {

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        TodayWidget.refreshAll(c);   // 세 위젯을 함께 새로 그리고 자정 알람도 걸어요
    }

    @Override
    public void onEnabled(Context c) {
        TodayWidget.refreshAll(c);
    }

    static void refresh(Context c, AppWidgetManager m) {
        int[] ids = m.getAppWidgetIds(new ComponentName(c, SettleWidget.class));
        if (ids == null || ids.length == 0) return;
        RemoteViews v = buildResponsive(c);
        for (int id : ids) m.updateAppWidget(id, v);
    }

    /** 안드로이드 12 이상: 위젯 높이에 맞춰 직원 줄 수를 저절로 골라요 */
    static RemoteViews buildResponsive(Context c) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Map<SizeF, RemoteViews> map = new HashMap<>();
            map.put(new SizeF(150f, 100f), build(c, 0));
            map.put(new SizeF(150f, 220f), build(c, 4));
            map.put(new SizeF(150f, 290f), build(c, 8));
            return new RemoteViews(map);
        }
        return build(c, 0);
    }

    /** rows = 직원을 몇 줄까지 보여줄지 (0이면 작은 모양) */
    static RemoteViews build(Context c, int rows) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_settle);
        int NAVY = c.getColor(R.color.w_navy), SUB = c.getColor(R.color.w_sub), ACCENT = c.getColor(R.color.w_accent);

        LocalDate today = LocalDate.now();
        String ym = String.format(Locale.US, "%04d-%02d", today.getYear(), today.getMonthValue());
        int last = today.lengthOfMonth();
        v.setTextViewText(R.id.range, today.getMonthValue() + "월 1일 ~ " + last + "일");
        v.setOnClickPendingIntent(R.id.root, openSettlement(c));
        v.removeAllViews(R.id.staff);
        v.setViewVisibility(R.id.staff, View.GONE);
        v.setViewVisibility(R.id.spacer, View.VISIBLE);
        v.setViewVisibility(R.id.line2, View.VISIBLE);
        v.setTextColor(R.id.line2, ACCENT);
        v.setViewVisibility(R.id.sub, View.GONE);
        v.setTextColor(R.id.big, NAVY);

        String json = c.getSharedPreferences(TodayWidget.PREFS, Context.MODE_PRIVATE)
                .getString(TodayWidget.KEY, null);
        JSONObject o = null, mo = null;
        if (json != null) {
            try {
                o = new JSONObject(json);
                mo = o.optJSONObject("month");
            } catch (Exception ignored) {
            }
        }
        long at = o == null ? 0 : o.optLong("at", 0);
        boolean demo = o != null && o.optBoolean("demo", false);

        // 자료가 없거나, 예시 자료이거나, 지난달 자료일 때
        String why = null;
        if (o == null) why = "룸메이드 원 앱을 한 번 열어 주세요";
        else if (demo) why = "앱에서 백업을 가져오면 정산이 보여요";
        else if (mo == null) why = "앱을 한 번 열면 정산이 채워져요";
        else if (!ym.equals(mo.optString("ym"))) why = "새 달이 시작됐어요. 앱을 한 번 열어 주세요";
        if (why != null) {
            v.setTextViewText(R.id.label, "순이익");
            v.setTextViewText(R.id.big, "–");
            v.setTextViewText(R.id.line1, why);
            v.setTextColor(R.id.line1, SUB);
            v.setViewVisibility(R.id.line2, View.GONE);
            v.setTextViewText(R.id.footer, "누르면 앱이 열려요");
            return v;
        }

        int clean = mo.optInt("clean", 0), done = mo.optInt("cleanDone", 0);
        StringBuilder l1 = new StringBuilder("청소 ").append(clean).append("건");
        if (clean > 0) {
            l1.append(" · 오늘까지 ").append(done).append("건");
            if (clean > done) l1.append(" · 남은 ").append(clean - done).append("건");
        }
        v.setTextViewText(R.id.line1, l1.toString());
        v.setTextColor(R.id.line1, NAVY);

        boolean money = mo.optBoolean("money", false);
        if (!money) {
            // 관리자 화면이 아닐 때는 금액을 넘기지 않아요
            v.setTextViewText(R.id.label, "청소");
            v.setTextViewText(R.id.big, clean + "건");
            v.setTextViewText(R.id.line2, "금액은 관리자 화면에서만 보여요");
            v.setTextColor(R.id.line2, SUB);
            v.setTextViewText(R.id.footer, stamp(at, today, false));
            return v;
        }

        long labor = mo.optLong("labor", 0), unpaid = mo.optLong("unpaid", 0);
        if (mo.has("net")) {
            // 순이익 = 수입 - 지출 (월별 화면 맨 위 '순익' 칸과 같은 숫자)
            long net = mo.optLong("net", 0);
            v.setTextViewText(R.id.label, "순이익");
            v.setTextViewText(R.id.big, won(net));
            v.setTextColor(R.id.big, net < 0 ? ACCENT : NAVY);
            v.setViewVisibility(R.id.sub, View.VISIBLE);
            v.setTextViewText(R.id.sub, "수입 " + won(mo.optLong("income", 0))
                    + " · 지출 " + won(mo.optLong("expense", labor)));
        } else {
            // 앱 화면이 아직 옛 버전이면 예전처럼 인건비를 보여요
            v.setTextViewText(R.id.label, "인건비");
            v.setTextViewText(R.id.big, won(labor));
        }
        if (labor == 0) {
            v.setTextViewText(R.id.line2, "이번 달 인건비 기록이 아직 없어요");
            v.setTextColor(R.id.line2, SUB);
        } else if (unpaid > 0) {
            v.setTextViewText(R.id.line2, "아직 안 준 돈 " + won(unpaid));
        } else {
            v.setTextViewText(R.id.line2, "모두 지급했어요");
            v.setTextColor(R.id.line2, SUB);
        }

        JSONArray staff = mo.optJSONArray("staff");
        boolean anyUnpaid = false;
        if (rows > 0 && staff != null && staff.length() > 0) {
            v.setViewVisibility(R.id.spacer, View.GONE);
            v.setViewVisibility(R.id.staff, View.VISIBLE);
            int n = staff.length();
            int shown = n > rows ? rows - 1 : n;   // 넘치면 마지막 줄에 "외 몇 명"
            for (int i = 0; i < shown; i++) {
                JSONObject s = staff.optJSONObject(i);
                if (s == null) continue;
                long su = s.optLong("unpaid", 0);
                if (su > 0) anyUnpaid = true;
                RemoteViews r = new RemoteViews(c.getPackageName(), R.layout.widget_settle_row);
                r.setTextViewText(R.id.name, s.optString("name", "직원"));
                r.setTextViewText(R.id.cnt, s.optInt("n", 0) + "건");
                r.setTextViewText(R.id.amt, won(s.optLong("amount", 0)));
                r.setTextColor(R.id.amt, su > 0 ? ACCENT : NAVY);
                v.addView(R.id.staff, r);
            }
            if (n > shown) {
                long rest = 0;
                int restN = 0;
                for (int i = shown; i < n; i++) {
                    JSONObject s = staff.optJSONObject(i);
                    if (s == null) continue;
                    rest += s.optLong("amount", 0);
                    restN += s.optInt("n", 0);
                    if (s.optLong("unpaid", 0) > 0) anyUnpaid = true;
                }
                RemoteViews r = new RemoteViews(c.getPackageName(), R.layout.widget_settle_row);
                r.setTextViewText(R.id.name, "외 " + (n - shown) + "명");
                r.setTextColor(R.id.name, SUB);
                r.setTextViewText(R.id.cnt, restN + "건");
                r.setTextViewText(R.id.amt, won(rest));
                r.setTextColor(R.id.amt, SUB);
                v.addView(R.id.staff, r);
            }
        }
        v.setTextViewText(R.id.footer, stamp(at, today, anyUnpaid));
        return v;
    }

    /** 1234000 → "1,234,000원" */
    static String won(long n) {
        return String.format(Locale.KOREA, "%,d원", n);
    }

    /** "주황 = 미지급 남음 · 18:20 기준" */
    private static String stamp(long at, LocalDate today, boolean legend) {
        StringBuilder f = new StringBuilder();
        if (legend) f.append("주황 금액 = 미지급 남음");
        if (at > 0) {
            LocalDateTime t = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(at), ZoneId.systemDefault());
            if (f.length() > 0) f.append(" · ");
            if (!t.toLocalDate().equals(today)) f.append(t.getMonthValue()).append("/").append(t.getDayOfMonth()).append(" ");
            f.append(String.format(Locale.US, "%02d:%02d 기준", t.getHour(), t.getMinute()));
        }
        if (f.length() == 0) f.append("누르면 월별 정산이 열려요");
        return f.toString();
    }

    /** 누르면 앱이 열리고 정산 → 📅 월별 화면(이번 달)으로 바뀌어요 */
    static PendingIntent openSettlement(Context c) {
        Intent i = new Intent(c, MainActivity.class);
        i.setAction(Intent.ACTION_VIEW);
        i.setData(Uri.parse("roommade://settlement/month"));
        i.putExtra(MainActivity.EXTRA_VIEW, "settlement");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, 300, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
