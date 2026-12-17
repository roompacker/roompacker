package com.roommade.one;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 🔔 갑자기 잡힌 '당일입실' 알림.
 *
 * 앱을 닫아 둔 사이 자동 새로 고침(BgSyncJob)이 에어비앤비 예약을 읽어 왔을 때,
 * 오늘 청소하는 객실 중 '당일입실'이 아니던 객실이 새로 '당일입실'이 되면 휴대폰 알림을 울려요.
 *
 *  · 비교 기준 = 바로 전에 위젯에 저장돼 있던 자료 (앱을 열어 고친 것도 포함)
 *    → 사장님이 앱에서 직접 넣은 당일입실은 울리지 않아요.
 *  · 같은 날 같은 객실은 한 번만 울려요.
 *  · 밤 10시 ~ 아침 7시에는 소리 없이 알림만 남겨요. (위젯에는 그대로 빨간 표시)
 *  · 울린 객실은 오늘 하루 위젯 줄에 '🔔 새로 잡힘'으로 보여요.
 */
final class SameInAlert {

    static final String CH_LOUD = "same_in";        // 소리 나는 알림
    static final String CH_QUIET = "same_in_night"; // 밤에는 조용히
    static final String KEY_ALERTED = "same_in_alerted";   // "2026-12-17\n객실|지점\n객실|지점"
    private static final int NOTI_ID = 5100;
    static final int QUIET_FROM = 22, QUIET_TO = 7;  // 밤 10시 ~ 아침 7시

    private SameInAlert() {
    }

    /** 오늘 날짜의 당일입실 객실 (열쇠 → 그 청소 줄). 자료에 오늘 날짜가 없으면 null */
    static Map<String, JSONObject> todaySameIn(String json, String today) {
        if (json == null) return null;
        try {
            JSONObject o = new JSONObject(json);
            if (o.optBoolean("demo", false)) return null;
            JSONArray days = o.optJSONArray("days");
            if (days == null) return null;
            for (int i = 0; i < days.length(); i++) {
                JSONObject d = days.optJSONObject(i);
                if (d == null || !today.equals(d.optString("date"))) continue;
                Map<String, JSONObject> out = new LinkedHashMap<>();
                JSONArray jobs = d.optJSONArray("jobs");
                if (jobs != null) {
                    for (int k = 0; k < jobs.length(); k++) {
                        JSONObject j = jobs.optJSONObject(k);
                        if (j != null && j.optBoolean("sameIn", false)) out.put(key(j), j);
                    }
                }
                return out;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    static String key(JSONObject j) {
        return j.optString("room", "") + "|" + j.optString("branch", "");
    }

    /** 오늘 이미 울린 객실들 (위젯의 '🔔 새로 잡힘' 표시에도 써요) */
    static Set<String> alerted(Context c, String today) {
        Set<String> s = new HashSet<>();
        String raw = c.getSharedPreferences(TodayWidget.PREFS, Context.MODE_PRIVATE).getString(KEY_ALERTED, "");
        if (raw == null || raw.isEmpty()) return s;
        String[] lines = raw.split("\n");
        if (!today.equals(lines[0])) return s;   // 어제 것이면 버려요
        for (int i = 1; i < lines.length; i++) if (!lines[i].isEmpty()) s.add(lines[i]);
        return s;
    }

    /**
     * 자동 새로 고침이 새 위젯 자료를 저장하기 직전에 불려요.
     * @return 새로 울린 객실이 있으면 true
     */
    static boolean check(Context c, String oldJson, String newJson) {
        try {
            String today = LocalDate.now().toString();
            Map<String, JSONObject> before = todaySameIn(oldJson, today);
            Map<String, JSONObject> now = todaySameIn(newJson, today);
            if (before == null || now == null || now.isEmpty()) return false;   // 비교할 기준이 없으면 울리지 않아요

            Set<String> done = alerted(c, today);
            List<JSONObject> fresh = new ArrayList<>();
            for (Map.Entry<String, JSONObject> e : now.entrySet()) {
                if (!before.containsKey(e.getKey()) && !done.contains(e.getKey())) fresh.add(e.getValue());
            }
            if (fresh.isEmpty()) return false;

            StringBuilder save = new StringBuilder(today);
            for (String k : done) save.append('\n').append(k);
            for (JSONObject j : fresh) save.append('\n').append(key(j));
            c.getSharedPreferences(TodayWidget.PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY_ALERTED, save.toString()).commit();

            notify(c, today, fresh);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    static boolean quietNow() {
        int h = LocalTime.now().getHour();
        return h >= QUIET_FROM || h < QUIET_TO;
    }

    static void ensureChannels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        if (nm.getNotificationChannel(CH_LOUD) == null) {
            NotificationChannel loud = new NotificationChannel(CH_LOUD, "당일입실 알림",
                    NotificationManager.IMPORTANCE_HIGH);
            loud.setDescription("오늘 청소하는 객실에 당일입실이 새로 잡히면 소리로 알려 줘요");
            loud.enableVibration(true);
            nm.createNotificationChannel(loud);
        }
        if (nm.getNotificationChannel(CH_QUIET) == null) {
            NotificationChannel quiet = new NotificationChannel(CH_QUIET, "당일입실 알림 (밤)",
                    NotificationManager.IMPORTANCE_LOW);
            quiet.setDescription("밤 10시 ~ 아침 7시에 잡힌 당일입실은 소리 없이 남겨요");
            nm.createNotificationChannel(quiet);
        }
    }

    static boolean canPost(Context c) {
        if (Build.VERSION.SDK_INT >= 33
                && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        return nm != null && nm.areNotificationsEnabled();
    }

    private static void notify(Context c, String today, List<JSONObject> fresh) {
        if (!canPost(c)) return;   // 알림을 허용하지 않았으면 위젯 표시만 남아요
        ensureChannels(c);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;

        StringBuilder rooms = new StringBuilder();
        StringBuilder body = new StringBuilder();
        for (JSONObject j : fresh) {
            if (rooms.length() > 0) rooms.append(", ");
            rooms.append(j.optString("room", "객실"));
            if (body.length() > 0) body.append('\n');
            String set = j.optString("set", "");
            if (set.isEmpty()) {
                String t = j.optString("inTime", "");
                set = "당일입실" + (t.isEmpty() ? "" : " " + t);
            }
            body.append(j.optString("room", "객실")).append(" · ").append(set);
        }
        String title = "🔔 당일입실 새로 잡힘 · " + rooms;

        PendingIntent open = WeekWidget.openSchedule(c, today, 500);
        Notification n = new Notification.Builder(c, quietNow() ? CH_QUIET : CH_LOUD)
                .setSmallIcon(R.drawable.ic_notify)
                .setColor(0xFFD6453D)
                .setContentTitle(title)
                .setContentText(body.toString().split("\n")[0])
                .setStyle(new Notification.BigTextStyle().bigText(body + "\n수건·토퍼 셋팅과 청소 순서를 확인해 주세요"))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .build();
        try {
            nm.notify(NOTI_ID, n);
        } catch (SecurityException ignored) {
        }
    }
}
