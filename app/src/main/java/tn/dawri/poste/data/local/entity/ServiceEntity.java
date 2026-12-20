package tn.dawri.poste.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;

import tn.dawri.poste.domain.model.ServiceStatus;

@Entity(
        tableName = "services",
        primaryKeys = {"branchId", "serviceId"},
        indices = {@Index("branchId")}
)
public class ServiceEntity {
    @NonNull
    public String branchId;
    @NonNull
    public String serviceId;
    public String name;
    public String ticketPrefix;
    public int activeCounters;
    public int defaultDurationSeconds;
    public int avgDurationSeconds;
    public ServiceStatus status;
    public long lastConfirmedAtMs;
    public String timelineSlotsJson;
    public long lastSyncedAtMs;

    public ServiceEntity(@NonNull String branchId, @NonNull String serviceId, String name,
                         String ticketPrefix, int activeCounters, int defaultDurationSeconds,
                         int avgDurationSeconds, ServiceStatus status, long lastConfirmedAtMs,
                         String timelineSlotsJson, long lastSyncedAtMs) {
        this.branchId = branchId;
        this.serviceId = serviceId;
        this.name = name;
        this.ticketPrefix = ticketPrefix;
        this.activeCounters = activeCounters;
        this.defaultDurationSeconds = defaultDurationSeconds;
        this.avgDurationSeconds = avgDurationSeconds;
        this.status = status;
        this.lastConfirmedAtMs = lastConfirmedAtMs;
        this.timelineSlotsJson = timelineSlotsJson;
        this.lastSyncedAtMs = lastSyncedAtMs;
    }
}
