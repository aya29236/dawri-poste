package tn.dawri.poste.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

import tn.dawri.poste.data.local.entity.NotificationEntity;
import tn.dawri.poste.data.local.entity.UserEntity;

@Dao
public interface UserDao {
    @Query("SELECT * FROM users WHERE uid = :uid LIMIT 1")
    LiveData<UserEntity> observeUser(String uid);

    @Query("SELECT * FROM users WHERE uid = :uid LIMIT 1")
    UserEntity getUserSync(String uid);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertUser(UserEntity user);

    @Query("SELECT * FROM notifications WHERE uid = :uid ORDER BY createdAtMs DESC LIMIT 50")
    LiveData<List<NotificationEntity>> observeNotifications(String uid);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertNotifications(List<NotificationEntity> notifications);

    @Query("UPDATE notifications SET read = 1 WHERE notificationId = :notificationId")
    void markNotificationRead(String notificationId);

    @Query("DELETE FROM users")
    void clearAllUsers();
}
