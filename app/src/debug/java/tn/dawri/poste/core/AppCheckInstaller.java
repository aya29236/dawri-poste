package tn.dawri.poste.core;

import android.util.Log;

import com.google.firebase.FirebaseApp;
import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory;

/**
 * DEBUG-ONLY App Check installer. Register printed debug token in Firebase Console -> App Check.
 * This file is NEVER bundled into release APKs.
 */
public final class AppCheckInstaller {
    private static final String TAG = "AppCheckInstaller";

    private AppCheckInstaller() {}

    public static void install(FirebaseApp app) {
        FirebaseAppCheck appCheck = FirebaseAppCheck.getInstance(app);
        appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance());
        Log.i(TAG, "Installed DebugAppCheckProviderFactory (debug build only).");
    }
}
