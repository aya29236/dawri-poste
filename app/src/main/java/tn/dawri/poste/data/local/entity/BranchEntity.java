package tn.dawri.poste.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "branches")
public class BranchEntity {
    @PrimaryKey
    @NonNull
    public String branchId;
    public String name;
    public String address;
    public double lat;
    public double lng;
    public String geohash;
    public String phone;
    public String openingHoursJson;
    public int checkInRadiusMeters;
    public boolean active;
    public boolean isDemoData;
    public int interruptionCount30d;
    public long lastSyncedAtMs;

    public BranchEntity(@NonNull String branchId, String name, String address, double lat, double lng,
                        String geohash, String phone, String openingHoursJson, int checkInRadiusMeters,
                        boolean active, boolean isDemoData, int interruptionCount30d, long lastSyncedAtMs) {
        this.branchId = branchId;
        this.name = name;
        this.address = address;
        this.lat = lat;
        this.lng = lng;
        this.geohash = geohash;
        this.phone = phone;
        this.openingHoursJson = openingHoursJson;
        this.checkInRadiusMeters = checkInRadiusMeters;
        this.active = active;
        this.isDemoData = isDemoData;
        this.interruptionCount30d = interruptionCount30d;
        this.lastSyncedAtMs = lastSyncedAtMs;
    }
}
