package com.istana.waweb;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Crash + diagnostic log for Istana WA (v1.3).
 *
 * The log lives in the app's private files dir (always writable, no
 * permission needed) and is ALSO mirrored into the public Downloads
 * folder (Downloads/IstanaWA/crash-log.txt, best effort via MediaStore
 * on Android 10+) so the user can find it with a file manager.
 * Nothing leaves the phone: the log is only shown in
 * CrashLogActivity, and only sent somewhere if the user taps
 * "Bagikan" there.
 *
 * All methods swallow their own exceptions: the logger must never
 * throw, especially not from inside the uncaught-exception handler
 * (IstanaWaApp), where a second exception would mask the real crash.
 */
public class CrashLog {

    private static final String FILE_NAME = "crash-log.txt";
    private static final String PUBLIC_DIR = "Download/IstanaWA/";

    private static final Object LOCK = new Object();

    private static File logFile(Context context) {
        return new File(context.getFilesDir(), FILE_NAME);
    }

    /** Append one entry. header is one line; body is free text. */
    public static void append(Context context, String header, String body) {
        if (context == null) {
            return;
        }
        String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date());
        String entry = "--- " + stamp + " | " + header + " ---\n"
                + (body == null ? "" : body) + "\n";
        synchronized (LOCK) {
            appendInternal(context, entry);
            appendPublic(context, entry);
        }
    }

    private static void appendInternal(Context context, String entry) {
        try {
            File file = logFile(context);
            FileOutputStream out = new FileOutputStream(file, true);
            try {
                out.write(entry.getBytes(StandardCharsets.UTF_8));
            } finally {
                out.close();
            }
        } catch (Exception ignored) {
        }
    }

    /** Best-effort mirror into public Downloads (Android 10+). */
    private static void appendPublic(Context context, String entry) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return;
        }
        try {
            ContentResolver resolver = context.getContentResolver();
            Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            String selection = MediaStore.Downloads.DISPLAY_NAME + "=? AND "
                    + MediaStore.Downloads.RELATIVE_PATH + "=?";
            String[] args = {FILE_NAME, PUBLIC_DIR};
            Uri existing = null;
            Cursor cursor = null;
            try {
                cursor = resolver.query(collection,
                        new String[]{MediaStore.Downloads._ID},
                        selection, args, null);
                if (cursor != null && cursor.moveToFirst()) {
                    existing = ContentUris.withAppendedId(collection,
                            cursor.getLong(0));
                }
            } finally {
                if (cursor != null) {
                    cursor.close();
                }
            }
            if (existing == null) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME, FILE_NAME);
                values.put(MediaStore.Downloads.RELATIVE_PATH, PUBLIC_DIR);
                values.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
                existing = resolver.insert(collection, values);
            }
            if (existing != null) {
                OutputStream out = resolver.openOutputStream(existing, "wa");
                if (out != null) {
                    try {
                        out.write(entry.getBytes(StandardCharsets.UTF_8));
                    } finally {
                        out.close();
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    /** Whole log text, or "" when there is no log yet. */
    public static String read(Context context) {
        try {
            File file = logFile(context);
            if (!file.exists()) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(file), StandardCharsets.UTF_8));
            try {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            } finally {
                reader.close();
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Delete the private log file (the public mirror is left alone). */
    public static void clear(Context context) {
        try {
            File file = logFile(context);
            if (file.exists()) {
                file.delete();
            }
        } catch (Exception ignored) {
        }
    }
}
