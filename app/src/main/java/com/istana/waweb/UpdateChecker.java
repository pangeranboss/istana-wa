package com.istana.waweb;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Built-in in-app updater (v1.2), same pattern as Istana Virtual:
 * a small JSON feed in the public GitHub repo
 * pangeranboss/istana-wa, file updates/latest.json:
 *   {"versionCode": 3, "versionName": "1.2",
 *    "apkUrl": "https://github.com/pangeranboss/istana-wa/releases/download/v1.2/istana-wa-release.apk",
 *    "note": "..."}
 *
 * HomeActivity runs a silent check on launch (no popup when up to
 * date) and offers a manual "Cek Update" button. When the feed's
 * versionCode is higher than the installed one, a dialog shows only
 * "Versi X tersedia." with Nanti / Unduh — no changelog details,
 * matching the user's standing rule for Istana Virtual.
 *
 * On Unduh, the APK is downloaded via DownloadManager into the public
 * Downloads folder, then installed through the system installer
 * (FileProvider content URI, APK MIME type). Android asks once to
 * allow "install unknown apps" from Istana WA — that is expected: if
 * it is not allowed yet, the updater opens that setting and installs
 * automatically when the user comes back (pending file + onResume).
 *
 * No ads, no tracking, no extra libraries beyond androidx.core
 * (FileProvider). The "note" field in the feed is never shown.
 */
public class UpdateChecker {

    public static final String FEED_URL =
            "https://raw.githubusercontent.com/pangeranboss/istana-wa/main/updates/latest.json";

    private static final String APK_FILE_NAME = "istana-wa-release.apk";

    /** Feed entry. Null means up to date, or the check failed. */
    public static class UpdateInfo {
        public final int versionCode;
        public final String versionName;
        public final String apkUrl;

        public UpdateInfo(int versionCode, String versionName, String apkUrl) {
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.apkUrl = apkUrl;
        }
    }

    // APK already downloaded while the user enables "install unknown
    // apps"; installed from HomeActivity.onResume once allowed.
    private static File sPendingApk = null;

    /**
     * Runs the feed check on a background thread; results on the UI
     * thread. silent=true: no toast/dialog when up to date or when
     * the check fails (used for the automatic check on launch).
     */
    public static void check(final Activity activity, final boolean silent) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final UpdateInfo info = fetchUpdate();
                activity.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (activity.isFinishing()) {
                            return;
                        }
                        if (info == null) {
                            if (!silent) {
                                Toast.makeText(activity,
                                        "Gagal memeriksa update. Periksa koneksi internet.",
                                        Toast.LENGTH_LONG).show();
                            }
                            return;
                        }
                        if (info.versionCode > installedVersionCode(activity)) {
                            showUpdateDialog(activity, info);
                        } else if (!silent) {
                            Toast.makeText(activity,
                                    "Sudah versi terbaru (" + installedVersionName(activity) + ").",
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }

    /** Called from HomeActivity.onResume: installs a pending APK once
     *  the user has allowed installs from this app. */
    public static void maybeInstallPending(Activity activity) {
        if (sPendingApk != null && sPendingApk.exists()
                && canInstallUnknownApps(activity)) {
            File apk = sPendingApk;
            sPendingApk = null;
            fireInstallIntent(activity, apk);
        }
    }

    private static UpdateInfo fetchUpdate() {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(FEED_URL);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("User-Agent", "IstanaWA-updater");
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) {
                return null;
            }
            InputStream in = conn.getInputStream();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder body = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                body.append(line);
            }
            JSONObject json = new JSONObject(body.toString());
            int versionCode = json.getInt("versionCode");
            String versionName = json.optString("versionName", "");
            String apkUrl = json.optString("apkUrl", "");
            if (apkUrl.isEmpty()) {
                return null;
            }
            return new UpdateInfo(versionCode, versionName, apkUrl);
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static void showUpdateDialog(final Activity activity, final UpdateInfo info) {
        new AlertDialog.Builder(activity)
                .setTitle("Istana WA")
                .setMessage("Versi " + info.versionName + " tersedia.")
                .setPositiveButton("Unduh", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        downloadApk(activity, info);
                    }
                })
                .setNegativeButton("Nanti", null)
                .show();
    }

    private static void downloadApk(final Activity activity, UpdateInfo info) {
        final File target = new File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                APK_FILE_NAME);
        if (target.exists()) {
            target.delete();
        }
        DownloadManager.Request request =
                new DownloadManager.Request(Uri.parse(info.apkUrl));
        request.setTitle("Istana WA " + info.versionName);
        request.setMimeType("application/vnd.android.package-archive");
        request.setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        request.setDestinationInExternalPublicDir(
                Environment.DIRECTORY_DOWNLOADS, APK_FILE_NAME);
        final DownloadManager dm =
                (DownloadManager) activity.getSystemService(Context.DOWNLOAD_SERVICE);
        final long downloadId = dm.enqueue(request);

        // Watch for completion on the application context so the install
        // still fires even if HomeActivity is gone by then.
        final Context appContext = activity.getApplicationContext();
        final BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                if (id != downloadId) {
                    return;
                }
                try {
                    appContext.unregisterReceiver(this);
                } catch (IllegalArgumentException ignored) {
                }
                if (!isDownloadSuccessful(dm, downloadId) || !target.exists()) {
                    Toast.makeText(appContext, "Unduhan gagal. Coba lagi.",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                installApk(activity, target);
            }
        };
        appContext.registerReceiver(receiver,
                new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
    }

    private static boolean isDownloadSuccessful(DownloadManager dm, long downloadId) {
        Cursor cursor = null;
        try {
            cursor = dm.query(new DownloadManager.Query().setFilterById(downloadId));
            if (cursor != null && cursor.moveToFirst()) {
                int status = cursor.getInt(cursor.getColumnIndex(
                        DownloadManager.COLUMN_STATUS));
                return status == DownloadManager.STATUS_SUCCESSFUL;
            }
            return false;
        } catch (Exception e) {
            return false;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    private static void installApk(Activity activity, File apk) {
        if (!canInstallUnknownApps(activity)) {
            // Android asks once to allow installs from this app.
            sPendingApk = apk;
            Toast.makeText(activity,
                    "Izinkan 'Instal aplikasi yang tidak dikenal' untuk Istana WA, lalu kembali.",
                    Toast.LENGTH_LONG).show();
            Intent settings = new Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(settings);
            return;
        }
        fireInstallIntent(activity, apk);
    }

    private static boolean canInstallUnknownApps(Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return activity.getPackageManager().canRequestPackageInstalls();
        }
        return true;
    }

    private static void fireInstallIntent(Activity activity, File apk) {
        Uri uri = FileProvider.getUriForFile(activity,
                "com.istana.waweb.fileprovider", apk);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        activity.startActivity(intent);
    }

    private static int installedVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(
                    context.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return (int) info.getLongVersionCode();
            }
            return info.versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return 0;
        }
    }

    private static String installedVersionName(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(
                    context.getPackageName(), 0);
            return info.versionName != null ? info.versionName : "";
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }
}
