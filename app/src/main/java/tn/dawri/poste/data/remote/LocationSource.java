package tn.dawri.poste.data.remote;

import android.location.Location;

import androidx.annotation.Nullable;

public interface LocationSource {
    interface Callback {
        void onLocation(@Nullable Location location);
    }

    boolean hasLocationPermission();

    void fetchBestLocation(Callback callback);
}
