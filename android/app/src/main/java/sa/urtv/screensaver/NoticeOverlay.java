package sa.yourtv.v2.screensaver;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.HashSet;
import java.util.Set;

/**
 * The phone's message, a reminder at its time and a task when it falls due, over whatever is on the TV (YouTube,
 * a channel, another app). Not while the household's screen is up: it shows them itself, and asks this TV for its
 * settings every 10 seconds (/api/public), which is how this knows. Needs «العرض فوق التطبيقات» (optimize/install.sh
 * grants it; the settings screen opens it where the TV offers it).
 */
final class NoticeOverlay {
    private static final long TICK_MS = 15_000, SHOW_MS = 45_000, MESSAGE_MAX_MS = 5 * 60_000;
    static volatile long screenSeen = 0;   // ControlServer: the screen page asked for its settings

    private final Context c;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<String> shown = new HashSet<>();
    private View box;
    private String boxKey = "";
    private long boxUntil = 0;
    private Runnable onHide;   // the adhan's notice gives the sound back when it goes

    NoticeOverlay(Context c) { this.c = c.getApplicationContext(); }

    private final Runnable tick = new Runnable() {
        public void run() {
            try { look(); } catch (Exception ignored) { }
            handler.postDelayed(this, TICK_MS);
        }
    };

    void start() { handler.postDelayed(tick, 20_000); }

    void stop() { handler.removeCallbacks(tick); hide(); }

    /** the adhan while an app plays (AdhanWatch): the notice, and `back` when it is hidden or its time is up */
    void adhan(String prayer, long until, Runnable back) {
        handler.post(() -> { show("adhan" + prayer + until, "🕌", "الأذان", "حان وقت صلاة " + prayer, "خفّضنا صوت التطبيق ويرجع بعد الأذان", until); onHide = back; });
    }

    /** a test from the computer or the phone: a notice, now */
    void test() { handler.post(() -> show("test", "🔔", "تنبيه", "هذا تنبيه فوق التطبيقات (اختبار)", "النظام", System.currentTimeMillis() + 20_000)); }

    private void look() throws Exception {
        long now = System.currentTimeMillis();
        if (box != null && now > boxUntil) hide();
        if (now - screenSeen < 25_000) { hide(); return; }   // the screen is up and shows them itself
        JSONObject st = ControlStore.state(c);

        JSONObject m = st.optJSONObject("message");
        if (m != null && !m.optString("text").isEmpty()) {
            long at = m.optLong("at"), until = Math.min(m.optLong("until", at + MESSAGE_MAX_MS), now + MESSAGE_MAX_MS);
            String key = "m" + at;
            if (until > now && !shown.contains(key)) {
                String[] kind = kind(m.optString("style"));
                show(key, kind[0], kind[1], m.optString("text"), m.optString("sender", "النظام"), until);
                if (!"off".equals(m.optString("sound"))) beep("urgent".equals(m.optString("style")));
                return;
            }
        }

        Calendar cal = Calendar.getInstance();
        int mins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE), wd = cal.get(Calendar.DAY_OF_WEEK) - 1;
        String today = String.format(java.util.Locale.US, "%04d-%02d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH));
        JSONArray rems = st.optJSONArray("reminders");
        for (int i = 0; rems != null && i < rems.length(); i++) {
            JSONObject r = rems.optJSONObject(i);
            if (r == null || today.equals(r.optString("doneOn")) || !hasDay(r.optJSONArray("days"), wd)) continue;
            String[] hm = r.optString("time", "").split(":");
            if (hm.length < 2) continue;
            int at = Integer.parseInt(hm[0].trim()) * 60 + Integer.parseInt(hm[1].trim());
            String key = "r" + r.optString("id") + today;
            if (mins >= at && mins < at + 3 && !shown.contains(key)) {
                show(key, "⏰", "تذكير", r.optString("text"), time12(at), now + SHOW_MS);
                beep(false);
                return;
            }
        }
        JSONArray tasks = st.optJSONArray("tasks");
        for (int i = 0; tasks != null && i < tasks.length(); i++) {
            JSONObject t = tasks.optJSONObject(i);
            if (t == null || t.optBoolean("done") || t.optString("due").isEmpty()) continue;
            long due = parse(t.optString("due"));
            String key = "t" + t.optString("id") + due;
            if (due > 0 && now >= due - 60_000 && now < due + 3 * 60_000 && !shown.contains(key)) {
                show(key, "✅", "حان وقت المهمة", t.optString("text"), "", now + SHOW_MS);
                return;
            }
        }
    }

    private void show(String key, String icon, String title, String text, String sub, long until) {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(c)) return;
        shown.add(key);
        if (key.equals(boxKey) && box != null) { boxUntil = until; return; }
        hide();
        WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        boolean big = key.startsWith("m");   // the phone's message keeps its wide box; the rest a small one in the corner
        if (big) { b.setPadding(dp(22), dp(14), dp(22), dp(16)); b.setMinimumWidth(dp(420)); }
        else b.setPadding(dp(14), dp(9), dp(14), dp(10));   // the app is still seen
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(big ? 18 : 14));
        bg.setColor(0xF0081410);
        bg.setStroke(dp(2), 0xFFE8C46F);
        b.setBackground(bg);
        b.addView(text(icon + "  " + title, big ? 17 : 12, 0xFFE8C46F, true, big));
        b.addView(text(text, big ? 26 : 16, 0xFFFFF3D6, true, big));
        if (!sub.isEmpty()) b.addView(text(sub, big ? 15 : 12, 0xFFC6BBA4, false, big));
        b.addView(text("زر الرجوع أو OK يخفيه", big ? 13 : 10, 0x99E8C46F, false, big));
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        Dismiss.byRemote(b, this::hide);
        if (big) { lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL; lp.y = dp(28); }
        else { lp.gravity = Gravity.TOP | Gravity.RIGHT; lp.x = dp(24); lp.y = dp(20); }
        lp.windowAnimations = android.R.style.Animation_Toast;   // fades in and out, no jump
        try { wm.addView(b, lp); } catch (Exception e) { return; }
        b.requestFocus();
        box = b; boxKey = key; boxUntil = until;
        handler.postDelayed(() -> { if (box == b && System.currentTimeMillis() >= boxUntil) hide(); }, Math.max(1000, until - System.currentTimeMillis()));
    }

    /** a short tone with the notice (three for a warning), on the notification stream */
    private void beep(boolean urgent) {
        try {
            final android.media.ToneGenerator t = new android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 70);
            t.startTone(urgent ? android.media.ToneGenerator.TONE_PROP_BEEP2 : android.media.ToneGenerator.TONE_PROP_ACK, urgent ? 900 : 400);
            handler.postDelayed(t::release, 1500);
        } catch (Exception ignored) { }
    }

    private void hide() {
        if (box == null) return;
        try { ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).removeView(box); } catch (Exception ignored) { }
        box = null; boxKey = "";
        Runnable r = onHide; onHide = null;
        if (r != null) r.run();
    }

    private TextView text(String s, int sp, int color, boolean bold, boolean big) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.START);
        t.setPadding(0, dp(big ? 3 : 1), 0, dp(big ? 3 : 1));
        if (!big) t.setMaxWidth(dp(320));   // a long notice wraps in the corner instead of crossing the screen
        return t;
    }

    private static String[] kind(String style) {
        switch (style) {
            case "alert": return new String[]{"🔔", "تنبيه"};
            case "welcome": return new String[]{"👋", "ترحيب"};
            case "urgent": return new String[]{"⚠️", "تحذير"};
            case "reminder": return new String[]{"⏰", "تذكير"};
            case "congrats": return new String[]{"🎉", "تهنئة"};
            case "announcement": return new String[]{"📢", "إعلان"};
            case "thanks": return new String[]{"💐", "شكر وتقدير"};
            default: return new String[]{"✉️", "رسالة"};
        }
    }

    private static boolean hasDay(JSONArray days, int wd) {
        for (int i = 0; days != null && i < days.length(); i++) if (days.optInt(i, -1) == wd) return true;
        return false;
    }

    /** the phone page writes a task's time as 2026-10-25T14:30 (this TV's time) or as ISO with Z */
    private static long parse(String s) {
        try {
            if (s.endsWith("Z") || s.matches(".*[+-]\\d\\d:\\d\\d$")) {
                java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US);
                f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                return f.parse(s.substring(0, 19)).getTime();
            }
            return new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm", java.util.Locale.US).parse(s.substring(0, 16)).getTime();
        } catch (Exception e) {
            return 0;
        }
    }

    private static String time12(int mins) {
        int h = mins / 60, m = mins % 60, h12 = h % 12 == 0 ? 12 : h % 12;
        String x = h12 + ":" + (m < 10 ? "0" : "") + m;
        StringBuilder out = new StringBuilder();
        for (char ch : x.toCharArray()) out.append(ch);   // Western digits, as on the screen
        return "⁦" + out + "⁩ " + (h < 12 ? "ص" : "م");
    }

    private int dp(int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
}
