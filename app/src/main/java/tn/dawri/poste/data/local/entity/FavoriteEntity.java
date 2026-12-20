package tn.dawri.poste.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;

@Entity(tableName = "favorites", primaryKeys = {"uid", "branchId"})
public class FavoriteEntity {
    @NonNull
    public String uid;
    @NonNull
    public String branchId;
    public long addedAtMs;

    public FavoriteEntity(@NonNull String uid, @NonNull String branchId, long addedAtMs) {
        this.uid = uid;
        this.branchId = branchId;
        this.addedAtMs = addedAtMs;
    }
}
