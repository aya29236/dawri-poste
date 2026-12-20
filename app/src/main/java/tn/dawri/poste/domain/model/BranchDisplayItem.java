package tn.dawri.poste.domain.model;

import tn.dawri.poste.data.local.entity.BranchEntity;

/**
 * Presentation model for Customer Home cards and OSMDroid map markers.
 */
public class BranchDisplayItem {
    public final BranchEntity branch;
    public final ServiceStatus effectiveStatus;
    public final double distanceMeters; // -1 if location unknown
    public final int travelMinutes;
    public final int queueWaitMinutes;
    public final int savesMostTimeScore; // max(travelMinutes, queueWaitMinutes)
    public final boolean favorite;
    public final boolean recommendedFastest;
    public final long lastConfirmedAtMs;

    public BranchDisplayItem(BranchEntity branch, ServiceStatus effectiveStatus,
                             double distanceMeters, int travelMinutes, int queueWaitMinutes,
                             boolean favorite, boolean recommendedFastest, long lastConfirmedAtMs) {
        this.branch = branch;
        this.effectiveStatus = effectiveStatus;
        this.distanceMeters = distanceMeters;
        this.travelMinutes = travelMinutes;
        this.queueWaitMinutes = queueWaitMinutes;
        this.savesMostTimeScore = Math.max(travelMinutes, queueWaitMinutes);
        this.favorite = favorite;
        this.recommendedFastest = recommendedFastest;
        this.lastConfirmedAtMs = lastConfirmedAtMs;
    }
}
