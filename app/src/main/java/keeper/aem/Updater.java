package keeper.aem;

import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.function.IntConsumer;

import javax.net.ssl.HttpsURLConnection;

/**
 * In-app updates from this app's GitHub releases. The only thing Snipper ever uses the internet
 * for. No notifications: results show on the Updates page. A downloaded APK is installed only when
 * it is the same app, newer, and signed with the same key as the installed one.
 */
final class Updater {
    private Updater() {}

    private static final String API = "https://api.github.com/repos/Aem2512/Snipper/releases/latest";
    private static final String WEB = "https://github.com/Aem2512/Snipper";
    private static final int JOB_ID = 4242;

    static final String[] KEYS = {"updLatest", "updNotes", "updUrl", "updChecked", "updTaps"};   // not settings: never backed up

    // ---------------------------------------------------------------- state

    static String latest(Context c) { return Prefs.sp(c).getString("updLatest", null); }
    static String notes(Context c) { return Prefs.sp(c).getString("updNotes", ""); }
    static String url(Context c) { return Prefs.sp(c).getString("updUrl", null); }
    static long checked(Context c) { return Prefs.sp(c).getLong("updChecked", 0); }

    static String current(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (Exception e) { return "0"; }
    }

    /** Is version a newer than b ("1.0.10" > "1.0.9", "1.1.0" > "1.1.0-beta")? */
    static boolean newer(String a, String b) {
        if (a == null || b == null) return false;
        String[] x = a.split("-", 2), y = b.split("-", 2);
        int core = compare(x[0], y[0]);
        if (core != 0) return core > 0;
        if (x.length != y.length) return x.length < y.length;   // the final release beats its betas
        return x.length == 2 && compare(x[1], y[1]) > 0;
    }

    private static int compare(String a, String b) {
        String[] x = a.split("[^0-9]+"), y = b.split("[^0-9]+");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length && !x[i].isEmpty() ? Integer.parseInt(x[i]) : 0;
            int q = i < y.length && !y[i].isEmpty() ? Integer.parseInt(y[i]) : 0;
            if (p != q) return p > q ? 1 : -1;
        }
        return 0;
    }

    static boolean available(Context c) { return url(c) != null && newer(latest(c), current(c)); }

    // ---------------------------------------------------------------- check

    /**
     * The Check Now button. GitHub answers about 60 checks an hour from one network, so after 3
     * taps within 3 minutes that found nothing new, the saved answer is shown again instead of
     * asking GitHub. An old saved answer is never shown as "Up to date".
     */
    static String checkNow(Context c) {
        SharedPreferences sp = Prefs.sp(c);
        long now = System.currentTimeMillis();
        String last = latest(c);
        StringBuilder keep = new StringBuilder();
        int recent = 0;
        for (String t : sp.getString("updTaps", "").split(",")) {
            try {
                long v = Long.parseLong(t);
                if (now - v < 3 * 60_000L) { recent++; keep.append(v).append(','); }
            } catch (Exception ignored) {}
        }
        if (recent >= 3 && last != null && !newer(last, current(c))) return last;
        sp.edit().putString("updTaps", keep.toString() + now).apply();
        String r = check(c);
        return r;
    }

    /**
     * When GitHub's API says no (it answers about 60 checks an hour from one network), the public
     * releases page still answers: /releases/latest redirects to /releases/tag/v(version). The APK
     * name follows the release workflow (Snipper-(version).apk); notes are kept only for the same version.
     */
    private static String checkPage(Context c) {
        HttpsURLConnection con = null;
        try {
            con = (HttpsURLConnection) new URL(WEB + "/releases/latest").openConnection();
            con.setInstanceFollowRedirects(false);
            con.setConnectTimeout(15000);
            con.setReadTimeout(15000);
            con.setRequestProperty("User-Agent", "Snipper-Updater");
            String loc = con.getHeaderField("Location");
            int i = loc == null ? -1 : loc.lastIndexOf("/tag/");
            if (i < 0) return null;
            String tag = Uri.decode(loc.substring(i + 5)).replaceFirst("^[vV]", "");
            if (tag.isEmpty() || !tag.matches("[0-9][0-9A-Za-z.-]*")) return null;
            SharedPreferences.Editor e = Prefs.sp(c).edit()
                    .putString("updLatest", tag)
                    .putLong("updChecked", System.currentTimeMillis())
                    .putString("updUrl", WEB + "/releases/download/v" + tag + "/Snipper-" + tag + ".apk");
            if (!tag.equals(latest(c))) e.putString("updNotes", "");
            e.apply();
            return tag;
        } catch (Throwable t) {
            return null;
        } finally {
            if (con != null) con.disconnect();
        }
    }

    /** Asks GitHub for the latest release. Returns its version, or null when it could not check. */
    static String check(Context c) {
        if (Prefs.on(c, Prefs.BETA)) {
            String b = checkBeta(c);
            if (b != null) return b;
        }
        HttpsURLConnection con = null;
        try {
            con = (HttpsURLConnection) new URL(API).openConnection();
            con.setConnectTimeout(15000);
            con.setReadTimeout(15000);
            con.setRequestProperty("Accept", "application/vnd.github+json");
            con.setRequestProperty("User-Agent", "Snipper-Updater");
            if (con.getResponseCode() != 200) return checkPage(c);   // the API refused (hourly limit): ask the page
            JSONObject j;
            try (InputStream in = con.getInputStream()) { j = new JSONObject(readAll(in, 1024 * 1024)); }
            String tag = j.getString("tag_name").replaceFirst("^[vV]", "");
            String apk = null;
            JSONArray as = j.optJSONArray("assets");
            if (as != null) for (int i = 0; i < as.length(); i++) {
                JSONObject a = as.getJSONObject(i);
                if (a.optString("name").endsWith(".apk")) { apk = a.getString("browser_download_url"); break; }
            }
            SharedPreferences.Editor e = Prefs.sp(c).edit()
                    .putString("updLatest", tag).putString("updNotes", j.optString("body", ""))
                    .putLong("updChecked", System.currentTimeMillis());
            if (apk != null) e.putString("updUrl", apk); else e.remove("updUrl");
            e.apply();
            return tag;
        } catch (Throwable t) {
            return null;
        } finally {
            if (con != null) con.disconnect();
        }
    }

    /**
     * Beta Versions on: the newest of the last releases, test versions (pre-releases) included.
     * Returns null when the API refuses, and the normal check runs instead.
     */
    private static String checkBeta(Context c) {
        HttpsURLConnection con = null;
        try {
            con = (HttpsURLConnection) new URL(API.replace("/releases/latest", "/releases?per_page=15")).openConnection();
            con.setConnectTimeout(15000);
            con.setReadTimeout(15000);
            con.setRequestProperty("Accept", "application/vnd.github+json");
            con.setRequestProperty("User-Agent", "Snipper-Updater");
            if (con.getResponseCode() != 200) return null;
            JSONArray list;
            try (InputStream in = con.getInputStream()) { list = new JSONArray(readAll(in, 2 * 1024 * 1024)); }
            JSONObject best = null;
            String bestTag = null;
            for (int i = 0; i < list.length(); i++) {
                JSONObject r = list.getJSONObject(i);
                if (r.optBoolean("draft")) continue;
                String tag = r.optString("tag_name", "").replaceFirst("^[vV]", "");
                if (tag.isEmpty()) continue;
                if (bestTag == null || newer(tag, bestTag)) { best = r; bestTag = tag; }
            }
            if (best == null) return null;
            String apk = null;
            JSONArray as = best.optJSONArray("assets");
            if (as != null) for (int i = 0; i < as.length(); i++) {
                JSONObject a = as.getJSONObject(i);
                if (a.optString("name").endsWith(".apk")) { apk = a.getString("browser_download_url"); break; }
            }
            SharedPreferences.Editor e = Prefs.sp(c).edit()
                    .putString("updLatest", bestTag).putString("updNotes", best.optString("body", ""))
                    .putLong("updChecked", System.currentTimeMillis());
            if (apk != null) e.putString("updUrl", apk); else e.remove("updUrl");
            e.apply();
            return bestTag;
        } catch (Throwable t) {
            return null;
        } finally {
            if (con != null) con.disconnect();
        }
    }

    private static String readAll(InputStream in, int max) throws java.io.IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) { b.write(buf, 0, n); if (b.size() > max) throw new java.io.IOException("too large"); }
        return b.toString("UTF-8");
    }

    // ---------------------------------------------------------------- download + verify

    /** Downloads the update APK (progress 0..100). Returns the file, or null if it failed or is not genuine. */
    static File download(Context c, IntConsumer progress) {
        String u = url(c);
        if (u == null) return null;
        File f = new File(c.getCacheDir(), "update.apk");
        HttpsURLConnection con = null;
        try {
            con = (HttpsURLConnection) new URL(u).openConnection();
            con.setInstanceFollowRedirects(true);
            con.setConnectTimeout(15000);
            con.setReadTimeout(30000);
            con.setRequestProperty("User-Agent", "Snipper-Updater");
            if (con.getResponseCode() != 200) return null;
            long total = con.getContentLengthLong(), done = 0;
            int last = -1;
            try (InputStream in = con.getInputStream(); OutputStream out = new FileOutputStream(f)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    done += n;
                    if (done > 200L * 1024 * 1024) throw new java.io.IOException("too large");
                    int pct = total > 0 ? (int) (done * 100 / total) : -1;
                    if (pct != last && progress != null) { last = pct; progress.accept(pct); }
                }
            }
            if (!genuine(c, f)) { f.delete(); return null; }
            return f;
        } catch (Throwable t) {
            f.delete();
            return null;
        } finally {
            if (con != null) con.disconnect();
        }
    }

    /** Same package, newer version, same signing key as the installed app. */
    static boolean genuine(Context c, File f) {
        try {
            PackageManager pm = c.getPackageManager();
            PackageInfo a = pm.getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
            PackageInfo me = pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
            if (a == null || a.signingInfo == null || me.signingInfo == null) return false;
            if (!c.getPackageName().equals(a.packageName)) return false;
            if (a.getLongVersionCode() <= me.getLongVersionCode()) return false;
            return certs(a.signingInfo.getApkContentsSigners()).equals(certs(me.signingInfo.getApkContentsSigners()));
        } catch (Throwable t) {
            return false;
        }
    }

    private static Set<String> certs(Signature[] s) {
        Set<String> out = new HashSet<>();
        if (s != null) for (Signature x : s) out.add(Arrays.toString(x.toByteArray()));
        return out;
    }

    // ---------------------------------------------------------------- install

    /** Hands the APK to Android's installer (it asks you to confirm). Returns a message for the page, or null. */
    static String install(Context c, File f) {
        PackageManager pm = c.getPackageManager();
        if (!pm.canRequestPackageInstalls()) {
            try {
                c.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.getPackageName()))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable ignored) {}
            return "Allow Snipper to install apps, then tap again";
        }
        try {
            PackageInstaller pi = pm.getPackageInstaller();
            PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sp.setAppPackageName(c.getPackageName());
            int id = pi.createSession(sp);
            try (PackageInstaller.Session s = pi.openSession(id)) {
                try (OutputStream out = s.openWrite("keeper.apk", 0, f.length()); InputStream in = new FileInputStream(f)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    s.fsync(out);
                }
                PendingIntent done = PendingIntent.getBroadcast(c, id, new Intent(c, InstallReceiver.class),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
                s.commit(done.getIntentSender());
            }
            return null;
        } catch (Throwable t) {
            return "Install failed";
        }
    }

    // ---------------------------------------------------------------- notification

    static boolean canNotify(Context c) {
        return android.os.Build.VERSION.SDK_INT < 33
                || c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    /** After an automatic check: one notification per new version, opening the Updates page. */
    static void notifyIfNew(Context c) {
        String v = latest(c);
        if (!available(c) || v == null || v.equals(Prefs.sp(c).getString("updNotified", null)) || !canNotify(c)) return;
        try {
            android.app.NotificationManager nm = c.getSystemService(android.app.NotificationManager.class);
            nm.createNotificationChannel(new android.app.NotificationChannel("updates", "Updates",
                    android.app.NotificationManager.IMPORTANCE_DEFAULT));
            PendingIntent open = PendingIntent.getActivity(c, 1,
                    new Intent(c, MainActivity.class).putExtra("page", "updates").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            android.app.Notification n = new android.app.Notification.Builder(c, "updates")
                    .setSmallIcon(R.drawable.ic_pin)
                    .setContentTitle("Snipper " + v + " is available")
                    .setContentText("Tap to see what's new and install it.")
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build();
            nm.notify(7, n);
            Prefs.sp(c).edit().putString("updNotified", v).apply();
        } catch (Throwable t) {
        }
    }

    // ---------------------------------------------------------------- automatic check

    /** off, daily, weekly */
    /** off, or the number of days between checks: 1, 2, 5, 7 (default 2) */
    static String auto(Context c) {
        String m = Prefs.sp(c).getString("updAuto", "2");
        if ("daily".equals(m)) return "1";     // values from 1.1.0
        if ("weekly".equals(m)) return "7";
        return m;
    }

    static void auto(Context c, String mode) {
        Prefs.sp(c).edit().putString("updAuto", mode).apply();
        schedule(c, true);
    }

    /** (Re)schedules the quiet background check. Called when Settings opens, when Snipper's service starts and after an update. */
    static void schedule(Context c, boolean force) {
        try {
            JobScheduler js = c.getSystemService(JobScheduler.class);
            if (js == null) return;
            String m = auto(c);
            if ("off".equals(m)) { js.cancel(JOB_ID); return; }
            int days;
            try { days = Math.max(1, Integer.parseInt(m)); } catch (NumberFormatException e) { days = 2; }
            long period = days * 24L * 3600 * 1000;
            JobInfo cur = js.getPendingJob(JOB_ID);
            if (!force && cur != null && cur.getIntervalMillis() == period) return;
            js.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(c, UpdateJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(period)
                    .build());
        } catch (Throwable t) {
            android.util.Log.w("Snipper", "update check not scheduled", t);
        }
    }
}
