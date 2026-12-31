package com.roommade.one;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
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

    /** 위젯 크기를 바꾸면 줄 수를 다시 골라 그려요 */
    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle opts) {
        try {
            m.updateAppWidget(id, buildFor(c, m, id));
        } catch (Exception ignored) {
        }
    }

    static void refresh(Context c, AppWidgetManager m) {
        int[] ids = m.getAppWidgetIds(new ComponentName(c, SettleWidget.class));
        if (ids == null) return;
        for (int id : ids) m.updateAppWidget(id, buildFor(c, m, id));
    }

    /** 위젯 세로 길이로 몇 줄을 보여 줄지 골라요: 작게 2줄, 보통 3줄, 크게 3줄 + 직원별 줄 */
    static RemoteViews buildFor(Context c, AppWidgetManager m, int id) {
        int h = 110;
        try {
            Bundle o = m.getAppWidgetOptions(id);
            if (o != null && o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) > 0)
                h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0);
        } catch (Exception ignored) {
        }
        int rows = h < 180 ? 2 : 3;
        int staffRows = h >= 320 ? Math.max(1, (h - 290) / 26) : 0;
        return build(c, rows, staffRows);
    }

    private static final String[] MONTH = {"JANUARY", "FEBRUARY", "MARCH", "APRIL", "MAY", "JUNE",
            "JULY", "AUGUST", "SEPTEMBER", "OCTOBER", "NOVEMBER", "DECEMBER"};

    /**
     * v23 전자잉크 모양 (시안 4 '정산' 화면)
     *  DECEMBER · SETTLEMENT                 11:54
     *  NET                                    333만원
     *  순이익 · 수입 370만원                   ━━━━━━━──
     *  PAYABLE · 줄 돈 (직원 2명)              38만원
     *  CLEANS · 청소 · 오늘까지 59건            59건
     */
    static RemoteViews build(Context c, int rows, int staffRows) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_settle);
        TodayWidget.applyBright(c, v);
        int NAVY = c.getColor(R.color.w_navy), SUB = c.getColor(R.color.w_sub), ACCENT = c.getColor(R.color.w_accent);

        LocalDate today = LocalDate.now();
        String ym = String.format(Locale.US, "%04d-%02d", today.getYear(), today.getMonthValue());
        v.setTextViewText(R.id.stop, MONTH[today.getMonthValue() - 1] + " · SETTLEMENT");
        v.setTextViewText(R.id.range, "");
        v.setViewVisibility(R.id.news, View.GONE);
        v.setOnClickPendingIntent(R.id.root, openSettlement(c));
        v.removeAllViews(R.id.staff);
        v.setViewVisibility(R.id.staff, View.GONE);
        v.setViewVisibility(R.id.row2, rows >= 2 ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.row3, rows >= 3 ? View.VISIBLE : View.GONE);
        for (int[] r : new int[][]{{R.id.v1, R.id.bar1}, {R.id.v2, R.id.bar2}, {R.id.v3, R.id.bar3}}) {
            v.setTextColor(r[0], NAVY);
            v.setProgressBar(r[1], 100, 0, false);
        }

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
        if (at > 0) {
            LocalDateTime t = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(at), ZoneId.systemDefault());
            v.setTextViewText(R.id.range, String.format(Locale.US, "● %02d:%02d", t.getHour(), t.getMinute()));
        }

        // 자료가 없거나, 예시 자료이거나, 지난달 자료일 때
        String why = null;
        if (o == null) why = "룸메이드 원 앱을 한 번 열어 주세요";
        else if (demo) why = "앱에서 백업을 가져오면 정산이 보여요";
        else if (mo == null) why = "앱을 한 번 열면 정산이 채워져요";
        else if (!ym.equals(mo.optString("ym"))) why = "새 달이 시작됐어요. 앱을 한 번 열어 주세요";
        if (why != null) {
            setRow(v, 1, "NET", why, "–", 0);
            v.setViewVisibility(R.id.row2, View.GONE);
            v.setViewVisibility(R.id.row3, View.GONE);
            v.setTextViewText(R.id.footer, "누르면 앱이 열려요");
            return v;
        }

        int clean = mo.optInt("clean", 0), done = mo.optInt("cleanDone", 0);
        int cleanPct = clean > 0 ? Math.round(done * 100f / clean) : 0;
        boolean money = mo.optBoolean("money", false);
        if (!money) {
            // 관리자 화면이 아닐 때는 금액을 넘기지 않아요
            setRow(v, 1, "CLEANS", "청소 · 오늘까지 " + done + "건", big(clean + "건", 2), cleanPct);
            setRow(v, 2, "MONEY", "금액은 관리자 화면에서만 보여요", "", 0);
            v.setViewVisibility(R.id.row3, View.GONE);
            v.setTextViewText(R.id.footer, stamp(at, today, false));
            return v;
        }

        long income = mo.optLong("income", 0), expense = mo.optLong("expense", mo.optLong("labor", 0));
        long labor = mo.optLong("labor", 0), unpaid = mo.optLong("unpaid", 0);
        long net = mo.optLong("net", income - expense);
        int netPct = income > 0 ? (int) Math.max(0, Math.min(100, Math.round(net * 100.0 / income))) : 0;
        setRow(v, 1, "NET", "순이익 · 수입 " + manText(income), man(net), netPct);
        if (net < 0) v.setTextColor(R.id.v1, ACCENT);

        JSONArray staff = mo.optJSONArray("staff");
        int owe = 0;
        if (staff != null) for (int i = 0; i < staff.length(); i++) {
            JSONObject s = staff.optJSONObject(i);
            if (s != null && s.optLong("unpaid", 0) > 0) owe++;
        }
        String payName = labor == 0 ? "줄 돈 · 기록 없음" : (unpaid > 0 ? "줄 돈 (직원 " + owe + "명)" : "줄 돈 · 모두 지급");
        int payPct = expense > 0 ? (int) Math.max(0, Math.min(100, Math.round(unpaid * 100.0 / expense))) : 0;
        setRow(v, 2, "PAYABLE", payName, man(unpaid), payPct);
        if (unpaid > 0) v.setTextColor(R.id.v2, ACCENT);
        setRow(v, 3, "CLEANS", "청소 · 오늘까지 " + done + "건", big(clean + "건", 1), cleanPct);

        boolean anyUnpaid = false;
        if (staffRows > 0 && staff != null && staff.length() > 0) {
            v.setViewVisibility(R.id.staff, View.VISIBLE);
            int n = staff.length();
            int shown = n > staffRows ? staffRows - 1 : n;   // 넘치면 마지막 줄에 "외 몇 명"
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

    private static final int[][] ROW_IDS = {
            {R.id.lb1, R.id.nm1, R.id.v1, R.id.bar1},
            {R.id.lb2, R.id.nm2, R.id.v2, R.id.bar2},
            {R.id.lb3, R.id.nm3, R.id.v3, R.id.bar3}};

    private static void setRow(RemoteViews v, int row, String label, String name, CharSequence value, int pct) {
        int[] id = ROW_IDS[row - 1];
        v.setTextViewText(id[0], label);
        v.setTextViewText(id[1], name);
        v.setTextViewText(id[2], value);
        v.setProgressBar(id[3], 100, Math.max(0, Math.min(100, pct)), false);
    }

    /** 3327389 → "333만원" (뒤 글자는 작게) */
    static CharSequence man(long won) {
        long a = Math.abs(won);
        String sign = won < 0 ? "-" : "";
        if (a < 10000) return big(sign + String.format(Locale.KOREA, "%,d", a) + "원", 1);
        return big(sign + String.format(Locale.KOREA, "%,d", Math.round(a / 10000.0)) + "만원", 2);
    }

    static String manText(long won) {
        long a = Math.abs(won);
        if (a < 10000) return String.format(Locale.KOREA, "%,d원", won);
        return (won < 0 ? "-" : "") + String.format(Locale.KOREA, "%,d만원", Math.round(a / 10000.0));
    }

    /** 끝의 단위 글자(건·원·만원)를 작게 */
    private static CharSequence big(String s, int unitLen) {
        SpannableStringBuilder b = new SpannableStringBuilder(s);
        int st = Math.max(0, s.length() - unitLen);
        b.setSpan(new RelativeSizeSpan(0.42f), st, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return b;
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
