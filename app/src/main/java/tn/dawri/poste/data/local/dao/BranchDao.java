package tn.dawri.poste.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

import tn.dawri.poste.data.local.entity.BranchEntity;
import tn.dawri.poste.data.local.entity.FavoriteEntity;
import tn.dawri.poste.data.local.entity.ServiceEntity;

@Dao
public interface BranchDao {
    @Query("SELECT * FROM branches WHERE active = 1 ORDER BY name ASC")
    LiveData<List<BranchEntity>> observeActiveBranches();

    @Query("SELECT * FROM branches WHERE branchId = :branchId LIMIT 1")
    LiveData<BranchEntity> observeBranch(String branchId);

    @Query("SELECT * FROM services WHERE branchId = :branchId ORDER BY name ASC")
    LiveData<List<ServiceEntity>> observeServices(String branchId);

    @Query("SELECT * FROM favorites WHERE uid = :uid")
    LiveData<List<FavoriteEntity>> observeFavorites(String uid);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertBranches(List<BranchEntity> branches);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertServices(List<ServiceEntity> services);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertFavorite(FavoriteEntity favorite);

    @Query("DELETE FROM favorites WHERE uid = :uid AND branchId = :branchId")
    void deleteFavorite(String uid, String branchId);

    @Query("SELECT MAX(lastSyncedAtMs) FROM branches")
    LiveData<Long> observeLastSyncedAt();
}
