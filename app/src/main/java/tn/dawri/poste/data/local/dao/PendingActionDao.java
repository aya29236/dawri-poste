package tn.dawri.poste.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

import tn.dawri.poste.data.local.entity.PendingActionEntity;

@Dao
public interface PendingActionDao {
    /**
     * REPLACE on unique targetKey coalesces rapid offline changes cleanly.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertCoalesced(PendingActionEntity action);

    @Query("SELECT * FROM pending_actions ORDER BY updatedAtMs ASC")
    List<PendingActionEntity> getAllPendingSync();

    @Query("SELECT COUNT(*) FROM pending_actions")
    LiveData<Integer> observePendingCount();

    @Query("DELETE FROM pending_actions WHERE id = :id")
    void deleteById(long id);

    @Query("DELETE FROM pending_actions WHERE targetKey = :targetKey")
    void deleteByTargetKey(String targetKey);

    @Query("UPDATE pending_actions SET retryCount = retryCount + 1 WHERE id = :id")
    void incrementRetry(long id);

    @Query("DELETE FROM pending_actions")
    void clearAll();
}
