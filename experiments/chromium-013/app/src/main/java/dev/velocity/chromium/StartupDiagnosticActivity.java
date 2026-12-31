package dev.velocity.chromium;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Intent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.io.File;
import java.io.FileInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Diagnostic launcher intentionally runs in :diagnostic, separate from
 * Chromium's default process. SDK provider auto-init crashes in the default
 * process will not prevent the user from seeing last-exit diagnostics.
 * This is a probe, not a fix for a Cefrium crash.
 */
public final class StartupDiagnosticActivity extends Activity {
    private TextView status;
    private TextView crashStack;
    private String lastCrashText = "";

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView text(LinearLayout column, String value, int sp) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(Color.rgb(235, 239, 249));
        view.setTextSize(sp);
        view.setPadding(0, dp(9), 0, dp(9));
        column.addView(view, new LinearLayout.LayoutParams(-1, -2));
        return view;
    }

    private Button styledButton(String label, boolean primary) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTextColor(primary ? Color.rgb(22, 23, 28) : Color.rgb(245, 246, 249));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(primary ? Color.rgb(126, 169, 244) : Color.rgb(48, 51, 59));
        bg.setCornerRadius(dp(14));
        button.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(primary ? 0x33000000 : 0x26FFFFFF), bg, null));
        return button;
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(Color.rgb(22, 23, 28));
        getWindow().setNavigationBarColor(Color.rgb(22, 23, 28));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setFitsSystemWindows(true);
        scroll.setBackgroundColor(Color.rgb(22, 23, 28));
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(20), dp(22), dp(20), dp(24));
        scroll.addView(column);
        setContentView(scroll);

        text(column, "Velocity Chromium — 起動診断", 21);
        text(column, "この画面は Chromium を初期化しない別プロセスで動きます。"
            + " 下のボタンで本体を起動し、すぐに落ちるか確かめられます。", 14);
        Button launch = styledButton("Chromiumエンジンを起動", true);
        launch.setOnClickListener(view -> {
            try {
                Intent browser = new Intent(this, ChromiumTestActivity.class);
                if (getIntent() != null && getIntent().getBooleanExtra("smoke_test", false)) {
                    browser.putExtra("cefrium_render_smoke", true);
                    if ("attach".equals(getIntent().getStringExtra("startup_strategy"))) {
                        browser.putExtra("cefrium_start_strategy", "attach");
                    }
                }
                startActivity(browser);
            } catch (RuntimeException exception) {
                status.setText("起動Intent失敗: " + exception.getClass().getSimpleName());
            }
        });
        LinearLayout.LayoutParams launchLp = new LinearLayout.LayoutParams(-1, dp(50));
        launchLp.topMargin = dp(6);
        launchLp.bottomMargin = dp(10);
        column.addView(launch, launchLp);
        Button resetStartup = styledButton("高速起動の実験モードを解除", false);
        resetStartup.setOnClickListener(view -> {
            boolean resetSucceeded = getSharedPreferences(StartupModePolicy.PREFS, MODE_PRIVATE)
                .edit().putBoolean(StartupModePolicy.KEY_FAST_ATTACH, false).commit();
            status.setText(resetSucceeded
                ? "高速起動を解除しました。ブラウザ本体を再起動してください。"
                : "起動設定の解除に失敗しました。adb logcatを確認してください。");
        });
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(-1, dp(50));
        resetLp.bottomMargin = dp(10);
        column.addView(resetStartup, resetLp);
        // The shell cannot launch ChromiumTestActivity directly: it is not
        // exported. CI starts this exported diagnostic Activity instead and
        // asks it to launch Chromium internally, exercising the real provider.
        if (getIntent() != null && getIntent().getBooleanExtra("smoke_test", false)) {
            launch.postDelayed(launch::performClick, 300);
        }
        status = text(column, "直近のプロセス終了記録: 取得中", 14);
        Button refresh = styledButton("クラッシュ情報を更新", false);
        refresh.setOnClickListener(v -> { refreshCrashInfo(); refreshJavaCrash(); });
        LinearLayout.LayoutParams refreshLp = new LinearLayout.LayoutParams(-1, dp(50));
        refreshLp.bottomMargin = dp(10);
        column.addView(refresh, refreshLp);
        Button copy = styledButton("Javaクラッシュの詳細をコピー", false);
        copy.setOnClickListener(v -> {
            if (lastCrashText.isEmpty()) {
                status.setText("Java例外の保存記録はありません。PCのadb logcatを確認してください。");
                return;
            }
            ClipboardManager clipboard =
                (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("Cefrium Java crash", lastCrashText));
                status.setText("スタックトレースをコピーしました。共有前に個人情報がないか確認してください。");
            }
        });
        LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(-1, dp(50));
        copyLp.bottomMargin = dp(10);
        column.addView(copy, copyLp);
        crashStack = text(column, "Java例外の記録: 未取得", 12);
        crashStack.setTextIsSelectable(true);
        text(column, "Native CrashやContentProvider初期化失敗はこの画面で"
            + "直接修復できません。詳細なスタックトレースにはadb logcatが必要です。"
            + " このAPKはデバッグ専用です。重要なアカウントへのログインは避けてください。", 13);
        refreshCrashInfo();
    }

    @Override protected void onResume() {
        super.onResume();
        if (status != null) { refreshCrashInfo(); refreshJavaCrash(); }
    }

    private void refreshCrashInfo() {
        if (Build.VERSION.SDK_INT < 30) {
            status.setText("終了記録: Android 11以上で利用できます");
            return;
        }
        ActivityManager manager = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        if (manager == null) {
            status.setText("終了記録: ActivityManagerを取得できません");
            return;
        }
        List<ApplicationExitInfo> infos =
            manager.getHistoricalProcessExitReasons(getPackageName(), 0, 15);
        StringBuilder result = new StringBuilder("Chromium本体の直近終了情報\n");
        int count = 0;
        for (ApplicationExitInfo exit : infos) {
            // Ignore this separate diagnostic process.
            if (!getPackageName().equals(exit.getProcessName())) continue;
            String when = new SimpleDateFormat("MM/dd HH:mm:ss", Locale.JAPAN)
                .format(new Date(exit.getTimestamp()));
            result.append(when).append("  reason=").append(exit.getReason())
                .append(exit.getReason() == ApplicationExitInfo.REASON_CRASH ? " (Java例外)" :
                    exit.getReason() == ApplicationExitInfo.REASON_CRASH_NATIVE ? " (native)" : "")
                .append("  status=").append(exit.getStatus()).append('\n');
            if (++count == 5) break;
        }
        if (count == 0) result.append("記録なし — 起動前に未記録の障害が起きた可能性もあります");
        status.setText(result.toString());
    }
    private void refreshJavaCrash() {
        File file = new File(getFilesDir(), ChromiumDiagnosticApplication.CRASH_FILE);
        if (!file.isFile()) {
            lastCrashText = "";
            if (crashStack != null) {
                crashStack.setText("Java例外の詳細記録なし。次にChromium本体を起動して再現してください。");
            }
            return;
        }
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1 && out.size() < 48000) {
                out.write(buffer, 0, Math.min(count, 48000 - out.size()));
            }
            lastCrashText = out.toString(StandardCharsets.UTF_8.name());
            if (crashStack != null) {
                crashStack.setText("Java例外スタックトレース（直近）\n" + lastCrashText);
            }
        } catch (Exception failure) {
            lastCrashText = "";
            if (crashStack != null) {
                crashStack.setText("Java例外記録の読み込み失敗: " +
                    failure.getClass().getSimpleName());
            }
        }
    }

}
