package tn.dawri.poste.core;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Pure-Java geohash encoder and 9-neighbor prefix calculator for bounded Firestore range queries.
 */
public final class GeohashUtils {
    private static final String BASE32 = "0123456789bcdefghjkmnpqrstuvwxyz";
    private static final double EARTH_RADIUS_METERS = 6_371_000.0;

    private GeohashUtils() {}

    public static String encode(double lat, double lng, int precision) {
        double[] latRange = {-90.0, 90.0};
        double[] lngRange = {-180.0, 180.0};
        boolean isEven = true;
        int bit = 0;
        int ch = 0;
        StringBuilder hash = new StringBuilder();
        int[] bits = {16, 8, 4, 2, 1};

        while (hash.length() < precision) {
            if (isEven) {
                double mid = (lngRange[0] + lngRange[1]) / 2.0;
                if (lng >= mid) {
                    ch |= bits[bit];
                    lngRange[0] = mid;
                } else {
                    lngRange[1] = mid;
                }
            } else {
                double mid = (latRange[0] + latRange[1]) / 2.0;
                if (lat >= mid) {
                    ch |= bits[bit];
                    latRange[0] = mid;
                } else {
                    latRange[1] = mid;
                }
            }
            isEven = !isEven;
            if (bit < 4) {
                bit++;
            } else {
                hash.append(BASE32.charAt(ch));
                bit = 0;
                ch = 0;
            }
        }
        return hash.toString();
    }

    /**
     * Returns center + 8 neighbor geohash prefixes covering ~10–30 km around (lat, lng) at precision 5.
     */
    public static Set<String> neighborPrefixes(double lat, double lng, int precision) {
        double latStep = precision <= 4 ? 0.18 : 0.045;
        double lngStep = precision <= 4 ? 0.35 : 0.045;
        Set<String> prefixes = new LinkedHashSet<>();
        for (int dLat : Arrays.asList(-1, 0, 1)) {
            for (int dLng : Arrays.asList(-1, 0, 1)) {
                double nLat = Math.max(-89.9, Math.min(89.9, lat + dLat * latStep));
                double nLng = Math.max(-179.9, Math.min(179.9, lng + dLng * lngStep));
                prefixes.add(encode(nLat, nLng, precision));
            }
        }
        return prefixes;
    }

    public static double haversineMeters(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_METERS * c;
    }

    /**
     * Estimates travel time in minutes using configurable speed (default 20 km/h).
     */
    public static int estimateTravelMinutes(double distanceMeters, double speedKmh) {
        if (distanceMeters < 0 || !Double.isFinite(distanceMeters)) {
            return 20; // documented unknown-location fallback
        }
        double speedMPerMin = (speedKmh <= 0 ? 20.0 : speedKmh) * 1000.0 / 60.0;
        return Math.max(1, (int) Math.ceil(distanceMeters / speedMPerMin));
    }

    public static String formatDistance(double distanceMeters) {
        if (distanceMeters < 0 || !Double.isFinite(distanceMeters)) {
            return "--";
        }
        if (distanceMeters < 1000) {
            return Math.round(distanceMeters) + " m";
        }
        return String.format(java.util.Locale.US, "%.1f km", distanceMeters / 1000.0);
    }
}
