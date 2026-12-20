package tn.dawri.poste.core;

import com.google.firebase.FirebaseApp;
import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory;

/**
 * RELEASE App Check installer backed by Play Integrity.
 */
public final class AppCheckInstaller {
    private AppCheckInstaller() {}

    public static void install(FirebaseApp app) {
        FirebaseAppCheck appCheck = FirebaseAppCheck.getInstance(app);
        appCheck.installAppCheckProviderFactory(PlayIntegrityAppCheckProviderFactory.getInstance());
    }
}
