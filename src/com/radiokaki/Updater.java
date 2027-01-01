package com.radiokaki;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Looks for a newer release on GitHub and, when asked, downloads and installs it. Android only
 * installs it if it is signed with the same key as this app. One per process, so that a download
 * carries on if the screen is rebuilt; its fields belong to the main thread.
 */
final class Updater {
    enum State { NONE, AVAILABLE, NEEDS_PERMISSION, DOWNLOADING, INSTALLING,
            DOWNLOAD_FAILED, INSTALL_FAILED }

    /** What the last check that was asked for found. */
    enum Check { IDLE, RUNNING, LATEST, FAILED }

    private static final String APK = "RadioKaki.apk";
    private static final long DAY_MS = 24 * 60 * 60 * 1000;
    private static final long AGAIN_MS = 60 * 60 * 1000;  // After a check that failed
    private static Updater instance;

    private final Context context;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Runnable listener;
    private boolean checking;
    private boolean visible;  // Whether the banner can be seen
    private long tried;       // When a check last started
    private int session = -1;

    final String installed;
    State state = State.NONE;
    Check check = Check.IDLE;
    String version;  // The newer one.
    int percent;
    private String url;

    static Updater of(Context context) {
        if (instance == null) instance = new Updater(context.getApplicationContext());
        return instance;
    }

    private Updater(Context context) {
        this.context = context;
        prefs = context.getSharedPreferences("update", Context.MODE_PRIVATE);
        try {
            installed = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            throw new AssertionError(e);  // This app is installed.
        }
        offer(prefs.getString("version", null), prefs.getString("url", null));
    }

    /** The app's screen, while it is showing. */
    void listen(Runnable listener) {
        this.listener = listener;
        if (listener == null) check = check == Check.RUNNING ? check : Check.IDLE;
    }

    /** Whether the banner is on screen. It says it from there, so nothing else needs to. */
    void visible(boolean visible) {
        this.visible = visible;
        if (visible && version != null) {
            Notice.removeUpdate(context);
            prefs.edit().putString("announced", version).apply();
        }
    }

    private void changed() {
        if (listener != null) listener.run();
    }

    private void set(State state) {
        this.state = state;
        changed();
    }

    /** Shows a release if it is newer and has not been put off. */
    private void offer(String version, String url) {
        boolean wanted = version != null && url != null && Version.newer(version, installed)
                && !version.equals(prefs.getString("skip", null));
        this.version = wanted ? version : null;
        this.url = wanted ? url : null;
        state = wanted ? State.AVAILABLE : State.NONE;
    }

    /** Once a day by itself, or hourly while that fails; whenever asked. */
    void check(boolean asked) {
        if (asked) {
            prefs.edit().remove("skip").apply();
            check = Check.RUNNING;
            changed();
        } else {
            long since = System.currentTimeMillis() - prefs.getLong("checked", 0);
            if (since >= 0 && since < DAY_MS) return;
            // The stream's song list is polled every few seconds: GitHub must not be.
            long sinceTry = System.currentTimeMillis() - tried;
            if (sinceTry >= 0 && sinceTry < AGAIN_MS) return;
        }
        if (checking) return;
        checking = true;
        tried = System.currentTimeMillis();
        new Thread(() -> {
            String[] latest = null;
            try {
                latest = latest();
            } catch (IOException | JSONException e) {
                Log.w("RadioKaki", "Could not check for updates", e);
            }
            String[] found = latest;
            main.post(() -> checked(found));
        }).start();
    }

    private void checked(String[] latest) {
        checking = false;
        boolean asked = check == Check.RUNNING;
        if (latest == null) {
            if (asked) check = Check.FAILED;
        } else {
            prefs.edit().putLong("checked", System.currentTimeMillis())
                    .putString("version", latest[0]).putString("url", latest[1]).apply();
            // Leave a download or an install that is under way alone.
            if (state != State.DOWNLOADING && state != State.INSTALLING
                    && (state != State.NEEDS_PERMISSION || !version.equals(latest[0]))) {
                offer(latest[0], latest[1]);
            }
            announce();
            if (asked) check = state == State.NONE ? Check.LATEST : Check.IDLE;
        }
        changed();
    }

    /** A notification, once for each version, if the banner is not there to say it. */
    private void announce() {
        if (version == null) {
            Notice.removeUpdate(context);
        } else if (!version.equals(prefs.getString("announced", null))
                && (visible || Notice.postUpdate(context, version))) {
            prefs.edit().putString("announced", version).apply();
        }
    }

    /** The latest release's version and download address; both null if it has nothing for us. */
    private String[] latest() throws IOException, JSONException {
        HttpURLConnection c = open(context.getString(R.string.update_url));
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            copy(in, body);
            JSONObject release = new JSONObject(
                    new String(body.toByteArray(), StandardCharsets.UTF_8));
            String version = Version.of(release.getString("tag_name"));
            JSONArray assets = release.getJSONArray("assets");
            for (int i = 0; version != null && i < assets.length(); i++) {
                JSONObject asset = assets.getJSONObject(i);
                String url = asset.getString("browser_download_url");
                if (APK.equals(asset.getString("name")) && url.startsWith("https://")) {
                    return new String[] {version, url};
                }
            }
            return new String[] {null, null};
        } finally {
            c.disconnect();
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15_000);
        c.setReadTimeout(30_000);
        c.setRequestProperty("User-Agent", "RadioKaki");  // GitHub insists on one.
        return c;
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[65536];
        for (int n; (n = in.read(buffer)) >= 0; ) out.write(buffer, 0, n);
    }

    /** Downloads and installs the newer version, asking first to be allowed to. */
    void update() {
        if (url == null || state == State.DOWNLOADING || state == State.INSTALLING) return;
        if (!context.getPackageManager().canRequestPackageInstalls()) {
            set(State.NEEDS_PERMISSION);
            return;
        }
        percent = 0;
        set(State.DOWNLOADING);
        String from = url;
        new Thread(() -> {
            File file = new File(context.getCacheDir(), APK);
            State failure = State.DOWNLOAD_FAILED;
            try {
                download(from, file);
                failure = State.INSTALL_FAILED;
                main.post(() -> set(State.INSTALLING));
                install(file);
            } catch (IOException | RuntimeException e) {
                Log.w("RadioKaki", "Could not update", e);
                State failed = failure;
                main.post(() -> set(failed));
            } finally {
                file.delete();
            }
        }).start();
    }

    /** Carries on once the user has allowed installing. */
    void resume() {
        if (state == State.NEEDS_PERMISSION
                && context.getPackageManager().canRequestPackageInstalls()) {
            update();
        }
    }

    private void download(String from, File to) throws IOException {
        HttpURLConnection c = open(from);
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(to)) {
            long length = c.getContentLengthLong(), done = 0;
            byte[] buffer = new byte[65536];
            for (int n; (n = in.read(buffer)) >= 0; ) {
                out.write(buffer, 0, n);
                done += n;
                int now = length > 0 ? (int) (done * 100 / length) : 0;
                main.post(() -> {
                    if (now == percent) return;
                    percent = now;
                    changed();
                });
            }
            if (length >= 0 && done != length) throw new IOException("Cut short");
        } finally {
            c.disconnect();
        }
    }

    private void install(File file) throws IOException {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(context.getPackageName());  // Nothing but this app.
        int id = installer.createSession(params);
        main.post(() -> session = id);
        try (PackageInstaller.Session s = installer.openSession(id)) {
            try (InputStream in = new FileInputStream(file);
                    OutputStream out = s.openWrite(APK, 0, file.length())) {
                copy(in, out);
                s.fsync(out);
            }
            RadioService.rememberForUpdate(context);
            // The system adds the result to the intent, so it has to be mutable.
            s.commit(PendingIntent.getBroadcast(context, id,
                    new Intent(context, Installed.class),
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0))
                    .getIntentSender());
        } catch (IOException | RuntimeException e) {
            installer.abandonSession(id);
            throw e;
        }
    }

    /** The system's answer about the install. */
    void result(Intent intent) {
        // One that was given up on has nothing more to say.
        if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != session
                && session >= 0) {
            return;
        }
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS,
                PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
            set(url == null ? State.NONE : State.AVAILABLE);  // Cancelled.
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            Log.w("RadioKaki", "Could not install: "
                    + intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
            set(State.INSTALL_FAILED);
        }
    }

    /** Puts this version off until there is a newer one, or a check is asked for. */
    void later() {
        if (state == State.INSTALLING && session >= 0) {
            try {
                context.getPackageManager().getPackageInstaller().abandonSession(session);
            } catch (SecurityException e) {
                // Already gone.
            }
        }
        prefs.edit().putString("skip", version).apply();
        Notice.removeUpdate(context);
        version = url = null;
        set(State.NONE);
    }
}
