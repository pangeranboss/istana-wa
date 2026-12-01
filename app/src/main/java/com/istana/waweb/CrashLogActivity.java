package com.istana.waweb;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Crash log viewer (v1.3). Shows the log recorded by IstanaWaApp /
 * CrashLog. "Bagikan" sends the log text wherever the user chooses
 * (e.g. to the developer); "Hapus Log" clears it. Nothing is sent
 * anywhere unless the user taps Bagikan.
 */
public class CrashLogActivity extends Activity {

    private TextView logView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("Istana WA — Log Crash");

        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(pad, pad, pad, pad);

        Button shareButton = new Button(this);
        shareButton.setText("Bagikan");
        shareButton.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        shareButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String log = CrashLog.read(CrashLogActivity.this);
                if (log.isEmpty()) {
                    Toast.makeText(CrashLogActivity.this,
                            "Belum ada log crash.",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("text/plain");
                share.putExtra(Intent.EXTRA_TEXT, log);
                startActivity(Intent.createChooser(share, "Bagikan log crash"));
            }
        });
        layout.addView(shareButton);

        Button clearButton = new Button(this);
        clearButton.setText("Hapus Log");
        clearButton.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        clearButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                CrashLog.clear(CrashLogActivity.this);
                refresh();
                Toast.makeText(CrashLogActivity.this,
                        "Log crash dihapus.",
                        Toast.LENGTH_SHORT).show();
            }
        });
        layout.addView(clearButton);

        logView = new TextView(this);
        logView.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(logView);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        scrollParams.weight = 1;
        layout.addView(scroll, scrollParams);

        setContentView(layout);
        refresh();
    }

    private void refresh() {
        String log = CrashLog.read(this);
        if (log.isEmpty()) {
            logView.setText("Belum ada log crash.\n\nKalau aplikasi crash lagi, "
                    + "penyebabnya akan tercatat di sini, plus salinannya di "
                    + "folder Downloads/IstanaWA/crash-log.txt.");
        } else {
            logView.setText(log);
        }
    }
}
