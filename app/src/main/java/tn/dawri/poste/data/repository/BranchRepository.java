package tn.dawri.poste.data.repository;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;

import com.google.firebase.firestore.ListenerRegistration;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.Arrays;
import java.util.List;

import tn.dawri.poste.core.AppResult;
import tn.dawri.poste.core.ExecutorProvider;
import tn.dawri.poste.core.GeohashUtils;
import tn.dawri.poste.data.local.dao.BranchDao;
import tn.dawri.poste.data.local.dao.PendingActionDao;
import tn.dawri.poste.data.local.entity.BranchEntity;
import tn.dawri.poste.data.local.entity.FavoriteEntity;
import tn.dawri.poste.data.local.entity.PendingActionEntity;
import tn.dawri.poste.data.local.entity.ServiceEntity;
import tn.dawri.poste.data.remote.BranchFirestoreSource;
import tn.dawri.poste.data.remote.QueueApiSource;
import tn.dawri.poste.domain.model.PendingActionType;
import tn.dawri.poste.domain.model.ServiceStatus;
import tn.dawri.poste.work.SyncScheduler;
import android.content.Context;

/**
 * Room is the single source of truth for all branch/service/favorite reads.
 * Provides clearly labeled Greater Tunis [DEMO] cache fallback if Firestore has not been seeded yet.
 */
public class BranchRepository {
    private final Context appContext;
    private final BranchDao branchDao;
    private final PendingActionDao pendingActionDao;
    private final BranchFirestoreSource remote;
    private final QueueApiSource api;
    private final ExecutorProvider executors;

    public BranchRepository(Context appContext, BranchDao branchDao, PendingActionDao pendingActionDao,
                            BranchFirestoreSource remote, QueueApiSource api,
                            ExecutorProvider executors) {
        this.appContext = appContext.getApplicationContext();
        this.branchDao = branchDao;
        this.pendingActionDao = pendingActionDao;
        this.remote = remote;
        this.api = api;
        this.executors = executors;
    }

    public LiveData<List<BranchEntity>> observeBranches() {
        return branchDao.observeActiveBranches();
    }

    public LiveData<BranchEntity> observeBranch(String branchId) {
        return branchDao.observeBranch(branchId);
    }

    public LiveData<List<ServiceEntity>> observeServices(String branchId) {
        return branchDao.observeServices(branchId);
    }

    public LiveData<List<FavoriteEntity>> observeFavorites(String uid) {
        return branchDao.observeFavorites(uid);
    }

    public LiveData<Long> observeLastSyncedAt() {
        return branchDao.observeLastSyncedAt();
    }

    public void refreshBranches(@Nullable Double lat, @Nullable Double lng, Runnable onDone) {
        if (!remote.isAvailable()) {
            seedLocalDemoIfEmpty(onDone);
            return;
        }
        remote.fetchNearbyBranches(lat, lng, branches -> {
            if (branches == null || branches.isEmpty()) {
                seedLocalDemoIfEmpty(onDone);
                return;
            }
            executors.db().execute(() -> {
                branchDao.upsertBranches(branches);
                for (BranchEntity b : branches) {
                    remote.fetchBranchServicesOnce(b.branchId, services -> {
                        if (services != null && !services.isEmpty()) {
                            executors.db().execute(() -> branchDao.upsertServices(services));
                        }
                    });
                }
                executors.postToMain(onDone);
            });
        });
    }

    @Nullable
    public ListenerRegistration syncBranchServices(String branchId) {
        return remote.listenBranchServices(branchId, services -> {
            if (services != null && !services.isEmpty()) {
                executors.db().execute(() -> branchDao.upsertServices(services));
            }
        });
    }

    @Nullable
    public ListenerRegistration syncFavorites(String uid) {
        return remote.listenFavorites(uid, favs -> {
            if (favs != null) {
                executors.db().execute(() -> {
                    for (FavoriteEntity f : favs) {
                        branchDao.upsertFavorite(f);
                    }
                });
            }
        });
    }

    /**
     * Offline-safe favorite toggle: updates Room immediately and attempts Firestore write.
     * On failure/offline, coalesces into pending_actions by unique targetKey = "fav:<branchId>".
     */
    public void toggleFavorite(String uid, String branchId, boolean add) {
        long nowMs = System.currentTimeMillis();
        executors.db().execute(() -> {
            if (add) {
                branchDao.upsertFavorite(new FavoriteEntity(uid, branchId, nowMs));
            } else {
                branchDao.deleteFavorite(uid, branchId);
            }
        });

        remote.setFavoriteRemote(
                uid,
                branchId,
                add,
                () -> executors.db().execute(() -> pendingActionDao.deleteByTargetKey("fav:" + branchId)),
                () -> executors.db().execute(() -> {
                    JsonObject payload = new JsonObject();
                    payload.addProperty("uid", uid);
                    payload.addProperty("branchId", branchId);
                    pendingActionDao.upsertCoalesced(new PendingActionEntity(
                            "fav:" + branchId,
                            add ? PendingActionType.FAVORITE_ADD : PendingActionType.FAVORITE_REMOVE,
                            payload.toString(),
                            nowMs,
                            0
                    ));
                    SyncScheduler.schedulePendingSync(appContext);
                })
        );
    }

    public AppResult<JsonObject> saveBranchViaAdminApi(String branchId, String name, String address,
                                                       double lat, double lng, String phone,
                                                       int radiusMeters, boolean active, boolean isUpdate) {
        JsonObject body = new JsonObject();
        if (branchId != null && !branchId.isEmpty()) {
            body.addProperty("branchId", branchId);
        }
        body.addProperty("name", name);
        body.addProperty("address", address);
        body.addProperty("lat", lat);
        body.addProperty("lng", lng);
        body.addProperty("phone", phone);
        body.addProperty("checkInRadiusMeters", radiusMeters);
        body.addProperty("active", active);
        body.addProperty("isDemoData", true);
        return api.post("/api/admin/branches", body, null);
    }

    public AppResult<JsonObject> getOrRotateBranchQr(String branchId, boolean rotate) {
        if (rotate) {
            JsonObject body = new JsonObject();
            body.addProperty("branchId", branchId);
            body.addProperty("reason", "Admin rotated QR from app");
            return api.post("/api/admin/branch-qr", body, null);
        }
        return api.get("/api/admin/branch-qr?branchId=" + branchId);
    }

    /**
     * Populates clearly labeled [DEMO] Greater Tunis branches in Room so the app stays inspectable
     * offline or before seed.js is executed on Firestore. Statuses older than 30 min stay grey!
     */
    private void seedLocalDemoIfEmpty(Runnable onDone) {
        executors.db().execute(() -> {
            long nowMs = System.currentTimeMillis();
            List<BranchEntity> demoBranches = Arrays.asList(
                    new BranchEntity("demo-tunis-centre", "[DEMO] Centre-Ville Tunis",
                            "Avenue Habib Bourguiba, 1000 Tunis (DEMO)", 36.8002, 10.1815,
                            GeohashUtils.encode(36.8002, 10.1815, 7), "+21671000101", "{}", 120, true, true, 0, nowMs),
                    new BranchEntity("demo-ariana-ville", "[DEMO] Ariana Ville",
                            "Avenue Habib Thameur, 2080 Ariana (DEMO)", 36.8665, 10.1647,
                            GeohashUtils.encode(36.8665, 10.1647, 7), "+21671000102", "{}", 120, true, true, 1, nowMs),
                    new BranchEntity("demo-el-menzah", "[DEMO] El Menzah",
                            "Avenue de la Liberte, 1004 El Menzah (DEMO)", 36.8358, 10.1684,
                            GeohashUtils.encode(36.8358, 10.1684, 7), "+21671000103", "{}", 120, true, true, 0, nowMs),
                    new BranchEntity("demo-la-marsa", "[DEMO] La Marsa",
                            "Place Safsaf, 2070 La Marsa (DEMO)", 36.8782, 10.3247,
                            GeohashUtils.encode(36.8782, 10.3247, 7), "+21671000104", "{}", 120, true, true, 2, nowMs),
                    new BranchEntity("demo-ben-arous", "[DEMO] Ben Arous",
                            "Avenue de France, 2013 Ben Arous (DEMO)", 36.7531, 10.2189,
                            GeohashUtils.encode(36.7531, 10.2189, 7), "+21671000105", "{}", 120, true, true, 0, nowMs)
            );
            branchDao.upsertBranches(demoBranches);

            JsonArray greenSlots = new JsonArray();
            for (int i = 0; i < 4; i++) greenSlots.add("AVAILABLE");
            String slotsJson = greenSlots.toString();

            for (BranchEntity b : demoBranches) {
                ServiceStatus mandateStatus = "demo-la-marsa".equals(b.branchId)
                        ? ServiceStatus.UNAVAILABLE : ServiceStatus.LIMITED;
                long confirmed = "demo-ben-arous".equals(b.branchId)
                        ? nowMs - 45L * 60_000L // intentionally stale to demonstrate grey logic!
                        : nowMs;
                branchDao.upsertServices(Arrays.asList(
                        new ServiceEntity(b.branchId, "parcels", "Parcels & Registered Mail", "P", 2, 300, 300, ServiceStatus.AVAILABLE, confirmed, slotsJson, nowMs),
                        new ServiceEntity(b.branchId, "mandate", "Postal Mandate", "M", 1, 240, 240, mandateStatus, confirmed, slotsJson, nowMs),
                        new ServiceEntity(b.branchId, "bills", "Bill Payment", "B", 2, 180, 180, ServiceStatus.AVAILABLE, confirmed, slotsJson, nowMs),
                        new ServiceEntity(b.branchId, "savings", "Savings & Accounts", "S", 1, 420, 420, ServiceStatus.AVAILABLE, confirmed, slotsJson, nowMs)
                ));
            }
            executors.postToMain(onDone);
        });
    }
}
