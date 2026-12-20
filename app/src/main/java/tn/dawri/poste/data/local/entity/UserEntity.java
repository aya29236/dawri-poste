package tn.dawri.poste.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "users")
public class UserEntity {
    @PrimaryKey
    @NonNull
    public String uid;
    public String displayName;
    public String email;
    public String phone;
    public String photoBase64;
    public String preferencesJson;
    public long updatedAtMs;

    public UserEntity(@NonNull String uid, String displayName, String email, String phone,
                      String photoBase64, String preferencesJson, long updatedAtMs) {
        this.uid = uid;
        this.displayName = displayName;
        this.email = email;
        this.phone = phone;
        this.photoBase64 = photoBase64;
        this.preferencesJson = preferencesJson;
        this.updatedAtMs = updatedAtMs;
    }
}
