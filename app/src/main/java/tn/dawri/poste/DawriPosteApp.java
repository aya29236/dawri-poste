package tn.dawri.poste;

import android.app.Application;

import com.google.firebase.FirebaseApp;

import org.osmdroid.config.Configuration;

import java.io.File;

import tn.dawri.poste.core.AppCheckInstaller;
import tn.dawri.poste.core.AppContainer;
import tn.dawri.poste.notification.NotificationHelper;

public class DawriPosteApp extends Application {
    private AppContainer container;

    @Override
    public void onCreate() {
        super.onCreate();

        // Configure OSMDroid politely with unique User-Agent and local cache directory
        Configuration.getInstance().setUserAgentValue(BuildConfig.OSM_USER_AGENT);
        File osmBase = new File(getCacheDir(), "osmdroid");
        Configuration.getInstance().setOsmdroidBasePath(osmBase);
        Configuration.getInstance().setOsmdroidTileCache(new File(osmBase, "tiles"));

        // Install App Check only when FirebaseApp initialized (i.e. google-services.json present)
        if (!FirebaseApp.getApps(this).isEmpty()) {
            AppCheckInstaller.install(FirebaseApp.getInstance());
        }

        NotificationHelper.createChannels(this);
        container = new AppContainer(this);
    }

    public AppContainer getContainer() {
        return container;
    }
}
