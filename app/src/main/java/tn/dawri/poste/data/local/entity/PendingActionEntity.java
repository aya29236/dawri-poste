package tn.dawri.poste.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import tn.dawri.poste.domain.model.PendingActionType;

/**
 * Coalesced offline queue restricted strictly to safe ops:
 * FAVORITE_ADD, FAVORITE_REMOVE, PROFILE_UPDATE, PREFS_UPDATE.
 * Unique targetKey ensures rapid offline toggles collapse to the latest intent.
 */
@Entity(
        tableName = "pending_actions",
        indices = {@Index(value = {"targetKey"}, unique = true)}
)
public class PendingActionEntity {
    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    public String targetKey;

    @NonNull
    public PendingActionType actionType;

    public String payloadJson;

    public long updatedAtMs;

    public int retryCount;

    public PendingActionEntity(@NonNull String targetKey, @NonNull PendingActionType actionType,
                               String payloadJson, long updatedAtMs, int retryCount) {
        this.targetKey = targetKey;
        this.actionType = actionType;
        this.payloadJson = payloadJson;
        this.updatedAtMs = updatedAtMs;
        this.retryCount = retryCount;
    }
}
