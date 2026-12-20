package tn.dawri.poste.core;

import android.location.Location;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.core.location.LocationCompat;

/**
 * API 24+ safe mock-location, accuracy, and freshness verification helper.
 */
public final class LocationCompatHelper {
    public static final float MAX_ACCURACY_METERS = 75f;
    public static final long MAX_AGE_MS = 60_000L;

    private LocationCompatHelper() {}

    public static boolean isMock(@Nullable Location location) {
        if (location == null) {
            return false;
        }
        return LocationCompat.isMock(location);
    }

    public static boolean isAccurateAndFresh(@Nullable Location location) {
        if (location == null || isMock(location)) {
            return false;
        }
        if (location.hasAccuracy() && location.getAccuracy() > MAX_ACCURACY_METERS) {
            return false;
        }
        long ageMs = getAgeMs(location);
        return ageMs >= 0 && ageMs <= MAX_AGE_MS;
    }

    public static long getAgeMs(Location location) {
        long elapsedNanos = location.getElapsedRealtimeNanos();
        if (elapsedNanos > 0) {
            return Math.max(0L, (SystemClock.elapsedRealtimeNanos() - elapsedNanos) / 1_000_000L);
        }
        return Math.max(0L, System.currentTimeMillis() - location.getTime());
    }
}
