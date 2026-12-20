package tn.dawri.poste.data.remote;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.tasks.CancellationTokenSource;

/**
 * Primary: FusedLocationProviderClient (free, no billing).
 * Fallback: Native Android LocationManager for non-GMS devices.
 * Keeps no location history — requests foreground fix only when needed.
 */
public class HybridLocationSource implements LocationSource {
    private final Context appContext;
    private final FusedLocationProviderClient fusedClient;

    public HybridLocationSource(Context context) {
        this.appContext = context.getApplicationContext();
        this.fusedClient = LocationServices.getFusedLocationProviderClient(appContext);
    }

    @Override
    public boolean hasLocationPermission() {
        return ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressLint("MissingPermission")
    @Override
    public void fetchBestLocation(Callback callback) {
        if (!hasLocationPermission()) {
            callback.onLocation(null);
            return;
        }
        try {
            CancellationTokenSource cts = new CancellationTokenSource();
            fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.getToken())
                    .addOnSuccessListener(loc -> {
                        if (loc != null) {
                            callback.onLocation(loc);
                        } else {
                            fallbackToLastKnown(callback);
                        }
                    })
                    .addOnFailureListener(err -> fallbackToLastKnown(callback));
        } catch (Throwable ignored) {
            fallbackToLocationManager(callback);
        }
    }

    @SuppressLint("MissingPermission")
    private void fallbackToLastKnown(Callback callback) {
        try {
            fusedClient.getLastLocation()
                    .addOnSuccessListener(loc -> {
                        if (loc != null) {
                            callback.onLocation(loc);
                        } else {
                            fallbackToLocationManager(callback);
                        }
                    })
                    .addOnFailureListener(err -> fallbackToLocationManager(callback));
        } catch (Throwable ignored) {
            fallbackToLocationManager(callback);
        }
    }

    @SuppressLint("MissingPermission")
    private void fallbackToLocationManager(Callback callback) {
        LocationManager lm = (LocationManager) appContext.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) {
            callback.onLocation(null);
            return;
        }
        Location best = null;
        String[] providers = {LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER};
        for (String provider : providers) {
            try {
                if (lm.isProviderEnabled(provider)) {
                    Location candidate = lm.getLastKnownLocation(provider);
                    if (candidate != null && (best == null || candidate.getTime() > best.getTime())) {
                        best = candidate;
                    }
                }
            } catch (SecurityException | IllegalArgumentException ignored) {
                // Provider unavailable on this device
            }
        }
        callback.onLocation(best);
    }
}
