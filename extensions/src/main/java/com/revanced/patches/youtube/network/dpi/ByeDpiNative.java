package com.revanced.patches.youtube.network.dpi;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;

public class ByeDpiNative {
    private static final String TAG = "ByeDpiNative";
    private static final String PREFS_NAME = "byedpi_youtube_prefs";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_ARGS = "args";

    /* Умный авто-каскад: ваша рабочая связка + автоматическое переключение на резервные стратегии при сбое */
    public static final String PRESET_AUTO_CASCADE =
            "-d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -r1+s -S -a1 " +
            "-As -d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -S -a1 " +
            "-At,r,s -s1+s -d1 -r1+s -S -a1 " +
            "-At,r,s -o1 -s2+s -r1+s -S -a1";

    public static final String PRESET_MOBILE_4G =
            "-d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -r1+s -S -a1 -As -d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -S -a1";

    public static final String PRESET_AGGRESSIVE_SNI =
            "-s1+s -d1+s -r1+s -S -a1 -At,r,s -o1 -d2 -s3+s -r1+s -S -a1";

    private static boolean initialized = false;
    private static WeakReference<Activity> currentActivity = new WeakReference<>(null);

    public static synchronized void start(Application app) {
        if (initialized) {
            return;
        }
        try {
            SharedPreferences prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            boolean enabled = prefs.getBoolean(KEY_ENABLED, true);
            String args = prefs.getString(KEY_ARGS, PRESET_AUTO_CASCADE);

            System.loadLibrary("byedpi_hook");
            initByeDPIWithArgs(args);
            setEnabled(enabled);
            int res = initHooks();
            Log.i(TAG, "ByeDPI engine started (enabled=" + enabled + "), hooks=" + res);

            registerUiHook(app);
            initialized = true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to start ByeDPI engine", t);
        }
    }

    /* Обратная совместимость, если вызван старый метод без Application */
    public static synchronized void start() {
        try {
            Class<?> atClass = Class.forName("android.app.ActivityThread");
            Application app = (Application) atClass.getMethod("currentApplication").invoke(null);
            if (app != null) {
                start(app);
                return;
            }
        } catch (Throwable ignored) {
        }
        if (!initialized) {
            System.loadLibrary("byedpi_hook");
            initByeDPI();
            initHooks();
            initialized = true;
        }
    }

    private static void registerUiHook(Application app) {
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityResumed(Activity activity) {
                currentActivity = new WeakReference<>(activity);
                String name = activity.getClass().getName();
                /* Если пользователь зашёл в экран настроек YouTube — добавляем плавающую кнопку или перехват */
                if (name.contains("SettingsActivity") || name.contains("LicenseActivity")) {
                    injectSettingsButton(activity);
                }
            }

            @Override public void onActivityCreated(Activity a, Bundle b) {}
            @Override public void onActivityStarted(Activity a) {}
            @Override public void onActivityPaused(Activity a) {}
            @Override public void onActivityStopped(Activity a) {}
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
            @Override public void onActivityDestroyed(Activity a) {}
        });
    }

    private static void injectSettingsButton(Activity activity) {
        try {
            View root = activity.getWindow().getDecorView();
            if (root.findViewWithTag("byedpi_settings_btn") != null) return;

            if (root instanceof ViewGroup) {
                Button btn = new Button(activity);
                btn.setTag("byedpi_settings_btn");
                btn.setText("⚙ ByeDPI");
                btn.setAllCaps(false);
                btn.setTextColor(0xFFFFFFFF);
                btn.setBackgroundColor(0xCC212121);
                btn.setPadding(32, 16, 32, 16);

                android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );
                lp.gravity = Gravity.BOTTOM | Gravity.END;
                lp.setMargins(0, 0, 40, 140);

                btn.setOnClickListener(v -> showSettingsDialog(activity));
                ((ViewGroup) root).addView(btn, lp);
            }
        } catch (Throwable t) {
            Log.e(TAG, "Failed to inject settings button", t);
        }
    }

    public static void showSettingsDialog(Activity activity) {
        if (activity == null || activity.isFinishing()) return;

        SharedPreferences prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        boolean currentEnabled = prefs.getBoolean(KEY_ENABLED, true);
        String currentArgs = prefs.getString(KEY_ARGS, PRESET_AUTO_CASCADE);

        ScrollView scroll = new ScrollView(activity);
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(48, 32, 48, 24);
        scroll.addView(layout);

        CheckBox enableBox = new CheckBox(activity);
        enableBox.setText("Включить обход ByeDPI (без VPN)");
        enableBox.setChecked(currentEnabled);
        layout.addView(enableBox);

        TextView labelPresets = new TextView(activity);
        labelPresets.setText("\nБыстрые пресеты (если оператор сменил блокировку):");
        layout.addView(labelPresets);

        EditText argsInput = new EditText(activity);
        argsInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        argsInput.setMinLines(3);
        argsInput.setText(currentArgs);

        LinearLayout presetRow = new LinearLayout(activity);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);

        Button p1 = new Button(activity);
        p1.setText("Авто-каскад");
        p1.setAllCaps(false);
        p1.setOnClickListener(v -> argsInput.setText(PRESET_AUTO_CASCADE));

        Button p2 = new Button(activity);
        p2.setText("4G+ ТСПУ");
        p2.setAllCaps(false);
        p2.setOnClickListener(v -> argsInput.setText(PRESET_MOBILE_4G));

        Button p3 = new Button(activity);
        p3.setText("SNI + OOB");
        p3.setAllCaps(false);
        p3.setOnClickListener(v -> argsInput.setText(PRESET_AGGRESSIVE_SNI));

        presetRow.addView(p1);
        presetRow.addView(p2);
        presetRow.addView(p3);
        layout.addView(presetRow);

        TextView labelArgs = new TextView(activity);
        labelArgs.setText("\nАргументы командной строки ciadpi:");
        layout.addView(labelArgs);
        layout.addView(argsInput);

        new AlertDialog.Builder(activity)
                .setTitle("Настройки ByeDPI Bypass")
                .setView(scroll)
                .setPositiveButton("Сохранить и перезапустить", (dialog, which) -> {
                    boolean newEnabled = enableBox.isChecked();
                    String newArgs = argsInput.getText().toString().trim();
                    if (newArgs.isEmpty()) newArgs = PRESET_AUTO_CASCADE;

                    prefs.edit()
                            .putBoolean(KEY_ENABLED, newEnabled)
                            .putString(KEY_ARGS, newArgs)
                            .commit();

                    setEnabled(newEnabled);
                    Toast.makeText(activity, "Перезапуск YouTube для применения...", Toast.LENGTH_SHORT).show();

                    Intent launch = activity.getPackageManager().getLaunchIntentForPackage(activity.getPackageName());
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                        activity.startActivity(launch);
                    }
                    Runtime.getRuntime().exit(0);
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    public static native void initByeDPI();
    public static native void initByeDPIWithArgs(String args);
    public static native void setEnabled(boolean enabled);
    public static native int initHooks();
}
