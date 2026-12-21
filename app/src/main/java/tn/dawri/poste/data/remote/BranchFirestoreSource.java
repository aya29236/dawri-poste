package tn.dawri.poste.data.remote;

import android.util.Log;

import androidx.annotation.Nullable;

import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;
import com.google.gson.Gson;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import tn.dawri.poste.core.GeohashUtils;
import tn.dawri.poste.data.local.entity.BranchEntity;
import tn.dawri.poste.data.local.entity.FavoriteEntity;
import tn.dawri.poste.data.local.entity.ServiceEntity;
import tn.dawri.poste.domain.model.ServiceStatus;

/**
 * Clean Firestore read boundary for branches, services, favorites, and sanitized queue wait estimates.
 * Uses MemoryCacheSettings configured in AppContainer — Room remains the single source of truth.
 */
public class BranchFirestoreSource {
    public interface BranchesCallback {
        void onBranches(List<BranchEntity> branches);
    }

    public interface ServicesCallback {
        void onServices(List<ServiceEntity> services);
    }

    public interface FavoritesCallback {
        void onFavorites(List<FavoriteEntity> favorites);
    }

    public interface WaitEstimateCallback {
        void onEstimates(Map<String, Integer> serviceIdToWaitSeconds);
    }

    private final @Nullable FirebaseFirestore firestore;
    private final Gson gson;

    public BranchFirestoreSource(@Nullable FirebaseFirestore firestore, Gson gson) {
        this.firestore = firestore;
        this.gson = gson;
    }

    public boolean isAvailable() {
        return firestore != null;
    }

    /**
     * Bounded Firestore fetch (.limit(50)). When coordinates are known, merges 9 geohash neighbor queries.
     */
    public void fetchNearbyBranches(@Nullable Double lat, @Nullable Double lng, BranchesCallback callback) {
        if (firestore == null) {
            callback.onBranches(new ArrayList<>());
            return;
        }
        long nowMs = System.currentTimeMillis();
        if (lat == null || lng == null) {
            firestore.collection("branches")
                    .whereEqualTo("active", true)
                    .limit(50)
                    .get()
                    .addOnSuccessListener(snap -> {
                        List<BranchEntity> list = new ArrayList<>();
                        for (DocumentSnapshot doc : snap.getDocuments()) {
                            list.add(toBranchEntity(doc, nowMs));
                        }
                        callback.onBranches(list);
                    })
                    .addOnFailureListener(err -> callback.onBranches(new ArrayList<>()));
            return;
        }

        Set<String> prefixes = GeohashUtils.neighborPrefixes(lat, lng, 4);
        Map<String, BranchEntity> merged = new LinkedHashMap<>();
        AtomicInteger remaining = new AtomicInteger(prefixes.size());
        for (String prefix : prefixes) {
            firestore.collection("branches")
                    .whereEqualTo("active", true)
                    .orderBy("geohash")
                    .startAt(prefix)
                    .endAt(prefix + "\uf8ff")
                    .limit(20)
                    .get()
                    .addOnSuccessListener(snap -> {
                        synchronized (merged) {
                            for (DocumentSnapshot doc : snap.getDocuments()) {
                                if (merged.size() < 50) {
                                    merged.put(doc.getId(), toBranchEntity(doc, nowMs));
                                }
                            }
                        }
                        if (remaining.decrementAndGet() == 0) {
                            if (merged.isEmpty()) {
                                fetchNearbyBranches(null, null, callback);
                            } else {
                                callback.onBranches(new ArrayList<>(merged.values()));
                            }
                        }
                    })
                    .addOnFailureListener(err -> {
                        if (remaining.decrementAndGet() == 0) {
                            callback.onBranches(new ArrayList<>(merged.values()));
                        }
                    });
        }
    }

    @Nullable
    public ListenerRegistration listenBranchServices(String branchId, ServicesCallback callback) {
        if (firestore == null) {
            return null;
        }
        long nowMs = System.currentTimeMillis();
        return firestore.collection("branches")
                .document(branchId)
                .collection("services")
                .limit(50)
                .addSnapshotListener((snap, err) -> {
                    if (err != null || snap == null) {
                        return;
                    }
                    List<ServiceEntity> out = new ArrayList<>();
                    for (DocumentSnapshot doc : snap.getDocuments()) {
                        out.add(toServiceEntity(branchId, doc, nowMs));
                    }
                    callback.onServices(out);
                });
    }

    public void fetchBranchServicesOnce(String branchId, ServicesCallback callback) {
        if (firestore == null) {
            callback.onServices(new ArrayList<>());
            return;
        }
        long nowMs = System.currentTimeMillis();
        firestore.collection("branches")
                .document(branchId)
                .collection("services")
                .limit(50)
                .get()
                .addOnSuccessListener(snap -> {
                    List<ServiceEntity> out = new ArrayList<>();
                    for (DocumentSnapshot doc : snap.getDocuments()) {
                        out.add(toServiceEntity(branchId, doc, nowMs));
                    }
                    callback.onServices(out);
                })
                .addOnFailureListener(err -> callback.onServices(new ArrayList<>()));
    }

    @Nullable
    public ListenerRegistration listenFavorites(String uid, FavoritesCallback callback) {
        if (firestore == null || uid == null) {
            return null;
        }
        return firestore.collection("users")
                .document(uid)
                .collection("favorites")
                .limit(50)
                .addSnapshotListener((snap, err) -> {
                    if (err != null || snap == null) {
                        return;
                    }
                    List<FavoriteEntity> out = new ArrayList<>();
                    for (DocumentSnapshot doc : snap.getDocuments()) {
                        long addedMs = System.currentTimeMillis();
                        Object rawAdded = doc.get("addedAt");
                        if (rawAdded instanceof Timestamp) {
                            addedMs = ((Timestamp) rawAdded).toDate().getTime();
                        } else if (rawAdded instanceof Number) {
                            addedMs = ((Number) rawAdded).longValue();
                        }
                        out.add(new FavoriteEntity(uid, doc.getId(), addedMs));
                    }
                    callback.onFavorites(out);
                });
    }

    public void setFavoriteRemote(String uid, String branchId, boolean favorite, Runnable onSuccess, Runnable onFailure) {
        if (firestore == null || uid == null) {
            onFailure.run();
            return;
        }
        if (favorite) {
            Map<String, Object> body = new HashMap<>();
            body.put("branchId", branchId);
            body.put("addedAt", FieldValue.serverTimestamp());
            firestore.collection("users").document(uid)
                    .collection("favorites").document(branchId)
                    .set(body)
                    .addOnSuccessListener(v -> onSuccess.run())
                    .addOnFailureListener(e -> {
                        Log.w("BranchFirestore", "Favorite add failed for " + branchId + ": " + e.getMessage());
                        onFailure.run();
                    });
        } else {
            firestore.collection("users").document(uid)
                    .collection("favorites").document(branchId)
                    .delete()
                    .addOnSuccessListener(v -> onSuccess.run())
                    .addOnFailureListener(e -> {
                        Log.w("BranchFirestore", "Favorite remove failed for " + branchId + ": " + e.getMessage());
                        onFailure.run();
                    });
        }
    }

    public void fetchBranchQueuesForDay(String branchId, String dateKey, WaitEstimateCallback callback) {
        if (firestore == null) {
            callback.onEstimates(new HashMap<>());
            return;
        }
        Query q = firestore.collection("queues")
                .whereEqualTo("branchId", branchId)
                .whereEqualTo("dateKey", dateKey)
                .limit(50);
        q.get().addOnSuccessListener(snap -> {
            Map<String, Integer> map = new HashMap<>();
            for (DocumentSnapshot doc : snap.getDocuments()) {
                String serviceId = doc.getString("serviceId");
                Long avgSec = doc.getLong("rollingAvgSeconds");
                Long activeCounters = doc.getLong("activeCounters");
                List<?> entries = (List<?>) doc.get("entries");
                int ahead = entries != null ? entries.size() : 0;
                int counters = activeCounters != null && activeCounters > 0 ? activeCounters.intValue() : 1;
                int avg = avgSec != null && avgSec > 0 ? avgSec.intValue() : 300;
                if (serviceId != null) {
                    map.put(serviceId, (ahead * avg) / counters);
                }
            }
            callback.onEstimates(map);
        }).addOnFailureListener(err -> callback.onEstimates(new HashMap<>()));
    }

    private BranchEntity toBranchEntity(DocumentSnapshot doc, long syncedAtMs) {
        Double lat = doc.getDouble("lat");
        Double lng = doc.getDouble("lng");
        Long radius = doc.getLong("checkInRadiusMeters");
        Boolean active = doc.getBoolean("active");
        Boolean demo = doc.getBoolean("isDemoData");
        Long interruptions = doc.getLong("interruptionCount30d");
        Object hours = doc.get("openingHours");
        return new BranchEntity(
                doc.getId(),
                doc.getString("name") != null ? doc.getString("name") : doc.getId(),
                doc.getString("address") != null ? doc.getString("address") : "",
                lat != null ? lat : 36.8002,
                lng != null ? lng : 10.1815,
                doc.getString("geohash") != null ? doc.getString("geohash") : "",
                doc.getString("phone") != null ? doc.getString("phone") : "",
                hours != null ? gson.toJson(hours) : "{}",
                radius != null ? radius.intValue() : 120,
                active == null || active,
                demo != null && demo,
                interruptions != null ? interruptions.intValue() : 0,
                syncedAtMs
        );
    }

    private ServiceEntity toServiceEntity(String branchId, DocumentSnapshot doc, long syncedAtMs) {
        Long counters = doc.getLong("activeCounters");
        Long defSec = doc.getLong("defaultDurationSeconds");
        Long avgSec = doc.getLong("avgDurationSeconds");
        Long confirmedAt = doc.getLong("lastConfirmedAtMs");
        Object slots = doc.get("timelineSlots");
        return new ServiceEntity(
                branchId,
                doc.getId(),
                doc.getString("name") != null ? doc.getString("name") : doc.getId(),
                doc.getString("ticketPrefix") != null ? doc.getString("ticketPrefix") : "T",
                counters != null ? counters.intValue() : 1,
                defSec != null ? defSec.intValue() : 300,
                avgSec != null ? avgSec.intValue() : 300,
                ServiceStatus.fromString(doc.getString("status")),
                confirmedAt != null ? confirmedAt : 0L,
                slots != null ? gson.toJson(slots) : "[]",
                syncedAtMs
        );
    }
}
