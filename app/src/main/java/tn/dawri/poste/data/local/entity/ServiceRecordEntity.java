package tn.dawri.poste.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "service_records",
        indices = {@Index("ownerUid"), @Index("endedAtMs")}
)
public class ServiceRecordEntity {
    @PrimaryKey
    @NonNull
    public String recordId;
    public String ownerUid;
    public String referenceCode;
    public String branchId;
    public String branchName;
    public String serviceId;
    public String serviceName;
    public String ticketId;
    public String ticketCode;
    public String outcome;
    public String counterId;
    public String failureReason;
    public long joinedAtMs;
    public long checkedInAtMs;
    public long calledAtMs;
    public long startedAtMs;
    public long endedAtMs;
    public String signedPayload;

    public ServiceRecordEntity(@NonNull String recordId, String ownerUid, String referenceCode,
                               String branchId, String branchName, String serviceId, String serviceName,
                               String ticketId, String ticketCode, String outcome, String counterId,
                               String failureReason, long joinedAtMs, long checkedInAtMs, long calledAtMs,
                               long startedAtMs, long endedAtMs, String signedPayload) {
        this.recordId = recordId;
        this.ownerUid = ownerUid;
        this.referenceCode = referenceCode;
        this.branchId = branchId;
        this.branchName = branchName;
        this.serviceId = serviceId;
        this.serviceName = serviceName;
        this.ticketId = ticketId;
        this.ticketCode = ticketCode;
        this.outcome = outcome;
        this.counterId = counterId;
        this.failureReason = failureReason;
        this.joinedAtMs = joinedAtMs;
        this.checkedInAtMs = checkedInAtMs;
        this.calledAtMs = calledAtMs;
        this.startedAtMs = startedAtMs;
        this.endedAtMs = endedAtMs;
        this.signedPayload = signedPayload;
    }
}
