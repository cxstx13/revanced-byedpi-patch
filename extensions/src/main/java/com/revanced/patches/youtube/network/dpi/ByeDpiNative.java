package com.revanced.patches.youtube.network.dpi;

import android.util.Log;

public class ByeDpiNative {
    private static final String TAG = "ByeDpiNative";
    private static boolean initialized = false;

    public static synchronized void start() {
        if (initialized) {
            return;
        }
        try {
            System.loadLibrary("byedpi_hook");
            initByeDPI();
            int res = initHooks();
            Log.i(TAG, "ByeDPI engine started, hooks status: " + res);
            initialized = true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to start ByeDPI engine", t);
        }
    }

    public static native void initByeDPI();
    public static native int initHooks();
}
