package com.istana.waweb;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Home screen: 10 slots (WA 1 ... WA 10). Each slot opens the same
 * WaActivity class through its own activity-alias, so each slot runs
 * in its own process (:wa1 ... :wa10) with its own isolated WebView
 * storage — a different WhatsApp Web login per slot.
 */
public class HomeActivity extends Activity {

    private static final int SLOT_COUNT = 10;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);

        ScrollView scroll = new ScrollView(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(pad, pad, pad, pad);
        scroll.addView(layout);
        setContentView(scroll);

        TextView title = new TextView(this);
        title.setText("Istana WA");
        title.setTextSize(22);
        layout.addView(title);

        TextView hint = new TextView(this);
        hint.setText("Pilih akun. Tiap slot login terpisah, jadi bisa 10 akun WhatsApp Web sekaligus.");
        layout.addView(hint);

        Button updateButton = new Button(this);
        updateButton.setText("Cek Update");
        updateButton.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        updateButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UpdateChecker.check(HomeActivity.this, false);
            }
        });
        layout.addView(updateButton);

        // Silent update check on launch (v1.2): no popup when up to date.
        UpdateChecker.check(this, true);

        Button crashLogButton = new Button(this);
        crashLogButton.setText("Lihat Log Crash");
        crashLogButton.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        crashLogButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(HomeActivity.this,
                        CrashLogActivity.class));
            }
        });
        layout.addView(crashLogButton);

        for (int slot = 1; slot <= SLOT_COUNT; slot++) {
            Button button = new Button(this);
            button.setText("WA " + slot);
            button.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            final int s = slot;
            button.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openSlot(s);
                }
            });
            layout.addView(button);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // If the user just enabled "install unknown apps" in Settings,
        // install the APK that was downloaded before that.
        UpdateChecker.maybeInstallPending(this);
    }

    private void openSlot(int slot) {
        Intent intent = new Intent();
        // Launch through this slot's activity-alias so the activity runs
        // in that slot's own process (:wa1 ... :wa10).
        intent.setComponent(new ComponentName(this, "com.istana.waweb.Wa" + slot));
        intent.putExtra("slot", slot);
        startActivity(intent);
    }
}
