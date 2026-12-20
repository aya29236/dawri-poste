package tn.dawri.poste.core;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import tn.dawri.poste.domain.model.ServiceStatus;

public final class DateTimeUtils {
    public static final TimeZone TUNIS_TZ = TimeZone.getTimeZone("Africa/Tunis");
    public static final long STALE_THRESHOLD_MS = 30L * 60L * 1000L;

    private DateTimeUtils() {}

    public static String formatTimeHHmm(long epochMs) {
        if (epochMs <= 0) {
            return "--:--";
        }
        SimpleDateFormat sdf = new SimpleDateFormat("HH:mm", Locale.US);
        sdf.setTimeZone(TUNIS_TZ);
        return sdf.format(new Date(epochMs));
    }

    public static String formatDateKey(long epochMs) {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        sdf.setTimeZone(TUNIS_TZ);
        return sdf.format(new Date(epochMs));
    }

    /**
     * Identical stale rule to backend/lib/timeUtils.js so stale services turn grey immediately.
     */
    public static ServiceStatus computeEffectiveStatus(ServiceStatus rawStatus, long lastConfirmedAtMs, long nowMs) {
        if (rawStatus == null || rawStatus == ServiceStatus.UNCONFIRMED) {
            return ServiceStatus.UNCONFIRMED;
        }
        if (lastConfirmedAtMs <= 0 || (nowMs - lastConfirmedAtMs) > STALE_THRESHOLD_MS) {
            return ServiceStatus.UNCONFIRMED;
        }
        return rawStatus;
    }
}
