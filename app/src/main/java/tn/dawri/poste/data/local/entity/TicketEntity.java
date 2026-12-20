package tn.dawri.poste.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import tn.dawri.poste.domain.model.TicketStatus;

@Entity(
        tableName = "tickets",
        indices = {@Index("ownerUid"), @Index("status")}
)
public class TicketEntity {
    @PrimaryKey
    @NonNull
    public String ticketId;
    public String ownerUid;
    public String branchId;
    public String branchName;
    public String serviceId;
    public String serviceName;
    public String dateKey;
    public String code;
    public TicketStatus status;
    public int queuePosition;
    public int peopleAhead;
    public int peopleAheadBaseline;
    public int estimatedWaitSeconds;
    public long joinedAtMs;
    public long windowStartEpoch10s;
    public long checkInDeadlineAtMs;
    public long recallDeadlineAtMs;
    public boolean extensionUsed;
    public long extensionUntilMs;
    public String counterId;
    public String failureReason;
    public long lastSyncedAtMs;

    public TicketEntity(@NonNull String ticketId, String ownerUid, String branchId, String branchName,
                        String serviceId, String serviceName, String dateKey, String code,
                        TicketStatus status, int queuePosition, int peopleAhead, int peopleAheadBaseline,
                        int estimatedWaitSeconds, long joinedAtMs, long windowStartEpoch10s,
                        long checkInDeadlineAtMs, long recallDeadlineAtMs, boolean extensionUsed,
                        long extensionUntilMs, String counterId, String failureReason, long lastSyncedAtMs) {
        this.ticketId = ticketId;
        this.ownerUid = ownerUid;
        this.branchId = branchId;
        this.branchName = branchName;
        this.serviceId = serviceId;
        this.serviceName = serviceName;
        this.dateKey = dateKey;
        this.code = code;
        this.status = status;
        this.queuePosition = queuePosition;
        this.peopleAhead = peopleAhead;
        this.peopleAheadBaseline = peopleAheadBaseline;
        this.estimatedWaitSeconds = estimatedWaitSeconds;
        this.joinedAtMs = joinedAtMs;
        this.windowStartEpoch10s = windowStartEpoch10s;
        this.checkInDeadlineAtMs = checkInDeadlineAtMs;
        this.recallDeadlineAtMs = recallDeadlineAtMs;
        this.extensionUsed = extensionUsed;
        this.extensionUntilMs = extensionUntilMs;
        this.counterId = counterId;
        this.failureReason = failureReason;
        this.lastSyncedAtMs = lastSyncedAtMs;
    }
}
