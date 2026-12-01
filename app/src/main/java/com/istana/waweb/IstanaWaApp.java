package com.istana.waweb;

import android.app.Application;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Application class (v1.3): installs the global uncaught-exception
 * handler so any future crash is recorded in the crash log
 * (CrashLog) instead of disappearing. The log stays on the phone;
 * the user can read it from the home screen ("Lihat Log Crash") and
 * only shares it if they choose to.
 *
 * The handler logs first, then chains to the previous default
 * handler, so Android still shows its normal "terus berhenti"
 * dialog — the app's crash behaviour is unchanged, only now the
 * cause is on record.
 */
public class IstanaWaApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        final Context appContext = this;
        Thread.setDefaultUncaughtExceptionHandler(
                new Thread.UncaughtExceptionHandler() {
                    @Override
                    public void uncaughtException(Thread t, Throwable e) {
                        try {
                            StringWriter sw = new StringWriter();
                            e.printStackTrace(new PrintWriter(sw));
                            String version = "?";
                            try {
                                PackageInfo info = appContext.getPackageManager()
                                        .getPackageInfo(
                                                appContext.getPackageName(), 0);
                                long code;
                                if (Build.VERSION.SDK_INT
                                        >= Build.VERSION_CODES.P) {
                                    code = info.getLongVersionCode();
                                } else {
                                    code = info.versionCode;
                                }
                                version = info.versionName + " (" + code + ")";
                            } catch (PackageManager.NameNotFoundException
                                    ignored) {
                            }
                            String process = "?";
                            if (Build.VERSION.SDK_INT
                                    >= Build.VERSION_CODES.P) {
                                try {
                                    process = Application.getProcessName();
                                } catch (Exception ignored) {
                                }
                            }
                            String stamp = new SimpleDateFormat(
                                    "yyyy-MM-dd HH:mm:ss", Locale.US)
                                    .format(new Date());
                            String header = "CRASH " + stamp
                                    + " | Android " + Build.VERSION.RELEASE
                                    + " (API " + Build.VERSION.SDK_INT + ")"
                                    + " | Istana WA " + version
                                    + " | proses " + process
                                    + " | thread " + t.getName();
                            CrashLog.append(appContext, header, sw.toString());
                        } catch (Exception ignored) {
                            // The logger must never mask the real crash.
                        }
                        if (previous != null) {
                            previous.uncaughtException(t, e);
                        }
                    }
                });
    }
}
