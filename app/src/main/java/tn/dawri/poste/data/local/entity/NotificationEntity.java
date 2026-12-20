package tn.dawri.poste.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "notifications",
        indices = {@Index("uid"), @Index("createdAtMs")}
)
public class NotificationEntity {
    @PrimaryKey
    @NonNull
    public String notificationId;
    public String uid;
    public String title;
    public String body;
    public String type;
    public String ticketId;
    public long createdAtMs;
    public boolean read;

    public NotificationEntity(@NonNull String notificationId, String uid, String title, String body,
                              String type, String ticketId, long createdAtMs, boolean read) {
        this.notificationId = notificationId;
        this.uid = uid;
        this.title = title;
        this.body = body;
        this.type = type;
        this.ticketId = ticketId;
        this.createdAtMs = createdAtMs;
        this.read = read;
    }
}
